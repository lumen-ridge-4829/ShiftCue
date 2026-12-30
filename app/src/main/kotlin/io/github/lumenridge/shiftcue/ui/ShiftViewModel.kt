package io.github.lumenridge.shiftcue.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.lumenridge.shiftcue.data.LocalCalendar
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.platform.*
import io.github.lumenridge.shiftcue.runtime.RunState
import java.time.LocalTime
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

data class Dashboard(
    val config: ShiftCueConfig,
    val state: RunState,
    val calendar: LocalCalendar,
    val logs: List<String>,
)

class ShiftViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ShiftApplication
    private val port = app.port
    private val engine = app.runtime
    private val notices = Channel<String>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()
    val health = MutableStateFlow(List(5) { false })
    val dirty = MutableStateFlow(false)
    val apps = MutableStateFlow<List<LaunchableApp>?>(null)
    val loadFailed = MutableStateFlow(false)
    private val reload = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    val dashboard = reload.flatMapLatest {
        combine(port.settings.config, port.runs.state, port.calendars.calendar, port.runs.logs, ::Dashboard)
            .catch { loadFailed.value = true }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    fun retry() {
        loadFailed.value = false
        reload.value++
        refresh()
    }

    private fun perform(success: String? = null, block: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
                if (success != null) notices.send(success)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notices.send("操作未完成，请检查权限、文件和当前提醒状态")
            } finally {
                dirty.value = runCatching { port.dirty() }.getOrDefault(true)
            }
        }
    }

    fun refresh() {
        perform {
            health.value = port.health()
            engine.recover()
        }
        perform { apps.value = TargetApps.list(app) }
    }

    fun toggle(on: Boolean) = perform(if (on) "自动提醒已开启" else "自动提醒已停用") {
        if (on) engine.enable() else engine.disable()
    }

    fun save(value: ShiftCueConfig) = perform("配置已保存") {
        engine.update { port.settings.save(value) }
    }

    fun correct(time: LocalTime) = perform("今日起点已更新") { engine.correct(time) }

    fun importCalendar(uri: Uri) = perform("离线日历已更新") {
        engine.update { port.calendars.importCalendar(uri) }
    }
}
