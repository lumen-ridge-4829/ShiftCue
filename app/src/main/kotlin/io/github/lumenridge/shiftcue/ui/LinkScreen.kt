package io.github.lumenridge.shiftcue.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.due
import io.github.lumenridge.shiftcue.domain.validPackageName
import io.github.lumenridge.shiftcue.platform.LaunchableApp
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LinkScreen(
    config: ShiftCueConfig,
    apps: List<LaunchableApp>,
    onSave: (ShiftCueConfig) -> Unit,
) {
    val rules = config.rules
    var target by rememberFormField(config.targetAppPackage)
    var enabled by rememberFormField(rules.offDutyEnabled)
    var duration by rememberFormField(rules.workDurationMinutes)
    var useFloor by rememberFormField(rules.useEarliestFloor)
    var floor by rememberFormField(rules.earliestOffDutyTime)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var entering by rememberSaveable { mutableStateOf(false) }
    var timing by rememberSaveable { mutableStateOf(false) }
    val selection = apps.firstOrNull { it.packageName == target }
    val missing = target != null && selection == null
    val draft = rules.copy(
        offDutyEnabled = enabled,
        workDurationMinutes = duration,
        useEarliestFloor = useFloor,
        earliestOffDutyTime = floor,
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard("上班提醒联动目标应用") {
                TargetSummary(target, selection)
                if (missing) {
                    Banner(
                        "原选定应用已卸载或无法从桌面启动。点击通知时会提示“未找到所选应用，请重新配置”，返回主页且不开始下班计时。",
                        Tone.ERROR,
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { choosing = true }) {
                        Text(if (missing) "重新选择" else "选择已安装应用")
                    }
                    if (missing) {
                        OutlinedButton(onClick = { target = null }) { Text("改为仅提醒") }
                    }
                    OutlinedButton(onClick = { entering = true }) { Text("手动输入包名") }
                }
            }
        }
        item {
            SectionCard("下班满时提醒规则") {
                RuleSwitch("开启下班满时提醒", enabled) { enabled = it }
                if (enabled) {
                    Text("最低工时（最多 16 小时）")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DurationMenu(duration / 60, "小时", 16) {
                            duration = (it * 60 + duration % 60).coerceAtMost(960)
                        }
                        DurationMenu(duration % 60, "分钟", if (duration == 960) 0 else 59) {
                            duration = duration / 60 * 60 + it
                        }
                    }
                    RuleSwitch("启用最早下班时刻", useFloor) { useFloor = it }
                    if (useFloor) {
                        OutlinedButton(onClick = { timing = true }, modifier = Modifier.fillMaxWidth()) {
                            Text("最早下班时刻  $floor")
                        }
                    }
                    DueExamples(draft)
                } else {
                    Banner("关闭后仅保留上班提醒。")
                }
            }
        }
        item {
            Button(
                enabled = target?.let(::validPackageName) != false,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                onClick = { onSave(config.copy(targetAppPackage = target, rules = draft)) },
            ) { Text("保存联动配置") }
        }
    }
    if (choosing) {
        AppSheet(apps, target, onDismiss = { choosing = false }) {
            target = it
            choosing = false
        }
    }
    if (entering) {
        PackageDialog(target.orEmpty(), onDismiss = { entering = false }) {
            target = it
            entering = false
        }
    }
    if (timing) {
        TimeDialog(
            title = "最早下班时刻",
            initial = floor,
            onDismiss = { timing = false },
            onConfirm = {
                floor = it
                timing = false
            },
        )
    }
}

