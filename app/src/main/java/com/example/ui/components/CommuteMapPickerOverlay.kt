package com.example.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.commute.CommuteStop
import com.example.commute.formatCommuteDistance
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private const val DEFAULT_COLOMBO_LAT = 6.9271
private const val DEFAULT_COLOMBO_LNG = 79.8612

/**
 * Full-screen interactive Google Maps location picker for the Commute Stop Alarm.
 * Users can pan/zoom, tap anywhere, search any town/bus stop, toggle Road/Satellite layers,
 * jump to current GPS location, preview the exact alert radius geofence, and confirm the stop.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun CommuteMapPickerOverlay(
    initialStop: CommuteStop?,
    currentUserLat: Double?,
    currentUserLng: Double?,
    triggerRadiusMeters: Int,
    onReverseGeocode: suspend (Double, Double) -> CommuteStop,
    onSearchPlaces: suspend (String) -> List<CommuteStop>,
    onRequestCurrentCoordinates: suspend () -> Pair<Double, Double>?,
    onConfirmStop: (CommuteStop) -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val startLat = initialStop?.latitude ?: currentUserLat ?: DEFAULT_COLOMBO_LAT
    val startLng = initialStop?.longitude ?: currentUserLng ?: DEFAULT_COLOMBO_LNG

    var pickedLat by remember { mutableDoubleStateOf(startLat) }
    var pickedLng by remember { mutableDoubleStateOf(startLng) }
    var isDraggingMap by remember { mutableStateOf(false) }
    var isSatelliteMode by remember { mutableStateOf(false) }
    var isResolvingPlace by remember { mutableStateOf(false) }
    var isLocatingUser by remember { mutableStateOf(false) }
    var resolvedStop by remember {
        mutableStateOf(
            initialStop ?: CommuteStop(
                name = "Pinned Stop",
                subtitle = String.format(Locale.US, "%.5f, %.5f", startLat, startLng),
                latitude = startLat,
                longitude = startLng,
            ),
        )
    }

    var mapSearchQuery by remember { mutableStateOf("") }
    var mapSearchResults by remember { mutableStateOf<List<CommuteStop>>(emptyList()) }
    var isSearchingMap by remember { mutableStateOf(false) }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var geocodeJob by remember { mutableStateOf<Job?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun scheduleReverseGeocode(lat: Double, lng: Double) {
        geocodeJob?.cancel()
        geocodeJob = scope.launch {
            isResolvingPlace = true
            delay(360L)
            val resolved = runCatching { onReverseGeocode(lat, lng) }.getOrElse {
                CommuteStop(
                    name = "Pinned Stop",
                    subtitle = String.format(Locale.US, "%.5f, %.5f", lat, lng),
                    latitude = lat,
                    longitude = lng,
                )
            }
            resolvedStop = resolved
            isResolvingPlace = false
        }
    }

    // Auto-center to user's live GPS once on open if no stop was previously picked
    LaunchedEffect(Unit) {
        if (initialStop == null) {
            val gps = runCatching { onRequestCurrentCoordinates() }.getOrNull()
            if (gps != null) {
                pickedLat = gps.first
                pickedLng = gps.second
                webViewRef?.evaluateJavascript(
                    "window.flyToPoint && window.flyToPoint(${gps.first}, ${gps.second}, 16, true);",
                    null,
                )
                scheduleReverseGeocode(gps.first, gps.second)
            } else {
                scheduleReverseGeocode(startLat, startLng)
            }
        }
    }

    // Keep radius geofence synced on map
    LaunchedEffect(triggerRadiusMeters) {
        webViewRef?.evaluateJavascript(
            "window.setAlertRadius && window.setAlertRadius($triggerRadiusMeters);",
            null,
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            geocodeJob?.cancel()
            searchJob?.cancel()
            webViewRef?.destroy()
            webViewRef = null
        }
    }

    val pinLiftDp by animateDpAsState(
        targetValue = if (isDraggingMap) (-12).dp else 0.dp,
        label = "map_pin_lift",
    )

    val bridge = remember {
        object {
            @JavascriptInterface
            fun onMapMoveStart() {
                scope.launch {
                    isDraggingMap = true
                }
            }

            @JavascriptInterface
            fun onMapMoveEnd(lat: Double, lng: Double) {
                scope.launch {
                    isDraggingMap = false
                    pickedLat = lat
                    pickedLng = lng
                    scheduleReverseGeocode(lat, lng)
                }
            }
        }
    }

    val mapHtml = remember(startLat, startLng, triggerRadiusMeters) {
        buildGoogleMapPickerHtml(
            initLat = startLat,
            initLng = startLng,
            radiusMeters = triggerRadiusMeters,
            userLat = currentUserLat,
            userLng = currentUserLng,
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E131B))
            .testTag("commute_map_picker_overlay"),
    ) {
        // 1. Full-screen Interactive Google Maps WebView
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    webViewClient = WebViewClient()
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(bridge, "AndroidMapBridge")
                    loadDataWithBaseURL(
                        "https://maps.google.com/",
                        mapHtml,
                        "text/html",
                        "UTF-8",
                        null,
                    )
                    webViewRef = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 2. Fixed Center Drop-Pin (Uber / Google Maps style)
        Box(
            modifier = Modifier.align(Alignment.Center),
            contentAlignment = Alignment.BottomCenter,
        ) {
            // Ground shadow dot
            Box(
                modifier = Modifier
                    .size(if (isDraggingMap) 12.dp else 8.dp)
                    .background(Color.Black.copy(alpha = 0.42f), CircleShape),
            )
            Icon(
                imageVector = Icons.Rounded.LocationOn,
                contentDescription = "Selected stop pin",
                tint = Color(0xFFEA4335),
                modifier = Modifier
                    .offset(y = (-6).dp + pinLiftDp)
                    .size(48.dp),
            )
        }

        // 3. Top Floating Search Bar + Back Button
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .align(Alignment.TopCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                shadowElevation = 8.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("map_picker_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back),
                        )
                    }

                    OutlinedTextField(
                        value = mapSearchQuery,
                        onValueChange = { q ->
                            mapSearchQuery = q
                            searchJob?.cancel()
                            if (q.trim().length < 2) {
                                mapSearchResults = emptyList()
                                isSearchingMap = false
                            } else {
                                searchJob = scope.launch {
                                    isSearchingMap = true
                                    delay(350L)
                                    mapSearchResults = runCatching { onSearchPlaces(q.trim()) }
                                        .getOrDefault(emptyList())
                                    isSearchingMap = false
                                }
                            }
                        },
                        placeholder = {
                            Text(
                                text = "Search bus stand, station, town…",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                val q = mapSearchQuery.trim()
                                if (q.length >= 2) {
                                    searchJob?.cancel()
                                    searchJob = scope.launch {
                                        isSearchingMap = true
                                        mapSearchResults = runCatching { onSearchPlaces(q) }
                                            .getOrDefault(emptyList())
                                        isSearchingMap = false
                                    }
                                }
                            },
                        ),
                        trailingIcon = {
                            when {
                                isSearchingMap -> CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                                mapSearchQuery.isNotEmpty() -> IconButton(
                                    onClick = {
                                        mapSearchQuery = ""
                                        mapSearchResults = emptyList()
                                    },
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear")
                                }
                                else -> Icon(
                                    Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("map_picker_search_input"),
                    )
                }
            }

            // Live search dropdown over the map
            AnimatedVisibility(visible = mapSearchResults.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        mapSearchResults.take(5).forEachIndexed { idx, place ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        keyboardController?.hide()
                                        mapSearchResults = emptyList()
                                        mapSearchQuery = place.name
                                        pickedLat = place.latitude
                                        pickedLng = place.longitude
                                        resolvedStop = place
                                        isResolvingPlace = false
                                        webViewRef?.evaluateJavascript(
                                            "window.flyToPoint && window.flyToPoint(${place.latitude}, ${place.longitude}, 16, false);",
                                            null,
                                        )
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = Color(0xFFEA4335),
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = place.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = place.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (idx < mapSearchResults.take(5).lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            }
                        }
                    }
                }
            }
        }

        // 4. Right-Side Floating Map Controls (Satellite toggle, My Location, Open Google Maps App)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            // Road / Satellite Layer Toggle
            Surface(
                onClick = {
                    isSatelliteMode = !isSatelliteMode
                    val mode = if (isSatelliteMode) "hybrid" else "road"
                    webViewRef?.evaluateJavascript("window.setMapLayer && window.setMapLayer('$mode');", null)
                },
                shape = CircleShape,
                color = if (isSatelliteMode) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f)
                },
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_picker_layer_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = "Switch Road or Satellite Map",
                        tint = if (isSatelliteMode) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }

            // Snap to My Current GPS Location
            Surface(
                onClick = {
                    if (!isLocatingUser) {
                        scope.launch {
                            isLocatingUser = true
                            val gps = runCatching { onRequestCurrentCoordinates() }.getOrNull()
                            isLocatingUser = false
                            if (gps != null) {
                                pickedLat = gps.first
                                pickedLng = gps.second
                                webViewRef?.evaluateJavascript(
                                    "window.flyToPoint && window.flyToPoint(${gps.first}, ${gps.second}, 16, true);",
                                    null,
                                )
                                scheduleReverseGeocode(gps.first, gps.second)
                            }
                        }
                    }
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_picker_my_location_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isLocatingUser) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = "Center on my location",
                            tint = Color(0xFF4285F4),
                        )
                    }
                }
            }

            // Open this point in the official Google Maps app (user can also Share back to JH Music)
            Surface(
                onClick = {
                    val geoUri = Uri.parse(
                        String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f", pickedLat, pickedLng, pickedLat, pickedLng),
                    )
                    val gmapsIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
                        setPackage("com.google.android.apps.maps")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    runCatching { context.startActivity(gmapsIntent) }
                        .onFailure {
                            val webUri = Uri.parse(
                                String.format(Locale.US, "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", pickedLat, pickedLng),
                            )
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, webUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_picker_open_google_maps_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInNew,
                        contentDescription = "Open in Google Maps app",
                        tint = EmeraldSuccess,
                    )
                }
            }
        }

        // 5. Bottom Pin Details & Confirm Card
        Surface(
            shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.97f),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .shadow(14.dp, RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFEA4335).copy(alpha = 0.16f),
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.LocationOn,
                                contentDescription = null,
                                tint = Color(0xFFEA4335),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isDraggingMap) {
                                "Move map or tap to position pin…"
                            } else if (isResolvingPlace) {
                                "Finding stop name…"
                            } else {
                                resolvedStop.name
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (isDraggingMap || isResolvingPlace) {
                                String.format(Locale.US, "%.5f, %.5f", pickedLat, pickedLng)
                            } else {
                                resolvedStop.subtitle
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = EmeraldSuccess.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = "${formatCommuteDistance(triggerRadiusMeters.toFloat())} zone",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldSuccess,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                Text(
                    text = "Tip: Drag map or tap any bus halt/station. You can also Share any location directly from Google Maps app to JH Music.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = {
                        val finalStop = resolvedStop.copy(
                            latitude = pickedLat,
                            longitude = pickedLng,
                        )
                        onConfirmStop(finalStop)
                    },
                    enabled = !isDraggingMap,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldSuccess,
                        contentColor = Color.Black,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("map_picker_confirm_button"),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.commute_confirm_map_stop),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

private fun buildGoogleMapPickerHtml(
    initLat: Double,
    initLng: Double,
    radiusMeters: Int,
    userLat: Double?,
    userLng: Double?,
): String {
    val userDotScript = if (userLat != null && userLng != null) {
        "window.setUserDot($userLat, $userLng);"
    } else {
        ""
    }
    return """
<!DOCTYPE html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
  <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
  <style>
    html, body, #map {
      margin: 0;
      padding: 0;
      width: 100%;
      height: 100%;
      background: #0E131B;
      overflow: hidden;
    }
    .leaflet-control-attribution {
      font-size: 9px !important;
      background: rgba(14, 19, 27, 0.65) !important;
      color: #cbd5e1 !important;
    }
    .leaflet-control-attribution a { color: #93c5fd !important; }
  </style>
</head>
<body>
  <div id="map"></div>
  <script>
    var map = L.map('map', {
      center: [$initLat, $initLng],
      zoom: 16,
      zoomControl: false,
      attributionControl: true
    });

    var googleRoad = L.tileLayer('https://mt{s}.google.com/vt/lyrs=m&x={x}&y={y}&z={z}', {
      maxZoom: 20,
      subdomains: ['0','1','2','3'],
      attribution: 'Google Maps'
    });

    var googleHybrid = L.tileLayer('https://mt{s}.google.com/vt/lyrs=y&x={x}&y={y}&z={z}', {
      maxZoom: 20,
      subdomains: ['0','1','2','3'],
      attribution: 'Google Maps Satellite'
    });

    var osmFallback = L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: 'OpenStreetMap'
    });

    var currentLayer = googleRoad.addTo(map);
    var tileErrorCount = 0;
    googleRoad.on('tileerror', function() {
      tileErrorCount++;
      if (tileErrorCount > 8 && currentLayer === googleRoad) {
        map.removeLayer(googleRoad);
        currentLayer = osmFallback.addTo(map);
      }
    });

    var alertRadius = $radiusMeters;
    var geofenceCircle = L.circle([$initLat, $initLng], {
      radius: alertRadius,
      color: '#10B981',
      weight: 2.5,
      fillColor: '#10B981',
      fillOpacity: 0.16
    }).addTo(map);

    var userDot = null;
    window.setUserDot = function(lat, lng) {
      if (userDot) {
        userDot.setLatLng([lat, lng]);
      } else {
        userDot = L.circleMarker([lat, lng], {
          radius: 7,
          color: '#FFFFFF',
          weight: 2.5,
          fillColor: '#4285F4',
          fillOpacity: 1
        }).addTo(map);
      }
    };

    $userDotScript

    map.on('movestart', function() {
      if (window.AndroidMapBridge) {
        window.AndroidMapBridge.onMapMoveStart();
      }
    });

    map.on('move', function() {
      geofenceCircle.setLatLng(map.getCenter());
    });

    map.on('moveend', function() {
      var c = map.getCenter();
      geofenceCircle.setLatLng(c);
      if (window.AndroidMapBridge) {
        window.AndroidMapBridge.onMapMoveEnd(c.lat, c.lng);
      }
    });

    // Tapping anywhere on the map smoothly centers the pin there
    map.on('click', function(e) {
      map.panTo(e.latlng, { animate: true, duration: 0.35 });
    });

    window.flyToPoint = function(lat, lng, zoom, markAsUser) {
      if (markAsUser) {
        window.setUserDot(lat, lng);
      }
      map.setView([lat, lng], zoom || 16, { animate: true });
      geofenceCircle.setLatLng([lat, lng]);
    };

    window.setAlertRadius = function(radiusM) {
      alertRadius = radiusM;
      geofenceCircle.setRadius(radiusM);
    };

    window.setMapLayer = function(mode) {
      if (currentLayer) map.removeLayer(currentLayer);
      currentLayer = (mode === 'hybrid') ? googleHybrid.addTo(map) : googleRoad.addTo(map);
    };
  </script>
</body>
</html>
    """.trimIndent()
}
