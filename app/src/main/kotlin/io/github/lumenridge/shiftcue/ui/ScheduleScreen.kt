package io.github.lumenridge.shiftcue.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.lumenridge.shiftcue.data.LocalCalendar
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.CalendarMode
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import io.github.lumenridge.shiftcue.domain.calendar.validCalendarUrl
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime

@Composable
fun ScheduleScreen(
    config: ShiftCueConfig,
    catalog: Map<HolidayRegion, LocalCalendar>,
    refresh: CalendarRefresh,
    onRefresh: (HolidayRegion, String?) -> Unit,
    onImport: () -> Unit,
    onSave: (ShiftCueConfig) -> Unit,
) {
    val rules = config.rules
    val calendar = rules.calendar
    var start by rememberFormField(rules.windowStart)
    var end by rememberFormField(rules.windowEnd)
    var mode by rememberFormField(calendar.mode)
    var weekdays by rememberFormField(calendar.weekdays)
    // Both maps start as "{}". Keep their drafts distinct when only an exception is saved.
    var exceptions by rememberFormField(calendar.exceptions, "exceptions")
    var notes by rememberFormField(rules.exceptionNotes, "exceptionNotes")
    var draftRegion by rememberFormField(calendar.region)
    var sourceDrafts by rememberFormField(mapOf(calendar.region to calendar.sourceUrl.orEmpty()))
    var editingStart by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var addingException by rememberSaveable { mutableStateOf(false) }
    val statutory = mode == CalendarMode.CHINA_STATUTORY
    val region = draftRegion
    val sourceDraft = sourceDrafts[region].orEmpty()
    val sourceUrl = sourceDraft.trim().ifEmpty { null }
    val invalidSource = sourceUrl != null && !validCalendarUrl(sourceUrl)
    val now = ZonedDateTime.now()
    val today = now.toLocalDate()
    val minutes = (end.toSecondOfDay() - start.toSecondOfDay()) / 60
    val error = when {
        minutes <= 0 -> "开始时间必须早于截止时间。"
        minutes < 5 -> "监听窗口至少需要 5 分钟。"
        else -> null
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard("上班监听窗口") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    WindowTime("开始时间（含）", start, error != null, Modifier.weight(1f)) {
                        editingStart = true
                    }
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                    WindowTime("截止时间（不含）", end, error != null, Modifier.weight(1f)) {
                        editingStart = false
                    }
                }
                if (error == null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            "共 ${minutes / 60} 小时 ${minutes % 60} 分钟",
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    Banner(error, Tone.ERROR)
                }
                Text("从开始时刻起监听，到达截止时刻立即停止定位。")
                val offset = if (now.offset == ZoneOffset.UTC) "+00:00" else now.offset.id
                Banner("当前时区 ${now.zone.id} (UTC$offset) · 跟随系统，时区变更时自动重排闹钟。")
            }
        }
        item {
            SectionCard("工作日历模式") {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    CalendarMode.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = mode == option,
                            onClick = { mode = option },
                            shape = SegmentedButtonDefaults.itemShape(index, CalendarMode.entries.size),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(if (option == CalendarMode.CUSTOM_WEEKDAYS) "自定义星期" else "离线法定日历")
                        }
                    }
                }
                if (!statutory) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.values().forEach { day ->
                            val checked = day in weekdays
                            FilterChip(
                                selected = checked,
                                onClick = { weekdays = if (checked) weekdays - day else weekdays + day },
                                label = { Text("周${"一二三四五六日"[day.ordinal]}") },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            )
                        }
                    }
                    if (weekdays.isEmpty()) {
                        Banner("未选择任何工作日，只有单日补班例外会触发自动监听。", Tone.WARNING)
                    }
                } else {
                    val activeRegion = calendar.region.takeIf { calendar.mode == CalendarMode.CHINA_STATUTORY }
                    if (activeRegion != region) {
                        Text("当前生效 · ${activeRegion?.displayName ?: "自定义星期"}。保存日程后应用所选地区。")
                    }
                    HolidayPanel(
                        region = region,
                        onRegionChange = { draftRegion = it },
                        local = catalog[region],
                        year = today.year,
                        sourceDraft = sourceDraft,
                        onSourceChange = { sourceDrafts = sourceDrafts + (region to it) },
                        invalidSource = invalidSource,
                        hasSourceUrl = sourceUrl != null,
                        refresh = refresh,
                        onRefresh = { onRefresh(region, sourceUrl) },
                        onImport = onImport,
                    )
                }
            }
        }
        item {
            SectionCard("单日例外管理") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("优先级最高", Modifier.weight(1f))
                    TextButton(onClick = { addingException = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("添加例外")
                    }
                }
                val dates = exceptions.keys.filter { it >= today }.sorted()
                val colors = LocalExtendedColors.current
                if (dates.isEmpty()) Text("暂无今天及以后的请假或补班例外。")
                dates.forEach { date ->
                    val skip = exceptions[date] == DayException.SKIP
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(date.toString(), fontFamily = FontFamily.Monospace)
                            notes[date]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (skip) colors.warningContainer else colors.successContainer,
                            contentColor = if (skip) colors.onWarningContainer else colors.onSuccessContainer,
                        ) {
                            Text(
                                if (skip) "跳过" else "补班",
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                        IconButton(onClick = {
                            exceptions = exceptions - date
                            notes = notes - date
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "删除 ${date} 的例外")
                        }
                    }
                }
            }
        }
        item {
            Button(
                enabled = error == null && (!statutory || !invalidSource),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                onClick = {
                    onSave(config.copy(rules = rules.copy(
                        windowStart = start,
                        windowEnd = end,
                        calendar = calendar.copy(
                            mode = mode,
                            weekdays = weekdays,
                            exceptions = exceptions,
                            region = if (statutory) region else calendar.region,
                            sourceUrl = if (statutory) sourceUrl else calendar.sourceUrl,
                        ),
                        exceptionNotes = notes.filterKeys { it in exceptions },
                    )))
                },
            ) { Text("保存日程配置") }
        }
    }
    editingStart?.let { isStart ->
        TimeDialog(
            title = if (isStart) "开始时间（含）" else "截止时间（不含）",
            initial = if (isStart) start else end,
            onDismiss = { editingStart = null },
            onConfirm = {
                if (isStart) start = it else end = it
                editingStart = null
            },
        )
    }
    if (addingException) {
        ExceptionDialog(today, exceptions, notes, onDismiss = { addingException = false }) { date, type, note ->
            exceptions = exceptions + (date to type)
            notes = if (note.isEmpty()) notes - date else notes + (date to note)
            addingException = false
        }
    }
}

