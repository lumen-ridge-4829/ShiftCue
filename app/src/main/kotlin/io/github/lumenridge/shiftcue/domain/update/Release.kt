package io.github.lumenridge.shiftcue.domain.update

import java.net.URI
import java.net.URISyntaxException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class Release(
    val tag: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val apk: ReleaseAsset?,
    val checksum: ReleaseAsset?,
    val fromReleasePage: Boolean = false,
)

data class ReleaseAsset(val name: String, val url: String, val size: Long)

private const val RELEASE_PATH = "/lumen-ridge-4829/ShiftCue/releases"
private const val RELEASES = "https://github.com$RELEASE_PATH"
private val abiInName = Regex("arm64|armeabi|x86|armv7", RegexOption.IGNORE_CASE)

internal fun parseRelease(json: String): Release {
    val root = requireNotNull(Json.parseToJsonElement(json) as? JsonObject)
    val tag = requireNotNull(root.string("tag_name"))
    val files = (root["assets"] as? JsonArray).orEmpty().mapNotNull { element ->
        (element as? JsonObject)?.asset(tag)
    }
    val apk = files.filter { it.name.endsWith(".apk", ignoreCase = true) }
        .maxWithOrNull(
            compareBy<ReleaseAsset>(
                { it.name.startsWith("ShiftCue", ignoreCase = true) },
                { it.name.contains("universal", ignoreCase = true) },
                { !abiInName.containsMatchIn(it.name) },
            ),
        )
    return Release(
        tag = tag,
        name = root.string("name")?.takeIf { it.isNotBlank() } ?: tag,
        body = root.string("body").orEmpty(),
        htmlUrl = root.string("html_url")?.trustedUrl("tag/$tag") ?: "$RELEASES/latest",
        apk = apk,
        checksum = apk?.let { files.checksumFor(it.name, tag) },
    )
}

private val checksumLists = setOf(
    "sha256", "sha256.txt", "sha256sums", "sha256sums.txt", "checksums.sha256", "sha256sum.txt",
)

private fun List<ReleaseAsset>.checksumFor(apkName: String, tag: String): ReleaseAsset? =
    firstOrNull { it.name.equals("$apkName.sha256", ignoreCase = true) }
        ?: firstOrNull { it.name.equals(apkName.dropLast(4) + ".sha256", ignoreCase = true) }
        ?: firstOrNull { it.name.equals("$tag.sha256", ignoreCase = true) }
        ?: firstOrNull { it.name.lowercase() in checksumLists }

private fun JsonObject.string(key: String) =
    (get(key) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.asset(tag: String): ReleaseAsset? {
    val name = string("name") ?: return null
    if (name.any { it == '/' || it == '\\' || it.isISOControl() }) return null
    val url = string("browser_download_url")?.trustedUrl("download/$tag/$name") ?: return null
    val size = (get("size") as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0L) ?: 0L
    return ReleaseAsset(name, url, size)
}

// Compare decoded paths so a '+' in a SemVer tag may also be written as %2B.
private fun String.trustedUrl(path: String): String? {
    if (!startsWith("$RELEASES/")) return null
    val uri = try {
        URI(this)
    } catch (_: URISyntaxException) {
        return null
    }
    return takeIf { uri.path == "$RELEASE_PATH/$path" && uri.rawQuery == null && uri.rawFragment == null }
}
