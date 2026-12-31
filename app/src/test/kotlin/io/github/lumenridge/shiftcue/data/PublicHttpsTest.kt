package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.calendar.*
import io.github.lumenridge.shiftcue.domain.update.ReleasePageError
import io.github.lumenridge.shiftcue.domain.update.UpdateCheckError
import io.github.lumenridge.shiftcue.domain.update.UpdateResult
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.CancellationException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class PublicHttpsTest {
    private class Stub(url: URL, val code: Int, val location: String?, val body: String = "{}") : HttpsURLConnection(url) {
        var closed = false
        override fun getResponseCode() = code
        override fun getHeaderField(key: String?) = if (key == "Location") location else null
        override fun getInputStream(): ByteArrayInputStream {
            check(requestMethod == "GET" && code == 200)
            return ByteArrayInputStream(body.encodeToByteArray())
        }
        override fun disconnect() { closed = true }
        override fun connect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates() = null
        override fun getServerCertificates() = emptyArray<java.security.cert.Certificate>()
    }

    private val releases = "https://github.com/lumen-ridge-4829/ShiftCue/releases"
    private val apk = "$releases/download/v1.1.0/ShiftCue-v1.1.0.apk"
    private val cdn = "https://release-assets.githubusercontent.com/file"

    @Test fun aRateLimitedCheckFindsTheVerifiedUpdateWithoutDownloadingIt() = runBlocking {
        for (status in listOf(403, 429)) for (redirect in listOf(301, 302, 303, 307, 308)) {
            val calls = mutableListOf<Stub>()
            val client = PublicReader { url ->
                when (url.toString()) {
                    "$releases/latest" -> Stub(url, redirect, "$releases/tag/v1.1.0")
                    apk, "$apk.sha256" -> Stub(url, 302, cdn)
                    else -> Stub(url, status, null)
                }.also(calls::add)
            }
            val result = client.checkUpdate("1.0.0")
            assertTrue(result.toString(), result is UpdateResult.Available)
            val release = (result as UpdateResult.Available).release
            assertEquals("v1.1.0", release.tag)
            assertEquals("$releases/tag/v1.1.0", release.htmlUrl)
            assertTrue(release.fromReleasePage)
            assertTrue(release.body.isEmpty())
            assertEquals(apk, release.apk?.url)
            assertEquals("$apk.sha256", release.checksum?.url)
            assertEquals(listOf("GET", "GET", "HEAD", "HEAD"), calls.map { it.requestMethod })
            assertTrue(calls.all { it.closed && !it.instanceFollowRedirects && !it.doOutput })
        }
    }

    @Test fun rateLimitedChecksRecognizeTheCurrentVersionWithoutProbes() = runBlocking {
        for (status in listOf(403, 429)) {
            val client = PublicReader { url ->
                when (url.toString()) {
                    "$releases/latest" -> Stub(url, 302, "$releases/tag/v1.1.0%2Bbuild.3")
                    else -> {
                        assertEquals("api.github.com", url.host)
                        Stub(url, status, null)
                    }
                }
            }
            assertEquals(UpdateResult.UpToDate, client.checkUpdate("1.1.0"))
        }
    }

    @Test fun healthyApiKeepsReleaseNotesAndMakesOnlyOneRequest() = runBlocking {
        val calls = mutableListOf<Stub>()
        val client = PublicReader { url ->
            Stub(url, 200, null, """{"tag_name":"v1.1.0","body":"更新说明"}""").also(calls::add)
        }
        val found = client.checkUpdate("1.0.0") as UpdateResult.Available
        assertEquals("更新说明", found.release.body)
        assertFalse(found.release.fromReleasePage)
        assertEquals("api.github.com", calls.single().url.host)
    }

    @Test fun noProbesForAnEqualOrOlderVersionEvenAfterApiTimeout() = runBlocking {
        for (installed in listOf("1.1.0", "2.0.0")) {
            val client = PublicReader { url ->
                if (url.host == "api.github.com") throw SocketTimeoutException()
                assertEquals("$releases/latest", url.toString())
                Stub(url, 302, "/lumen-ridge-4829/ShiftCue/releases/tag/v1.1.0")
            }
            assertEquals(UpdateResult.UpToDate, client.checkUpdate(installed))
        }
    }

    @Test fun badRedirectsPreserveApiFailureWithoutFollowingOrProbing() = runBlocking {
        for (target in listOf(null, "http://github.com/x", "https://other.example.org/tag/v1.1.0",
            "https:opaque", "$releases/tag/v1.1.0#fragment", "$releases/tag%2Fv1.1.0",
            "$releases/tag/v1.1.0".replace("github.com", "user@github.com"),
            "$releases/tag/v1.1.0".replace("github.com", "github.com:8443"),
            "$releases/tag/v1.1.0".replace("github.com", "github.com.example.org"),
            "$releases/tag/v1.1.0".replace("ShiftCue", "Shift%43ue"),
            "$releases/tag/v1.1.0?query",
            "https://github.com/example/other/releases/tag/v1.1.0", "not a url")) {
            val client = PublicReader { url ->
                if (url.host == "api.github.com") Stub(url, 429, null)
                else {
                    assertEquals("$releases/latest", url.toString())
                    Stub(url, 302, target)
                }
            }
            assertEquals(
                target,
                UpdateResult.Failure(UpdateCheckError.Http(429), ReleasePageError.InvalidRedirect),
                client.checkUpdate("1.0.0"),
            )
        }
    }

    @Test fun aMatchingReleasePageMustStillContainAValidVersion() = runBlocking {
        for (tag in listOf("invalid", "v1.1.0/other")) {
            val client = PublicReader { url ->
                if (url.host == "api.github.com") Stub(url, 429, null)
                else {
                    assertEquals("$releases/latest", url.toString())
                    Stub(url, 302, "$releases/tag/$tag")
                }
            }
            assertEquals(
                UpdateResult.Failure(UpdateCheckError.Http(429), ReleasePageError.InvalidVersion),
                client.checkUpdate("1.0.0"),
            )
        }
    }

    @Test fun bothFailuresExplainTheApiAndReleasePageProblems() = runBlocking {
        for ((code, reason) in listOf(
            503 to ReleasePageError.Http(503), 200 to ReleasePageError.MissingRedirect,
            null to ReleasePageError.Timeout,
        )) {
            val client = PublicReader { url ->
                if (url.host == "api.github.com") Stub(url, 403, null)
                else {
                    assertEquals("$releases/latest", url.toString())
                    if (code == null) throw SocketTimeoutException()
                    Stub(url, code, null)
                }
            }
            assertEquals(UpdateResult.Failure(UpdateCheckError.Http(403), reason), client.checkUpdate("1.0.0"))
        }
    }

    @Test fun incompleteOrUntrustedAssetPairOnlyOffersTheReleasePage() = runBlocking {
        for (invalid in listOf(apk, "$apk.sha256", "untrusted")) {
            val client = PublicReader { url ->
                when (url.toString()) {
                    "$releases/latest" -> Stub(url, 302, "$releases/tag/v1.1.0")
                    invalid -> Stub(url, 404, null)
                    apk -> Stub(url, 302, cdn)
                    "$apk.sha256" -> Stub(url, 302, "https://example.org/download")
                    else -> Stub(url, 503, null)
                }
            }
            val release = (client.checkUpdate("1.0.0") as UpdateResult.Available).release
            assertEquals("$releases/tag/v1.1.0", release.htmlUrl)
            assertTrue(release.fromReleasePage)
            assertTrue(release.body.isEmpty())
            assertNull(release.apk)
            assertNull(release.checksum)
        }
    }

    @Test fun cancellationNeverStartsAnotherRequest() {
        var calls = 0
        val client = PublicReader { calls++; throw CancellationException() }
        assertThrows(CancellationException::class.java) { runBlocking { client.checkUpdate("1.0.0") } }
        assertEquals(1, calls)
    }

    @Test fun metadataRequestsAreAnonymousBoundedGets() = runBlocking {
        val calls = mutableListOf<Stub>()
        val client = PublicReader { Stub(it, 200, null).also(calls::add) }
        assertTrue(calls.isEmpty())
        assertEquals("{}", client.latestRelease())
        assertEquals("{}", client.calendar(HolidayRegion.JAPAN, null))
        assertEquals("{}", client.calendar(HolidayRegion.CN_MAINLAND, null))
        assertEquals("{}", client.calendar(HolidayRegion.CUSTOM_IMPORTED, "https://calendar.example.org/data"))
        assertEquals("https://api.github.com/repos/lumen-ridge-4829/ShiftCue/releases/latest", calls.first().url.toString())
        assertEquals("application/vnd.github+json", calls.first().getRequestProperty("Accept"))
        assertEquals("https://raw.githubusercontent.com/lumen-ridge-4829/ShiftCue/main/calendars/jp.json", calls[1].url.toString())
        assertEquals("/lumen-ridge-4829/ShiftCue/main/calendars/cn-mainland.json", calls[2].url.path)
        for (call in calls) {
            assertTrue(call.closed)
            assertEquals("GET", call.requestMethod)
            assertFalse(call.doOutput)
            assertFalse(call.instanceFollowRedirects)
            assertEquals(10_000, call.connectTimeout)
            assertEquals(10_000, call.readTimeout)
            assertEquals("ShiftCue", call.getRequestProperty("User-Agent"))
            assertEquals(setOf("User-Agent", "Accept"), call.requestProperties.keys)
        }
    }

    @Test fun rejectsUnsafeSourcesAndUnexpectedRedirects() = runBlocking {
        for (url in listOf("http://example.org/a", "https://user@example.org/a", "file:///tmp", "https:/bad", "https://", "https://example.org/?token=")) {
            assertFalse(validCalendarUrl(url))
        }
        val asset = "https://github.com/lumen-ridge-4829/ShiftCue/releases/download/v1.1.0/test.apk"
        for (location in listOf("http://github.com/file", "https://invalid.example.org/file")) {
            val client = PublicReader { Stub(it, 302, location) }
            assertTrue(runCatching { client.asset(asset) {} }.exceptionOrNull() is IOException)
        }
        val calls = mutableListOf<Stub>()
        val client = PublicReader {
            Stub(it, if (calls.isEmpty()) 302 else 200, "https://release-assets.githubusercontent.com/path").also(calls::add)
        }
        client.asset(asset) { assertEquals("{}", it.readDocument()) }
        assertEquals(2, calls.size)
        assertTrue(calls.all { it.closed })
    }

    @Test fun httpStatusIsNotParsedAsMetadata() = runBlocking {
        val client = PublicReader { Stub(it, 404, null) }
        val failure = runCatching { client.latestRelease() }.exceptionOrNull() as HttpFailure
        assertEquals(404, failure.status)
    }
}
