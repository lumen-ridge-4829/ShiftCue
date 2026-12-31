package io.github.lumenridge.shiftcue.platform

import android.app.Application
import android.app.LocaleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.lumenridge.shiftcue.data.shiftStore
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** The empty tag means follow system. Language is device-local, outside the backup JSON. */
internal object AppLanguages {
    private val key = stringPreferencesKey("app_language")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val initialized = MutableStateFlow(false)
    val ready = initialized.asStateFlow()
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    @Volatile private var legacyTag = ""

    internal suspend fun storedChoice(app: Application) = app.shiftStore.data.first()[key].orEmpty()

    fun initialize(app: Application) {
        initialized.value = false
        scope.launch {
            try {
                val saved = storedChoice(app)
                if (Build.VERSION.SDK_INT >= 33) {
                    // On OS upgrade transfer the previous choice once. System Settings wins.
                    if (saved.isNotEmpty()) {
                        val manager = requireNotNull(app.getSystemService(LocaleManager::class.java))
                        if (manager.applicationLocales.isEmpty) {
                            manager.applicationLocales = LocaleList.forLanguageTags(saved)
                        }
                        app.shiftStore.edit { it.remove(key) }
                    }
                } else {
                    legacyTag = saved
                    withContext(Dispatchers.Main.immediate) {
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(saved))
                    }
                }
            } catch (_: IOException) {
                // A storage failure must not prevent startup or alarm delivery.
            } finally {
                refresh(app)
                initialized.value = true
            }
        }
    }

    suspend fun awaitReady() { ready.first { it } }

    fun selection(context: Context): String = if (Build.VERSION.SDK_INT >= 33) {
        context.getSystemService(LocaleManager::class.java)?.applicationLocales?.get(0)?.toLanguageTag().orEmpty()
    } else legacyTag

    /** Start from a live AppCompatActivity. Finish a pending save even if the activity is recreated. */
    fun select(context: Context, tag: String, onResult: (Boolean) -> Unit) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT >= 33) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
            onResult(true)
            scope.launch { refresh(app) }
            return
        }
        scope.launch {
            try {
                app.shiftStore.edit { preferences ->
                    if (tag.isEmpty()) preferences.remove(key) else preferences[key] = tag
                }
                legacyTag = tag
                withContext(Dispatchers.Main.immediate) {
                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                    onResult(true)
                }
                refresh(app)
            } catch (_: IOException) {
                withContext(Dispatchers.Main.immediate) { onResult(false) }
            }
        }
    }

    // AppCompat on Android 12 only wraps the host Activity, not services or receivers.
    fun localized(context: Context): Context {
        val tag = legacyTag
        if (Build.VERSION.SDK_INT >= 33 || tag.isEmpty()) return context
        return context.createConfigurationContext(Configuration().apply {
            setLocale(Locale.forLanguageTag(tag))
        })
    }

    fun refresh(context: Context) {
        revision.update { it + 1 }
        runCatching { ReminderNotifications.createChannels(context) }
    }
}

class LocaleChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCALE_CHANGED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppLanguages.awaitReady()
                AppLanguages.refresh(context.applicationContext)
            } finally {
                pending.finish()
            }
        }
    }
}
