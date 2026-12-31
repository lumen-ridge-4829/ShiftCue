package io.github.lumenridge.shiftcue.domain.calendar

import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class CalendarYear(val holidays: Set<LocalDate>, val workdays: Set<LocalDate>)

data class CalendarPack(
    val version: String,
    val source: String?,
    val years: Map<Int, CalendarYear>,
) {
    /** Newer data replaces its covered years and supplies the resulting pack metadata. */
    fun mergedWith(newer: CalendarPack): CalendarPack = newer.copy(years = years + newer.years)
}

class CalendarPackFormatException(message: String, cause: Throwable? = null) :
    IllegalArgumentException(message, cause)

object CalendarPackParser {
    private const val FORMAT_VERSION = 1
    private val requiredPackFields = setOf("formatVersion", "version", "years")
    private val packFields = requiredPackFields + "source"
    private val yearFields = setOf("year", "holidays", "workdays")
    private val versionPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,63}")
    private val yearPattern = Regex("[1-9][0-9]{0,3}")
    private val datePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    fun parseJson(text: String): CalendarPack {
        val input = text.removePrefix("\uFEFF")
        val element = try {
            Json.parseToJsonElement(input)
        } catch (cause: SerializationException) {
            throw CalendarPackFormatException("Calendar pack is not valid JSON.", cause)
        }
        val root = element as? JsonObject ?: invalid("JSON calendar pack must be an object.")
        if (!root.keys.containsAll(requiredPackFields) || !packFields.containsAll(root.keys)) {
            invalid("Missing or unrecognized fields in JSON calendar pack.")
        }
        checkFormatVersion(root.getValue("formatVersion").numberText("formatVersion"))

        val version = root.getValue("version").stringValue("version")
        val source = root["source"]?.stringValue("source")
        val yearEntries = root.getValue("years") as? JsonArray ?: invalid("years must be an array.")
        val years = linkedMapOf<Int, CalendarYear>()
        for (entry in yearEntries) {
            val yearEntry = entry as? JsonObject ?: invalid("Year record must be an object.")
            if (yearEntry.keys != yearFields) invalid("Missing or unrecognized year fields.")
            val year = parseYear(yearEntry.getValue("year").numberText("year"))
            if (year in years) invalid("Calendar pack declares year $year more than once.")

            val dates = YearDates(year)
            for (value in yearEntry.getValue("holidays").dateValues("holidays")) {
                dates.add(value, isWorkday = false)
            }
            for (value in yearEntry.getValue("workdays").dateValues("workdays")) {
                dates.add(value, isWorkday = true)
            }
            years[year] = dates.toCalendarYear()
        }

        // JsonObject retains only the last value for a key. The validated schema has
        // properties only at the root and in year objects, so count them before they collapse.
        if (countPropertySeparators(input) != root.size + yearFields.size * years.size) {
            invalid("JSON calendar pack contains duplicate fields.")
        }
        return checkedPack(version, source, years)
    }

    /**
     * TXT uses UTF-8 key=value lines. The formatVersion and version headers, and the optional
     * source header, precede year blocks. Each year line starts a block of holiday/workday dates
     * written as YYYY-MM-DD. Blank lines and lines starting with # are ignored.
     */
    fun parseText(text: String): CalendarPack {
        val headers = mutableMapOf<String, String>()
        val years = linkedMapOf<Int, YearDates>()
        var currentYear: YearDates? = null
        for ((index, rawLine) in text.removePrefix("\uFEFF").lineSequence().withIndex()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) continue

            val lineNumber = index + 1
            val separator = line.indexOf('=')
            if (separator < 1) invalid("Line $lineNumber must use key=value.")
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()

            when (key) {
                "formatVersion", "version", "source" -> {
                    if (currentYear != null || key in headers) {
                        invalid("Header on line $lineNumber is misplaced or repeated.")
                    }
                    headers[key] = value
                }
                "year" -> {
                    val year = parseYear(value)
                    if (year in years) invalid("Calendar pack declares year $year more than once.")
                    val dates = YearDates(year)
                    years[year] = dates
                    currentYear = dates
                }
                "holiday", "workday" -> {
                    val dates = currentYear ?: invalid("Line $lineNumber has no preceding year.")
                    dates.add(value, isWorkday = key == "workday")
                }
                else -> invalid("Unrecognized field on line $lineNumber.")
            }
        }

        checkFormatVersion(headers["formatVersion"])
        val version = headers["version"] ?: invalid("Calendar pack is missing version.")
        return checkedPack(version, headers["source"], years.mapValues { it.value.toCalendarYear() })
    }

    fun toJson(pack: CalendarPack): String = buildJsonObject {
        put("formatVersion", FORMAT_VERSION)
        put("version", pack.version)
        pack.source?.let { put("source", it) }
        put("years", buildJsonArray {
            for ((year, dates) in pack.years.toSortedMap()) {
                add(buildJsonObject {
                    put("year", year)
                    put("holidays", buildJsonArray {
                        for (date in dates.holidays.sorted()) add(date.toString())
                    })
                    put("workdays", buildJsonArray {
                        for (date in dates.workdays.sorted()) add(date.toString())
                    })
                })
            }
        })
    }.toString()

    private fun checkFormatVersion(raw: String?) {
        if (raw != FORMAT_VERSION.toString()) invalid("Calendar pack format version is missing or unsupported.")
    }

    private fun checkedPack(
        version: String,
        source: String?,
        years: Map<Int, CalendarYear>,
    ): CalendarPack {
        if (!versionPattern.matches(version)) invalid("Calendar pack version is invalid.")
        if (source != null && (source.isBlank() || source.any { it.isISOControl() })) {
            invalid("Calendar pack source must be a nonempty single line.")
        }
        if (years.isEmpty()) invalid("Calendar pack must declare at least one year.")
        return CalendarPack(version, source, years.toMap())
    }

    private fun parseYear(raw: String): Int {
        if (!yearPattern.matches(raw)) invalid("Year must be an integer from 1 to 9999.")
        return raw.toInt()
    }

    private fun JsonElement.numberText(field: String): String {
        if (this !is JsonPrimitive || isString) invalid("$field must be a number.")
        return content
    }

    private fun JsonElement.stringValue(field: String): String {
        if (this !is JsonPrimitive || !isString) invalid("$field must be a string.")
        return content
    }

    private fun JsonElement.dateValues(field: String): List<String> {
        if (this !is JsonArray) invalid("$field must be an array of dates.")
        return map { it.stringValue(field) }
    }

    internal fun countPropertySeparators(text: String): Int {
        var properties = 0
        var inString = false
        var escaped = false
        for (character in text) {
            when {
                escaped -> escaped = false
                inString && character == '\\' -> escaped = true
                character == '"' -> inString = !inString
                !inString && character == ':' -> properties++
            }
        }
        return properties
    }

    private class YearDates(private val year: Int) {
        private val holidays = mutableSetOf<LocalDate>()
        private val workdays = mutableSetOf<LocalDate>()

        fun add(raw: String, isWorkday: Boolean) {
            if (!datePattern.matches(raw)) invalid("Date must use YYYY-MM-DD: $raw")
            val date = try {
                LocalDate.parse(raw)
            } catch (cause: DateTimeParseException) {
                throw CalendarPackFormatException("Invalid calendar date: $raw", cause)
            }
            if (date.year != year) invalid("Date $date does not belong to year $year.")

            val dates = if (isWorkday) workdays else holidays
            val otherDates = if (isWorkday) holidays else workdays
            if (date in otherDates) invalid("Date $date is both a holiday and a workday.")
            if (!dates.add(date)) invalid("Calendar pack repeats date $date.")
        }

        fun toCalendarYear(): CalendarYear = CalendarYear(holidays.toSet(), workdays.toSet())
    }

    private fun invalid(message: String): Nothing = throw CalendarPackFormatException(message)
}
