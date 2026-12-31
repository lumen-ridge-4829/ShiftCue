package io.github.lumenridge.shiftcue.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.domain.ShiftCueConfig
import io.github.lumenridge.shiftcue.domain.parseCoordinates
import io.github.lumenridge.shiftcue.platform.LocationProbe
import io.github.lumenridge.shiftcue.platform.ProbeResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun PlaceScreen(
    config: ShiftCueConfig,
    onPermission: () -> Unit,
    onSave: (ShiftCueConfig) -> Unit,
    message: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val showMessage by rememberUpdatedState(message)
    val saved = config.place
    var draft by rememberSaveable(saved, stateSaver = PlaceDraftSaver) {
        mutableStateOf(PlaceDraft.from(saved))
    }
    var pasteError by rememberSaveable(saved) { mutableStateOf<Int?>(null) }
    var locationError by remember(saved) { mutableStateOf<String?>(null) }
    var locationJob by remember { mutableStateOf<Job?>(null) }

    val latitude = coordinate(draft.latitude, CoordinateAxis.LATITUDE.limit)
    val longitude = coordinate(draft.longitude, CoordinateAxis.LONGITUDE.limit)
    val radius = draft.radius.trim().toIntOrNull()?.takeIf { it in RadiusRange }
    val accuracy = draft.accuracy.trim().toIntOrNull()?.takeIf { it in AccuracyRange }
    val validPlace = if (latitude != null && longitude != null && radius != null && accuracy != null) {
        PlaceProfile(draft.name.trim(), latitude, longitude, radius, accuracy, draft.conservative)
    } else {
        null
    }
    val edited = PlaceDraft.from(saved) != draft
    val showCoordinateErrors = saved.configured || draft.latitude.isNotBlank() || draft.longitude.isNotBlank()

    fun cancelLocation() {
        locationJob?.cancel()
        locationJob = null
        locationError = null
    }

    fun fillCoordinates(lat: Double, lon: Double) {
        draft = draft.copy(latitude = plainCoordinate(lat), longitude = plainCoordinate(lon))
        pasteError = null
    }

    fun getCurrentPosition() {
        locationError = null
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            locationError = context.getString(R.string.place_permission_required)
            onPermission()
            return
        }
        if (locationJob != null) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                when (val result = LocationProbe.sample(context)) {
                    is ProbeResult.Fix -> {
                        fillCoordinates(result.latitude, result.longitude)
                        showMessage(context.getString(R.string.place_location_filled))
                    }
                    is ProbeResult.Error -> locationError = result.resolve(context)
                }
            } finally {
                if (isActive) locationJob = null
            }
        }
        locationJob = job
        job.start()
    }

    fun pasteCoordinates() {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val input = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
        val coordinates = input?.toString()?.let(::parseCoordinates)
        if (coordinates == null) {
            pasteError = if (input.isNullOrBlank()) {
                R.string.place_clipboard_empty
            } else {
                R.string.place_clipboard_invalid
            }
            return
        }
        cancelLocation()
        fillCoordinates(coordinates.first, coordinates.second)
        showMessage(context.getString(R.string.place_clipboard_filled))
    }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            FencePreview(
                coordinates = if (latitude != null && longitude != null) {
                    stringResource(
                        R.string.place_coordinates_valid,
                        draft.latitude.trim(),
                        draft.longitude.trim(),
                    )
                } else {
                    null
                },
                radius = radius,
                accuracy = accuracy,
                conservative = draft.conservative,
            )
        }
        item {
            SectionCard(stringResource(R.string.place_info_title)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { draft = draft.copy(name = it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.place_name)) },
                        placeholder = { Text(stringResource(R.string.place_name_example)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (locationJob != null) {
                            FilledTonalButton(onClick = {}, enabled = false) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                                Text(stringResource(R.string.place_locating), Modifier.padding(start = 8.dp))
                            }
                            OutlinedButton(onClick = {
                                cancelLocation()
                                showMessage(context.getString(R.string.place_location_cancelled))
                            }) { Text(stringResource(R.string.place_cancel_location)) }
                        } else {
                            FilledTonalButton(onClick = ::getCurrentPosition) {
                                Text(stringResource(R.string.place_get_location))
                            }
                        }
                        OutlinedButton(onClick = ::pasteCoordinates) { Text(stringResource(R.string.place_paste_coordinates)) }
                    }
                    locationError?.let { Banner(it, Tone.ERROR) }
                    Text(
                        text = stringResource(pasteError ?: R.string.place_paste_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pasteError == null) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stacked = maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.3f
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            maxItemsInEachRow = if (stacked) 1 else 2,
                        ) {
                            val fieldModifier = if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f)
                            CoordinateField(
                                value = draft.latitude,
                                axis = CoordinateAxis.LATITUDE,
                                invalid = showCoordinateErrors && latitude == null,
                                modifier = fieldModifier,
                                imeAction = ImeAction.Next,
                                onChange = {
                                    cancelLocation()
                                    pasteError = null
                                    draft = draft.copy(latitude = it)
                                },
                            )
                            CoordinateField(
                                value = draft.longitude,
                                axis = CoordinateAxis.LONGITUDE,
                                invalid = showCoordinateErrors && longitude == null,
                                modifier = fieldModifier,
                                imeAction = ImeAction.Done,
                                onChange = {
                                    cancelLocation()
                                    pasteError = null
                                    draft = draft.copy(longitude = it)
                                },
                            )
                        }
                    }
                }
            }
        }
        item {
            SectionCard(stringResource(R.string.place_fence_settings)) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MeterControl(
                        title = stringResource(R.string.place_radius),
                        label = stringResource(R.string.place_radius_label),
                        rawValue = draft.radius,
                        value = radius,
                        fallback = saved.radiusMeters,
                        range = RadiusRange,
                        increment = 10,
                        onChange = { draft = draft.copy(radius = it) },
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        for (preset in RadiusPresets) {
                            FilterChip(
                                selected = radius == preset,
                                onClick = { draft = draft.copy(radius = preset.toString()) },
                                label = { Text(stringResource(R.string.place_meters, preset)) },
                            )
                        }
                    }
                    HorizontalDivider()
                    MeterControl(
                        title = stringResource(R.string.place_accuracy),
                        label = stringResource(R.string.place_accuracy_label),
                        rawValue = draft.accuracy,
                        value = accuracy,
                        fallback = saved.maxAccuracyMeters,
                        range = AccuracyRange,
                        increment = 5,
                        onChange = { draft = draft.copy(accuracy = it) },
                    )
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .toggleable(
                                value = draft.conservative,
                                role = Role.Switch,
                                onValueChange = { draft = draft.copy(conservative = it) },
                            ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.place_conservative_mode),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Switch(checked = draft.conservative, onCheckedChange = null)
                    }
                    if (draft.conservative) {
                        ConservativeRule(radius, accuracy)
                    }
                }
            }
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        cancelLocation()
                        draft = PlaceDraft.from(saved)
                        pasteError = null
                        showMessage(context.getString(R.string.place_restored))
                    },
                    enabled = edited || pasteError != null || locationError != null || locationJob != null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.place_restore)) }
                Button(
                    onClick = {
                        validPlace?.let { place ->
                            draft = PlaceDraft.from(place)
                            onSave(config.copy(place = place))
                        }
                    },
                    enabled = edited && validPlace != null && pasteError == null && locationJob == null,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.place_save)) }
            }
        }
    }
}