@Composable
private fun TargetSummary(target: String?, app: LaunchableApp?) {
    val colors = LocalExtendedColors.current
    val missing = target != null && app == null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        LauncherIcon(target)
        Column(Modifier.weight(1f)) {
            Text(app?.label ?: if (missing) "未找到所选应用" else "不打开任何应用")
            if (target != null) {
                Text(target, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
            }
        }
        Surface(
            shape = RoundedCornerShape(50),
            color = when {
                missing -> MaterialTheme.colorScheme.errorContainer
                target == null -> colors.infoContainer
                else -> colors.successContainer
            },
            contentColor = when {
                missing -> MaterialTheme.colorScheme.onErrorContainer
                target == null -> colors.onInfoContainer
                else -> colors.onSuccessContainer
            },
        ) {
            Text(
                when {
                    missing -> "已卸载"
                    target == null -> "仅提醒"
                    else -> "已安装"
                },
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

@Composable
private fun LauncherIcon(packageName: String?) {
    val modifier = Modifier.size(40.dp)
    if (packageName == null) {
        Icon(Icons.Default.Notifications, contentDescription = null, modifier = modifier)
        return
    }
    val manager = LocalContext.current.packageManager
    val px = with(LocalDensity.current) { 40.dp.roundToPx() }
    val icon by produceState<ImageBitmap?>(null, packageName, px) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                val drawable = manager.getApplicationIcon(packageName)
                val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
                drawable.setBounds(0, 0, px, px)
                drawable.draw(Canvas(bitmap))
                bitmap.asImageBitmap()
            } catch (_: PackageManager.NameNotFoundException) {
                null
            } catch (_: RuntimeException) {
                // A launcher can disappear or lose its drawable while the list is visible.
                null
            }
        }
    }
    val loaded = icon
    if (loaded == null) {
        Icon(AppsIcon, contentDescription = null, modifier = modifier)
    } else {
        Image(loaded, contentDescription = null, modifier = modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppSheet(
    apps: List<LaunchableApp>,
    target: String?,
    onDismiss: () -> Unit,
    onChoose: (String?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val options = remember(apps) { apps.filter { validPackageName(it.packageName) } }
    val filtered = remember(options, query) {
        val text = query.trim()
        options.filter { it.label.contains(text, true) || it.packageName.contains(text, true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        val focus = LocalFocusManager.current
        val list = rememberLazyListState()
        LaunchedEffect(query) { list.scrollToItem(0) }
        Column(Modifier.fillMaxWidth().imePadding()) {
            SearchBar(
                inputField = {
                    SearchBarDefaults.InputField(
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = { focus.clearFocus() },
                        expanded = false,
                        onExpandedChange = {},
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        placeholder = { Text("搜索应用名称或包名") },
                    )
                },
                expanded = false,
                onExpandedChange = {},
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                windowInsets = WindowInsets(0),
            ) {}
            ListItem(
                modifier = Modifier.clickable(role = Role.Button) { onChoose(null) },
                headlineContent = { Text("仅提醒，不打开任何应用") },
                leadingContent = { LauncherIcon(null) },
                trailingContent = {
                    if (target == null) Icon(Icons.Default.Check, contentDescription = "已选中")
                },
            )
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                if (filtered.isEmpty()) {
                    item { Text("未找到匹配的桌面应用，可关闭后手动输入包名。", Modifier.padding(16.dp)) }
                }
                items(filtered, key = { it.packageName }) { app ->
                    ListItem(
                        modifier = Modifier.clickable(role = Role.Button) { onChoose(app.packageName) },
                        leadingContent = { LauncherIcon(app.packageName) },
                        headlineContent = { Text(app.label) },
                        supportingContent = { Text(app.packageName, fontFamily = FontFamily.Monospace) },
                        trailingContent = {
                            if (app.packageName == target) Icon(Icons.Default.Check, contentDescription = "已选中")
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PackageDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf(initial) }
    val packageName = input.trim()
    val valid = validPackageName(packageName)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("手动输入包名") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Android 应用包名") },
                    singleLine = true,
                    isError = input.isNotEmpty() && !valid,
                    supportingText = {
                        Text(
                            if (packageName == LocalContext.current.packageName) "无法选择本应用。"
                            else if (packageName.length > 255) "包名不能超过 255 个字符。"
                            else "至少两段，用英文句点隔开。每段以字母开头，可含数字和下划线。",
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(packageName) }) { Text("确认") }
        },
    )
}

@Composable
private fun RuleSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .semantics { stateDescription = if (checked) "已开启" else "已关闭" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun DurationMenu(value: Int, unit: String, maximum: Int, onChange: (Int) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = maximum > 0, onClick = { expanded = true }) {
            Text("$value $unit")
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in 0..maximum) {
                DropdownMenuItem(
                    text = { Text("$option $unit") },
                    onClick = {
                        onChange(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
private fun DueExamples(rules: RuleProfile) {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("规则实时试算", style = MaterialTheme.typography.titleSmall)
            Text(if (rules.useEarliestFloor) "max(到岗时间 + 工时, ${rules.earliestOffDutyTime})" else "到岗时间 + 工时")
            for (sample in listOf(LocalTime.of(8, 40), LocalTime.of(9, 25))) {
                val due = rules.due(today.atTime(sample).atZone(zone))
                val result = if (due.toLocalDate() == today) "${due.toLocalTime()} 提醒"
                    else "次日 ${due.toLocalTime()}，过期不发"
                Text("$sample 到岗 → $result", fontFamily = FontFamily.Monospace)
            }
            Text(
                "仅首次点击正式上班通知触发计时，重复点击不顺延。跨过次日 00:00 自动标记过期，不跨日补发。",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
