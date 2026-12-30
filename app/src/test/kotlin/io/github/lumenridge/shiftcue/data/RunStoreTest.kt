package io.github.lumenridge.shiftcue.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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

    private suspend fun open(block: suspend (RunStore) -> Unit) {
        val job = Job()
        // Windows File.renameTo cannot replace an existing file. Okio uses an atomic move.
        val store = PreferenceDataStoreFactory.create(
            storage = OkioStorage(FileSystem.SYSTEM, PreferencesSerializer) {
                File(folder.root, "run.preferences_pb").toOkioPath()
            },
            scope = CoroutineScope(Dispatchers.IO + job),
        )
        try { block(RunStore(store)) } finally { job.cancelAndJoin() }
    }

    @Test fun clearingDiagnosticsPreservesDurableReservationAndManualStart() = runBlocking {
        val today = LocalDate.parse("2026-01-05")
        val at = Instant.parse("2026-01-05T01:15:00Z")
        val state = RunState(true, Delivery(today, at, false), null, Start(today, at, true))
        open { store ->
            store.save(state)
            store.log("定位 · 已启动")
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
