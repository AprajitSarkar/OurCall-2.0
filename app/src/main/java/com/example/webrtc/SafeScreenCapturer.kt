package com.example.webrtc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.util.Log
import android.view.Surface
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.ThreadUtils
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink

/**
 * Android 10–16 (API 29–36) resilient MediaProjection VideoCapturer for WebRTC screen sharing.
 *
 * Fixes OEM & Android 14/15 failures in WebRTC's stock `ScreenCapturerAndroid`:
 * 1. Calls `MediaProjectionManager.getMediaProjection()` strictly ONCE (never re-consuming the
 *    single-use Android 14+ consent Intent on resolution fallback).
 * 2. Registers `MediaProjection.Callback` (including API 34+ `onCapturedContentResize` and
 *    `onCapturedContentVisibilityChanged`) BEFORE calling `createVirtualDisplay()`.
 * 3. Uses `DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR` instead of restricted `PUBLIC` flags
 *    that Xiaomi HyperOS, Samsung OneUI, and Android 14/15 reject on some devices.
 * 4. Retries virtual display creation at 720p on the ALREADY-OBTAINED `MediaProjection` if the
 *    initial high-resolution display fails on a device's hardware scaler.
 */
class SafeScreenCapturer(
    private val resultCode: Int = Activity.RESULT_OK,
    private val projectionPermissionData: Intent,
    private val externalCallback: MediaProjection.Callback
) : VideoCapturer, VideoSink {

    companion object {
        private const val TAG = "SafeScreenCapturer"
    }

    private var appContext: Context? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var capturerObserver: CapturerObserver? = null
    private var mediaProjectionManager: MediaProjectionManager? = null

    @Volatile
    var activeMediaProjection: MediaProjection? = null
        private set

    private var virtualDisplay: VirtualDisplay? = null
    private var surface: Surface? = null
    private var isDisposed = false
    private var width = 0
    private var height = 0
    @Volatile
    private var targetFps = 30
    @Volatile
    private var lastForwardedNs = 0L

    private val internalCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            externalCallback.onStop()
        }

        override fun onCapturedContentResize(newWidth: Int, newHeight: Int) {
            if (isDisposed || newWidth <= 0 || newHeight <= 0) return
            val helper = surfaceTextureHelper ?: return
            val alignedW = (((newWidth + 8) / 16) * 16).coerceAtLeast(320)
            val alignedH = (((newHeight + 8) / 16) * 16).coerceAtLeast(320)
            helper.handler.post {
                if (isDisposed) return@post
                try {
                    width = alignedW
                    height = alignedH
                    helper.setTextureSize(alignedW, alignedH)
                    virtualDisplay?.resize(alignedW, alignedH, getDensityDpi())
                } catch (e: Exception) {
                    Log.w(TAG, "onCapturedContentResize($alignedW x $alignedH) warning: ${e.message}")
                }
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            // Required callback hook on Android 14+ single-app/screen projections; no action needed
        }
    }

    override fun initialize(
        surfaceTextureHelper: SurfaceTextureHelper,
        applicationContext: Context,
        capturerObserver: CapturerObserver
    ) {
        checkNotDisposed()
        this.appContext = applicationContext
        this.surfaceTextureHelper = surfaceTextureHelper
        this.capturerObserver = capturerObserver
        this.mediaProjectionManager =
            applicationContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
    }

    override fun startCapture(width: Int, height: Int, framerate: Int) {
        checkNotDisposed()
        val mgr = mediaProjectionManager
            ?: throw IllegalStateException("MediaProjectionManager unavailable")
        val helper = surfaceTextureHelper
            ?: throw IllegalStateException("SurfaceTextureHelper not initialized")
        val observer = capturerObserver
            ?: throw IllegalStateException("CapturerObserver not initialized")

        this.width = width.coerceAtLeast(320)
        this.height = height.coerceAtLeast(320)
        this.targetFps = framerate.coerceIn(15, 120)
        this.lastForwardedNs = 0L

        // Obtain MediaProjection strictly ONCE (Android 14+ forbids reusing the consent Intent)
        val projection = activeMediaProjection ?: run {
            val created = mgr.getMediaProjection(resultCode, projectionPermissionData)
                ?: throw IllegalStateException("OS returned null MediaProjection — consent may have expired")
            created.registerCallback(internalCallback, helper.handler)
            activeMediaProjection = created
            created
        }

        val capturedError = arrayOfNulls<Throwable>(1)
        ThreadUtils.invokeAtFrontUninterruptibly(helper.handler) {
            try {
                createVirtualDisplayOnHandler(projection, helper, this.width, this.height)
            } catch (firstErr: Throwable) {
                Log.w(TAG, "createVirtualDisplay ${this.width}x${this.height} failed (${firstErr.message}); retrying 720p on same projection")
                try {
                    val fallbackW = if (this.width >= this.height) 1280 else 720
                    val fallbackH = if (this.width >= this.height) 720 else 1280
                    this.width = fallbackW
                    this.height = fallbackH
                    createVirtualDisplayOnHandler(projection, helper, fallbackW, fallbackH)
                } catch (secondErr: Throwable) {
                    capturedError[0] = secondErr
                }
            }
        }
        capturedError[0]?.let { throw it }

        observer.onCapturerStarted(true)
        helper.startListening(this)
    }

    private fun createVirtualDisplayOnHandler(
        projection: MediaProjection,
        helper: SurfaceTextureHelper,
        targetW: Int,
        targetH: Int
    ) {
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { surface?.release() } catch (_: Exception) {}
        surface = null

        helper.setTextureSize(targetW, targetH)
        val newSurface = Surface(helper.surfaceTexture)
        surface = newSurface

        val dpi = getDensityDpi()
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR
        } else {
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR or DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        }

        val vd = projection.createVirtualDisplay(
            "OurCallScreenCapture",
            targetW,
            targetH,
            dpi,
            flags,
            newSurface,
            null,
            helper.handler
        ) ?: throw IllegalStateException("createVirtualDisplay returned null")
        virtualDisplay = vd
    }

    override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) {
        if (isDisposed) return
        val helper = surfaceTextureHelper ?: return
        val projection = activeMediaProjection ?: return
        val newW = width.coerceAtLeast(320)
        val newH = height.coerceAtLeast(320)
        this.width = newW
        this.height = newH
        this.targetFps = framerate.coerceIn(15, 120)
        this.lastForwardedNs = 0L
        ThreadUtils.invokeAtFrontUninterruptibly(helper.handler) {
            if (isDisposed) return@invokeAtFrontUninterruptibly
            try {
                helper.setTextureSize(newW, newH)
                val existing = virtualDisplay
                if (existing != null) {
                    existing.resize(newW, newH, getDensityDpi())
                } else {
                    createVirtualDisplayOnHandler(projection, helper, newW, newH)
                }
            } catch (e: Exception) {
                Log.w(TAG, "changeCaptureFormat($newW x $newH) warning: ${e.message}")
            }
        }
    }

    override fun stopCapture() {
        val helper = surfaceTextureHelper
        if (helper != null) {
            try {
                ThreadUtils.invokeAtFrontUninterruptibly(helper.handler) {
                    try { helper.stopListening() } catch (_: Exception) {}
                    try { capturerObserver?.onCapturerStopped() } catch (_: Exception) {}
                    try { virtualDisplay?.release() } catch (_: Exception) {}
                    virtualDisplay = null
                    try { surface?.release() } catch (_: Exception) {}
                    surface = null
                    val proj = activeMediaProjection
                    activeMediaProjection = null
                    if (proj != null) {
                        try { proj.unregisterCallback(internalCallback) } catch (_: Exception) {}
                        try { proj.stop() } catch (_: Exception) {}
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "stopCapture warning: ${e.message}")
            }
        } else {
            val proj = activeMediaProjection
            activeMediaProjection = null
            if (proj != null) {
                try { proj.unregisterCallback(internalCallback) } catch (_: Exception) {}
                try { proj.stop() } catch (_: Exception) {}
            }
        }
    }

    override fun dispose() {
        isDisposed = true
        stopCapture()
    }

    override fun isScreencast(): Boolean = true

    override fun onFrame(frame: VideoFrame) {
        val fps = targetFps.coerceIn(15, 120)
        if (fps <= 60) {
            val minIntervalNs = (1_000_000_000L / fps) * 72L / 100L
            val nowNs = System.nanoTime()
            val lastNs = lastForwardedNs
            if (lastNs != 0L && (nowNs - lastNs) < minIntervalNs) {
                return
            }
            lastForwardedNs = nowNs
        }
        capturerObserver?.onFrameCaptured(frame)
    }

    private fun getDensityDpi(): Int {
        return appContext?.resources?.displayMetrics?.densityDpi?.coerceIn(120, 640) ?: 320
    }

    private fun checkNotDisposed() {
        if (isDisposed) {
            throw RuntimeException("SafeScreenCapturer is disposed.")
        }
    }
}
