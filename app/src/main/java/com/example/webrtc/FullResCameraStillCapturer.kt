package com.example.webrtc

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs

/**
 * Captures a true full-sensor, multi-megapixel JPEG photograph directly from Android's Camera2
 * hardware pipeline purely in RAM (never touching device storage or MediaStore).
 *
 * Performs a brief AE/AWB/AF warmup via a tiny off-screen preview SurfaceTexture before firing
 * [CameraDevice.TEMPLATE_STILL_CAPTURE] at full native JPEG resolution and 98% quality so photos
 * match the clarity, full sensor FOV, and multi-megabyte fidelity of the device's stock Camera app.
 */
object FullResCameraStillCapturer {

    private const val TAG = "FullResStillCapturer"
    // Cap at 24 MP so 12MP/16MP/20MP sensors capture 100% native max size (typically 4-8 MB)
    // while 50MP/108MP quad-bayer sensors select their crisp 12-16MP pixel-binned full-FOV output
    // instead of an unbinned 25+ MB file that risks OOM or slow transfer.
    private const val MAX_TARGET_PIXELS = 24_000_000L

    @SuppressLint("MissingPermission")
    suspend fun captureJpegBytes(
        context: Context,
        cameraId: String,
        useFlash: Boolean = false,
        timeoutMs: Long = 6_500L
    ): ByteArray? {
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return null

        val characteristics = try {
            cameraManager.getCameraCharacteristics(cameraId)
        } catch (e: Exception) {
            Log.w(TAG, "Unable to read CameraCharacteristics for $cameraId: ${e.message}")
            return null
        }

        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            ?: return null
        val jpegSizes = streamMap.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
        if (jpegSizes.isEmpty()) return null

        val stillSize = chooseBestStillSize(jpegSizes)
        val previewSizes = streamMap.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        val previewSize = chooseWarmupPreviewSize(previewSizes, stillSize)
        val jpegOrientation = computeJpegOrientation(context, characteristics)

        val supportedAfModes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            ?: IntArray(0)
        val supportedNrModes = characteristics.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
            ?: IntArray(0)
        val supportedEdgeModes = characteristics.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
            ?: IntArray(0)
        val hasHardwareFlash = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        val activeFlashTorch = useFlash && hasHardwareFlash

        Log.d(
            TAG,
            "Capturing full-sensor photo on cam=$cameraId size=${stillSize.width}x${stillSize.height} orient=$jpegOrientation flash=$activeFlashTorch"
        )

        val thread = HandlerThread("OurCallStillCam_${System.nanoTime()}").apply { start() }
        val handler = Handler(thread.looper)

        var cameraDevice: CameraDevice? = null
        var captureSession: CameraCaptureSession? = null
        var imageReader: ImageReader? = null
        var warmupReader: ImageReader? = null

        val resultDeferred = CompletableDeferred<ByteArray?>()
        val stillTriggered = AtomicBoolean(false)
        val finished = AtomicBoolean(false)

        fun completeOnce(bytes: ByteArray?) {
            if (finished.compareAndSet(false, true)) {
                resultDeferred.complete(bytes)
            }
        }

        try {
            imageReader = ImageReader.newInstance(
                stillSize.width,
                stillSize.height,
                ImageFormat.JPEG,
                2
            ).apply {
                setOnImageAvailableListener({ reader ->
                    var image: android.media.Image? = null
                    try {
                        image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                        val buffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        completeOnce(bytes)
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed reading JPEG plane: ${e.message}")
                        completeOnce(null)
                    } finally {
                        try { image?.close() } catch (_: Exception) {}
                    }
                }, handler)
            }

            // Use a lightweight YUV ImageReader for AE/AWB/AF warmup (no EGL context needed, never stalls HAL)
            warmupReader = ImageReader.newInstance(
                previewSize.width,
                previewSize.height,
                ImageFormat.YUV_420_888,
                2
            ).apply {
                setOnImageAvailableListener({ reader ->
                    try {
                        reader.acquireLatestImage()?.close()
                    } catch (_: Exception) {}
                }, handler)
            }
            val previewSurface = warmupReader.surface

            val deviceOpened = CompletableDeferred<CameraDevice?>()
            cameraManager.openCamera(
                cameraId,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!deviceOpened.isCompleted) {
                            deviceOpened.complete(camera)
                        } else {
                            try { camera.close() } catch (_: Exception) {}
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        try { camera.close() } catch (_: Exception) {}
                        if (!deviceOpened.isCompleted) deviceOpened.complete(null)
                        completeOnce(null)
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        Log.w(TAG, "CameraDevice error=$error on cam=$cameraId")
                        try { camera.close() } catch (_: Exception) {}
                        if (!deviceOpened.isCompleted) deviceOpened.complete(null)
                        completeOnce(null)
                    }
                },
                handler
            )

