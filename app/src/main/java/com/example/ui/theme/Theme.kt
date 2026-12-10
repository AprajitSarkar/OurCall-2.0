package com.example.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.ThemeMode

val LocalSurfaceTransparency = staticCompositionLocalOf { 0.94f }
val LocalBackgroundStyle = staticCompositionLocalOf { AppBackgroundStyle.WHATSAPP_DOODLES }
val LocalThemePreset = staticCompositionLocalOf { AppThemePreset.OBSIDIAN_EMERALD }

private fun buildDarkScheme(preset: AppThemePreset, transparency: Float): ColorScheme {
    val (primary, onPrimary, container, onContainer, bg, surfaceContainer, surfaceHigh) = when (preset) {
        AppThemePreset.OBSIDIAN_EMERALD -> ThemePalette(
            Color(0xFF00C896), Color(0xFF001F16), Color(0xFF0B352A), Color(0xFFA7F3DF),
            Color(0xFF0A0E12), Color(0xFF12181E), Color(0xFF18212A)
        )
        AppThemePreset.MIDNIGHT_OCEAN -> ThemePalette(
            Color(0xFF38BDF8), Color(0xFF022030), Color(0xFF0C2D48), Color(0xFFBAE6FD),
            Color(0xFF070D16), Color(0xFF0F1928), Color(0xFF162438)
        )
        AppThemePreset.AMOLED_CRIMSON -> ThemePalette(
            Color(0xFFF43F5E), Color(0xFF2B000B), Color(0xFF3B0D19), Color(0xFFFECDD3),
            Color(0xFF000000), Color(0xFF110C0E), Color(0xFF1C1317)
        )
        AppThemePreset.ROYAL_VIOLET -> ThemePalette(
            Color(0xFFA855F7), Color(0xFF1E0536), Color(0xFF2E124D), Color(0xFFE9D5FF),
            Color(0xFF0B0814), Color(0xFF151024), Color(0xFF1F1835)
        )
        AppThemePreset.WARM_AMBER -> ThemePalette(
            Color(0xFFF59E0B), Color(0xFF261700), Color(0xFF3B2506), Color(0xFFFDE68A),
            Color(0xFF0E0B07), Color(0xFF1A150E), Color(0xFF251E14)
        )
    }
    val alpha = transparency.coerceIn(0.70f, 1.0f)
    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = primary,
        onSecondary = onPrimary,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        background = bg,
        onBackground = ObsidianOnSurface,
        surface = bg.copy(alpha = alpha),
        onSurface = ObsidianOnSurface,
        surfaceContainer = surfaceContainer.copy(alpha = alpha),
        surfaceContainerHigh = surfaceHigh.copy(alpha = alpha),
        surfaceVariant = surfaceHigh.copy(alpha = alpha),
        onSurfaceVariant = ObsidianOnSurfaceMuted,
        outline = ObsidianHairline,
        outlineVariant = ObsidianHairline,
        error = CallCrimsonDark,
        onError = OnCallCrimsonDark
    )
}

private fun buildLightScheme(preset: AppThemePreset, transparency: Float): ColorScheme {
    val (primary, container, onContainer) = when (preset) {
        AppThemePreset.OBSIDIAN_EMERALD -> Triple(Color(0xFF008069), Color(0xFFD8F5EC), Color(0xFF002117))
        AppThemePreset.MIDNIGHT_OCEAN -> Triple(Color(0xFF0284C7), Color(0xFFE0F2FE), Color(0xFF082F49))
        AppThemePreset.AMOLED_CRIMSON -> Triple(Color(0xFFE11D48), Color(0xFFFFE4E6), Color(0xFF4C0519))
        AppThemePreset.ROYAL_VIOLET -> Triple(Color(0xFF7C3AED), Color(0xFFEDE9FE), Color(0xFF2E1065))
        AppThemePreset.WARM_AMBER -> Triple(Color(0xFFD97706), Color(0xFFFEF3C7), Color(0xFF451A03))
    }
    val alpha = transparency.coerceIn(0.70f, 1.0f)
    return lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = container,
        onPrimaryContainer = onContainer,
        secondary = primary,
        onSecondary = Color.White,
        secondaryContainer = container,
        onSecondaryContainer = onContainer,
        background = LightBackground,
        onBackground = LightOnSurface,
        surface = LightSurface.copy(alpha = alpha),
        onSurface = LightOnSurface,
        surfaceContainer = LightSurfaceContainer.copy(alpha = alpha),
        surfaceContainerHigh = LightSurfaceHigh.copy(alpha = alpha),
        surfaceVariant = LightSurfaceHigh.copy(alpha = alpha),
        onSurfaceVariant = LightOnSurfaceMuted,
        outline = LightHairline,
        outlineVariant = LightHairline,
        error = CallCrimsonLight,
        onError = OnCallCrimsonLight
    )
}

