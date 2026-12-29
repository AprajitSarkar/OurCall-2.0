package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.call.ActiveCallUiState
import com.example.call.FrontFlashStyle
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen glowing front camera light overlay drawn beneath call controls so sliders remain
 * crisp and easy to adjust while illuminating the user's face.
 */
@Composable
fun FrontScreenFlashOverlay(
    style: FrontFlashStyle,
    widthDp: Float,
    brightness: Float,
    modifier: Modifier = Modifier
) {
    if (style == FrontFlashStyle.OFF) return
    val clampedBright = brightness.coerceIn(0.25f, 1.0f)
    val clampedWidthDp = widthDp.coerceIn(8f, 56f)

    Canvas(modifier = modifier.fillMaxSize()) {
        val strokePx = clampedWidthDp.dp.toPx()
        val coreWhite = Color.White.copy(alpha = (0.72f + 0.28f * clampedBright).coerceIn(0f, 1f))
        val glowWhite = Color(0xFFFFFDF7).copy(alpha = (0.42f * clampedBright).coerceIn(0f, 1f))

        when (style) {
            FrontFlashStyle.BORDER -> {
                val outerPad = strokePx / 2f
                val corner = CornerRadius(38.dp.toPx(), 38.dp.toPx())
                // Soft inner glow bloom
                drawRoundRect(
                    color = glowWhite,
                    topLeft = Offset(outerPad, outerPad),
                    size = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f)),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx * 1.9f)
                )
                // Crisp solid white border hugging all 4 edges
                drawRoundRect(
                    color = coreWhite,
                    topLeft = Offset(outerPad, outerPad),
                    size = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f)),
                    cornerRadius = corner,
                    style = Stroke(width = strokePx)
                )
            }
            FrontFlashStyle.CIRCLE -> {
                val center = Offset(size.width / 2f, size.height * 0.44f)
                val maxDiameter = min(size.width, size.height) * 0.90f
                val radius = ((maxDiameter - strokePx) / 2f).coerceAtLeast(24.dp.toPx())
                // Subtle corner edge wash for even facial fill
                drawRect(color = Color.White.copy(alpha = 0.08f * clampedBright))
                // Outer halo glow
                drawCircle(
                    color = glowWhite,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokePx * 2.0f)
                )
                // Primary ring light
                drawCircle(
                    color = coreWhite,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokePx)
                )
            }
            FrontFlashStyle.SOFTBOX -> {
                val band = (strokePx * 2.6f).coerceAtLeast(42.dp.toPx())
                // Top soft edge
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(coreWhite, glowWhite, Color.Transparent),
                        startY = 0f,
                        endY = band
                    ),
                    size = Size(size.width, band)
                )
                // Bottom soft edge
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(Color.Transparent, glowWhite, coreWhite),
                        startY = (size.height - band).coerceAtLeast(0f),
                        endY = size.height
                    ),
                    topLeft = Offset(0f, (size.height - band).coerceAtLeast(0f)),
                    size = Size(size.width, band)
                )
                // Left soft edge
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(coreWhite, glowWhite, Color.Transparent),
                        startX = 0f,
                        endX = band
                    ),
                    size = Size(band, size.height)
                )
                // Right soft edge
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(Color.Transparent, glowWhite, coreWhite),
                        startX = (size.width - band).coerceAtLeast(0f),
                        endX = size.width
                    ),
                    topLeft = Offset((size.width - band).coerceAtLeast(0f), 0f),
                    size = Size(band, size.height)
                )
            }
            FrontFlashStyle.OFF -> Unit
        }
    }
}

/**
 * Compact glass control panel opened on long-press of Switch Camera (or via Peer Flash chip).
 * Lets either user control BOTH their own flash and the other peer's flash (front ring/border
 * style, width, brightness OR back LED torch) simultaneously.
 */
