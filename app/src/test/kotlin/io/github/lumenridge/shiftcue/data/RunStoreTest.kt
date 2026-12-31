package io.github.lumenridge.shiftcue.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.lumenridge.shiftcue.runtime.*
import androidx.datastore.core.okio.OkioStorage
import androidx.datastore.preferences.core.PreferencesSerializer
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RunStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private suspend fun open(legacy: String? = null, block: suspend (RunStore) -> Unit) {
        val job = Job()
        // Windows File.renameTo cannot replace an existing file. Okio uses an atomic move.
        val store = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                File(folder.root, "run.preferences_pb").toOkioPath()
            },
            scope = CoroutineScope(Dispatchers.IO + job),
        )
        try {
            if (legacy != null) store.edit { it[stringPreferencesKey("events")] = legacy }
            block(RunStore(store))
        } finally { job.cancelAndJoin() }
    }

    @Test fun newAndLegacyEventsRetainCategoriesAcrossRestart() = runBlocking {
        val old = listOf(
            "01-05 09:01:00 异常 · 定位或提醒权限失效，已暂停监听",
            "01-05 09:00:03 定位 · 已提交到岗提醒",
            "01-05 09:00:02 调度 · 已按当前时区重排",
            "01-05 09:00:01 定位监听异常，已停止",
            "01-05 09:00:00 unrecognized",
        )
        open(old.joinToString("\n")) { store ->
            store.log(LogEvent.ARRIVAL_SUBMITTED)
            store.log(LogEvent.DEPARTURE_SUBMITTED)
            store.log(LogEvent.DELIVERY_UNCERTAIN)
        }
        open { store ->
            val logs = store.logs.first()
            assertEquals(
                listOf(LogCategory.ERROR, LogCategory.SCHEDULE, LogCategory.LOCATION, LogCategory.ERROR,
                    LogCategory.LOCATION, LogCategory.SCHEDULE, LogCategory.ERROR, LogCategory.OTHER),
                logs.map { it.category },
            )
        }
    }

    @Test fun addingToAFullLegacyLogEvictsOnlyTheOldestLine() = runBlocking {
        open((1..100).joinToString("\n") { "old-$it" }) { store ->
            store.log(LogEvent.CHECKING_WINDOW)
            val logs = store.logs.first()
            assertEquals(100, logs.size)
            assertEquals(LogCategory.LOCATION, logs.first().category)
            assertEquals(LegacyLog("old-99"), logs.last())
        }
    }

    @Test fun clearingDiagnosticsPreservesDurableReservationAndManualStart() = runBlocking {
        val today = LocalDate.parse("2026-01-05")
        val at = Instant.parse("2026-01-05T01:15:00Z")
        val state = RunState(true, Delivery(today, at, false), null, Start(today, at, true))
        open { store ->
            store.save(state)
            store.log(LogEvent.CHECKING_WINDOW)
            assertEquals(1, store.logs.first().size)
            store.clearLogs()
        }
        open { store ->
            assertTrue(store.logs.first().isEmpty())
            assertEquals(state, store.state.first())
            store.save(state.copy(start = null, enabled = false))
        }
        open { store -> assertEquals(RunState(arrival = state.arrival), store.state.first()) }
    }
}
