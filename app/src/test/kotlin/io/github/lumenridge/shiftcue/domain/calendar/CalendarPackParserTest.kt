package io.github.lumenridge.shiftcue.domain.calendar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CalendarPackParserTest {
    @Test
    fun jsonAndTextImportTheSameMultiYearPack() {
        val json = CalendarPackParser.parseJson(
            """
            {
              "formatVersion": 1,
              "version": "fixture.1",
              "source": "示例: \"日期资料\"",
              "years": [
                {"year": 2027, "holidays": ["2027-01-01"], "workdays": ["2027-01-02"]},
                {"year": 2028, "holidays": ["2028-02-29"], "workdays": []}
              ]
            }
            """.trimIndent(),
        )
        val text = CalendarPackParser.parseText(
            """
            # 日历示例
            formatVersion=1
            version=fixture.1
            source=示例: "日期资料"

            year=2027
            holiday=2027-01-01
            workday=2027-01-02

            year=2028
            holiday=2028-02-29
            """.trimIndent(),
        )

        assertEquals("fixture.1", json.version)
        assertEquals(setOf(2027, 2028), json.years.keys)
        assertEquals(setOf(LocalDate.parse("2028-02-29")), json.years.getValue(2028).holidays)
        assertEquals(json, text)
    }

    @Test
    fun importReplacesOnlyTheYearsPresentInTheNewPackAndCanBePersisted() {
        val original = CalendarPackParser.parseText(
            """
            formatVersion=1
            version=original
            year=2026
            holiday=2026-01-01
            year=2027
            holiday=2027-01-01
            """.trimIndent(),
        )
        val newer = CalendarPackParser.parseText(
            """
            formatVersion=1
            version=newer
            source=示例
            year=2027
            workday=2027-01-02
            year=2028
            """.trimIndent(),
        )

        val merged = original.mergedWith(newer)
        val restored = CalendarPackParser.parseJson(CalendarPackParser.toJson(merged))

        assertEquals(merged, restored)
        assertEquals("newer", restored.version)
        assertEquals("示例", restored.source)
        assertEquals(setOf(2026, 2027, 2028), restored.years.keys)
        assertEquals(original.years[2026], restored.years[2026])
        assertEquals(newer.years[2027], restored.years[2027])
        assertEquals(newer.years[2028], restored.years[2028])
    }

    @Test
    fun jsonRejectsMalformedOrAmbiguousCalendarData() {
        val invalidYears = listOf(
            "",
            """{"year":"2027","holidays":[],"workdays":[]}""",
            """{"year":2027,"holidays":["2027-02-29"],"workdays":[]}""",
            """{"year":2027,"holidays":["2027-1-01"],"workdays":[]}""",
            """{"year":2027,"holidays":[],"workdays":["2028-01-01"]}""",
            """{"year":2027,"holidays":["2027-01-01","2027-01-01"],"workdays":[]}""",
            """{"year":2027,"holidays":["2027-01-01"],"workdays":["2027-01-01"]}""",
            """{"year":2027,"holidays":[],"workdays":[],"extra":[]}""",
            """{"year":2027,"holidays":[],"workdays":[],"workday\u0073":[]}""",
            """{"year":2027,"holidays":[],"workdays":[]},{"year":2027,"holidays":[],"workdays":[]}""",
        )
        for (yearData in invalidYears) {
            assertThrows(yearData, CalendarPackFormatException::class.java) {
                CalendarPackParser.parseJson(
                    """{"formatVersion":1,"version":"fixture","years":[$yearData]}""",
                )
            }
        }

        val unsupportedVersion = """{"formatVersion":2,"version":"fixture","years":[]}"""
        assertThrows(CalendarPackFormatException::class.java) {
            CalendarPackParser.parseJson(unsupportedVersion)
        }
    }

    @Test
    fun textRejectsMalformedOrAmbiguousCalendarData() {
        val invalidBodies = listOf(
            "",
            "holiday=2027-01-01",
            "year=2027\nyear=2027",
            "year=2027\nholiday=2027-02-29",
            "year=2027\nworkday=2028-01-01",
            "year=2027\nworkday=2027-01-01\nworkday=2027-01-01",
            "year=2027\nholiday=2027-01-01\nworkday=2027-01-01",
            "year=2027\nworkday: 2027-01-01",
        )
        for (body in invalidBodies) {
            assertThrows(body, CalendarPackFormatException::class.java) {
                CalendarPackParser.parseText("formatVersion=1\nversion=fixture\n$body")
            }
        }
        assertThrows(CalendarPackFormatException::class.java) {
            CalendarPackParser.parseText("formatVersion=1\nversion=first\nversion=second\nyear=2027")
        }
    }
}
