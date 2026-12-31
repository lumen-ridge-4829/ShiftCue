package io.github.lumenridge.shiftcue.domain.update

import io.github.lumenridge.shiftcue.data.HttpFailure
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateCheckTest {
    private val releases = "https://github.com/lumen-ridge-4829/ShiftCue/releases"
    private val assets = "$releases/download/v1.1.0"

    private fun asset(name: String, url: String = "$assets/$name", size: Long = 12) =
        """{"name":"$name","browser_download_url":"$url","size":$size}"""

    private fun check(json: String): UpdateResult =
        runBlocking { checkForUpdate("1.0.0-dev") { json } }

    private fun available(vararg files: String): Release {
        val result = check(
            """
            {
              "tag_name": "v1.1.0",
              "name": "新版",
              "body": "说明\n第二行",
              "html_url": "$releases/tag/v1.1.0",
              "assets": [${files.joinToString()}]
            }
            """.trimIndent(),
        )
        return (result as UpdateResult.Available).release
    }

    @Test
    fun prefersUniversalAppAndItsOwnChecksumOverOtherAssets() {
        val apk = "ShiftCue-universal.apk"
        val release = available(
            asset("SHA256SUMS"),
            asset("ShiftCue-arm64.apk"),
            asset("ShiftCue-arm64.apk.sha256"),
            asset("ShiftCue.apk"),
            asset(apk, size = 8_000_000),
            asset("$apk.sha256", size = 88),
        )
        assertEquals("v1.1.0", release.tag)
        assertEquals("新版", release.name)
        assertEquals("说明\n第二行", release.body)
        assertEquals("$releases/tag/v1.1.0", release.htmlUrl)
        assertEquals(ReleaseAsset(apk, "$assets/$apk", 8_000_000), release.apk)
        assertEquals(ReleaseAsset("$apk.sha256", "$assets/$apk.sha256", 88), release.checksum)
    }

    @Test
    fun prefersMainAppAndMatchesItsChecksumByFilenameThenFallsBackToChecksumsList() {
        val release = available(
            asset("demo-universal.apk"), asset("ShiftCue.apk"), asset("SHA256SUMS.txt"),
            asset("other.apk.sha256"), asset("ShiftCue.sha256"),
        )
        assertEquals("ShiftCue.apk", release.apk?.name)
        assertEquals("ShiftCue.sha256", release.checksum?.name)
        listOf("SHA256SUMS.txt", "SHA256", "checksums.sha256", "v1.1.0.sha256").forEach { manifest ->
            assertEquals(manifest, available(asset("app.apk"), asset(manifest)).checksum?.name)
        }
        assertNull(available(asset("app.apk"), asset("other.apk.sha256")).checksum)
    }

    @Test
    fun prefersUnsplitAppWhenThereIsNoExplicitUniversalName() {
        val release = available(
            asset("ShiftCue-arm64-v8a.apk"), asset("ShiftCue-x86.apk"), asset("ShiftCue.apk"),
        )
        assertEquals("ShiftCue.apk", release.apk?.name)
    }

    @Test
    fun newerVersionWithoutAssetsCanStillShowReleaseNotes() {
        val result = check("""{"tag_name":"v1.0.0","name":null,"body":null,"html_url":"https://example.org"}""")
        val release = (result as UpdateResult.Available).release
        assertEquals(Release("v1.0.0", "v1.0.0", "", "$releases/latest", null, null), release)
    }

    @Test
    fun acceptsEscapedBuildMetadataInAssetPaths() {
        val url = "$assets%2Bbuild/app.apk"
        val result = check("""{"tag_name":"v1.1.0+build","assets":[${asset("app.apk", url)}]}""")
        assertEquals(url, (result as UpdateResult.Available).release.apk?.url)
    }

    @Test
    fun ignoresAssetsOutsideThisRepositoryOrReleaseOrWithMismatchedNames() {
        val apk = "app.apk"
        listOf(
            assets.replace("https:", "http:") + "/$apk",
            assets.replace("github.com", "github.com.example.org") + "/$apk",
            assets.replace("ShiftCue", "Other") + "/$apk",
            "$releases/download/v1.0.0/$apk",
            "$assets/other.apk",
            "$assets/%2e%2e/$apk",
            "$assets/$apk?extra=1",
        ).forEach { url -> assertNull(url, available(asset(apk, url)).apk) }
        assertNull(available(asset(apk), asset("$apk.sha256", "https://example.org/$apk.sha256")).checksum)
    }

    @Test
    fun equalAndOlderVersionsDoNotPromptForUpdate() {
        listOf("v1.0.0-dev+build", "1.0.0-alpha", "0.9.9").forEach { tag ->
            assertEquals(UpdateResult.UpToDate, check("""{"tag_name":"$tag"}"""))
        }
    }

    @Test
    fun unreadableJsonAndInvalidTagsReportParseFailure() {
        listOf("{", "[]", "{}", """{"tag_name":42}""", """{"tag_name":"vNext"}""").forEach { json ->
            assertEquals(UpdateResult.Failure(UpdateCheckError.InvalidMetadata), check(json))
        }
    }

    @Test
    fun failuresKeepTheCauseAndStatusWithoutCarryingExceptionMessages() = runBlocking {
        listOf(
            HttpFailure(404) to UpdateCheckError.Http(404),
            HttpFailure(403) to UpdateCheckError.Http(403),
            HttpFailure(429) to UpdateCheckError.Http(429),
            HttpFailure(503) to UpdateCheckError.Http(503),
            SocketTimeoutException("sensitive") to UpdateCheckError.Timeout,
            IOException("sensitive") to UpdateCheckError.Connection,
        ).forEach { (error, expected) ->
            assertEquals(UpdateResult.Failure(expected), checkForUpdate("1.0.0") { throw error })
        }
    }

    @Test
    fun unrecognizedInstalledVersionSkipsTheRequest() = runBlocking {
        val result = checkForUpdate("invalid") { error("Unexpected release request") }
        assertEquals(UpdateResult.Failure(UpdateCheckError.InvalidInstalledVersion), result)
    }
}
