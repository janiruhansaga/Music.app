package com.example.commute

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.preferences.AppPreferencesRepository
import com.example.player.PlaybackController
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private const val COMMUTE_TAG = "CommuteAlarm"

/**
 * Application-scoped manager for the Bus/Train Destination Stop Alarm.
 * Tracks live GPS distance to the user's chosen destination stop, updates the ongoing
 * foreground notification, and when within the trigger radius (default 100 m):
 *   1. Pauses music playback immediately via [PlaybackController.pausePlayback]
 *   2. Announces approaching stop via [CommuteVoiceAnnouncer] (TTS + vibration)
 *   3. Raises high-priority arrival alert + in-app arrival dialog
 */
@Singleton
class CommuteAlarmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playbackController: PlaybackController,
    private val placeSearchClient: PlaceSearchClient,
    private val voiceAnnouncer: CommuteVoiceAnnouncer,
    private val preferencesRepository: AppPreferencesRepository,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val json = Json { ignoreUnknownKeys = true }

    private val fusedClient: FusedLocationProviderClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }
    private val systemLocationManager: LocationManager? by lazy {
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    }

    private val _state = MutableStateFlow(CommuteAlarmState())
    val state: StateFlow<CommuteAlarmState> = _state.asStateFlow()

    private val _openSheetFromShareEvent = MutableStateFlow(0L)
    val openSheetFromShareEvent: StateFlow<Long> = _openSheetFromShareEvent.asStateFlow()

    private var searchJob: Job? = null
    private var locationCallback: LocationCallback? = null
    private var fallbackLocationListener: LocationListener? = null
    private var lastNotificationUpdateMs: Long = 0L

    init {
        loadSavedPreferences()
    }

    private fun loadSavedPreferences() {
        scope.launch {
            runCatching {
                val prefs = preferencesRepository.preferences.first()
                val recent = if (prefs.recentCommuteStopsJson.isNotBlank()) {
                    json.decodeFromString<List<CommuteStop>>(prefs.recentCommuteStopsJson)
                } else {
                    emptyList()
                }
                val lang = VoiceAlertLanguage.entries.find { it.name == prefs.commuteVoiceLanguage }
                    ?: VoiceAlertLanguage.BOTH
                _state.update {
                    it.copy(
                        recentStops = recent,
                        voiceLanguage = lang,
                    )
                }
            }
        }
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun onSearchQueryChanged(query: String) {
        _state.update { it.copy(searchQuery = query, searchError = null) }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _state.update { it.copy(searchResults = emptyList(), isSearching = false) }
            return
        }
        searchJob = scope.launch {
            delay(380L)
            performPlaceSearch(trimmed)
        }
    }

    fun submitSearchImmediately() {
        searchJob?.cancel()
        val trimmed = _state.value.searchQuery.trim()
        if (trimmed.length < 2) return
        searchJob = scope.launch {
            performPlaceSearch(trimmed)
        }
    }

    private suspend fun performPlaceSearch(query: String) {
        _state.update { it.copy(isSearching = true, searchError = null) }
        runCatching { placeSearchClient.searchPlaces(query) }
            .onSuccess { results ->
                _state.update {
                    it.copy(
                        searchResults = results,
                        isSearching = false,
                        searchError = if (results.isEmpty()) {
                            "No stops found for \"$query\". Try adding city name or paste a Google Maps link."
                        } else {
                            null
                        },
                    )
                }
            }
            .onFailure { err ->
                _state.update {
                    it.copy(
                        isSearching = false,
                        searchError = err.message ?: "Unable to search locations right now.",
                    )
                }
            }
    }

    fun selectStop(stop: CommuteStop) {
        _state.update {
            it.copy(
                targetStop = stop,
                searchQuery = stop.name,
                searchResults = emptyList(),
                searchError = null,
                statusMessage = null,
            )
        }
    }

    fun setTriggerRadiusMeters(meters: Int) {
        val clamped = meters.coerceIn(50, 2000)
        _state.update { it.copy(triggerRadiusMeters = clamped) }
        if (_state.value.isActive && !_state.value.hasArrived) {
            pushTrackingNotification(force = true)
        }
    }

    fun setVoiceLanguage(language: VoiceAlertLanguage) {
        _state.update { it.copy(voiceLanguage = language) }
        scope.launch {
            preferencesRepository.setCommuteVoiceLanguage(language.name)
        }
    }

    fun testVoiceAlert() {
        val current = _state.value
        voiceAnnouncer.testVoice(
            stopName = current.targetStop?.name ?: "Colombo Fort",
            radiusMeters = current.triggerRadiusMeters,
            language = current.voiceLanguage,
        )
    }

    @SuppressLint("MissingPermission")
    fun pinCurrentLocationAsStop() {
        if (!hasLocationPermission()) {
            _state.update { it.copy(searchError = "Location permission is required to pin your current stop.") }
            return
        }
        scope.launch {
            _state.update { it.copy(isPinningCurrentLocation = true, searchError = null) }
            val location = fetchSingleBestLocation()
            if (location == null) {
                _state.update {
                    it.copy(
                        isPinningCurrentLocation = false,
                        searchError = "GPS signal not found yet. Turn on Location/GPS and try again.",
                    )
                }
                return@launch
            }
            val stop = placeSearchClient.reverseGeocodeStop(location.latitude, location.longitude)
            _state.update {
                it.copy(
                    targetStop = stop,
                    searchQuery = stop.name,
                    searchResults = emptyList(),
                    isPinningCurrentLocation = false,
                    currentLatitude = location.latitude,
                    currentLongitude = location.longitude,
                )
            }
        }
    }

    suspend fun reverseGeocodeCoordinates(latitude: Double, longitude: Double): CommuteStop {
        return placeSearchClient.reverseGeocodeStop(latitude, longitude)
    }

    suspend fun searchPlacesDirect(query: String): List<CommuteStop> {
        return placeSearchClient.searchPlaces(query)
    }

    suspend fun fetchCurrentCoordinates(): Pair<Double, Double>? {
        val loc = fetchSingleBestLocation() ?: return null
        _state.update {
            it.copy(
                currentLatitude = loc.latitude,
                currentLongitude = loc.longitude,
            )
        }
        return loc.latitude to loc.longitude
    }

    fun consumeOpenSheetFromShareEvent() {
        _openSheetFromShareEvent.value = 0L
    }

    /**
     * Handles a location shared directly from the official Google Maps app via Android Share sheet
     * (e.g. `https://maps.app.goo.gl/...` or `geo:lat,lng`), resolves coordinates & stop name,
     * pre-selects the stop, and requests opening the Stop Alarm bottom sheet.
     */
    fun handleIncomingGoogleMapsShare(sharedText: String) {
        val trimmed = sharedText.trim()
        if (trimmed.isBlank()) return
        _openSheetFromShareEvent.value = System.currentTimeMillis()
        scope.launch {
            _state.update {
                it.copy(
                    isSearching = true,
                    searchError = null,
                    searchQuery = trimmed.lineSequence().firstOrNull().orEmpty().take(80),
                )
            }
            val resolved = runCatching { placeSearchClient.resolveSharedMapsText(trimmed) }.getOrNull()
            if (resolved != null) {
                _state.update {
                    it.copy(
                        targetStop = resolved,
                        searchQuery = resolved.name,
                        searchResults = emptyList(),
                        isSearching = false,
                        searchError = null,
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        isSearching = false,
                        searchError = "Could not read coordinates from that Google Maps link. Try picking directly on the map!",
                    )
                }
            }
        }
    }

    fun startAlarm(stop: CommuteStop? = _state.value.targetStop): Boolean {
        val target = stop ?: return false
        if (!hasLocationPermission()) {
            _state.update { it.copy(statusMessage = "Location permission required to start Stop Alarm.") }
            return false
        }

        stopLocationUpdatesOnly()
        voiceAnnouncer.stopSpeaking()

        _state.update {
            it.copy(
                isActive = true,
                hasArrived = false,
                targetStop = target,
                currentDistanceMeters = null,
                initialDistanceMeters = null,
                gpsAccuracyMeters = null,
                speedMetersPerSecond = null,
                statusMessage = "Acquiring GPS lock…",
            )
        }

        saveRecentStop(target)
        startForegroundTrackingService(target)
        beginLocationTracking()
        return true
    }

    fun stopAlarm() {
        stopLocationUpdatesOnly()
        voiceAnnouncer.stopSpeaking()
        stopForegroundTrackingService()
        _state.update {
            it.copy(
                isActive = false,
                hasArrived = false,
                currentDistanceMeters = null,
                initialDistanceMeters = null,
                gpsAccuracyMeters = null,
                speedMetersPerSecond = null,
                statusMessage = null,
            )
        }
    }

    fun dismissArrival() {
        stopAlarm()
    }

    fun replayArrivalVoice() {
        val current = _state.value
        val stop = current.targetStop ?: return
        voiceAnnouncer.testVoice(
            stopName = stop.name,
            radiusMeters = current.triggerRadiusMeters,
            language = current.voiceLanguage,
        )
    }

    fun removeRecentStop(stop: CommuteStop) {
        val updated = _state.value.recentStops.filterNot {
            it.latitude == stop.latitude && it.longitude == stop.longitude
        }
        _state.update { it.copy(recentStops = updated) }
        scope.launch {
            preferencesRepository.setRecentCommuteStopsJson(json.encodeToString(updated))
        }
    }

    private fun saveRecentStop(stop: CommuteStop) {
        val existing = _state.value.recentStops.filterNot {
            it.name.equals(stop.name, ignoreCase = true) ||
                (kotlin.math.abs(it.latitude - stop.latitude) < 0.0005 &&
                    kotlin.math.abs(it.longitude - stop.longitude) < 0.0005)
        }
        val updated = (listOf(stop) + existing).take(6)
        _state.update { it.copy(recentStops = updated) }
        scope.launch {
            preferencesRepository.setRecentCommuteStopsJson(json.encodeToString(updated))
        }
    }

    @SuppressLint("MissingPermission")
    private fun beginLocationTracking() {
        if (!hasLocationPermission()) return

        // First seed with last known location if fresh enough for immediate distance feedback
        scope.launch {
            fetchSingleBestLocation()?.let { onLocationUpdated(it) }
        }

        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 3_000L)
            .setMinUpdateIntervalMillis(2_000L)
            .setWaitForAccurateLocation(false)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { onLocationUpdated(it) }
            }
        }
        locationCallback = callback

        try {
            fusedClient.requestLocationUpdates(request, callback, Looper.getMainLooper())
                .addOnFailureListener { err ->
                    Log.w(COMMUTE_TAG, "FusedLocation failed, falling back to LocationManager: ${err.message}")
                    startFallbackLocationManager()
                }
        } catch (e: Exception) {
            Log.w(COMMUTE_TAG, "FusedLocation exception, falling back to LocationManager: ${e.message}")
            startFallbackLocationManager()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFallbackLocationManager() {
        if (!hasLocationPermission()) return
        val manager = systemLocationManager ?: return
        val listener = LocationListener { location -> onLocationUpdated(location) }
        fallbackLocationListener = listener
        runCatching {
            if (manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 3_000L, 5f, listener, Looper.getMainLooper())
            }
        }
        runCatching {
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                manager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5_000L, 10f, listener, Looper.getMainLooper())
            }
        }
    }

    private fun stopLocationUpdatesOnly() {
        locationCallback?.let { cb ->
            runCatching { fusedClient.removeLocationUpdates(cb) }
        }
        locationCallback = null
        fallbackLocationListener?.let { listener ->
            runCatching { systemLocationManager?.removeUpdates(listener) }
        }
        fallbackLocationListener = null
    }

    private fun onLocationUpdated(location: Location) {
        val current = _state.value
        if (!current.isActive || current.hasArrived) return
        val target = current.targetStop ?: return

        val results = FloatArray(1)
        Location.distanceBetween(
            location.latitude,
            location.longitude,
            target.latitude,
            target.longitude,
            results,
        )
        val distanceMeters = results[0].coerceAtLeast(0f)
        val initialDistance = when {
            current.initialDistanceMeters == null -> distanceMeters.coerceAtLeast(current.triggerRadiusMeters.toFloat())
            distanceMeters > current.initialDistanceMeters -> distanceMeters
            else -> current.initialDistanceMeters
        }
        val speed = if (location.hasSpeed() && location.speed > 0f) location.speed else current.speedMetersPerSecond

        _state.update {
            it.copy(
                currentDistanceMeters = distanceMeters,
                initialDistanceMeters = initialDistance,
                gpsAccuracyMeters = if (location.hasAccuracy()) location.accuracy else null,
                speedMetersPerSecond = speed,
                currentLatitude = location.latitude,
                currentLongitude = location.longitude,
                statusMessage = null,
            )
        }

        if (distanceMeters <= current.triggerRadiusMeters.toFloat()) {
            triggerArrival(target, current.triggerRadiusMeters, current.voiceLanguage, distanceMeters)
        } else {
            pushTrackingNotification(force = false)
        }
    }

    private fun triggerArrival(
        target: CommuteStop,
        radiusMeters: Int,
        language: VoiceAlertLanguage,
        distanceMeters: Float,
    ) {
        stopLocationUpdatesOnly()

        // 1. Immediately pause music playback so commuter hears the voice alert clearly
        playbackController.pausePlayback()

        // 2. Mark state arrived so in-app banner/dialog opens immediately
        _state.update {
            it.copy(
                isActive = true,
                hasArrived = true,
                currentDistanceMeters = distanceMeters,
                statusMessage = "Arriving at ${target.name}!",
            )
        }

        // 3. Speak voice announcement (Sinhala / English) + gentle vibration
        voiceAnnouncer.announceArrival(
            stopName = target.name,
            radiusMeters = radiusMeters,
            language = language,
        )

        // 4. Post high-priority arrival notification
        val arrivalIntent = Intent(context, CommuteAlarmService::class.java).apply {
            action = CommuteAlarmService.ACTION_SHOW_ARRIVED
            putExtra(CommuteAlarmService.EXTRA_STOP_NAME, target.name)
            putExtra(CommuteAlarmService.EXTRA_RADIUS_METERS, radiusMeters)
        }
        runCatching { ContextCompat.startForegroundService(context, arrivalIntent) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchSingleBestLocation(): Location? {
        if (!hasLocationPermission()) return null
        val fusedLast = runCatching { fusedClient.lastLocation.await() }.getOrNull()
        if (fusedLast != null) return fusedLast

        val manager = systemLocationManager ?: return null
        return runCatching {
            val gps = manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
            val net = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            when {
                gps != null && net != null -> if (gps.time >= net.time) gps else net
                gps != null -> gps
                else -> net
            }
        }.getOrNull()
    }

    private fun startForegroundTrackingService(target: CommuteStop) {
        val intent = Intent(context, CommuteAlarmService::class.java).apply {
            action = CommuteAlarmService.ACTION_START_TRACKING
            putExtra(CommuteAlarmService.EXTRA_STOP_NAME, target.name)
            putExtra(CommuteAlarmService.EXTRA_RADIUS_METERS, _state.value.triggerRadiusMeters)
        }
        runCatching { ContextCompat.startForegroundService(context, intent) }
            .onFailure { Log.w(COMMUTE_TAG, "Unable to start CommuteAlarmService: ${it.message}") }
    }

    private fun pushTrackingNotification(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotificationUpdateMs < 4_000L) return
        lastNotificationUpdateMs = now

        val current = _state.value
        val target = current.targetStop ?: return
        val distText = current.currentDistanceMeters?.let { formatCommuteDistance(it) } ?: "Locating…"
        val intent = Intent(context, CommuteAlarmService::class.java).apply {
            action = CommuteAlarmService.ACTION_UPDATE_TRACKING
            putExtra(CommuteAlarmService.EXTRA_STOP_NAME, target.name)
            putExtra(CommuteAlarmService.EXTRA_DISTANCE_TEXT, distText)
            putExtra(CommuteAlarmService.EXTRA_RADIUS_METERS, current.triggerRadiusMeters)
        }
        runCatching { context.startService(intent) }
    }

    private fun stopForegroundTrackingService() {
        runCatching {
            context.stopService(Intent(context, CommuteAlarmService::class.java))
        }
    }
}