private data class ThemePalette(
    val primary: Color,
    val onPrimary: Color,
    val container: Color,
    val onContainer: Color,
    val background: Color,
    val surfaceContainer: Color,
    val surfaceHigh: Color
)

val OurCallShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PulseCallTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    themePreset: AppThemePreset = AppThemePreset.OBSIDIAN_EMERALD,
    backgroundStyle: AppBackgroundStyle = AppBackgroundStyle.WHATSAPP_DOODLES,
    surfaceTransparency: Float = 0.94f,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (darkTheme) {
        buildDarkScheme(themePreset, surfaceTransparency)
    } else {
        buildLightScheme(themePreset, surfaceTransparency)
    }

    CompositionLocalProvider(
        LocalContentColor provides colorScheme.onBackground,
        LocalSurfaceTransparency provides surfaceTransparency,
        LocalBackgroundStyle provides backgroundStyle,
        LocalThemePreset provides themePreset
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = OurCallShapes,
            content = content
        )
    }
}

/**
 * Renders the user-selected wallpaper style (WhatsApp Doodles, Pure Black, Soft Glow, Clean Grid)
 * smoothly behind app and chat screens without allocating heavy bitmaps.
 */
@Composable
fun OurCallWallpaperCanvas(
    style: AppBackgroundStyle = LocalBackgroundStyle.current,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    val onBg = MaterialTheme.colorScheme.onBackground

    Canvas(modifier = modifier.fillMaxSize()) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        when (style) {
            AppBackgroundStyle.PURE_BLACK -> {
                drawRect(color = Color.Black)
            }
            AppBackgroundStyle.SOFT_GLOW -> {
                drawRect(color = bg)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.18f), Color.Transparent),
                        center = Offset(size.width * 0.2f, size.height * 0.18f),
                        radius = size.maxDimension * 0.65f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = 0.12f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.82f),
                        radius = size.maxDimension * 0.55f
                    )
                )
            }
            AppBackgroundStyle.CLEAN_GRID -> {
                drawRect(color = bg)
                val step = 36.dp.toPx().coerceAtLeast(4f)
                val gridColor = onBg.copy(alpha = 0.045f)
                var x = 0f
                while (x < size.width) {
                    drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
            AppBackgroundStyle.WHATSAPP_DOODLES -> {
                drawRect(color = bg)
                val motifColor = onBg.copy(alpha = 0.048f)
                val accentMotif = primary.copy(alpha = 0.055f)
                val cell = 56.dp.toPx().coerceAtLeast(8f)
                val cols = (size.width / cell).toInt() + 1
                val rows = (size.height / cell).toInt() + 1
                for (r in 0..rows) {
                    for (c in 0..cols) {
                        val cx = c * cell + if (r % 2 == 1) cell * 0.5f else 0f
                        val cy = r * cell
                        when ((r * 3 + c) % 4) {
                            0 -> drawCircle(
                                color = accentMotif,
                                radius = 7.dp.toPx(),
                                center = Offset(cx, cy),
                                style = Stroke(width = 1.4.dp.toPx())
                            )
                            1 -> drawLine(
                                color = motifColor,
                                start = Offset(cx - 7.dp.toPx(), cy - 4.dp.toPx()),
                                end = Offset(cx + 7.dp.toPx(), cy + 4.dp.toPx()),
                                strokeWidth = 1.4.dp.toPx()
                            )
                            2 -> drawCircle(
                                color = motifColor,
                                radius = 3.dp.toPx(),
                                center = Offset(cx, cy)
                            )
                            else -> drawLine(
                                color = accentMotif,
                                start = Offset(cx - 6.dp.toPx(), cy + 5.dp.toPx()),
                                end = Offset(cx + 6.dp.toPx(), cy - 5.dp.toPx()),
                                strokeWidth = 1.4.dp.toPx()
                            )
                        }
                    }
                }
            }
        }
    }
}
