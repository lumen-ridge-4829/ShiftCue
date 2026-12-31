package io.github.lumenridge.shiftcue.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.lumenridge.shiftcue.R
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
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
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
                    Banner(stringResource(R.string.home_disable_pending), Tone.ERROR)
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
            SectionCard(stringResource(R.string.home_quick_checks)) {
                QuickCheckButtons(onDiagnostics)
                Caption(stringResource(R.string.home_quick_checks_caption))
            }
        }
    }

    if (guide) {
        AlertDialog(
            onDismissRequest = { guide = false },
            title = { Text(stringResource(R.string.home_place_missing)) },
            text = { Text(stringResource(R.string.home_place_guide)) },
            dismissButton = { TextButton(onClick = { guide = false }) { Text(stringResource(R.string.home_cancel)) } },
            confirmButton = {
                Button(onClick = {
                    guide = false
                    onPlace()
                }) { Text(stringResource(R.string.home_configure_place)) }
            },
        )
    }
    if (editingDay == today.toString() && canCorrect) {
        val start = state.start?.takeIf { it.day == today }?.at?.atZone(now.zone)
        TimeDialog(
            title = stringResource(R.string.home_correct_start),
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
                opened.isAfter(now) -> Banner(stringResource(R.string.home_start_in_future), Tone.ERROR)
                due.toLocalDate() != today -> Banner(
                    stringResource(R.string.home_preview_next_day, due.format(hourMinute)),
                    Tone.EXPIRED,
                )
                else -> Banner(stringResource(R.string.home_preview_due, due.format(hourMinute)))
            }
        }
    }
}

@Composable
private fun stackHomeActions(): Boolean =
    LocalWindowInfo.current.containerSize.width < with(LocalDensity.current) { 340.dp.roundToPx() } || LocalDensity.current.fontScale >= 1.3f

