package io.github.lumenridge.shiftcue.ui

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.lumenridge.shiftcue.BuildConfig
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.data.DownloadError
import io.github.lumenridge.shiftcue.domain.update.ReleasePageError
import io.github.lumenridge.shiftcue.domain.update.UpdateCheckError
import io.github.lumenridge.shiftcue.platform.UpdateInstaller
import kotlinx.coroutines.CancellationException

private fun Context.browseRelease(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: RuntimeException) {
        Toast.makeText(this, R.string.update_browser_unavailable, Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun UpdateCard(state: UpdateState, flow: UpdateFlow) {
    val context = LocalContext.current
    SectionCard(stringResource(R.string.update_title)) {
        Text(stringResource(R.string.update_current_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE))
        Text(stringResource(R.string.update_privacy), style = MaterialTheme.typography.bodyMedium)
        when (state) {
            UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            UpdateState.Current -> Banner(stringResource(R.string.update_up_to_date), Tone.SUCCESS)
            is UpdateState.Failure -> Banner(state.error.message(), Tone.ERROR)
            is UpdateState.Ready -> {
                Banner(stringResource(R.string.update_downloaded, state.tag), Tone.SUCCESS)
                Button(onClick = flow::resumeInstall) { Text(stringResource(R.string.update_continue_install)) }
            }
            else -> Unit
        }
        Button(
            onClick = flow::check,
            enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(stringResource(if (state is UpdateState.Checking) R.string.update_checking else R.string.update_check))
        }
        TextButton(onClick = { context.browseRelease((state as? UpdateState.Failure)?.url ?: RELEASES) }) {
            Text(stringResource(R.string.update_open_releases))
        }
    }
}

// Hosted above the lazy list so scrolling cannot discard progress or repeat an install request.
@Composable
internal fun UpdateDialogs(state: UpdateState, flow: UpdateFlow) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    when (state) {
        is UpdateState.Offer -> {
            val release = state.release
            AlertDialog(
                onDismissRequest = flow::dismiss,
                title = { Text(stringResource(R.string.update_offer, release.tag)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (release.name != release.tag) Text(release.name, style = MaterialTheme.typography.titleMedium)
                        if (release.fromReleasePage) {
                            Text(stringResource(
                                if (release.apk != null) R.string.update_fallback_download
                                else R.string.update_fallback_browser,
                            ))
                        } else if (release.body.isNotBlank()) {
                            Text(release.body)
                        }
                        if (release.apk != null && (release.fromReleasePage || release.body.isBlank())) {
                            TextButton(onClick = { context.browseRelease(release.htmlUrl) }) {
                                Text(stringResource(R.string.update_full_notes))
                            }
                        }
                        when {
                            release.apk == null -> Banner(stringResource(R.string.update_asset_unavailable), Tone.WARNING)
                            release.checksum != null -> Text(stringResource(R.string.update_checksum_verified))
                            else -> Text(stringResource(R.string.update_checksum_absent))
                        }
                    }
                },
                confirmButton = {
                    if (release.apk != null) {
                        Button(onClick = flow::download) { Text(stringResource(R.string.update_download)) }
                    } else {
                        Button(onClick = { context.browseRelease(release.htmlUrl) }) {
                            Text(stringResource(R.string.update_open_release))
                        }
                    }
                },
                dismissButton = { TextButton(onClick = flow::dismiss) { Text(stringResource(R.string.update_dismiss_offer)) } },
            )
        }
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = flow::cancel,
            title = { Text(stringResource(R.string.update_downloading)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.total > 0L) {
                        val fraction = (state.bytes.toDouble() / state.total).coerceIn(0.0, 1.0)
                        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(
                            R.string.update_progress, (fraction * 100).toInt(), state.bytes, state.total,
                        ))
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.update_progress_unknown, state.bytes))
                    }
                }
            },
            confirmButton = { TextButton(onClick = flow::cancel) { Text(stringResource(R.string.update_cancel_download)) } },
        )
        is UpdateState.Ready -> when (state.step) {
            InstallStep.ASK -> AlertDialog(
                onDismissRequest = flow::awaitUser,
                title = { Text(stringResource(R.string.update_install_permission)) },
                text = { Text(stringResource(R.string.update_install_instructions), Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = {
                    Button(onClick = {
                        flow.awaitUser()
                        try {
                            context.startActivity(UpdateInstaller.permissionIntent(context))
                        } catch (_: RuntimeException) {
                            Toast.makeText(context, R.string.update_permission_unavailable, Toast.LENGTH_LONG).show()
                        }
                    }) { Text(stringResource(R.string.update_grant_permission)) }
                },
                dismissButton = { TextButton(onClick = flow::awaitUser) { Text(stringResource(R.string.update_dismiss_install)) } },
            )
            InstallStep.LAUNCH -> LaunchedEffect(state, lifecycle) {
                try {
                    val intent = UpdateInstaller.installIntent(context.applicationContext)
                    lifecycle.withResumed {
                        if (flow.state.value != state) return@withResumed
                        flow.awaitUser()
                        if (context.packageManager.canRequestPackageInstalls()) context.startActivity(intent)
                        else flow.resumeInstall()
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    flow.installFailed()
                }
            }
            InstallStep.CONTINUE -> Unit
        }
        else -> Unit
    }
}

@Composable
private fun UpdateError.message(): String = when (this) {
    is UpdateError.Check -> {
        val primary = result.error.message()
        val fallback = result.releasePageError
        if (fallback == null) primary
        else stringResource(R.string.update_combined_check_error, primary, fallback.message())
    }
    UpdateError.CheckUnavailable -> stringResource(R.string.update_check_unavailable)
    is UpdateError.Download -> stringResource(when (reason) {
        DownloadError.MISSING_APK -> R.string.update_download_missing_apk
        DownloadError.CHECKSUM_MISMATCH -> R.string.update_download_checksum_mismatch
        DownloadError.CHECKSUM_UNREADABLE -> R.string.update_download_checksum_unreadable
        DownloadError.CHECKSUM_MISSING -> R.string.update_download_checksum_missing
        DownloadError.CHECKSUM_TOO_LARGE -> R.string.update_download_checksum_too_large
        DownloadError.FILE_TOO_LARGE -> R.string.update_download_file_too_large
        DownloadError.FILE_INCOMPLETE -> R.string.update_download_file_incomplete
    })
    is UpdateError.DownloadHttp -> stringResource(R.string.update_download_http, status)
    UpdateError.DownloadTimeout -> stringResource(R.string.update_download_timeout)
    UpdateError.DownloadUnavailable -> stringResource(R.string.update_download_unavailable)
    UpdateError.InstallUnavailable -> stringResource(R.string.update_install_unavailable)
}

@Composable
private fun UpdateCheckError.message(): String = when (this) {
    UpdateCheckError.InvalidInstalledVersion -> stringResource(R.string.update_invalid_current_version)
    is UpdateCheckError.Http -> when (status) {
        404 -> stringResource(R.string.update_check_not_found, status)
        403 -> stringResource(R.string.update_check_forbidden, status)
        429 -> stringResource(R.string.update_check_rate_limited, status)
        else -> stringResource(R.string.update_check_http, status)
    }
    UpdateCheckError.Timeout -> stringResource(R.string.update_check_timeout)
    UpdateCheckError.Connection -> stringResource(R.string.update_check_connection)
    UpdateCheckError.InvalidMetadata -> stringResource(R.string.update_check_invalid_metadata)
}

@Composable
private fun ReleasePageError.message(): String = when (this) {
    ReleasePageError.MissingRedirect -> stringResource(R.string.update_fallback_missing_redirect)
    is ReleasePageError.Http -> stringResource(R.string.update_fallback_http, status)
    ReleasePageError.Timeout -> stringResource(R.string.update_fallback_timeout)
    ReleasePageError.Connection -> stringResource(R.string.update_fallback_connection)
    ReleasePageError.InvalidRedirect -> stringResource(R.string.update_fallback_invalid_redirect)
    ReleasePageError.InvalidVersion -> stringResource(R.string.update_fallback_invalid_version)
}
