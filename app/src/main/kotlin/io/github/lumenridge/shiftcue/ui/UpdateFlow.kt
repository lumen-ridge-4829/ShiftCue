package io.github.lumenridge.shiftcue.ui

import io.github.lumenridge.shiftcue.data.DownloadFailure
import io.github.lumenridge.shiftcue.data.HttpFailure
import io.github.lumenridge.shiftcue.domain.update.Release
import io.github.lumenridge.shiftcue.domain.update.UpdateResult
import java.net.SocketTimeoutException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal const val RELEASES = "https://github.com/lumen-ridge-4829/ShiftCue/releases"
internal enum class InstallStep { ASK, LAUNCH, CONTINUE }

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Offer(val release: Release) : UpdateState
    data class Downloading(val bytes: Long, val total: Long) : UpdateState
    data class Ready(val tag: String, val step: InstallStep) : UpdateState
    data class Failure(val text: String, val url: String = RELEASES) : UpdateState
}

/** Commands on the UI thread, progress from the IO dispatcher. Never persist a pending launch. */
internal class UpdateFlow(
    private val scope: CoroutineScope,
    private val lookup: suspend () -> UpdateResult,
    private val transfer: suspend (Release, (Long, Long) -> Unit) -> Unit,
    private val canInstall: () -> Boolean,
    private val rememberTag: (String?) -> Unit,
    restoredTag: String? = null,
) {
    private val current = MutableStateFlow<UpdateState>(
        restoredTag?.let { UpdateState.Ready(it, InstallStep.CONTINUE) } ?: UpdateState.Idle,
    )
    val state = current.asStateFlow()
    private var job: Job? = null

    fun check() {
        if (job?.isActive == true) return
        current.value = UpdateState.Checking
        job = scope.launch {
            current.value = try {
                when (val result = lookup()) {
                    UpdateResult.UpToDate -> UpdateState.Current
                    is UpdateResult.Failure -> UpdateState.Failure(result.message)
                    is UpdateResult.Available -> UpdateState.Offer(result.release)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                UpdateState.Failure("暂时无法检查更新，请稍后再试。")
            }
        }
    }

    fun dismiss() { current.value = UpdateState.Idle }

    fun download() {
        val offer = current.value as? UpdateState.Offer ?: return
        val release = offer.release
        val apk = release.apk ?: return
        rememberTag(null)
        current.value = UpdateState.Downloading(0L, apk.size)
        job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                transfer(release) { received, size ->
                    current.update { if (it is UpdateState.Downloading) UpdateState.Downloading(received, size) else it }
                }
                ensureActive()
                rememberTag(release.tag)
                current.value = UpdateState.Ready(release.tag, nextStep())
            } catch (e: CancellationException) {
                current.value = offer
                throw e
            } catch (e: Exception) {
                val message = when (e) {
                    is DownloadFailure -> e.reason
                    is HttpFailure -> "下载失败（HTTP ${e.status}），请检查发布文件是否可用。"
                    is SocketTimeoutException -> "下载超时，请稍后重试。"
                    else -> "下载失败，请检查网络和可用空间。"
                }
                current.value = UpdateState.Failure(message, release.htmlUrl)
            }
        }
    }

    fun cancel() {
        if (current.value is UpdateState.Downloading) job?.cancel()
    }

    private fun nextStep() = if (canInstall()) InstallStep.LAUNCH else InstallStep.ASK

    fun resumeInstall() {
        val ready = current.value as? UpdateState.Ready ?: return
        current.value = ready.copy(step = nextStep())
    }

    fun awaitUser() {
        val ready = current.value as? UpdateState.Ready ?: return
        current.value = ready.copy(step = InstallStep.CONTINUE)
    }

    fun installFailed() {
        rememberTag(null)
        current.value = UpdateState.Failure("安装包不可用或无法启动系统安装器，请重新下载。")
    }
}
