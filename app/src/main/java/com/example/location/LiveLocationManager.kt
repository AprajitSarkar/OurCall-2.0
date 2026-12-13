package com.example.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.PulseCallRepository
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.p2p.LocalNetworkSignaling
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class DeviceLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val speedMetersPerSec: Float = 0f,
    val bearingDegrees: Float = 0f,
    val timestampMillis: Long = System.currentTimeMillis(),
    val provider: String = ""
)

data class LocationMessagePayload(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float = 0f,
    val isLive: Boolean = false,
    val durationMinutes: Int = 0,
    val expiresAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val isStopped: Boolean = false,
    val caption: String = "",
    val bearingDegrees: Float = 0f,
    val speedMetersPerSec: Float = 0f
) {
    fun isLiveActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return isLive && !isStopped && expiresAt > nowMillis
    }

    fun remainingMillis(nowMillis: Long = System.currentTimeMillis()): Long {
        return (expiresAt - nowMillis).coerceAtLeast(0L)
    }

    fun toJsonString(): String = JSONObject().apply {
        put("lat", latitude)
        put("lng", longitude)
        put("acc", accuracyMeters.toDouble())
        put("live", isLive)
        put("durMin", durationMinutes)
        put("expiresAt", expiresAt)
        put("updatedAt", updatedAt)
        put("stopped", isStopped)
        put("caption", caption)
        put("bearing", bearingDegrees.toDouble())
        put("speed", speedMetersPerSec.toDouble())
    }.toString()

    companion object {
        fun fromJson(raw: String?): LocationMessagePayload? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val obj = JSONObject(raw)
                if (!obj.has("lat") || !obj.has("lng")) return null
                LocationMessagePayload(
                    latitude = obj.getDouble("lat"),
                    longitude = obj.getDouble("lng"),
                    accuracyMeters = obj.optDouble("acc", 0.0).toFloat(),
                    isLive = obj.optBoolean("live", false),
                    durationMinutes = obj.optInt("durMin", 0),
                    expiresAt = obj.optLong("expiresAt", 0L),
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis()),
                    isStopped = obj.optBoolean("stopped", false),
                    caption = obj.optString("caption", ""),
                    bearingDegrees = obj.optDouble("bearing", 0.0).toFloat(),
                    speedMetersPerSec = obj.optDouble("speed", 0.0).toFloat()
                )
            }.getOrNull()
        }
    }
}

data class ActiveLiveLocationShare(
    val messageId: String,
    val peerDeviceId: String,
    val startedAt: Long,
    val expiresAt: Long,
    val durationMinutes: Int,
    val caption: String,
    val lastSentLatitude: Double,
    val lastSentLongitude: Double,
    val lastSentAt: Long
)

object LocationGeoUtils {
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2.0) * sin(dLon / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt(1.0 - a))
        return r * c
    }

    fun formatDistance(meters: Double): String {
        return when {
            meters < 20.0 -> "Right here"
            meters < 1000.0 -> "${meters.roundToInt()} m away"
            meters < 10_000.0 -> String.format("%.2f km away", meters / 1000.0)
            else -> String.format("%.1f km away", meters / 1000.0)
        }
    }

    fun formatRemainingTime(remainingMillis: Long): String {
        val totalSec = (remainingMillis / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return when {
            hours > 0L -> "${hours}h ${mins}m left"
            mins > 0L -> "${mins}m left"
            else -> "${secs}s left"
        }
    }

    fun formatRelativeUpdated(updatedAt: Long, nowMillis: Long = System.currentTimeMillis()): String {
        val diffSec = ((nowMillis - updatedAt) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 12L -> "Updated just now"
            diffSec < 60L -> "Updated ${diffSec}s ago"
            diffSec < 3600L -> "Updated ${diffSec / 60L}m ago"
            else -> "Updated ${diffSec / 3600L}h ago"
        }
    }

    fun formatCoordinates(lat: Double, lng: Double): String {
        val latDir = if (lat >= 0) "N" else "S"
        val lngDir = if (lng >= 0) "E" else "W"
        return String.format("%.5f° %s, %.5f° %s", kotlin.math.abs(lat), latDir, kotlin.math.abs(lng), lngDir)
    }
}

/**
 * Pure Android LocationManager-powered real-time GPS/Network location tracker for
 * WhatsApp-style one-time & live location sharing (15m / 1h / 8h) with zero third-party SDKs or API keys.
 */
