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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.lumenridge.shiftcue.BuildConfig
import io.github.lumenridge.shiftcue.platform.UpdateInstaller
import kotlinx.coroutines.CancellationException

private fun Context.browseRelease(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: RuntimeException) {
        Toast.makeText(this, "未找到可打开发布页的浏览器", Toast.LENGTH_LONG).show()
    }
}

@Composable
internal fun UpdateCard(state: UpdateState, flow: UpdateFlow) {
    val context = LocalContext.current
    SectionCard("版本与更新") {
        Text("当前版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）")
        Text("仅在你主动操作时联网检查或下载更新，不上传位置、配置或设备信息。安装需系统确认。",
            style = MaterialTheme.typography.bodyMedium)
        when (state) {
            UpdateState.Checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
            UpdateState.Current -> Banner("已是最新版本。", Tone.SUCCESS)
            is UpdateState.Failure -> Banner(state.text, Tone.ERROR)
            is UpdateState.Ready -> {
                Banner("${state.tag} 已下载，安装由系统确认。", Tone.SUCCESS)
                Button(onClick = flow::resumeInstall) { Text("继续安装已下载更新") }
            }
            else -> Unit
        }
        Button(
            onClick = flow::check,
            enabled = state !is UpdateState.Checking && state !is UpdateState.Downloading,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (state is UpdateState.Checking) "正在检查更新…" else "检查更新") }
        TextButton(onClick = { context.browseRelease((state as? UpdateState.Failure)?.url ?: RELEASES) }) {
            Text("在浏览器打开 Releases")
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
                title = { Text("发现新版本 ${release.tag}") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (release.name != release.tag) Text(release.name, style = MaterialTheme.typography.titleMedium)
                        if (release.body.isNotBlank()) Text(release.body)
                        if (release.apk != null && (release.fromReleasePage || release.body.isBlank())) {
                            TextButton(onClick = { context.browseRelease(release.htmlUrl) }) {
                                Text("在发布页查看完整更新说明")
                            }
                        }
                        when {
                            release.apk == null -> Banner("未能确认安装包或校验文件，请查看发布页。", Tone.WARNING)
                            release.checksum != null -> Text("下载后将校验 SHA-256。")
                            else -> Text("此版本未提供独立的 SHA-256 校验文件。")
                        }
                    }
                },
                confirmButton = {
                    if (release.apk != null) Button(onClick = flow::download) { Text("应用内下载并更新") }
                    else Button(onClick = { context.browseRelease(release.htmlUrl) }) { Text("在浏览器打开 Release") }
                },
                dismissButton = { TextButton(onClick = flow::dismiss) { Text("稍后再说") } },
            )
        }
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = flow::cancel,
            title = { Text("正在下载更新") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.total > 0L) {
                        val fraction = (state.bytes.toDouble() / state.total).coerceIn(0.0, 1.0)
                        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
                        Text("${(fraction * 100).toInt()}% · ${state.bytes} / ${state.total} 字节")
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text("已下载 ${state.bytes} 字节")
                    }
                }
            },
            confirmButton = { TextButton(onClick = flow::cancel) { Text("取消下载") } },
        )
        is UpdateState.Ready -> when (state.step) {
            InstallStep.ASK -> AlertDialog(
                onDismissRequest = flow::awaitUser,
                title = { Text("允许安装此来源的应用") },
                text = { Text("更新已下载。请在系统设置中允许此应用安装更新，返回后点击「继续安装已下载更新」。") },
                confirmButton = {
                    Button(onClick = {
                        flow.awaitUser()
                        try {
                            context.startActivity(UpdateInstaller.permissionIntent(context))
                        } catch (_: RuntimeException) {
                            Toast.makeText(context, "请在系统设置中允许安装未知应用", Toast.LENGTH_LONG).show()
                        }
                    }) { Text("前往授权") }
                },
                dismissButton = { TextButton(onClick = flow::awaitUser) { Text("稍后") } },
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
