package io.github.lumenridge.shiftcue.domain.calendar

import java.net.URI
import java.time.DayOfWeek
import java.time.LocalDate

enum class HolidayRegion(val asset: String?) {
    CN_MAINLAND("cn-mainland.json"),
    JAPAN("jp.json"),
    CUSTOM_IMPORTED(null),
}

fun validCalendarUrl(value: String): Boolean {
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    val privateParameters = setOf("token", "access_token", "key", "api_key", "apikey", "password", "signature", "sig")
    if (uri.query?.split('&')?.any { it.substringBefore('=').lowercase() in privateParameters } == true) return false
    return uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
        uri.rawUserInfo == null && uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535)
}

enum class CalendarMode {
    CUSTOM_WEEKDAYS,
    CHINA_STATUTORY, // Persisted mode identifier. HolidayRegion selects the actual calendar.
}

enum class DayException {
    SKIP,
    ENABLE,
}

enum class DayStatus {
    WORKDAY,
    DAY_OFF,
    UNKNOWN_YEAR,
}

data class CalendarRules(
    val mode: CalendarMode = CalendarMode.CUSTOM_WEEKDAYS,
    val weekdays: Set<DayOfWeek> = DEFAULT_WEEKDAYS,
    val exceptions: Map<LocalDate, DayException> = emptyMap(),
    val region: HolidayRegion = HolidayRegion.CN_MAINLAND,
    val sourceUrl: String? = null,
) {
    init { require(sourceUrl == null || validCalendarUrl(sourceUrl)) }
}

sealed interface NextWorkday {
    data class Found(val date: LocalDate) : NextWorkday
    data class UnknownYear(val year: Int) : NextWorkday
    data object None : NextWorkday
}

class WorkCalendar(
    val rules: CalendarRules = CalendarRules(),
    val pack: CalendarPack? = null,
) {
    fun dayStatus(date: LocalDate): DayStatus {
        when (rules.exceptions[date]) {
            DayException.SKIP -> return DayStatus.DAY_OFF
            DayException.ENABLE -> return DayStatus.WORKDAY
            null -> Unit
        }

        if (rules.mode == CalendarMode.CUSTOM_WEEKDAYS) {
            return weekdayStatus(date, rules.weekdays)
        }

        val year = pack?.years?.get(date.year) ?: return DayStatus.UNKNOWN_YEAR
        return when (date) {
            in year.holidays -> DayStatus.DAY_OFF
            in year.workdays -> DayStatus.WORKDAY
            else -> weekdayStatus(date, DEFAULT_WEEKDAYS)
        }
    }

    /**
     * Finds the first day eligible for listening in the inclusive range.
     * Missing years remain visible when the range has no eligible day.
     */
    fun nextWorkday(fromInclusive: LocalDate, throughInclusive: LocalDate): NextWorkday {
        var date = fromInclusive
        var firstMissingYear: Int? = null
        while (date <= throughInclusive) {
            when (dayStatus(date)) {
                DayStatus.WORKDAY -> return NextWorkday.Found(date)
                DayStatus.DAY_OFF -> Unit
                DayStatus.UNKNOWN_YEAR -> if (firstMissingYear == null) {
                    firstMissingYear = date.year
                }
            }

            if (date == throughInclusive) break
            date = date.plusDays(1)
        }
        return firstMissingYear?.let { NextWorkday.UnknownYear(it) } ?: NextWorkday.None
    }

    private fun weekdayStatus(date: LocalDate, weekdays: Set<DayOfWeek>): DayStatus =
        if (date.dayOfWeek in weekdays) DayStatus.WORKDAY else DayStatus.DAY_OFF
}

private val DEFAULT_WEEKDAYS = setOf(
    DayOfWeek.MONDAY,
    DayOfWeek.TUESDAY,
    DayOfWeek.WEDNESDAY,
    DayOfWeek.THURSDAY,
    DayOfWeek.FRIDAY,
)
