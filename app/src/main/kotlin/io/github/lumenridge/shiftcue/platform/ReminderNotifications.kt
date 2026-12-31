package io.github.lumenridge.shiftcue.platform

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import io.github.lumenridge.shiftcue.MainActivity
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

internal enum class ReminderKind(val notificationId: Int, val offDuty: Boolean, val test: Boolean) {
    ARRIVAL(101, false, false),
    OFF_DUTY(102, true, false),
    TEST_ARRIVAL(103, false, true),
    TEST_OFF_DUTY(104, true, true);

    companion object {
        fun of(offDuty: Boolean, test: Boolean) = entries.single { it.offDuty == offDuty && it.test == test }
    }
}

data class ReminderChannel(val id: String, val importance: Int, val hasSound: Boolean) {
    val enabled get() = importance != NotificationManager.IMPORTANCE_NONE
    val suggestAdjustment get() = enabled && (importance < NotificationManager.IMPORTANCE_HIGH || !hasSound)
}

data class NotificationHealth(
    val appEnabled: Boolean,
    val arrival: ReminderChannel,
    val departure: ReminderChannel,
) {
    val ready get() = appEnabled && arrival.enabled && departure.enabled
    fun channel(offDuty: Boolean) = if (offDuty) departure else arrival
}

object ReminderNotifications {
    const val MONITOR = "channel_monitor_status"
    const val ARRIVAL = "channel_on_duty_alert"
    const val OFF_DUTY = "channel_off_duty_alert"
    const val MONITOR_ID = 100

    internal const val DAY_EXTRA = "shiftcue.reminder.day"
    private const val CLICK_FLAGS = PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE

    private fun manager(context: Context) = checkNotNull(context.getSystemService(NotificationManager::class.java))

