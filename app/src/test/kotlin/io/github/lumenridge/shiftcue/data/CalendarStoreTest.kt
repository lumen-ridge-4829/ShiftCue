package io.github.lumenridge.shiftcue.data

import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.lumenridge.shiftcue.domain.calendar.*
import java.io.File
import java.net.SocketTimeoutException
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CalendarStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val japan = HolidayRegion.JAPAN
    private val mainland = HolidayRegion.CN_MAINLAND
    private val update = """{"schemaVersion":1,"region":"JP","displayName":"测试","years":[2027,2028],
        "updatedAt":"2027-12-01","holidays":["2027-04-01","2028-01-03"],"extraWorkdays":[]}"""
    private suspend fun open(legacyCalendar: String? = null, block: suspend (CalendarStore) -> Unit) {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                File(folder.root, "cal.preferences_pb").toOkioPath()
            },
            scope = CoroutineScope(Dispatchers.IO + job),
        )
        try {
            if (legacyCalendar != null) {
                store.edit { it[stringPreferencesKey("calendar_v1")] = legacyCalendar }
            }
            block(CalendarStore(store) { requireNotNull(javaClass.getResourceAsStream("/$it")).readDocument() })
        } finally { job.cancelAndJoin() }
    }

    @Test fun validUpdateOverridesOnlyIncludedYearsAndFailedRefreshPreservesCache() = runBlocking {
        open { store ->
            val original = store.catalog.first()
            assertEquals(CalendarSource.BUNDLED, original.getValue(japan).source)
            val pack = store.fetch(japan, null) { _, _ -> update }
            store.applyOnline(japan, pack)
            val cached = store.catalog.first()
            assertEquals(original[mainland], cached[mainland])
            val jp = cached.getValue(japan)
            assertEquals(CalendarSource.ONLINE_CACHE, jp.source)
            assertEquals(setOf(2026, 2027, 2028), jp.pack.years.keys)
            assertEquals(setOf(LocalDate.parse("2027-04-01")), jp.pack.years.getValue(2027).holidays)
            val failures = listOf<suspend () -> String>(
                { "{" }, { update.replace("JP", "CN_MAINLAND") }, { update.replace("2028-01-03", "2028-02-31") },
                { throw HttpFailure(404) }, { throw SocketTimeoutException() },
            )
            for (response in failures) {
                val result = runCatching { store.applyOnline(japan, store.fetch(japan, null) { _, _ -> response() }) }
                assertTrue(result.isFailure)
                assertEquals(cached, store.catalog.first())
            }
        }
        open { store ->
            val recovered = store.catalog.first().getValue(japan)
            assertEquals(CalendarSource.ONLINE_CACHE, recovered.source)
            assertEquals("2027-12-01", recovered.updatedAt)
            assertTrue(2028 in recovered.pack.years)
        }
    }

    @Test fun safSupportsStandardAndPriorTextWithoutChangingPresets() = runBlocking {
        open { store ->
            val before = store.catalog.first()
            store.importText(update)
            assertEquals("测试", store.catalog.first().getValue(HolidayRegion.CUSTOM_IMPORTED).pack.source)
            store.importText("formatVersion=1\nversion=2029.1\nyear=2029\nholiday=2029-02-01")
            val after = store.catalog.first()
            assertEquals(before[mainland], after[mainland])
            assertEquals(before[japan], after[japan])
            val custom = after.getValue(HolidayRegion.CUSTOM_IMPORTED)
            assertEquals(CalendarSource.IMPORTED, custom.source)
            assertEquals(setOf(2027, 2028, 2029), custom.pack.years.keys)
            assertTrue(runCatching { store.importText("broken") }.isFailure)
            assertEquals(after, store.catalog.first())
        }
    }

    @Test fun legacyCalendarKeepsItsImportedNameAndData() = runBlocking {
        val legacy = CalendarPackParser.parseText(
            "formatVersion=1\nversion=2028.1\nsource=勤務表\nyear=2028\nholiday=2028-02-01",
        )
        open(legacyCalendar = CalendarPackParser.toJson(legacy)) { store ->
            val catalog = store.catalog.first()
            val imported = catalog.getValue(HolidayRegion.CUSTOM_IMPORTED)
            assertEquals(CalendarSource.LEGACY_IMPORT, imported.source)
            assertEquals(legacy, imported.pack)
            assertNull(imported.updatedAt)
            assertEquals(CalendarSource.LEGACY_IMPORT, catalog.getValue(mainland).source)
            assertEquals(CalendarSource.BUNDLED, catalog.getValue(japan).source)
        }
    }

    @Test fun incompleteYearCannotEraseTheBundledSubstituteHoliday() = runBlocking {
        open { store ->
            val before = store.catalog.first()
            val incomplete = update.replace("2027,2028", "2026,2027").replace("2027-04-01", "2026-04-01")
                .replace("2028-01-03", "2026-01-03")
            val result = runCatching {
                val pack = store.fetch(japan, null) { _, _ -> incomplete }
                store.applyOnline(japan, pack)
            }
            val calendar = WorkCalendar(CalendarRules(CalendarMode.CHINA_STATUTORY, region = japan),
                store.catalog.first().getValue(japan).pack)
            assertEquals(DayStatus.DAY_OFF, calendar.dayStatus(LocalDate.parse("2027-03-22")))
            assertTrue(result.isFailure)
            assertEquals(before, store.catalog.first())
        }
    }
}
