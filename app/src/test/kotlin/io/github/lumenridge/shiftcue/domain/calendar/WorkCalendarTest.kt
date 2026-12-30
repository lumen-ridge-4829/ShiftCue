package io.github.lumenridge.shiftcue.domain.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkCalendarTest {
    @Test
    fun defaultCustomWeekdaysFollowMondayThroughFriday() {
        val calendar = WorkCalendar()

        assertEquals(DayStatus.WORKDAY, calendar.dayStatus(date("2026-01-02")))
        assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(date("2026-01-03")))
    }

    @Test
    fun explicitWeekdaysReplaceTheDefaultSelection() {
        val calendar = WorkCalendar(CalendarRules(weekdays = setOf(DayOfWeek.SATURDAY)))

        assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(date("2026-01-02")))
        assertEquals(DayStatus.WORKDAY, calendar.dayStatus(date("2026-01-03")))
    }

    @Test
    fun exceptionsOverrideBothCalendarModes() {
        val holidays = CalendarPackParser.parseText(
            """
            formatVersion=1
            version=fixture
            year=2026
            holiday=2026-01-02
            workday=2026-01-03
            """.trimIndent(),
        )
        val rules = CalendarRules(
            exceptions = mapOf(
                date("2026-01-02") to DayException.ENABLE,
                date("2026-01-03") to DayException.SKIP,
                date("2027-01-01") to DayException.SKIP,
                date("2027-01-03") to DayException.ENABLE,
            ),
        )

        val custom = WorkCalendar(rules.copy(weekdays = setOf(DayOfWeek.SATURDAY)), holidays)
        val statutory = WorkCalendar(rules.copy(mode = CalendarMode.CHINA_STATUTORY), holidays)
        for (calendar in listOf(custom, statutory)) {
            assertEquals(DayStatus.WORKDAY, calendar.dayStatus(date("2026-01-02")))
            assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(date("2026-01-03")))
            assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(date("2027-01-01")))
            assertEquals(DayStatus.WORKDAY, calendar.dayStatus(date("2027-01-03")))
        }
    }

    @Test
    fun nextWorkdaySkipsNonWorkingDaysAndIncludesSearchBoundaries() {
        val calendar = WorkCalendar()
        val saturday = date("2026-01-03")
        val sunday = date("2026-01-04")
        val monday = date("2026-01-05")

        assertEquals(NextWorkday.None, calendar.nextWorkday(saturday, sunday))
        assertEquals(NextWorkday.Found(monday), calendar.nextWorkday(saturday, monday))
        assertEquals(NextWorkday.Found(monday), calendar.nextWorkday(monday, monday))
    }

    @Test
    fun statutorySearchReportsMissingDataAndCanFindAnExplicitEnable() {
        val first = date("2027-01-01")
        val enabled = date("2027-01-04")
        val calendar = WorkCalendar(
            CalendarRules(
                mode = CalendarMode.CHINA_STATUTORY,
                exceptions = mapOf(enabled to DayException.ENABLE),
            ),
        )

        assertEquals(DayStatus.UNKNOWN_YEAR, calendar.dayStatus(first))
        assertEquals(
            NextWorkday.UnknownYear(2027),
            calendar.nextWorkday(first, enabled.minusDays(1)),
        )
        assertEquals(NextWorkday.Found(enabled), calendar.nextWorkday(first, enabled))
    }

    private fun date(value: String): LocalDate = LocalDate.parse(value)
}
