package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.CalendarMode
import io.github.lumenridge.shiftcue.domain.calendar.CalendarRules
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object ConfigCodec {
    private const val VERSION = 2
    private val numberPattern = Regex("""-?(0|[1-9][0-9]*)(\.[0-9]+)?([eE][+-]?[0-9]+)?""")

    fun encode(config: ShiftCueConfig): String = buildJsonObject {
        put("version", VERSION)
        put("place", buildJsonObject {
            with(config.place) {
                put("placeName", placeName)
                put("latitude", JsonPrimitive(latitude))
                put("longitude", JsonPrimitive(longitude))
                put("radiusMeters", radiusMeters)
                put("maxAccuracyMeters", maxAccuracyMeters)
                put("conservativeMode", conservativeMode)
            }
        })
        put("rules", buildJsonObject {
            with(config.rules) {
                put("calendar", buildJsonObject {
                    put("mode", calendar.mode.name)
                    put("region", calendar.region.name)
                    put("sourceUrl", JsonPrimitive(calendar.sourceUrl))
                    put("weekdays", buildJsonArray {
                        calendar.weekdays.sorted().forEach { add(it.name) }
                    })
                    put("exceptions", buildJsonObject {
                        calendar.exceptions.toSortedMap().forEach { (date, value) -> put(date.toString(), value.name) }
                    })
                })
                put("windowStart", windowStart.toString())
                put("windowEnd", windowEnd.toString())
                put("offDutyEnabled", offDutyEnabled)
                put("workDurationMinutes", workDurationMinutes)
                put("earliestOffDutyTime", earliestOffDutyTime.toString())
                put("useEarliestFloor", useEarliestFloor)
                put("exceptionNotes", buildJsonObject {
                    exceptionNotes.toSortedMap().forEach { (date, note) -> put(date.toString(), note) }
                })
            }
        })
        put("targetAppPackage", JsonPrimitive(config.targetAppPackage))
    }.toString()

    fun decode(text: String): ShiftCueConfig {
        try {
            val root = Json.parseToJsonElement(text).fields("version", "place", "rules", "targetAppPackage")
            val version = root.integer("version")
            require(version in 1..VERSION) { "Unsupported configuration version" }
            val place = root.getValue("place").fields(
                "placeName", "latitude", "longitude", "radiusMeters", "maxAccuracyMeters", "conservativeMode",
            )
            val rules = root.getValue("rules").fields(
                "calendar", "windowStart", "windowEnd", "offDutyEnabled", "workDurationMinutes",
                "earliestOffDutyTime", "useEarliestFloor", "exceptionNotes",
            )
            val rawCalendar = rules.getValue("calendar")
            val calendar = if (version == 1) rawCalendar.fields("mode", "weekdays", "exceptions")
                else rawCalendar.fields("mode", "weekdays", "exceptions", "region", "sourceUrl")
            val weekdaysArray = calendar.getValue("weekdays") as? JsonArray ?: invalid()
            val weekdays = weekdaysArray.map { DayOfWeek.valueOf(it.string()) }.toSet()
            require(weekdays.size == weekdaysArray.size) { "Duplicate workday" }
            val exceptions = calendar.dateMap("exceptions") { DayException.valueOf(it) }
            val notes = rules.dateMap("exceptionNotes") { it }
            require(exceptions.keys.containsAll(notes.keys)) { "Note does not have a matching exception date" }
            // JsonObject keeps the last value for duplicate names. Count member separators
            // in the source too, so an ambiguous backup cannot silently override a setting.
            val uniqueMembers = root.size + place.size + rules.size + calendar.size + exceptions.size + notes.size
            require(memberCount(text) == uniqueMembers) { "Duplicate configuration field" }
            return ShiftCueConfig(
                place = PlaceProfile(
                    placeName = place.getValue("placeName").string(),
                    latitude = place.coordinate("latitude"),
                    longitude = place.coordinate("longitude"),
                    radiusMeters = place.integer("radiusMeters"),
                    maxAccuracyMeters = place.integer("maxAccuracyMeters"),
                    conservativeMode = place.boolean("conservativeMode"),
                ),
                rules = RuleProfile(
                    calendar = CalendarRules(
                        mode = CalendarMode.valueOf(calendar.getValue("mode").string()),
                        weekdays = weekdays,
                        exceptions = exceptions,
                        region = calendar["region"]?.let { HolidayRegion.valueOf(it.string()) } ?: HolidayRegion.CN_MAINLAND,
                        sourceUrl = calendar["sourceUrl"]?.takeUnless { it == JsonNull }?.string(),
                    ),
                    windowStart = LocalTime.parse(rules.getValue("windowStart").string()),
                    windowEnd = LocalTime.parse(rules.getValue("windowEnd").string()),
                    offDutyEnabled = rules.boolean("offDutyEnabled"),
                    workDurationMinutes = rules.integer("workDurationMinutes"),
                    earliestOffDutyTime = LocalTime.parse(rules.getValue("earliestOffDutyTime").string()),
                    useEarliestFloor = rules.boolean("useEarliestFloor"),
                    exceptionNotes = notes,
                ),
                targetAppPackage = root.getValue("targetAppPackage").takeUnless { it == JsonNull }?.string(),
            )
        } catch (failure: DateTimeException) {
            throw IllegalArgumentException("Invalid configuration date or time", failure)
        }
    }

    private fun JsonElement.fields(vararg names: String): JsonObject {
        val obj = this as? JsonObject ?: invalid()
        require(obj.keys == names.toSet()) { "Missing or unrecognized configuration fields" }
        return obj
    }

    private fun JsonElement.string(): String =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: invalid()

    private fun JsonElement.literal(): String =
        (this as? JsonPrimitive)?.takeUnless { it.isString || it == JsonNull }?.content ?: invalid()

    private fun JsonObject.integer(name: String): Int {
        val token = getValue(name).literal()
        require(numberPattern.matches(token)) { "Invalid number format" }
        return token.toIntOrNull() ?: invalid()
    }

    private fun JsonObject.boolean(name: String): Boolean = getValue(name).literal().toBooleanStrictOrNull() ?: invalid()

    private fun JsonObject.coordinate(name: String): Double? {
        val element = getValue(name)
        if (element == JsonNull) return null
        val token = element.literal()
        require(numberPattern.matches(token)) { "Invalid coordinate format" }
        return token.toDoubleOrNull()?.takeIf { it.isFinite() } ?: invalid()
    }

    private fun <T> JsonObject.dateMap(name: String, convert: (String) -> T): Map<LocalDate, T> {
        val values = getValue(name) as? JsonObject ?: invalid()
        return values.entries.associate { (key, element) ->
            val date = LocalDate.parse(key)
            require(date.toString() == key) { "Invalid exception date format" }
            date to convert(element.string())
        }
    }

    private fun memberCount(text: String): Int {
        var quoted = false
        var escaped = false
        var count = 0
        for (character in text) {
            when {
                escaped -> escaped = false
                quoted && character == '\\' -> escaped = true
                character == '"' -> quoted = !quoted
                !quoted && character == ':' -> count++
            }
        }
        return count
    }

    private fun invalid(): Nothing = throw IllegalArgumentException("Invalid configuration value or format")
}
