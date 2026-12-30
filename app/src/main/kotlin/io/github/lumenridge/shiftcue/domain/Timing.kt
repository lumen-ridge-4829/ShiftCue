package io.github.lumenridge.shiftcue.domain

import java.time.LocalTime
import java.time.ZonedDateTime

fun RuleProfile.inWindow(time: LocalTime) = time >= windowStart && time < windowEnd

fun RuleProfile.due(opened: ZonedDateTime): ZonedDateTime {
    val elapsed = opened.plusMinutes(workDurationMinutes.toLong())
    val floor = opened.toLocalDate().atTime(earliestOffDutyTime).atZone(opened.zone)
    return if (useEarliestFloor && floor.isAfter(elapsed)) floor else elapsed
}
