package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.local.ChatMessageEntity
import com.example.location.DeviceLocationFix
import com.example.location.LocationGeoUtils
import com.example.location.LocationMessagePayload
import com.example.ui.components.FreeMapLayer
import com.example.ui.components.FreeSlippyMap
import com.example.ui.components.MapPinMarker
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay

/**
 * WhatsApp-style Location Picker:
 * - Interactive Satellite / Street / Roads map centered on your live GPS fix
 * - Share Live Location (15 min, 1 hour, 8 hours) with optional note
 * - Send Your Current Location (one-time pin)
 */
@Composable
fun LocationPickerDialog(
    peerUsername: String,
    currentFix: DeviceLocationFix?,
    isProviderEnabled: Boolean,
    onAcquireTracking: () -> Unit,
    onReleaseTracking: () -> Unit,
    onRefreshFix: () -> Unit,
    onSendCurrentLocation: (lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit,
    onStartLiveLocation: (durationMinutes: Int, lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        onAcquireTracking()
        onDispose { onReleaseTracking() }
    }

    var mapLayer by remember { mutableStateOf(FreeMapLayer.SATELLITE) }
    var camLat by remember { mutableDoubleStateOf(currentFix?.latitude ?: 20.5937) }
    var camLng by remember { mutableDoubleStateOf(currentFix?.longitude ?: 78.9629) }
    var camZoom by remember { mutableFloatStateOf(if (currentFix != null) 16.2f else 4.2f) }
    var hasAutoCentered by remember { mutableStateOf(currentFix != null) }

    var showLiveDurationStep by remember { mutableStateOf(false) }
    var selectedDurationMinutes by remember { mutableIntStateOf(60) }
    var liveCaption by remember { mutableStateOf("") }

    LaunchedEffect(currentFix) {
        if (currentFix != null && !hasAutoCentered) {
            camLat = currentFix.latitude
            camLng = currentFix.longitude
            camZoom = 16.5f
            hasAutoCentered = true
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                // Top Bar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                if (showLiveDurationStep) showLiveDurationStep = false else onDismiss()
                            },
                            modifier = Modifier.testTag("location_picker_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (showLiveDurationStep) "Share live location" else "Send location",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "to @$peerUsername • Free Satellite & Street Maps",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MapLayerCycleChip(
                            layer = mapLayer,
                            onCycle = {
                                mapLayer = when (mapLayer) {
                                    FreeMapLayer.SATELLITE -> FreeMapLayer.STREET
                                    FreeMapLayer.STREET -> FreeMapLayer.ROAD
                                    FreeMapLayer.ROAD -> FreeMapLayer.SATELLITE
                                }
                            }
                        )
                    }
                }

                // Live Interactive Map Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val markers = remember(currentFix) {
                        if (currentFix != null) {
                            listOf(
                                MapPinMarker(
                                    id = "self",
                                    latitude = currentFix.latitude,
                                    longitude = currentFix.longitude,
                                    label = "You",
                                    accentColor = OnlinePulseGreen,
                                    isLivePulsing = true
                                )
                            )
                        } else {
                            emptyList()
                        }
                    }

                    FreeSlippyMap(
                        centerLatitude = camLat,
                        centerLongitude = camLng,
                        zoom = camZoom,
                        layer = mapLayer,
                        markers = markers,
                        interactive = true,
                        onCameraChanged = { lat, lng, zoom ->
                            camLat = lat
                            camLng = lng
                            camZoom = zoom
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Floating Zoom & Recenter Controls
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        MapRoundControlButton(
                            icon = Icons.Filled.Add,
                            contentDescription = "Zoom in",
                            onClick = { camZoom = (camZoom + 1.2f).coerceAtMost(18.5f) }
                        )
                        MapRoundControlButton(
                            icon = Icons.Filled.Remove,
                            contentDescription = "Zoom out",
                            onClick = { camZoom = (camZoom - 1.2f).coerceAtLeast(3f) }
                        )
                        MapRoundControlButton(
                            icon = Icons.Filled.MyLocation,
                            contentDescription = "Recenter on my GPS",
                            tint = OnlinePulseGreen,
                            onClick = {
                                onRefreshFix()
                                currentFix?.let {
                                    camLat = it.latitude
                                    camLng = it.longitude
                                    camZoom = 16.5f
                                }
                            }
                        )
                    }

                    // GPS Lock Status Banner
                    if (currentFix == null) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 14.dp, start = 16.dp, end = 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (isProviderEnabled) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = OnlinePulseGreen
                                    )
                                    Text(
                                        text = "Getting your GPS location…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White
                                    )
                                } else {
                                    Text(
                                        text = "Location services are turned off",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = "Enable",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = OnlinePulseGreen,
                                        modifier = Modifier.clickable {
                                            runCatching {
                                                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = LocationGeoUtils.formatCoordinates(currentFix.latitude, currentFix.longitude),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Bottom WhatsApp-style Actions Card
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 4.dp,
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (!showLiveDurationStep) {
                            // Option 1: Share Live Location
                            Surface(
                                color = OnlinePulseGreen.copy(alpha = 0.12f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(
                                        1.dp,
                                        OnlinePulseGreen.copy(alpha = 0.45f),
                                        RoundedCornerShape(16.dp)
                                    )
                                    .clickable(enabled = currentFix != null) {
                                        showLiveDurationStep = true
                                    }
                                    .testTag("share_live_location_option")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(OnlinePulseGreen),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.ShareLocation,
                                            contentDescription = "Share live location",
                                            tint = Color.Black
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Share live location",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Updates in real time for 15m, 1h, or 8h",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            // Option 2: Send Current Location (One-time pin)
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable(enabled = currentFix != null) {
                                        val fix = currentFix ?: return@clickable
                                        onSendCurrentLocation(fix.latitude, fix.longitude, fix.accuracyMeters, "")
                                        onDismiss()
                                    }
                                    .testTag("send_current_location_option")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.LocationOn,
                                            contentDescription = "Send current location",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Send your current location",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (currentFix != null) {
                                                "Accurate to ${currentFix.accuracyMeters.toInt().coerceAtLeast(1)} m"
                                            } else {
                                                "Waiting for GPS signal…"
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            // Step 2: WhatsApp-style Live Duration Picker + Optional Comment + Send
                            Text(
                                text = "Share live location with @$peerUsername for:",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                listOf(15 to "15 min", 60 to "1 hour", 480 to "8 hours").forEach { (mins, label) ->
                                    FilterChip(
                                        selected = selectedDurationMinutes == mins,
                                        onClick = { selectedDurationMinutes = mins },
                                        label = {
                                            Text(
                                                label,
                                                fontWeight = if (selectedDurationMinutes == mins) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                            selectedLabelColor = OnlinePulseGreen
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("live_loc_dur_$mins")
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    ) {
                                        if (liveCaption.isEmpty()) {
                                            Text(
                                                text = "Add comment (optional)",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        BasicTextField(
                                            value = liveCaption,
                                            onValueChange = { liveCaption = it.take(120) },
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                color = MaterialTheme.colorScheme.onSurface
                                            ),
                                            cursorBrush = SolidColor(OnlinePulseGreen),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("live_location_caption_input")
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (currentFix != null) OnlinePulseGreen else MaterialTheme.colorScheme.surfaceVariant)
                                        .clickable(enabled = currentFix != null) {
                                            val fix = currentFix ?: return@clickable
                                            onStartLiveLocation(
                                                selectedDurationMinutes,
                                                fix.latitude,
                                                fix.longitude,
                                                fix.accuracyMeters,
                                                liveCaption.trim()
                                            )
                                            onDismiss()
                                        }
                                        .testTag("confirm_start_live_location_btn"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Send,
                                        contentDescription = "Start sharing live location",
                                        tint = Color.Black
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full-screen WhatsApp-style Live Location & Satellite/Street Map Viewer.
 * Displays the shared pin in real time + your own live blue dot if location permission is granted,
 * calculates live distance, shows live countdown, lets you switch Satellite/Street/Roads,
 * open external directions, or Stop Sharing.
 */
@Composable
fun LiveLocationFullScreenDialog(
    message: ChatMessageEntity,
    peerUsername: String,
    myCurrentFix: DeviceLocationFix?,
    hasLocationPermission: Boolean,
    onAcquireTracking: () -> Unit,
    onReleaseTracking: () -> Unit,
    onStopSharing: (messageId: String) -> Unit,
    onShareMyLiveLocation: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val payload = remember(message.textContent) {
        LocationMessagePayload.fromJson(message.textContent)
    } ?: return

    DisposableEffect(hasLocationPermission) {
        if (hasLocationPermission) onAcquireTracking()
        onDispose { if (hasLocationPermission) onReleaseTracking() }
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(payload.isLive, payload.isStopped, payload.expiresAt) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val isLiveNow = payload.isLiveActive(nowMs)
    var mapLayer by remember { mutableStateOf(FreeMapLayer.SATELLITE) }
    var followTarget by remember { mutableStateOf(true) }
    var camLat by remember { mutableDoubleStateOf(payload.latitude) }
    var camLng by remember { mutableDoubleStateOf(payload.longitude) }
    var camZoom by remember { mutableFloatStateOf(16.5f) }

    LaunchedEffect(payload.latitude, payload.longitude, followTarget) {
        if (followTarget) {
            camLat = payload.latitude
            camLng = payload.longitude
        }
    }

    val senderLabel = if (message.isOutgoing) "You" else peerUsername
    val markers = remember(payload, myCurrentFix, message.isOutgoing, peerUsername, isLiveNow) {
        buildList {
            if (!message.isOutgoing && myCurrentFix != null) {
                add(
                    MapPinMarker(
                        id = "self_dot",
                        latitude = myCurrentFix.latitude,
                        longitude = myCurrentFix.longitude,
                        label = "You",
                        accentColor = Color(0xFF38BDF8),
                        isLivePulsing = false,
                        isSelfDot = true
                    )
                )
            }
            add(
                MapPinMarker(
                    id = message.messageId,
                    latitude = payload.latitude,
                    longitude = payload.longitude,
                    label = senderLabel,
                    accentColor = if (isLiveNow) OnlinePulseGreen else Color(0xFFF59E0B),
                    isLivePulsing = isLiveNow
                )
            )
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            FreeSlippyMap(
                centerLatitude = camLat,
                centerLongitude = camLng,
                zoom = camZoom,
                layer = mapLayer,
                markers = markers,
                interactive = true,
                onCameraChanged = { lat, lng, zoom ->
                    followTarget = false
                    camLat = lat
                    camLng = lng
                    camZoom = zoom
                },
                modifier = Modifier.fillMaxSize()
            )

            // Top floating HUD bar
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.72f),
                    shape = CircleShape
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("live_map_close_btn")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close map", tint = Color.White)
                    }
                }

                // Live status badge
                Surface(
                    color = if (isLiveNow) Color(0xDD0B291E) else Color.Black.copy(alpha = 0.74f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.border(
                        1.dp,
                        if (isLiveNow) OnlinePulseGreen.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.22f),
                        RoundedCornerShape(50)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (isLiveNow) OnlinePulseGreen else Color(0xFF94A3B8))
                        )
                        Text(
                            text = when {
                                isLiveNow -> "LIVE • ${LocationGeoUtils.formatRemainingTime(payload.remainingMillis(nowMs))}"
                                payload.isLive -> "Live location ended"
                                else -> "Pinned Location"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                }

                MapLayerCycleChip(
                    layer = mapLayer,
                    darkFloating = true,
                    onCycle = {
                        mapLayer = when (mapLayer) {
                            FreeMapLayer.SATELLITE -> FreeMapLayer.STREET
                            FreeMapLayer.STREET -> FreeMapLayer.ROAD
                            FreeMapLayer.ROAD -> FreeMapLayer.SATELLITE
                        }
                    }
                )
            }

            // Zoom + Recenter buttons
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MapRoundControlButton(
                    icon = Icons.Filled.Add,
                    contentDescription = "Zoom in",
                    onClick = { camZoom = (camZoom + 1.2f).coerceAtMost(18.5f) }
                )
                MapRoundControlButton(
                    icon = Icons.Filled.Remove,
                    contentDescription = "Zoom out",
                    onClick = { camZoom = (camZoom - 1.2f).coerceAtLeast(3f) }
                )
                MapRoundControlButton(
                    icon = Icons.Filled.MyLocation,
                    contentDescription = "Center on pin",
                    tint = OnlinePulseGreen,
                    onClick = {
                        followTarget = true
                        camLat = payload.latitude
                        camLng = payload.longitude
                        camZoom = 16.5f
                    }
                )
            }

            // Bottom WhatsApp-style Info & Controls Sheet
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.96f),
                shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                tonalElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = if (message.isOutgoing) "Your live location" else "@$peerUsername's location",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            val distanceStr = if (!message.isOutgoing && myCurrentFix != null) {
                                val dist = LocationGeoUtils.distanceMeters(
                                    myCurrentFix.latitude,
                                    myCurrentFix.longitude,
                                    payload.latitude,
                                    payload.longitude
                                )
                                " • ${LocationGeoUtils.formatDistance(dist)}"
                            } else {
                                ""
                            }
                            Text(
                                text = "${LocationGeoUtils.formatRelativeUpdated(payload.updatedAt, nowMs)}$distanceStr",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isLiveNow) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = LocationGeoUtils.formatCoordinates(payload.latitude, payload.longitude),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (payload.caption.isNotBlank()) {
                        Text(
                            text = payload.caption,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                val uri = Uri.parse(
                                    "geo:${payload.latitude},${payload.longitude}?q=${payload.latitude},${payload.longitude}(${Uri.encode(senderLabel)})"
                                )
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("live_map_open_external_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Directions", maxLines = 1)
                        }

                        if (message.isOutgoing && isLiveNow) {
                            Button(
                                onClick = { onStopSharing(message.messageId) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CallCrimsonDark,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_map_stop_sharing_btn")
                            ) {
                                Icon(Icons.Filled.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop sharing", maxLines = 1)
                            }
                        } else if (!message.isOutgoing) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onShareMyLiveLocation()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OnlinePulseGreen,
                                    contentColor = Color.Black
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("live_map_share_back_btn")
                            ) {
                                Icon(Icons.Filled.ShareLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share mine", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MapLayerCycleChip(
    layer: FreeMapLayer,
    darkFloating: Boolean = false,
    onCycle: () -> Unit
) {
    Surface(
        color = if (darkFloating) Color.Black.copy(alpha = 0.74f) else MaterialTheme.colorScheme.primaryContainer,
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onCycle)
            .testTag("map_layer_toggle_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (layer == FreeMapLayer.SATELLITE) Icons.Filled.SatelliteAlt else Icons.Filled.Layers,
                contentDescription = "Switch map layer",
                tint = if (darkFloating) OnlinePulseGreen else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = layer.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (darkFloating) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun MapRoundControlButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Surface(
        color = Color.Black.copy(alpha = 0.74f),
        shape = CircleShape,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
        }
    }
}
