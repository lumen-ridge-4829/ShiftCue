package io.github.lumenridge.shiftcue.ui

import io.github.lumenridge.shiftcue.R
import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionHealthTest {
    @Test fun onlyMissingBackgroundWithFineLocationGetsOneDirectRequest() {
        val missing = PermissionHealth(checks = listOf(true, false, true, true, true))
        assertEquals(HealthAction.AUTHORIZE, missing.action(1))
        assertEquals(R.string.home_health_action_authorize, missing.action(1).label)
        assertEquals(HealthAction.SETTINGS, missing.action(1, backgroundRequested = true))
        assertEquals(HealthAction.SETTINGS, PermissionHealth().action(1))
        assertEquals(R.string.home_health_action_settings, PermissionHealth().action(1).label)
    }

    @Test fun readyItemsUseReviewAndBatteryIsOnlyAdvice() {
        val ready = PermissionHealth(checks = List(5) { true })
        for (index in 0..4) assertEquals(R.string.home_health_action_review, ready.action(index).label)
        assertEquals(R.string.home_health_action_check, ready.action(5).label)
        assertEquals(R.string.home_health_action_review, ready.copy(batteryExempt = true).action(5).label)
    }
}
