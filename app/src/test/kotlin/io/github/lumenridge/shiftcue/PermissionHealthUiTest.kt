package io.github.lumenridge.shiftcue

import android.Manifest.permission.*
import android.app.NotificationManager
import android.location.LocationManager
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.StringRes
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
@Config(sdk = [34], qualifiers = "ja-rJP-w390dp-h850dp")
class PermissionHealthUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app = RuntimeEnvironment.getApplication() as ShiftApplication

    private fun returnFromSettings(change: () -> Unit) {
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        change()
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
    }

    private fun openHealth() = with(rule) {
        awaitUiText(R.string.navigation_home)
        onNode(hasScrollToIndexAction()).performScrollToNode(hasUiText(R.string.home_health))
    }

    private fun healthDescription(@StringRes label: Int): String =
        rule.uiString(R.string.home_health_item_action, rule.uiString(label))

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
        val battery = onNodeWithContentDescription(healthDescription(R.string.home_health_battery))
        battery.performScrollTo().assert(hasUiText(R.string.home_health_action_check)).performClick()
        assertEquals(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, shadowOf(activity).nextStartedActivity.action)

        returnFromSettings { power.setIgnoringBatteryOptimizations(app.packageName, true) }
        val exempt = uiString(R.string.home_health_battery_exempt_caption)
        waitUntil(5000) { onAllNodesWithText(exempt).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText(exempt).performScrollTo().assertIsDisplayed()
        battery.assert(hasUiText(R.string.home_health_action_review)).assertHasClickAction()
        assertTrue(app.port.ready())

        returnFromSettings { power.setIgnoringBatteryOptimizations(app.packageName, false) }
        waitForHealthAction(R.string.home_health_battery, R.string.home_health_action_check)
        assertTrue(app.port.ready())
    }

    private fun assertPathVisible() {
        rule.uiText(R.string.home_health_background_location_caption).performScrollTo().assertIsDisplayed()
    }

    private fun assertAppInfo() = with(rule) {
        val intent = shadowOf(activity).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intent.action)
        assertEquals("package:${app.packageName}", intent.dataString)
        uiText(R.string.background_hint).assertExists()
    }

    private fun backgroundCheck() =
        rule.onNodeWithContentDescription(healthDescription(R.string.home_health_background_location))

    private fun waitForHealthAction(@StringRes label: Int, @StringRes action: Int) = with(rule) {
        val matcher = hasContentDescription(healthDescription(label)) and hasUiText(action)
        waitUntil(5000) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun backgroundRequestIsSeparateAndFallsBackIfSystemStopsPrompting(): Unit = with(rule) {
        returnFromSettings {
            shadowOf(app).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
            shadowOf(app).denyPermissions(ACCESS_BACKGROUND_LOCATION)
        }
        openHealth()
        waitForHealthAction(R.string.home_health_location, R.string.home_health_action_review)
        assertPathVisible()
        backgroundCheck().performScrollTo().assert(hasUiText(R.string.home_health_action_authorize)).performClick()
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
        waitForHealthAction(R.string.home_health_background_location, R.string.home_health_action_review)
        assertPathVisible()
        backgroundCheck().performScrollTo().performClick()
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertAppInfo()
    }

    @Test fun backgroundCannotBeRequestedBeforeFineLocation(): Unit = with(rule) {
        returnFromSettings {
            shadowOf(app).denyPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION)
        }
        openHealth()
        assertPathVisible()
        backgroundCheck().performScrollTo().assert(hasUiText(R.string.home_health_action_settings)).performClick()
        assertNull(shadowOf(activity).lastRequestedPermission)
        assertAppInfo()
    }
}
