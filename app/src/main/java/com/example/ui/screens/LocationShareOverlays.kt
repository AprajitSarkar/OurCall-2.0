package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Schedule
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.data.local.ChatMessageEntity
import com.example.location.DeviceLocationFix
import com.example.location.LocationGeoUtils
import com.example.location.LocationMessagePayload
import com.example.ui.components.FREE_MAP_MAX_ZOOM
import com.example.ui.components.FREE_MAP_MIN_ZOOM
import com.example.ui.components.FreeMapLayer
import com.example.ui.components.FreeSlippyMap
import com.example.ui.components.MapPinMarker
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay

/**
 * Instant, lag-free WhatsApp-style Location Picker:
 * - Silky 120fps multi-layer map (Satellite, Earth, Street, Dark, Minimal, Terrain, Roads) with 2x–21.5x zoom
 * - Always-visible anchored Send bar (zero clipping or delayed appearance)
 * - Live Location with 15m, 1h, 8h, ALWAYS (until stopped), and Custom hours/minutes
 * - One-time Current Location pin
 */
@OptIn(ExperimentalLayoutApi::class)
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
    var showLayerStrip by remember { mutableStateOf(false) }
    var camLat by remember { mutableDoubleStateOf(currentFix?.latitude ?: 20.5937) }
    var camLng by remember { mutableDoubleStateOf(currentFix?.longitude ?: 78.9629) }
    var camZoom by remember { mutableFloatStateOf(if (currentFix != null) 16.5f else 4.2f) }
    var hasAutoCentered by remember { mutableStateOf(currentFix != null) }

    // Default to Live Location tab with Send button IMMEDIATELY visible on open!
    var isLiveMode by remember { mutableStateOf(true) }
    var selectedDurationMinutes by remember { mutableIntStateOf(60) }
    var isCustomDuration by remember { mutableStateOf(false) }
    var customHours by remember { mutableIntStateOf(0) }
    var customMinutes by remember { mutableIntStateOf(30) }
    var liveCaption by remember { mutableStateOf("") }

    LaunchedEffect(currentFix) {
        if (currentFix != null && !hasAutoCentered) {
            camLat = currentFix.latitude
            camLng = currentFix.longitude
            camZoom = 16.8f
            hasAutoCentered = true
        }
    }

    val effectiveDurationMinutes = remember(selectedDurationMinutes, isCustomDuration, customHours, customMinutes) {
        if (isCustomDuration) {
            (customHours * 60 + customMinutes).coerceIn(1, 10_080)
        } else {
            selectedDurationMinutes
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        ConfigureFullScreenLocationDialogWindow()
        val topSafeInsets = WindowInsets.statusBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top)
        val horizontalSafeInsets = WindowInsets.displayCutout
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .only(WindowInsetsSides.Horizontal)
        val bottomSafeInsets = WindowInsets.navigationBars
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .union(WindowInsets.ime)
            .only(WindowInsetsSides.Bottom)
        val fallbackBottomNavDp = rememberFallbackBottomNavDp(bottomSafeInsets)

        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
            ) {
                // Top Bar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(topSafeInsets)
                            .windowInsetsPadding(horizontalSafeInsets)
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("location_picker_back_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isLiveMode) "Share live location" else "Send current pin",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "to @$peerUsername • ${mapLayer.label} • ${String.format("%.1fx", camZoom)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        MapLayerToggleChip(
                            layer = mapLayer,
                            expanded = showLayerStrip,
                            onClick = { showLayerStrip = !showLayerStrip }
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

                    // Floating Multi-Layer Selector Strip
                    if (showLayerStrip) {
                        MapLayerSelectorStrip(
                            selectedLayer = mapLayer,
                            onSelectLayer = {
                                mapLayer = it
                                showLayerStrip = false
                            },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        )
                    } else if (currentFix == null) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.78f),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp, start = 16.dp, end = 16.dp)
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

                    // Floating Zoom (2x -> 21.5x) & Recenter Controls
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.End
                    ) {
                        MapRoundControlButton(
                            icon = Icons.Filled.Add,
                            contentDescription = "Zoom in",
                            onClick = { camZoom = (camZoom + 1.4f).coerceAtMost(FREE_MAP_MAX_ZOOM) }
                        )
                        MapRoundControlButton(
                            icon = Icons.Filled.Remove,
                            contentDescription = "Zoom out",
                            onClick = { camZoom = (camZoom - 1.4f).coerceAtLeast(FREE_MAP_MIN_ZOOM) }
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
                                    camZoom = 17.5f
                                }
                            }
                        )
                    }
                }

                // Anchored Bottom Action Card — Instant & Always Visible (Send Button Always Above System Bar!)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 4.dp,
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(bottomSafeInsets)
                            .windowInsetsPadding(horizontalSafeInsets)
                            .padding(
                                start = 14.dp,
                                end = 14.dp,
                                top = 12.dp,
                                bottom = 16.dp + fallbackBottomNavDp
                            ),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Mode Switcher: Live Location vs One-Time Pin
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = isLiveMode,
                                onClick = { isLiveMode = true },
                                leadingIcon = {
                                    Icon(Icons.Filled.ShareLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        "Live location",
                                        fontWeight = if (isLiveMode) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                    selectedLabelColor = OnlinePulseGreen,
                                    selectedLeadingIconColor = OnlinePulseGreen
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("share_live_location_option")
                            )
                            FilterChip(
                                selected = !isLiveMode,
                                onClick = { isLiveMode = false },
                                leadingIcon = {
                                    Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = {
                                    Text(
                                        "Current pin",
                                        fontWeight = if (!isLiveMode) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("send_current_location_option")
                            )
                        }

                        if (isLiveMode) {
                            // Duration Chips: 15m, 1h, 8h, Always, Custom
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val presets = listOf(
                                    15 to "15m",
                                    60 to "1h",
                                    480 to "8h",
                                    LocationMessagePayload.DURATION_ALWAYS to "Always"
                                )
                                presets.forEach { (mins, label) ->
                                    val isSelected = !isCustomDuration && selectedDurationMinutes == mins
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            isCustomDuration = false
                                            selectedDurationMinutes = mins
                                        },
                                        leadingIcon = if (mins == LocationMessagePayload.DURATION_ALWAYS) {
                                            { Icon(Icons.Filled.AllInclusive, contentDescription = null, modifier = Modifier.size(15.dp)) }
                                        } else null,
                                        label = {
                                            Text(
                                                label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                            selectedLabelColor = OnlinePulseGreen,
                                            selectedLeadingIconColor = OnlinePulseGreen
                                        ),
                                        modifier = Modifier.testTag("live_loc_dur_$mins")
                                    )
                                }
                                FilterChip(
                                    selected = isCustomDuration,
                                    onClick = { isCustomDuration = true },
                                    leadingIcon = {
                                        Icon(Icons.Filled.Schedule, contentDescription = null, modifier = Modifier.size(15.dp))
                                    },
                                    label = {
                                        Text(
                                            if (isCustomDuration) LocationGeoUtils.formatDurationLabel(effectiveDurationMinutes) else "Custom",
                                            fontWeight = if (isCustomDuration) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                        selectedLabelColor = OnlinePulseGreen,
                                        selectedLeadingIconColor = OnlinePulseGreen
                                    ),
                                    modifier = Modifier.testTag("live_loc_dur_custom")
                                )
                            }

                            // Inline Custom Time Stepper (Hours & Minutes)
                            if (isCustomDuration) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        CompactDurationStepper(
                                            label = "Hours",
                                            value = customHours,
                                            onDecrement = { customHours = (customHours - 1).coerceAtLeast(0) },
                                            onIncrement = { customHours = (customHours + 1).coerceAtMost(168) }
                                        )
                                        CompactDurationStepper(
                                            label = "Min",
                                            value = customMinutes,
                                            onDecrement = {
                                                customMinutes = if (customMinutes <= 5) {
                                                    if (customHours > 0) 0 else 5
                                                } else customMinutes - 5
                                            },
                                            onIncrement = { customMinutes = (customMinutes + 5).coerceAtMost(55) }
                                        )
                                    }
                                }
                            }
                        }

                        // Always-Visible Comment Input + Send Action Row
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
                                        .padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    if (liveCaption.isEmpty()) {
                                        Text(
                                            text = if (isLiveMode) {
                                                "Note (${LocationGeoUtils.formatDurationLabel(effectiveDurationMinutes)})…"
                                            } else {
                                                "Add note for current pin…"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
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

                            Button(
                                enabled = currentFix != null,
                                onClick = {
                                    val fix = currentFix ?: return@Button
                                    if (isLiveMode) {
                                        onStartLiveLocation(
                                            effectiveDurationMinutes,
                                            fix.latitude,
                                            fix.longitude,
                                            fix.accuracyMeters,
                                            liveCaption.trim()
                                        )
                                    } else {
                                        onSendCurrentLocation(
                                            fix.latitude,
                                            fix.longitude,
                                            fix.accuracyMeters,
                                            liveCaption.trim()
                                        )
                                    }
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(24.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OnlinePulseGreen,
                                    contentColor = Color.Black,
                                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("confirm_start_live_location_btn")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Send,
                                    contentDescription = "Send location",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isLiveMode) "Share" else "Send",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDurationStepper(
    label: String,
    value: Int,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onDecrement),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Remove, contentDescription = "Decrease $label", modifier = Modifier.size(18.dp))
        }
        Text(
            text = "$value",
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
            fontWeight = FontWeight.Bold
        )
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClick = onIncrement),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.Add, contentDescription = "Increase $label", modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * Full-screen silky-smooth Live Location & Multi-Layer Map Viewer (2x–21.5x zoom).
 */
@OptIn(ExperimentalLayoutApi::class)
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
    LaunchedEffect(payload.isLive, payload.isStopped, payload.expiresAt, payload.isAlwaysLive) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val isLiveNow = payload.isLiveActive(nowMs)
    var mapLayer by remember { mutableStateOf(FreeMapLayer.SATELLITE) }
    var showLayerStrip by remember { mutableStateOf(false) }
    var followTarget by remember { mutableStateOf(true) }
    var camLat by remember { mutableDoubleStateOf(payload.latitude) }
    var camLng by remember { mutableDoubleStateOf(payload.longitude) }
    var camZoom by remember { mutableFloatStateOf(16.8f) }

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
        ConfigureFullScreenLocationDialogWindow()
        val topSafeInsets = WindowInsets.statusBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top)
        val horizontalSafeInsets = WindowInsets.displayCutout
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .only(WindowInsetsSides.Horizontal)
        val bottomSafeInsets = WindowInsets.navigationBars
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .union(WindowInsets.ime)
            .only(WindowInsetsSides.Bottom)
        val fallbackBottomNavDp = rememberFallbackBottomNavDp(bottomSafeInsets)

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

            // Top floating HUD bar + optional layer selector strip
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .windowInsetsPadding(topSafeInsets)
                    .windowInsetsPadding(horizontalSafeInsets)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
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
                                    isLiveNow -> "LIVE • ${LocationGeoUtils.formatRemainingTime(payload.remainingMillis(nowMs), payload.isAlwaysLive)}"
                                    payload.isLive -> "Live location ended"
                                    else -> "Pinned Location"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }

                    MapLayerToggleChip(
                        layer = mapLayer,
                        expanded = showLayerStrip,
                        darkFloating = true,
                        onClick = { showLayerStrip = !showLayerStrip }
                    )
                }

                if (showLayerStrip) {
                    MapLayerSelectorStrip(
                        selectedLayer = mapLayer,
                        onSelectLayer = {
                            mapLayer = it
                            showLayerStrip = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Zoom (2x -> 21.5x) + Recenter buttons
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MapRoundControlButton(
                    icon = Icons.Filled.Add,
                    contentDescription = "Zoom in",
                    onClick = { camZoom = (camZoom + 1.4f).coerceAtMost(FREE_MAP_MAX_ZOOM) }
                )
                MapRoundControlButton(
                    icon = Icons.Filled.Remove,
                    contentDescription = "Zoom out",
                    onClick = { camZoom = (camZoom - 1.4f).coerceAtLeast(FREE_MAP_MIN_ZOOM) }
                )
                MapRoundControlButton(
                    icon = Icons.Filled.MyLocation,
                    contentDescription = "Center on pin",
                    tint = OnlinePulseGreen,
                    onClick = {
                        followTarget = true
                        camLat = payload.latitude
                        camLng = payload.longitude
                        camZoom = 17.5f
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
                        .windowInsetsPadding(bottomSafeInsets)
                        .windowInsetsPadding(horizontalSafeInsets)
                        .padding(
                            start = 18.dp,
                            end = 18.dp,
                            top = 16.dp,
                            bottom = 18.dp + fallbackBottomNavDp
                        ),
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
private fun MapLayerSelectorStrip(
    selectedLayer: FreeMapLayer,
    onSelectLayer: (FreeMapLayer) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = Color.Black.copy(alpha = 0.82f),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FreeMapLayer.entries.forEach { style ->
                val active = style == selectedLayer
                Surface(
                    color = if (active) OnlinePulseGreen else Color.White.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .clickable { onSelectLayer(style) }
                        .testTag("map_layer_option_${style.name.lowercase()}")
                ) {
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Color.Black else Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun MapLayerToggleChip(
    layer: FreeMapLayer,
    expanded: Boolean,
    darkFloating: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        color = when {
            expanded -> OnlinePulseGreen
            darkFloating -> Color.Black.copy(alpha = 0.74f)
            else -> MaterialTheme.colorScheme.primaryContainer
        },
        shape = RoundedCornerShape(50),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .testTag("map_layer_toggle_chip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = if (layer == FreeMapLayer.SATELLITE || layer == FreeMapLayer.PURE_SATELLITE) {
                    Icons.Filled.SatelliteAlt
                } else {
                    Icons.Filled.Layers
                },
                contentDescription = "Switch map layer",
                tint = when {
                    expanded -> Color.Black
                    darkFloating -> OnlinePulseGreen
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = layer.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = when {
                    expanded -> Color.Black
                    darkFloating -> Color.White
                    else -> MaterialTheme.colorScheme.onPrimaryContainer
                }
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

/**
 * Aligns full-screen Compose Dialog windows exactly with MainActivity's edge-to-edge cutout window
 * so Android 14/15/16 never offsets the dialog downward and pushes bottom action buttons off-screen.
 */
@Composable
private fun ConfigureFullScreenLocationDialogWindow() {
    val view = LocalView.current
    SideEffect {
        val win = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
        win.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        win.setDimAmount(0f)
        win.setLayout(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT
        )
        win.setGravity(Gravity.FILL)
        WindowCompat.setDecorFitsSystemWindows(win, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = win.attributes
            val desiredCutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (lp.layoutInDisplayCutoutMode != desiredCutout) {
                lp.layoutInDisplayCutoutMode = desiredCutout
                win.attributes = lp
            }
        }
        @Suppress("DEPRECATION")
        win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        win.decorView.post {
            runCatching {
                val controller = WindowCompat.getInsetsController(win, win.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.statusBars())
            }
        }
    }
}

/**
 * Fallback bottom navigation-bar padding when an OEM DialogWindow fails to dispatch
 * WindowInsets.navigationBars (returns 0px despite a visible bottom navigation bar).
 */
@Composable
private fun rememberFallbackBottomNavDp(dialogBottomInsets: WindowInsets): Dp {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dialogBottomPx = dialogBottomInsets.getBottom(density)
    if (dialogBottomPx > 0) return 0.dp
    val activityNavBottomPx = remember(context) {
        val activity = context.findHostActivity()
        val rootInsets = activity?.window?.decorView?.rootWindowInsets
        if (rootInsets != null) {
            WindowInsetsCompat.toWindowInsetsCompat(rootInsets)
                .getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())
                .bottom
        } else {
            0
        }
    }
    return with(density) { activityNavBottomPx.toDp() }
}

private tailrec fun Context.findHostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findHostActivity()
    else -> null
}

