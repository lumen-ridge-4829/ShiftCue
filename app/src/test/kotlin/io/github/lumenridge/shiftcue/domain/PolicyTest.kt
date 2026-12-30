package io.github.lumenridge.shiftcue.domain

import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class PolicyTest {
    @Test fun blankAndInvalidLocationsCannotBeEnabled() {
        assertFalse(ShiftCueConfig().place.configured)
        for (input in listOf("0", "1 2 3", "91,0", "0,-181", "NaN,0", "1,,2", "Infinity,0")) {
            assertNull(input, parseCoordinates(input))
        }
        for (input in listOf(" -90,180 ", "-90， 180", "-90   +180")) {
            assertEquals(-90.0 to 180.0, parseCoordinates(input))
        }
        assertTrue(PlaceProfile(latitude = 0.0, longitude = 0.0).configured)
        assertThrows(IllegalArgumentException::class.java) { PlaceProfile(latitude = 0.0) }
        assertThrows(IllegalArgumentException::class.java) { PlaceProfile(latitude = Double.NaN, longitude = 0.0) }
    }

    @Test fun onlyFreshReliableFixesWithinTheUncertaintyMarginCount() {
        val place = PlaceProfile(latitude = 0.0, longitude = 0.0)
        val edge = GeoFix(100.0, 100.0, 1, 1, 60_000_000_001, false)
        assertTrue(place.contains(edge))
        for (bad in listOf(
            edge.copy(mock = true), edge.copy(subscribedNanos = 2),
            edge.copy(nowNanos = 60_000_000_002), edge.copy(elapsedNanos = edge.nowNanos + 1),
            edge.copy(accuracyMeters = 100.1), edge.copy(accuracyMeters = Double.NaN),
            edge.copy(distanceMeters = -0.1), edge.copy(accuracyMeters = -1.0),
            edge.copy(distanceMeters = 100.1),
        )) assertFalse(place.contains(bad))
        assertFalse(PlaceProfile().contains(edge))
        assertTrue(place.copy(conservativeMode = false).contains(edge.copy(distanceMeters = 200.0)))
        assertFalse(place.copy(conservativeMode = false).contains(edge.copy(distanceMeters = 201.0)))
        for (radius in listOf(49, 1001)) assertThrows(IllegalArgumentException::class.java) {
            place.copy(radiusMeters = radius)
        }
        for (accuracy in listOf(19, 301)) assertThrows(IllegalArgumentException::class.java) {
            place.copy(maxAccuracyMeters = accuracy)
        }
    }

    @Test fun windowIsHalfOpenAndRequiresFiveMinutes() {
        val rules = RuleProfile(windowEnd = LocalTime.of(9, 5))
        assertFalse(rules.inWindow(LocalTime.of(8, 59, 59)))
        assertTrue(rules.inWindow(LocalTime.of(9, 0)))
        assertTrue(rules.inWindow(LocalTime.of(9, 4, 59)))
        assertFalse(rules.inWindow(LocalTime.of(9, 5)))
        for (time in listOf("08:55", "09:00", "09:04")) {
            assertThrows(IllegalArgumentException::class.java) { rules.copy(windowEnd = LocalTime.parse(time)) }
        }
    }

    @Test fun elapsedHoursAndLocalFloorAreIndependentEvenAcrossDst() {
        val start = ZonedDateTime.parse("2026-03-08T00:30:00-05:00[America/New_York]")
        assertEquals("18:00", RuleProfile().due(start).toLocalTime().toString())
        val free = RuleProfile(useEarliestFloor = false)
        assertEquals("10:30", free.due(start).toLocalTime().toString())
        assertEquals(start, free.copy(workDurationMinutes = 0).due(start))
        val late = start.withHour(12)
        assertEquals(late.plusHours(9), RuleProfile().due(late))
        assertEquals(late.toLocalDate().plusDays(1), free.copy(workDurationMinutes = 960).due(late).toLocalDate())
        for (minutes in listOf(-1, 961)) assertThrows(IllegalArgumentException::class.java) {
            free.copy(workDurationMinutes = minutes)
        }
    }
}
