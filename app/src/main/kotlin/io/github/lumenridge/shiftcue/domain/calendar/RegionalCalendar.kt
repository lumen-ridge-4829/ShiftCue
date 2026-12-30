package io.github.lumenridge.shiftcue.domain.calendar

import java.time.LocalDate
import java.time.format.DateTimeParseException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Repository and SAF calendar schema v1, converted to the same pack used by offline storage. */
object RegionalCalendar {
    private val fields = setOf("schemaVersion", "region", "displayName", "updatedAt", "years", "holidays", "extraWorkdays")
    private val yearPattern = Regex("[1-9][0-9]{0,3}")
    private val datePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    fun parse(text: String, expected: HolidayRegion): CalendarPack {
        val input = text.removePrefix("\uFEFF")
        val root = try {
            Json.parseToJsonElement(input) as? JsonObject ?: invalid("日历包必须是 JSON 对象。")
        } catch (cause: SerializationException) {
            throw CalendarPackFormatException("日历包不是有效的 JSON。", cause)
        }
        if (root.keys != fields) invalid("标准日历包字段缺失或无法识别。")
        // This schema has no nested objects. JsonObject alone would discard duplicate keys.
        if (CalendarPackParser.countPropertySeparators(input) != fields.size) invalid("日历包包含重复或嵌套字段。")
        val schemaVersion = root.getValue("schemaVersion")
        if (schemaVersion !is JsonPrimitive || schemaVersion.isString || schemaVersion.content != "1") {
            invalid("不支持此标准日历包版本。")
        }
        val region = when (root.getValue("region").string("region")) {
            "CN_MAINLAND" -> HolidayRegion.CN_MAINLAND
            "JP" -> HolidayRegion.JAPAN
            else -> invalid("不支持此日历地区。")
        }
        if (expected != HolidayRegion.CUSTOM_IMPORTED && region != expected) invalid("日历包与所选地区不匹配。")

        val name = root.getValue("displayName").string("displayName")
        if (name.isBlank() || name.any { it.isISOControl() }) invalid("日历名称必须是非空单行文本。")
        val updatedAt = root.getValue("updatedAt").date("updatedAt")
        val years = mutableSetOf<Int>()
        for (entry in root.array("years")) {
            if (entry !is JsonPrimitive || entry.isString || !yearPattern.matches(entry.content)) {
                invalid("年度必须是 1 到 9999 的整数。")
            }
            if (!years.add(entry.content.toInt())) invalid("日历包重复声明年度。")
        }
        if (years.isEmpty()) invalid("日历包至少需要一个年度。")

        val holidays = root.datesByYear("holidays", years)
        if (holidays.isEmpty()) invalid("标准日历包至少需要一个假期日期。")
        val workdays = root.datesByYear("extraWorkdays", years)
        if (years.any { it !in holidays && it !in workdays }) invalid("声明的年度缺少假期和补班数据。")
        val entries = years.associateWith { year ->
            val extra = workdays[year].orEmpty()
            // Normalize precedence so the persisted pack has no conflicting assignments.
            CalendarYear(holidays[year].orEmpty() - extra, extra)
        }
        return CalendarPack(version = updatedAt.toString(), source = name, years = entries)
    }

    private fun JsonObject.array(field: String): JsonArray =
        getValue(field) as? JsonArray ?: invalid("$field 必须是数组。")

    private fun JsonElement.string(field: String): String {
        if (this !is JsonPrimitive || !isString) invalid("$field 必须是字符串。")
        return content
    }

    private fun JsonElement.date(field: String): LocalDate {
        val value = string(field)
        if (!datePattern.matches(value) || value.startsWith("0000")) invalid("$field 日期必须使用 YYYY-MM-DD。")
        return try {
            LocalDate.parse(value)
        } catch (cause: DateTimeParseException) {
            throw CalendarPackFormatException("$field 包含无效日期。", cause)
        }
    }

    private fun JsonObject.datesByYear(field: String, years: Set<Int>): Map<Int, Set<LocalDate>> {
        val result = mutableMapOf<Int, MutableSet<LocalDate>>()
        for (item in array(field)) {
            val date = item.date(field)
            if (date.year !in years) invalid("$field 包含未声明年度的日期。")
            if (!result.getOrPut(date.year) { mutableSetOf() }.add(date)) invalid("$field 包含重复日期。")
        }
        return result
    }

    private fun invalid(message: String): Nothing = throw CalendarPackFormatException(message)
}
