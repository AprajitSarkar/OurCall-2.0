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

    fun queryDeviceCapabilities(context: Context): DeviceVideoCapabilities {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return DeviceVideoCapabilities()
        return try {
            var bestW = 1920
            var bestH = 1080
            var bestFps = 60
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
                val highRanges = try { map?.highSpeedVideoFpsRanges ?: emptyArray() } catch (_: Exception) { emptyArray() }
                val camMaxFps = (ranges.map { it.upper } + highRanges.map { it.upper })
                    .maxOrNull()?.coerceIn(30, 120) ?: 60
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

    fun selectProfileForOptions(
        context: Context,
        cameraId: String?,
        resolution: ResolutionOption,
        fpsOption: FpsOption
    ): CameraCaptureProfile {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val targetW = resolution.width
        val targetH = resolution.height
        val requestedFps = fpsOption.fps.coerceIn(30, 120)

        if (manager == null || cameraId == null) {
            return CameraCaptureProfile(
                width = targetW,
                height = targetH,
                fps = requestedFps,
                maxBitrateBps = bitrateFor(targetW, requestedFps),
                label = "${labelFor(targetW, targetH)} • ${requestedFps}fps"
            )
        }

        return try {
            val chars = manager.getCameraCharacteristics(cameraId)
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val supportedSizes: Array<Size> =
                map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
            val fpsRanges: Array<Range<Int>> =
                chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
            val highSpeedRanges = try {
                map?.highSpeedVideoFpsRanges ?: emptyArray()
            } catch (_: Exception) {
                emptyArray()
            }

            val maxHardwareFps = (fpsRanges.map { it.upper } + highSpeedRanges.map { it.upper })
                .maxOrNull()?.coerceIn(30, 120) ?: 60

            val chosenSize = when (resolution) {
                ResolutionOption.DEVICE_MAX -> {
                    supportedSizes
                        .filter { it.width <= 3840 && it.height <= 2160 && it.width >= 640 }
                        .maxByOrNull { it.width.toLong() * it.height.toLong() }
                        ?: Size(1920, 1080)
                }
                ResolutionOption.AUTO -> {
                    supportedSizes
                        .filter { it.width <= 1920 && it.width >= 640 && it.height >= 480 }
                        .maxByOrNull { it.width.toLong() * it.height.toLong() }
                        ?: Size(1920, 1080)
                }
                else -> {
                    supportedSizes
                        .filter { it.width <= targetW && it.width >= 640 && it.height >= 360 }
                        .minByOrNull { kotlin.math.abs(it.width - targetW) + kotlin.math.abs(it.height - targetH) }
                        ?: Size(targetW, targetH)
                }
            }

            val finalFps = requestedFps.coerceAtMost(maxHardwareFps).coerceIn(30, 120)
            CameraCaptureProfile(
                width = chosenSize.width,
                height = chosenSize.height,
                fps = finalFps,
                maxBitrateBps = bitrateFor(chosenSize.width, finalFps),
                label = "${labelFor(chosenSize.width, chosenSize.height)} • ${finalFps}fps"
            )
        } catch (_: Exception) {
            CameraCaptureProfile(
                width = targetW,
                height = targetH,
                fps = requestedFps,
                maxBitrateBps = bitrateFor(targetW, requestedFps),
                label = "${labelFor(targetW, targetH)} • ${requestedFps}fps"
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
