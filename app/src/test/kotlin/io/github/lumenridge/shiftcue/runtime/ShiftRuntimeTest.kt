package io.github.lumenridge.shiftcue.runtime

import io.github.lumenridge.shiftcue.domain.*
import io.github.lumenridge.shiftcue.domain.calendar.*
import java.io.IOException
import java.time.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class ShiftRuntimeTest {
    private var now = ZonedDateTime.parse("2026-01-05T09:00:00+08:00")
    private val place = PlaceProfile(latitude = 0.0, longitude = 0.0)
    private val fix = GeoFix(0.0, 1.0, 1, 1, 2, false)
    private var config = ShiftCueConfig(place)
    private var state = RunState()
    private var dirty = false
    private var failSave = false
    private var failNotify = false
    private var failCancel = false
    private var allowed = true
    private val notifications = mutableListOf<Boolean>()
    private val events = mutableListOf<LogEvent>()
    private val alarms = mutableMapOf<Alarm, ZonedDateTime>()
    private val port = object : RuntimePort {
        override suspend fun config() = config
        override suspend fun calendar() = WorkCalendar(config.rules.calendar)
        override suspend fun read() = state
        override suspend fun write(value: RunState) {
            if (failSave) throw IOException()
            state = value
        }
        override fun dirty() = dirty
        override fun markDirty(value: Boolean) { dirty = value }
        override fun ready() = allowed
        override fun alarm(kind: Alarm, time: ZonedDateTime?) {
            if (time == null) alarms.remove(kind) else alarms[kind] = time
        }
        override fun notify(config: ShiftCueConfig, day: LocalDate, offDuty: Boolean) {
            val record = if (offDuty) state.departure else state.arrival
            assertEquals(day, record?.day)
            assertFalse(record!!.submitted)
            notifications += offDuty
            if (failNotify) throw SecurityException()
        }
        override fun stop() {}
        override fun cancelNotices() {
            if (failCancel) throw IOException()
            notifications.clear()
        }
        override suspend fun log(event: LogEvent) { events += event }
    }
    private fun runtime() = ShiftRuntime(port) { now }
    private val engine = runtime()

    @Test fun reservationIsDurableBeforeDeliveryAndSurvivesRestartAndToggle() = runBlocking {
        engine.enable()
        assertEquals(place, engine.monitoringPlace())
        assertFalse(engine.onFix(place, fix.copy(mock = true)))
        failNotify = true
        coroutineScope { repeat(4) { launch { engine.onFix(place, fix) } } }
        assertEquals(listOf(false), notifications)
        assertEquals(1, events.count { it == LogEvent.DELIVERY_UNCERTAIN })
        assertFalse(LogEvent.ARRIVAL_SUBMITTED in events)
        assertFalse(state.arrival!!.submitted)
        engine.disable()
        runtime().enable()
        assertNull(runtime().monitoringPlace())
        runtime().onFix(place, fix)
        assertTrue(notifications.isEmpty())
    }

    @Test fun permissionAndEmptyPlaceBlockStartupAndRevocationStopsMonitoring() = runBlocking {
        config = ShiftCueConfig()
        assertTrue(runCatching { engine.enable() }.isFailure)
        config = ShiftCueConfig(place)
        allowed = false
        assertTrue(runCatching { engine.enable() }.isFailure)
        assertFalse(state.enabled)
        allowed = true
        engine.enable()
        allowed = false
        assertNull(engine.monitoringPlace())
        engine.recover()
        assertEquals(now.plusMinutes(10), alarms[Alarm.START])
        assertEquals(now.plusMinutes(90), alarms[Alarm.END])
        allowed = true
        runtime().recover()
        assertEquals(now, alarms[Alarm.START])
        assertEquals(now.plusMinutes(90), alarms[Alarm.END])
        now = now.plusMinutes(90)
        assertNull(engine.monitoringPlace())
        engine.recover()
        assertEquals(now.plusDays(1).withHour(9).withMinute(0), alarms[Alarm.START])
    }

    @Test fun firstClickWinsAndOnlyManualCorrectionMovesDue() = runBlocking {
        engine.enable()
        engine.formalClick(now.toLocalDate())
        assertNull(state.start)
        engine.onFix(place, fix)
        assertTrue(state.arrival!!.submitted)
        engine.formalClick(now.toLocalDate().minusDays(1))
        assertNull(state.start)
        engine.formalClick(now.toLocalDate())
        now = now.plusMinutes(30)
        runtime().formalClick(now.toLocalDate())
        assertEquals(now.withHour(18).withMinute(0), alarms[Alarm.DUE])
        engine.correct(LocalTime.of(9, 15))
        assertTrue(state.start!!.manual)
        val corrected = now.withHour(18).withMinute(15)
        assertEquals(corrected, alarms[Alarm.DUE])
        now = now.withHour(18).withMinute(0)
        engine.departureAlarm()
        assertEquals(listOf(false), notifications)
        now = corrected
        engine.departureAlarm()
        runtime().departureAlarm()
        assertEquals(listOf(false, true), notifications)
        assertEquals(1, events.count { it == LogEvent.ARRIVAL_SUBMITTED })
        assertEquals(1, events.count { it == LogEvent.DEPARTURE_SUBMITTED })
        assertTrue(state.departure!!.submitted)
        assertFalse(Alarm.DUE in alarms)
    }

    @Test fun manualStartWithoutNotificationCanExpireAcrossMidnight() = runBlocking {
        engine.enable()
        now = now.withHour(15)
        engine.correct(LocalTime.of(15, 0))
        assertNull(state.arrival)
        assertFalse(Alarm.DUE in alarms)
        now = now.plusHours(10)
        runtime().recover()
        engine.departureAlarm()
        assertTrue(notifications.isEmpty())
    }

    @Test fun failedReservationDoesNotPostAndDisableFailureIsCompensated() = runBlocking {
        engine.enable()
        engine.correct(now.toLocalTime())
        failSave = true
        assertTrue(runCatching { engine.onFix(place, fix) }.isFailure)
        assertTrue(notifications.isEmpty())
        assertTrue(runCatching { engine.disable() }.isFailure)
        assertTrue(dirty)
        assertTrue(alarms.isEmpty())
        failSave = false
        runtime().recover()
        assertFalse(state.enabled)
        assertNull(state.start)
        assertFalse(dirty)
        assertTrue(alarms.isEmpty())
    }

    @Test fun failedSystemCleanupIsRetriedEvenIfDisabledWasSaved() = runBlocking {
        engine.enable()
        engine.onFix(place, fix)
        failCancel = true
        assertTrue(runCatching { engine.disable() }.isFailure)
        assertFalse(state.enabled)
        assertTrue(dirty)
        failCancel = false
        runtime().recover()
        assertFalse(dirty)
        assertTrue(notifications.isEmpty())
        assertNotNull(state.arrival)
    }

    @Test fun recoveryRecomputesZoneAndOffDutyWithoutAnyLocationRestart() = runBlocking {
        now = now.withHour(8)
        engine.enable()
        engine.correct(now.toLocalTime())
        now = now.withZoneSameInstant(ZoneOffset.ofHours(7))
        alarms.clear()
        runtime().recover()
        assertEquals(now.withHour(9), alarms[Alarm.START])
        assertEquals(now.withHour(18), alarms[Alarm.DUE])
        engine.update { config = config.copy(rules = RuleProfile(offDutyEnabled = false)) }
        assertNull(state.start)
        assertFalse(Alarm.DUE in alarms)
        now = now.withHour(19)
        engine.departureAlarm()
        assertTrue(notifications.isEmpty())
    }

    @Test fun zeroDurationAndNotifyFailureNeverCauseRepeat() = runBlocking {
        config = config.copy(rules = RuleProfile(workDurationMinutes = 0, useEarliestFloor = false))
        engine.enable()
        failNotify = true
        engine.correct(now.toLocalTime())
        assertFalse(state.departure!!.submitted)
        runtime().recover()
        runtime().departureAlarm()
        assertEquals(listOf(true), notifications)
    }

    @Test fun nextYearWithoutPackCannotFireUntilAnExceptionIsAdded() = runBlocking {
        config = config.copy(rules = RuleProfile(calendar = CalendarRules(mode = CalendarMode.CHINA_STATUTORY)))
        engine.enable()
        assertTrue(alarms.isEmpty())
        assertNull(engine.monitoringPlace())
        engine.update {
            config = config.copy(rules = RuleProfile(calendar = CalendarRules(
                mode = CalendarMode.CHINA_STATUTORY, exceptions = mapOf(now.toLocalDate() to DayException.ENABLE),
            )))
        }
        assertEquals(now, alarms[Alarm.START])
    }

    @Test fun temporaryLocationLossStillHasAFutureWakeWithoutOpeningTheApp() = runBlocking {
        engine.enable()
        allowed = false
        runtime().recover()
        now = requireNotNull(alarms[Alarm.START])
        allowed = true
        assertEquals(place, runtime().monitoringPlace())
        allowed = false
        now = now.withHour(10).withMinute(25)
        runtime().recover()
        assertEquals(now.plusDays(1).withHour(9).withMinute(0), alarms[Alarm.START])
        now = requireNotNull(alarms[Alarm.START])
        allowed = true
        assertEquals(place, runtime().monitoringPlace())
    }
}
