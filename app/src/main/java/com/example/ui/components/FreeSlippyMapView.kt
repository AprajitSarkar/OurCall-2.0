package com.example.ui.components

import android.content.Context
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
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

/**
 * Free, zero-API-key map tile layers:
 * - SATELLITE: Esri World Imagery + transparent Reference Labels hybrid overlay
 * - STREET: OpenStreetMap standard cartography
 * - ROAD: Esri World Street Map
 */
enum class FreeMapLayer(val label: String) {
    SATELLITE("Satellite"),
    STREET("Street"),
    ROAD("Roads")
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
 * In-memory LRU + disk cache for 256x256 Web Mercator slippy tiles (free Esri Satellite & OSM).
 */
object FreeMapTileCache {
    private const val MAX_MEMORY_TILES = 110
    private val memoryCache = object : LruCache<String, ImageBitmap>(MAX_MEMORY_TILES) {}
    private val inFlight = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun getMemoryTile(key: String): ImageBitmap? = synchronized(memoryCache) {
        memoryCache.get(key)
    }

    fun buildTileUrl(layerKey: String, z: Int, x: Int, y: Int): String = when (layerKey) {
        "sat" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
        "sat_labels" -> "https://services.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/$z/$y/$x"
        "road" -> "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$z/$y/$x"
        else -> "https://tile.openstreetmap.org/$z/$x/$y.png"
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
        if (!inFlight.add(key)) return false

        return try {
            withContext(Dispatchers.IO) {
                val cacheDir = File(context.cacheDir, "free_map_tiles/$layerKey/$z/$x")
                val cacheFile = File(cacheDir, "$y.png")
                val bytes = if (cacheFile.exists() && cacheFile.length() > 64L) {
                    runCatching { cacheFile.readBytes() }.getOrNull()
                } else {
                    downloadTileBytes(buildTileUrl(layerKey, z, x, y))?.also { fetched ->
                        runCatching {
                            cacheDir.mkdirs()
                            cacheFile.writeBytes(fetched)
                        }
                    }
                }
                if (bytes != null) {
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    if (bmp != null) {
                        synchronized(memoryCache) {
                            memoryCache.put(key, bmp)
                        }
                        return@withContext true
                    }
                }
                false
            }
        } finally {
            inFlight.remove(key)
        }
    }

    private fun downloadTileBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 8_000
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
 * Pure Compose interactive Slippy-Tile Map supporting Free Satellite (Esri World Imagery + Labels),
 * Street (OpenStreetMap), and Roads layers with zero API keys and zero WebView overhead.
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
    var tileInvalidateTick by remember { mutableIntStateOf(0) }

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
        remember { mutableIntStateOf(0) }.let {
            remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
        }
    }

    val safeZoom = zoom.coerceIn(3f, 18.5f)
    val tileZoom = floor(safeZoom.toDouble()).toInt().coerceIn(2, 18)
    val primaryLayerKey = when (layer) {
        FreeMapLayer.SATELLITE -> "sat"
        FreeMapLayer.STREET -> "osm"
        FreeMapLayer.ROAD -> "road"
    }
    val overlayLayerKey = if (layer == FreeMapLayer.SATELLITE) "sat_labels" else null

    // Trigger asynchronous tile fetches for the currently visible viewport region
    val centerWorldTile = remember(centerLatitude, centerLongitude, tileZoom) {
        val (wx, wy) = WebMercator.latLngToWorldPx(centerLatitude, centerLongitude, tileZoom.toDouble())
        floor(wx / 256.0).toInt() to floor(wy / 256.0).toInt()
    }
    LaunchedEffect(centerWorldTile, tileZoom, primaryLayerKey, overlayLayerKey) {
        val (cx, cy) = centerWorldTile
        val maxTile = (1 shl tileZoom) - 1
        val radiusX = if (interactive) 3 else 2
        val radiusY = if (interactive) 4 else 2
        for (dy in -radiusY..radiusY) {
            val ty = cy + dy
            if (ty < 0 || ty > maxTile) continue
            for (dx in -radiusX..radiusX) {
                val tx = ((cx + dx) % (maxTile + 1) + (maxTile + 1)) % (maxTile + 1)
                launch {
                    val loaded = FreeMapTileCache.fetchTileIfNeeded(context, primaryLayerKey, tileZoom, tx, ty)
                    if (loaded) tileInvalidateTick++
                }
                if (overlayLayerKey != null) {
                    launch {
                        val loadedLabel = FreeMapTileCache.fetchTileIfNeeded(context, overlayLayerKey, tileZoom, tx, ty)
                        if (loadedLabel) tileInvalidateTick++
                    }
                }
            }
        }
    }

