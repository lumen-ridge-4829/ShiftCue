package io.github.lumenridge.shiftcue

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class ManifestTest {
    @Test fun debugManifestLimitsNetworkAndSystemCapabilities() = verify("debug")

    @Test fun releaseManifestIsNonDebuggableAndLimitsCapabilities() = verify("release")

    private fun verify(variant: String) {
        val file = requireNotNull(System.getProperty("${variant}Manifest")) {
            "Missing merged manifest for $variant"
        }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(file))
        fun elements(tag: String) = doc.getElementsByTagName(tag).run {
            (0 until length).map { item(it) as Element }
        }
        val app = elements("application").single()
        if (variant == "release") {
            assertTrue("Release must not be debuggable",
                !app.hasAttribute("android:debuggable") || app.getAttribute("android:debuggable") == "false")
        }
        assertEquals("false", app.getAttribute("android:allowBackup"))
        assertEquals("false", app.getAttribute("android:usesCleartextTraffic"))
        val allowed = setOf(
            "INTERNET", "REQUEST_INSTALL_PACKAGES",
            "ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION", "ACCESS_BACKGROUND_LOCATION",
            "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_LOCATION", "SCHEDULE_EXACT_ALARM",
            "POST_NOTIFICATIONS", "VIBRATE", "RECEIVE_BOOT_COMPLETED",
        ).map { "android.permission.$it" }.toSet()
        val declared = elements("*").filter { it.tagName.startsWith("uses-permission") }
            .map { it.getAttribute("android:name") }.toSet()
        val internal = "io.github.lumenridge.shiftcue.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        assertTrue("Battery optimization is advisory only",
            "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" !in declared)
        assertEquals(allowed, declared - internal)
        val all = elements("*").flatMap {
            listOf(it.getAttribute("android:permission"), it.getAttribute("android:name"))
        }
        check(all.none { it.contains("ACCESSIBILITY_SERVICE") || it.contains("AccessibilityService") })
        val provider = elements("provider").single {
            it.getAttribute("android:name") == "androidx.core.content.FileProvider"
        }
        assertEquals("false", provider.getAttribute("android:exported"))
        assertEquals("true", provider.getAttribute("android:grantUriPermissions"))
        assertEquals("io.github.lumenridge.shiftcue.updates", provider.getAttribute("android:authorities"))
        val metadata = provider.getElementsByTagName("meta-data").item(0) as Element
        assertEquals("android.support.FILE_PROVIDER_PATHS", metadata.getAttribute("android:name"))
        assertEquals("@xml/update_paths", metadata.getAttribute("android:resource"))
        val queries = elements("queries").single()
        fun Element.children() = (0 until childNodes.length).map { childNodes.item(it) }
            .filterIsInstance<Element>()
        val intent = queries.children().single()
        assertEquals("intent", intent.tagName)
        assertEquals(
            mapOf("action" to "android.intent.action.MAIN", "category" to "android.intent.category.LAUNCHER"),
            intent.children().associate { it.tagName to it.getAttribute("android:name") },
        )
        assertEquals(2, intent.children().size)
    }
}
