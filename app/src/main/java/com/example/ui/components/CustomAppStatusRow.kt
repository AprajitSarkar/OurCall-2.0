package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Custom in-app top status bar rendered inside the DisplayCutout/status-bar region
 * when the Android system status bar is hidden:
 * - Left: live animated 12-hour clock with seconds (hh:mm:ss a)
 * - Center: respects physical camera cutout dead-zone automatically
 * - Right: ONLY the currently active network icon + proportional Canvas DynamicBatteryIcon + %
 */
@Composable
fun CustomAppStatusRow(
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    modifier: Modifier = Modifier
) {
    val status by SystemStatusMonitor.rememberSystemStatus()
    val cutout = rememberCutoutGeometry()

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val hmFormatter = remember { SimpleDateFormat("hh:mm:", Locale.getDefault()) }
    val secFormatter = remember { SimpleDateFormat("ss", Locale.getDefault()) }
    val amPmFormatter = remember { SimpleDateFormat(" a", Locale.getDefault()) }

    val date = remember(nowMillis) { Date(nowMillis) }
    val hmPart = hmFormatter.format(date)
    val secPart = secFormatter.format(date)
    val amPmPart = amPmFormatter.format(date)

    val topPadding = if (cutout.hasTopCutout) {
        cutout.cutoutTopDp.coerceIn(6.dp, 22.dp)
    } else {
        8.dp
    }
    val rowHeight = if (cutout.hasTopCutout) {
        cutout.cutoutHeightDp.coerceIn(26.dp, 38.dp)
    } else {
        28.dp
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding, start = 16.dp, end = 16.dp, bottom = 4.dp)
            .height(rowHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Left: animated 12-hour clock with ticking seconds
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = hmPart,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp
                ),
                color = contentColor
            )
            AnimatedContent(
                targetState = secPart,
                modifier = Modifier.graphicsLayer { },
                transitionSpec = {
                    (slideInVertically(tween(200)) { -it / 2 } + fadeIn(tween(180))) togetherWith
                        (slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(140)))
                },
                label = "clock_seconds"
            ) { sec ->
                Text(
                    text = sec,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    ),
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = amPmPart,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 10.sp
                ),
                color = contentColor.copy(alpha = 0.78f)
            )
        }

        // Center spacer respecting physical center punch-hole/notch
        if (cutout.isTopCenterCutout) {
            Spacer(modifier = Modifier.width((cutout.cutoutWidthDp + 12.dp).coerceAtMost(110.dp)))
        }

        // Right: ONLY active network icon + proportional Canvas battery + percentage
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            val (netIcon, netTint) = when (status.networkType) {
                ActiveNetworkType.WIFI -> Icons.Filled.Wifi to contentColor
                ActiveNetworkType.CELLULAR -> Icons.Filled.SignalCellularAlt to contentColor
                ActiveNetworkType.ETHERNET -> Icons.Filled.SettingsEthernet to contentColor
                ActiveNetworkType.OFFLINE -> Icons.Filled.CloudOff to CallCrimsonDark
            }
            Icon(
                imageVector = netIcon,
                contentDescription = status.networkType.label,
                tint = netTint,
                modifier = Modifier.size(15.dp)
            )

            DynamicBatteryIcon(
                percent = status.batteryPercent,
                isCharging = status.isCharging,
                outlineColor = contentColor.copy(alpha = 0.78f)
            )

            Text(
                text = "${status.batteryPercent}%",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp
                ),
                color = when {
                    status.isCharging -> OnlinePulseGreen
                    status.batteryPercent <= 15 -> CallCrimsonDark
                    status.batteryPercent <= 30 -> Color(0xFFF59E0B)
                    else -> contentColor
                }
            )
        }
    }
}

/**
 * Canvas battery icon with proportional 0%-100% fill:
 * - Charging: Emerald Green + lightning bolt
 * - <= 15%: Crimson Red
 * - <= 30%: Amber
 * - > 30%: Crisp white/foreground fill
 */
@Composable
fun DynamicBatteryIcon(
    percent: Int,
    isCharging: Boolean,
    outlineColor: Color,
    modifier: Modifier = Modifier
) {
    val clamped = percent.coerceIn(0, 100)
    val fillColor = when {
        isCharging -> OnlinePulseGreen
        clamped <= 15 -> CallCrimsonDark
        clamped <= 30 -> Color(0xFFF59E0B)
        else -> outlineColor
    }

    Box(
        modifier = modifier.size(width = 25.dp, height = 13.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val capWidth = size.width * 0.10f
            val bodyWidth = size.width - capWidth - 1.5.dp.toPx()
            val bodyHeight = size.height
            val strokePx = 1.2.dp.toPx()
            val radius = 2.6.dp.toPx()

            // Outer battery casing
            drawRoundRect(
                color = outlineColor,
                topLeft = Offset(strokePx / 2f, strokePx / 2f),
                size = Size(bodyWidth - strokePx, bodyHeight - strokePx),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = strokePx)
            )

            // Positive terminal cap
            val capHeight = bodyHeight * 0.44f
            drawRoundRect(
                color = outlineColor,
                topLeft = Offset(bodyWidth + 1.dp.toPx(), (bodyHeight - capHeight) / 2f),
                size = Size(capWidth, capHeight),
                cornerRadius = CornerRadius(1.2.dp.toPx(), 1.2.dp.toPx())
            )

            // Proportional inner fill
            val pad = strokePx + 1.2.dp.toPx()
            val maxInnerWidth = (bodyWidth - pad * 2f).coerceAtLeast(0f)
            val fillWidth = maxInnerWidth * (clamped / 100f)
            if (fillWidth > 0.5f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(pad, pad),
                    size = Size(fillWidth, (bodyHeight - pad * 2f).coerceAtLeast(1f)),
                    cornerRadius = CornerRadius(1.4.dp.toPx(), 1.4.dp.toPx())
                )
            }
        }

        if (isCharging) {
            Icon(
                imageVector = Icons.Filled.Bolt,
                contentDescription = "Charging",
                tint = Color.Black,
                modifier = Modifier
                    .padding(end = 2.dp)
                    .size(10.dp)
            )
        }
    }
}
