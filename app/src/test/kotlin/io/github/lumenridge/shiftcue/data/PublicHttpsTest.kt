package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.calendar.*
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.runBlocking

class PublicHttpsTest {
    private class Stub(url: URL, val code: Int, val location: String?) : HttpsURLConnection(url) {
        var closed = false
        override fun getResponseCode() = code
        override fun getHeaderField(key: String?) = if (key == "Location") location else null
        override fun getInputStream() = ByteArrayInputStream("{}".encodeToByteArray())
        override fun disconnect() { closed = true }
        override fun connect() {}
        override fun usingProxy() = false
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates() = null
        override fun getServerCertificates() = emptyArray<java.security.cert.Certificate>()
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
