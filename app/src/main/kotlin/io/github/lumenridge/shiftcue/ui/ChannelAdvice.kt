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
import androidx.compose.ui.res.stringResource
import io.github.lumenridge.shiftcue.R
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
    val arrival = channel.id == ReminderNotifications.ARRIVAL
    val name = stringResource(if (arrival) R.string.home_channel_arrival else R.string.home_channel_departure)
    val detail = when {
        !channel.enabled -> R.string.home_channel_disabled
        channel.importance <= NotificationManager.IMPORTANCE_LOW -> R.string.home_channel_low
        channel.importance == NotificationManager.IMPORTANCE_DEFAULT -> R.string.home_channel_default
        else -> R.string.home_channel_silent
    }
    val action = when {
        channel.enabled && arrival -> R.string.home_channel_adjust_arrival
        channel.enabled -> R.string.home_channel_adjust_departure
        arrival -> R.string.home_channel_enable_arrival
        else -> R.string.home_channel_enable_departure
    }
    Banner(stringResource(detail, name), if (channel.enabled) Tone.WARNING else Tone.ERROR) {
        TextButton(onClick = { context.openChannelSettings(channel.id) }) {
            Text(stringResource(action))
        }
    }
}
