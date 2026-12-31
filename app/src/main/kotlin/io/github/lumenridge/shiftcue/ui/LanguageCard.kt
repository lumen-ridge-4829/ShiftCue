package io.github.lumenridge.shiftcue.ui

import android.app.LocaleManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.platform.AppLanguages
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueDialogShape
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueSpacing

@Composable
internal fun LanguageCard(onSelect: (String) -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val revision by AppLanguages.changes.collectAsStateWithLifecycle()
    val selected = remember(context, configuration, revision) { AppLanguages.selection(context) }
    val systemTag = remember(context, configuration, revision) {
        val system = if (Build.VERSION.SDK_INT >= 33) {
            requireNotNull(context.getSystemService(LocaleManager::class.java)).systemLocales
        } else Resources.getSystem().configuration.locales
        // Use Android resource matching, including secondary languages and script fallback.
        context.createConfigurationContext(Configuration().apply { setLocales(system) })
            .getString(R.string.language_code)
    }
    val names = mapOf(
        "zh-CN" to stringResource(R.string.language_chinese),
        "ja" to stringResource(R.string.language_japanese),
        "en" to stringResource(R.string.language_english),
    )
    val systemLabel = stringResource(R.string.language_system, names.getValue(systemTag))
    val title = stringResource(R.string.language_title)
    var pending by rememberSaveable(selected) { mutableStateOf<String?>(null) }
    SectionCard(title) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                .clickable(role = Role.Button) { pending = selected },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ShiftCueSpacing.sm),
        ) {
            Icon(LanguageIcon, contentDescription = null)
            Text(names[selected] ?: systemLabel, Modifier.weight(1f))
            Text(stringResource(R.string.language_change), color = MaterialTheme.colorScheme.primary)
        }
        Text(stringResource(R.string.language_effect), style = MaterialTheme.typography.bodySmall)
    }

    val choice = pending ?: return
    AlertDialog(
        onDismissRequest = { pending = null },
        shape = ShiftCueDialogShape,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                for ((tag, name) in mapOf("" to systemLabel) + names) {
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .selectable(choice == tag, role = Role.RadioButton, onClick = { pending = tag }),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(ShiftCueSpacing.sm),
                    ) {
                        RadioButton(selected = choice == tag, onClick = null)
                        Text(name)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { pending = null }) { Text(stringResource(R.string.language_cancel)) }
        },
        confirmButton = {
            TextButton(onClick = {
                pending = null
                if (choice != selected) onSelect(choice)
            }) { Text(stringResource(R.string.language_confirm)) }
        },
    )
}
