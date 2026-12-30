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
        val monitor = NotificationChannel(MONITOR, "后台监听状态", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        fun alert(id: String, name: String) =
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION), attributes)
                enableVibration(true)
            }
        manager(context).createNotificationChannels(
            listOf(monitor, alert(ARRIVAL, "上班到岗提醒"), alert(OFF_DUTY, "下班满时提醒")),
        )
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
        val home = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val click = PendingIntent.getActivity(context, MONITOR_ID, home, PendingIntent.FLAG_IMMUTABLE)
        val text = if (config == null) "正在等待到达设定地点，监听窗口结束时自动停止"
        else "正在等待到达「${config.place.placeName.ifBlank { "设定地点" }}」（${config.rules.windowEnd} 自动结束）"
        return Notification.Builder(context, MONITOR)
            .setSmallIcon(R.drawable.ic_shift)
            .setContentTitle("上班位置监听中")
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
        val now = ZonedDateTime.now()
        require(day == now.toLocalDate()) { "提醒已跨日过期" }
        val status = health(context)
        val channel = status.channel(offDuty)
        check(status.appEnabled) { "请先开启通知权限" }
        check(channel.enabled) { "请先开启对应的提醒渠道" }
        val notifications = manager(context)

        val kind = ReminderKind.of(offDuty, test)
        val intent = clickIntent(context, kind).putExtra(DAY_EXTRA, day.toEpochDay())
        val click = PendingIntent.getActivity(context, kind.notificationId, intent, CLICK_FLAGS or PendingIntent.FLAG_CANCEL_CURRENT)
        val timeout = Duration.between(now, day.plusDays(1).atStartOfDay(now.zone)).toMillis().coerceAtLeast(1)
        val title = when (kind) {
            ReminderKind.ARRIVAL -> "已到达「${config.place.placeName.ifBlank { "设定地点" }}」"
            ReminderKind.OFF_DUTY -> "已满工时，可以下班啦"
            ReminderKind.TEST_ARRIVAL -> "[测试] 上班到岗提醒"
            ReminderKind.TEST_OFF_DUTY -> "[测试] 下班满时提醒"
        }
        val open = if (config.targetAppPackage == null) "点击返回首页" else "点击打开目标应用"
        val text = when (kind) {
            ReminderKind.TEST_ARRIVAL -> "仅测试通知效果，不计入正式去重与下班计时"
            ReminderKind.TEST_OFF_DUTY -> "仅测试通知效果，不影响正式下班倒计时"
            ReminderKind.ARRIVAL -> if (config.rules.offDutyEnabled) "${open}并开始下班计时" else open
            ReminderKind.OFF_DUTY -> {
                val minutes = config.rules.workDurationMinutes
                val hours = minutes / 60
                val remaining = minutes % 60
                val duration = when {
                    hours == 0 -> "${remaining}分钟"
                    remaining == 0 -> "${hours}小时"
                    else -> "${hours}小时${remaining}分钟"
                }
                val floor = if (config.rules.useEarliestFloor) "（不早于 ${config.rules.earliestOffDutyTime}）" else ""
                "今日已满${duration}${floor}，${open}"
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