    fun createChannels(context: Context) {
        val localized = AppLanguages.localized(context)
        val notifications = manager(context)

        fun update(
            id: String,
            nameRes: Int,
            descriptionRes: Int,
            importance: Int,
            configureNew: NotificationChannel.() -> Unit,
        ): NotificationChannel? {
            val name = localized.getString(nameRes)
            val description = localized.getString(descriptionRes)
            val existing = notifications.getNotificationChannel(id)
            if (existing != null && existing.name == name && existing.description == description) return null
            // Apply defaults only on first creation. Language changes update the existing channel metadata.
            return (existing ?: NotificationChannel(id, name, importance).apply(configureNew)).apply {
                setName(name)
                setDescription(description)
            }
        }

        val monitor = update(
            MONITOR,
            R.string.notices_channel_monitor,
            R.string.notices_channel_monitor_description,
            NotificationManager.IMPORTANCE_LOW,
        ) {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        fun alert(id: String, nameRes: Int, descriptionRes: Int) =
            update(id, nameRes, descriptionRes, NotificationManager.IMPORTANCE_HIGH) {
                val attributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), attributes)
                enableVibration(true)
            }
        val changed = listOfNotNull(
            monitor,
            alert(ARRIVAL, R.string.notices_channel_arrival, R.string.notices_channel_arrival_description),
            alert(OFF_DUTY, R.string.notices_channel_departure, R.string.notices_channel_departure_description),
        )
        if (changed.isNotEmpty()) notifications.createNotificationChannels(changed)
    }

    fun ready(context: Context): Boolean = health(context).ready

    fun health(context: Context): NotificationHealth {
        createChannels(context)
        val notifications = manager(context)
        fun channel(id: String): ReminderChannel {
            val current = notifications.getNotificationChannel(id)
            return ReminderChannel(id, current?.importance ?: NotificationManager.IMPORTANCE_NONE, current?.sound != null)
        }
        return NotificationHealth(
            permissionGranted(context) && notifications.areNotificationsEnabled(),
            channel(ARRIVAL), channel(OFF_DUTY),
        )
    }

    private fun permissionGranted(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun monitor(context: Context): Notification = monitor(context, null)

    fun monitor(context: Context, config: ShiftCueConfig?): Notification {
        createChannels(context)
        val localized = AppLanguages.localized(context)
        val home = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val click = PendingIntent.getActivity(context, MONITOR_ID, home, PendingIntent.FLAG_IMMUTABLE)
        val text = if (config == null) {
            localized.getString(R.string.notices_monitor_body)
        } else {
            localized.getString(
                R.string.notices_monitor_body_window,
                placeName(localized, config),
                config.rules.windowEnd,
            )
        }
        return Notification.Builder(context, MONITOR)
            .setSmallIcon(R.drawable.ic_shift)
            .setContentTitle(localized.getString(R.string.notices_monitor_title))
            .setContentText(text)
            .setContentIntent(click)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    // permissionGranted checks POST_NOTIFICATIONS on every release that requires it.
    @SuppressLint("MissingPermission")
    fun send(context: Context, config: ShiftCueConfig, day: LocalDate, offDuty: Boolean, test: Boolean = false) {
        val localized = AppLanguages.localized(context)
        val now = ZonedDateTime.now()
        require(day == now.toLocalDate()) { localized.getString(R.string.notices_error_expired) }
        val status = health(context)
        val channel = status.channel(offDuty)
        check(status.appEnabled) { localized.getString(R.string.notices_error_permission) }
        check(channel.enabled) { localized.getString(R.string.notices_error_channel) }
        val notifications = manager(context)

        val kind = ReminderKind.of(offDuty, test)
        val intent = clickIntent(context, kind).putExtra(DAY_EXTRA, day.toEpochDay())
        val click = PendingIntent.getActivity(context, kind.notificationId, intent, CLICK_FLAGS or PendingIntent.FLAG_CANCEL_CURRENT)
        val timeout = Duration.between(now, day.plusDays(1).atStartOfDay(now.zone)).toMillis().coerceAtLeast(1)
        val title = when (kind) {
            ReminderKind.ARRIVAL -> localized.getString(R.string.notices_arrival_title, placeName(localized, config))
            ReminderKind.OFF_DUTY -> localized.getString(R.string.notices_departure_title)
            ReminderKind.TEST_ARRIVAL -> localized.getString(R.string.notices_test_arrival_title)
            ReminderKind.TEST_OFF_DUTY -> localized.getString(R.string.notices_test_departure_title)
        }
        val openHome = config.targetAppPackage == null
        val openRes = if (openHome) R.string.notices_open_home else R.string.notices_open_target
        val text = when (kind) {
            ReminderKind.TEST_ARRIVAL -> localized.getString(R.string.notices_test_arrival_body)
            ReminderKind.TEST_OFF_DUTY -> localized.getString(R.string.notices_test_departure_body)
            ReminderKind.ARRIVAL -> {
                val bodyRes = when {
                    !config.rules.offDutyEnabled -> openRes
                    openHome -> R.string.notices_open_home_start_timer
                    else -> R.string.notices_open_target_start_timer
                }
                localized.getString(bodyRes)
            }
            ReminderKind.OFF_DUTY -> {
                val duration = workDuration(localized, config.rules.workDurationMinutes)
                val open = localized.getString(openRes)
                if (config.rules.useEarliestFloor) {
                    localized.getString(
                        R.string.notices_departure_body_floor,
                        duration,
                        config.rules.earliestOffDutyTime,
                        open,
                    )
                } else {
                    localized.getString(R.string.notices_departure_body, duration, open)
                }
            }
        }
        val alert = Notification.Builder(context, channel.id)
            .setSmallIcon(R.drawable.ic_shift)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(click)
            .setAutoCancel(true)
            .setTimeoutAfter(timeout)
            .build()
        notifications.notify(kind.notificationId, alert)
    }

    private fun placeName(context: Context, config: ShiftCueConfig) =
        config.place.placeName.ifBlank { context.getString(R.string.notices_default_place) }

    private fun workDuration(context: Context, minutes: Int): String {
        val hours = minutes / 60
        val remaining = minutes % 60
        val resources = context.resources
        if (hours == 0) return resources.getQuantityString(R.plurals.notices_minutes, remaining, remaining)
        val hoursText = resources.getQuantityString(R.plurals.notices_hours, hours, hours)
        if (remaining == 0) return hoursText
        val minutesText = resources.getQuantityString(R.plurals.notices_minutes, remaining, remaining)
        return context.getString(R.string.notices_hours_and_minutes, hoursText, minutesText)
    }

    private fun clickIntent(context: Context, kind: ReminderKind) =
        Intent(context, ReminderActivity::class.java).setAction(kind.name)

    private fun cancel(context: Context, kind: ReminderKind) {
        PendingIntent.getActivity(context, kind.notificationId, clickIntent(context, kind), CLICK_FLAGS or PendingIntent.FLAG_NO_CREATE)
            ?.cancel()
        manager(context).cancel(kind.notificationId)
    }

    fun cancel(context: Context, offDuty: Boolean) = cancel(context, ReminderKind.of(offDuty, test = false))

    fun cancelAll(context: Context) {
        ReminderKind.entries.forEach { cancel(context, it) }
        manager(context).cancel(MONITOR_ID)
    }
}