            cameraDevice = withTimeoutOrNull(2_500L) { deviceOpened.await() }
            val activeDevice = cameraDevice ?: return null

            val sessionReady = CompletableDeferred<CameraCaptureSession?>()
            val outputs = listOf(previewSurface, imageReader.surface)
            @Suppress("DEPRECATION")
            activeDevice.createCaptureSession(
                outputs,
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(session: CameraCaptureSession) {
                        if (!sessionReady.isCompleted) sessionReady.complete(session)
                    }

                    override fun onConfigureFailed(session: CameraCaptureSession) {
                        Log.w(TAG, "CameraCaptureSession configure failed on cam=$cameraId")
                        if (!sessionReady.isCompleted) sessionReady.complete(null)
                    }
                },
                handler
            )

            captureSession = withTimeoutOrNull(2_000L) { sessionReady.await() }
            val activeSession = captureSession ?: return null

            fun triggerStillCapture() {
                if (!stillTriggered.compareAndSet(false, true)) return
                try {
                    // CRITICAL: Do NOT call stopRepeating() when rear hardware flash is active —
                    // stopping the repeating request immediately turns off FLASH_MODE_TORCH on
                    // Samsung/Xiaomi/Qualcomm HALs right before the still frame exposes!
                    if (!activeFlashTorch) {
                        try { activeSession.stopRepeating() } catch (_: Exception) {}
                    }
                    val stillReq = activeDevice.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(imageReader.surface)
                        if (activeFlashTorch) {
                            addTarget(previewSurface)
                        }
                        set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                        set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                        set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                        if (activeFlashTorch) {
                            set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                        }
                        if (supportedAfModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                        } else if (supportedAfModes.contains(CaptureRequest.CONTROL_AF_MODE_AUTO)) {
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
                        }
                        if (supportedNrModes.contains(CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)) {
                            set(CaptureRequest.NOISE_REDUCTION_MODE, CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                        }
                        if (supportedEdgeModes.contains(CaptureRequest.EDGE_MODE_HIGH_QUALITY)) {
                            set(CaptureRequest.EDGE_MODE, CaptureRequest.EDGE_MODE_HIGH_QUALITY)
                        }
                        set(CaptureRequest.JPEG_QUALITY, 98.toByte())
                        set(CaptureRequest.JPEG_ORIENTATION, jpegOrientation)
                    }.build()

                    activeSession.capture(
                        stillReq,
                        object : CameraCaptureSession.CaptureCallback() {},
                        handler
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Still capture request failed: ${e.message}")
                    completeOnce(null)
                }
            }

            // AE/AWB/AF warmup so auto-exposure, white balance, and rear LED torch reach full brightness
            val previewReq = activeDevice.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
                set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                set(CaptureRequest.CONTROL_AWB_MODE, CaptureRequest.CONTROL_AWB_MODE_AUTO)
                if (activeFlashTorch) {
                    set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
                }
                if (supportedAfModes.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)) {
                    set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                }
            }.build()

            val warmupStartMs = SystemClock.elapsedRealtime()
            val warmupFrames = AtomicInteger(0)
            activeSession.setRepeatingRequest(
                previewReq,
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureCompleted(
                        session: CameraCaptureSession,
                        request: CaptureRequest,
                        result: TotalCaptureResult
                    ) {
                        if (stillTriggered.get()) return
                        val count = warmupFrames.incrementAndGet()
                        val elapsedMs = SystemClock.elapsedRealtime() - warmupStartMs
                        val aeState = result.get(CaptureResult.CONTROL_AE_STATE)
                        val aeReady = aeState == null ||
                            aeState == CaptureResult.CONTROL_AE_STATE_CONVERGED ||
                            aeState == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED ||
                            aeState == CaptureResult.CONTROL_AE_STATE_LOCKED
                        if (activeFlashTorch) {
                            // Keep real back LED brightly lit for at least 650ms so subject is fully lit and AE settles
                            if ((elapsedMs >= 650L && count >= 10 && aeReady) || elapsedMs >= 1_150L) {
                                triggerStillCapture()
                            }
                        } else {
                            if ((count >= 5 && aeReady) || count >= 14) {
                                triggerStillCapture()
                            }
                        }
                    }
                },
                handler
            )

            // Fallback warmup trigger in case camera delivers slow preview frames
            handler.postDelayed({ triggerStillCapture() }, if (activeFlashTorch) 1_250L else 550L)

            return withTimeoutOrNull(timeoutMs) { resultDeferred.await() }
        } catch (t: Throwable) {
            Log.w(TAG, "Full-res hardware capture failed on cam=$cameraId: ${t.message}")
            return null
        } finally {
            try { captureSession?.abortCaptures() } catch (_: Exception) {}
            try { captureSession?.close() } catch (_: Exception) {}
            try { cameraDevice?.close() } catch (_: Exception) {}
            try { imageReader?.close() } catch (_: Exception) {}
            try { warmupReader?.close() } catch (_: Exception) {}
            try {
                thread.quitSafely()
                thread.join(400L)
            } catch (_: Exception) {}
        }
    }

    private fun chooseBestStillSize(sizes: List<Size>): Size {
        val withinCap = sizes.filter { it.width.toLong() * it.height.toLong() <= MAX_TARGET_PIXELS }
        val pool = withinCap.ifEmpty { sizes }
        return pool.maxBy { it.width.toLong() * it.height.toLong() }
    }

    private fun chooseWarmupPreviewSize(previewSizes: List<Size>, stillSize: Size): Size {
        if (previewSizes.isEmpty()) return Size(640, 480)
        val targetAspect = stillSize.width.toFloat() / stillSize.height.coerceAtLeast(1).toFloat()
        return previewSizes
            .filter { it.width in 320..1280 && it.height in 240..960 }
            .minByOrNull { size ->
                val aspectDiff = abs((size.width.toFloat() / size.height.coerceAtLeast(1).toFloat()) - targetAspect)
                aspectDiff * 10f + abs(size.width - 640) / 1000f
            }
            ?: previewSizes.minBy { it.width.toLong() * it.height.toLong() }
    }

    private fun computeJpegOrientation(
        context: Context,
        characteristics: CameraCharacteristics
    ): Int {
        val sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val facing = characteristics.get(CameraCharacteristics.LENS_FACING)
        val isFront = facing == CameraCharacteristics.LENS_FACING_FRONT
        val rotation = readDisplayRotation(context)
        val deviceDegrees = when (rotation) {
            Surface.ROTATION_0 -> 0
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return if (isFront) {
            (sensorOrientation + deviceDegrees) % 360
        } else {
            (sensorOrientation - deviceDegrees + 360) % 360
        }
    }

    @Suppress("DEPRECATION")
    private fun readDisplayRotation(context: Context): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.rotation
                    ?: (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                        ?.defaultDisplay?.rotation
                    ?: Surface.ROTATION_0
            } else {
                (context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                    ?.defaultDisplay?.rotation
                    ?: Surface.ROTATION_0
            }
        } catch (_: Exception) {
            Surface.ROTATION_0
        }
    }
}
