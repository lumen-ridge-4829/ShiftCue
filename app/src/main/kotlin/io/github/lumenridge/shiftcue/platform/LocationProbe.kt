package io.github.lumenridge.shiftcue.platform

import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.annotation.StringRes
import io.github.lumenridge.shiftcue.R
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import io.github.lumenridge.shiftcue.runtime.LogEvent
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
        @param:StringRes private val provider: Int,
        val accuracyMeters: Double,
        val distanceMeters: Double?,
        val cached: Boolean,
        val ageSeconds: Double,
    ) : ProbeResult {
        fun resolveProvider(context: Context) = context.getString(provider)
    }

    class Error internal constructor(
        @param:StringRes private val message: Int,
        val kind: ProbeKind? = null,
        @param:StringRes private val provider: Int? = null,
        private val timedOut: Boolean = false,
    ) : ProbeResult {
        internal fun withTimeout() = Error(message, kind, provider, timedOut = true)

        fun resolve(context: Context, diagnostic: Boolean = false): String {
            val text = if (provider == null) context.getString(message) else {
                val source = context.getString(provider)
                when {
                    diagnostic && kind == ProbeKind.MOCK -> context.getString(R.string.logs_probe_mock_warning, source)
                    diagnostic && kind == ProbeKind.STALE -> context.getString(R.string.logs_probe_stale_warning, source)
                    diagnostic && kind == ProbeKind.INVALID ->
                        context.getString(R.string.logs_probe_invalid_warning, context.getString(message, source))
                    else -> context.getString(message, source)
                }
            }
            return if (timedOut) context.getString(R.string.logs_probe_timeout_reason, text) else text
        }
    }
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
            val source = if (location.provider == LocationManager.GPS_PROVIDER) R.string.logs_provider_gps
                else R.string.logs_provider_network
            val elapsed = location.elapsedRealtimeNanos
            val kind = probeKind(elapsed, subscribed, now, location.isMock)
            when (kind) {
                ProbeKind.MOCK -> return ProbeResult.Error(R.string.logs_probe_mock, kind, source)
                ProbeKind.INVALID -> return ProbeResult.Error(R.string.logs_probe_invalid_time, kind, source)
                ProbeKind.STALE -> return ProbeResult.Error(R.string.logs_probe_stale, kind, source)
                ProbeKind.CACHED -> if (!diagnostic) return ProbeResult.Error(R.string.logs_probe_cached, kind)
                ProbeKind.LIVE -> Unit
            }
            if (!location.hasAccuracy() || !location.accuracy.isFinite() || location.accuracy < 0f ||
                location.latitude !in -90.0..90.0 || location.longitude !in -180.0..180.0
            ) return ProbeResult.Error(R.string.logs_probe_invalid_data, ProbeKind.INVALID, source)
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
                withContext(Dispatchers.IO) { app.requireLocationAccess() }
                // A cache entry shown near the start can expire while waiting.
                fallback?.let { evaluate(it, null, SystemClock.elapsedRealtimeNanos()) }
                    ?: lastError?.withTimeout() ?: ProbeResult.Error(R.string.logs_probe_timeout)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: LocationUnavailable) {
            ProbeResult.Error(e.reason.text)
        } catch (_: SecurityException) {
            ProbeResult.Error(LogEvent.LOCATION_REVOKED.text)
        } catch (_: RuntimeException) {
            ProbeResult.Error(R.string.logs_probe_unavailable)
        }
    }

    private suspend fun cachedReadings(context: Context): List<Location> = withContext(Dispatchers.IO) {
        val manager = context.requireLocationAccess()
        locationProviders.mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: SecurityException) {
                throw LocationUnavailable(LogEvent.LOCATION_REVOKED)
            }
        }.sortedBy { it.elapsedRealtimeNanos }
    }
}

enum class ProbeKind { LIVE, CACHED, STALE, MOCK, INVALID }

internal fun probeKind(elapsed: Long, subscribed: Long?, now: Long, mock: Boolean): ProbeKind = when {
    mock -> ProbeKind.MOCK
    elapsed <= 0L || elapsed > now -> ProbeKind.INVALID
    now - elapsed > 60_000_000_000L -> ProbeKind.STALE
    subscribed == null || elapsed < subscribed -> ProbeKind.CACHED
    else -> ProbeKind.LIVE
}
