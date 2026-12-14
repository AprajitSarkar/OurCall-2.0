package com.example.webrtc

import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Range
import android.util.Size
import com.example.data.local.FpsOption
import com.example.data.local.ResolutionOption
import com.example.data.local.VideoQualityPreset

data class CameraCaptureProfile(
    val width: Int,
    val height: Int,
    val fps: Int,
    val maxBitrateBps: Int,
    val label: String
)

data class DeviceVideoCapabilities(
    val maxWidth: Int = 1920,
    val maxHeight: Int = 1080,
    val maxFps: Int = 60,
    val summaryLabel: String = "1080p • 60 FPS"
)

interface VideoTrackSourceController {
    val isFrontCamera: Boolean
    val activeProfile: CameraCaptureProfile
    fun switchCamera(onSwitched: (Boolean) -> Unit = {})
    fun stopAndRelease()
}

/**
 * Inspects Android Camera2 hardware capabilities to select exact or max supported
 * resolution and frame rate (30 / 60 / 120 FPS) for camera and screen-share capture.
 */
object CameraCapabilityHelper {

    private fun normalizeFps(raw: Int): Int = if (raw >= 1000) (raw / 1000) else raw

    fun queryDeviceCapabilities(context: Context): DeviceVideoCapabilities {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DeviceVideoCapabilities()
        return try {
            var bestW = 1920
            var bestH = 1080
            var bestFps = 30
            manager.cameraIdList.forEach { camId ->
                val chars = manager.getCameraCharacteristics(camId)
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val sizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
                sizes.filter { it.width <= 3840 && it.height <= 2160 }.forEach { sz ->
                    if (sz.width.toLong() * sz.height.toLong() > bestW.toLong() * bestH.toLong()) {
                        bestW = sz.width
                        bestH = sz.height
                    }
                }
                val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
                val camMaxFps = ranges.maxOfOrNull { normalizeFps(it.upper) }?.coerceIn(24, 120) ?: 30
                if (camMaxFps > bestFps) bestFps = camMaxFps
            }
            val resLabel = when {
                bestW >= 3840 || bestH >= 2160 -> "4K UHD"
                bestW >= 2560 || bestH >= 1440 -> "1440p QHD"
                bestW >= 1920 || bestH >= 1080 -> "1080p FHD"
                else -> "720p HD"
            }
            DeviceVideoCapabilities(
                maxWidth = bestW,
                maxHeight = bestH,
                maxFps = bestFps,
                summaryLabel = "$resLabel • ${bestFps} FPS"
            )
        } catch (_: Exception) {
            DeviceVideoCapabilities()
        }
    }