class LiveLocationManager(
    private val context: Context,
    private val repository: PulseCallRepository,
    private val localSignaling: LocalNetworkSignaling
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    private val _currentLocation = MutableStateFlow<DeviceLocationFix?>(null)
    val currentLocation: StateFlow<DeviceLocationFix?> = _currentLocation.asStateFlow()

    private val _isLocationProviderEnabled = MutableStateFlow(true)
    val isLocationProviderEnabled: StateFlow<Boolean> = _isLocationProviderEnabled.asStateFlow()

    private val _activeShares = MutableStateFlow<Map<String, ActiveLiveLocationShare>>(emptyMap())
    val activeShares: StateFlow<Map<String, ActiveLiveLocationShare>> = _activeShares.asStateFlow()

    private val previewClients = AtomicInteger(0)
    private val shareJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var isListenerRegistered = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            acceptNewLocation(location)
        }

        override fun onProviderEnabled(provider: String) {
            refreshProviderStatus()
        }

        override fun onProviderDisabled(provider: String) {
            refreshProviderStatus()
        }

        @Deprecated("Deprecated in Android Q")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun refreshProviderStatus(): Boolean {
        val enabled = runCatching {
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }.getOrDefault(false)
        _isLocationProviderEnabled.value = enabled
        return enabled
    }

    fun acquirePreviewTracking() {
        previewClients.incrementAndGet()
        ensureTrackingState()
        seedBestLastKnownLocation()
        requestFreshSingleFix()
    }

    fun releasePreviewTracking() {
        val remaining = previewClients.decrementAndGet().coerceAtLeast(0)
        if (remaining == 0) {
            previewClients.set(0)
            ensureTrackingState()
        }
    }

    @SuppressLint("MissingPermission")
    fun seedBestLastKnownLocation(): DeviceLocationFix? {
        if (!hasLocationPermission()) return null
        refreshProviderStatus()
        var best: Location? = null
        val providers = runCatching { locationManager.getProviders(true) }.getOrDefault(emptyList())
        for (provider in providers) {
            val loc = runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (isBetterLocation(loc, best)) {
                best = loc
            }
        }
        if (best != null) {
            acceptNewLocation(best)
        }
        return _currentLocation.value
    }

    @SuppressLint("MissingPermission")
    fun requestFreshSingleFix() {
        if (!hasLocationPermission()) return
        refreshProviderStatus()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            for (provider in providers) {
                val available = runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
                if (!available) continue
                runCatching {
                    locationManager.getCurrentLocation(
                        provider,
                        null,
                        ContextCompat.getMainExecutor(context)
                    ) { loc ->
                        if (loc != null) acceptNewLocation(loc)
                    }
                }
            }
        }
    }

    fun sendCurrentLocation(
        peerDeviceId: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float,
        caption: String = ""
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            val msgId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val payload = LocationMessagePayload(
                latitude = latitude,
                longitude = longitude,
                accuracyMeters = accuracyMeters,
                isLive = false,
                durationMinutes = 0,
                expiresAt = 0L,
                updatedAt = now,
                isStopped = false,
                caption = caption.trim()
            )
            val json = payload.toJsonString()
            val entity = ChatMessageEntity(
                messageId = msgId,
                peerDeviceId = peerDeviceId,
                senderDeviceId = profile.deviceId,
                isOutgoing = true,
                messageType = ChatMessageType.LOCATION.name,
                textContent = json,
                deliveryStatus = ChatDeliveryStatus.SENDING.name,
                isUnread = false,
                createdAt = now
            )
            repository.saveChatMessage(entity)
            localSignaling.sendChatLocation(
                peerDeviceId = peerDeviceId,
                messageId = msgId,
                messageType = ChatMessageType.LOCATION,
                locationJson = json,
                createdAt = now,
                isLiveUpdate = false
            )
        }
    }

    fun startLiveLocationShare(
        peerDeviceId: String,
        durationMinutes: Int,
        initialLatitude: Double,
        initialLongitude: Double,
        initialAccuracyMeters: Float,
        caption: String = ""
    ) {
        scope.launch {
            val profile = repository.getProfileOnce() ?: return@launch
            // Stop any existing outgoing live share to this same peer so there's one crisp active stream per chat
            _activeShares.value.values
                .filter { it.peerDeviceId == peerDeviceId }
                .forEach { existing ->
                    stopLiveLocationShare(existing.messageId)
                }

            val msgId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val expiresAt = now + durationMinutes.coerceIn(1, 480) * 60_000L
            val cleanCaption = caption.trim()
            val initialPayload = LocationMessagePayload(
                latitude = initialLatitude,
                longitude = initialLongitude,
                accuracyMeters = initialAccuracyMeters,
                isLive = true,
                durationMinutes = durationMinutes,
                expiresAt = expiresAt,
                updatedAt = now,
                isStopped = false,
                caption = cleanCaption
            )
            val json = initialPayload.toJsonString()
            val entity = ChatMessageEntity(
                messageId = msgId,
                peerDeviceId = peerDeviceId,
                senderDeviceId = profile.deviceId,
                isOutgoing = true,
                messageType = ChatMessageType.LIVE_LOCATION.name,
                textContent = json,
                deliveryStatus = ChatDeliveryStatus.SENDING.name,
                isUnread = false,
                createdAt = now
            )
            repository.saveChatMessage(entity)
            localSignaling.sendChatLocation(
                peerDeviceId = peerDeviceId,
                messageId = msgId,
                messageType = ChatMessageType.LIVE_LOCATION,
                locationJson = json,
                createdAt = now,
                isLiveUpdate = false
            )

            val share = ActiveLiveLocationShare(
                messageId = msgId,
                peerDeviceId = peerDeviceId,
                startedAt = now,
                expiresAt = expiresAt,
                durationMinutes = durationMinutes,
                caption = cleanCaption,
                lastSentLatitude = initialLatitude,
                lastSentLongitude = initialLongitude,
                lastSentAt = now
            )
            _activeShares.update { it + (msgId to share) }
            ensureTrackingState()

            val job = scope.launch {
                try {
                    while (isActive) {
                        delay(4_500L)
                        val active = _activeShares.value[msgId] ?: break
                        val tickNow = System.currentTimeMillis()
                        if (tickNow >= active.expiresAt) {
                            finishShareLocked(active, stoppedByUser = false)
                            break
                        }
                        val fix = _currentLocation.value
                        if (fix != null) {
                            val movedMeters = LocationGeoUtils.distanceMeters(
                                active.lastSentLatitude,
                                active.lastSentLongitude,
                                fix.latitude,
                                fix.longitude
                            )
                            val elapsedSincePush = tickNow - active.lastSentAt
                            // Push immediately when moved >= 4m OR heartbeat every 15s so peer sees "Updated just now"
                            if (movedMeters >= 4.0 || elapsedSincePush >= 15_000L) {
                                val updatedPayload = LocationMessagePayload(
                                    latitude = fix.latitude,
                                    longitude = fix.longitude,
                                    accuracyMeters = fix.accuracyMeters,
                                    isLive = true,
                                    durationMinutes = active.durationMinutes,
                                    expiresAt = active.expiresAt,
                                    updatedAt = tickNow,
                                    isStopped = false,
                                    caption = active.caption,
                                    bearingDegrees = fix.bearingDegrees,
                                    speedMetersPerSec = fix.speedMetersPerSec
                                )
                                val updatedJson = updatedPayload.toJsonString()
                                val existingEntity = repository.getChatMessageById(msgId)
                                if (existingEntity != null) {
                                    repository.saveChatMessage(existingEntity.copy(textContent = updatedJson))
                                }
                                localSignaling.sendChatLocation(
                                    peerDeviceId = active.peerDeviceId,
                                    messageId = msgId,
                                    messageType = ChatMessageType.LIVE_LOCATION,
                                    locationJson = updatedJson,
                                    createdAt = active.startedAt,
                                    isLiveUpdate = true
                                )
                                _activeShares.update { map ->
                                    val cur = map[msgId] ?: return@update map
                                    map + (
                                        msgId to cur.copy(
                                            lastSentLatitude = fix.latitude,
                                            lastSentLongitude = fix.longitude,
                                            lastSentAt = tickNow
                                        )
                                        )
                                }
                            }
                        }
                    }
                } finally {
                    shareJobs.remove(msgId)
                    ensureTrackingState()
                }
            }
            shareJobs[msgId] = job
        }
    }

    fun stopLiveLocationShare(messageId: String) {
        val active = _activeShares.value[messageId]
        shareJobs.remove(messageId)?.cancel()
        if (active != null) {
            scope.launch {
                finishShareLocked(active, stoppedByUser = true)
            }
        } else {
            // Even if app restarted while a live message existed in Room, mark it stopped cleanly
            scope.launch {
                val existing = repository.getChatMessageById(messageId) ?: return@launch
                val parsed = LocationMessagePayload.fromJson(existing.textContent) ?: return@launch
                val stoppedJson = parsed.copy(
                    isStopped = true,
                    updatedAt = System.currentTimeMillis()
                ).toJsonString()
                repository.saveChatMessage(existing.copy(textContent = stoppedJson))
                localSignaling.sendChatLocation(
                    peerDeviceId = existing.peerDeviceId,
                    messageId = messageId,
                    messageType = ChatMessageType.LIVE_LOCATION,
                    locationJson = stoppedJson,
                    createdAt = existing.createdAt,
                    isLiveUpdate = true
                )
            }
        }
    }

    private suspend fun finishShareLocked(share: ActiveLiveLocationShare, stoppedByUser: Boolean) {
        _activeShares.update { it - share.messageId }
        ensureTrackingState()
        val now = System.currentTimeMillis()
        val fix = _currentLocation.value
        val finalLat = fix?.latitude ?: share.lastSentLatitude
        val finalLng = fix?.longitude ?: share.lastSentLongitude
        val finalAcc = fix?.accuracyMeters ?: 0f
        val finalPayload = LocationMessagePayload(
            latitude = finalLat,
            longitude = finalLng,
            accuracyMeters = finalAcc,
            isLive = true,
            durationMinutes = share.durationMinutes,
            expiresAt = if (stoppedByUser) now else share.expiresAt,
            updatedAt = now,
            isStopped = true,
            caption = share.caption
        )
        val finalJson = finalPayload.toJsonString()
        val existingEntity = repository.getChatMessageById(share.messageId)
        if (existingEntity != null) {
            repository.saveChatMessage(existingEntity.copy(textContent = finalJson))
        }
        localSignaling.sendChatLocation(
            peerDeviceId = share.peerDeviceId,
            messageId = share.messageId,
            messageType = ChatMessageType.LIVE_LOCATION,
            locationJson = finalJson,
            createdAt = share.startedAt,
            isLiveUpdate = true
        )
    }

    @SuppressLint("MissingPermission")
    private fun ensureTrackingState() {
        val needsTracking = previewClients.get() > 0 || _activeShares.value.isNotEmpty()
        if (!needsTracking) {
            if (isListenerRegistered) {
                runCatching { locationManager.removeUpdates(locationListener) }
                isListenerRegistered = false
            }
            return
        }
        if (!hasLocationPermission()) return
        refreshProviderStatus()
        if (isListenerRegistered) return

        val mainLooper = Looper.getMainLooper()
        var registeredAny = false
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            val available = runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
            if (!available) continue
            val ok = runCatching {
                locationManager.requestLocationUpdates(
                    provider,
                    3_000L,
                    2f,
                    locationListener,
                    mainLooper
                )
                true
            }.getOrDefault(false)
            if (ok) registeredAny = true
        }
        isListenerRegistered = registeredAny
        if (!registeredAny) {
            Log.w(TAG, "No enabled GPS or Network location provider available")
        }
    }

    private fun acceptNewLocation(loc: Location) {
        val current = _currentLocation.value
        val candidate = DeviceLocationFix(
            latitude = loc.latitude,
            longitude = loc.longitude,
            accuracyMeters = loc.accuracy,
            speedMetersPerSec = if (loc.hasSpeed()) loc.speed else 0f,
            bearingDegrees = if (loc.hasBearing()) loc.bearing else 0f,
            timestampMillis = if (loc.time > 0L) loc.time else System.currentTimeMillis(),
            provider = loc.provider ?: ""
        )
        if (current == null) {
            _currentLocation.value = candidate
            return
        }
        val ageDelta = candidate.timestampMillis - current.timestampMillis
        val muchNewer = ageDelta > 15_000L
        val moreAccurate = candidate.accuracyMeters <= current.accuracyMeters + 12f
        if (muchNewer || (ageDelta >= -3_000L && moreAccurate)) {
            _currentLocation.value = candidate
        }
    }

    private fun isBetterLocation(candidate: Location, currentBest: Location?): Boolean {
        if (currentBest == null) return true
        val timeDelta = candidate.time - currentBest.time
        val isSignificantlyNewer = timeDelta > 60_000L
        val isSignificantlyOlder = timeDelta < -60_000L
        if (isSignificantlyNewer) return true
        if (isSignificantlyOlder) return false
        val accuracyDelta = (candidate.accuracy - currentBest.accuracy).toInt()
        return accuracyDelta < 0 || (timeDelta > 0 && accuracyDelta <= 30)
    }

    companion object {
        private const val TAG = "LiveLocationManager"
    }
}
