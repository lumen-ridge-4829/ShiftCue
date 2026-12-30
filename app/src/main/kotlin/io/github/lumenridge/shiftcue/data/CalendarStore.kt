package io.github.lumenridge.shiftcue.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.lumenridge.shiftcue.domain.calendar.CalendarPack
import io.github.lumenridge.shiftcue.domain.calendar.CalendarPackParser
import java.io.InputStream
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
        require(output.size() + count <= 1_048_576) { "文件不能超过 1 MiB" }
        output.write(buffer, 0, count)
    }
    output.toByteArray().decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
}

data class LocalCalendar(val pack: CalendarPack, val imported: Boolean)

class CalendarStore(private val context: Context, private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("calendar_v1")
    private val bundled by lazy {
        CalendarPackParser.parseJson(context.assets.open("calendar/china-mainland.json").readDocument())
    }
    val calendar = store.data.map { it[key] }.distinctUntilChanged().map { text ->
        withContext(Dispatchers.IO) {
            if (text == null) LocalCalendar(bundled, false)
            else LocalCalendar(bundled.mergedWith(CalendarPackParser.parseJson(text)), true)
        }
    }

    suspend fun importCalendar(uri: Uri) = withContext(Dispatchers.IO) {
        val text = requireNotNull(context.contentResolver.openInputStream(uri)).readDocument()
        val pack = if (text.trimStart().startsWith("{")) CalendarPackParser.parseJson(text)
            else CalendarPackParser.parseText(text)
        store.edit { prefs ->
            val old = prefs[key]?.let(CalendarPackParser::parseJson)
            prefs[key] = CalendarPackParser.toJson(old?.mergedWith(pack) ?: pack)
        }
    }
}
