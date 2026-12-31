package io.github.lumenridge.shiftcue.runtime

import io.github.lumenridge.shiftcue.domain.*
import io.github.lumenridge.shiftcue.domain.calendar.*
import java.time.*

data class Delivery(val day: LocalDate, val at: Instant, val submitted: Boolean)
data class Start(val day: LocalDate, val at: Instant, val manual: Boolean)
data class RunState(
    val enabled: Boolean = false,
    val arrival: Delivery? = null,
    val departure: Delivery? = null,
    val start: Start? = null,
)

enum class Alarm { START, END, DUE }

interface RuntimePort {
    suspend fun config(): ShiftCueConfig
    suspend fun calendar(): WorkCalendar
    suspend fun read(): RunState
    suspend fun write(value: RunState)
    fun dirty(): Boolean
    fun markDirty(value: Boolean)
    fun ready(): Boolean
    fun alarm(kind: Alarm, time: ZonedDateTime?)
    fun stop()
    fun notify(config: ShiftCueConfig, day: LocalDate, offDuty: Boolean)
    fun cancelNotices()
    suspend fun log(event: LogEvent)
}

fun nextWindow(now: ZonedDateTime, rules: RuleProfile, calendar: WorkCalendar, state: RunState): ZonedDateTime? {
    val today = now.toLocalDate()
    val first = if (now.toLocalTime() >= rules.windowEnd || state.arrival?.day == today)
        today.plusDays(1) else today
    val next = calendar.nextWorkday(first, first.plusYears(1)) as? NextWorkday.Found
    val date = next?.date ?: calendar.rules.exceptions.filterValues { it == DayException.ENABLE }
        .keys.filter { it >= first }.minOrNull() ?: return null
    val start = date.atTime(rules.windowStart).atZone(now.zone)
    return if (now.isBefore(start)) start else now
}

fun RunState.pendingDue(now: ZonedDateTime, rules: RuleProfile): ZonedDateTime? {
    val opened = start ?: return null
    if (!enabled || !rules.offDutyEnabled || opened.day != now.toLocalDate() ||
        departure?.day == opened.day) return null
    return rules.due(opened.at.atZone(now.zone)).takeIf { it.toLocalDate() == opened.day }
}
