package io.github.lumenridge.shiftcue.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import io.github.lumenridge.shiftcue.MainActivity
import io.github.lumenridge.shiftcue.R
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LaunchableApp(val packageName: String, val label: String)

object TargetApps {
    suspend fun list(context: Context, query: String = ""): List<LaunchableApp> =
        withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    launcherIntent,
                    PackageManager.ResolveInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcherIntent, 0)
            }
            val apps = activities.map { activity ->
                val packageName = activity.activityInfo.packageName
                val label = activity.loadLabel(packageManager)?.toString().orEmpty()
                LaunchableApp(packageName, label.ifBlank { packageName })
            }
            list(apps, context.packageName, query)
        }

    /**
     * Call on the main thread. A successful launch or reminder-only mode allows the caller
     * to record a formal notification click. An unavailable target returns to the home screen.
     */
    fun open(activity: Activity, packageName: String?): Boolean =
        open(
            packageName = packageName,
            tryLaunch = { target ->
                try {
                    val intent = activity.packageManager.getLaunchIntentForPackage(target)
                    if (intent != null) {
                        activity.startActivity(intent)
                        true
                    } else {
                        false
                    }
                } catch (_: ActivityNotFoundException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            },
            openHome = {
                val home = Intent(activity, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                activity.startActivity(home)
            },
            showMissing = {
                val localized = AppLanguages.localized(activity.applicationContext)
                Toast.makeText(localized, R.string.notices_error_target_missing, Toast.LENGTH_LONG).show()
            },
        )

    internal fun list(
        apps: Iterable<LaunchableApp>,
        ownPackageName: String,
        query: String,
    ): List<LaunchableApp> {
        val search = query.trim()
        val byLabel = compareBy(Collator.getInstance(), LaunchableApp::label)
        return apps.asSequence()
            .filter { app ->
                app.packageName != ownPackageName &&
                    (app.label.contains(search, ignoreCase = true) ||
                        app.packageName.contains(search, ignoreCase = true))
            }
            .sortedWith(byLabel.thenBy(LaunchableApp::packageName))
            .distinctBy(LaunchableApp::packageName)
            .toList()
    }

    internal fun open(
        packageName: String?,
        tryLaunch: (String) -> Boolean,
        openHome: () -> Unit,
        showMissing: () -> Unit,
    ): Boolean {
        if (packageName != null && tryLaunch(packageName)) return true
        if (packageName != null) showMissing()
        openHome()
        return packageName == null
    }
}
