package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.pulseSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pulsecall_settings"
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AppThemePreset(val label: String, val accentHex: Long) {
    OBSIDIAN_EMERALD("Obsidian Emerald", 0xFF00C896),
    MIDNIGHT_OCEAN("Midnight Ocean", 0xFF38BDF8),
    AMOLED_CRIMSON("AMOLED Crimson", 0xFFF43F5E),
    ROYAL_VIOLET("Royal Violet", 0xFFA855F7),
    WARM_AMBER("Warm Amber", 0xFFF59E0B)
}

enum class AppBackgroundStyle(val label: String) {
    WHATSAPP_DOODLES("WhatsApp Doodles"),
    PURE_BLACK("Pure Black"),
    SOFT_GLOW("Soft Glow"),
    CLEAN_GRID("Clean Grid")
}

enum class VideoQualityPreset(val label: String, val description: String) {
    AUTO_MAX("Auto Maximum", "Up to hardware max resolution & 60/120fps"),
    BALANCED_1080P("Balanced HD", "Up to 1080p at 60fps"),
    DATA_SAVER("Data Saver", "720p at 30fps for low bandwidth")
}

enum class ResolutionOption(val label: String, val width: Int, val height: Int, val maxBitrateBps: Int) {
    AUTO("Auto", 1920, 1080, 6_000_000),
    P480("480p", 854, 480, 1_500_000),
    P720("720p", 1280, 720, 3_000_000),
    P1080("1080p", 1920, 1080, 6_500_000),
    P1440("1440p", 2560, 1440, 10_000_000),
    UHD_4K("4K", 3840, 2160, 16_000_000),
    DEVICE_MAX("Device Max", 3840, 2160, 18_000_000)
}

enum class FpsOption(val label: String, val fps: Int) {
    FPS_30("30 FPS", 30),
    FPS_60("60 FPS", 60),
    FPS_120("120 FPS", 120)
}

enum class ScreenshotCaptureMode(val label: String, val description: String) {
    VIDEO_STREAM(
        "Video Call Stream",
        "Captures the full received video call camera view as-is (ignores zoom, compact ~100–500 KB)"
    ),
    REMOTE_CAMERA_HD(
        "Peer Camera (Full Sensor HD)",
        "Takes an actual full-megapixel photo (3–8 MB) directly from the other phone's camera sensor and saves only to your device"
    )
}

data class ActiveCallRecoverySnapshot(
    val callId: String,
    val peerDeviceId: String,
    val peerUsername: String,
    val callType: CallType,
    val hostAddress: String,
    val port: Int,
    val savedAtMillis: Long
)

