package io.github.lumenridge.shiftcue.platform

import io.github.lumenridge.shiftcue.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class LocationProbeTest {
    private val second = 1_000_000_000L
    private val now = 100 * second

    @Test fun comparesSubscriptionAndFixInMonotonicNanoseconds() {
        assertEquals(ProbeKind.LIVE, probeKind(now, now, now, false))
        assertEquals(ProbeKind.CACHED, probeKind(now - 1, now, now, false))
        assertEquals(ProbeKind.CACHED, probeKind(now, null, now, false))
    }

    @Test fun cachedFixCanExpireDuringWait() {
        val fix = now - 60 * second
        assertEquals(ProbeKind.CACHED, probeKind(fix, null, now, false))
        assertEquals(ProbeKind.STALE, probeKind(fix, null, now + 1, false))
        assertEquals(ProbeKind.STALE, probeKind(fix, fix, now + 1, false))
    }

    @Test fun rejectsMocksAndInconsistentTimestamps() {
        assertEquals(ProbeKind.MOCK, probeKind(now, now, now, true))
        assertEquals(ProbeKind.MOCK, probeKind(now, null, now, true))
        assertEquals(ProbeKind.INVALID, probeKind(now + 1, now, now, false))
        assertEquals(ProbeKind.INVALID, probeKind(0, null, now, false))
    }

    @Test fun resultDoesNotPrintCoordinates() {
        val fix = ProbeResult.Fix(0.123456, 0.654321, R.string.logs_provider_gps, 8.0, null, false, 1.0)
        assertFalse(fix.toString().contains("0.123456"))
        assertFalse(fix.toString().contains("0.654321"))
    }
}
