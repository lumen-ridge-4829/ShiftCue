package io.github.lumenridge.shiftcue.domain.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BundledCalendarTest {
    @Test
    fun bundledCalendarMatchesTheStateCouncilGazette() {
        val pack = readBundledCalendar()
        val calendar2026 = pack.years.getValue(2026)
        val holidayRanges = listOf(
            "2026-01-01" to "2026-01-03",
            "2026-02-15" to "2026-02-23",
            "2026-04-04" to "2026-04-06",
            "2026-05-01" to "2026-05-05",
            "2026-06-19" to "2026-06-21",
            "2026-09-25" to "2026-09-27",
            "2026-10-01" to "2026-10-07",
        )
        val holidays = holidayRanges.flatMap { (first, last) ->
            LocalDate.parse(first).datesUntil(LocalDate.parse(last).plusDays(1)).toList()
        }.toSet()
        val workdays = setOf(
            "2026-01-04", "2026-02-14", "2026-02-28", "2026-05-09", "2026-09-20", "2026-10-10",
        ).map(LocalDate::parse).toSet()

        assertEquals(holidays, calendar2026.holidays)
        assertEquals(workdays, calendar2026.workdays)
        assertEquals(
            "https://www.gov.cn/gongbao/2025/issue_12406/material/gwygb202532.pdf#page=18",
            pack.source,
        )
    }

    @Test
    fun statutoryCalendarUsesAdjustmentsAndItsOwnWeekdayBaseline() {
        val calendar = WorkCalendar(
            CalendarRules(mode = CalendarMode.CHINA_STATUTORY, weekdays = setOf(DayOfWeek.SUNDAY)),
            readBundledCalendar(),
        )
        val newYear = LocalDate.parse("2026-01-01")
        val adjustment = LocalDate.parse("2026-01-04")

        assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(LocalDate.parse("2026-01-02")))
        assertEquals(DayStatus.WORKDAY, calendar.dayStatus(adjustment))
        assertEquals(DayStatus.WORKDAY, calendar.dayStatus(LocalDate.parse("2026-01-05")))
        assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(LocalDate.parse("2026-01-11")))
        assertEquals(NextWorkday.Found(adjustment), calendar.nextWorkday(newYear, adjustment))
    }

    private fun readBundledCalendar(): CalendarPack {
        val stream = requireNotNull(javaClass.getResourceAsStream("/calendar/china-mainland.json"))
        return stream.bufferedReader(Charsets.UTF_8).use { CalendarPackParser.parseJson(it.readText()) }
    }
}