data class UserSettings(
    val publicDiscoverable: Boolean = true,
    val secureScreenEnabled: Boolean = false,
    val noiseSuppressionEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val themePreset: AppThemePreset = AppThemePreset.OBSIDIAN_EMERALD,
    val backgroundStyle: AppBackgroundStyle = AppBackgroundStyle.WHATSAPP_DOODLES,
    val surfaceTransparency: Float = 0.94f,
    val videoQualityPreset: VideoQualityPreset = VideoQualityPreset.AUTO_MAX,
    val cameraResolution: ResolutionOption = ResolutionOption.AUTO,
    val cameraFps: FpsOption = FpsOption.FPS_60,
    val screenShareResolution: ResolutionOption = ResolutionOption.P1080,
    val screenShareFps: FpsOption = FpsOption.FPS_60,
    val adaptiveBitrateEnabled: Boolean = true,
    val saveChatMediaToGallery: Boolean = false,
    val githubRepoSlug: String = BuildConfig.GITHUB_REPO,
    val autoCheckUpdates: Boolean = true,
    val skippedUpdateId: String = "",
    val screenshotCaptureMode: ScreenshotCaptureMode = ScreenshotCaptureMode.VIDEO_STREAM,
    val screenshotFlashEnabled: Boolean = false,
    val preferredAudioOutputType: String = ""
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val PUBLIC_DISCOVERABLE = booleanPreferencesKey("public_discoverable")
        val SECURE_SCREEN = booleanPreferencesKey("secure_screen")
        val NOISE_SUPPRESSION = booleanPreferencesKey("noise_suppression")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val THEME_PRESET = stringPreferencesKey("theme_preset")
        val BACKGROUND_STYLE = stringPreferencesKey("background_style")
        val SURFACE_TRANSPARENCY = floatPreferencesKey("surface_transparency")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val CAMERA_RESOLUTION = stringPreferencesKey("camera_resolution")
        val CAMERA_FPS = intPreferencesKey("camera_fps")
        val SCREEN_SHARE_RESOLUTION = stringPreferencesKey("screen_share_resolution")
        val SCREEN_SHARE_FPS = intPreferencesKey("screen_share_fps")
        val ADAPTIVE_BITRATE = booleanPreferencesKey("adaptive_bitrate")
        val SAVE_CHAT_MEDIA_TO_GALLERY = booleanPreferencesKey("save_chat_media_to_gallery")
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val LAST_BUILD_GITHUB_REPO = stringPreferencesKey("last_build_github_repo")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val SKIPPED_UPDATE_ID = stringPreferencesKey("skipped_update_id")
        val SCREENSHOT_CAPTURE_MODE = stringPreferencesKey("screenshot_capture_mode")
        val SCREENSHOT_FLASH_ENABLED = booleanPreferencesKey("screenshot_flash_enabled")
        val PREFERRED_AUDIO_OUTPUT_TYPE = stringPreferencesKey("preferred_audio_output_type")

        // Process-kill 60s Active Call Recovery Snapshot
        val RECOV_CALL_ID = stringPreferencesKey("recov_call_id")
        val RECOV_PEER_ID = stringPreferencesKey("recov_peer_id")
        val RECOV_PEER_NAME = stringPreferencesKey("recov_peer_name")
        val RECOV_CALL_TYPE = stringPreferencesKey("recov_call_type")
        val RECOV_HOST = stringPreferencesKey("recov_host")
        val RECOV_PORT = intPreferencesKey("recov_port")
        val RECOV_SAVED_AT = longPreferencesKey("recov_saved_at")
    }

    val settingsFlow: Flow<UserSettings> = context.pulseSettingsDataStore.data.map { prefs ->
        UserSettings(
            publicDiscoverable = prefs[Keys.PUBLIC_DISCOVERABLE] ?: true,
            secureScreenEnabled = prefs[Keys.SECURE_SCREEN] ?: false,
            noiseSuppressionEnabled = prefs[Keys.NOISE_SUPPRESSION] ?: true,
            themeMode = prefs[Keys.THEME_MODE]?.let { raw ->
                ThemeMode.entries.firstOrNull { it.name == raw }
            } ?: ThemeMode.DARK,
            themePreset = prefs[Keys.THEME_PRESET]?.let { raw ->
                AppThemePreset.entries.firstOrNull { it.name == raw }
            } ?: AppThemePreset.OBSIDIAN_EMERALD,
            backgroundStyle = prefs[Keys.BACKGROUND_STYLE]?.let { raw ->
                AppBackgroundStyle.entries.firstOrNull { it.name == raw }
            } ?: AppBackgroundStyle.WHATSAPP_DOODLES,
            surfaceTransparency = (prefs[Keys.SURFACE_TRANSPARENCY] ?: 0.94f).coerceIn(0.70f, 1.0f),
            videoQualityPreset = prefs[Keys.VIDEO_QUALITY]?.let { raw ->
                VideoQualityPreset.entries.firstOrNull { it.name == raw }
            } ?: VideoQualityPreset.AUTO_MAX,
            cameraResolution = prefs[Keys.CAMERA_RESOLUTION]?.let { raw ->
                ResolutionOption.entries.firstOrNull { it.name == raw }
            } ?: ResolutionOption.AUTO,
            cameraFps = prefs[Keys.CAMERA_FPS]?.let { fps ->
                FpsOption.entries.firstOrNull { it.fps == fps }
            } ?: FpsOption.FPS_60,
            screenShareResolution = prefs[Keys.SCREEN_SHARE_RESOLUTION]?.let { raw ->
                ResolutionOption.entries.firstOrNull { it.name == raw }
            } ?: ResolutionOption.P1080,
            screenShareFps = prefs[Keys.SCREEN_SHARE_FPS]?.let { fps ->
                FpsOption.entries.firstOrNull { it.fps == fps }
            } ?: FpsOption.FPS_60,
            adaptiveBitrateEnabled = prefs[Keys.ADAPTIVE_BITRATE] ?: true,
            saveChatMediaToGallery = prefs[Keys.SAVE_CHAT_MEDIA_TO_GALLERY] ?: false,
            githubRepoSlug = run {
                val buildRepo = BuildConfig.GITHUB_REPO.trim()
                val lastBuildRepo = prefs[Keys.LAST_BUILD_GITHUB_REPO]?.trim().orEmpty()
                if (buildRepo.isNotBlank() && !buildRepo.equals(lastBuildRepo, ignoreCase = true)) {
                    buildRepo
                } else {
                    prefs[Keys.GITHUB_REPO_SLUG]?.takeIf { it.isNotBlank() } ?: buildRepo
                }
            },
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            skippedUpdateId = prefs[Keys.SKIPPED_UPDATE_ID].orEmpty(),
            screenshotCaptureMode = prefs[Keys.SCREENSHOT_CAPTURE_MODE]?.let { raw ->
                ScreenshotCaptureMode.entries.firstOrNull { it.name == raw }
            } ?: ScreenshotCaptureMode.VIDEO_STREAM,
            screenshotFlashEnabled = prefs[Keys.SCREENSHOT_FLASH_ENABLED] ?: false,
            preferredAudioOutputType = prefs[Keys.PREFERRED_AUDIO_OUTPUT_TYPE].orEmpty()
        )
    }

    val activeCallRecoveryFlow: Flow<ActiveCallRecoverySnapshot?> = context.pulseSettingsDataStore.data.map { prefs ->
        val callId = prefs[Keys.RECOV_CALL_ID]
        val peerId = prefs[Keys.RECOV_PEER_ID]
        val savedAt = prefs[Keys.RECOV_SAVED_AT] ?: 0L
        if (callId.isNullOrBlank() || peerId.isNullOrBlank() || savedAt <= 0L) {
            null
        } else {
            ActiveCallRecoverySnapshot(
                callId = callId,
                peerDeviceId = peerId,
                peerUsername = prefs[Keys.RECOV_PEER_NAME] ?: "Peer",
                callType = CallType.entries.firstOrNull { it.name == prefs[Keys.RECOV_CALL_TYPE] } ?: CallType.VIDEO,
                hostAddress = prefs[Keys.RECOV_HOST] ?: "",
                port = prefs[Keys.RECOV_PORT] ?: 0,
                savedAtMillis = savedAt
            )
        }
    }

    suspend fun saveActiveCallRecovery(snapshot: ActiveCallRecoverySnapshot) {
        context.pulseSettingsDataStore.edit {
            it[Keys.RECOV_CALL_ID] = snapshot.callId
            it[Keys.RECOV_PEER_ID] = snapshot.peerDeviceId
            it[Keys.RECOV_PEER_NAME] = snapshot.peerUsername
            it[Keys.RECOV_CALL_TYPE] = snapshot.callType.name
            it[Keys.RECOV_HOST] = snapshot.hostAddress
            it[Keys.RECOV_PORT] = snapshot.port
            it[Keys.RECOV_SAVED_AT] = snapshot.savedAtMillis
        }
    }

    suspend fun clearActiveCallRecovery() {
        context.pulseSettingsDataStore.edit {
            it.remove(Keys.RECOV_CALL_ID)
            it.remove(Keys.RECOV_PEER_ID)
            it.remove(Keys.RECOV_PEER_NAME)
            it.remove(Keys.RECOV_CALL_TYPE)
            it.remove(Keys.RECOV_HOST)
            it.remove(Keys.RECOV_PORT)
            it.remove(Keys.RECOV_SAVED_AT)
        }
    }

    suspend fun setPublicDiscoverable(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.PUBLIC_DISCOVERABLE] = enabled }
    }

    suspend fun setSecureScreenEnabled(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.SECURE_SCREEN] = enabled }
    }

    suspend fun setNoiseSuppressionEnabled(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.NOISE_SUPPRESSION] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.pulseSettingsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setThemePreset(preset: AppThemePreset) {
        context.pulseSettingsDataStore.edit { it[Keys.THEME_PRESET] = preset.name }
    }

    suspend fun setBackgroundStyle(style: AppBackgroundStyle) {
        context.pulseSettingsDataStore.edit { it[Keys.BACKGROUND_STYLE] = style.name }
    }

    suspend fun setSurfaceTransparency(alpha: Float) {
        context.pulseSettingsDataStore.edit { it[Keys.SURFACE_TRANSPARENCY] = alpha.coerceIn(0.70f, 1.0f) }
    }

    suspend fun setVideoQualityPreset(preset: VideoQualityPreset) {
        context.pulseSettingsDataStore.edit { it[Keys.VIDEO_QUALITY] = preset.name }
    }

    suspend fun setCameraResolution(option: ResolutionOption) {
        context.pulseSettingsDataStore.edit { it[Keys.CAMERA_RESOLUTION] = option.name }
    }

    suspend fun setCameraFps(option: FpsOption) {
        context.pulseSettingsDataStore.edit { it[Keys.CAMERA_FPS] = option.fps }
    }

    suspend fun setScreenShareResolution(option: ResolutionOption) {
        context.pulseSettingsDataStore.edit { it[Keys.SCREEN_SHARE_RESOLUTION] = option.name }
    }

    suspend fun setScreenShareFps(option: FpsOption) {
        context.pulseSettingsDataStore.edit { it[Keys.SCREEN_SHARE_FPS] = option.fps }
    }

    suspend fun setAdaptiveBitrateEnabled(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.ADAPTIVE_BITRATE] = enabled }
    }

    suspend fun setSaveChatMediaToGallery(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.SAVE_CHAT_MEDIA_TO_GALLERY] = enabled }
    }

    suspend fun setGithubRepoSlug(slug: String) {
        context.pulseSettingsDataStore.edit {
            it[Keys.GITHUB_REPO_SLUG] = slug.trim()
            val buildRepo = BuildConfig.GITHUB_REPO.trim()
            if (buildRepo.isNotBlank()) {
                it[Keys.LAST_BUILD_GITHUB_REPO] = buildRepo
            }
        }
    }

    /**
     * When the app is installed from a newly connected GitHub repository CI build,
     * replaces any old saved GitHub repo URL with the current repository automatically.
     */
    suspend fun syncBuildGitHubRepoIfChanged() {
        val buildRepo = BuildConfig.GITHUB_REPO.trim()
        if (buildRepo.isBlank()) return
        context.pulseSettingsDataStore.edit { prefs ->
            val lastBuildRepo = prefs[Keys.LAST_BUILD_GITHUB_REPO]?.trim().orEmpty()
            if (!buildRepo.equals(lastBuildRepo, ignoreCase = true)) {
                prefs[Keys.GITHUB_REPO_SLUG] = buildRepo
                prefs[Keys.LAST_BUILD_GITHUB_REPO] = buildRepo
                prefs.remove(Keys.SKIPPED_UPDATE_ID)
            }
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setSkippedUpdateId(updateId: String) {
        context.pulseSettingsDataStore.edit { it[Keys.SKIPPED_UPDATE_ID] = updateId.trim() }
    }

    suspend fun setScreenshotCaptureMode(mode: ScreenshotCaptureMode) {
        context.pulseSettingsDataStore.edit { it[Keys.SCREENSHOT_CAPTURE_MODE] = mode.name }
    }

    suspend fun setScreenshotFlashEnabled(enabled: Boolean) {
        context.pulseSettingsDataStore.edit { it[Keys.SCREENSHOT_FLASH_ENABLED] = enabled }
    }

    suspend fun setPreferredAudioOutputType(typeName: String) {
        context.pulseSettingsDataStore.edit { it[Keys.PREFERRED_AUDIO_OUTPUT_TYPE] = typeName.trim() }
    }
}
