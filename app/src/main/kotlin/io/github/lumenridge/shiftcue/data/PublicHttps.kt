package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import io.github.lumenridge.shiftcue.domain.calendar.validCalendarUrl
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

class HttpFailure(val status: Int) : IOException("HTTP $status")

/** Only these three user actions have a network path. No credentials, request bodies or analytics. */
internal val PublicHttps = PublicReader { it.openConnection() as HttpsURLConnection }

internal class PublicReader(private val open: (URL) -> HttpsURLConnection) {
    private val repository = "lumen-ridge-4829/ShiftCue"
    private val assetHosts = setOf(
        "release-assets.githubusercontent.com", "objects.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    suspend fun latestRelease() = get(
        "https://api.github.com/repos/$repository/releases/latest", "application/vnd.github+json",
    ) { it.readDocument() }

    suspend fun calendar(region: HolidayRegion, sourceUrl: String?): String {
        val address = sourceUrl
            ?: "https://raw.githubusercontent.com/$repository/main/calendars/${requireNotNull(region.asset)}"
        require(validCalendarUrl(address))
        return get(address, "application/json") { it.readDocument() }
    }

    suspend fun asset(url: String, consume: suspend (InputStream) -> Unit) {
        require(url.startsWith("https://github.com/$repository/releases/download/"))
        get(url, "application/octet-stream", asset = true, consume = consume)
    }

    private suspend fun <T> get(
        url: String, accept: String, asset: Boolean = false, consume: suspend (InputStream) -> T,
    ): T = withContext(Dispatchers.IO) {
        var address = URI(url)
        for (hop in 0..4) {
            ensureActive()
            val connection = open(address.toURL())
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.requestMethod = "GET"
                connection.useCaches = false
                connection.allowUserInteraction = false
                connection.setRequestProperty("User-Agent", "ShiftCue")
                connection.setRequestProperty("Accept", accept)
                val status = async { connection.responseCode }.await()
                if (asset && status in setOf(301, 302, 303, 307, 308)) {
                    val target = connection.getHeaderField("Location") ?: throw HttpFailure(status)
                    address = try { address.resolve(target) } catch (_: IllegalArgumentException) {
                        throw IOException("下载地址无效")
                    }
                    if (address.scheme != "https" || address.host !in assetHosts ||
                        address.port !in listOf(-1, 443) || address.rawUserInfo != null ||
                        address.fragment != null) throw IOException("不支持的下载重定向")
                    continue
                }
                if (status != 200) throw HttpFailure(status)
                // Cancellation of await disconnects blocked reads in finally, including a paused download.
                return@withContext async { connection.inputStream.use { consume(it) } }.await()
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("下载重定向过多")
    }
}
