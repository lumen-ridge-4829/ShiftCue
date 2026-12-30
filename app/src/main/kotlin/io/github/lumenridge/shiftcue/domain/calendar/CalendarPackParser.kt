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
            throw CalendarPackFormatException("日历包不是有效的 JSON。", cause)
        }
        val root = element as? JsonObject ?: invalid("JSON 日历包必须是对象。")
        if (!root.keys.containsAll(requiredPackFields) || !packFields.containsAll(root.keys)) {
            invalid("JSON 日历包字段缺失或无法识别。")
        }
        checkFormatVersion(root.getValue("formatVersion").numberText("formatVersion"))

        val version = root.getValue("version").stringValue("version")
        val source = root["source"]?.stringValue("source")
        val yearEntries = root.getValue("years") as? JsonArray ?: invalid("years 必须是数组。")
        val years = linkedMapOf<Int, CalendarYear>()
        for (entry in yearEntries) {
            val yearEntry = entry as? JsonObject ?: invalid("年度记录必须是对象。")
            if (yearEntry.keys != yearFields) invalid("年度字段缺失或无法识别。")
            val year = parseYear(yearEntry.getValue("year").numberText("year"))
            if (year in years) invalid("日历包重复声明年度 $year。")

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
            invalid("JSON 日历包包含重复字段。")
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
            if (separator < 1) invalid("第 $lineNumber 行必须使用 key=value。")
            val key = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()

            when (key) {
                "formatVersion", "version", "source" -> {
                    if (currentYear != null || key in headers) {
                        invalid("第 $lineNumber 行的头部字段位置错误或重复。")
                    }
                    headers[key] = value
                }
                "year" -> {
                    val year = parseYear(value)
                    if (year in years) invalid("日历包重复声明年度 $year。")
                    val dates = YearDates(year)
                    years[year] = dates
                    currentYear = dates
                }
                "holiday", "workday" -> {
                    val dates = currentYear ?: invalid("第 $lineNumber 行缺少所属年度。")
                    dates.add(value, isWorkday = key == "workday")
                }
                else -> invalid("第 $lineNumber 行的字段无法识别。")
            }
        }

        checkFormatVersion(headers["formatVersion"])
        val version = headers["version"] ?: invalid("日历包缺少 version。")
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
        if (raw != FORMAT_VERSION.toString()) invalid("日历包格式版本缺失或不受支持。")
    }

    private fun checkedPack(
        version: String,
        source: String?,
        years: Map<Int, CalendarYear>,
    ): CalendarPack {
        if (!versionPattern.matches(version)) invalid("日历包的 version 无效。")
        if (source != null && (source.isBlank() || source.any { it.isISOControl() })) {
            invalid("日历包的 source 必须是非空单行文本。")
        }
        if (years.isEmpty()) invalid("日历包至少需要声明一个年度。")
        return CalendarPack(version, source, years.toMap())
    }

    private fun parseYear(raw: String): Int {
        if (!yearPattern.matches(raw)) invalid("年度必须是 1 到 9999 的整数。")
        return raw.toInt()
    }

    private fun JsonElement.numberText(field: String): String {
        if (this !is JsonPrimitive || isString) invalid("$field 必须是数字。")
        return content
    }

    private fun JsonElement.stringValue(field: String): String {
        if (this !is JsonPrimitive || !isString) invalid("$field 必须是字符串。")
        return content
    }

    private fun JsonElement.dateValues(field: String): List<String> {
        if (this !is JsonArray) invalid("$field 必须是日期数组。")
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
            if (!datePattern.matches(raw)) invalid("日期必须使用 YYYY-MM-DD：$raw")
            val date = try {
                LocalDate.parse(raw)
            } catch (cause: DateTimeParseException) {
                throw CalendarPackFormatException("无效的日历日期：$raw", cause)
            }
            if (date.year != year) invalid("日期 $date 不属于年度 $year。")

            val dates = if (isWorkday) workdays else holidays
            val otherDates = if (isWorkday) holidays else workdays
            if (date in otherDates) invalid("日期 $date 同时标为休息日和工作日。")
            if (!dates.add(date)) invalid("日历包重复声明日期 $date。")
        }

        fun toCalendarYear(): CalendarYear = CalendarYear(holidays.toSet(), workdays.toSet())
    }

    private fun invalid(message: String): Nothing = throw CalendarPackFormatException(message)
}
