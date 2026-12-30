package io.github.lumenridge.shiftcue.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import io.github.lumenridge.shiftcue.runtime.*
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class RunStore(private val store: DataStore<Preferences>) {
    private val enabled = booleanPreferencesKey("enabled")
    private val events = stringPreferencesKey("events")
    private val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")

    private class Entry(name: String) {
        val day = longPreferencesKey(name + "_day")
        val at = longPreferencesKey(name + "_at")
        val flag = booleanPreferencesKey(name + "_flag")

        fun read(p: Preferences): Delivery? {
            val date = p[day] ?: return null
            return Delivery(LocalDate.ofEpochDay(date), Instant.ofEpochMilli(p[at]!!), p[flag] == true)
        }

        fun save(p: MutablePreferences, date: LocalDate?, instant: Instant?, value: Boolean?) {
            if (date == null) {
                p.remove(day)
                p.remove(at)
                p.remove(flag)
            } else {
                p[day] = date.toEpochDay()
                p[at] = requireNotNull(instant).toEpochMilli()
                p[flag] = requireNotNull(value)
            }
        }
    }
    private val arrival = Entry("arrival")
    private val departure = Entry("departure")
    private val opened = Entry("opened")

    val state = store.data.map { p ->
        RunState(p[enabled] == true, arrival.read(p), departure.read(p),
            opened.read(p)?.let { Start(it.day, it.at, it.submitted) })
    }.distinctUntilChanged()

    suspend fun save(value: RunState) {
        store.edit { p ->
            p[enabled] = value.enabled
            arrival.save(p, value.arrival?.day, value.arrival?.at, value.arrival?.submitted)
            departure.save(p, value.departure?.day, value.departure?.at, value.departure?.submitted)
            opened.save(p, value.start?.day, value.start?.at, value.start?.manual)
        }
    }

    val logs = store.data.map { it[events]?.lines().orEmpty() }.distinctUntilChanged()

    suspend fun log(message: String) {
        store.edit { p ->
            val entry = LocalDateTime.now().format(stamp) + " " + message
            p[events] = (listOf(entry) + p[events]?.lines().orEmpty().take(99)).joinToString("\n")
        }
    }

    suspend fun clearLogs() { store.edit { it.remove(events) } }
}
