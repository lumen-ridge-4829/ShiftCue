package io.github.lumenridge.shiftcue

import android.Manifest.permission.*
import android.app.NotificationManager
import android.location.LocationManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import io.github.lumenridge.shiftcue.platform.ShiftApplication
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h850dp")
class PermissionHealthUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app = RuntimeEnvironment.getApplication() as ShiftApplication
    private val battery = "检查电池优化 / 后台运行（建议）"

    private fun returnFromSettings(change: () -> Unit) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        change()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun openHealth() = with(rule) {
        waitUntil(15000) { onAllNodesWithText("概览").fetchSemanticsNodes().isNotEmpty() }
        onNode(hasScrollToIndexAction()).performScrollToNode(hasText("权限健康检查"))
    }

    @Test fun batteryAdviceRefreshesBothWaysAndNeverBlocksReminders(): Unit = with(rule) {
        val power = shadowOf(requireNotNull(app.getSystemService(PowerManager::class.java)))
        returnFromSettings {
            shadowOf(app).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION, POST_NOTIFICATIONS)
            shadowOf(requireNotNull(app.getSystemService(NotificationManager::class.java))).setNotificationsEnabled(true)
            shadowOf(requireNotNull(app.getSystemService(LocationManager::class.java))).setLocationEnabled(true)
            ShadowAlarmManager.setCanScheduleExactAlarms(true)
            power.setIgnoringBatteryOptimizations(app.packageName, false)
        }
        openHealth()
        assertTrue(app.port.ready())
        onNodeWithContentDescription(battery).performScrollTo().assert(hasText("去检查")).performClick()
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, shadowOf(activity).nextStartedActivity.action)

        returnFromSettings { power.setIgnoringBatteryOptimizations(app.packageName, true) }
        waitUntil(5000) { onAllNodesWithText("已忽略系统电池优化", substring = true).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("已忽略系统电池优化", substring = true).performScrollTo().assertIsDisplayed()
            .assert(hasText("自启动", substring = true) and hasText("后台活动", substring = true))
        onNodeWithContentDescription(battery).assert(hasText("查看")).assertHasClickAction()
        assertTrue(app.port.ready())

        returnFromSettings { power.setIgnoringBatteryOptimizations(app.packageName, false) }
        waitUntil(5000) { onAllNodes(hasContentDescription(battery) and hasText("去检查")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(app.port.ready())
    }

    private val background = "检查后台始终允许位置"

    private fun assertPathVisible() {
        rule.onNodeWithText("权限 → 位置信息", substring = true).performScrollTo().assertIsDisplayed()
            .assert(hasText("始终允许", substring = true))
    }

    private fun assertAppInfo() = with(rule) {
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
        onNodeWithText("请在“权限 → 位置信息”中选择“始终允许”").assertExists()
    }

    @Test fun backgroundRequestIsSeparateAndFallsBackIfSystemStopsPrompting(): Unit = with(rule) {
        returnFromSettings {
            shadowOf(app).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            shadowOf(app).denyPermissions(ACCESS_BACKGROUND_LOCATION)
        }
        openHealth()
        waitUntil(5000) { onAllNodes(hasContentDescription("检查精确位置") and hasText("查看")).fetchSemanticsNodes().isNotEmpty() }
        assertPathVisible()
        onNodeWithContentDescription(background).performScrollTo().assert(hasText("去授权")).performClick()
        val request = requireNotNull(shadowOf(activity).lastRequestedPermission)
        assertArrayEquals(arrayOf(ACCESS_BACKGROUND_LOCATION), request.requestedPermissions)
        assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", shadowOf(activity).nextStartedActivity.action)
        runOnUiThread {
            // Simulate the system returning a denied request without an interactive prompt.
            @Suppress("DEPRECATION")
            activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions,
                intArrayOf(android.content.pm.PackageManager.PERMISSION_DENIED))
        }
        waitForIdle()
        assertAppInfo()
    }

    @Test fun backgroundReviewOpensAppInfoWhenAlreadyGranted(): Unit = with(rule) {
        returnFromSettings {
            shadowOf(app).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION)
        }
        openHealth()
        waitUntil(5000) { onAllNodes(hasContentDescription(background) and hasText("查看")).fetchSemanticsNodes().isNotEmpty() }
        assertPathVisible()
        onNodeWithContentDescription(background).performScrollTo().performClick()
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertAppInfo()
    }

    @Test fun backgroundCannotBeRequestedBeforeFineLocation(): Unit = with(rule) {
        returnFromSettings {
            shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION)
        }
        openHealth()
        assertPathVisible()
        onNodeWithContentDescription(background).performScrollTo().assert(hasText("去设置")).performClick()
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertAppInfo()
    }
}
