package com.example.ui.components

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Remove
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.commute.CommuteStop
import com.example.commute.formatCommuteDistance
import com.example.ui.theme.EmeraldSuccess
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh

private const val DEFAULT_COLOMBO_LAT = 6.9271
private const val DEFAULT_COLOMBO_LNG = 79.8612
private const val MIN_ZOOM = 5.0
private const val MAX_ZOOM = 19.0

/**
 * Shared native slippy-tile loader & LRU memory cache.
 * Loads crisp retina Google Maps road/hybrid tiles directly via OkHttp with automatic
 * OpenStreetMap / Esri fallback — zero WebView, zero external JS CDN, zero black screen.
 */
private object NativeMapTileCache {
    private val cache = LruCache<String, ImageBitmap>(140)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    private val client: OkHttpClient by lazy {
        com.example.security.SecureNetworkConfig.applyHardening(
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true),
        ).build()
    }

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun isInFlight(key: String): Boolean = inFlight.contains(key)

    suspend fun fetchTile(
        z: Int,
        x: Int,
        y: Int,
        satellite: Boolean,
    ): ImageBitmap? {
        val key = tileKey(z, x, y, satellite)
        cache.get(key)?.let { return it }
        if (!inFlight.add(key)) return null

        return try {
            withContext(Dispatchers.IO) {
                val shard = ((x + y) and 3).coerceIn(0, 3)
                val urls = if (satellite) {
                    listOf(
                        "https://mt$shard.google.com/vt/lyrs=y&hl=en&scale=2&x=$x&y=$y&z=$z",
                        "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x",
                    )
                } else {
                    listOf(
                        "https://mt$shard.google.com/vt/lyrs=m&hl=en&scale=2&x=$x&y=$y&z=$z",
                        "https://tile.openstreetmap.org/$z/$x/$y.png",
                    )
                }

                var decoded: ImageBitmap? = null
                for (url in urls) {
                    val bitmap = runCatching {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "JHMusic/1.5 (Android; CommuteStopAlarm)")
                            .header("Accept", "image/png,image/jpeg,image/webp,*/*")
                            .build()
                        client.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use null
                            val bytes = resp.body?.bytes() ?: return@use null
                            if (bytes.isEmpty()) return@use null
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }.getOrNull()
                    if (bitmap != null) {
                        decoded = bitmap
                        break
                    }
                }
                if (decoded != null) {
                    cache.put(key, decoded)
                }
                decoded
            }
        } finally {
            inFlight.remove(key)
        }
    }

    fun tileKey(z: Int, x: Int, y: Int, satellite: Boolean): String {
        val mode = if (satellite) "sat" else "road"
        return "$mode:$z:$x:$y"
    }
}

private fun latLngToWorldPixel(
    lat: Double,
    lng: Double,
    zoom: Double,
    tileSizePx: Double,
): Pair<Double, Double> {
    val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
    val scale = tileSizePx * 2.0.pow(zoom)
    val x = (lng + 180.0) / 360.0 * scale
    val sinLat = sin(Math.toRadians(clampedLat))
    val y = (0.5 - ln((1.0 + sinLat) / (1.0 - sinLat)) / (4.0 * PI)) * scale
    return x to y
}

private fun worldPixelToLatLng(
    px: Double,
    py: Double,
    zoom: Double,
    tileSizePx: Double,
): Pair<Double, Double> {
    val scale = tileSizePx * 2.0.pow(zoom)
    val wrappedPx = ((px % scale) + scale) % scale
    val clampedPy = py.coerceIn(0.0, scale)
    val lng = (wrappedPx / scale) * 360.0 - 180.0
    val n = PI - 2.0 * PI * clampedPy / scale
    val lat = Math.toDegrees(atan(sinh(n))).coerceIn(-85.05112878, 85.05112878)
    return lat to lng
}

