package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen

enum class TimerUnit(val shortLabel: String, val multiplierSeconds: Long) {
    SECONDS("S", 1L),
    MINUTES("M", 60L),
    HOURS("H", 3600L)
}

object SelfDestructTimerUtil {
    const val MIN_TIMER_SECONDS = 2L
    val PRESET_NUMBERS = listOf(2, 5, 10, 30)

    fun computeSeconds(value: Int, unit: TimerUnit): Long {
        val raw = value.toLong() * unit.multiplierSeconds
        return raw.coerceAtLeast(MIN_TIMER_SECONDS)
    }

    fun formatDurationShort(totalSeconds: Long): String {
        if (totalSeconds <= 0L) return "One-Click"
        val hrs = totalSeconds / 3600L
        val mins = (totalSeconds % 3600L) / 60L
        val secs = totalSeconds % 60L
        return buildString {
            if (hrs > 0L) append("${hrs}h")
            if (mins > 0L) {
                if (isNotEmpty()) append(" ")
                append("${mins}m")
            }
            if (secs > 0L || isEmpty()) {
                if (isNotEmpty()) append(" ")
                append("${secs}s")
            }
        }
    }

    fun formatCountdownClock(remainingSeconds: Long): String {
        val safe = remainingSeconds.coerceAtLeast(0L)
        val hrs = safe / 3600L
        val mins = (safe % 3600L) / 60L
        val secs = safe % 60L
        return if (hrs > 0L) {
            String.format("%02d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format("%02d:%02d", mins, secs)
        }
    }
}

/**
 * Reusable View-Once + Disappearing Timer selector for both In-Call Popups and Chat Media/Files.
 * Supports number presets (2, 5, 10, 30, Custom) paired with S / M / H units, enforcing a 2-second minimum.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelfDestructTimerPicker(
    isViewOnce: Boolean,
    timerSeconds: Long,
    onViewOnceChanged: (Boolean) -> Unit,
    onTimerSecondsChanged: (Long) -> Unit,
    isFileItem: Boolean = false,
    darkOverlayStyle: Boolean = false,
    modifier: Modifier = Modifier
) {
    var timerEnabled by remember(isViewOnce) { mutableStateOf(timerSeconds >= SelfDestructTimerUtil.MIN_TIMER_SECONDS) }
    var selectedPreset by remember { mutableStateOf<Int?>(10) }
    var isCustomMode by remember { mutableStateOf(false) }
    var customInput by remember { mutableStateOf("15") }
    var selectedUnit by remember { mutableStateOf(TimerUnit.SECONDS) }

    fun pushCurrentTimer() {
        if (!timerEnabled) {
            onTimerSecondsChanged(0L)
            return
        }
        val num = if (isCustomMode) {
            customInput.filter { it.isDigit() }.toIntOrNull() ?: 2
        } else {
            selectedPreset ?: 10
        }
        val safeNum = if (selectedUnit == TimerUnit.SECONDS) num.coerceAtLeast(2) else num.coerceAtLeast(1)
        onTimerSecondsChanged(SelfDestructTimerUtil.computeSeconds(safeNum, selectedUnit))
    }

    val containerBg = if (darkOverlayStyle) {
        Color.White.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val primaryText = if (darkOverlayStyle) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryText = if (darkOverlayStyle) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant
    val borderCol = if (darkOverlayStyle) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outlineVariant

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(0.8.dp, borderCol, RoundedCornerShape(16.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Row 1: View Once / One-Click switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.LooksOne,
                        contentDescription = null,
                        tint = if (isViewOnce) OnlinePulseGreen else secondaryText,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Text(
                            text = if (isFileItem) "One-Click File (Auto-Expire)" else "View Once (Auto-Delete)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryText
                        )
                        Text(
                            text = when {
                                !isViewOnce -> "Recipient can view & keep normally"
                                timerSeconds >= 2L -> "Auto-closes & wipes after ${SelfDestructTimerUtil.formatDurationShort(timerSeconds)}"
                                isFileItem -> "Deletes immediately after recipient opens it"
                                else -> "Deletes as soon as recipient closes it"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isViewOnce) OnlinePulseGreen else secondaryText
                        )
                    }
                }
                Switch(
                    checked = isViewOnce,
                    onCheckedChange = { checked ->
                        onViewOnceChanged(checked)
                        if (!checked) {
                            timerEnabled = false
                            onTimerSecondsChanged(0L)
                        }
                    },
                    modifier = Modifier.testTag("view_once_switch")
                )
            }

            // Row 2: Optional Auto-Close Timer (Number Presets + S/M/H + Custom)
            AnimatedVisibility(
                visible = isViewOnce,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Timer,
                                contentDescription = null,
                                tint = if (timerEnabled) OnlinePulseGreen else secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Self-Destruct Timer",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = primaryText
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = !timerEnabled,
                                onClick = {
                                    timerEnabled = false
                                    onTimerSecondsChanged(0L)
                                },
                                label = { Text("Off", maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                    selectedLabelColor = OnlinePulseGreen,
                                    labelColor = secondaryText
                                ),
                                modifier = Modifier.testTag("timer_off_chip")
                            )
                            FilterChip(
                                selected = timerEnabled,
                                onClick = {
                                    timerEnabled = true
                                    pushCurrentTimer()
                                },
                                label = { Text("Set Timer", maxLines = 1) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                    selectedLabelColor = OnlinePulseGreen,
                                    labelColor = secondaryText
                                ),
                                modifier = Modifier.testTag("timer_on_chip")
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = timerEnabled,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // Number selection chips: 2, 5, 10, 30, Custom
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                SelfDestructTimerUtil.PRESET_NUMBERS.forEach { num ->
                                    val isSelected = !isCustomMode && selectedPreset == num
                                    FilterChip(
                                        selected = isSelected,
                                        onClick = {
                                            isCustomMode = false
                                            selectedPreset = num
                                            pushCurrentTimer()
                                        },
                                        label = {
                                            Text(
                                                text = "$num",
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                            selectedLabelColor = OnlinePulseGreen,
                                            labelColor = primaryText
                                        ),
                                        modifier = Modifier.testTag("timer_num_$num")
                                    )
                                }
                                FilterChip(
                                    selected = isCustomMode,
                                    onClick = {
                                        isCustomMode = true
                                        pushCurrentTimer()
                                    },
                                    label = { Text("Custom", maxLines = 1) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = OnlinePulseGreen.copy(alpha = 0.22f),
                                        selectedLabelColor = OnlinePulseGreen,
                                        labelColor = primaryText
                                    ),
                                    modifier = Modifier.testTag("timer_num_custom")
                                )
                            }

                            // Custom numeric input + Unit selector (S / M / H)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isCustomMode) {
                                    OutlinedTextField(
                                        value = customInput,
                                        onValueChange = { raw ->
                                            val digits = raw.filter { it.isDigit() }.take(4)
                                            customInput = digits
                                            val parsed = digits.toIntOrNull()
                                            if (parsed != null && parsed > 0) {
                                                val safe = if (selectedUnit == TimerUnit.SECONDS) parsed.coerceAtLeast(2) else parsed
                                                onTimerSecondsChanged(SelfDestructTimerUtil.computeSeconds(safe, selectedUnit))
                                            }
                                        },
                                        singleLine = true,
                                        label = { Text("Time") },
                                        placeholder = { Text("e.g. 15") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("timer_custom_input")
                                    )
                                } else {
                                    Text(
                                        text = "Unit:",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = secondaryText
                                    )
                                }

                                // Unit pills: S | M | H
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TimerUnit.entries.forEach { unit ->
                                        val active = selectedUnit == unit
                                        Box(
                                            modifier = Modifier
                                                .size(width = 44.dp, height = 38.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(
                                                    if (active) OnlinePulseGreen else containerBg
                                                )
                                                .border(
                                                    1.dp,
                                                    if (active) OnlinePulseGreen else borderCol,
                                                    RoundedCornerShape(10.dp)
                                                )
                                                .clickable {
                                                    selectedUnit = unit
                                                    pushCurrentTimer()
                                                }
                                                .testTag("timer_unit_${unit.shortLabel}"),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = unit.shortLabel,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontFamily = MonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = if (active) Color(0xFF04140B) else primaryText
                                            )
                                        }
                                    }
                                }
                            }

                            if (selectedUnit == TimerUnit.SECONDS && isCustomMode && (customInput.toIntOrNull() ?: 2) < 2) {
                                Text(
                                    text = "Minimum timer is 2 seconds (auto-adjusted to 2s).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFF59E0B)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