@Composable
private fun HolidayPanel(
    region: HolidayRegion,
    onRegionChange: (HolidayRegion) -> Unit,
    local: LocalCalendar?,
    year: Int,
    sourceDraft: String,
    onSourceChange: (String) -> Unit,
    invalidSource: Boolean,
    hasSourceUrl: Boolean,
    refresh: CalendarRefresh,
    onRefresh: () -> Unit,
    onImport: () -> Unit,
) {
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val years = local?.pack?.years.orEmpty().keys.sorted()
    val availableOnline = region != HolidayRegion.CUSTOM_IMPORTED || hasSourceUrl
    Text("日历地区", style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HolidayRegion.entries.forEach { option ->
            Row(
                Modifier.heightIn(min = 48.dp)
                    .selectable(region == option, role = Role.RadioButton, onClick = { onRegionChange(option) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = region == option, onClick = null)
                Text(option.displayName, Modifier.padding(horizontal = 8.dp))
            }
        }
    }

    Text(
        when (region) {
            HolidayRegion.CN_MAINLAND -> "中国大陆法定调休离线包"
            HolidayRegion.JAPAN -> "日本法定节假日离线包"
            HolidayRegion.CUSTOM_IMPORTED -> "自定义导入日历"
        },
        style = MaterialTheme.typography.titleSmall,
    )
    Text("数据来源 · ${local?.source ?: "暂无"}")
    Text("覆盖年份 · ${years.joinToString("、").ifEmpty { "暂无" }}")
    Text("最后更新时间 · ${local?.updatedAt ?: "暂无"}")
    Text("单日请假或补班例外优先于日历规则。")
    if (year !in years) {
        Banner("离线日历未覆盖 ${year} 年。未覆盖的日期仅按单日例外处理。", Tone.WARNING)
    }

    Text("日常提醒使用本地日历。仅手动刷新时联网。")
    FilledTonalButton(
        onClick = onRefresh,
        enabled = availableOnline && !invalidSource && !refresh.loading,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        if (refresh.loading) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(
            when {
                !refresh.loading -> "在线刷新节假日数据"
                refresh.region != null && refresh.region != region -> "正在刷新${refresh.region.displayName}日历…"
                else -> "正在刷新节假日数据…"
            },
        )
    }
    if (refresh.region == region) {
        refresh.message?.let { message ->
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Banner(message, if (refresh.failed) Tone.ERROR else Tone.SUCCESS)
            }
        }
    }
    FilledTonalButton(
        onClick = onImport,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text("导入离线日历（JSON/TXT）")
    }
    Text("本地文件保存到「自定义导入」。选择该地区并保存日程后即可生效。")
    if (!availableOnline) {
        Text("可在高级设置中填写公开 HTTPS 地址来刷新自定义日历。")
    }

    TextButton(onClick = { showAdvanced = !showAdvanced }) {
        Text(if (showAdvanced) "收起高级设置" else "高级设置")
    }
    if (showAdvanced) {
        key(region.name) {
            OutlinedTextField(
                value = sourceDraft,
                onValueChange = onSourceChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("节假日更新地址") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                isError = invalidSource,
                supportingText = {
                    Text(
                        when {
                            invalidSource -> "请输入公开 HTTPS 地址，禁止包含账号、密码或访问令牌。"
                            region == HolidayRegion.CUSTOM_IMPORTED -> "留空时可从本地文件导入。"
                            else -> "留空时使用该地区的默认更新源。"
                        },
                    )
                },
            )
        }
        Text("请勿在地址中填写访问令牌或其他凭据。保存日程后，此地址会进入配置备份。")
    } else if (invalidSource) {
        Banner("请在高级设置中修正节假日更新地址。", Tone.ERROR)
    }
}

