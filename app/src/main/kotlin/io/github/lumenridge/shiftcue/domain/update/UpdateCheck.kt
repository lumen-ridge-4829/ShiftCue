package io.github.lumenridge.shiftcue.domain.update

import io.github.lumenridge.shiftcue.data.HttpFailure
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface UpdateResult {
    data class Available(val release: Release) : UpdateResult
    data object UpToDate : UpdateResult
    data class Failure(val error: UpdateCheckError, val releasePageError: ReleasePageError? = null) : UpdateResult
}

sealed interface UpdateCheckError {
    data object InvalidInstalledVersion : UpdateCheckError
    data class Http(val status: Int) : UpdateCheckError
    data object Timeout : UpdateCheckError
    data object Connection : UpdateCheckError
    data object InvalidMetadata : UpdateCheckError
}

sealed interface ReleasePageError {
    data object MissingRedirect : ReleasePageError
    data class Http(val status: Int) : ReleasePageError
    data object Timeout : ReleasePageError
    data object Connection : ReleasePageError
    data object InvalidRedirect : ReleasePageError
    data object InvalidVersion : ReleasePageError
}

suspend fun checkForUpdate(
    currentVersion: String,
    latestRelease: suspend () -> String,
): UpdateResult = withContext(Dispatchers.IO) {
    val current = SemanticVersion.parse(currentVersion)
        ?: return@withContext UpdateResult.Failure(UpdateCheckError.InvalidInstalledVersion)
    try {
        val release = parseRelease(latestRelease())
        val latest = requireNotNull(SemanticVersion.parse(release.tag))
        if (latest > current) UpdateResult.Available(release) else UpdateResult.UpToDate
    } catch (failure: HttpFailure) {
        UpdateResult.Failure(UpdateCheckError.Http(failure.status))
    } catch (_: SocketTimeoutException) {
        UpdateResult.Failure(UpdateCheckError.Timeout)
    } catch (_: IOException) {
        UpdateResult.Failure(UpdateCheckError.Connection)
    } catch (_: IllegalArgumentException) {
        UpdateResult.Failure(UpdateCheckError.InvalidMetadata)
    }
}
