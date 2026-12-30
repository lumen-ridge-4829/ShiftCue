package io.github.lumenridge.shiftcue.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class ConfigStore(private val store: DataStore<Preferences>) {
    private val key = stringPreferencesKey("shiftcue_config_v1")

    val config: Flow<ShiftCueConfig> = store.data
        .map { preferences -> preferences[key]?.let(ConfigCodec::decode) ?: ShiftCueConfig() }
        .distinctUntilChanged()

    suspend fun save(config: ShiftCueConfig) {
        val json = ConfigCodec.encode(config)
        store.edit { it[key] = json }
    }
}
