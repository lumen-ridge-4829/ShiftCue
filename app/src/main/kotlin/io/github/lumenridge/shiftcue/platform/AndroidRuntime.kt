package io.github.lumenridge.shiftcue.platform

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.PowerManager
import io.github.lumenridge.shiftcue.data.*
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.runtime.*
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

open class ShiftApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLanguages.initialize(this)
    }

    val port by lazy { AndroidRuntime(this) }
    open val runtime by lazy { ShiftRuntime(port) }
}

val Context.shiftRuntime get() = (applicationContext as ShiftApplication).runtime

class AndroidRuntime(private val app: Application) : RuntimePort {
    val runs = RunStore(app.shiftStore)
    val settings = ConfigStore(app.shiftStore)
    val calendars = CalendarStore(app.shiftStore) { app.assets.open(it).readDocument() }
    private val alarms = checkNotNull(app.getSystemService(AlarmManager::class.java))
    private val pending by lazy { app.getSharedPreferences("cancellation", Context.MODE_PRIVATE) }
    @Volatile private var stopping = false

    override suspend fun read() = runs.state.first()
    override suspend fun write(value: RunState) = runs.save(value)
    override suspend fun config() = settings.config.first()
    override suspend fun calendar(): WorkCalendar {
        val rules = config().rules.calendar
        return WorkCalendar(rules, calendars.catalog.first()[rules.region]?.pack)
    }
    override suspend fun log(event: LogEvent) = runs.log(event)
    override fun dirty() = stopping || pending.getBoolean("stop", false)
    override fun markDirty(value: Boolean) {
        if (value) stopping = true
        check(pending.edit().putBoolean("stop", value).commit())
        stopping = value
    }

    fun health(): List<Boolean> = health(ReminderNotifications.health(app))

    fun health(notifications: NotificationHealth): List<Boolean> {
        fun granted(name: String) = app.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED
        return listOf(
            granted(Manifest.permission.ACCESS_FINE_LOCATION),
            granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
            notifications.ready,
            alarms.canScheduleExactAlarms(),
            app.getSystemService(LocationManager::class.java)?.isLocationEnabled == true,
        )
    }

    // An OEM startup policy can still apply even if Android grants the battery exemption.
    fun ignoresBatteryOptimizations(): Boolean = try {
        app.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(app.packageName) == true
    } catch (_: SecurityException) {
        false
    }

    override fun ready() = health().all { it }

    override fun alarm(kind: Alarm, time: ZonedDateTime?) {
        val intent = Intent(app, AlarmReceiver::class.java).setAction(kind.name)
        val operation = PendingIntent.getBroadcast(app, kind.ordinal, intent, PendingIntent.FLAG_IMMUTABLE)
        if (time == null || !alarms.canScheduleExactAlarms()) {
            alarms.cancel(operation)
            return
        }
        alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time.toInstant().toEpochMilli(), operation)
    }

    override fun stop() { app.stopService(Intent(app, MonitorService::class.java)) }
    override fun notify(config: ShiftCueConfig, day: LocalDate, offDuty: Boolean) =
        ReminderNotifications.send(app, config, day, offDuty)
    override fun cancelNotices() = ReminderNotifications.cancelAll(app)
}

private fun BroadcastReceiver.dispatch(context: Context, block: suspend (ShiftRuntime) -> Unit) {
    val result = goAsync()
    val runtime = context.shiftRuntime
    CoroutineScope(Dispatchers.IO).launch {
        try {
            AppLanguages.awaitReady()
            block(runtime)
        } catch (_: Exception) {
            runtime.log(LogEvent.SYSTEM_TASK_FAILED)
        } finally {
            result.finish()
        }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        dispatch(context) { runtime ->
            when (intent.action) {
                Alarm.START.name -> {
                    if (runtime.monitoringPlace() != null) {
                        context.startForegroundService(Intent(context, MonitorService::class.java))
                    } else runtime.recover()
                }
                Alarm.END.name -> {
                    if (runtime.monitoringPlace() == null) {
                        context.stopService(Intent(context, MonitorService::class.java))
                    }
                    runtime.recover()
                }
                Alarm.DUE.name -> runtime.departureAlarm()
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED ->
                dispatch(context) { it.recover() }
        }
    }
}