/**
 * Full-screen native interactive Google Maps location picker for the Commute Stop Alarm.
 * Renders crisp retina Google Road & Hybrid Satellite map tiles directly in Jetpack Compose Canvas
 * (with automatic OSM / Esri fallback), supporting drag-to-pan, pinch-to-zoom, tap-to-center,
 * live geofence radius visualization, place search, and GPS snap.
 */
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
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val startLat = initialStop?.latitude ?: currentUserLat ?: DEFAULT_COLOMBO_LAT
    val startLng = initialStop?.longitude ?: currentUserLng ?: DEFAULT_COLOMBO_LNG

    var pickedLat by remember { mutableDoubleStateOf(startLat) }
    var pickedLng by remember { mutableDoubleStateOf(startLng) }
    var zoomLevel by remember { mutableDoubleStateOf(16.0) }
    var userGpsLat by remember { mutableStateOf(currentUserLat) }
    var userGpsLng by remember { mutableStateOf(currentUserLng) }
    var isDraggingMap by remember { mutableStateOf(false) }
    var isSatelliteMode by remember { mutableStateOf(false) }
    var isResolvingPlace by remember { mutableStateOf(false) }
    var isLocatingUser by remember { mutableStateOf(false) }
    var mapCanvasSize by remember { mutableStateOf(IntSize.Zero) }
    var tileRevision by remember { mutableIntStateOf(0) }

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

    var geocodeJob by remember { mutableStateOf<Job?>(null) }
    var dragSettleJob by remember { mutableStateOf<Job?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val tileDisplaySizePx = remember(density) { with(density) { 256.dp.toPx() }.toDouble() }

    fun scheduleReverseGeocode(lat: Double, lng: Double) {
        geocodeJob?.cancel()
        geocodeJob = scope.launch {
            isResolvingPlace = true
            delay(320L)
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

    // Auto-center to live GPS on open if no stop was previously selected
    LaunchedEffect(Unit) {
        if (initialStop == null) {
            val gps = runCatching { onRequestCurrentCoordinates() }.getOrNull()
            if (gps != null) {
                userGpsLat = gps.first
                userGpsLng = gps.second
                pickedLat = gps.first
                pickedLng = gps.second
                zoomLevel = 16.0
                scheduleReverseGeocode(gps.first, gps.second)
            } else {
                scheduleReverseGeocode(startLat, startLng)
            }
        }
    }

    // Fetch all visible slippy tiles asynchronously whenever viewport, zoom, or layer changes
    val intZoom = zoomLevel.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
    LaunchedEffect(pickedLat, pickedLng, intZoom, isSatelliteMode, mapCanvasSize) {
        if (mapCanvasSize.width <= 0 || mapCanvasSize.height <= 0) return@LaunchedEffect
        val tileCount = 1 shl intZoom
        val scaleFactor = 2.0.pow(zoomLevel - intZoom)
        val drawnTilePx = tileDisplaySizePx * scaleFactor
        val (centerWorldX, centerWorldY) = latLngToWorldPixel(pickedLat, pickedLng, intZoom.toDouble(), tileDisplaySizePx)
        val centerTileX = centerWorldX / tileDisplaySizePx
        val centerTileY = centerWorldY / tileDisplaySizePx

        val halfTilesX = ceil(mapCanvasSize.width / (2.0 * drawnTilePx)).toInt() + 1
        val halfTilesY = ceil(mapCanvasSize.height / (2.0 * drawnTilePx)).toInt() + 1

        val minTx = floor(centerTileX).toInt() - halfTilesX
        val maxTx = floor(centerTileX).toInt() + halfTilesX
        val minTy = (floor(centerTileY).toInt() - halfTilesY).coerceAtLeast(0)
        val maxTy = (floor(centerTileY).toInt() + halfTilesY).coerceAtMost(tileCount - 1)

        for (ty in minTy..maxTy) {
            for (txRaw in minTx..maxTx) {
                val tx = ((txRaw % tileCount) + tileCount) % tileCount
                val key = NativeMapTileCache.tileKey(intZoom, tx, ty, isSatelliteMode)
                if (NativeMapTileCache.get(key) == null && !NativeMapTileCache.isInFlight(key)) {
                    launch {
                        val loaded = NativeMapTileCache.fetchTile(intZoom, tx, ty, isSatelliteMode)
                        if (loaded != null) {
                            tileRevision++
                        }
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            geocodeJob?.cancel()
            dragSettleJob?.cancel()
            searchJob?.cancel()
        }
    }

    val pinLiftDp by animateDpAsState(
        targetValue = if (isDraggingMap) (-12).dp else 0.dp,
        label = "map_pin_lift",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1B2430))
            .testTag("commute_map_picker_overlay"),
    ) {
        // 1. Native Interactive Slippy-Tile Map Canvas (Zero WebView!)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
                .onSizeChanged { mapCanvasSize = it }
                .pointerInput(tileDisplaySizePx) {
                    detectTransformGestures { _, pan, zoomChange, _ ->
                        val newZoom = (zoomLevel + ln(zoomChange.toDouble().coerceIn(0.5, 2.0)) / ln(2.0))
                            .coerceIn(MIN_ZOOM, MAX_ZOOM)
                        val (cx, cy) = latLngToWorldPixel(pickedLat, pickedLng, newZoom, tileDisplaySizePx)
                        val (newLat, newLng) = worldPixelToLatLng(
                            px = cx - pan.x.toDouble(),
                            py = cy - pan.y.toDouble(),
                            zoom = newZoom,
                            tileSizePx = tileDisplaySizePx,
                        )
                        zoomLevel = newZoom
                        pickedLat = newLat
                        pickedLng = newLng
                        isDraggingMap = true

                        dragSettleJob?.cancel()
                        dragSettleJob = scope.launch {
                            delay(240L)
                            isDraggingMap = false
                            scheduleReverseGeocode(pickedLat, pickedLng)
                        }
                    }
                }
                .pointerInput(tileDisplaySizePx) {
                    detectTapGestures(
                        onTap = { tapOffset ->
                            if (mapCanvasSize.width <= 0 || mapCanvasSize.height <= 0) return@detectTapGestures
                            val dx = tapOffset.x - mapCanvasSize.width / 2f
                            val dy = tapOffset.y - mapCanvasSize.height / 2f
                            val (cx, cy) = latLngToWorldPixel(pickedLat, pickedLng, zoomLevel, tileDisplaySizePx)
                            val (newLat, newLng) = worldPixelToLatLng(
                                px = cx + dx.toDouble(),
                                py = cy + dy.toDouble(),
                                zoom = zoomLevel,
                                tileSizePx = tileDisplaySizePx,
                            )
                            pickedLat = newLat
                            pickedLng = newLng
                            isDraggingMap = false
                            scheduleReverseGeocode(newLat, newLng)
                        },
                        onDoubleTap = { tapOffset ->
                            if (mapCanvasSize.width <= 0 || mapCanvasSize.height <= 0) return@detectTapGestures
                            val dx = tapOffset.x - mapCanvasSize.width / 2f
                            val dy = tapOffset.y - mapCanvasSize.height / 2f
                            val (cx, cy) = latLngToWorldPixel(pickedLat, pickedLng, zoomLevel, tileDisplaySizePx)
                            val (targetLat, targetLng) = worldPixelToLatLng(
                                px = cx + dx.toDouble(),
                                py = cy + dy.toDouble(),
                                zoom = zoomLevel,
                                tileSizePx = tileDisplaySizePx,
                            )
                            zoomLevel = (zoomLevel + 1.0).coerceAtMost(MAX_ZOOM)
                            pickedLat = targetLat
                            pickedLng = targetLng
                            scheduleReverseGeocode(targetLat, targetLng)
                        },
                    )
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Read tileRevision so Compose redraws immediately as tiles finish downloading
                val revisionTick = tileRevision
                if (revisionTick < 0) return@Canvas

                val z = zoomLevel.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
                val tileCount = 1 shl z
                val scaleFactor = 2.0.pow(zoomLevel - z)
                val drawnTilePx = tileDisplaySizePx * scaleFactor

                val (centerWorldX, centerWorldY) = latLngToWorldPixel(pickedLat, pickedLng, z.toDouble(), tileDisplaySizePx)
                val centerTileX = centerWorldX / tileDisplaySizePx
                val centerTileY = centerWorldY / tileDisplaySizePx

                val halfTilesX = ceil(size.width / (2.0 * drawnTilePx)).toInt() + 1
                val halfTilesY = ceil(size.height / (2.0 * drawnTilePx)).toInt() + 1

                val minTx = floor(centerTileX).toInt() - halfTilesX
                val maxTx = floor(centerTileX).toInt() + halfTilesX
                val minTy = (floor(centerTileY).toInt() - halfTilesY).coerceAtLeast(0)
                val maxTy = (floor(centerTileY).toInt() + halfTilesY).coerceAtMost(tileCount - 1)

                val halfW = size.width / 2.0
                val halfH = size.height / 2.0

                for (ty in minTy..maxTy) {
                    for (txRaw in minTx..maxTx) {
                        val tx = ((txRaw % tileCount) + tileCount) % tileCount
                        val left = (halfW + (txRaw - centerTileX) * drawnTilePx).roundToInt()
                        val top = (halfH + (ty - centerTileY) * drawnTilePx).roundToInt()
                        val tileDim = ceil(drawnTilePx).toInt() + 1

                        val key = NativeMapTileCache.tileKey(z, tx, ty, isSatelliteMode)
                        val bitmap = NativeMapTileCache.get(key)
                        if (bitmap != null) {
                            drawImage(
                                image = bitmap,
                                dstOffset = IntOffset(left, top),
                                dstSize = IntSize(tileDim, tileDim),
                            )
                        } else {
                            // Subtle map grid placeholder while tile streams in
                            drawRect(
                                color = if (isSatelliteMode) Color(0xFF1A2530) else Color(0xFF232E3D),
                                topLeft = Offset(left.toFloat(), top.toFloat()),
                                size = androidx.compose.ui.geometry.Size(tileDim.toFloat(), tileDim.toFloat()),
                            )
                            drawRect(
                                color = Color.White.copy(alpha = 0.05f),
                                topLeft = Offset(left.toFloat(), top.toFloat()),
                                size = androidx.compose.ui.geometry.Size(tileDim.toFloat(), tileDim.toFloat()),
                                style = Stroke(width = 1f),
                            )
                        }
                    }
                }

                // Geofence radius circle around the center pin (exact Mercator meter scale)
                val metersPerTilePx = (156543.03392 * cos(Math.toRadians(pickedLat)) / 2.0.pow(zoomLevel)) * (256.0 / tileDisplaySizePx)
                val radiusPx = (triggerRadiusMeters / metersPerTilePx.coerceAtLeast(0.01)).toFloat()
                    .coerceIn(18f, size.minDimension * 0.9f)
                val centerOffset = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    color = EmeraldSuccess.copy(alpha = 0.16f),
                    radius = radiusPx,
                    center = centerOffset,
                )
                drawCircle(
                    color = EmeraldSuccess.copy(alpha = 0.85f),
                    radius = radiusPx,
                    center = centerOffset,
                    style = Stroke(width = 5f),
                )

                // User's live blue GPS dot
                val uLat = userGpsLat
                val uLng = userGpsLng
                if (uLat != null && uLng != null) {
                    val (ux, uy) = latLngToWorldPixel(uLat, uLng, zoomLevel, tileDisplaySizePx)
                    val (pxCenter, pyCenter) = latLngToWorldPixel(pickedLat, pickedLng, zoomLevel, tileDisplaySizePx)
                    val dotX = (size.width / 2.0 + (ux - pxCenter)).toFloat()
                    val dotY = (size.height / 2.0 + (uy - pyCenter)).toFloat()
                    if (dotX in -40f..(size.width + 40f) && dotY in -40f..(size.height + 40f)) {
                        drawCircle(
                            color = Color(0xFF4285F4).copy(alpha = 0.24f),
                            radius = 30f,
                            center = Offset(dotX, dotY),
                        )
                        drawCircle(
                            color = Color.White,
                            radius = 16f,
                            center = Offset(dotX, dotY),
                        )
                        drawCircle(
                            color = Color(0xFF4285F4),
                            radius = 11f,
                            center = Offset(dotX, dotY),
                        )
                    }
                }
            }
        }

        // 2. Fixed Center Drop-Pin (Uber / Google Maps style)
        Box(
            modifier = Modifier.align(Alignment.Center),
            contentAlignment = Alignment.BottomCenter,
        ) {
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
                                        zoomLevel = 16.0
                                        resolvedStop = place
                                        isResolvingPlace = false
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

        // 4. Right-Side Floating Map Controls (Zoom +/-, Road/Satellite, My Location, Open Google Maps)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            // Zoom In
            Surface(
                onClick = { zoomLevel = (zoomLevel + 1.0).coerceAtMost(MAX_ZOOM) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_picker_zoom_in_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Zoom in",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Zoom Out
            Surface(
                onClick = { zoomLevel = (zoomLevel - 1.0).coerceAtLeast(MIN_ZOOM) },
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("map_picker_zoom_out_button"),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = "Zoom out",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Road / Satellite Layer Toggle
            Surface(
                onClick = { isSatelliteMode = !isSatelliteMode },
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
                                userGpsLat = gps.first
                                userGpsLng = gps.second
                                pickedLat = gps.first
                                pickedLng = gps.second
                                zoomLevel = 16.0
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

            // Open this point in the official Google Maps app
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
                    text = "Tip: Drag or pinch-zoom the map, or tap any bus halt/station. You can also Share any location directly from Google Maps app to JH Music.",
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
