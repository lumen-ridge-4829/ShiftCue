package io.github.lumenridge.shiftcue.platform

import android.Manifest
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.SystemClock
import io.github.lumenridge.shiftcue.domain.GeoFix
import io.github.lumenridge.shiftcue.domain.PlaceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitoring: Job? = null
    private var latestStart = 0

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        val foreground = try {
            startForeground(100, ReminderNotifications.monitor(this))
            true
        } catch (_: RuntimeException) {
            false
        }
        // A duplicate start must not reset the subscription or interrupt a reservation.
        if (!foreground) monitoring?.cancel()
        if (monitoring?.isActive != true) {
            monitoring = scope.launch {
                try {
                    if (!foreground) throw LocationUnavailable("无法启动定位前台服务，请检查权限")
                    monitor()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = (e as? LocationUnavailable)?.reason ?: "定位监听异常，已停止"
                    runCatching {
                        shiftRuntime.log(message)
                        val available = getSystemService(LocationManager::class.java)?.isLocationEnabled == true
                        if (!available) shiftRuntime.recover()
                    }
                } finally {
                    if (isActive && stopSelfResult(latestStart)) stopForeground(STOP_FOREGROUND_REMOVE)
                }
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun monitor() = coroutineScope {
        val runtime = shiftRuntime
        runtime.log("定位 · 正在检查监听窗口")
        if (runtime.monitoringPlace() == null) return@coroutineScope
        val config = (application as ShiftApplication).port.config()
        startForeground(ReminderNotifications.MONITOR_ID, ReminderNotifications.monitor(this@MonitorService, config))
        val readings = locationReadings(intervalMillis = 10_000L).produceIn(this)
        try {
            while (isActive) {
                // The end alarm normally stops the service. Check even with no GPS signal.
                val reading = withTimeoutOrNull(5_000L) { readings.receive() }
                val place = runtime.monitoringPlace() ?: break
                if (reading == null) continue
                val location = reading.location
                val distance = location.distanceToPlace(place) ?: continue
                val fix = GeoFix(
                    distanceMeters = distance,
                    accuracyMeters = location.accuracy.toDouble(),
                    elapsedNanos = location.elapsedRealtimeNanos,
                    subscribedNanos = reading.subscribedNanos,
                    nowNanos = SystemClock.elapsedRealtimeNanos(),
                    mock = location.isMock,
                )
                if (runtime.onFix(place, fix)) break
            }
        } finally {
            readings.cancel()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

internal class LocationUnavailable(val reason: String) : Exception(reason)
internal class LocationReading(val location: Location, val subscribedNanos: Long)
internal val locationProviders = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)

internal fun Location.distanceToPlace(place: PlaceProfile?): Double? {
    val lat = place?.latitude ?: return null
    val lon = place.longitude ?: return null
    val result = FloatArray(1)
    Location.distanceBetween(latitude, longitude, lat, lon, result)
    return result[0].toDouble()
}

internal fun Context.locationReadings(intervalMillis: Long): Flow<LocationReading> = callbackFlow {
    if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
        throw LocationUnavailable("请先授予精确位置权限")
    }
    val manager = getSystemService(LocationManager::class.java)
        ?: throw LocationUnavailable("设备不支持定位")
    if (!manager.isLocationEnabled) throw LocationUnavailable("请开启系统定位")
    val subscribed = SystemClock.elapsedRealtimeNanos()
    val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy >= 0f &&
                location.latitude in -90.0..90.0 && location.longitude in -180.0..180.0
            ) {
                trySend(LocationReading(location, subscribed))
            }
        }

        override fun onProviderDisabled(provider: String) {
            if (!manager.isLocationEnabled || locationProviders.none(manager::isProviderEnabled)) {
                close(LocationUnavailable("系统定位或定位来源已关闭"))
            }
        }
    }
    try {
        var registered = false
        for (provider in locationProviders) {
            if (!manager.isProviderEnabled(provider)) continue
            try {
                manager.requestLocationUpdates(provider, intervalMillis, 0f, mainExecutor, listener)
                registered = true
            } catch (_: IllegalArgumentException) {
                // A provider can disappear between enumeration and registration.
            }
        }
        if (!registered) throw LocationUnavailable("没有可用的 GPS 或网络定位来源")
        awaitClose()
    } catch (_: SecurityException) {
        throw LocationUnavailable("定位权限已失效，请重新授权")
    } finally {
        runCatching { manager.removeUpdates(listener) }
    }
}.flowOn(Dispatchers.IO)
