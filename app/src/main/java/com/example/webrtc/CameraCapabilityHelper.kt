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

    /**
     * Selects the primary wide-angle camera lens for the requested facing direction,
     * avoiding macro/depth/auxiliary rear sensors that cap at low resolution or 30 FPS.
     */
    fun selectPrimaryCameraId(
        context: Context,
        candidateIds: List<String>,
        isFront: Boolean
    ): String? {
        if (candidateIds.isEmpty()) return null
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return candidateIds.first()
        val desiredFacing = if (isFront) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        return try {
            val matching = candidateIds.filter { id ->
                try {
                    val chars = manager.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.LENS_FACING) == desiredFacing
                } catch (_: Exception) {
                    false
                }
            }.ifEmpty { candidateIds }

            matching.maxByOrNull { id ->
                try {
                    val chars = manager.getCameraCharacteristics(id)
                    val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val sizes = map?.getOutputSizes(SurfaceTexture::class.java) ?: emptyArray()
                    val has1080p16x9 = sizes.any { maxOf(it.width, it.height) >= 1920 && minOf(it.width, it.height) >= 1080 }
                    val has720p = sizes.any { maxOf(it.width, it.height) >= 1280 && minOf(it.width, it.height) >= 720 }
                    val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val fpsRanges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray()
                    val maxFps = fpsRanges.maxOfOrNull { normalizeFps(it.upper) }?.coerceIn(15, 120) ?: 30
                    val maxAreaScore = sizes
                        .filter { maxOf(it.width, it.height) <= 3840 && minOf(it.width, it.height) <= 2160 }
                        .maxOfOrNull { it.width.toLong() * it.height.toLong() } ?: 0L
                    // Strongly prefer main lens with flash (on back), 1080p support, high FPS, and largest standard video size
                    val flashScore = if (!isFront && hasFlash) 1_000_000_000L else 0L
                    val resScore = when {
                        has1080p16x9 -> 500_000_000L
                        has720p -> 200_000_000L
                        else -> 0L
                    }
                    val fpsScore = maxFps.toLong() * 1_000_000L
                    val areaTie = (maxAreaScore / 1000L).coerceAtMost(900_000L)
                    // Slight preference for cameraId "0"/"1" (standard primary logical sensors)
                    val idBonus = when (id) {
                        "0" -> if (!isFront) 50_000L else 0L
                        "1" -> if (isFront) 50_000L else 0L
                        else -> 0L
                    }
                    flashScore + resScore + fpsScore + areaTie + idBonus
                } catch (_: Exception) {
                    0L
                }
            } ?: matching.first()
        } catch (_: Exception) {
            candidateIds.first()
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
                        .filter { maxOf(it.width, it.height) <= 3840 && minOf(it.width, it.height) <= 2160 && maxOf(it.width, it.height) >= 640 }
                        .maxWithOrNull(
                            compareBy<Size> { it.width.toLong() * it.height.toLong() }
                                .thenBy { aspectPenalty(it, 16.0 / 9.0) * -1.0 }
                        )
                        ?: Size(1920, 1080)
                }
                ResolutionOption.AUTO -> {
                    // Start AUTO smoothly at crisp 720p so Wi-Fi P2P calls stay stutter-free across all routers
                    val exact720 = supportedSizes.firstOrNull {
                        maxOf(it.width, it.height) == 1280 && minOf(it.width, it.height) == 720
                    }
                    exact720
                        ?: supportedSizes
                            .filter { minOf(it.width, it.height) in 720..1088 && maxOf(it.width, it.height) <= 1920 }
                            .minByOrNull { kotlin.math.abs(minOf(it.width, it.height) - 720) + aspectPenalty(it, 16.0 / 9.0) * 600.0 }
                        ?: supportedSizes
                            .filter { maxOf(it.width, it.height) <= 1920 && maxOf(it.width, it.height) >= 640 && minOf(it.width, it.height) >= 360 }
                            .minByOrNull { kotlin.math.abs(maxOf(it.width, it.height) - 1280) + kotlin.math.abs(minOf(it.width, it.height) - 720) }
                        ?: Size(1280, 720)
                }
                else -> {
                    val wantLong = maxOf(targetW, targetH)
                    val wantShort = minOf(targetW, targetH)
                    // 1. Exact match first (e.g. 1920x1080 or 1280x720)
                    val exact = supportedSizes.firstOrNull {
                        maxOf(it.width, it.height) == wantLong && minOf(it.width, it.height) == wantShort
                    }
                    // 2. Otherwise allow slightly taller/wider aligned sizes (e.g. 1920x1088, 2340x1080) before falling back lower
                    exact
                        ?: supportedSizes
                            .filter {
                                val l = maxOf(it.width, it.height)
                                val s = minOf(it.width, it.height)
                                s >= wantShort && s <= wantShort + 64 && l <= wantLong + 520
                            }
                            .minByOrNull {
                                val l = maxOf(it.width, it.height)
                                val s = minOf(it.width, it.height)
                                kotlin.math.abs(l - wantLong) + kotlin.math.abs(s - wantShort) * 2 + aspectPenalty(it, wantLong.toDouble() / wantShort.toDouble()) * 500.0
                            }
                        ?: supportedSizes
                            .filter { maxOf(it.width, it.height) <= wantLong + 64 && maxOf(it.width, it.height) >= 640 && minOf(it.width, it.height) >= 360 }
                            .minByOrNull {
                                val l = maxOf(it.width, it.height)
                                val s = minOf(it.width, it.height)
                                kotlin.math.abs(l - wantLong) + kotlin.math.abs(s - wantShort) * 2 + aspectPenalty(it, 16.0 / 9.0) * 350.0
                            }
                        ?: Size(wantLong, wantShort)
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

        val targetShort = when (resolution) {
            ResolutionOption.AUTO -> nativeShort.coerceAtMost(720)
            ResolutionOption.P480 -> 480
            ResolutionOption.P720 -> 720
            ResolutionOption.P1080 -> 1080
            ResolutionOption.P1440 -> 1440
            ResolutionOption.UHD_4K -> 2160
            ResolutionOption.DEVICE_MAX -> nativeShort.coerceAtMost(2160)
        }

        // Keep long edge within hardware H.264/HEVC encoder level bounds on tall 20:9 displays
        // so phones never fall back to slow software encoding (which drops screen share to 1-2 FPS).
        val maxLongEdgeForTier = when (resolution) {
            ResolutionOption.AUTO -> 1600f
            ResolutionOption.P480 -> 1088f
            ResolutionOption.P720 -> 1600f
            ResolutionOption.P1080 -> 1920f
            ResolutionOption.P1440 -> 2560f
            ResolutionOption.UHD_4K, ResolutionOption.DEVICE_MAX -> 3840f
        }
        val rawScale = targetShort.toFloat() / nativeShort.toFloat()
        val maxScaleForLongEdge = maxLongEdgeForTier / maxOf(nativeW, nativeH).toFloat()
        val scale = rawScale.coerceAtMost(maxScaleForLongEdge).coerceAtMost(1.0f)

        // Align to 16-pixel macroblocks so hardware encoders never crop or stall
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

    private fun aspectPenalty(size: Size, targetAspect: Double): Double {
        val l = maxOf(size.width, size.height).toDouble()
        val s = minOf(size.width, size.height).coerceAtLeast(1).toDouble()
        return kotlin.math.abs((l / s) - targetAspect)
    }

    private fun bitrateForShortEdge(shortEdge: Int, fps: Int): Int {
        val fpsMultiplier = when {
            fps >= 120 -> 1.35
            fps >= 60 -> 1.20
            else -> 1.0
        }
        val base = when {
            shortEdge >= 2160 -> 14_000_000
            shortEdge >= 1440 -> 10_500_000
            shortEdge >= 1080 -> 7_500_000
            shortEdge >= 720 -> 4_500_000
            else -> 2_200_000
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
