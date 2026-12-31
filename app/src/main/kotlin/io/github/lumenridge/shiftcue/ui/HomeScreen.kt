package io.github.lumenridge.shiftcue.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.domain.calendar.DayStatus
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.domain.due
import io.github.lumenridge.shiftcue.runtime.Delivery
import io.github.lumenridge.shiftcue.runtime.RunState
import io.github.lumenridge.shiftcue.runtime.nextWindow
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing as Space
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val hourMinute = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
private const val HEALTH_CARD_INDEX = 3

@Composable
fun HomeScreen(
    config: ShiftCueConfig,
    state: RunState,
    calendar: WorkCalendar,
    permissions: PermissionHealth,
    backgroundRequested: Boolean,
    dirty: Boolean,
    missingTarget: Boolean,
    lastWarning: String?,
    onToggle: (Boolean) -> Unit,
    onCorrect: (LocalTime) -> Unit,
    onPermission: (Int) -> Unit,
    onOpen: () -> Unit,
    onPlace: () -> Unit,
    onLink: () -> Unit,
    onDiagnostics: (Boolean) -> Unit,
) {
    val now = currentTime()
    val today = now.toLocalDate()
    val ready = permissions.checks.all { it }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var guide by rememberSaveable { mutableStateOf(false) }
    var highlight by remember(ready) { mutableStateOf(false) }
    var editingDay by rememberSaveable { mutableStateOf<String?>(null) }
    val displayState = if (dirty) state.copy(enabled = false, start = null) else state
    val canCorrect = displayState.enabled && config.rules.offDutyEnabled && state.departure?.day != today

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(top = Space.md, bottom = Space.bottomListClearance),
        verticalArrangement = Arrangement.spacedBy(Space.cardStackGap),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.cardStackGap)) {
                if (dirty) {
                    Banner("上次停用状态未完全写入，重启前将继续尝试补偿取消。", Tone.ERROR)
                }
                MasterCard(config, displayState, calendar, now, ready, onPlace) { checked ->
                    when {
                        !checked -> onToggle(false)
                        !config.place.configured -> guide = true
                        !ready -> {
                            highlight = true
                            scope.launch { list.animateScrollToItem(HEALTH_CARD_INDEX) }
                        }
                        else -> onToggle(true)
                    }
                }
            }
        }
        item {
            ArrivalCard(
                config, calendar, now, state.arrival?.takeIf { it.day == today },
                missingTarget, onOpen, onLink,
            )
        }
        item {
            DepartureCard(displayState, config.rules, now, canCorrect) { editingDay = today.toString() }
        }
        item {
            HealthCard(permissions, backgroundRequested, highlight, displayState.enabled && !ready, lastWarning, onPermission)
        }
        item {
            SectionCard("快捷诊断与测试") {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    verticalArrangement = Arrangement.spacedBy(Space.xs),
                ) {
                    OutlinedButton(
                        onClick = { onDiagnostics(false) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = Space.xs),
                    ) {
                        Text("实时定位诊断")
                    }
                    OutlinedButton(
                        onClick = { onDiagnostics(true) },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = Space.xs),
                    ) {
                        Text("测试提醒通知")
                    }
                }
                Caption("诊断与测试不会触发正式提醒或开始下班计时。")
            }
        }
    }

    if (guide) {
        AlertDialog(
            onDismissRequest = { guide = false },
            title = { Text("尚未配置地点") },
            text = { Text("请先设置上班地点的坐标和触发半径，再开启自动提醒。") },
            dismissButton = { TextButton(onClick = { guide = false }) { Text("取消") } },
            confirmButton = {
                Button(onClick = {
                    guide = false
                    onPlace()
                }) { Text("前往配置地点") }
            },
        )
    }
    if (editingDay == today.toString() && canCorrect) {
        val start = state.start?.takeIf { it.day == today }?.at?.atZone(now.zone)
        TimeDialog(
            title = "手动记录 / 修正今日到岗时间",
            initial = (start ?: now).toLocalTime(),
            onDismiss = { editingDay = null },
            onConfirm = { selected ->
                val current = ZonedDateTime.now()
                if (current.toLocalDate() != today || current.zone != now.zone) {
                    editingDay = null
                } else if (!today.atTime(selected).atZone(now.zone).isAfter(current)) {
                    editingDay = null
                    onCorrect(selected)
                }
            },
        ) { selected ->
            val opened = today.atTime(selected).atZone(now.zone)
            val due = config.rules.due(opened)
            when {
                opened.isAfter(now) -> Banner("到岗时间不能晚于当前时间。", Tone.ERROR)
                due.toLocalDate() != today -> Banner(
                    "预计下班时刻为次日 ${due.format(hourMinute)}，确认后将取消旧闹钟，跨日不补发。",
                    Tone.EXPIRED,
                )
                else -> Banner("预计下班 ${due.format(hourMinute)}。确认后将取消旧下班闹钟并按新时间重排。")
            }
        }
    }
}

