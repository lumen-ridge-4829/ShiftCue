package io.github.lumenridge.shiftcue.platform

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface ProbeResult {
    // Keep coordinates out of generated toString() output.
    class Fix(
        val latitude: Double,
        val longitude: Double,
        val provider: String,
        val accuracyMeters: Double,
        val distanceMeters: Double?,
        val cached: Boolean,
        val ageSeconds: Double,
    ) : ProbeResult

    class Error(val message: String) : ProbeResult
}

object LocationProbe {
    /** Cancel the calling coroutine when the screen closes. Progress is delivered on its dispatcher. */
    suspend fun sample(
        context: Context,
        place: PlaceProfile? = null,
        diagnostic: Boolean = false,
        onProgress: (ProbeResult) -> Unit = {},
    ): ProbeResult {
        val app = context.applicationContext
        var fallback: Location? = null
        var lastError: ProbeResult.Error? = null

        fun evaluate(location: Location, subscribed: Long?, now: Long): ProbeResult {
            val source = if (location.provider == LocationManager.GPS_PROVIDER) "GPS" else "Network"
            val elapsed = location.elapsedRealtimeNanos
            val kind = probeKind(elapsed, subscribed, now, location.isMock)
            when (kind) {
                ProbeKind.MOCK -> return ProbeResult.Error("$source 模拟定位已拒绝")
                ProbeKind.INVALID -> return ProbeResult.Error("$source 定位时间无效")
                ProbeKind.STALE -> return ProbeResult.Error("$source 定位已超过 60 秒")
                ProbeKind.CACHED -> if (!diagnostic) return ProbeResult.Error("已忽略系统缓存，请等待新定位")
                ProbeKind.LIVE -> Unit
            }
            if (!location.hasAccuracy() || !location.accuracy.isFinite() || location.accuracy < 0f ||
                location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0
            ) return ProbeResult.Error("$source 定位数据无效")
            return ProbeResult.Fix(
                latitude = location.latitude,
                longitude = location.longitude,
                provider = source,
                accuracyMeters = location.accuracy.toDouble(),
                distanceMeters = location.distanceToPlace(place),
                cached = kind == ProbeKind.CACHED,
                ageSeconds = (now - elapsed) / 1_000_000_000.0,
            )
        }

        fun inspect(location: Location, subscribed: Long?): ProbeResult.Fix? {
            val result = evaluate(location, subscribed, SystemClock.elapsedRealtimeNanos())
            when (result) {
                is ProbeResult.Error -> lastError = result
                is ProbeResult.Fix -> {
                    if (!result.cached) return result
                    if (location.elapsedRealtimeNanos <= (fallback?.elapsedRealtimeNanos ?: 0L)) return null
                    fallback = location
                }
            }
            if (diagnostic) onProgress(result)
            return null
        }

        return try {
            val fresh = withTimeoutOrNull(20_000L) {
                if (diagnostic) {
                    for (cached in cachedReadings(app)) inspect(cached, null)
                }
                app.locationReadings(intervalMillis = 1_000L)
                    .mapNotNull { inspect(it.location, it.subscribedNanos) }
                    .first()
            }
            fresh ?: run {
                withContext(Dispatchers.IO) { requireAccess(app) }
                // A cache entry shown near the start can expire while waiting.
                fallback?.let { evaluate(it, null, SystemClock.elapsedRealtimeNanos()) }
                    ?: ProbeResult.Error(lastError?.let { "定位超时，${it.message}" } ?: "20 秒内未收到新定位，请移至开阔处重试")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LocationUnavailable) {
            ProbeResult.Error(e.reason)
        } catch (_: SecurityException) {
            ProbeResult.Error("定位权限已失效，请重新授权")
        } catch (_: RuntimeException) {
            ProbeResult.Error("定位暂不可用，请检查系统设置后重试")
        }
    }

    private fun requireAccess(context: Context): LocationManager {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            throw LocationUnavailable("请先授予精确位置权限")
        }
        val manager = context.getSystemService(LocationManager::class.java)
            ?: throw LocationUnavailable("设备不支持定位")
        if (!manager.isLocationEnabled) throw LocationUnavailable("请开启系统定位")
        return manager
    }

    private suspend fun cachedReadings(context: Context): List<Location> = withContext(Dispatchers.IO) {
        val manager = requireAccess(context)
        locationProviders.mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: SecurityException) {
                throw LocationUnavailable("定位权限已失效，请重新授权")
            }
        }.sortedBy { it.elapsedRealtimeNanos }
    }
}

internal enum class ProbeKind { LIVE, CACHED, STALE, MOCK, INVALID }

internal fun probeKind(elapsed: Long, subscribed: Long?, now: Long, mock: Boolean): ProbeKind = when {
    mock -> ProbeKind.MOCK
    elapsed <= 0L || elapsed > now -> ProbeKind.INVALID
    now - elapsed > 60_000_000_000L -> ProbeKind.STALE
    subscribed == null || elapsed < subscribed -> ProbeKind.CACHED
    else -> ProbeKind.LIVE
}
