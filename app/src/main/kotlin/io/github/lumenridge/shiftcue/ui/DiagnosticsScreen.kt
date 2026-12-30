package io.github.lumenridge.shiftcue.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.platform.LocationProbe
import io.github.lumenridge.shiftcue.platform.ProbeResult
import io.github.lumenridge.shiftcue.platform.ReminderNotifications
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job

@Composable
internal fun DiagnosticsScreen(
    updates: UpdateFlow,
    config: ShiftCueConfig,
    focusNotifications: Boolean,
    logs: List<String>,
    onPermission: () -> Unit,
    onPlace: () -> Unit,
    onTest: (offDuty: Boolean) -> Unit,
    onClear: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCalendar: () -> Unit,
    error: String?,
) {
    val updateState by updates.state.collectAsStateWithLifecycle()
    UpdateDialogs(updateState, updates)
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val place = config.place
    var startedAt by remember(place) { mutableStateOf<Long?>(null) }
    var feedback by remember(place) { mutableStateOf<ProbeFeedback?>(null) }
    var probe by remember(place) { mutableStateOf<Job?>(null) }
    var blocked by remember(context) { mutableStateOf(context.locationBlock()) }
    val listState = rememberLazyListState()

    LaunchedEffect(focusNotifications) {
        if (focusNotifications) listState.scrollToItem(1)
    }
    fun stopProbe() {
        // A stopped activity may suspend frame delivery before recomposition.
        probe?.cancel()
        probe = null
        startedAt = null
        feedback = null
    }
    // Keep the probe scoped to the visible screen, independent of lazy item disposal.
    DisposableEffect(lifecycle, place, context) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> blocked = context.locationBlock()
                Lifecycle.Event.ON_STOP -> if (startedAt != null) stopProbe()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(startedAt, place) {
        val start = startedAt ?: return@LaunchedEffect
        probe = currentCoroutineContext().job
        val result = LocationProbe.sample(context, place, diagnostic = true) {
            if (startedAt == start) feedback = it.describe(place)
        }
        if (startedAt == start) {
            blocked = context.locationBlock()
            feedback = result.describe(place, finished = true)
            probe = null
            startedAt = null
        }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("location") {
            SectionCard("实时定位诊断") {
                Text("单次主动探测，绝不触发正式上班去重或下班计时。", style = MaterialTheme.typography.bodyMedium)
                val start = startedAt
                when {
                    !place.configured -> {
                        Banner("尚未配置地点，无法计算围栏距离。", Tone.ERROR)
                        Button(onClick = onPlace) { Text("去配置地点") }
                    }
                    blocked == LocationBlock.PERMISSION -> {
                        Banner("请先授予精确位置权限，已阻止定位请求。", Tone.ERROR)
                        Button(onClick = onPermission) { Text("授予精确位置权限") }
                    }
                    blocked == LocationBlock.DISABLED -> {
                        Banner("系统定位已关闭，请开启后重试。", Tone.ERROR)
                        Button(onClick = { context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                            Text("开启系统定位")
                        }
                    }
                    else -> {
                        if (start != null) ProbeProgress(start)
                        feedback?.let { Banner(it.text, it.tone) }
                        if (start != null) {
                            OutlinedButton(onClick = ::stopProbe, modifier = Modifier.fillMaxWidth()) { Text("取消探测") }
                        } else {
                            Button(onClick = {
                                feedback = null
                                blocked = context.locationBlock()
                                if (blocked == null) startedAt = SystemClock.elapsedRealtime()
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text("开始实时定位诊断（最长 20 秒）", textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        item("notifications") { NotificationTools(onTest) }
        item("updates") { UpdateCard(updateState, updates) }
        item("config") {
            SectionCard("配置导出与导入") {
                Text("通过系统文件选择器本地读写，不申请存储权限，不联网。", style = MaterialTheme.typography.bodyMedium)
                Banner("导出文件含地点坐标、目标应用包名和自定义日历地址，请妥善保管。", Tone.WARNING)
                if (error != null) Banner(error, Tone.ERROR)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f), contentPadding = toolPadding) {
                        Text("导出配置 JSON", textAlign = TextAlign.Center)
                    }
                    OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f), contentPadding = toolPadding) {
                        Text("导入配置 JSON", textAlign = TextAlign.Center)
                    }
                }
                TextButton(onClick = onCalendar) { Text("导入离线日历（JSON / TXT）") }
            }
        }
        item("logs") { DiagnosticLogs(logs, onClear) }
    }
}

private enum class LocationBlock { PERMISSION, DISABLED }

private fun Context.locationBlock(): LocationBlock? = when {
    checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED ->
        LocationBlock.PERMISSION
    getSystemService(LocationManager::class.java)?.isLocationEnabled != true -> LocationBlock.DISABLED
    else -> null
}

@Composable
private fun ProbeProgress(start: Long) {
    var elapsed by remember(start) { mutableIntStateOf(0) }
    LaunchedEffect(start) {
        while (elapsed < 20) {
            val ms = SystemClock.elapsedRealtime() - start
            elapsed = (ms / 1000).toInt().coerceIn(0, 20)
            delay(1000 - ms % 1000)
        }
    }
    Text("正在获取新定位… GPS / Network", style = MaterialTheme.typography.bodyMedium)
    Text("${elapsed.toString().padStart(2, '0')}/20s · 剩余 ${20 - elapsed} 秒", fontFamily = FontFamily.Monospace)
    LinearProgressIndicator(progress = { elapsed / 20f }, modifier = Modifier.fillMaxWidth())
}

// Keep only the formatted diagnostic fields. Never save or log the original fix.
private data class ProbeFeedback(val text: String, val tone: Tone)

private fun ProbeResult.describe(place: PlaceProfile, finished: Boolean = false): ProbeFeedback = when (this) {
    is ProbeResult.Error -> when {
        "模拟定位" in message -> ProbeFeedback(
            "${message.substringBefore("模拟定位")}模拟定位（已拒绝）\n不能用于判断真实到岗。", Tone.WARNING,
        )
        "超过 60 秒" in message -> ProbeFeedback(
            "${message.substringBefore("定位已超过")}超 60s 旧点（已拒绝）\n无法反映当前位置。", Tone.WARNING,
        )
        "无效" in message -> ProbeFeedback("$message（已拒绝）", Tone.WARNING)
        else -> ProbeFeedback(message, Tone.ERROR)
    }
    is ProbeResult.Fix -> {
        val distance = distanceMeters
        val metrics = "$provider · 点龄 ${ageSeconds.readout()}s\n" +
            "距目标 ${distance?.readout() ?: "—"}m · 精度 ±${accuracyMeters.readout(place.maxAccuracyMeters)}m"
        when {
            cached -> ProbeFeedback(
                "系统缓存点（已拒绝）\n$metrics\n采样早于本次监听，不作为到岗依据。" +
                    if (finished) "20 秒内未收到新定位。" else "",
                Tone.WARNING,
            )
            distance == null -> ProbeFeedback("新定位 · $metrics\n无法计算围栏距离。", Tone.WARNING)
            else -> {
                val range = if (place.conservativeMode) distance + accuracyMeters else distance
                val inside = range <= place.radiusMeters
                val value = range.readout(place.radiusMeters)
                val calculation = if (place.conservativeMode) {
                    "保守判定：${distance.readout()} + ${accuracyMeters.readout()} ≈ ${value}m"
                } else "距离 ${value}m"
                val relation = if (inside) "≤" else ">"
                val verdict = when {
                    accuracyMeters > place.maxAccuracyMeters -> "精度超出 ${place.maxAccuracyMeters}m 限制，未满足进圈条件"
                    !inside -> "未满足进圈条件"
                    else -> "满足进圈条件"
                }
                ProbeFeedback("新定位 · $metrics\n$calculation $relation ${place.radiusMeters}m\n$verdict", Tone.SUCCESS)
            }
        }
    }
}

// Do not round a just-outside reading back to the limit and display “200.0 > 200”.
private fun Double.readout(limit: Int? = null): String {
    val rounded = String.format(Locale.ROOT, "%.1f", this)
    return if (limit != null && this > limit && rounded == "$limit.0") toString() else rounded
}

private val toolPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)

@Composable
private fun NotificationTools(onTest: (Boolean) -> Unit) {
    SectionCard("测试通知与渠道声音") {
        Banner("测试隔离保证：以下测试通知仅用于校验声音、横幅与跳转，绝不写入当日正式去重，也不会创建或修改正式下班计时。")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(
                onClick = { onTest(false) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = toolPadding,
            ) { Text("发送测试上班通知", textAlign = TextAlign.Center) }
            FilledTonalButton(
                onClick = { onTest(true) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = toolPadding,
            ) { Text("发送测试下班通知", textAlign = TextAlign.Center) }
        }
        HorizontalDivider()
        ChannelRow("上班到岗提醒", ReminderNotifications.ARRIVAL)
        ChannelRow("下班满时提醒", ReminderNotifications.OFF_DUTY)
        ChannelRow("后台监听状态", ReminderNotifications.MONITOR, silent = true)
    }
}

@Composable
private fun ChannelRow(name: String, id: String, silent: Boolean = false) {
    val context = LocalContext.current
    val action = if (silent) "渠道设置" else "声音与渠道"
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClickLabel = "打开$name$action") {
                context.openSettings(
                    Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .putExtra(Settings.EXTRA_CHANNEL_ID, id),
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                )
            },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(
                if (silent) "静音低干扰前台通知" else "高优先级 · 可自定义铃声与振动",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

private fun Context.openSettings(vararg candidates: Intent) {
    for (intent in candidates) {
        try {
            startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            continue
        } catch (_: SecurityException) {
            continue
        }
    }
    Toast.makeText(this, "无法打开设置页，请在系统设置中手动调整。", Toast.LENGTH_LONG).show()
}

@Composable
private fun DiagnosticLogs(logs: List<String>, onClear: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf("全部") }
    var confirm by rememberSaveable { mutableStateOf(false) }
    SectionCard("本地诊断日志") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${logs.size} 条记录", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { confirm = true }, enabled = logs.isNotEmpty()) { Text("清空日志") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (label in listOf("全部", "定位", "调度", "异常")) {
                FilterChip(selected = filter == label, onClick = { filter = label }, label = { Text(label) })
            }
        }
        val visible = if (filter == "全部") logs else logs.filter { logCategory.find(it)?.value == filter }
        if (visible.isEmpty()) {
            Text(if (logs.isEmpty()) "暂无诊断日志" else "暂无此类日志", style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(
                visible.joinToString("\n\n"),
                modifier = Modifier.padding(vertical = 4.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("清空全部本地诊断日志？") },
            text = { Text("仅清空诊断日志，不影响当日上班去重与下班倒计时状态。") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onClear()
                }) { Text("确认清空", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        )
    }
}

private val logCategory = Regex("定位|调度|异常")