private val HolidayRegion.displayName: String
    get() = when (this) {
        HolidayRegion.CN_MAINLAND -> "中国大陆"
        HolidayRegion.JAPAN -> "日本"
        HolidayRegion.CUSTOM_IMPORTED -> "自定义导入"
    }

// A tab may be restored after a backup import. Scope its saved draft to the
// original field value, including across process death where enum hashes change.
@Composable
internal fun <T> rememberFormField(saved: T, field: String = ""): MutableState<T> =
    key(field, saved.toString()) { rememberSaveable(saved) { mutableStateOf(saved) } }

@Composable
private fun WindowTime(
    label: String,
    value: LocalTime,
    invalid: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (invalid) colors.error else colors.outline),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(
                value.toString(),
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Monospace,
                color = if (invalid) colors.error else colors.primary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExceptionDialog(
    today: LocalDate,
    exceptions: Map<LocalDate, DayException>,
    notes: Map<LocalDate, String>,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, DayException, String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val date = selected
    if (date == null) {
        // Material date picker values encode a calendar date at UTC midnight.
        val first = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val futureDates = remember(first) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= first
                override fun isSelectableYear(year: Int) = year >= today.year
            }
        }
        val picker = rememberDatePickerState(initialSelectedDateMillis = first, selectableDates = futureDates)
        val millis = picker.selectedDateMillis
        DatePickerDialog(
            onDismissRequest = onDismiss,
            dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
            confirmButton = {
                TextButton(
                    enabled = millis != null && millis >= first,
                    onClick = {
                        millis?.let { selected = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    },
                ) { Text("下一步") }
            },
        ) {
            DatePicker(state = picker, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
        return
    }

    var type by rememberSaveable(date) { mutableStateOf(exceptions[date] ?: DayException.SKIP) }
    var note by rememberSaveable(date) { mutableStateOf(notes[date].orEmpty()) }
    val existing = date in exceptions
    AlertDialog(
        // Keep the form width stable when the platform retries measurement at the full screen width.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 24.dp),
        onDismissRequest = onDismiss,
        title = { Text(if (existing) "修改单日例外" else "添加单日例外") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { selected = null }) { Text("$date · 重选日期") }
                Column(Modifier.selectableGroup()) {
                    DayException.entries.forEach { option ->
                        val checked = type == option
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .selectable(checked, role = Role.RadioButton, onClick = { type = option }),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(selected = checked, onClick = null)
                            Text(if (option == DayException.SKIP) "临时跳过（请假）" else "临时补班（强制启用）")
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（选填）") },
                    singleLine = true,
                    isError = note.length > 20,
                    supportingText = { Text(if (note.length > 20) "备注最多 20 字" else "${note.length}/20") },
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
        confirmButton = {
            TextButton(enabled = date >= today && note.length <= 20, onClick = { onConfirm(date, type, note.trim()) }) {
                Text(if (existing) "更新" else "添加")
            }
        },
    )
}
