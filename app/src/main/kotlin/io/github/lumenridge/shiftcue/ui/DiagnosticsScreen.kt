package io.github.lumenridge.shiftcue.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.platform.LocationProbe
import io.github.lumenridge.shiftcue.platform.NotificationHealth
import io.github.lumenridge.shiftcue.platform.ProbeKind
import io.github.lumenridge.shiftcue.platform.ProbeResult
import io.github.lumenridge.shiftcue.platform.ReminderChannel
import io.github.lumenridge.shiftcue.platform.ReminderNotifications
import io.github.lumenridge.shiftcue.runtime.LogCategory
import io.github.lumenridge.shiftcue.runtime.LogEntry
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.job

@Composable
internal fun DiagnosticsScreen(
    updates: UpdateFlow,
    notifications: NotificationHealth?,
    config: ShiftCueConfig,
    focusNotifications: Boolean,
    logs: List<LogEntry>,
    onPermission: () -> Unit,
    onPlace: () -> Unit,
    onTest: (offDuty: Boolean) -> Unit,
    onClear: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onCalendar: () -> Unit,
    onLanguage: (String) -> Unit,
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
            if (startedAt == start) feedback = it.describe(context, place)
        }
        if (startedAt == start) {
            blocked = context.locationBlock()
            feedback = result.describe(context, place, finished = true)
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
            SectionCard(stringResource(R.string.diagnostics_location_title)) {
                Text(stringResource(R.string.diagnostics_location_detail), style = MaterialTheme.typography.bodyMedium)
                val start = startedAt
                when {
                    !place.configured -> {
                        Banner(stringResource(R.string.diagnostics_place_missing), Tone.ERROR)
                        Button(onClick = onPlace) { Text(stringResource(R.string.diagnostics_configure_place)) }
                    }
                    blocked == LocationBlock.PERMISSION -> {
                        Banner(stringResource(R.string.diagnostics_permission_missing), Tone.ERROR)
                        Button(onClick = onPermission) { Text(stringResource(R.string.diagnostics_grant_permission)) }
                    }
                    blocked == LocationBlock.DISABLED -> {
                        Banner(stringResource(R.string.diagnostics_location_disabled), Tone.ERROR)
                        Button(onClick = { context.openSettings(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                            Text(stringResource(R.string.diagnostics_enable_location))
                        }
                    }
                    else -> {
                        if (start != null) ProbeProgress(start)
                        feedback?.let { Banner(it.text, it.tone) }
                        if (start != null) {
                            OutlinedButton(onClick = ::stopProbe, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.diagnostics_cancel_probe))
                            }
                        } else {
                            Button(onClick = {
                                feedback = null
                                blocked = context.locationBlock()
                                if (blocked == null) startedAt = SystemClock.elapsedRealtime()
                            }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                Text(
                                    stringResource(R.string.diagnostics_start_probe, probeTimeoutSeconds),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
        item("notifications") { NotificationTools(notifications, onTest) }
        item("language") {
            LanguageCard { tag ->
                stopProbe()
                onLanguage(tag)
            }
        }
        item("updates") { UpdateCard(updateState, updates) }
        item("config") {
            SectionCard(stringResource(R.string.diagnostics_config_title)) {
                Text(stringResource(R.string.diagnostics_config_detail), style = MaterialTheme.typography.bodyMedium)
                Banner(stringResource(R.string.diagnostics_config_export_warning), Tone.WARNING)
                if (config.rules.exceptionNotes.values.any { it.length > legacyNoteLimit }) {
                    Banner(
                        stringResource(R.string.diagnostics_config_old_version_warning, legacyNoteLimit),
                        Tone.WARNING,
                    )
                }
                if (error != null) Banner(error, Tone.ERROR)
                ToolButtons(
                    first = { modifier ->
                        OutlinedButton(onClick = onExport, modifier = modifier, contentPadding = toolPadding) {
                            Text(stringResource(R.string.diagnostics_export_config), textAlign = TextAlign.Center)
                        }
                    },
                    second = { modifier ->
                        OutlinedButton(onClick = onImport, modifier = modifier, contentPadding = toolPadding) {
                            Text(stringResource(R.string.diagnostics_import_config), textAlign = TextAlign.Center)
                        }
                    },
                )
                TextButton(onClick = onCalendar) {
                    Text(stringResource(R.string.diagnostics_import_calendar))
                }
            }
        }
        item("logs") { DiagnosticLogs(logs, onClear) }
    }
}

private enum class LocationBlock { PERMISSION, DISABLED }

private const val probeTimeoutSeconds = 20
private const val legacyNoteLimit = 20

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
        while (elapsed < probeTimeoutSeconds) {
            val ms = SystemClock.elapsedRealtime() - start
            elapsed = (ms / 1000).toInt().coerceIn(0, probeTimeoutSeconds)
            delay(1000 - ms % 1000)
        }
    }
    Text(
        stringResource(
            R.string.diagnostics_probe_sampling,
            stringResource(R.string.logs_provider_gps),
            stringResource(R.string.logs_provider_network),
        ),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        stringResource(
            R.string.diagnostics_probe_elapsed,
            elapsed,
            probeTimeoutSeconds,
            probeTimeoutSeconds - elapsed,
        ),
        fontFamily = FontFamily.Monospace,
    )
    LinearProgressIndicator(
        progress = { elapsed.toFloat() / probeTimeoutSeconds },
        modifier = Modifier.fillMaxWidth(),
    )
}

// Keep only the formatted diagnostic fields. Never save or log the original fix.
private data class ProbeFeedback(val text: String, val tone: Tone)

private fun ProbeResult.describe(
    context: Context,
    place: PlaceProfile,
    finished: Boolean = false,
): ProbeFeedback = when (this) {
    is ProbeResult.Error -> {
        val tone = when (kind) {
            ProbeKind.MOCK, ProbeKind.STALE, ProbeKind.INVALID -> Tone.WARNING
            else -> Tone.ERROR
        }
        ProbeFeedback(resolve(context, diagnostic = true), tone)
    }
    is ProbeResult.Fix -> {
        val distance = distanceMeters
        val metrics = context.getString(
            R.string.diagnostics_probe_metrics,
            resolveProvider(context),
            ageSeconds.readout(),
            distance?.readout() ?: "—",
            accuracyMeters.readout(place.maxAccuracyMeters),
        )
        when {
            cached -> ProbeFeedback(
                if (finished) {
                    context.getString(R.string.diagnostics_probe_cached_timeout, metrics, probeTimeoutSeconds)
                } else {
                    context.getString(R.string.diagnostics_probe_cached, metrics)
                },
                Tone.WARNING,
            )
            distance == null -> ProbeFeedback(
                context.getString(R.string.diagnostics_probe_no_distance, metrics),
                Tone.WARNING,
            )
            else -> {
                val range = if (place.conservativeMode) distance + accuracyMeters else distance
                val inside = range <= place.radiusMeters
                val value = range.readout(place.radiusMeters)
                val relation = if (inside) "≤" else ">"
                val calculation = if (place.conservativeMode) {
                    context.getString(
                        R.string.diagnostics_probe_conservative,
                        distance.readout(),
                        accuracyMeters.readout(),
                        value,
                        relation,
                        place.radiusMeters,
                    )
                } else {
                    context.getString(R.string.diagnostics_probe_distance, value, relation, place.radiusMeters)
                }
                val verdict = when {
                    accuracyMeters > place.maxAccuracyMeters ->
                        context.getString(R.string.diagnostics_probe_inaccurate, place.maxAccuracyMeters)
                    !inside -> context.getString(R.string.diagnostics_probe_outside)
                    else -> context.getString(R.string.diagnostics_probe_inside)
                }
                ProbeFeedback(
                    context.getString(R.string.diagnostics_probe_live_result, metrics, calculation, verdict),
                    Tone.SUCCESS,
                )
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
private fun ToolButtons(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val windowWidthPx = LocalWindowInfo.current.containerSize.width
    val windowWidth = with(density) { windowWidthPx.toDp() }
    val gap = ShiftCueSpacing.xs
    val minimumHeight = Modifier.heightIn(min = 48.dp)
    val minimumInlineWidth = 132.dp

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (windowWidth < 340.dp || maxWidth < minimumInlineWidth * 2 + gap || density.fontScale >= 1.3f) {
            Column(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                first(Modifier.weight(1f).fillMaxWidth().then(minimumHeight))
                second(Modifier.weight(1f).fillMaxWidth().then(minimumHeight))
            }
        } else {
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(gap),
            ) {
                first(Modifier.weight(1f).fillMaxHeight().then(minimumHeight))
                second(Modifier.weight(1f).fillMaxHeight().then(minimumHeight))
            }
        }
    }
}

@Composable
private fun NotificationTools(notifications: NotificationHealth?, onTest: (Boolean) -> Unit) {
    SectionCard(stringResource(R.string.diagnostics_notifications_title)) {
        Banner(stringResource(R.string.diagnostics_notifications_detail))
        ToolButtons(
            first = { modifier ->
                FilledTonalButton(onClick = { onTest(false) }, modifier = modifier, contentPadding = toolPadding) {
                    Text(stringResource(R.string.diagnostics_test_arrival), textAlign = TextAlign.Center)
                }
            },
            second = { modifier ->
                FilledTonalButton(onClick = { onTest(true) }, modifier = modifier, contentPadding = toolPadding) {
                    Text(stringResource(R.string.diagnostics_test_departure), textAlign = TextAlign.Center)
                }
            },
        )
        HorizontalDivider()
        ChannelRow(
            stringResource(R.string.notices_channel_arrival),
            ReminderNotifications.ARRIVAL,
            notifications?.arrival,
        )
        ChannelRow(
            stringResource(R.string.notices_channel_departure),
            ReminderNotifications.OFF_DUTY,
            notifications?.departure,
        )
        ChannelRow(stringResource(R.string.notices_channel_monitor), ReminderNotifications.MONITOR)
    }
}

@Composable
private fun ChannelRow(name: String, id: String, channel: ReminderChannel? = null) {
    if (channel != null && (!channel.enabled || channel.suggestAdjustment)) {
        ChannelAdvice(channel)
        return
    }
    val context = LocalContext.current
    val silent = id == ReminderNotifications.MONITOR
    val action = stringResource(
        if (silent) R.string.diagnostics_channel_settings else R.string.diagnostics_channel_sound,
    )
    val detail = stringResource(
        if (silent) R.string.diagnostics_monitor_detail else R.string.diagnostics_channel_detail,
    )
    val modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        .clickable(
            role = Role.Button,
            onClickLabel = stringResource(R.string.diagnostics_open_channel, name, action),
        ) { context.openChannelSettings(id) }
    val description: @Composable (Modifier) -> Unit = { column ->
        Column(column) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val link: @Composable (Modifier) -> Unit = { text ->
        Text(action, text, style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.End)
    }
    val density = LocalDensity.current
    if (density.fontScale >= 1.3f || LocalWindowInfo.current.containerSize.width < with(density) { 340.dp.roundToPx() }) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            description(Modifier.fillMaxWidth())
            link(Modifier.fillMaxWidth())
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            description(Modifier.weight(2f))
            link(Modifier.weight(1f))
        }
    }
}

internal fun Context.openSettings(vararg candidates: Intent) {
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
    Toast.makeText(this, R.string.diagnostics_settings_unavailable, Toast.LENGTH_LONG).show()
}

private val logFilters = listOf(
    null,
    LogCategory.LOCATION,
    LogCategory.SCHEDULE,
    LogCategory.ERROR,
)

@Composable
private fun DiagnosticLogs(logs: List<LogEntry>, onClear: () -> Unit) {
    val context = LocalContext.current
    var filter by rememberSaveable { mutableStateOf<LogCategory?>(null) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    SectionCard(stringResource(R.string.diagnostics_logs_title)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                pluralStringResource(R.plurals.diagnostics_logs_count, logs.size, logs.size),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
            )
            TextButton(onClick = { confirm = true }, enabled = logs.isNotEmpty()) {
                Text(stringResource(R.string.diagnostics_logs_clear))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (category in logFilters) {
                FilterChip(
                    selected = filter == category,
                    onClick = { filter = category },
                    label = { Text(stringResource(category?.label ?: R.string.diagnostics_logs_all)) },
                )
            }
        }
        val visible = if (filter == null) logs else logs.filter { it.category == filter }
        if (visible.isEmpty()) {
            Text(
                stringResource(
                    if (logs.isEmpty()) R.string.diagnostics_logs_empty else R.string.diagnostics_logs_filter_empty,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(
                visible.joinToString("\n\n") { it.resolve(context) },
                modifier = Modifier.padding(vertical = 4.dp),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text(stringResource(R.string.diagnostics_logs_clear_title)) },
            text = { Text(stringResource(R.string.diagnostics_logs_clear_detail), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onClear()
                }) {
                    Text(stringResource(R.string.diagnostics_logs_clear_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.diagnostics_dismiss)) }
            },
        )
    }
}
