package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

const val FREE_MAP_MIN_ZOOM = 2.0f
const val FREE_MAP_MAX_ZOOM = 21.5f

/**
 * 7 Free, zero-API-key map tile styles:
 * - SATELLITE: Esri World Imagery + transparent Reference Labels hybrid overlay
 * - PURE_SATELLITE: Esri World Imagery without text labels
 * - STREET: OpenStreetMap standard cartography
 * - DARK: CartoDB Dark Matter night map
 * - LIGHT: CartoDB Positron minimal light map
 * - TERRAIN: Esri World Topographic map with contours & relief
 * - ROAD: Esri World Street Map
 */
enum class FreeMapLayer(
    val label: String,
    val primaryKey: String,
    val overlayKey: String? = null,
    val maxNativeZoom: Int = 19
) {
    SATELLITE("Satellite", "sat", "sat_labels", 17),
    PURE_SATELLITE("Earth", "sat", null, 17),
    STREET("Street", "osm", null, 19),
    DARK("Dark", "carto_dark", null, 19),
    LIGHT("Minimal", "carto_light", null, 19),
    TERRAIN("Terrain", "topo", null, 17),
    ROAD("Roads", "road", null, 17)
}

data class MapPinMarker(
    val id: String,
    val latitude: Double,
    val longitude: Double,
    val label: String,
    val accentColor: Color,
    val isLivePulsing: Boolean = false,
    val isSelfDot: Boolean = false
)

/**
 * High-performance in-memory LRU + disk cache for 256x256 Web Mercator slippy tiles
 * with a concurrency semaphore so tile loading never blocks UI frames or saturates memory.
 */
object FreeMapTileCache {
    private const val MAX_MEMORY_TILES = 240
    private val memoryCache = object : LruCache<String, ImageBitmap>(MAX_MEMORY_TILES) {}
    private val inFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val failedTiles = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val downloadSemaphore = Semaphore(permits = 6)

    fun getMemoryTile(key: String): ImageBitmap? = synchronized(memoryCache) {
        memoryCache.get(key)
    }

    fun buildTileUrl(layerKey: String, z: Int, x: Int, y: Int): String = when (layerKey) {
        "sat" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
        "sat_labels" -> "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/$z/$y/$x"
        "road" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
        "topo" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/$z/$y/$x"
        "carto_dark" -> {
            val sub = listOf("a", "b", "c", "d")[(x + y).and(3)]
            "https://$sub.basemaps.cartocdn.com/dark_all/$z/$x/$y.png"
        }
        "carto_light" -> {
            val sub = listOf("a", "b", "c", "d")[(x + y).and(3)]
            "https://$sub.basemaps.cartocdn.com/light_all/$z/$x/$y.png"
        }
        else -> "https://tile.openstreetmap.org/$z/$x/$y.png"
    }

    fun isFailedTile(layerKey: String, z: Int, x: Int, y: Int): Boolean =
        failedTiles.contains("${layerKey}_${z}_${x}_${y}")

