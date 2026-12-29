package com.example.ui.theme

import androidx.compose.ui.graphics.Color

// Dark Theme (Default) — Flagship Obsidian & Crisp Emerald (Signal / WhatsApp inspired)
val ObsidianBackground = Color(0xFF0A0E12)
val ObsidianSurface = Color(0xFF0A0E12)
val ObsidianSurfaceContainer = Color(0xFF12181E)
val ObsidianSurfaceHigh = Color(0xFF18212A)
val ObsidianHairline = Color(0xFF1E2933)
val ObsidianOnSurface = Color(0xFFF0F4F8)
val ObsidianOnSurfaceMuted = Color(0xFF8696A0)

val EmeraldPrimaryDark = Color(0xFF00C896)
val EmeraldOnPrimaryDark = Color(0xFF001F16)
val EmeraldContainerDark = Color(0xFF0B352A)
val EmeraldOnContainerDark = Color(0xFFA7F3DF)

val PulseGreenDark = Color(0xFF25D366)
val PulseOnSecondaryDark = Color(0xFF002410)
val PulseSecondaryContainerDark = Color(0xFF0D3326)
val PulseOnSecondaryContainerDark = Color(0xFFC2F5DC)
val CallCrimsonDark = Color(0xFFEF4444)
val OnCallCrimsonDark = Color(0xFFFFFFFF)

// Light Theme — Pure Crisp WhatsApp White & Deep Emerald
val LightBackground = Color(0xFFFFFFFF)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceContainer = Color(0xFFF6F8F9)
val LightSurfaceHigh = Color(0xFFEDF1F3)
val LightHairline = Color(0xFFE5EAEF)
val LightOnSurface = Color(0xFF111B21)
val LightOnSurfaceMuted = Color(0xFF54656F)

val EmeraldPrimaryLight = Color(0xFF008069)
val EmeraldOnPrimaryLight = Color(0xFFFFFFFF)
val EmeraldContainerLight = Color(0xFFD8F5EC)
val EmeraldOnContainerLight = Color(0xFF002117)

val PulseTealLight = Color(0xFF00A884)
val PulseOnSecondaryLight = Color(0xFFFFFFFF)
val PulseSecondaryContainerLight = Color(0xFFD0F4E9)
val PulseOnSecondaryContainerLight = Color(0xFF003326)
val CallCrimsonLight = Color(0xFFDC2626)
val OnCallCrimsonLight = Color(0xFFFFFFFF)

// Cinema Call Surface Tokens
val CallBackdropTop = Color(0xFF062620)
val CallBackdropMid = Color(0xFF08141A)
val CallBackdropBottom = Color(0xFF060A0D)
val CallHudGlass = Color(0xBA101820)
val CallHudGlassBorder = Color(0x2EFFFFFF)
val CallAcceptGreen = Color(0xFF25D366)
val OnlinePulseGreen = Color(0xFF25D366)
val PresenceAwayAmber = Color(0xFFF59E0B)
val ReadReceiptBlue = Color(0xFF38BDF8)

// Curated Signal/Telegram-inspired deterministic peer avatar gradients
val PeerAvatarPalettes: List<Pair<Color, Color>> = listOf(
    Color(0xFF059669) to Color(0xFF047857),
    Color(0xFF0284C7) to Color(0xFF0369A1),
    Color(0xFF0D9488) to Color(0xFF0F766E),
    Color(0xFF4F46E5) to Color(0xFF4338CA),
    Color(0xFFD97706) to Color(0xFFB45309),
    Color(0xFF9333EA) to Color(0xFF7E22CE),
    Color(0xFFE11D48) to Color(0xFFBE123C)
)
