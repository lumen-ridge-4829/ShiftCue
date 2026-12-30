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
@Config(sdk = [34], qualifiers = "w390dp-h850dp")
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
        waitUntil(15000) { onAllNodesWithText("概览").fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToIndexAction()).performScrollToIndex(3)
        onNodeWithText("上班提醒 · 当前为普通级别", substring = true).assertExists()
        onNodeWithText("去调整上班渠道").assertExists()

        onNodeWithText("诊断").performClick()
        waitForIdle()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        onNodeWithText("下班提醒 · 当前为普通级别", substring = true).assertExists()
        onNodeWithText("发送测试上班通知").performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 103 } }
        onNodeWithText("发送测试下班通知").performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 104 } }
        onNodeWithText("去调整下班渠道").performScrollTo().performClick()
        val intent = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intent.action)
        assertEquals(ReminderNotifications.OFF_DUTY, intent.getStringExtra(Settings.EXTRA_CHANNEL_ID))
        assertEquals(app.packageName, intent.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test fun disabledArrivalDoesNotRedirectTheDepartureTestToSettings(): Unit = with(rule) {
        val id = ReminderNotifications.ARRIVAL
        manager.createNotificationChannel(NotificationChannel(id, id, IMPORTANCE_NONE))
        activityRule.scenario.recreate()
        waitUntil(15000) { onAllNodesWithText("诊断").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("诊断").performClick()
        waitForIdle()
        onNode(hasScrollToIndexAction()).performScrollToIndex(1)
        onNodeWithText("去开启上班渠道").assertExists()
        onNodeWithText("发送测试下班通知").performScrollTo().performClick()
        waitUntil(5000) { manager.activeNotifications.any { it.id == 104 } }
        assertFalse(manager.activeNotifications.any { it.id == 103 })
    }
}