    /**
     * Detects Esri's grey "Map data not yet available" HTTP-200 placeholder tile so we never
     * cache or render it and instead cleanly upscale the sharpest real ancestor tile.
     */
    private fun isEsriPlaceholderTile(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 64 || h < 64) return false
        val grid = 6
        var neutralCount = 0
        var bgGrayCount = 0
        var maxChroma = 0
        val totalSamples = grid * grid
        for (gy in 0 until grid) {
            val py = ((gy + 0.5) * h / grid).toInt().coerceIn(0, h - 1)
            for (gx in 0 until grid) {
                val px = ((gx + 0.5) * w / grid).toInt().coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(px, py)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                val chroma = maxOf(r, g, b) - minOf(r, g, b)
                if (chroma > maxChroma) maxChroma = chroma
                if (chroma <= 4) neutralCount++
                val luma = (r + g + b) / 3
                if (chroma <= 4 && luma in 188..222) bgGrayCount++
            }
        }
        return maxChroma <= 6 && neutralCount >= totalSamples - 1 && bgGrayCount >= (totalSamples * 3) / 4
    }

    suspend fun fetchTileIfNeeded(
        context: Context,
        layerKey: String,
        z: Int,
        x: Int,
        y: Int
    ): Boolean {
        val key = "${layerKey}_${z}_${x}_${y}"
        if (getMemoryTile(key) != null) return false
        if (failedTiles.contains(key)) return false
        if (!inFlight.add(key)) return false

        return try {
            downloadSemaphore.withPermit {
                withContext(Dispatchers.IO) {
                    val cacheDir = File(context.cacheDir, "free_map_tiles/$layerKey/$z/$x")
                    val cacheFile = File(cacheDir, "$y.png")
                    val fromDisk = cacheFile.exists() && cacheFile.length() > 64L
                    val bytes = if (fromDisk) {
                        runCatching { cacheFile.readBytes() }.getOrNull()
                    } else {
                        downloadTileBytes(buildTileUrl(layerKey, z, x, y))
                    }
                    if (bytes != null && bytes.isNotEmpty()) {
                        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        if (decoded != null) {
                            // Reject Esri "Map data not yet available" grey tiles (including old cached ones)
                            if ((layerKey == "sat" || layerKey == "topo" || layerKey == "road") &&
                                z >= 13 &&
                                isEsriPlaceholderTile(decoded)
                            ) {
                                decoded.recycle()
                                failedTiles.add(key)
                                if (fromDisk) runCatching { cacheFile.delete() }
                                return@withContext false
                            }
                            if (!fromDisk) {
                                runCatching {
                                    cacheDir.mkdirs()
                                    cacheFile.writeBytes(bytes)
                                }
                            }
                            val bmp = decoded.asImageBitmap()
                            synchronized(memoryCache) {
                                memoryCache.put(key, bmp)
                            }
                            return@withContext true
                        } else if (fromDisk) {
                            runCatching { cacheFile.delete() }
                        }
                    } else {
                        // Remember 404/unavailable high-zoom tiles so we fall back cleanly to parent tile
                        if (z >= 15) failedTiles.add(key)
                    }
                    false
                }
            }
        } finally {
            inFlight.remove(key)
        }
    }

    private fun downloadTileBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 7_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "OurCallAndroid/1.4 (FreeMapViewer)")
                setRequestProperty("Accept", "image/png,image/jpeg,image/*")
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { it.readBytes() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}

private object WebMercator {
    private const val TILE_SIZE = 256.0
    private const val MIN_LAT = -85.05112878
    private const val MAX_LAT = 85.05112878

    fun clampLat(lat: Double): Double = lat.coerceIn(MIN_LAT, MAX_LAT)

    fun wrapLng(lng: Double): Double {
        var v = (lng + 180.0) % 360.0
        if (v < 0.0) v += 360.0
        return v - 180.0
    }

    fun latLngToWorldPx(lat: Double, lng: Double, zoom: Double): Pair<Double, Double> {
        val clampedLat = clampLat(lat)
        val scale = TILE_SIZE * 2.0.pow(zoom)
        val x = (lng + 180.0) / 360.0 * scale
        val latRad = Math.toRadians(clampedLat)
        val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * scale
        return x to y
    }

    fun worldPxToLatLng(worldX: Double, worldY: Double, zoom: Double): Pair<Double, Double> {
        val scale = TILE_SIZE * 2.0.pow(zoom)
        val lng = wrapLng(worldX / scale * 360.0 - 180.0)
        val n = PI - 2.0 * PI * (worldY / scale)
        val lat = Math.toDegrees(atan(sinh(n)))
        return clampLat(lat) to lng
    }
}

/**
 * Silky-smooth 60/120 FPS pure Compose Slippy-Tile Map:
 * - Constant pointerInput key (rememberUpdatedState) so panning & pinch-zooming NEVER drop frames.
 * - Focal-point pinch-to-zoom + double-tap zoom at tap location, supporting deep zoom up to 21.5x.
 * - Automatic parent-tile upscaling fallback (up to 4 zoom levels up) for zero-flicker panning/zooming.
 * - Center-prioritized Semaphore-throttled tile loading & batched redraws across 7 free map styles.
 */