// 普通状态只在整分钟和回到前台时更新。逐秒刷新局限在可见的倒计时内。
@Composable
private fun currentTime(seconds: Boolean = false): ZonedDateTime {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val time by produceState(ZonedDateTime.now(), lifecycle, seconds) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = ZonedDateTime.now()
                value = now
                delay((if (seconds) 1L else 60L - now.second) * 1000L - now.nano / 1_000_000)
            }
        }
    }
    return time
}

@Composable
private fun MasterCard(
    config: ShiftCueConfig,
    state: RunState,
    calendar: WorkCalendar,
    now: ZonedDateTime,
    ready: Boolean,
    onPlace: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val configured = config.place.configured
    val paused = state.enabled && !ready
    val next = if (configured && state.enabled && ready) {
        nextWindow(now, config.rules, calendar, state)
    } else null
    val title = when {
        !configured -> "尚未配置地点"
        paused -> "服务已暂停（权限受限）"
        state.enabled -> "自动提醒已开启"
        else -> "自动提醒已停用"
    }
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = when {
                paused -> colors.errorContainer
                state.enabled -> colors.primaryContainer
                else -> colors.surfaceContainerHigh
            },
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().animateContentSize().padding(Space.heroCardPadding),
            verticalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                Switch(
                    checked = state.enabled,
                    onCheckedChange = onToggle,
                    thumbContent = {
                        Icon(
                            if (state.enabled) Icons.Outlined.Check else Icons.Outlined.Close,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize),
                        )
                    },
                    modifier = Modifier.semantics {
                        contentDescription = "自动提醒总开关"
                        stateDescription = title
                    },
                )
            }
            when {
                !configured -> {
                    StatusPill("待配置", Tone.EXPIRED)
                    Button(onClick = onPlace, modifier = Modifier.fillMaxWidth()) { Text("前往配置上班地点") }
                }
                !ready -> {
                    StatusPill(if (paused) "已暂停" else "待授权", Tone.ERROR)
                    Text("请检查下方权限与系统定位开关。", style = MaterialTheme.typography.bodyMedium)
                }
                !state.enabled -> StatusPill("未运行", Tone.EXPIRED)
                next == null -> {
                    StatusPill("暂无排程", Tone.EXPIRED)
                    Text("请在「日程」中检查工作日与离线日历覆盖年份。")
                }
                next.isEqual(now) -> {
                    StatusPill("监听窗进行中", Tone.SUCCESS)
                    Text("今日 ${config.rules.windowEnd} 截止")
                }
                else -> {
                    StatusPill("等待启动", Tone.SUCCESS)
                    val date = next.toLocalDate()
                    val day = when (date) {
                        now.toLocalDate() -> "今天"
                        now.toLocalDate().plusDays(1) -> "明天"
                        else -> date.toString()
                    }
                    val kind = if (calendar.rules.exceptions[date] == DayException.ENABLE) "临时补班" else "工作日"
                    Text("下次启动：$day ${next.format(hourMinute)}（$kind）", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ArrivalCard(
    config: ShiftCueConfig,
    calendar: WorkCalendar,
    now: ZonedDateTime,
    delivery: Delivery?,
    missingTarget: Boolean,
    onOpen: () -> Unit,
    onLink: () -> Unit,
) {
    val today = now.toLocalDate()
    val rules = config.rules
    val day = when (calendar.rules.exceptions[today]) {
        DayException.SKIP -> "休息日 · 单日跳过"
        DayException.ENABLE -> "工作日 · 临时补班"
        null -> when (calendar.dayStatus(today)) {
            DayStatus.WORKDAY -> "工作日"
            DayStatus.DAY_OFF -> "休息日"
            DayStatus.UNKNOWN_YEAR -> "日历未覆盖 ${today.year} 年，请在「日程」导入或切换模式"
        }
    }
    SectionCard("今日上班状态") {
        if (delivery == null) {
            StatusPill("未触发", Tone.EXPIRED)
        } else {
            DeliveryBanner(delivery, now, "到岗")
        }
        Text("今日 · $day", style = MaterialTheme.typography.bodyMedium)
        rules.exceptionNotes[today]?.takeIf { it.isNotBlank() }?.let { Caption(it) }
        Caption("监听窗口 ${rules.windowStart}–${rules.windowEnd} · ${now.zone.id}（跟随系统）")
        if (config.targetAppPackage != null) {
            if (missingTarget) {
                Banner("未找到所选应用，请重新配置。", Tone.ERROR) {
                    TextButton(onClick = onLink) { Text("去重新配置") }
                }
            } else {
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                    Box(Modifier.weight(1f)) { Caption("主页手动打开不计入下班计时") }
                    FilledTonalButton(onClick = onOpen) { Text("打开目标应用") }
                }
            }
        }
    }
}

@Composable
private fun DeliveryBanner(delivery: Delivery, now: ZonedDateTime, kind: String) {
    val time = delivery.at.atZone(now.zone).format(hourMinute)
    if (delivery.submitted) {
        Banner("$time 已提交${kind}提醒", Tone.SUCCESS)
        Caption("仅代表已向系统提交通知，不代表已听到。今日不会重复提醒。")
    } else {
        Banner(
            "$time 已预占，提交结果不确定。今日${kind}提醒已保存去重记录，系统通知提交异常。为防重复打扰，不会自动重发，请手动确认打卡。",
            Tone.WARNING,
        )
    }
}

@Composable
private fun DepartureCard(
    state: RunState,
    rules: RuleProfile,
    now: ZonedDateTime,
    canCorrect: Boolean,
    onEdit: () -> Unit,
) {
    val today = now.toLocalDate()
    val delivery = state.departure?.takeIf { it.day == today }
    val start = state.start
    SectionCard("今日下班倒计时") {
        when {
            delivery != null -> DeliveryBanner(delivery, now, "下班")
            !rules.offDutyEnabled -> Banner("下班提醒已关闭，可在「联动」中开启。", Tone.EXPIRED)
            !state.enabled -> Banner("未开始计时。请先开启自动提醒。", Tone.EXPIRED)
            start == null || start.day != today -> {
                if (start != null && start.day == today.minusDays(1) && state.departure?.day != start.day) {
                    Banner("昨日下班提醒已过期，跨日不补发。", Tone.EXPIRED)
                }
                StatusPill("未开始计时", Tone.EXPIRED)
                Text(
                    "点击今日正式上班通知后自动开始计时，重复点击不会顺延。也可在下方手动补记。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            else -> {
                val opened = start.at.atZone(now.zone)
                val due = rules.due(opened)
                if (due.toLocalDate() != today) {
                    Banner("已过期（跨日不补发）。预计下班时刻 ${due.toLocalDate()} ${due.format(hourMinute)} 不在今日。", Tone.EXPIRED)
                } else {
                    Countdown(due)
                    Caption(formula(rules, opened, due))
                }
                val source = if (start.manual) "手动修正" else "正式上班通知"
                StatusPill("来自$source ${opened.format(hourMinute)}", Tone.INFO)
            }
        }
        if (canCorrect) {
            FilledTonalButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                Text("手动记录 / 修正今日到岗时间")
            }
        }
    }
}

private fun formula(rules: RuleProfile, opened: ZonedDateTime, due: ZonedDateTime): String {
    val minutes = rules.workDurationMinutes
    val elapsed = "${opened.format(hourMinute)} + ${minutes / 60}h${minutes % 60}m"
    val rule = if (rules.useEarliestFloor) "max($elapsed, ${rules.earliestOffDutyTime})" else elapsed
    return "$rule = ${due.format(hourMinute)}"
}

@Composable
private fun Countdown(due: ZonedDateTime) {
    val now = currentTime(seconds = true)
    val remaining = Duration.between(now, due)
    if (!due.isAfter(now)) {
        Banner("已到预计下班时刻 ${due.format(hourMinute)}，尚无提醒提交记录。")
        return
    }
    val seconds = remaining.seconds + if (remaining.nano == 0) 0 else 1
    val h = seconds / 3600
    val m = seconds / 60 % 60
    val s = seconds % 60
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val display = MaterialTheme.typography.displaySmall
        val fontSize = with(LocalDensity.current) {
            val limit = (maxWidth / 5f).toSp()
            if (display.fontSize > limit) limit else display.fontSize
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(Space.xxs),
        ) {
            Text(
                String.format(Locale.ROOT, "%02d:%02d:%02d", h, m, s),
                style = display.copy(fontSize = fontSize),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clearAndSetSemantics { contentDescription = "距下班还有${h}小时${m}分${s}秒" },
            )
            Column {
                Caption("预计下班")
                Text(due.format(hourMinute), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}

private val checks = listOf(
    "精确位置" to "监听窗内测距，或主动获取当前位置。",
    "后台始终允许位置" to "锁屏或在后台时，允许闹钟启动定位监听。",
    "通知与提醒渠道" to "允许应用发送通知，并开启上班和下班提醒渠道。",
    "精确闹钟" to "在系统设置中重新允许“闹钟和提醒”后，请返回本应用一次，立即恢复闹钟。部分机型未开启自启动时会拦截后台广播。",
    "系统定位开关" to "开启设备定位后才能获取位置。",
)

@Composable
private fun HealthCard(
    permissions: PermissionHealth,
    backgroundRequested: Boolean,
    highlight: Boolean,
    paused: Boolean,
    lastWarning: String?,
    onPermission: (Int) -> Unit,
) {
    val health = permissions.checks
    val notifications = permissions.notifications
    val missing = (0..3).count { health.getOrNull(it) != true }
    val locationOff = health.getOrNull(4) != true
    val border = if (highlight || paused) {
        Modifier.border(2.dp, MaterialTheme.colorScheme.error, MaterialTheme.shapes.large)
    } else Modifier
    Box(border) {
        SectionCard("权限健康检查") {
            if (paused) {
                val log = lastWarning?.let { "\n最近日志：$it" }.orEmpty()
                Banner("权限受限或系统定位已关闭，监听已暂停。请检查以下设置。$log", Tone.ERROR)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                if (missing == 0) StatusPill("4/4 权限已就绪", Tone.SUCCESS)
                else StatusPill("缺 $missing 项权限", Tone.ERROR)
                if (locationOff) StatusPill("系统定位已关闭", Tone.ERROR)
            }
            checks.forEachIndexed { index, (name, purpose) ->
                val action = permissions.action(index, backgroundRequested)
                val hint = if (index == 1 && action != HealthAction.REVIEW) {
                    "$purpose 请在位置信息中选择“始终允许”。"
                } else purpose
                CheckRow(name, hint, action) { onPermission(index) }
                if (index == 2 && notifications?.appEnabled == true) {
                    ChannelAdvice(notifications.arrival)
                    ChannelAdvice(notifications.departure)
                }
            }
            CheckRow(
                "电池优化 / 后台运行（建议）",
                if (permissions.batteryExempt) {
                    "已忽略系统电池优化。如为国产 ROM，请另行确认“应用启动管理”中的自启动与后台活动已开启。"
                } else {
                    "请在系统“电池优化 / 应用启动管理”中将本应用设为“无限制”，允许自启动与后台活动，减少开机或权限恢复广播被拦截的情况。"
                },
                action = permissions.action(5),
            ) { onPermission(5) }
        }
    }
}

@Composable
private fun CheckRow(name: String, purpose: String, action: HealthAction, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val extended = LocalExtendedColors.current
    val ready = action == HealthAction.REVIEW
    val advisory = action == HealthAction.CHECK
    val missing = !ready && !advisory
    val status = when {
        ready -> "已就绪"
        advisory -> "可选建议"
        else -> "未就绪"
    }
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (missing) colors.errorContainer else colors.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(Space.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            Icon(
                when {
                    ready -> Icons.Outlined.CheckCircle
                    advisory -> Icons.Outlined.Info
                    else -> Icons.Outlined.Warning
                },
                contentDescription = null,
                tint = when {
                    ready -> extended.success
                    advisory -> extended.info
                    else -> colors.onErrorContainer
                },
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) { stateDescription = status },
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                Text(if (missing) "$name · 未就绪" else name, style = MaterialTheme.typography.titleSmall)
                Text(purpose, style = MaterialTheme.typography.bodySmall)
            }
            val button = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "检查$name" }
            val padding = PaddingValues(horizontal = Space.xs)
            if (ready) {
                TextButton(
                    onClick = onClick,
                    modifier = button,
                    contentPadding = padding,
                    colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
                ) { Text(action.label) }
            } else {
                FilledTonalButton(onClick = onClick, modifier = button, contentPadding = padding) {
                    Text(action.label)
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, tone: Tone) {
    val colors = MaterialTheme.colorScheme
    val extended = LocalExtendedColors.current
    val (background, foreground, icon) = when (tone) {
        Tone.SUCCESS -> Triple(extended.successContainer, extended.onSuccessContainer, Icons.Outlined.CheckCircle)
        Tone.ERROR -> Triple(colors.errorContainer, colors.onErrorContainer, Icons.Outlined.Warning)
        Tone.EXPIRED -> Triple(extended.neutralExpiredContainer, extended.onNeutralExpiredContainer, ClockIcon)
        Tone.INFO -> Triple(extended.infoContainer, extended.onInfoContainer, Icons.Outlined.Info)
        Tone.WARNING -> Triple(extended.warningContainer, extended.onWarningContainer, Icons.Outlined.Warning)
    }
    Surface(
        color = background,
        contentColor = foreground,
        shape = RoundedCornerShape(50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xxs),
            horizontalArrangement = Arrangement.spacedBy(Space.xxs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, null, modifier = Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun Caption(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
