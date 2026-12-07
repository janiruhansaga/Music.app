package com.example.commute

import android.content.Context
import android.location.Geocoder
import com.example.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Searches bus stops, railway stations, towns, and landmarks without requiring any API key.
 * Supports:
 * 1. Direct coordinates (e.g. "6.9271, 79.8612") or Google Maps URLs containing @lat,lng / q=lat,lng
 * 2. OpenStreetMap Nominatim place search
 * 3. Android platform Geocoder fallback
 */
@Singleton
class PlaceSearchClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val okHttpClient: OkHttpClient,
) {
    suspend fun searchPlaces(query: String): List<CommuteStop> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        // 1. Check for direct lat/lng coordinates or Google Maps share link
        parseCoordinatesFromText(trimmed)?.let { (lat, lng) ->
            val label = reverseGeocodeName(lat, lng)
            return@withContext listOf(
                CommuteStop(
                    name = label?.first ?: "Pinned Stop",
                    subtitle = label?.second ?: String.format(Locale.US, "%.5f, %.5f", lat, lng),
                    latitude = lat,
                    longitude = lng,
                ),
            )
        }

        // 2. Query OpenStreetMap Nominatim (great coverage for Sri Lankan bus stands & railway stations)
        val osmResults = runCatching { searchNominatim(trimmed) }.getOrDefault(emptyList())
        if (osmResults.isNotEmpty()) return@withContext osmResults

        // 3. Fallback to Android built-in Geocoder
        runCatching { searchAndroidGeocoder(trimmed) }.getOrDefault(emptyList())
    }

    suspend fun reverseGeocodeStop(latitude: Double, longitude: Double): CommuteStop =
        withContext(Dispatchers.IO) {
            val resolved = reverseGeocodeName(latitude, longitude)
            CommuteStop(
                name = resolved?.first ?: "Pinned Location",
                subtitle = resolved?.second
                    ?: String.format(Locale.US, "%.5f, %.5f", latitude, longitude),
                latitude = latitude,
                longitude = longitude,
            )
        }

    private fun searchNominatim(query: String): List<CommuteStop> {
        val url = "https://nominatim.openstreetmap.org/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("format", "jsonv2")
            .addQueryParameter("addressdetails", "1")
            .addQueryParameter("limit", "8")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JH-Music-Android/${BuildConfig.VERSION_NAME} (CommuteStopAlarm)")
            .header("Accept", "application/json")
            .header("Accept-Language", "en,si")
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val body = response.body?.string().orEmpty()
            val array = JSONArray(body)
            val stops = ArrayList<CommuteStop>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val displayName = obj.optString("display_name").trim()
                val explicitName = obj.optString("name").trim()
                val parts = displayName.split(",").map { it.trim() }.filter { it.isNotBlank() }
                val primaryName = explicitName.ifBlank { parts.firstOrNull() ?: query }
                val subtitle = parts.drop(if (parts.firstOrNull().equals(primaryName, true)) 1 else 0)
                    .take(3)
                    .joinToString(", ")
                    .ifBlank { String.format(Locale.US, "%.5f, %.5f", lat, lon) }
                stops.add(
                    CommuteStop(
                        name = primaryName,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lon,
                    ),
                )
            }
            return stops
        }
    }

    @Suppress("DEPRECATION")
    private fun searchAndroidGeocoder(query: String): List<CommuteStop> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale.getDefault())
        val addresses = geocoder.getFromLocationName(query, 6).orEmpty()
        return addresses.mapNotNull { addr ->
            val lat = addr.latitude
            val lng = addr.longitude
            val title = addr.featureName?.takeIf { it.isNotBlank() }
                ?: addr.locality?.takeIf { it.isNotBlank() }
                ?: addr.subAdminArea?.takeIf { it.isNotBlank() }
                ?: query
            val subtitle = listOfNotNull(
                addr.locality?.takeIf { !it.equals(title, true) },
                addr.adminArea,
                addr.countryName,
            ).joinToString(", ").ifBlank {
                String.format(Locale.US, "%.5f, %.5f", lat, lng)
            }
            CommuteStop(
                name = title,
                subtitle = subtitle,
                latitude = lat,
                longitude = lng,
            )
        }
    }

    private fun reverseGeocodeName(latitude: Double, longitude: Double): Pair<String, String>? {
        // Try Nominatim reverse first for readable bus/town names
        runCatching {
            val url = "https://nominatim.openstreetmap.org/reverse".toHttpUrl().newBuilder()
                .addQueryParameter("lat", latitude.toString())
                .addQueryParameter("lon", longitude.toString())
                .addQueryParameter("format", "jsonv2")
                .build()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "JH-Music-Android/${BuildConfig.VERSION_NAME} (CommuteStopAlarm)")
                .header("Accept", "application/json")
                .build()
            okHttpClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    val obj = JSONObject(resp.body?.string().orEmpty())
                    val name = obj.optString("name").trim()
                    val display = obj.optString("display_name").trim()
                    val parts = display.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    val title = name.ifBlank { parts.firstOrNull().orEmpty() }
                    val sub = parts.drop(1).take(3).joinToString(", ")
                    if (title.isNotBlank()) return title to sub.ifBlank { display }
                }
            }
        }

        // Fallback to Android Geocoder
        @Suppress("DEPRECATION")
        return runCatching {
            if (!Geocoder.isPresent()) return null
            val addr = Geocoder(context, Locale.getDefault())
                .getFromLocation(latitude, longitude, 1)
                ?.firstOrNull() ?: return null
            val title = addr.featureName?.takeIf { it.isNotBlank() }
                ?: addr.locality?.takeIf { it.isNotBlank() }
                ?: addr.subAdminArea?.takeIf { it.isNotBlank() }
                ?: "Current Location"
            val subtitle = listOfNotNull(addr.locality, addr.adminArea, addr.countryName)
                .distinct()
                .joinToString(", ")
            title to subtitle
        }.getOrNull()
    }

    private fun parseCoordinatesFromText(text: String): Pair<Double, Double>? {
        val patterns = listOf(
            Regex("""@(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)"""),
            Regex("""[?&](?:q|ll|destination)=(-?\d{1,2}\.\d+),(-?\d{1,3}\.\d+)"""),
            Regex("""^\s*(-?\d{1,2}\.\d+)\s*,\s*(-?\d{1,3}\.\d+)\s*$"""),
        )
        for (regex in patterns) {
            val match = regex.find(text) ?: continue
            val lat = match.groupValues[1].toDoubleOrNull() ?: continue
            val lng = match.groupValues[2].toDoubleOrNull() ?: continue
            if (lat in -90.0..90.0 && lng in -180.0..180.0) {
                return lat to lng
            }
        }
        return null
    }
}
