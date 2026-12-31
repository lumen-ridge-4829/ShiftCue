package io.github.lumenridge.shiftcue.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionHealthTest {
    @Test fun onlyMissingBackgroundWithFineLocationGetsOneDirectRequest() {
        val missing = PermissionHealth(checks = listOf(true, false, true, true, true))
        assertEquals(HealthAction.AUTHORIZE, missing.action(1))
        assertEquals("去授权", missing.action(1).label)
        assertEquals(HealthAction.SETTINGS, missing.action(1, backgroundRequested = true))
        assertEquals(HealthAction.SETTINGS, PermissionHealth().action(1))
        assertEquals("去设置", PermissionHealth().action(1).label)
    }

    @Test fun readyItemsUseReviewAndBatteryIsOnlyAdvice() {
        val ready = PermissionHealth(checks = List(5) { true })
        for (index in 0..4) assertEquals("查看", ready.action(index).label)
        assertEquals("去检查", ready.action(5).label)
        assertEquals("查看", ready.copy(batteryExempt = true).action(5).label)
    }
}
