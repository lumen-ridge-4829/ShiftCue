package io.github.lumenridge.shiftcue.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import io.github.lumenridge.shiftcue.data.ApkDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object UpdateInstaller {
    fun permissionIntent(context: Context) = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", context.packageName, null),
    )

    suspend fun installIntent(context: Context): Intent = withContext(Dispatchers.IO) {
        val file = ApkDownloader(context.cacheDir).readyFile
        check(file.isFile) { "Update APK is missing" }
        @Suppress("DEPRECATION")
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
        // The system installer performs the signature and upgrade checks.
        if (archive?.packageName != context.packageName) {
            file.delete()
            error("Update APK package does not match the current app")
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
        viewApk(uri)
    }

    fun viewApk(uri: Uri): Intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
}
