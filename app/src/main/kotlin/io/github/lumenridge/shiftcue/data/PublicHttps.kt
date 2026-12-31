package io.github.lumenridge.shiftcue.data

import io.github.lumenridge.shiftcue.domain.calendar.HolidayRegion
import io.github.lumenridge.shiftcue.domain.calendar.validCalendarUrl
import io.github.lumenridge.shiftcue.domain.update.Release
import io.github.lumenridge.shiftcue.domain.update.ReleaseAsset
import io.github.lumenridge.shiftcue.domain.update.SemanticVersion
import io.github.lumenridge.shiftcue.domain.update.UpdateResult
import io.github.lumenridge.shiftcue.domain.update.checkForUpdate
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*

class HttpFailure(val status: Int) : IOException("HTTP $status")

/** Only these three user actions have a network path. No credentials, request bodies or analytics. */
internal val PublicHttps = PublicReader { it.openConnection() as HttpsURLConnection }

internal class PublicReader(private val open: (URL) -> HttpsURLConnection) {
    private val repository = "lumen-ridge-4829/ShiftCue"
    private val releases = "https://github.com/$repository/releases"
    private val redirects = setOf(301, 302, 303, 307, 308)
    private val assetHosts = setOf(
        "release-assets.githubusercontent.com", "objects.githubusercontent.com",
        "github-releases.githubusercontent.com",
    )

    suspend fun checkUpdate(installed: String): UpdateResult {
        val primary = checkForUpdate(installed, ::latestRelease)
        if (primary !is UpdateResult.Failure) return primary
        val current = SemanticVersion.parse(installed) ?: return primary
        fun failed(reason: String) = UpdateResult.Failure("${primary.message}备用发布页$reason。")
        val tag = try {
            request("$releases/latest", "text/html") { connection, status ->
                if (status !in redirects) throw HttpFailure(status)
                releaseTag(connection)
            }
        } catch (failure: HttpFailure) {
            return if (failure.status in 200..399) failed("未返回有效的版本重定向")
            else failed("请求失败（HTTP ${failure.status}）")
        } catch (_: SocketTimeoutException) {
            return failed("请求超时")
        } catch (_: IOException) {
            return failed("连接失败")
        } ?: return failed("重定向地址无效")
        val version = SemanticVersion.parse(tag) ?: return failed("版本号无效")
        if (version <= current) return UpdateResult.UpToDate
        return UpdateResult.Available(probeRelease(tag))
    }

    private fun releaseTag(connection: HttpsURLConnection): String? {
        val page = try {
            redirect(connection)
        } catch (_: IOException) {
            return null
        }
        val prefix = "/$repository/releases/tag/"
        if (page.rawAuthority != "github.com" || page.rawQuery != null || !page.rawPath.startsWith(prefix)) return null
        // Only a SemVer build separator may be escaped. Never decode path separators.
        return page.rawPath.removePrefix(prefix).replace("%2B", "+", ignoreCase = true)
    }

    // Only offer the exact pair published by release.yml. HEAD never reads an APK body.
    private suspend fun probeRelease(tag: String): Release {
        val page = "$releases/tag/$tag"
        val name = "ShiftCue-$tag.apk"
        val url = "$releases/download/$tag/$name"
        val apk = probe(name, url)
        val checksum = if (apk != null) probe("$name.sha256", "$url.sha256") else null
        // Never let a failed checksum probe silently downgrade to an unchecked download.
        val body = "已通过免 API 限流通道检测到新版本。" + if (checksum != null) {
            "可在应用内下载并校验更新，或前往发布页查看完整更新说明。"
        } else {
            "可前往发布页查看完整更新说明。"
        }
        return Release(tag, tag, body, page, apk?.takeIf { checksum != null }, checksum, fromReleasePage = true)
    }

    private suspend fun probe(name: String, url: String): ReleaseAsset? = try {
        request(url, "application/octet-stream", "HEAD") { connection, status ->
            when (status) {
                200 -> ReleaseAsset(name, url, connection.contentLengthLong.coerceAtLeast(0))
                in redirects -> {
                    assetRedirect(connection)
                    ReleaseAsset(name, url, 0)
                }
                else -> null
            }
        }
    } catch (_: IOException) {
        null
    }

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
        require(url.startsWith("$releases/download/"))
        get(url, "application/octet-stream", asset = true, consume = consume)
    }

    private fun redirect(connection: HttpsURLConnection): URI {
        val target = connection.getHeaderField("Location") ?: throw IOException("缺少重定向地址")
        val uri = try { connection.url.toURI().resolve(target) } catch (_: IllegalArgumentException) {
            throw IOException("重定向地址无效")
        }
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.fragment != null ||
            uri.port !in listOf(-1, 443)) throw IOException("不支持的重定向")
        return uri
    }

    private fun assetRedirect(connection: HttpsURLConnection): URI {
        val uri = redirect(connection)
        if (uri.host !in assetHosts) throw IOException("不支持的下载重定向")
        return uri
    }

    private suspend fun <T> get(
        url: String, accept: String, asset: Boolean = false, consume: suspend (InputStream) -> T,
    ): T = request(url, accept, followAssetRedirects = asset) { connection, status ->
        if (status != 200) throw HttpFailure(status)
        connection.inputStream.use { consume(it) }
    }

    private suspend fun <T> request(
        url: String, accept: String, method: String = "GET", followAssetRedirects: Boolean = false,
        handle: suspend (HttpsURLConnection, Int) -> T,
    ): T = withContext(Dispatchers.IO) {
        var address = URI(url)
        for (hop in 0..4) {
            ensureActive()
            val connection = open(address.toURL())
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 10_000
                connection.requestMethod = method
                connection.useCaches = false
                connection.allowUserInteraction = false
                connection.setRequestProperty("User-Agent", "ShiftCue")
                connection.setRequestProperty("Accept", accept)
                val status = async { connection.responseCode }.await()
                if (followAssetRedirects && status in redirects) {
                    address = assetRedirect(connection)
                    continue
                }
                // Cancellation of await disconnects blocked reads in finally, including a paused download.
                return@withContext async { handle(connection, status) }.await()
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("下载重定向过多")
    }
}
