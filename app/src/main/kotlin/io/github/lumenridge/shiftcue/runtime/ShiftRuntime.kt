package io.github.lumenridge.shiftcue.runtime

import io.github.lumenridge.shiftcue.domain.*
import io.github.lumenridge.shiftcue.domain.calendar.DayStatus
import java.time.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One instance per process. Every system entry point goes through this lock. */
class ShiftRuntime(private val port: RuntimePort, private val clock: () -> ZonedDateTime = { ZonedDateTime.now() }) {
    private val mutex = Mutex()
    private suspend fun <T> serial(block: suspend () -> T) =
        withContext(Dispatchers.IO) { mutex.withLock { withContext(NonCancellable) { block() } } }

    suspend fun log(event: LogEvent) = withContext(Dispatchers.IO) {
        try { port.log(event) } catch (_: Exception) { /* Diagnostics cannot block cancellation. */ }
    }

    suspend fun enable() = serial {
        if (port.dirty()) cancel()
        require(port.config().place.configured)
        check(port.ready())
        port.write(port.read().copy(enabled = true))
        try {
            schedule()
        } catch (failure: Exception) {
            cancel()
            throw failure
        }
    }

    suspend fun disable() = serial { cancel() }

    // Keep a second durable intent to stop until BOTH system cleanup and DataStore succeed.
    private suspend fun cancel() {
        var failure: Exception? = null
        suspend fun attempt(action: suspend () -> Unit) {
            try { action() } catch (e: Exception) { failure = e }
        }
        attempt { port.markDirty(true) }
        attempt { port.write(port.read().copy(enabled = false, start = null)) }
        Alarm.entries.forEach { attempt { port.alarm(it, null) } }
        attempt { port.stop() }
        attempt { port.cancelNotices() }
        failure?.let {
            log(LogEvent.STOP_PENDING)
            throw it
        }
        port.markDirty(false)
        log(LogEvent.DISABLED)
    }

    suspend fun recover() = serial {
        if (port.dirty()) cancel() else schedule()
    }

    suspend fun update(change: suspend () -> Unit) = serial {
        if (port.dirty()) cancel()
        change()
        val state = port.read()
        val config = port.config()
        if (state.enabled && !config.place.configured) cancel()
        else {
            if (!config.rules.offDutyEnabled && state.start != null) port.write(state.copy(start = null))
            schedule()
        }
    }

    private suspend fun schedule() {
        val state = port.read()
        val now = clock()
        val config = port.config()
        val active = state.enabled && config.place.configured
        val ready = active && port.ready()
        val next = if (active) {
            val calendar = port.calendar()
            val start = nextWindow(now, config.rules, calendar, state)
            // A temporary provider outage must not silently erase all future workdays.
            // Do not re-arm an immediate START while the provider is still unavailable.
            if (!ready && start == now) nextWindow(now.plusMinutes(10), config.rules, calendar, state)
            else start
        } else null
        if (next != now) port.stop()
        // A recovery broadcast only schedules alarms. The exact START alarm owns FGS startup.
        port.alarm(Alarm.END, next?.toLocalDate()?.atTime(config.rules.windowEnd)?.atZone(now.zone))
        port.alarm(Alarm.START, next)
        planDeparture(state, config, now)
        if (state.enabled) log(if (ready) LogEvent.RESCHEDULED else LogEvent.MONITOR_PAUSED)
    }

    private suspend fun eligible(state: RunState, config: ShiftCueConfig, now: ZonedDateTime): Boolean {
        if (!state.enabled || !config.place.configured || state.arrival?.day == now.toLocalDate() ||
            !config.rules.inWindow(now.toLocalTime()) ||
            port.calendar().dayStatus(now.toLocalDate()) != DayStatus.WORKDAY) return false
        if (port.ready()) return true
        log(LogEvent.PERMISSION_REVOKED)
        return false
    }

    suspend fun monitoringPlace(): PlaceProfile? = serial {
        if (port.dirty()) { cancel(); return@serial null }
        val config = port.config()
        val state = port.read()
        config.place.takeIf { eligible(state, config, clock()) }
    }

    suspend fun onFix(place: PlaceProfile, fix: GeoFix): Boolean = serial {
        if (port.dirty()) { cancel(); return@serial true }
        val state = port.read()
        val config = port.config()
        val now = clock()
        if (!eligible(state, config, now)) return@serial true
        if (config.place != place || !place.contains(fix)) return@serial false
        deliver(state, config, now, false)
        schedule()
        true
    }

    private suspend fun deliver(state: RunState, config: ShiftCueConfig, now: ZonedDateTime, offDuty: Boolean) {
        val pending = Delivery(now.toLocalDate(), now.toInstant(), false)
        fun record(event: Delivery) = if (offDuty) state.copy(departure = event) else state.copy(arrival = event)
        port.write(record(pending))
        try {
            port.notify(config, pending.day, offDuty)
            port.write(record(pending.copy(submitted = true)))
            log(if (offDuty) LogEvent.DEPARTURE_SUBMITTED else LogEvent.ARRIVAL_SUBMITTED)
        } catch (_: Exception) {
            log(LogEvent.DELIVERY_UNCERTAIN)
        }
    }

    suspend fun formalClick(day: LocalDate) = serial {
        if (port.dirty()) { cancel(); return@serial }
        val now = clock()
        val state = port.read()
        val config = port.config()
        if (!state.enabled || !config.rules.offDutyEnabled || day != now.toLocalDate() ||
            state.arrival?.day != day || state.start?.day == day || state.departure?.day == day) return@serial
        setStart(state, config, now, now, false)
    }

    suspend fun correct(time: LocalTime) = serial {
        if (port.dirty()) { cancel(); return@serial }
        val now = clock()
        val state = port.read()
        val config = port.config()
        val opened = now.toLocalDate().atTime(time).atZone(now.zone)
        require(!opened.isAfter(now) && state.enabled && config.rules.offDutyEnabled &&
            state.departure?.day != now.toLocalDate())
        setStart(state, config, now, opened, true)
    }

    private suspend fun setStart(
        state: RunState, config: ShiftCueConfig, now: ZonedDateTime, opened: ZonedDateTime, manual: Boolean,
    ) {
        val updated = state.copy(start = Start(now.toLocalDate(), opened.toInstant(), manual))
        port.write(updated)
        port.alarm(Alarm.DUE, null)
        planDeparture(updated, config, now)
        log(if (manual) LogEvent.START_CORRECTED else LogEvent.ARRIVAL_CLICKED)
    }

    suspend fun departureAlarm() = serial {
        if (port.dirty()) cancel() else planDeparture(port.read(), port.config(), clock())
    }

    private suspend fun planDeparture(state: RunState, config: ShiftCueConfig, now: ZonedDateTime) {
        val due = state.pendingDue(now, config.rules)
        if (state.enabled && state.start?.day == now.toLocalDate() && due == null &&
            state.departure?.day != now.toLocalDate() && config.rules.offDutyEnabled) {
            log(LogEvent.DEPARTURE_EXPIRED)
        }
        when {
            due == null -> port.alarm(Alarm.DUE, null)
            due.isAfter(now) -> port.alarm(Alarm.DUE, due)
            else -> {
                port.alarm(Alarm.DUE, null)
                deliver(state, config, now, true)
            }
        }
    }
}
