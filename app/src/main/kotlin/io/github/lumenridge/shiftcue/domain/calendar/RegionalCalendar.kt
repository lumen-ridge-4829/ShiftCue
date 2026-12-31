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
            Json.parseToJsonElement(input) as? JsonObject ?: invalid("Calendar pack must be a JSON object.")
        } catch (cause: SerializationException) {
            throw CalendarPackFormatException("Calendar pack is not valid JSON.", cause)
        }
        if (root.keys != fields) invalid("Missing or unrecognized fields in standard calendar pack.")
        // This schema has no nested objects. JsonObject alone would discard duplicate keys.
        if (CalendarPackParser.countPropertySeparators(input) != fields.size) invalid("Calendar pack contains duplicate or nested fields.")
        val schemaVersion = root.getValue("schemaVersion")
        if (schemaVersion !is JsonPrimitive || schemaVersion.isString || schemaVersion.content != "1") {
            invalid("Unsupported standard calendar pack version.")
        }
        val region = when (root.getValue("region").string("region")) {
            "CN_MAINLAND" -> HolidayRegion.CN_MAINLAND
            "JP" -> HolidayRegion.JAPAN
            else -> invalid("Unsupported calendar region.")
        }
        if (expected != HolidayRegion.CUSTOM_IMPORTED && region != expected) invalid("Calendar pack does not match the selected region.")

        val name = root.getValue("displayName").string("displayName")
        if (name.isBlank() || name.any { it.isISOControl() }) invalid("Calendar name must be a nonempty single line.")
        val updatedAt = root.getValue("updatedAt").date("updatedAt")
        val years = mutableSetOf<Int>()
        for (entry in root.array("years")) {
            if (entry !is JsonPrimitive || entry.isString || !yearPattern.matches(entry.content)) {
                invalid("Year must be an integer from 1 to 9999.")
            }
            if (!years.add(entry.content.toInt())) invalid("Calendar pack declares the same year more than once.")
        }
        if (years.isEmpty()) invalid("Calendar pack must declare at least one year.")

        val holidays = root.datesByYear("holidays", years)
        if (holidays.isEmpty()) invalid("Standard calendar pack must contain at least one holiday.")
        val workdays = root.datesByYear("extraWorkdays", years)
        if (years.any { it !in holidays && it !in workdays }) invalid("A declared year has no holidays or extra workdays.")
        val entries = years.associateWith { year ->
            val extra = workdays[year].orEmpty()
            // Normalize precedence so the persisted pack has no conflicting assignments.
            CalendarYear(holidays[year].orEmpty() - extra, extra)
        }
        return CalendarPack(version = updatedAt.toString(), source = name, years = entries)
    }

    private fun JsonObject.array(field: String): JsonArray =
        getValue(field) as? JsonArray ?: invalid("$field must be an array.")

    private fun JsonElement.string(field: String): String {
        if (this !is JsonPrimitive || !isString) invalid("$field must be a string.")
        return content
    }

    private fun JsonElement.date(field: String): LocalDate {
        val value = string(field)
        if (!datePattern.matches(value) || value.startsWith("0000")) invalid("$field must use YYYY-MM-DD dates.")
        return try {
            LocalDate.parse(value)
        } catch (cause: DateTimeParseException) {
            throw CalendarPackFormatException("$field contains an invalid date.", cause)
        }
    }

    private fun JsonObject.datesByYear(field: String, years: Set<Int>): Map<Int, Set<LocalDate>> {
        val result = mutableMapOf<Int, MutableSet<LocalDate>>()
        for (item in array(field)) {
            val date = item.date(field)
            if (date.year !in years) invalid("$field contains a date from an undeclared year.")
            if (!result.getOrPut(date.year) { mutableSetOf() }.add(date)) invalid("$field contains a duplicate date.")
        }
        return result
    }

    private fun invalid(message: String): Nothing = throw CalendarPackFormatException(message)
}
