package io.github.lumenridge.shiftcue.platform

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import io.github.lumenridge.shiftcue.MainActivity
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.data.ConfigStore
import io.github.lumenridge.shiftcue.data.shiftStore
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ReminderActivity : Activity() {
    private val scope = MainScope()
    private var opening: Job? = null
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handled = savedInstanceState?.getBoolean("handled") == true
        if (handled) finish()
    }

    override fun onResume() {
        super.onResume()
        if (handled || isFinishing || opening?.isActive == true) return
        val kind = ReminderKind.entries.find { it.name == intent.action }
        val day = LocalDate.now()
        if (kind == null || intent.getLongExtra(ReminderNotifications.DAY_EXTRA, Long.MIN_VALUE) != day.toEpochDay()) {
            finish()
            return
        }
        val app = applicationContext
        opening = scope.launch {
            try {
                AppLanguages.awaitReady()
                val config = withContext(Dispatchers.IO) { ConfigStore(app.shiftStore).config.first() }
                // Configuration changes and the lock screen may interrupt the read. Only
                // hand off to another activity while this tap is foreground and current.
                handled = true
                handleReminderClick(kind, day, LocalDate.now(), openTarget = {
                    TargetApps.open(this@ReminderActivity, config.targetAppPackage)
                }, recordArrival = {
                    // Opening the target can immediately destroy this transparent activity.
                    withContext(NonCancellable) { app.shiftRuntime.formalClick(day) }
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                val localized = AppLanguages.localized(app)
                if (handled) {
                    Toast.makeText(localized, R.string.notices_error_record_arrival, Toast.LENGTH_LONG).show()
                } else {
                    handled = true
                    Toast.makeText(localized, R.string.notices_error_read_config, Toast.LENGTH_LONG).show()
                    startActivity(Intent(this@ReminderActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
                }
            } finally {
                if (handled && !isDestroyed) finish()
            }
        }
    }

    override fun onPause() {
        if (!handled) opening?.cancel()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("handled", handled)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

internal suspend fun handleReminderClick(
    kind: ReminderKind,
    day: LocalDate,
    today: LocalDate,
    openTarget: () -> Boolean,
    recordArrival: suspend () -> Unit,
) {
    if (day != today) return
    if (openTarget() && kind == ReminderKind.ARRIVAL) recordArrival()
}
