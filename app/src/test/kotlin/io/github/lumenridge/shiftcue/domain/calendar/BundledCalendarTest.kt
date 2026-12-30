package io.github.lumenridge.shiftcue.domain.calendar

import java.time.DayOfWeek
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class BundledCalendarTest {
    @Test
    fun mainland2026MatchesGazetteHolidayRangesAndAll248WorkingDays() {
        val calendar = bundledCalendar("/cn-mainland.json", HolidayRegion.CN_MAINLAND)
        val holidays = holidayRanges(2026, "01-01" to "01-03", "02-15" to "02-23",
            "04-04" to "04-06", "05-01" to "05-05", "06-19" to "06-21",
            "09-25" to "09-27", "10-01" to "10-07")
        val workdays = dates(2026, "01-04 02-14 02-28 05-09 09-20 10-10")

        val pack = requireNotNull(calendar.pack)
        assertEquals("中国大陆（法定调休）", pack.source)
        assertEquals(workdays, pack.years.getValue(2026).workdays)
        assertEquals(248, checkWholeYear(calendar, 2026, holidays, workdays))
        val adjustment = LocalDate.parse("2026-01-04")
        assertEquals(NextWorkday.Found(adjustment), calendar.nextWorkday(LocalDate.parse("2026-01-01"), adjustment))
    }

    @Test
    fun mainland2027MatchesEveryHolidayAndMakeupDay() {
        val calendar = bundledCalendar("/cn-mainland.json", HolidayRegion.CN_MAINLAND)
        val holidays = holidayRanges(2027, "01-01" to "01-03", "02-05" to "02-13",
            "04-03" to "04-05", "05-01" to "05-05", "10-01" to "10-07") +
            dates(2027, "06-09 09-15")
        val workdays = dates(2027, "01-31 02-14 05-08 09-26 10-09")

        assertEquals(workdays, calendar.pack!!.years.getValue(2027).workdays)
        checkWholeYear(calendar, 2027, holidays, workdays)
    }

    @Test
    fun japanIncludesAllNationalSubstituteAndCitizensHolidays() {
        val calendar = bundledCalendar("/jp.json", HolidayRegion.JAPAN)
        val expected = mapOf(
            2026 to dates(2026, "01-01 01-12 02-11 02-23 03-20 04-29 05-03 05-04 05-05 05-06 " +
                "07-20 08-11 09-21 09-22 09-23 10-12 11-03 11-23"),
            2027 to dates(2027, "01-01 01-11 02-11 02-23 03-21 03-22 04-29 05-03 05-04 05-05 " +
                "07-19 08-11 09-20 09-23 10-11 11-03 11-23"),
        )
        for ((year, holidays) in expected) {
            val entry = calendar.pack!!.years.getValue(year)
            assertEquals(holidays, entry.holidays)
            assertEquals(emptySet<LocalDate>(), entry.workdays)
            checkWholeYear(calendar, year, holidays, emptySet())
        }
    }

    @Test
    fun exceptionsOverrideEachRegionAndAnUncoveredYearStaysUnknown() {
        for (calendar in listOf(
            bundledCalendar("/cn-mainland.json", HolidayRegion.CN_MAINLAND),
            bundledCalendar("/jp.json", HolidayRegion.JAPAN),
        )) {
            val holiday = LocalDate.parse("2027-01-01")
            val weekday = LocalDate.parse("2027-01-04")
            val unknown = LocalDate.parse("2028-01-03")
            val overridden = WorkCalendar(calendar.rules.copy(exceptions = mapOf(
                holiday to DayException.ENABLE, weekday to DayException.SKIP,
            )), calendar.pack)
            assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(holiday))
            assertEquals(DayStatus.WORKDAY, calendar.dayStatus(weekday))
            assertEquals(DayStatus.WORKDAY, overridden.dayStatus(holiday))
            assertEquals(DayStatus.DAY_OFF, overridden.dayStatus(weekday))
            assertEquals(DayStatus.UNKNOWN_YEAR, calendar.dayStatus(unknown))
            assertEquals(NextWorkday.UnknownYear(2028), calendar.nextWorkday(unknown, unknown.plusDays(6)))
        }
    }

    private fun bundledCalendar(resource: String, region: HolidayRegion): WorkCalendar {
        val stream = requireNotNull(javaClass.getResourceAsStream(resource))
        val pack = stream.bufferedReader(Charsets.UTF_8).use { RegionalCalendar.parse(it.readText(), region) }
        assertEquals(setOf(2026, 2027), pack.years.keys)
        // The preset must use its own Monday–Friday default even after switching from a custom week.
        val rules = CalendarRules(mode = CalendarMode.CHINA_STATUTORY, region = region,
            weekdays = setOf(DayOfWeek.SUNDAY))
        return WorkCalendar(rules, pack)
    }

    private fun dates(year: Int, monthDays: String): Set<LocalDate> =
        monthDays.split(' ').map { LocalDate.parse("$year-$it") }.toSet()

    private fun holidayRanges(year: Int, vararg ranges: Pair<String, String>): Set<LocalDate> =
        ranges.flatMap { (first, last) ->
            LocalDate.parse("$year-$first").datesUntil(LocalDate.parse("$year-$last").plusDays(1)).toList()
        }.toSet()

    private fun checkWholeYear(
        calendar: WorkCalendar, year: Int, holidays: Set<LocalDate>, workdays: Set<LocalDate>,
    ): Int {
        val first = LocalDate.of(year, 1, 1)
        var total = 0
        for (offset in 0 until first.lengthOfYear()) {
            val date = first.plusDays(offset.toLong())
            val expected = when {
                date in workdays -> DayStatus.WORKDAY
                date in holidays || date.dayOfWeek.value >= 6 -> DayStatus.DAY_OFF
                else -> DayStatus.WORKDAY
            }
            val actual = calendar.dayStatus(date)
            assertEquals(date.toString(), expected, actual)
            if (actual == DayStatus.WORKDAY) total++
        }
        return total
    }
}
