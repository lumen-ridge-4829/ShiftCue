package io.github.lumenridge.shiftcue.runtime

import android.content.Context
import androidx.annotation.StringRes
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.runtime.LogCategory.ERROR
import io.github.lumenridge.shiftcue.runtime.LogCategory.LOCATION
import io.github.lumenridge.shiftcue.runtime.LogCategory.SCHEDULE
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

enum class LogCategory(val code: String, @param:StringRes val label: Int) {
    LOCATION("location", R.string.logs_category_location),
    SCHEDULE("schedule", R.string.logs_category_schedule),
    ERROR("error", R.string.logs_category_error),
    OTHER("other", R.string.logs_category_other),
}

// Only these explicit codes are persisted. Enum names, resource IDs and translations can change.
enum class LogEvent(val category: LogCategory, code: String, @param:StringRes val text: Int) {
    CHECKING_WINDOW(LOCATION, "checking_window", R.string.logs_checking_window),
    ARRIVAL_SUBMITTED(LOCATION, "arrival_submitted", R.string.logs_arrival_submitted),
    DEPARTURE_SUBMITTED(SCHEDULE, "departure_submitted", R.string.logs_departure_submitted),
    DISABLED(SCHEDULE, "disabled", R.string.logs_disabled),
    RESCHEDULED(SCHEDULE, "rescheduled", R.string.logs_rescheduled),
    START_CORRECTED(SCHEDULE, "start_corrected", R.string.logs_start_corrected),
    ARRIVAL_CLICKED(SCHEDULE, "arrival_clicked", R.string.logs_arrival_clicked),
    DEPARTURE_EXPIRED(SCHEDULE, "departure_expired", R.string.logs_departure_expired),
    STOP_PENDING(ERROR, "stop_pending", R.string.logs_stop_pending),
    MONITOR_PAUSED(ERROR, "monitor_paused", R.string.logs_monitor_paused),
    PERMISSION_REVOKED(ERROR, "permission_revoked", R.string.logs_permission_revoked),
    DELIVERY_UNCERTAIN(ERROR, "delivery_uncertain", R.string.logs_delivery_uncertain),
    SYSTEM_TASK_FAILED(ERROR, "system_task_failed", R.string.logs_system_task_failed),
    SERVICE_START_FAILED(ERROR, "service_start_failed", R.string.logs_service_start_failed),
    MONITOR_FAILED(ERROR, "monitor_failed", R.string.logs_monitor_failed),
    PRECISE_REQUIRED(ERROR, "precise_required", R.string.logs_precise_required),
    LOCATION_UNSUPPORTED(ERROR, "location_unsupported", R.string.logs_location_unsupported),
    LOCATION_DISABLED(ERROR, "location_disabled", R.string.logs_location_disabled),
    PROVIDER_DISABLED(ERROR, "provider_disabled", R.string.logs_provider_disabled),
    NO_PROVIDER(ERROR, "no_provider", R.string.logs_no_provider),
    LOCATION_REVOKED(ERROR, "location_revoked", R.string.logs_location_revoked);

    internal val key = "${category.code}/$code"
}

sealed interface LogEntry {
    val category: LogCategory
    fun resolve(context: Context): String
}

internal data class RecordedLog(val time: LocalDateTime, val event: LogEvent) : LogEntry {
    override val category get() = event.category

    override fun resolve(context: Context): String {
        val locale = Locale.forLanguageTag(context.getString(R.string.language_code))
        val format = DateTimeFormatter.ofPattern(context.getString(R.string.logs_stamp), locale)
        return context.getString(R.string.logs_line, time.format(format),
            context.getString(category.label), context.getString(event.text))
    }

    // Keep the wall clock time at the place the event occurred, even after a time zone change.
    fun encode() = "v1|$time|${event.key}"

    companion object {
        private val events = LogEvent.entries.associateBy { it.key }

        fun decode(line: String): LogEntry {
            if (!line.startsWith("v1|")) return LegacyLog(line)
            val fields = line.split('|', limit = 3)
            if (fields.size != 3) return LegacyLog(line)
            val event = events[fields[2]] ?: return LegacyLog(line)
            return try {
                RecordedLog(LocalDateTime.parse(fields[1]), event)
            } catch (_: DateTimeParseException) {
                LegacyLog(line)
            }
        }
    }
}