@Composable
private fun FencePreview(coordinates: String?, radius: Int?, accuracy: Int?, conservative: Boolean) {
    val colors = MaterialTheme.colorScheme
    val inner = if (conservative && radius != null && accuracy != null) (radius - accuracy).coerceAtLeast(0) else null
    SectionCard(stringResource(R.string.place_fence_preview)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Canvas(Modifier.size(104.dp)) {
                val outerPixels = size.minDimension / 2 - 4.dp.toPx()
                if (radius != null) {
                    drawCircle(colors.primaryContainer.copy(alpha = 0.45f), outerPixels)
                    drawCircle(
                        color = colors.primary,
                        radius = outerPixels,
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())),
                        ),
                    )
                    if (inner != null && inner > 0) {
                        val innerPixels = outerPixels * inner / radius
                        drawCircle(colors.primary.copy(alpha = 0.23f), innerPixels)
                        drawCircle(colors.primary, innerPixels, style = Stroke(width = 1.dp.toPx()))
                    }
                }
                drawCircle(colors.primary, radius = 4.dp.toPx())
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(stringResource(R.string.place_fence_center), style = MaterialTheme.typography.bodySmall)
                Text(
                    if (radius == null) {
                        stringResource(R.string.place_fence_radius_invalid)
                    } else {
                        stringResource(R.string.place_fence_radius, radius)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    when {
                        !conservative -> stringResource(R.string.place_fence_conservative_off)
                        inner != null -> stringResource(R.string.place_fence_inner, inner)
                        else -> stringResource(R.string.place_fence_inner_invalid)
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Text(
            text = coordinates ?: stringResource(R.string.place_coordinates_unset),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = if (coordinates == null) colors.onSurfaceVariant else colors.primary,
        )
    }
}

private enum class CoordinateAxis(
    val limit: Int,
    @param:StringRes val label: Int,
    @param:StringRes val required: Int,
    @param:StringRes val signDescription: Int,
) {
    LATITUDE(90, R.string.place_latitude, R.string.place_latitude_required, R.string.place_latitude_sign),
    LONGITUDE(180, R.string.place_longitude, R.string.place_longitude_required, R.string.place_longitude_sign),
}

@Composable
private fun CoordinateField(
    value: String,
    axis: CoordinateAxis,
    invalid: Boolean,
    modifier: Modifier,
    imeAction: ImeAction,
    onChange: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    val displayed = if (field.text == value) field else TextFieldValue(value, TextRange(value.length))
    val signDescription = stringResource(axis.signDescription)
    OutlinedTextField(
        value = displayed,
        onValueChange = {
            field = it
            if (it.text != value) onChange(it.text)
        },
        modifier = modifier,
        label = { Text(stringResource(axis.label)) },
        supportingText = {
            Text(
                when {
                    !invalid -> stringResource(R.string.place_coordinate_range, axis.limit)
                    value.isBlank() -> stringResource(axis.required)
                    else -> stringResource(R.string.place_coordinate_invalid, axis.limit)
                },
            )
        },
        trailingIcon = {
            IconButton(onClick = {
                val current = normalizeCoordinate(value)
                val next = if (current.startsWith("-")) current.removePrefix("-") else "-" + current.removePrefix("+")
                field = TextFieldValue(next, TextRange(next.length))
                onChange(next)
            }) {
                Text("±", Modifier.semantics { contentDescription = signDescription })
            }
        },
        textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        isError = invalid,
        singleLine = true,
        shape = MaterialTheme.shapes.medium,
    )
}

@Composable
private fun MeterControl(
    title: String,
    label: String,
    rawValue: String,
    value: Int?,
    fallback: Int,
    range: IntRange,
    increment: Int,
    onChange: (String) -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Slider(
            value = (value ?: fallback).toFloat(),
            onValueChange = { onChange(it.roundToInt().toString()) },
            modifier = Modifier.semantics { contentDescription = title },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            IconButton(
                onClick = { value?.let { onChange((it - increment).coerceAtLeast(range.first).toString()) } },
                enabled = value != null && value > range.first,
            ) { Icon(MinusIcon, contentDescription = stringResource(R.string.place_decrease_meters, title, increment)) }
            OutlinedTextField(
                value = rawValue,
                onValueChange = onChange,
                modifier = Modifier.weight(1f),
                label = { Text(label) },
                supportingText = {
                    Text(
                        stringResource(
                            if (value == null) R.string.place_meter_invalid else R.string.place_meter_range,
                            range.first,
                            range.last,
                        ),
                    )
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = FontFamily.Monospace),
                isError = value == null,
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
            )
            IconButton(
                onClick = { value?.let { onChange((it + increment).coerceAtMost(range.last).toString()) } },
                enabled = value != null && value < range.last,
            ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.place_increase_meters, title, increment)) }
        }
    }
}

