package io.github.lumenridge.shiftcue.domain.update

import io.github.lumenridge.shiftcue.data.HttpFailure
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface UpdateResult {
    data class Available(val release: Release) : UpdateResult
    data object UpToDate : UpdateResult
    data class Failure(val message: String) : UpdateResult
}

suspend fun checkForUpdate(
    currentVersion: String,
    latestRelease: suspend () -> String,
): UpdateResult = withContext(Dispatchers.IO) {
    val current = SemanticVersion.parse(currentVersion)
        ?: return@withContext UpdateResult.Failure("无法识别当前版本号。")
    try {
        val release = parseRelease(latestRelease())
        val latest = requireNotNull(SemanticVersion.parse(release.tag))
        if (latest > current) UpdateResult.Available(release) else UpdateResult.UpToDate
    } catch (failure: HttpFailure) {
        val message = when (failure.status) {
            404 -> "未找到公开版本（404）。仓库可能为私有，或尚未发布正式版。"
            403 -> "GitHub 拒绝访问（403），可能触发限流，请稍后重试。"
            429 -> "GitHub 请求已限流（429），请稍后重试。"
            else -> "检查更新失败（HTTP ${failure.status}），请稍后重试。"
        }
        UpdateResult.Failure(message)
    } catch (_: SocketTimeoutException) {
        UpdateResult.Failure("检查更新超时，请稍后重试。")
    } catch (_: IOException) {
        UpdateResult.Failure("无法连接 GitHub，请检查网络后重试。")
    } catch (_: IllegalArgumentException) {
        UpdateResult.Failure("无法解析 GitHub 返回的版本信息，请稍后重试。")
    }
}
