package io.github.lumenridge.shiftcue.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.lumenridge.shiftcue.domain.calendar.CalendarPack
import io.github.lumenridge.shiftcue.domain.calendar.CalendarPackParser
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import io.github.lumenridge.shiftcue.domain.calendar.RegionalCalendar
import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

val Context.shiftStore by preferencesDataStore("shiftcue")

fun InputStream.readDocument(): String = use {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= 1_048_576) { "Document exceeds 1 MiB" }
        output.write(buffer, 0, count)
    }
    output.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
}

enum class CalendarSource {
    BUNDLED,
    ONLINE_CACHE,
    IMPORTED,
    LEGACY_IMPORT,
}

data class LocalCalendar(val pack: CalendarPack, val source: CalendarSource, val updatedAt: String?)

class CalendarStore(private val store: DataStore<Preferences>, private val asset: (String) -> String) {
    private val legacy = stringPreferencesKey("calendar_v1")
    private fun key(region: HolidayRegion) = stringPreferencesKey("calendar_v2_${region.name}")
    private val custom = HolidayRegion.CUSTOM_IMPORTED
    private val importedAt = stringPreferencesKey("custom_import_date")
    private val baseline by lazy {
        HolidayRegion.entries.mapNotNull { region ->
            region.asset?.let { region to RegionalCalendar.parse(asset(it), region) }
        }.toMap()
    }

    private fun previous(prefs: Preferences, region: HolidayRegion): String? =
        prefs[key(region)] ?: prefs[legacy]?.takeIf { region != HolidayRegion.JAPAN }

    private data class Cached(val text: String?, val importDate: String?, val isLegacy: Boolean)

    val catalog = store.data.map { prefs ->
        HolidayRegion.entries.associateWith { region ->
            val text = previous(prefs, region)
            val isLegacy = text != null && prefs[key(region)] == null
            val importDate = prefs[importedAt].takeIf { text != null && !isLegacy && region == custom }
            Cached(text, importDate, isLegacy)
        }
    }.distinctUntilChanged().map { snapshots ->
        withContext(Dispatchers.IO) {
            buildMap {
                for ((region, cached) in snapshots) {
                    val bundled = baseline[region]
                    val local = cached.text?.let(CalendarPackParser::parseJson)
                    val pack = when {
                        local == null -> bundled ?: continue
                        bundled == null -> local
                        else -> bundled.mergedWith(local)
                    }
                    val source = when {
                        local == null -> CalendarSource.BUNDLED
                        cached.isLegacy -> CalendarSource.LEGACY_IMPORT
                        cached.importDate != null -> CalendarSource.IMPORTED
                        else -> CalendarSource.ONLINE_CACHE
                    }
                    val date = if (cached.isLegacy) null else cached.importDate ?: pack.version
                    put(region, LocalCalendar(pack, source, date))
                }
            }
        }
    }

    // Keep slow requests outside the scheduling mutex. Only a fully validated pack may be published.
    suspend fun fetch(
        region: HolidayRegion,
        url: String?,
        read: suspend (HolidayRegion, String?) -> String = PublicHttps::calendar,
    ): CalendarPack = withContext(Dispatchers.IO) { RegionalCalendar.parse(read(region, url), region) }

    suspend fun applyOnline(region: HolidayRegion, pack: CalendarPack) = publish(region, pack, false)

    suspend fun importText(text: String) {
        val pack = if (text.trimStart().startsWith("{")) {
            if ("\"formatVersion\"" in text) CalendarPackParser.parseJson(text)
            else RegionalCalendar.parse(text, custom)
        } else CalendarPackParser.parseText(text)
        publish(custom, pack, true)
    }

    private suspend fun publish(region: HolidayRegion, pack: CalendarPack, imported: Boolean) {
        store.edit { prefs ->
            val old = previous(prefs, region)?.let(CalendarPackParser::parseJson)
            prefs[key(region)] = CalendarPackParser.toJson(old?.mergedWith(pack) ?: pack)
            if (region == custom) {
                if (imported) prefs[importedAt] = LocalDate.now().toString()
                else prefs.remove(importedAt)
            }
        }
    }
}
