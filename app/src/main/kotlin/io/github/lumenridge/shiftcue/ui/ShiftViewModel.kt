package io.github.lumenridge.shiftcue.ui

import android.app.Application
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

data class CalendarRefresh(
    val region: HolidayRegion? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false,
)

internal enum class HealthAction(val label: String) {
    AUTHORIZE("去授权"), SETTINGS("去设置"), REVIEW("查看"), CHECK("去检查"),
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
    val logs: List<String>,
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
    private val notices = Channel<String>(Channel.BUFFERED)
    val messages = notices.receiveAsFlow()
    val health = MutableStateFlow(PermissionHealth())
    val dirty = MutableStateFlow(false)
    val apps = MutableStateFlow<List<LaunchableApp>?>(null)
    val calendarRefresh = MutableStateFlow(CalendarRefresh())
    val importError = MutableStateFlow<String?>(null)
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
            val alerts = ReminderNotifications.health(app)
            health.value = PermissionHealth(port.health(alerts), alerts, port.ignoresBatteryOptimizations())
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

    fun clearLogs() = perform("已清空诊断日志") { port.runs.clearLogs() }

    fun sendTest(offDuty: Boolean) = perform("已提交通知测试，不计入正式提醒") {
        ReminderNotifications.send(app, port.config(), LocalDate.now(), offDuty, test = true)
    }

    fun exportConfig(uri: Uri) = perform("配置已导出，请妥善保管文件") {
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
            val message = "导入失败，无法读取文件、格式无效或字段越界。当前配置已保持原样。"
            importError.value = message
            notices.send(message)
            return@perform
        }
        engine.update { port.settings.save(value) }
        notices.send("配置已导入，已重新检查提醒排程")
    }

    fun importCalendar(uri: Uri) = perform("已导入，请在日程选择自定义导入并保存") {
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
                calendarRefresh.value = CalendarRefresh(region, message = "节假日已更新，日常判定使用本地缓存。")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val reason = when (failure) {
                    is HttpFailure -> when (failure.status) {
                        404 -> "未找到公开日历（404），请检查地址或仓库可见性。"
                        403, 429 -> "访问被拒绝或请求过于频繁，请稍后再试。"
                        else -> "下载失败（HTTP ${failure.status}）。"
                    }
                    is SocketTimeoutException -> "连接超时，请稍后重试。"
                    is IllegalArgumentException -> "日历格式、版本或地区不匹配。"
                    else -> "读取或保存失败，请检查网络与可用空间。"
                }
                val feedback = if (saved) "已保存日历，提醒排程未完成，请回概览检查授权。"
                    else reason + "已保留原日历，可改用本地导入。"
                calendarRefresh.value = CalendarRefresh(region, message = feedback, failed = true)
            }
        }
    }
}