@Composable
private fun QuickCheckButtons(onDiagnostics: (Boolean) -> Unit) {
    val buttons: @Composable (Modifier) -> Unit = { buttonModifier ->
        OutlinedButton(
            onClick = { onDiagnostics(false) },
            modifier = buttonModifier,
            contentPadding = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
        ) {
            Text(stringResource(R.string.home_location_check), textAlign = TextAlign.Center)
        }
        OutlinedButton(
            onClick = { onDiagnostics(true) },
            modifier = buttonModifier,
            contentPadding = PaddingValues(horizontal = Space.xs, vertical = Space.xxs),
        ) {
            Text(stringResource(R.string.home_test_notifications), textAlign = TextAlign.Center)
        }
    }
    if (stackHomeActions()) {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            buttons(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            buttons(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun localizedDate(date: LocalDate): String {
    val locale = Locale.forLanguageTag(stringResource(R.string.language_code))
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    return date.format(formatter)
}

// Refresh ordinary status on minute boundaries and resume. Only the visible countdown ticks every second.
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
    val title = stringResource(
        when {
            !configured -> R.string.home_place_missing
            paused -> R.string.home_service_paused
            state.enabled -> R.string.home_reminders_on
            else -> R.string.home_reminders_off
        },
    )
    val switchDescription = stringResource(R.string.home_master_switch)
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
                        contentDescription = switchDescription
                        stateDescription = title
                    },
                )
            }
            when {
                !configured -> {
                    StatusPill(stringResource(R.string.home_config_required), Tone.EXPIRED)
                    Button(onClick = onPlace, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.home_configure_workplace))
                    }
                }
                !ready -> {
                    StatusPill(
                        stringResource(if (paused) R.string.home_paused else R.string.home_permissions_required),
                        Tone.ERROR,
                    )
                    Text(stringResource(R.string.home_permission_guide), style = MaterialTheme.typography.bodyMedium)
                }
                !state.enabled -> StatusPill(stringResource(R.string.home_inactive), Tone.EXPIRED)
                next == null -> {
                    StatusPill(stringResource(R.string.home_no_schedule), Tone.EXPIRED)
                    Text(stringResource(R.string.home_schedule_guide))
                }
                next.isEqual(now) -> {
                    StatusPill(stringResource(R.string.home_window_active), Tone.SUCCESS)
                    Text(stringResource(R.string.home_window_ends, config.rules.windowEnd.format(hourMinute)))
                }
                else -> {
                    StatusPill(stringResource(R.string.home_waiting), Tone.SUCCESS)
                    val date = next.toLocalDate()
                    val day = when (date) {
                        now.toLocalDate() -> stringResource(R.string.home_today)
                        now.toLocalDate().plusDays(1) -> stringResource(R.string.home_tomorrow)
                        else -> localizedDate(date)
                    }
                    val kind = stringResource(
                        if (calendar.rules.exceptions[date] == DayException.ENABLE) {
                            R.string.home_extra_workday
                        } else {
                            R.string.home_workday
                        },
                    )
                    Text(
                        stringResource(R.string.home_next_start, day, next.format(hourMinute), kind),
                        style = MaterialTheme.typography.bodyMedium,
                    )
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
        DayException.SKIP -> stringResource(R.string.home_skip_day)
        DayException.ENABLE -> stringResource(R.string.home_override_workday)
        null -> when (calendar.dayStatus(today)) {
            DayStatus.WORKDAY -> stringResource(R.string.home_workday)
            DayStatus.DAY_OFF -> stringResource(R.string.home_day_off)
            DayStatus.UNKNOWN_YEAR -> stringResource(R.string.home_unknown_year, today.year)
        }
    }
    SectionCard(stringResource(R.string.home_arrival_status)) {
        if (delivery == null) {
            StatusPill(stringResource(R.string.home_arrival_pending), Tone.EXPIRED)
        } else {
            DeliveryBanner(delivery, now, arrival = true)
        }
        Text(stringResource(R.string.home_today_status, day), style = MaterialTheme.typography.bodyMedium)
        rules.exceptionNotes[today]?.takeIf { it.isNotBlank() }?.let { Caption(it) }
        Caption(
            stringResource(
                R.string.home_window,
                rules.windowStart.format(hourMinute),
                rules.windowEnd.format(hourMinute),
                now.zone.id,
            ),
        )
        if (config.targetAppPackage != null) {
            if (missingTarget) {
                Banner(stringResource(R.string.home_target_missing), Tone.ERROR) {
                    TextButton(onClick = onLink) { Text(stringResource(R.string.home_reconfigure_target)) }
                }
            } else {
                HorizontalDivider()
                val note = stringResource(R.string.home_open_target_caption)
                val open: @Composable (Modifier) -> Unit = { modifier ->
                    FilledTonalButton(onClick = onOpen, modifier = modifier) {
                        Text(stringResource(R.string.home_open_target), textAlign = TextAlign.Center)
                    }
                }
                if (stackHomeActions()) {
                    Caption(note)
                    open(Modifier.fillMaxWidth())
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.xs),
                    ) {
                        Box(Modifier.weight(1f)) { Caption(note) }
                        open(Modifier)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeliveryBanner(delivery: Delivery, now: ZonedDateTime, arrival: Boolean) {
    val time = delivery.at.atZone(now.zone).format(hourMinute)
    if (delivery.submitted) {
        Banner(
            stringResource(
                if (arrival) R.string.home_arrival_submitted else R.string.home_departure_submitted,
                time,
            ),
            Tone.SUCCESS,
        )
        Caption(stringResource(R.string.home_submission_caption))
    } else {
        Banner(
            stringResource(
                if (arrival) R.string.home_arrival_uncertain else R.string.home_departure_uncertain,
                time,
            ),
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
    SectionCard(stringResource(R.string.home_departure_countdown)) {
        when {
            delivery != null -> DeliveryBanner(delivery, now, arrival = false)
            !rules.offDutyEnabled -> Banner(stringResource(R.string.home_departure_disabled), Tone.EXPIRED)
            !state.enabled -> Banner(stringResource(R.string.home_timer_disabled), Tone.EXPIRED)
            start == null || start.day != today -> {
                if (start != null && start.day == today.minusDays(1) && state.departure?.day != start.day) {
                    Banner(stringResource(R.string.home_yesterday_expired), Tone.EXPIRED)
                }
                StatusPill(stringResource(R.string.home_timer_pending), Tone.EXPIRED)
                Text(
                    stringResource(R.string.home_timer_guide),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            else -> {
                val opened = start.at.atZone(now.zone)
                val due = rules.due(opened)
                if (due.toLocalDate() != today) {
                    Banner(
                        stringResource(
                            R.string.home_departure_next_day,
                            localizedDate(due.toLocalDate()),
                            due.format(hourMinute),
                        ),
                        Tone.EXPIRED,
                    )
                } else {
                    Countdown(due)
                    Caption(formula(rules, opened, due))
                }
                StatusPill(
                    stringResource(
                        if (start.manual) R.string.home_start_manual else R.string.home_start_notification,
                        opened.format(hourMinute),
                    ),
                    Tone.INFO,
                )
            }
        }
        if (canCorrect) {
            FilledTonalButton(onClick = onEdit, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_correct_start), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun formula(rules: RuleProfile, opened: ZonedDateTime, due: ZonedDateTime): String {
    val minutes = rules.workDurationMinutes
    val start = opened.format(hourMinute)
    val end = due.format(hourMinute)
    return if (rules.useEarliestFloor) {
        stringResource(
            R.string.home_formula_floor, start, minutes / 60, minutes % 60,
            rules.earliestOffDutyTime.format(hourMinute), end,
        )
    } else {
        stringResource(R.string.home_formula, start, minutes / 60, minutes % 60, end)
    }
}

@Composable
private fun Countdown(due: ZonedDateTime) {
    val now = currentTime(seconds = true)
    val remaining = Duration.between(now, due)
    if (!due.isAfter(now)) {
        Banner(stringResource(R.string.home_due_no_record, due.format(hourMinute)))
        return
    }
    val seconds = remaining.seconds + if (remaining.nano == 0) 0 else 1
    val h = (seconds / 3600).toInt()
    val m = (seconds / 60 % 60).toInt()
    val s = (seconds % 60).toInt()
    val remainingDescription = stringResource(
        R.string.home_countdown_description,
        pluralStringResource(R.plurals.home_countdown_hours, h, h),
        pluralStringResource(R.plurals.home_countdown_minutes, m, m),
        pluralStringResource(R.plurals.home_countdown_seconds, s, s),
    )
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
                modifier = Modifier.clearAndSetSemantics { contentDescription = remainingDescription },
            )
            Column {
                Caption(stringResource(R.string.home_departure_expected))
                Text(due.format(hourMinute), style = MaterialTheme.typography.headlineMedium)
            }
        }
    }
}

private val checks = listOf(
    R.string.home_health_location to R.string.home_health_location_caption,
    R.string.home_health_background_location to R.string.home_health_background_location_caption,
    R.string.home_health_notifications to R.string.home_health_notifications_caption,
    R.string.home_health_alarm to R.string.home_health_alarm_caption,
    R.string.home_health_device_location to R.string.home_health_device_location_caption,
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
        SectionCard(stringResource(R.string.home_health)) {
            if (paused) {
                val message = if (lastWarning == null) {
                    stringResource(R.string.home_health_paused)
                } else {
                    stringResource(R.string.home_health_paused_with_log, lastWarning)
                }
                Banner(message, Tone.ERROR)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                if (missing == 0) {
                    StatusPill(stringResource(R.string.home_health_all_ready), Tone.SUCCESS)
                } else {
                    StatusPill(pluralStringResource(R.plurals.home_health_missing, missing, missing), Tone.ERROR)
                }
                if (locationOff) StatusPill(stringResource(R.string.home_health_location_off), Tone.ERROR)
            }
            checks.forEachIndexed { index, (name, purpose) ->
                val action = permissions.action(index, backgroundRequested)
                CheckRow(stringResource(name), stringResource(purpose), action) { onPermission(index) }
                if (index == 2 && notifications?.appEnabled == true) {
                    ChannelAdvice(notifications.arrival)
                    ChannelAdvice(notifications.departure)
                }
            }
            CheckRow(
                stringResource(R.string.home_health_battery),
                stringResource(
                    if (permissions.batteryExempt) R.string.home_health_battery_exempt_caption
                    else R.string.home_health_battery_caption,
                ),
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
    val status = stringResource(
        when {
            ready -> R.string.home_health_ready
            advisory -> R.string.home_health_advice
            else -> R.string.home_health_not_ready
        },
    )
    val description = stringResource(R.string.home_health_item_action, name)
    val label = stringResource(action.label)
    val explanation: @Composable (Modifier) -> Unit = { modifier ->
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.Top,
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
                modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = status },
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                Text(
                    if (missing) stringResource(R.string.home_health_item_missing, name) else name,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(purpose, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    val button: @Composable (Modifier) -> Unit = { modifier ->
        val accessible = modifier.heightIn(min = 48.dp).semantics { contentDescription = description }
        val padding = PaddingValues(horizontal = Space.xs)
        if (ready) {
            TextButton(
                onClick = onClick,
                modifier = accessible,
                contentPadding = padding,
                colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurfaceVariant),
            ) { Text(label, textAlign = TextAlign.Center) }
        } else {
            FilledTonalButton(onClick = onClick, modifier = accessible, contentPadding = padding) {
                Text(label, textAlign = TextAlign.Center)
            }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (missing) colors.errorContainer else colors.surfaceContainerLow,
    ) {
        if (stackHomeActions()) {
            Column(
                modifier = Modifier.padding(Space.xs),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(Space.xxs),
            ) {
                explanation(Modifier.fillMaxWidth())
                button(Modifier)
            }
        } else {
            Row(
                modifier = Modifier.padding(Space.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs),
            ) {
                explanation(Modifier.weight(1f))
                button(Modifier)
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
        shape = MaterialTheme.shapes.medium,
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
