package io.github.lumenridge.shiftcue.ui

import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.annotation.PluralsRes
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
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.RuleProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.due
import io.github.lumenridge.shiftcue.domain.validPackageName
import io.github.lumenridge.shiftcue.platform.LaunchableApp
import io.github.lumenridge.shiftcue.ui.theme.LocalExtendedColors
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MaxWorkHours = 16
private const val MaxWorkMinutes = MaxWorkHours * 60
private const val MaxPackageNameLength = 255
private val LinkTimeFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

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
            SectionCard(stringResource(R.string.place_link_target)) {
                TargetSummary(target, selection)
                if (missing) {
                    Banner(
                        stringResource(R.string.place_link_target_missing_hint),
                        Tone.ERROR,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(onClick = { choosing = true }) {
                        Text(
                            stringResource(if (missing) R.string.place_link_choose_again else R.string.place_link_choose_app),
                        )
                    }
                    if (missing) {
                        OutlinedButton(onClick = { target = null }) { Text(stringResource(R.string.place_link_set_reminder_only)) }
                    }
                    OutlinedButton(onClick = { entering = true }) { Text(stringResource(R.string.place_link_enter_package)) }
                }
            }
        }
        item {
            SectionCard(stringResource(R.string.place_link_rules)) {
                RuleSwitch(stringResource(R.string.place_link_enable_reminder), enabled) { enabled = it }
                if (enabled) {
                    Text(pluralStringResource(R.plurals.place_link_min_duration, MaxWorkHours, MaxWorkHours))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DurationMenu(duration / 60, R.plurals.place_link_hours, MaxWorkHours) {
                            duration = (it * 60 + duration % 60).coerceAtMost(MaxWorkMinutes)
                        }
                        DurationMenu(duration % 60, R.plurals.place_link_minutes, if (duration == MaxWorkMinutes) 0 else 59) {
                            duration = duration / 60 * 60 + it
                        }
                    }
                    RuleSwitch(stringResource(R.string.place_link_enable_earliest), useFloor) { useFloor = it }
                    if (useFloor) {
                        OutlinedButton(onClick = { timing = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.place_link_earliest_time_button, floor.format(LinkTimeFormat)))
                        }
                    }
                    DueExamples(draft)
                } else {
                    Banner(stringResource(R.string.place_link_disabled_hint))
                }
            }
        }
        item {
            Button(
                enabled = target?.let(::validPackageName) != false,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                onClick = { onSave(config.copy(targetAppPackage = target, rules = draft)) },
            ) { Text(stringResource(R.string.place_link_save)) }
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
            title = stringResource(R.string.place_link_earliest_time_title),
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
    val density = LocalDensity.current
    val stacked = density.fontScale >= 1.3f ||
        LocalWindowInfo.current.containerSize.width < with(density) { 340.dp.roundToPx() }
    val missing = target != null && app == null
    Row(
        verticalAlignment = if (stacked) Alignment.Top else Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ShiftCueSpacing.sm),
    ) {
        LauncherIcon(target)
        Column(Modifier.weight(1f)) {
            if (app == null) {
                Text(stringResource(if (missing) R.string.place_link_app_missing else R.string.place_link_no_app))
            } else {
                Text(app.label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (target != null) {
                Text(
                    text = target,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (stacked) {
                Spacer(Modifier.height(ShiftCueSpacing.xs))
                TargetBadge(target, missing)
            }
        }
        if (!stacked) TargetBadge(target, missing)
    }
}

@Composable
private fun TargetBadge(target: String?, missing: Boolean) {
    val colors = LocalExtendedColors.current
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
            stringResource(
                when {
                    missing -> R.string.place_link_uninstalled
                    target == null -> R.string.place_link_reminder_only
                    else -> R.string.place_link_installed
                },
            ),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge,
        )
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
                        placeholder = { Text(stringResource(R.string.place_link_search_apps)) },
                    )
                },
                expanded = false,
                onExpandedChange = {},
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                windowInsets = WindowInsets(0),
            ) {}
            ListItem(
                modifier = Modifier.clickable(role = Role.Button) { onChoose(null) },
                headlineContent = { Text(stringResource(R.string.place_link_reminder_only_option)) },
                leadingContent = { LauncherIcon(null) },
                trailingContent = {
                    if (target == null) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.place_link_selected))
                },
            )
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f, fill = false)) {
                if (filtered.isEmpty()) {
                    item { Text(stringResource(R.string.place_link_no_search_results), Modifier.padding(16.dp)) }
                }
                items(filtered, key = { it.packageName }) { app ->
                    ListItem(
                        modifier = Modifier.clickable(role = Role.Button) { onChoose(app.packageName) },
                        leadingContent = { LauncherIcon(app.packageName) },
                        headlineContent = { Text(app.label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        supportingContent = {
                            Text(
                                text = app.packageName,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailingContent = {
                            if (app.packageName == target) Icon(Icons.Default.Check, contentDescription = stringResource(R.string.place_link_selected))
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
        title = { Text(stringResource(R.string.place_link_enter_package)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.place_link_package_label)) },
                    singleLine = true,
                    isError = input.isNotEmpty() && !valid,
                    supportingText = {
                        Text(
                            when {
                                packageName == LocalContext.current.packageName ->
                                    stringResource(R.string.place_link_invalid_self)
                                packageName.length > MaxPackageNameLength ->
                                    stringResource(R.string.place_link_invalid_length, MaxPackageNameLength)
                                else -> stringResource(R.string.place_link_package_hint)
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    shape = RoundedCornerShape(12.dp),
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.place_link_cancel)) } },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onConfirm(packageName) }) { Text(stringResource(R.string.place_link_confirm)) }
        },
    )
}

@Composable
private fun RuleSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val state = stringResource(if (checked) R.string.place_link_enabled else R.string.place_link_disabled)
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .semantics { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun DurationMenu(value: Int, @PluralsRes unit: Int, maximum: Int, onChange: (Int) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = maximum > 0, onClick = { expanded = true }) {
            Text(pluralStringResource(unit, value, value))
            Icon(Icons.Default.ArrowDropDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in 0..maximum) {
                DropdownMenuItem(
                    text = { Text(pluralStringResource(unit, option, option)) },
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
            Text(stringResource(R.string.place_link_preview_title), style = MaterialTheme.typography.titleSmall)
            Text(
                if (rules.useEarliestFloor) {
                    stringResource(R.string.place_link_due_with_floor, rules.earliestOffDutyTime.format(LinkTimeFormat))
                } else {
                    stringResource(R.string.place_link_due_without_floor)
                },
            )
            for (sample in listOf(LocalTime.of(8, 40), LocalTime.of(9, 25))) {
                val due = rules.due(today.atTime(sample).atZone(zone))
                Text(
                    stringResource(
                        if (due.toLocalDate() == today) R.string.place_link_due_same_day else R.string.place_link_due_next_day,
                        sample.format(LinkTimeFormat),
                        due.toLocalTime().format(LinkTimeFormat),
                    ),
                    fontFamily = FontFamily.Monospace,
                )
            }
            Text(
                stringResource(R.string.place_link_timer_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
