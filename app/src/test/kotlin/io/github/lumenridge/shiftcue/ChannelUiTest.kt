package io.github.lumenridge.shiftcue

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.NotificationManager.IMPORTANCE_DEFAULT
import android.app.NotificationManager.IMPORTANCE_NONE
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import io.github.lumenridge.shiftcue.platform.ReminderNotifications
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-rUS-w390dp-h850dp")
class ChannelUiTest {
    private val app = RuntimeEnvironment.getApplication()
    private val manager = requireNotNull(app.getSystemService(NotificationManager::class.java))

    @get:Rule(order = 0) val prepare: ExternalResource = object : ExternalResource() {
        override fun before() {
            shadowOf(app).grantPermissions(POST_NOTIFICATIONS)
            shadowOf(manager).setNotificationsEnabled(true)
            for (id in listOf(ReminderNotifications.ARRIVAL, ReminderNotifications.OFF_DUTY)) {
                manager.createNotificationChannel(NotificationChannel(id, id, IMPORTANCE_DEFAULT))
            }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun homeAndDiagnosticsShowAdviceAndSettingsForTheActualChannel(): Unit = with(rule) {
        awaitUiText(R.string.navigation_home)
        onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        onNodeWithText(uiString(R.string.home_channel_default, uiString(R.string.home_channel_arrival))).assertExists()
        uiText(R.string.home_channel_adjust_arrival).assertExists()

        uiText(R.string.navigation_tools).performClick()
        waitForIdle()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        onNodeWithText(uiString(R.string.home_channel_default, uiString(R.string.home_channel_departure))).assertExists()
        uiText(R.string.diagnostics_test_arrival).performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 103 } }
        uiText(R.string.diagnostics_test_departure).performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 104 } }
        uiText(R.string.home_channel_adjust_departure).performScrollTo().performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(ReminderNotifications.OFF_DUTY, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun disabledArrivalDoesNotRedirectTheDepartureTestToSettings(): Unit = with(rule) {
        val id = ReminderNotifications.ARRIVAL
        manager.createNotificationChannel(NotificationChannel(id, id, IMPORTANCE_NONE))
        activityRule.scenario.recreate()
        awaitUiText(R.string.navigation_tools)
        uiText(R.string.navigation_tools).performClick()
        waitForIdle()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        uiText(R.string.home_channel_enable_arrival).assertExists()
        uiText(R.string.diagnostics_test_departure).performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 104 } }
        assertFalse(manager.activeNotifications.any { it.id == 103 })
    }
}
