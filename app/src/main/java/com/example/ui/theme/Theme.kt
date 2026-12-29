package com.example.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.ThemeMode

val LocalSurfaceTransparency = staticCompositionLocalOf { 1.0f }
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
    // Default/high values (>= 0.90f) stay strictly opaque to eliminate full-screen GPU overdraw at 120Hz
    val alpha = if (transparency >= 0.90f) 1.0f else transparency.coerceIn(0.70f, 1.0f)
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
    // Default/high values (>= 0.90f) stay strictly opaque to eliminate full-screen GPU overdraw at 120Hz
    val alpha = if (transparency >= 0.90f) 1.0f else transparency.coerceIn(0.70f, 1.0f)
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
    surfaceTransparency: Float = 1.0f,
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
 * using a cached BitmapShader / Brush inside a dedicated GPU layer so scrolling stays locked at 120Hz+
 * with a single draw call per frame instead of hundreds of immediate-mode vector strokes.
 */
@Composable
fun OurCallWallpaperCanvas(
    style: AppBackgroundStyle = LocalBackgroundStyle.current,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    val onBg = MaterialTheme.colorScheme.onBackground

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { }
            .drawWithCache {
                when (style) {
                    AppBackgroundStyle.PURE_BLACK -> {
                        onDrawBehind {
                            drawRect(color = Color.Black)
                        }
                    }
                    AppBackgroundStyle.SOFT_GLOW -> {
                        val glowTop = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.18f), Color.Transparent),
                            center = Offset(size.width * 0.2f, size.height * 0.18f),
                            radius = size.maxDimension * 0.65f
                        )
                        val glowBottom = Brush.radialGradient(
                            colors = listOf(primary.copy(alpha = 0.12f), Color.Transparent),
                            center = Offset(size.width * 0.85f, size.height * 0.82f),
                            radius = size.maxDimension * 0.55f
                        )
                        onDrawBehind {
                            drawRect(color = bg)
                            drawRect(brush = glowTop)
                            drawRect(brush = glowBottom)
                        }
                    }
                    AppBackgroundStyle.CLEAN_GRID -> {
                        val stepPx = 36.dp.toPx().toInt().coerceAtLeast(16)
                        val tile = Bitmap.createBitmap(stepPx, stepPx, Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(tile)
                        c.drawColor(bg.toArgb())
                        val linePaint = Paint().apply {
                            color = onBg.copy(alpha = 0.045f).toArgb()
                            strokeWidth = 1f
                        }
                        c.drawLine(0f, 0f, 0f, stepPx.toFloat(), linePaint)
                        c.drawLine(0f, 0f, stepPx.toFloat(), 0f, linePaint)
                        val shaderPaint = Paint().apply {
                            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                        }
                        onDrawBehind {
                            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                        }
                    }
                    AppBackgroundStyle.WHATSAPP_DOODLES -> {
                        val cellPx = 56.dp.toPx().toInt().coerceAtLeast(24)
                        val tileSize = cellPx * 4
                        val tile = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
                        val c = android.graphics.Canvas(tile)
                        c.drawColor(bg.toArgb())
                        val strokeWidthPx = 1.4.dp.toPx()
                        val motifStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = onBg.copy(alpha = 0.048f).toArgb()
                            this.style = Paint.Style.STROKE
                            strokeWidth = strokeWidthPx
                        }
                        val motifFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = onBg.copy(alpha = 0.048f).toArgb()
                            this.style = Paint.Style.FILL
                        }
                        val accentStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = primary.copy(alpha = 0.055f).toArgb()
                            this.style = Paint.Style.STROKE
                            strokeWidth = strokeWidthPx
                        }
                        val r7 = 7.dp.toPx()
                        val r6 = 6.dp.toPx()
                        val r5 = 5.dp.toPx()
                        val r4 = 4.dp.toPx()
                        val r3 = 3.dp.toPx()
                        for (r in 0 until 4) {
                            for (col in 0 until 4) {
                                val cx = col * cellPx + cellPx * 0.5f + if (r % 2 == 1) cellPx * 0.5f else 0f
                                val wrappedCx = cx % tileSize
                                val cy = r * cellPx + cellPx * 0.5f
                                when ((r * 3 + col) % 4) {
                                    0 -> c.drawCircle(wrappedCx, cy, r7, accentStroke)
                                    1 -> c.drawLine(wrappedCx - r7, cy - r4, wrappedCx + r7, cy + r4, motifStroke)
                                    2 -> c.drawCircle(wrappedCx, cy, r3, motifFill)
                                    else -> c.drawLine(wrappedCx - r6, cy + r5, wrappedCx + r6, cy - r5, accentStroke)
                                }
                            }
                        }
                        val shaderPaint = Paint().apply {
                            shader = BitmapShader(tile, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                        }
                        onDrawBehind {
                            drawContext.canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, shaderPaint)
                        }
                    }
                }
            }
    )
}
