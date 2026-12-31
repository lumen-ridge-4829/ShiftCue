package io.github.lumenridge.shiftcue.ui

import android.icu.text.ListFormatter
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.data.CalendarSource
import io.github.lumenridge.shiftcue.data.LocalCalendar
import io.github.lumenridge.shiftcue.domain.MAX_EXCEPTION_NOTE_LENGTH
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.calendar.CalendarMode
import io.github.lumenridge.shiftcue.domain.calendar.DayException
import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import io.github.lumenridge.shiftcue.domain.calendar.validCalendarUrl
import io.github.lumenridge.shiftcue.domain.exceptionNoteLength
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

private val scheduleTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

internal fun exceptionDateFormat(locale: Locale): DateTimeFormatter =
    DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMMEd"), locale)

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
    val locale = Locale.forLanguageTag(stringResource(R.string.language_code))
    val exceptionDateFormatter = remember(locale) { exceptionDateFormat(locale) }
    val now = ZonedDateTime.now()
    val today = now.toLocalDate()
    val minutes = (end.toSecondOfDay() - start.toSecondOfDay()) / 60
    val error = when {
        minutes <= 0 -> R.string.schedule_window_order_error
        minutes < 5 -> R.string.schedule_window_length_error
        else -> null
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            SectionCard(stringResource(R.string.schedule_window_title)) {
                WindowTimes(
                    start = start,
                    end = end,
                    invalid = error != null,
                    onStart = { editingStart = true },
                    onEnd = { editingStart = false },
                )
                if (error == null) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            stringResource(R.string.schedule_window_duration, minutes / 60, minutes % 60),
                            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                } else {
                    Banner(stringResource(error), Tone.ERROR)
                }
                Text(stringResource(R.string.schedule_window_description))
                val offset = if (now.offset == ZoneOffset.UTC) "+00:00" else now.offset.id
                Banner(stringResource(R.string.schedule_window_timezone, now.zone.id, offset))
            }
        }
        item {
            SectionCard(stringResource(R.string.schedule_mode_title)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    CalendarMode.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = mode == option,
                            onClick = { mode = option },
                            shape = SegmentedButtonDefaults.itemShape(index, CalendarMode.entries.size),
                            icon = {},
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(
                                stringResource(
                                    if (option == CalendarMode.CUSTOM_WEEKDAYS) R.string.schedule_mode_weekdays
                                    else R.string.schedule_mode_holidays,
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (!statutory) {
                    val weekdayStyle = if (locale.language == "ja") TextStyle.NARROW else TextStyle.SHORT
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DayOfWeek.values().forEach { day ->
                            val checked = day in weekdays
                            FilterChip(
                                selected = checked,
                                onClick = { weekdays = if (checked) weekdays - day else weekdays + day },
                                label = { Text(day.getDisplayName(weekdayStyle, locale)) },
                                modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                            )
                        }
                    }
                    if (weekdays.isEmpty()) {
                        Banner(stringResource(R.string.schedule_mode_empty), Tone.WARNING)
                    }
                } else {
                    val activeRegion = calendar.region.takeIf { calendar.mode == CalendarMode.CHINA_STATUTORY }
                    if (activeRegion != region) {
                        val activeName = activeRegion?.localizedName() ?: stringResource(R.string.schedule_mode_weekdays)
                        Text(stringResource(R.string.schedule_mode_current, activeName))
                    }
                    HolidayPanel(
                        region = region,
                        onRegionChange = { draftRegion = it },
                        local = catalog[region],
                        year = today.year,
                        locale = locale,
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
            SectionCard(stringResource(R.string.schedule_exception_title)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.schedule_exception_priority), Modifier.weight(1f))
                    TextButton(onClick = { addingException = true }) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text(stringResource(R.string.schedule_exception_add_action))
                    }
                }
                val dates = exceptions.keys.filter { it >= today }.sorted()
                val colors = LocalExtendedColors.current
                if (dates.isEmpty()) Text(stringResource(R.string.schedule_exception_empty))
                dates.forEach { date ->
                    val skip = exceptions[date] == DayException.SKIP
                    val dateLabel = date.format(exceptionDateFormatter)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(dateLabel)
                            notes[date]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (skip) colors.warningContainer else colors.successContainer,
                            contentColor = if (skip) colors.onWarningContainer else colors.onSuccessContainer,
                        ) {
                            Text(
                                stringResource(if (skip) R.string.schedule_exception_skip else R.string.schedule_exception_enable),
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        IconButton(onClick = {
                            exceptions = exceptions - date
                            notes = notes - date
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.schedule_exception_delete, dateLabel))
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
            ) { Text(stringResource(R.string.schedule_save)) }
        }
    }
    editingStart?.let { isStart ->
        TimeDialog(
            title = stringResource(if (isStart) R.string.schedule_window_start else R.string.schedule_window_end),
            initial = if (isStart) start else end,
            onDismiss = { editingStart = null },
            onConfirm = {
                if (isStart) start = it else end = it
                editingStart = null
            },
        )
    }
    if (addingException) {
        ExceptionDialog(today, exceptionDateFormatter, exceptions, notes, onDismiss = { addingException = false }) { date, type, note ->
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
    locale: Locale,
    sourceDraft: String,
    onSourceChange: (String) -> Unit,
    invalidSource: Boolean,
    hasSourceUrl: Boolean,
    refresh: CalendarRefresh,
    onRefresh: () -> Unit,
    onImport: () -> Unit,
) {
    var showAdvanced by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val years = local?.pack?.years.orEmpty().keys.sorted()
    val availableOnline = region != HolidayRegion.CUSTOM_IMPORTED || hasSourceUrl
    Text(stringResource(R.string.schedule_region_label), style = MaterialTheme.typography.labelLarge)
    FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HolidayRegion.entries.forEach { option ->
            Row(
                Modifier.heightIn(min = 48.dp)
                    .selectable(region == option, role = Role.RadioButton, onClick = { onRegionChange(option) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = region == option, onClick = null)
                Text(option.localizedName(), Modifier.padding(horizontal = 8.dp))
            }
        }
    }

    val packName = when (region) {
        HolidayRegion.CN_MAINLAND -> stringResource(R.string.schedule_pack_mainland)
        HolidayRegion.JAPAN -> stringResource(R.string.schedule_pack_japan)
        HolidayRegion.CUSTOM_IMPORTED -> local?.pack?.source ?: stringResource(R.string.schedule_pack_custom)
    }
    val source = stringResource(when (local?.source) {
        CalendarSource.BUNDLED -> R.string.schedule_source_bundled
        CalendarSource.ONLINE_CACHE -> R.string.schedule_source_cached
        CalendarSource.IMPORTED, CalendarSource.LEGACY_IMPORT -> R.string.schedule_source_imported
        null -> R.string.schedule_calendar_none
    })
    val yearList = if (years.isEmpty()) {
        stringResource(R.string.schedule_calendar_none)
    } else {
        remember(locale, years) {
            ListFormatter.getInstance(locale).format(years)
        }
    }
    val updatedAt = when {
        local?.source == CalendarSource.LEGACY_IMPORT -> stringResource(R.string.schedule_source_legacy_date)
        local?.updatedAt != null -> {
            val value = local.updatedAt
            remember(locale, value) {
                val dateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
                runCatching { LocalDate.parse(value).format(dateFormat) }.getOrDefault(value)
            }
        }
        else -> stringResource(R.string.schedule_calendar_none)
    }
    Text(packName, style = MaterialTheme.typography.titleSmall)
    Text(stringResource(R.string.schedule_source_label, source))
    Text(stringResource(R.string.schedule_calendar_years, yearList))
    Text(stringResource(R.string.schedule_calendar_updated, updatedAt))
    Text(stringResource(R.string.schedule_calendar_priority))
    if (year !in years) {
        Banner(stringResource(R.string.schedule_calendar_uncovered, year), Tone.WARNING)
    }

    Text(stringResource(R.string.schedule_calendar_offline))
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
                !refresh.loading -> stringResource(R.string.schedule_refresh)
                refresh.region != null && refresh.region != region ->
                    stringResource(R.string.schedule_refresh_other_region, refresh.region.localizedName())
                else -> stringResource(R.string.schedule_refresh_loading)
            },
        )
    }
    if (refresh.region == region) {
        refresh.message?.let { message ->
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                Banner(message.resolve(context), if (refresh.failed) Tone.ERROR else Tone.SUCCESS)
            }
        }
    }
    FilledTonalButton(
        onClick = onImport,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(stringResource(R.string.schedule_calendar_import))
    }
    Text(stringResource(R.string.schedule_calendar_import_help))
    if (!availableOnline) {
        Text(stringResource(R.string.schedule_calendar_online_help))
    }

    TextButton(onClick = { showAdvanced = !showAdvanced }) {
        Text(stringResource(if (showAdvanced) R.string.schedule_advanced_hide else R.string.schedule_advanced_show))
    }
    if (showAdvanced) {
        key(region.name) {
            OutlinedTextField(
                value = sourceDraft,
                onValueChange = onSourceChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.schedule_source_url)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                singleLine = true,
                isError = invalidSource,
                supportingText = {
                    Text(
                        stringResource(when {
                            invalidSource -> R.string.schedule_source_url_error
                            region == HolidayRegion.CUSTOM_IMPORTED -> R.string.schedule_source_url_custom_hint
                            else -> R.string.schedule_source_url_preset_hint
                        }),
                    )
                },
            )
        }
        Text(stringResource(R.string.schedule_source_url_backup_notice))
    } else if (invalidSource) {
        Banner(stringResource(R.string.schedule_source_url_error_hidden), Tone.ERROR)
    }
}

