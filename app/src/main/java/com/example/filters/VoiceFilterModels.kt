package com.example.filters

import androidx.compose.ui.graphics.Color

enum class VoiceFilterCategory(val label: String) {
    ALL("All"),
    FUN("Fun"),
    MUSIC("Autotune"),
    SCIFI("Sci-Fi"),
    AMBIENT("FX")
}

/**
 * Real-time voice changer / audio filters available in both live calls
 * (audio + video) and in-app camera video recording.
 */
enum class VoiceFilterId(
    val label: String,
    val emoji: String,
    val subtitle: String,
    val category: VoiceFilterCategory,
    val accentColor: Color
) {
    NONE("Off", "🚫", "Natural", VoiceFilterCategory.ALL, Color(0xFF94A3B8)),

    // Fun Pitch Shifters
    HELIUM("Helium", "🎈", "High & airy", VoiceFilterCategory.FUN, Color(0xFF38BDF8)),
    CHIPMUNK("Chipmunk", "🐿️", "Super squeaky", VoiceFilterCategory.FUN, Color(0xFFFB923C)),
    DEEP("Deep", "🦁", "Heavy bass", VoiceFilterCategory.FUN, Color(0xFFF59E0B)),
    MONSTER("Monster", "👹", "Giant growl", VoiceFilterCategory.FUN, Color(0xFFEF4444)),

    // Autotune / Music
    AUTOTUNE("Autotune", "🎤", "Major tune", VoiceFilterCategory.MUSIC, Color(0xFFA855F7)),
    AUTOTUNE_DARK("Trap Tune", "🎹", "Minor tune", VoiceFilterCategory.MUSIC, Color(0xFF6366F1)),

    // Sci-Fi / Voice Mod
    ALIEN("Alien", "👽", "Sci-fi warp", VoiceFilterCategory.SCIFI, Color(0xFF10B981)),
    ROBOT("Robot", "🤖", "Cyber synth", VoiceFilterCategory.SCIFI, Color(0xFF06B6D4)),
    DARTH("Vader", "🪖", "Masked dark", VoiceFilterCategory.SCIFI, Color(0xFFF43F5E)),

    // Ambient / Classic FX
    ECHO_CAVE("Cave", "🦇", "Big echo", VoiceFilterCategory.AMBIENT, Color(0xFF14B8A6)),
    UNDERWATER("Aqua", "🫧", "Submerged", VoiceFilterCategory.AMBIENT, Color(0xFF0EA5E9)),
    RADIO("Walkie", "📻", "Radio grit", VoiceFilterCategory.AMBIENT, Color(0xFFEAB308)),
    TELEPHONE("Retro", "☎️", "Old phone", VoiceFilterCategory.AMBIENT, Color(0xFF9CA3AF))
}

val ALL_VOICE_FILTERS: List<VoiceFilterId> = VoiceFilterId.entries