@Composable
fun FreeSlippyMap(
    centerLatitude: Double,
    centerLongitude: Double,
    zoom: Float,
    layer: FreeMapLayer,
    markers: List<MapPinMarker>,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    onCameraChanged: ((lat: Double, lng: Double, zoom: Float) -> Unit)? = null
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var tileInvalidateTick by remember { mutableIntStateOf(0) }
    var viewportSize by remember { mutableIntStateOf(0) }
    var viewportWidthPx by remember { mutableFloatStateOf(1f) }
    var viewportHeightPx by remember { mutableFloatStateOf(1f) }

    // Pre-allocate Android Paint objects outside Canvas draw scope to avoid 120fps GC allocations
    val labelPaint = remember(density) {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.WHITE
            textSize = 11.5f * density
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            setShadowLayer(4f, 0f, 1.5f, android.graphics.Color.argb(210, 0, 0, 0))
        }
    }
    val pillBgPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.argb(205, 10, 18, 24)
        }
    }
    val labelRect = remember { android.graphics.RectF() }

    val hasPulsingMarker = markers.any { it.isLivePulsing || it.isSelfDot }
    val pulseProgress by if (hasPulsingMarker) {
        val infinite = rememberInfiniteTransition(label = "map_pin_pulse")
        infinite.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pulse_ring"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val safeZoom = zoom.coerceIn(FREE_MAP_MIN_ZOOM, FREE_MAP_MAX_ZOOM)
    val tileZoom = floor(safeZoom.toDouble()).toInt().coerceIn(2, layer.maxNativeZoom)
    val primaryLayerKey = layer.primaryKey
    val overlayLayerKey = layer.overlayKey

    // Keep fresh camera references without ever restarting pointerInput coroutines mid-gesture!
    val latestLat by rememberUpdatedState(centerLatitude)
    val latestLng by rememberUpdatedState(centerLongitude)
    val latestZoom by rememberUpdatedState(safeZoom)
    val latestOnCameraChanged by rememberUpdatedState(onCameraChanged)

    // Prioritize tile fetches nearest the viewport center, with small debounce during rapid panning
    val centerWorldTile = remember(centerLatitude, centerLongitude, tileZoom) {
        val (wx, wy) = WebMercator.latLngToWorldPx(centerLatitude, centerLongitude, tileZoom.toDouble())
        floor(wx / 256.0).toInt() to floor(wy / 256.0).toInt()
    }
    LaunchedEffect(centerWorldTile, tileZoom, primaryLayerKey, overlayLayerKey) {
        // Brief 45ms settle window during fast fling/pan prevents firing dead intermediate fetches
        if (interactive) delay(45L)
        val (cx, cy) = centerWorldTile
        val maxTile = (1 shl tileZoom) - 1
        val radiusX = if (interactive) 2 else 1
        val radiusY = if (interactive) 3 else 1

        val orderedCoords = buildList {
            for (dy in -radiusY..radiusY) {
                val ty = cy + dy
                if (ty < 0 || ty > maxTile) continue
                for (dx in -radiusX..radiusX) {
                    val tx = ((cx + dx) % (maxTile + 1) + (maxTile + 1)) % (maxTile + 1)
                    add(Triple(tx, ty, dx * dx + dy * dy))
                }
            }
        }.sortedBy { it.third }

        var pendingRedraw = false
        val batchJob = launch {
            while (true) {
                delay(65L)
                if (pendingRedraw) {
                    pendingRedraw = false
                    tileInvalidateTick++
                }
            }
        }
        try {
            orderedCoords.forEach { (tx, ty, _) ->
                launch {
                    val loaded = FreeMapTileCache.fetchTileIfNeeded(context, primaryLayerKey, tileZoom, tx, ty)
                    if (loaded) {
                        pendingRedraw = true
                    } else if (FreeMapTileCache.isFailedTile(primaryLayerKey, tileZoom, tx, ty)) {
                        // Automatically climb up parent zoom levels so rural deep-zoom spots always show real imagery
                        for (delta in 1..4) {
                            val pz = tileZoom - delta
                            if (pz < 2) break
                            val pxTile = tx shr delta
                            val pyTile = ty shr delta
                            if (FreeMapTileCache.getMemoryTile("${primaryLayerKey}_${pz}_${pxTile}_${pyTile}") != null) {
                                break
                            }
                            val pLoaded = FreeMapTileCache.fetchTileIfNeeded(context, primaryLayerKey, pz, pxTile, pyTile)
                            if (pLoaded) {
                                pendingRedraw = true
                                break
                            }
                            if (!FreeMapTileCache.isFailedTile(primaryLayerKey, pz, pxTile, pyTile)) {
                                break
                            }
                        }
                    }
                }
                if (overlayLayerKey != null) {
                    launch {
                        if (FreeMapTileCache.fetchTileIfNeeded(context, overlayLayerKey, tileZoom, tx, ty)) {
                            pendingRedraw = true
                        }
                    }
                }
            }
        } finally {
            batchJob.cancel()
        }
    }

    // CONSTANT pointerInput key (interactive) -> zero coroutine restarts -> silky 120fps drag & pinch!
    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(interactive) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    val callback = latestOnCameraChanged ?: return@detectTransformGestures
                    val oldZoom = latestZoom
                    val zoomDelta = if (gestureZoom > 0f && gestureZoom != 1f) {
                        (ln(gestureZoom.toDouble()) / ln(2.0)).toFloat()
                    } else 0f
                    val nextZoom = (oldZoom + zoomDelta).coerceIn(FREE_MAP_MIN_ZOOM, FREE_MAP_MAX_ZOOM)

                    val vw = viewportWidthPx.coerceAtLeast(1f)
                    val vh = viewportHeightPx.coerceAtLeast(1f)
                    val dxFromCenter = centroid.x - vw / 2.0
                    val dyFromCenter = centroid.y - vh / 2.0

                    // Keep the focal point under the user's fingers while pinching & panning
                    val (oldCenterWx, oldCenterWy) = WebMercator.latLngToWorldPx(
                        latestLat,
                        latestLng,
                        oldZoom.toDouble()
                    )
                    val (focalLat, focalLng) = WebMercator.worldPxToLatLng(
                        worldX = oldCenterWx + dxFromCenter,
                        worldY = oldCenterWy + dyFromCenter,
                        zoom = oldZoom.toDouble()
                    )
                    val (focalNewWx, focalNewWy) = WebMercator.latLngToWorldPx(
                        focalLat,
                        focalLng,
                        nextZoom.toDouble()
                    )
                    val newCenterWx = focalNewWx - dxFromCenter - pan.x
                    val newCenterWy = focalNewWy - dyFromCenter - pan.y
                    val (nextLat, nextLng) = WebMercator.worldPxToLatLng(
                        worldX = newCenterWx,
                        worldY = newCenterWy,
                        zoom = nextZoom.toDouble()
                    )
                    callback(nextLat, nextLng, nextZoom)
                }
            }
            .pointerInput(interactive) {
                detectTapGestures(
                    onDoubleTap = { tapOffset ->
                        val callback = latestOnCameraChanged ?: return@detectTapGestures
                        val oldZoom = latestZoom
                        val nextZoom = (oldZoom + 1.5f).coerceAtMost(FREE_MAP_MAX_ZOOM)
                        val vw = viewportWidthPx.coerceAtLeast(1f)
                        val vh = viewportHeightPx.coerceAtLeast(1f)
                        val (oldCenterWx, oldCenterWy) = WebMercator.latLngToWorldPx(
                            latestLat,
                            latestLng,
                            oldZoom.toDouble()
                        )
                        // Zoom smoothly toward tapped point
                        val (tapLat, tapLng) = WebMercator.worldPxToLatLng(
                            worldX = oldCenterWx + (tapOffset.x - vw / 2.0),
                            worldY = oldCenterWy + (tapOffset.y - vh / 2.0),
                            zoom = oldZoom.toDouble()
                        )
                        callback(tapLat, tapLng, nextZoom)
                    }
                )
            }
    } else {
        Modifier
    }

    val canvasBg = when (layer) {
        FreeMapLayer.LIGHT -> Color(0xFFEAEFF2)
        FreeMapLayer.DARK -> Color(0xFF0A0E12)
        else -> Color(0xFF0B141A)
    }

    Box(
        modifier = modifier
            .background(canvasBg)
            .onSizeChanged { sz ->
                viewportWidthPx = sz.width.toFloat().coerceAtLeast(1f)
                viewportHeightPx = sz.height.toFloat().coerceAtLeast(1f)
                viewportSize = sz.width xor sz.height
            }
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read tick & viewport size so Compose redraws as soon as tiles enter cache
            val tickRead = tileInvalidateTick + viewportSize * 0
            if (tickRead < 0) return@Canvas

            val width = size.width
            val height = size.height
            if (width <= 1f || height <= 1f) return@Canvas

            val scaleFactor = 2.0.pow((safeZoom - tileZoom).toDouble())
            val drawnTileSize = 256.0 * scaleFactor
            val (centerWx, centerWy) = WebMercator.latLngToWorldPx(
                centerLatitude,
                centerLongitude,
                tileZoom.toDouble()
            )
            val centerScaledX = centerWx * scaleFactor
            val centerScaledY = centerWy * scaleFactor

            val leftScaled = centerScaledX - width / 2.0
            val topScaled = centerScaledY - height / 2.0
            val rightScaled = centerScaledX + width / 2.0
            val bottomScaled = centerScaledY + height / 2.0

            val minTileX = floor(leftScaled / drawnTileSize).toInt()
            val maxTileX = ceil(rightScaled / drawnTileSize).toInt()
            val minTileY = floor(topScaled / drawnTileSize).toInt()
            val maxTileY = ceil(bottomScaled / drawnTileSize).toInt()
            val tileCount = 1 shl tileZoom

            // Subtle cartographic grid only visible where no tile or parent tile exists yet
            val gridColor = if (layer == FreeMapLayer.LIGHT) Color(0xFFD5DEE4) else Color(0xFF15222B)
            for (tx in minTileX..maxTileX) {
                val sx = (tx * drawnTileSize - leftScaled).toFloat()
                drawLine(gridColor, Offset(sx, 0f), Offset(sx, height), strokeWidth = 1f)
            }
            for (ty in minTileY..maxTileY) {
                val sy = (ty * drawnTileSize - topScaled).toFloat()
                drawLine(gridColor, Offset(0f, sy), Offset(width, sy), strokeWidth = 1f)
            }

            // Draw primary tiles (with instant parent-tile upscaling fallback!) + optional Hybrid Labels
            for (ty in minTileY..maxTileY) {
                if (ty < 0 || ty >= tileCount) continue
                val dstTop = (ty * drawnTileSize - topScaled).roundToInt()
                val dstBottom = ((ty + 1) * drawnTileSize - topScaled).roundToInt()
                val dstH = (dstBottom - dstTop).coerceAtLeast(1)

                for (tx in minTileX..maxTileX) {
                    val wrappedTx = ((tx % tileCount) + tileCount) % tileCount
                    val dstLeft = (tx * drawnTileSize - leftScaled).roundToInt()
                    val dstRight = ((tx + 1) * drawnTileSize - leftScaled).roundToInt()
                    val dstW = (dstRight - dstLeft).coerceAtLeast(1)

                    val baseTile = FreeMapTileCache.getMemoryTile("${primaryLayerKey}_${tileZoom}_${wrappedTx}_${ty}")
                    if (baseTile != null) {
                        drawImage(
                            image = baseTile,
                            dstOffset = IntOffset(dstLeft, dstTop),
                            dstSize = IntSize(dstW, dstH),
                            filterQuality = FilterQuality.Medium
                        )
                    } else {
                        // Search up to 8 parent zoom levels for a cached ancestor tile so deep zoom never shows grey blanks!
                        for (delta in 1..8) {
                            val pz = tileZoom - delta
                            if (pz < 2) break
                            val shift = 1 shl delta
                            val pxTile = wrappedTx shr delta
                            val pyTile = ty shr delta
                            val parentTile = FreeMapTileCache.getMemoryTile("${primaryLayerKey}_${pz}_${pxTile}_${pyTile}")
                            if (parentTile != null) {
                                val subX = wrappedTx - (pxTile shl delta)
                                val subY = ty - (pyTile shl delta)
                                val srcTileW = parentTile.width
                                val srcTileH = parentTile.height
                                val srcL = (subX * srcTileW) / shift
                                val srcT = (subY * srcTileH) / shift
                                val srcW = (srcTileW / shift).coerceAtLeast(1)
                                val srcH = (srcTileH / shift).coerceAtLeast(1)
                                drawImage(
                                    image = parentTile,
                                    srcOffset = IntOffset(srcL, srcT),
                                    srcSize = IntSize(srcW, srcH),
                                    dstOffset = IntOffset(dstLeft, dstTop),
                                    dstSize = IntSize(dstW, dstH),
                                    filterQuality = FilterQuality.Medium
                                )
                                break
                            }
                        }
                    }

                    if (overlayLayerKey != null) {
                        val labelTile = FreeMapTileCache.getMemoryTile("${overlayLayerKey}_${tileZoom}_${wrappedTx}_${ty}")
                        if (labelTile != null) {
                            drawImage(
                                image = labelTile,
                                dstOffset = IntOffset(dstLeft, dstTop),
                                dstSize = IntSize(dstW, dstH),
                                filterQuality = FilterQuality.Medium
                            )
                        }
                    }
                }
            }

            // Draw markers (live pulsing halos + crisp pin badges)
            val (cWx, cWy) = WebMercator.latLngToWorldPx(
                centerLatitude,
                centerLongitude,
                safeZoom.toDouble()
            )
            markers.forEach { marker ->
                val (mWx, mWy) = WebMercator.latLngToWorldPx(
                    marker.latitude,
                    marker.longitude,
                    safeZoom.toDouble()
                )
                val px = (width / 2.0 + (mWx - cWx)).toFloat()
                val py = (height / 2.0 + (mWy - cWy)).toFloat()
                if (px < -80f || px > width + 80f || py < -80f || py > height + 80f) return@forEach

                val pinCenter = Offset(px, py)
                if (marker.isLivePulsing || marker.isSelfDot) {
                    val maxRadius = if (marker.isSelfDot) 28f * density else 34f * density
                    val pulseR = 10f * density + pulseProgress * maxRadius
                    val pulseAlpha = (1f - pulseProgress).coerceIn(0f, 1f) * 0.42f
                    drawCircle(
                        color = marker.accentColor.copy(alpha = pulseAlpha),
                        radius = pulseR,
                        center = pinCenter
                    )
                }

                if (marker.isSelfDot) {
                    drawCircle(color = Color.White, radius = 8.5f * density, center = pinCenter)
                    drawCircle(color = marker.accentColor, radius = 6f * density, center = pinCenter)
                } else {
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.34f),
                        radius = 12f * density,
                        center = Offset(px, py + 3f * density)
                    )
                    drawCircle(color = Color.White, radius = 12.5f * density, center = pinCenter)
                    drawCircle(color = marker.accentColor, radius = 9.5f * density, center = pinCenter)
                    drawCircle(color = Color.White, radius = 3.5f * density, center = pinCenter)
                    drawCircle(
                        color = OnlinePulseGreen.copy(alpha = 0.45f),
                        radius = 12.5f * density,
                        center = pinCenter,
                        style = Stroke(width = 1.5f * density)
                    )
                }

                if (marker.label.isNotBlank()) {
                    val textW = labelPaint.measureText(marker.label)
                    val padH = 8f * density
                    val boxH = 19f * density
                    val boxTop = py - 34f * density
                    labelRect.set(
                        px - textW / 2f - padH,
                        boxTop,
                        px + textW / 2f + padH,
                        boxTop + boxH
                    )
                    drawContext.canvas.nativeCanvas.drawRoundRect(labelRect, 9f * density, 9f * density, pillBgPaint)
                    drawContext.canvas.nativeCanvas.drawText(
                        marker.label,
                        px,
                        boxTop + boxH - 5.5f * density,
                        labelPaint
                    )
                }
            }
        }
    }
}