@Composable
private fun HolidayRegion.localizedName(): String = stringResource(when (this) {
    HolidayRegion.CN_MAINLAND -> R.string.schedule_region_mainland
    HolidayRegion.JAPAN -> R.string.schedule_region_japan
    HolidayRegion.CUSTOM_IMPORTED -> R.string.schedule_region_custom
})

// A tab may be restored after a backup import. Scope its saved draft to the
// original field value, including across process death where enum hashes change.
@Composable
internal fun <T> rememberFormField(saved: T, field: String = ""): MutableState<T> =
    key(field, saved.toString()) { rememberSaveable(saved) { mutableStateOf(saved) } }

@Composable
private fun WindowTimes(
    start: LocalTime,
    end: LocalTime,
    invalid: Boolean,
    onStart: () -> Unit,
    onEnd: () -> Unit,
) {
    val startLabel = stringResource(R.string.schedule_window_start)
    val endLabel = stringResource(R.string.schedule_window_end)
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 240.dp * maxOf(1f, fontScale)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WindowTime(startLabel, start, invalid, Modifier.fillMaxWidth(), onStart)
                WindowTime(endLabel, end, invalid, Modifier.fillMaxWidth(), onEnd)
            }
        } else {
            Row(
                modifier = Modifier.height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WindowTime(startLabel, start, invalid, Modifier.weight(1f).fillMaxHeight(), onStart)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                WindowTime(endLabel, end, invalid, Modifier.weight(1f).fillMaxHeight(), onEnd)
            }
        }
    }
}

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
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                value.format(scheduleTimeFormat),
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
    dateFormat: DateTimeFormatter,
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
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.schedule_dialog_cancel)) } },
            confirmButton = {
                TextButton(
                    enabled = millis != null && millis >= first,
                    onClick = {
                        millis?.let { selected = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    },
                ) { Text(stringResource(R.string.schedule_dialog_next)) }
            },
        ) {
            DatePicker(state = picker, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
        return
    }

    var type by rememberSaveable(date) { mutableStateOf(exceptions[date] ?: DayException.SKIP) }
    var note by rememberSaveable(date) { mutableStateOf(notes[date].orEmpty()) }
    val existing = date in exceptions
    val noteLength = note.exceptionNoteLength
    val noteTooLong = noteLength > MAX_EXCEPTION_NOTE_LENGTH
    AlertDialog(
        // Keep the form width stable when the platform retries measurement at the full screen width.
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 24.dp),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (existing) R.string.schedule_dialog_edit else R.string.schedule_dialog_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TextButton(onClick = { selected = null }) {
                    Text(stringResource(R.string.schedule_dialog_reselect, date.format(dateFormat)))
                }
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
                            Text(stringResource(
                                if (option == DayException.SKIP) R.string.schedule_dialog_skip
                                else R.string.schedule_dialog_enable,
                            ))
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text(stringResource(R.string.schedule_note_label)) },
                    singleLine = true,
                    isError = noteTooLong,
                    supportingText = {
                        Text(if (noteTooLong) stringResource(R.string.schedule_note_error, MAX_EXCEPTION_NOTE_LENGTH)
                        else stringResource(R.string.schedule_note_count, noteLength, MAX_EXCEPTION_NOTE_LENGTH))
                    },
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.schedule_dialog_cancel)) } },
        confirmButton = {
            TextButton(enabled = date >= today && !noteTooLong, onClick = { onConfirm(date, type, note.trim()) }) {
                Text(stringResource(if (existing) R.string.schedule_dialog_confirm_edit else R.string.schedule_dialog_confirm_add))
            }
        },
    )
}