@Composable
private fun ConservativeRule(radius: Int?, accuracy: Int?) {
    val accuracyLimit = if (accuracy == null) {
        stringResource(R.string.place_accuracy)
    } else {
        stringResource(R.string.place_meters, accuracy)
    }
    val radiusLimit = if (radius == null) {
        stringResource(R.string.place_radius)
    } else {
        stringResource(R.string.place_meters, radius)
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = stringResource(R.string.place_conservative_rule, accuracyLimit, radiusLimit),
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
            )
            Text(
                stringResource(R.string.place_conservative_hint),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (radius != null && accuracy != null && accuracy >= radius) {
        Banner(
            stringResource(R.string.place_conservative_warning),
            Tone.WARNING,
        )
    }
}

private data class PlaceDraft(
    val name: String,
    val latitude: String,
    val longitude: String,
    val radius: String,
    val accuracy: String,
    val conservative: Boolean,
) {
    companion object {
        fun from(place: PlaceProfile) = PlaceDraft(
            name = place.placeName,
            latitude = place.latitude?.let(::plainCoordinate).orEmpty(),
            longitude = place.longitude?.let(::plainCoordinate).orEmpty(),
            radius = place.radiusMeters.toString(),
            accuracy = place.maxAccuracyMeters.toString(),
            conservative = place.conservativeMode,
        )
    }
}

private val PlaceDraftSaver = listSaver<PlaceDraft, Any>(
    save = { listOf(it.name, it.latitude, it.longitude, it.radius, it.accuracy, it.conservative) },
    restore = {
        PlaceDraft(
            name = it[0] as String,
            latitude = it[1] as String,
            longitude = it[2] as String,
            radius = it[3] as String,
            accuracy = it[4] as String,
            conservative = it[5] as Boolean,
        )
    },
)

private val RadiusRange = 50..1000
private val AccuracyRange = 20..300
private val RadiusPresets = listOf(100, 200, 300, 500)
private val DecimalCoordinate = Regex("""[+-]?(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)""")

private fun normalizeCoordinate(value: String): String = value.trim().replace('−', '-').replace(',', '.')

private fun coordinate(value: String, limit: Int): Double? = normalizeCoordinate(value)
    .takeIf(DecimalCoordinate::matches)
    ?.toDoubleOrNull()
    ?.takeIf { it in -limit.toDouble()..limit.toDouble() }

private fun plainCoordinate(value: Double): String = value.toBigDecimal().stripTrailingZeros().toPlainString()
