package io.github.lumenridge.shiftcue.ui

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import io.github.lumenridge.shiftcue.platform.ReminderChannel
import io.github.lumenridge.shiftcue.platform.ReminderNotifications

internal fun Context.openChannelSettings(id: String) = openSettings(
    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        .putExtra(Settings.EXTRA_CHANNEL_ID, id),
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
)

@Composable
internal fun ChannelAdvice(channel: ReminderChannel) {
    if (channel.enabled && !channel.suggestAdjustment) return
    val context = LocalContext.current
    val name = if (channel.id == ReminderNotifications.ARRIVAL) "上班" else "下班"
    val detail = when {
        !channel.enabled -> "渠道已关闭，请开启后再发送提醒。"
        channel.importance <= NotificationManager.IMPORTANCE_LOW -> "当前级别较低，可能静音且不显示横幅。"
        channel.importance == NotificationManager.IMPORTANCE_DEFAULT -> "当前为普通级别，可能不显示悬浮横幅。"
        else -> "当前未设置铃声。"
    }
    val tip = if (channel.enabled) "仍可提醒，建议检查横幅与铃声。" else ""
    Banner("${name}提醒 · $detail$tip", if (channel.enabled) Tone.WARNING else Tone.ERROR) {
        TextButton(onClick = { context.openChannelSettings(channel.id) }) {
            Text(if (channel.enabled) "去调整${name}渠道" else "去开启${name}渠道")
        }
    }
}
