package io.github.lumenridge.shiftcue.domain.calendar

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class RegionalCalendarTest {
    private val sample = """
        {
          "schemaVersion": 1,
          "region": "CN_MAINLAND",
          "displayName": "资料: \"示例\"",
          "updatedAt": "2028-01-01",
          "years": [2028, 2029],
          "holidays": ["2028-02-29", "2029-01-01"],
          "extraWorkdays": ["2028-02-29"]
        }
    """.trimIndent()

    @Test
    fun groupsDatesAndPersistsWorkdayPrecedenceThroughTheExistingStorageFormat() {
        val pack = RegionalCalendar.parse("\uFEFF$sample", HolidayRegion.CN_MAINLAND)
        val overlap = LocalDate.parse("2028-02-29")
        assertEquals("资料: \"示例\"", pack.source)
        assertEquals("2028-01-01", pack.version)
        assertEquals(setOf(2028, 2029), pack.years.keys)
        assertEquals(CalendarYear(emptySet(), setOf(overlap)), pack.years.getValue(2028))
        assertEquals(CalendarYear(setOf(LocalDate.parse("2029-01-01")), emptySet()), pack.years.getValue(2029))
        val restored = CalendarPackParser.parseJson(CalendarPackParser.toJson(pack))
        assertEquals(pack, restored)
        val calendar = WorkCalendar(CalendarRules(mode = CalendarMode.CHINA_STATUTORY), restored)
        assertEquals(DayStatus.WORKDAY, calendar.dayStatus(overlap))
    }

    @Test
    fun acceptsEitherStandardRegionForCustomImportsAndRequiresMatchingPresets() {
        val japan = sample.replace("CN_MAINLAND", "JP").replace("""["2028-02-29"]""", "[]")
        for ((text, region) in listOf(sample to HolidayRegion.CN_MAINLAND, japan to HolidayRegion.JAPAN)) {
            assertEquals(RegionalCalendar.parse(text, region), RegionalCalendar.parse(text, HolidayRegion.CUSTOM_IMPORTED))
        }
        assertThrows(CalendarPackFormatException::class.java) { RegionalCalendar.parse(sample, HolidayRegion.JAPAN) }
        assertThrows(CalendarPackFormatException::class.java) { RegionalCalendar.parse(japan, HolidayRegion.CN_MAINLAND) }
    }

    @Test
    fun rejectsMalformedIncompleteOrAmbiguousInput() {
        val badValues = listOf(
            """"schemaVersion": 1""" to """"schemaVersion": 2""",
            """"schemaVersion": 1""" to """"schemaVersion": "1"""",
            """"schemaVersion": 1""" to """"schemaVersion": 1.0""",
            """"region": "CN_MAINLAND"""" to """"region": null""",
            "CN_MAINLAND" to "CUSTOM_IMPORTED",
            "CN_MAINLAND" to "JAPAN",
            """"years":""" to """"other":""",
            """"years":""" to """"extra": [], "years":""",
            """"years":""" to """"ye\u0061rs": [2028], "years":""",
            """"资料: \"示例\""""" to """"  """",
            """"资料: \"示例\""""" to """"资料\n示例"""",
            """"资料: \"示例\""""" to "123",
            "2028-01-01" to "2028-01-01T00:00:00Z",
            "2028-01-01" to "2028-13-01",
            "[2028, 2029]" to "[]",
            "[2028, 2029]" to "2028",
            "[2028, 2029]" to """["2028", 2029]""",
            "[2028, 2029]" to "[2028.0, 2029]",
            "[2028, 2029]" to "[2028, 2028, 2029]",
            "[2028, 2029]" to "[2028, 2029, 10000]",
            """["2028-02-29", "2029-01-01"]""" to "[]",
            """["2028-02-29", "2029-01-01"]""" to """[123, "2029-01-01"]""",
            "2029-01-01" to "2029-02-29",
            "2029-01-01" to "2029-1-01",
            "2029-01-01" to "2030-01-01",
            "2029-01-01" to "2028-02-29",
            """["2028-02-29"]""" to """["2028-02-29", "2028-02-29"]""",
            """["2028-02-29"]""" to """["2027-02-28"]""",
            """["2028-02-29"]""" to "null",
        )
        val malformed = listOf("[]", "{}", sample.dropLast(1), sample + "false") +
            badValues.map { (original, invalid) -> sample.replace(original, invalid) }
        for (text in malformed) {
            assertThrows(text, CalendarPackFormatException::class.java) {
                RegionalCalendar.parse(text, HolidayRegion.CUSTOM_IMPORTED)
            }
        }
    }
}
