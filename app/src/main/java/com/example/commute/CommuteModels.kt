package com.example.commute

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
@Immutable
data class CommuteStop(
    val name: String,
    val subtitle: String,
    val latitude: Double,
    val longitude: Double,
)

enum class VoiceAlertLanguage(val label: String) {
    BOTH("Sinhala + English"),
    SINHALA("සිංහල"),
    ENGLISH("English"),
}

@Immutable
data class CommuteAlarmState(
    val isActive: Boolean = false,
    val hasArrived: Boolean = false,
    val targetStop: CommuteStop? = null,
    val triggerRadiusMeters: Int = 100,
    val voiceLanguage: VoiceAlertLanguage = VoiceAlertLanguage.BOTH,
    val currentDistanceMeters: Float? = null,
    val initialDistanceMeters: Float? = null,
    val gpsAccuracyMeters: Float? = null,
    val speedMetersPerSecond: Float? = null,
    val currentLatitude: Double? = null,
    val currentLongitude: Double? = null,
    val statusMessage: String? = null,
    val recentStops: List<CommuteStop> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<CommuteStop> = emptyList(),
    val isSearching: Boolean = false,
    val isPinningCurrentLocation: Boolean = false,
    val searchError: String? = null,
)

fun formatCommuteDistance(meters: Float): String {
    val safe = meters.coerceAtLeast(0f)
    return if (safe >= 1000f) {
        String.format("%.2f km", safe / 1000f)
    } else {
        "${safe.roundToInt()} m"
    }
}

fun formatCommuteDistanceCompact(meters: Float): String {
    val safe = meters.coerceAtLeast(0f)
    return if (safe >= 1000f) {
        String.format("%.1fkm", safe / 1000f)
    } else {
        "${safe.roundToInt()}m"
    }
}

fun formatCommuteEta(distanceMeters: Float?, speedMps: Float?): String? {
    if (distanceMeters == null || speedMps == null || speedMps < 1.2f) return null
    val seconds = (distanceMeters / speedMps).roundToInt().coerceAtLeast(1)
    return when {
        seconds < 60 -> "< 1 min"
        seconds < 3600 -> "${(seconds + 30) / 60} min"
        else -> {
            val hours = seconds / 3600
            val mins = (seconds % 3600) / 60
            "${hours}h ${mins}m"
        }
    }
}
