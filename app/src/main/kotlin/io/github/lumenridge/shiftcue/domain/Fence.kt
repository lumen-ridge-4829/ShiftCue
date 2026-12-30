package io.github.lumenridge.shiftcue.domain

/** All three timestamps share Android's elapsedRealtimeNanos time base. */
data class GeoFix(
    val distanceMeters: Double,
    val accuracyMeters: Double,
    val elapsedNanos: Long,
    val subscribedNanos: Long,
    val nowNanos: Long,
    val mock: Boolean,
)

fun PlaceProfile.contains(fix: GeoFix): Boolean = with(fix) {
    if (!configured || mock || elapsedNanos < subscribedNanos ||
        nowNanos - elapsedNanos !in 0L..60_000_000_000L) return false
    if (accuracyMeters !in 0.0..maxAccuracyMeters.toDouble() ||
        distanceMeters !in 0.0..radiusMeters.toDouble()) return false
    !conservativeMode || distanceMeters + accuracyMeters <= radiusMeters
}
