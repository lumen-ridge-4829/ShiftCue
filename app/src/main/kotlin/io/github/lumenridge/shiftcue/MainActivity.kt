package io.github.lumenridge.shiftcue

import android.Manifest.permission.*
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.ui.res.stringResource
import io.github.lumenridge.shiftcue.platform.AppLanguages
import io.github.lumenridge.shiftcue.runtime.LogCategory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.lumenridge.shiftcue.domain.calendar.WorkCalendar
import io.github.lumenridge.shiftcue.platform.TargetApps
import io.github.lumenridge.shiftcue.ui.*
import io.github.lumenridge.shiftcue.ui.theme.ShiftCueTheme
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {
    private val model by viewModels<ShiftViewModel>()
    private var homeRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShiftCueTheme {
                val ready by AppLanguages.ready.collectAsStateWithLifecycle()
                if (ready) DashboardContent()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeRequest++
    }

    override fun onResume() {
        super.onResume()
        // A cold start may be the first callback after a missed alarm-permission broadcast.
        // Reconcile on every resume, even when no previous permission snapshot exists.
        model.refresh()
    }

    @Composable
    private fun DashboardContent() {
        val state by model.dashboard.collectAsStateWithLifecycle()
        val failed by model.loadFailed.collectAsStateWithLifecycle()
        val permissions by model.health.collectAsStateWithLifecycle()
        val health = permissions.checks
        val alerts = permissions.notifications
        val calendarRefresh by model.calendarRefresh.collectAsStateWithLifecycle()
        val importError by model.importError.collectAsStateWithLifecycle()
        val dirty by model.dirty.collectAsStateWithLifecycle()
        val apps by model.apps.collectAsStateWithLifecycle()
        var tab by rememberSaveable(homeRequest) { mutableIntStateOf(0) }
        var focusNotifications by rememberSaveable { mutableStateOf(false) }
        val snackbar = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()
        fun message(text: String) { scope.launch { snackbar.showSnackbar(text) } }
        LaunchedEffect(model) { model.messages.collect { snackbar.showSnackbar(it.resolve(this@MainActivity)) } }

        val export = rememberLauncherForActivityResult(CreateDocument("application/json")) {
            it?.let(model::exportConfig)
        }
        val restore = rememberLauncherForActivityResult(OpenDocument()) { it?.let(model::importConfig) }
        val calendar = rememberLauncherForActivityResult(OpenDocument()) { it?.let(model::importCalendar) }
        fun pickCalendar() = calendar.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        val request = rememberLauncherForActivityResult(RequestMultiplePermissions()) { model.refresh() }
        var askedLocation by rememberSaveable { mutableStateOf(false) }
        var askedAlerts by rememberSaveable { mutableStateOf(false) }
        var askedBackground by rememberSaveable { mutableStateOf(false) }
        val packageUri = Uri.fromParts("package", packageName, null)
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
        val locationHint = getString(R.string.background_hint)

        fun backgroundDetails() {
            runCatching { startActivity(details) }
                .onSuccess { message(locationHint) }
                .onFailure { message(getString(R.string.background_manual)) }
        }

        val background = rememberLauncherForActivityResult(RequestPermission()) { granted ->
            model.refresh()
            askedBackground = !granted
            if (!granted) {
                if (shouldShowRequestPermissionRationale(ACCESS_BACKGROUND_LOCATION)) message(locationHint)
                else backgroundDetails()
            }
        }

        fun permission(index: Int) {
            val target = when (index) {
                0 -> if (!health[0] && (!askedLocation || shouldShowRequestPermissionRationale(ACCESS_FINE_LOCATION))) {
                    askedLocation = true
                    request.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
                    return
                } else details
                1 -> {
                    if (permissions.action(1, askedBackground) == HealthAction.AUTHORIZE) {
                        askedBackground = true
                        runCatching { background.launch(ACCESS_BACKGROUND_LOCATION) }
                            .onFailure { backgroundDetails() }
                    } else backgroundDetails()
                    return
                }
                2 -> if (Build.VERSION.SDK_INT >= 33 && !askedAlerts &&
                    checkSelfPermission(POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    askedAlerts = true
                    request.launch(arrayOf(POST_NOTIFICATIONS))
                    return
                } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                3 -> Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri)
                4 -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                else -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            }
            runCatching { startActivity(target) }.recoverCatching { startActivity(details) }
                .onFailure { message(getString(R.string.permissions_manual)) }
        }

        val data = state
        if (data == null || failed) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (failed) Button(onClick = model::retry) { Text(stringResource(R.string.load_retry)) }
                else CircularProgressIndicator()
            }
            return
        }
        val config = data.config
        MainScaffold(tab, { tab = it; focusNotifications = false }, snackbar) { page ->
            when (page) {
                0 -> HomeScreen(
                    config, data.state, WorkCalendar(config.rules.calendar, data.catalog[config.rules.calendar.region]?.pack),
                    permissions, askedBackground, dirty, config.targetAppPackage != null &&
                        apps?.none { it.packageName == config.targetAppPackage } == true,
                    data.logs.firstOrNull { it.category == LogCategory.ERROR }?.resolve(this), model::toggle, model::correct, ::permission,
                    onOpen = { TargetApps.open(this, config.targetAppPackage) },
                    onPlace = { tab = 1 }, onLink = { tab = 3 },
                    onDiagnostics = { focusNotifications = it; tab = 4 },
                )
                1 -> key(config.place) { PlaceScreen(config, { permission(0) }, model::save, ::message) }
                2 -> ScheduleScreen(config, data.catalog, calendarRefresh, model::refreshCalendar, ::pickCalendar, model::save)
                3 -> LinkScreen(config, apps.orEmpty(), model::save)
                4 -> DiagnosticsScreen(
                    model.updates, alerts, config, focusNotifications, data.logs, { permission(0) }, { tab = 1 },
                    onTest = { offDuty ->
                        val target = alerts?.channel(offDuty)
                        when {
                            alerts?.appEnabled != true -> permission(2)
                            target != null && !target.enabled -> openChannelSettings(target.id)
                            else -> model.sendTest(offDuty)
                        }
                    },
                    onClear = model::clearLogs,
                    onExport = { export.launch("ShiftCue.json") },
                    onImport = { restore.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    onCalendar = ::pickCalendar,
                    error = importError?.resolve(this),
                    onLanguage = model::selectLanguage,
                )
            }
        }
    }
}