@Composable
fun InCallFlashControlPanel(
    callState: ActiveCallUiState,
    initialTargetIsPeer: Boolean = false,
    onSetLocalFrontFlash: (FrontFlashStyle, Float, Float) -> Unit,
    onToggleLocalBackTorch: () -> Unit,
    onSetRemoteFrontFlash: (FrontFlashStyle, Float, Float) -> Unit,
    onSetRemoteBackFlash: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var targetIsPeer by remember(initialTargetIsPeer) { mutableStateOf(initialTargetIsPeer) }

    val targetIsFront = if (targetIsPeer) callState.peerTelemetry.isFrontCamera else callState.isFrontCamera
    val activeStyle = if (targetIsPeer) callState.peerTelemetry.frontFlashStyle else callState.localFrontFlashStyle
    val activeWidth = if (targetIsPeer) callState.peerTelemetry.frontFlashWidthDp else callState.localFrontFlashWidthDp
    val activeBrightness = if (targetIsPeer) callState.peerTelemetry.frontFlashBrightness else callState.localFrontFlashBrightness
    val activeBackTorch = if (targetIsPeer) callState.peerTelemetry.isTorchEnabled else callState.isLocalTorchEnabled

    val peerShortName = callState.peerUsername.ifBlank { "Peer" }.take(12)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 420.dp)
            .padding(horizontal = 16.dp)
            .testTag("flash_control_panel"),
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF0E141B).copy(alpha = 0.88f),
        tonalElevation = 8.dp,
        border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header + Me / @Peer target toggle + Close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF59E0B).copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FlashOn,
                            contentDescription = null,
                            tint = Color(0xFFFBBF24),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = if (targetIsFront) "Screen Flash" else "Back Flash",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("flash_panel_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close flash controls",
                        tint = Color.White.copy(alpha = 0.82f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Segmented Target Toggle: Me vs @Peer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FlashTargetTab(
                    label = "My Phone",
                    selected = !targetIsPeer,
                    testTag = "flash_target_me",
                    modifier = Modifier.weight(1f),
                    onClick = { targetIsPeer = false }
                )
                FlashTargetTab(
                    label = "@$peerShortName",
                    selected = targetIsPeer,
                    testTag = "flash_target_peer",
                    modifier = Modifier.weight(1f),
                    onClick = { targetIsPeer = true }
                )
            }

            if (targetIsFront) {
                // 4 Front Flash Style Options
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FlashStyleTile(
                        icon = Icons.Filled.CropFree,
                        label = "Border",
                        selected = activeStyle == FrontFlashStyle.BORDER,
                        testTag = "flash_style_border",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(FrontFlashStyle.BORDER, activeWidth, activeBrightness)
                            } else {
                                onSetLocalFrontFlash(FrontFlashStyle.BORDER, activeWidth, activeBrightness)
                            }
                        }
                    )
                    FlashStyleTile(
                        icon = Icons.Filled.RadioButtonUnchecked,
                        label = "Circle",
                        selected = activeStyle == FrontFlashStyle.CIRCLE,
                        testTag = "flash_style_circle",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(FrontFlashStyle.CIRCLE, activeWidth, activeBrightness)
                            } else {
                                onSetLocalFrontFlash(FrontFlashStyle.CIRCLE, activeWidth, activeBrightness)
                            }
                        }
                    )
                    FlashStyleTile(
                        icon = Icons.Filled.BlurOn,
                        label = "Softbox",
                        selected = activeStyle == FrontFlashStyle.SOFTBOX,
                        testTag = "flash_style_softbox",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(FrontFlashStyle.SOFTBOX, activeWidth, activeBrightness)
                            } else {
                                onSetLocalFrontFlash(FrontFlashStyle.SOFTBOX, activeWidth, activeBrightness)
                            }
                        }
                    )
                    FlashStyleTile(
                        icon = Icons.Filled.FlashOff,
                        label = "Off",
                        selected = activeStyle == FrontFlashStyle.OFF,
                        testTag = "flash_style_off",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(FrontFlashStyle.OFF, activeWidth, activeBrightness)
                            } else {
                                onSetLocalFrontFlash(FrontFlashStyle.OFF, activeWidth, activeBrightness)
                            }
                        }
                    )
                }

                // Width slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Border Width",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.80f)
                        )
                        Text(
                            text = "${activeWidth.roundToInt()} dp",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                    Slider(
                        value = activeWidth.coerceIn(8f, 56f),
                        onValueChange = { nextW ->
                            val effectiveStyle = if (activeStyle == FrontFlashStyle.OFF) FrontFlashStyle.BORDER else activeStyle
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(effectiveStyle, nextW, activeBrightness)
                            } else {
                                onSetLocalFrontFlash(effectiveStyle, nextW, activeBrightness)
                            }
                        },
                        valueRange = 8f..56f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color(0xFFFBBF24),
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("flash_width_slider")
                    )
                }

                // Brightness slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Brightness",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.80f)
                        )
                        Text(
                            text = "${(activeBrightness * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                    Slider(
                        value = activeBrightness.coerceIn(0.25f, 1.0f),
                        onValueChange = { nextB ->
                            val effectiveStyle = if (activeStyle == FrontFlashStyle.OFF) FrontFlashStyle.BORDER else activeStyle
                            if (targetIsPeer) {
                                onSetRemoteFrontFlash(effectiveStyle, activeWidth, nextB)
                            } else {
                                onSetLocalFrontFlash(effectiveStyle, activeWidth, nextB)
                            }
                        },
                        valueRange = 0.25f..1.0f,
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("flash_brightness_slider")
                    )
                }
            } else {
                // Back camera LED torch toggle
                val bg by animateColorAsState(
                    targetValue = if (activeBackTorch) Color(0xFFF59E0B) else Color.White.copy(alpha = 0.12f),
                    animationSpec = tween(180),
                    label = "back_flash_bg"
                )
                val fg by animateColorAsState(
                    targetValue = if (activeBackTorch) Color(0xFF14120C) else Color.White,
                    animationSpec = tween(180),
                    label = "back_flash_fg"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(bg)
                        .clickable {
                            if (targetIsPeer) {
                                onSetRemoteBackFlash(!activeBackTorch)
                            } else {
                                onToggleLocalBackTorch()
                            }
                        }
                        .semantics {
                            role = Role.Button
                            contentDescription = if (activeBackTorch) "Turn off back flash" else "Turn on back flash"
                        }
                        .testTag("flash_back_torch_toggle")
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = if (activeBackTorch) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (activeBackTorch) "Back Flash ON" else "Turn ON Back Flash",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = fg
                    )
                }
                Text(
                    text = "Switch to Front camera to use Border / Circle screen ring light.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f)
                )
            }
        }
    }
}

@Composable
private fun FlashTargetTab(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) Color.White else Color.Transparent,
        animationSpec = tween(160),
        label = "flash_tab_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) Color(0xFF0E141B) else Color.White.copy(alpha = 0.78f),
        animationSpec = tween(160),
        label = "flash_tab_fg"
    )
    Box(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .semantics { role = Role.Tab }
            .testTag(testTag)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 13.sp
            ),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FlashStyleTile(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        targetValue = if (selected) Color.White else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(160),
        label = "flash_style_bg"
    )
    val fg by animateColorAsState(
        targetValue = if (selected) Color(0xFF0E141B) else Color.White,
        animationSpec = tween(160),
        label = "flash_style_fg"
    )
    Column(
        modifier = modifier
            .height(62.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = if (selected) Color.White else Color.White.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp)
            )
            .clickable(onClick = onClick)
            .semantics {
                role = Role.Button
                contentDescription = "$label screen flash"
            }
            .testTag(testTag)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            ),
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
