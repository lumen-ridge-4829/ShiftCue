package io.github.lumenridge.shiftcue.platform

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReminderClickTest {
    private val day = LocalDate.of(2030, 1, 14)

    @Test fun onlySuccessfulFormalArrivalStartsTimingAfterOpening() = runBlocking {
        for (kind in ReminderKind.entries) {
            for (success in listOf(true, false)) {
                val calls = mutableListOf<String>()
                handleReminderClick(kind, day, day, openTarget = {
                    calls += "open"
                    success
                }, recordArrival = { calls += "record" })
                val expected = if (kind == ReminderKind.ARRIVAL && success) listOf("open", "record") else listOf("open")
                assertEquals("$kind success=$success", expected, calls)
            }
        }
    }

    @Test fun dateChangeInEitherDirectionExpiresTheTap() = runBlocking {
        for (today in listOf(day.minusDays(1), day.plusDays(1))) {
            for (kind in ReminderKind.entries) {
                handleReminderClick(kind, day, today, { error("expired tap opened target") }, { error("expired tap changed state") })
            }
        }
    }

    @Test fun eachNotificationHasAnIndependentId() {
        val ids = buildSet {
            add(ReminderNotifications.MONITOR_ID)
            for (offDuty in listOf(false, true)) {
                for (test in listOf(false, true)) add(ReminderKind.of(offDuty, test).notificationId)
            }
        }
        assertEquals(5, ids.size)
    }
}