    /**
     * Returns the true maximum normal-session video FPS supported by [cameraId]
     * (strictly using CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES + per-size output min frame duration,
     * handling both standard [15..120] and milli-FPS [15000..120000] HAL reports).
     */
    fun getMaxSupportedCameraFps(
        context: Context,
        cameraId: String?,
        width: Int = 0,
        height: Int = 0
    ): Int {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return 30
        if (cameraId.isNullOrBlank()) return 30
        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
            val aeMax = fpsRanges.maxOfOrNull { normalizeFps(it.upper) }?.coerceIn(15, 120) ?: 30
            if (width > 0 && height > 0) {
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val minDurationNs = try {
                    map?.getOutputMinFrameDuration(SurfaceTexture::class.java, Size(width, height)) ?: 0L
                } catch (_: Exception) {
                    0L
                }
                if (minDurationNs > 0L) {
                    val sizeMaxFps = (1_000_000_000.0 / minDurationNs.toDouble() + 0.5).toInt().coerceIn(15, 120)
                    return minOf(aeMax, sizeMaxFps).coerceIn(15, 120)
                }
            }
            aeMax
        } catch (_: Exception) {
            30
        }
    }

    /**
     * Selects the exact hardware-reported Camera2 AE target FPS range matching [targetFps]
     * (preserving HAL native units, whether standard FPS or milli-FPS) so Auto-Exposure stays smooth.
     */
    fun selectBestAeFpsRange(
        context: Context,
        cameraId: String?,
        targetFps: Int,
        width: Int = 0,
        height: Int = 0
    ): Range<Int>? {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return null
        if (cameraId.isNullOrBlank()) return null
        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val rawRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                ?.filter {
                    val low = normalizeFps(it.lower)
                    val up = normalizeFps(it.upper)
                    up in 15..120 && low in 1..up
                }
                ?.takeIf { it.isNotEmpty() }
                ?: return null

            val maxAllowed = getMaxSupportedCameraFps(context, cameraId, width, height)
            val desired = targetFps.coerceIn(15, maxAllowed)

            // 1. Exact fixed range [desired, desired] (e.g. [60, 60] or [30, 30])
            rawRanges.firstOrNull { normalizeFps(it.lower) == desired && normalizeFps(it.upper) == desired }
                // 2. Highest lower-bound range whose upper matches desired (e.g. [30, 60] or [24, 30])
                ?: rawRanges.filter { normalizeFps(it.upper) == desired }.maxByOrNull { normalizeFps(it.lower) }
                // 3. Highest upper <= desired, preferring highest lower bound
                ?: rawRanges.filter { normalizeFps(it.upper) <= desired }
                    .maxWithOrNull(compareBy<Range<Int>> { normalizeFps(it.upper) }.thenBy { normalizeFps(it.lower) })
                // 4. Closest upper overall
                ?: rawRanges.minByOrNull { kotlin.math.abs(normalizeFps(it.upper) - desired) }
        } catch (_: Exception) {
            null
        }
    }

    fun selectProfileForOptions(
        context: Context,
        cameraId: String?,
        resolution: ResolutionOption,
        fpsOption: FpsOption
    ): CameraCaptureProfile {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val targetW = if (resolution == ResolutionOption.AUTO) 1280 else resolution.width
        val targetH = if (resolution == ResolutionOption.AUTO) 720 else resolution.height
        val requestedFps = fpsOption.fps.coerceIn(24, 120)

        if (manager == null || cameraId == null) {
            val clampedFps = requestedFps.coerceAtMost(60)
            return CameraCaptureProfile(
                width = targetW,
                height = targetH,
                fps = clampedFps,
                maxBitrateBps = bitrateFor(targetW, clampedFps),
                label = "${labelFor(targetW, targetH)} • ${clampedFps}fps"
            )
        }

        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val supportedSizes: Array<Size> =
                map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()

            val chosenSize = when (resolution) {
                ResolutionOption.DEVICE_MAX -> {
                    supportedSizes
                        .filter { it.width <= 3840 && it.height <= 2160 && it.width >= 640 }
                        .maxByOrNull { it.width.toLong() * it.height.toLong() }
                        ?: Size(1920, 1080)
                }
                ResolutionOption.AUTO -> {
                    // Start AUTO at crisp 1280x720 so 30/60 FPS stays fluid even on weak mobile connections
                    supportedSizes
                        .filter { it.width <= 1280 && it.width >= 640 && it.height >= 360 }
                        .minByOrNull { kotlin.math.abs(it.width - 1280) + kotlin.math.abs(it.height - 720) }
                        ?: Size(1280, 720)
                }
                else -> {
                    supportedSizes
                        .filter { it.width <= targetW && it.width >= 640 && it.height >= 360 }
                        .minByOrNull { kotlin.math.abs(it.width - targetW) + kotlin.math.abs(it.height - targetH) }
                        ?: Size(targetW, targetH)
                }
            }

            // Clamp FPS strictly to what this camera lens + size truly supports in normal video mode
            val maxHardwareFps = getMaxSupportedCameraFps(context, cameraId, chosenSize.width, chosenSize.height)
            val finalFps = requestedFps.coerceAtMost(maxHardwareFps).coerceIn(15, 120)
            CameraCaptureProfile(
                width = chosenSize.width,
                height = chosenSize.height,
                fps = finalFps,
                maxBitrateBps = bitrateFor(chosenSize.width, finalFps),
                label = "${labelFor(chosenSize.width, chosenSize.height)} • ${finalFps}fps"
            )
        } catch (_: Exception) {
            val fallbackFps = requestedFps.coerceAtMost(30)
            CameraCaptureProfile(
                width = targetW,
                height = targetH,
                fps = fallbackFps,
                maxBitrateBps = bitrateFor(targetW, fallbackFps),
                label = "${labelFor(targetW, targetH)} • ${fallbackFps}fps"
            )
        }
    }

    fun selectBestProfile(
        context: Context,
        cameraId: String?,
        preset: VideoQualityPreset
    ): CameraCaptureProfile {
        val (res, fps) = when (preset) {
            VideoQualityPreset.AUTO_MAX -> ResolutionOption.DEVICE_MAX to FpsOption.FPS_60
            VideoQualityPreset.BALANCED_1080P -> ResolutionOption.P1080 to FpsOption.FPS_60
            VideoQualityPreset.DATA_SAVER -> ResolutionOption.P720 to FpsOption.FPS_30
        }
        return selectProfileForOptions(context, cameraId, res, fps)
    }

    fun screenProfileForOptions(
        context: Context,
        resolution: ResolutionOption,
        fpsOption: FpsOption
    ): CameraCaptureProfile {
        val dm = context.resources.displayMetrics
        val nativeW = dm.widthPixels.coerceAtLeast(720)
        val nativeH = dm.heightPixels.coerceAtLeast(1280)
        val nativeShort = minOf(nativeW, nativeH)
        val isPortrait = nativeH >= nativeW

        // Video resolution standards (480p, 720p, 1080p, 1440p, 4K) define the SHORT edge,
        // NOT the long edge — clamping long edge to 1920 on a 20:9 phone wrongly produced 864p!
        val targetShort = when (resolution) {
            ResolutionOption.AUTO -> nativeShort.coerceAtMost(1080)
            ResolutionOption.P480 -> 480
            ResolutionOption.P720 -> 720
            ResolutionOption.P1080 -> 1080
            ResolutionOption.P1440 -> 1440
            ResolutionOption.UHD_4K -> 2160
            ResolutionOption.DEVICE_MAX -> nativeShort.coerceAtMost(2160)
        }

        // Allow exact target scaling; cap long edge at 3840 to stay within hardware H.264/HEVC encoder bounds
        val rawScale = targetShort.toFloat() / nativeShort.toFloat()
        val maxScaleForLongEdge = 3840f / maxOf(nativeW, nativeH).toFloat()
        val scale = rawScale.coerceAtMost(maxScaleForLongEdge)

        // Align to 16-pixel macroblocks so hardware encoders never crop or rescale
        val alignedW = (((nativeW * scale).toInt() + 8) / 16) * 16
        val alignedH = (((nativeH * scale).toInt() + 8) / 16) * 16
        val finalW = alignedW.coerceAtLeast(if (isPortrait) 480 else 640)
        val finalH = alignedH.coerceAtLeast(if (isPortrait) 640 else 480)
        val fps = fpsOption.fps.coerceIn(30, 120)
        val shortEdge = minOf(finalW, finalH)

        return CameraCaptureProfile(
            width = finalW,
            height = finalH,
            fps = fps,
            maxBitrateBps = bitrateForShortEdge(shortEdge, fps),
            label = "Screen ${shortEdge}p • ${fps}fps"
        )
    }

    private fun bitrateFor(longEdge: Int, fps: Int): Int {
        val approxShort = when {
            longEdge >= 3840 -> 2160
            longEdge >= 2560 -> 1440
            longEdge >= 1920 -> 1080
            longEdge >= 1280 -> 720
            else -> 480
        }
        return bitrateForShortEdge(approxShort, fps)
    }

    private fun bitrateForShortEdge(shortEdge: Int, fps: Int): Int {
        val fpsMultiplier = when {
            fps >= 120 -> 1.65
            fps >= 60 -> 1.35
            else -> 1.0
        }
        val base = when {
            shortEdge >= 2160 -> 16_000_000
            shortEdge >= 1440 -> 11_000_000
            shortEdge >= 1080 -> 7_500_000
            shortEdge >= 720 -> 4_000_000
            else -> 2_000_000
        }
        return (base * fpsMultiplier).toInt()
    }

    private fun labelFor(w: Int, h: Int): String {
        val shortEdge = minOf(w, h)
        return when {
            shortEdge >= 2160 -> "4K"
            shortEdge >= 1440 -> "1440p"
            shortEdge >= 1080 -> "1080p"
            shortEdge >= 720 -> "720p"
            else -> "480p"
        }
    }
}
