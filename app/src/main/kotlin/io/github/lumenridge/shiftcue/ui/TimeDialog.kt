package io.github.lumenridge.shiftcue.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerLayoutType
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import io.github.lumenridge.shiftcue.R
import java.time.LocalTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimeDialog(
    title: String,
    initial: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
    preview: @Composable (LocalTime) -> Unit = {},
) {
    val picker = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
    var keyboard by rememberSaveable { mutableStateOf(false) }
    val selected = LocalTime.of(picker.hour, picker.minute)
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.widthIn(max = 380.dp).padding(horizontal = 8.dp),
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (keyboard) {
                    TimeInput(picker)
                } else {
                    TimePicker(picker, layoutType = TimePickerLayoutType.Vertical)
                }
                TextButton(onClick = { keyboard = !keyboard }) {
                    Text(stringResource(if (keyboard) R.string.home_time_use_clock else R.string.home_time_use_keyboard))
                }
                preview(selected)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.home_cancel)) } },
        confirmButton = { TextButton(onClick = { onConfirm(selected) }) { Text(stringResource(R.string.home_time_confirm)) } },
    )
}
