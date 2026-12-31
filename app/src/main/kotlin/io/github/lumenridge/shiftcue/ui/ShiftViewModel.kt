package io.github.lumenridge.shiftcue.ui

import android.app.Application
import android.content.Context
import androidx.annotation.StringRes
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.runtime.LogEntry
import android.net.Uri
import io.github.lumenridge.shiftcue.data.Backup
import io.github.lumenridge.shiftcue.data.HttpFailure
import io.github.lumenridge.shiftcue.data.readDocument
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import java.net.SocketTimeoutException
import java.time.LocalDate
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import io.github.lumenridge.shiftcue.BuildConfig
import io.github.lumenridge.shiftcue.data.ApkDownloader
import io.github.lumenridge.shiftcue.data.PublicHttps
import androidx.lifecycle.viewModelScope
import io.github.lumenridge.shiftcue.data.LocalCalendar
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.platform.*
import io.github.lumenridge.shiftcue.runtime.RunState
import java.time.LocalTime
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

data class UiMessage(@param:StringRes val id: Int, val argument: Int? = null, val reason: UiMessage? = null) {
    fun resolve(context: Context): String = when {
        reason != null -> context.getString(id, reason.resolve(context))
        argument != null -> context.getString(id, argument)
        else -> context.getString(id)
    }
}

data class CalendarRefresh(
    val region: HolidayRegion? = null,
    val loading: Boolean = false,
    val message: UiMessage? = null,
    val failed: Boolean = false,
)

internal enum class HealthAction(@param:StringRes val label: Int) {
    AUTHORIZE(R.string.home_health_action_authorize),
    SETTINGS(R.string.home_health_action_settings),
    REVIEW(R.string.home_health_action_review),
    CHECK(R.string.home_health_action_check),
}

data class PermissionHealth(
    val checks: List<Boolean> = List(5) { false },
    val notifications: NotificationHealth? = null,
    val batteryExempt: Boolean = false,
) {
    internal fun action(index: Int, backgroundRequested: Boolean = false): HealthAction = when {
        index == 5 -> if (batteryExempt) HealthAction.REVIEW else HealthAction.CHECK
        checks[index] -> HealthAction.REVIEW
        index == 1 && checks[0] && !backgroundRequested -> HealthAction.AUTHORIZE
        else -> HealthAction.SETTINGS
    }
}

data class Dashboard(
    val config: ShiftCueConfig,
    val state: RunState,
    val catalog: Map<HolidayRegion, LocalCalendar>,
    val logs: List<LogEntry>,
)

class ShiftViewModel(application: Application, saved: SavedStateHandle) : AndroidViewModel(application) {
    private val app = application as ShiftApplication
    private val port = app.port
    private val engine = app.runtime
    internal val updates = UpdateFlow(
        viewModelScope,
        lookup = { PublicHttps.checkUpdate(BuildConfig.VERSION_NAME) },
        transfer = { release, progress ->
            withContext(Dispatchers.IO) { ApkDownloader(app.cacheDir).download(release, progress) }
        },
        canInstall = { app.packageManager.canRequestPackageInstalls() },
        rememberTag = { saved["readyUpdate"] = it },
        restoredTag = saved["readyUpdate"],
    )
    private val notices = Channel<UiMessage>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()
    val health = MutableStateFlow(PermissionHealth())
    val dirty = MutableStateFlow(false)
    val apps = MutableStateFlow<List<LaunchableApp>?>(null)
    val calendarRefresh = MutableStateFlow(CalendarRefresh())
    val importError = MutableStateFlow<UiMessage?>(null)
    val loadFailed = MutableStateFlow(false)
    private val reload = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val dashboard = reload.flatMapLatest {
        combine(port.settings.config, port.runs.state, port.calendars.catalog, port.runs.logs, ::Dashboard)
            .catch { loadFailed.value = true }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun retry() {
        loadFailed.value = false
        reload.value++
        refresh()
    }

    private fun perform(success: UiMessage? = null, block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
                if (success != null) notices.send(success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notices.send(UiMessage(R.string.operation_failed))
            } finally {
                dirty.value = runCatching { port.dirty() }.getOrDefault(true)
            }
        }
    }

    fun selectLanguage(tag: String) {
        AppLanguages.select(app, tag) { success ->
            notices.trySend(UiMessage(if (success) R.string.language_changed else R.string.language_failed))
        }
    }

    fun refresh() {
        perform {
            val alerts = ReminderNotifications.health(app)
            health.value = PermissionHealth(port.health(alerts), alerts, port.ignoresBatteryOptimizations())
            engine.recover()
        }
        perform { apps.value = TargetApps.list(app) }
    }

    fun toggle(on: Boolean) = perform(if (on) UiMessage(R.string.alerts_enabled) else UiMessage(R.string.alerts_disabled)) {
        if (on) engine.enable() else engine.disable()
    }

    fun save(value: ShiftCueConfig) = perform(UiMessage(R.string.settings_saved)) {
        engine.update { port.settings.save(value) }
    }

    fun correct(time: LocalTime) = perform(UiMessage(R.string.start_changed)) { engine.correct(time) }

    fun clearLogs() = perform(UiMessage(R.string.logs_cleared)) { port.runs.clearLogs() }

    fun sendTest(offDuty: Boolean) = perform(UiMessage(R.string.test_sent)) {
        ReminderNotifications.send(app, port.config(), LocalDate.now(), offDuty, test = true)
    }

    fun exportConfig(uri: Uri) = perform(UiMessage(R.string.backup_exported)) {
        importError.value = null
        val config = port.config()
        Backup.write(config, requireNotNull(app.contentResolver.openOutputStream(uri, "wt")))
    }

    fun importConfig(uri: Uri) = perform {
        importError.value = null
        // Complete the potentially slow SAF read and all validation before taking the scheduler lock.
        val value = try {
            Backup.read(requireNotNull(app.contentResolver.openInputStream(uri)))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            val message = UiMessage(R.string.backup_failed)
            importError.value = message
            notices.send(message)
            return@perform
        }
        engine.update { port.settings.save(value) }
        notices.send(UiMessage(R.string.backup_imported))
    }

    fun importCalendar(uri: Uri) = perform(UiMessage(R.string.calendar_imported)) {
        val text = requireNotNull(app.contentResolver.openInputStream(uri)).readDocument()
        engine.update { port.calendars.importText(text) }
    }

    fun refreshCalendar(region: HolidayRegion, url: String?) {
        if (calendarRefresh.value.loading) return
        calendarRefresh.value = CalendarRefresh(region, loading = true)
        perform {
            var saved = false
            try {
                val pack = port.calendars.fetch(region, url)
                engine.update {
                    port.calendars.applyOnline(region, pack)
                    saved = true
                }
                calendarRefresh.value = CalendarRefresh(region, message = UiMessage(R.string.calendar_updated))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val reason = when (failure) {
                    is HttpFailure -> when (failure.status) {
                        404 -> UiMessage(R.string.calendar_missing)
                        403, 429 -> UiMessage(R.string.calendar_denied)
                        else -> UiMessage(R.string.calendar_http, failure.status)
                    }
                    is SocketTimeoutException -> UiMessage(R.string.calendar_timeout)
                    is IllegalArgumentException -> UiMessage(R.string.calendar_invalid)
                    else -> UiMessage(R.string.calendar_io)
                }
                val feedback = if (saved) UiMessage(R.string.calendar_partial)
                    else UiMessage(R.string.calendar_preserved, reason = reason)
                calendarRefresh.value = CalendarRefresh(region, message = feedback, failed = true)
            }
        }
    }
}