    val gestureModifier = if (interactive && onCameraChanged != null) {
        Modifier
            .pointerInput(centerLatitude, centerLongitude, safeZoom) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    val nextZoom = (safeZoom + (ln(gestureZoom.toDouble()) / ln(2.0)).toFloat())
                        .coerceIn(3f, 18.5f)
                    val (curWx, curWy) = WebMercator.latLngToWorldPx(
                        centerLatitude,
                        centerLongitude,
                        nextZoom.toDouble()
                    )
                    val (nextLat, nextLng) = WebMercator.worldPxToLatLng(
                        worldX = curWx - pan.x,
                        worldY = curWy - pan.y,
                        zoom = nextZoom.toDouble()
                    )
                    onCameraChanged(nextLat, nextLng, nextZoom)
                }
            }
            .pointerInput(centerLatitude, centerLongitude, safeZoom) {
                detectTapGestures(
                    onDoubleTap = {
                        onCameraChanged(
                            centerLatitude,
                            centerLongitude,
                            (safeZoom + 1.4f).coerceAtMost(18.5f)
                        )
                    }
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .background(Color(0xFF0B141A))
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read tick so Compose redraws as soon as newly downloaded tiles enter memory cache
            val tickRead = tileInvalidateTick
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

            // Subtle dark cartographic grid while tiles load
            val gridColor = Color(0xFF1A2932)
            for (tx in minTileX..maxTileX) {
                val sx = (tx * drawnTileSize - leftScaled).toFloat()
                drawLine(gridColor, Offset(sx, 0f), Offset(sx, height), strokeWidth = 1f)
            }
            for (ty in minTileY..maxTileY) {
                val sy = (ty * drawnTileSize - topScaled).toFloat()
                drawLine(gridColor, Offset(0f, sy), Offset(width, sy), strokeWidth = 1f)
            }

            // Draw primary tiles (Satellite / OSM / Road) + optional Satellite Hybrid Labels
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
                            dstSize = IntSize(dstW, dstH)
                        )
                    }
                    if (overlayLayerKey != null) {
                        val labelTile = FreeMapTileCache.getMemoryTile("${overlayLayerKey}_${tileZoom}_${wrappedTx}_${ty}")
                        if (labelTile != null) {
                            drawImage(
                                image = labelTile,
                                dstOffset = IntOffset(dstLeft, dstTop),
                                dstSize = IntSize(dstW, dstH)
                            )
                        }
                    }
                }
            }

            // Draw markers (live pulsing halos + crisp pin badges)
            val labelPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.WHITE
                textSize = 11.5f * density
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                setShadowLayer(4f, 0f, 1.5f, android.graphics.Color.argb(210, 0, 0, 0))
            }
            val pillBgPaint = android.graphics.Paint().apply {
                isAntiAlias = true
                color = android.graphics.Color.argb(200, 10, 18, 24)
            }

            markers.forEach { marker ->
                val (mWx, mWy) = WebMercator.latLngToWorldPx(
                    marker.latitude,
                    marker.longitude,
                    safeZoom.toDouble()
                )
                val (cWx, cWy) = WebMercator.latLngToWorldPx(
                    centerLatitude,
                    centerLongitude,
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
                    drawCircle(
                        color = Color.White,
                        radius = 8.5f * density,
                        center = pinCenter
                    )
                    drawCircle(
                        color = marker.accentColor,
                        radius = 6f * density,
                        center = pinCenter
                    )
                } else {
                    // Ground drop shadow
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.34f),
                        radius = 12f * density,
                        center = Offset(px, py + 3f * density)
                    )
                    // Outer crisp ring
                    drawCircle(
                        color = Color.White,
                        radius = 12.5f * density,
                        center = pinCenter
                    )
                    drawCircle(
                        color = marker.accentColor,
                        radius = 9.5f * density,
                        center = pinCenter
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 3.5f * density,
                        center = pinCenter
                    )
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
                    val rect = android.graphics.RectF(
                        px - textW / 2f - padH,
                        boxTop,
                        px + textW / 2f + padH,
                        boxTop + boxH
                    )
                    drawContext.canvas.nativeCanvas.drawRoundRect(rect, 9f * density, 9f * density, pillBgPaint)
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
