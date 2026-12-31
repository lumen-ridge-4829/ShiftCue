package io.github.lumenridge.shiftcue.domain

import io.github.lumenridge.shiftcue.domain.calendar.CalendarRules
import java.time.LocalDate
import java.time.LocalTime

data class ShiftCueConfig(
    val place: PlaceProfile = PlaceProfile(),
    val rules: RuleProfile = RuleProfile(),
    val targetAppPackage: String? = null,
) {
    init {
        require(targetAppPackage == null || validPackageName(targetAppPackage))
    }
}

fun validPackageName(value: String) = value.length <= 255 &&
    value != "io.github.lumenridge.shiftcue" &&
    value.matches(Regex("[a-zA-Z][a-zA-Z0-9_]*(?:[.][a-zA-Z][a-zA-Z0-9_]*)+"))

data class PlaceProfile(
    val placeName: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val radiusMeters: Int = 200,
    val maxAccuracyMeters: Int = 100,
    val conservativeMode: Boolean = true,
) {
    val configured get() = latitude != null && longitude != null

    init {
        require((latitude == null && longitude == null) ||
            (latitude != null && longitude != null && validCoordinates(latitude, longitude)))
        require(radiusMeters in 50..1000 && maxAccuracyMeters in 20..300)
    }
}

private fun validCoordinates(lat: Double, lon: Double) = lat in -90.0..90.0 && lon in -180.0..180.0

private val separator = Regex("""\s*[,，]\s*|\s+""")
private val decimal = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)""")

fun parseCoordinates(input: String): Pair<Double, Double>? {
    val parts = input.trim().split(separator)
    if (parts.size != 2 || !parts.all(decimal::matches)) return null
    val lat = parts[0].toDoubleOrNull() ?: return null
    val lon = parts[1].toDoubleOrNull() ?: return null
    return if (validCoordinates(lat, lon)) lat to lon else null
}

const val MAX_EXCEPTION_NOTE_LENGTH = 50

internal val String.exceptionNoteLength: Int
    get() = codePointCount(0, length)

data class RuleProfile(
    val calendar: CalendarRules = CalendarRules(),
    val windowStart: LocalTime = LocalTime.of(9, 0),
    val windowEnd: LocalTime = LocalTime.of(10, 30),
    val offDutyEnabled: Boolean = true,
    val workDurationMinutes: Int = 540,
    val earliestOffDutyTime: LocalTime = LocalTime.of(18, 0),
    val useEarliestFloor: Boolean = true,
    val exceptionNotes: Map<LocalDate, String> = emptyMap(),
) {
    init {
        require(exceptionNotes.all { (date, note) ->
            date in calendar.exceptions && note.exceptionNoteLength <= MAX_EXCEPTION_NOTE_LENGTH
        })
        require(listOf(windowStart, windowEnd, earliestOffDutyTime).all { it.second == 0 && it.nano == 0 })
        require(windowEnd.toSecondOfDay() - windowStart.toSecondOfDay() >= 300)
        require(workDurationMinutes in 0..960)
    }
}
