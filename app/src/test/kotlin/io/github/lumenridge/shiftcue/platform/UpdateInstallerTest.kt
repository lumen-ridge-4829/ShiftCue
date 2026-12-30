package io.github.lumenridge.shiftcue.platform

import android.content.Intent
import android.net.Uri
import io.github.lumenridge.shiftcue.R
import org.xmlpull.v1.XmlPullParser
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateInstallerTest {
    @Test fun onlyPrivateUpdateCacheCanBeSharedWithInstaller() {
        val app = RuntimeEnvironment.getApplication()
        val authority = app.packageName + ".updates"
        val file = File(app.cacheDir, "updates/ShiftCue.apk")
        // Read the compiled XML on every host. AndroidX matches canonical child paths
        // with a literal slash, whereas Robolectric on Windows uses Windows paths.
        val tags = mutableListOf<Triple<String, String?, String?>>()
        app.resources.getXml(R.xml.update_paths).use { xml ->
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG) {
                    tags += Triple(xml.name, xml.getAttributeValue(null, "name"), xml.getAttributeValue(null, "path"))
                }
            }
        }
        assertEquals(listOf(Triple("paths", null, null), Triple("cache-path", "updates", "updates/")), tags)
        val uri = Uri.parse("content://$authority/updates/ShiftCue.apk")
        if (File.separatorChar == '/') assertEquals(uri, FileProvider.getUriForFile(app, authority, file))
        for (outside in listOf(File(app.cacheDir, "other.apk"), File(app.filesDir, "updates/other.apk"))) {
            assertThrows(IllegalArgumentException::class.java) { FileProvider.getUriForFile(app, authority, outside) }
        }
        val request = UpdateInstaller.viewApk(uri)
        assertEquals(Intent.ACTION_VIEW, request.action)
        assertEquals(uri, request.data)
        assertEquals("application/vnd.android.package-archive", request.type)
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK, request.flags)
        val settings = UpdateInstaller.permissionIntent(app)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, settings.action)
        assertEquals("package:" + app.packageName, settings.dataString)
    }
}
