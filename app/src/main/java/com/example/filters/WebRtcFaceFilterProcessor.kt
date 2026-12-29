package com.example.filters

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import org.webrtc.CapturerObserver
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Intercepts WebRTC camera frames between [org.webrtc.CameraVideoCapturer] and
 * [org.webrtc.VideoSource.capturerObserver] so BOTH the local preview AND the remote
 * peer see live funny face warps and hats/glasses/ears during video calls.
 *
 * Performance design:
 * - When [activeFilter] is [FaceFilterId.NONE], frames pass through untouched with ZERO
 *   conversion overhead, preserving full native camera resolution and FPS.
 * - When a filter is active, downscales natively FIRST via [VideoFrame.Buffer.cropAndScale]
 *   (SIMD libwebrtc path) BEFORE converting to ARGB, uses bulk row [ByteArray] reads/writes
 *   (zero per-pixel ByteBuffer JNI calls), and reuses all bitmaps, pixel arrays, and Canvas
 *   objects so remote video stays smooth at 24–30 FPS instead of stalling at 1 FPS.
 */
class WebRtcFaceFilterProcessor(
    private val delegate: CapturerObserver,
    private val getActiveFilter: () -> FaceFilterId
) : CapturerObserver, Closeable {

    companion object {
        // Native pre-scale target while a filter is active (~25x fewer pixels than 1080p)
        private const val MAX_FILTER_LONG_SIDE = 400
    }

    private val renderer = FaceFilterRenderer()
    private val busy = AtomicBoolean(false)

    private var argbPixels = IntArray(0)
    private var yRowBytes = ByteArray(0)
    private var uRowBytes = ByteArray(0)
    private var vRowBytes = ByteArray(0)

    private var rawBuffer: Bitmap? = null
    private var uprightBuffer: Bitmap? = null
    private var uprightCanvas: Canvas? = null
    private val rotateMatrix = Matrix()

    override fun onCapturerStarted(success: Boolean) {
        delegate.onCapturerStarted(success)
    }

    override fun onCapturerStopped() {
        delegate.onCapturerStopped()
    }

    override fun onFrameCaptured(frame: VideoFrame) {
        val filter = getActiveFilter()
        if (filter == FaceFilterId.NONE) {
            delegate.onFrameCaptured(frame)
            return
        }

        // Prevent frame backlog if CPU is still rendering the previous filtered frame
        if (!busy.compareAndSet(false, true)) return

        var scaledBuffer: VideoFrame.Buffer? = null
        var i420: VideoFrame.I420Buffer? = null
        var outI420: JavaI420Buffer? = null
        try {
            val srcBuf = frame.buffer
            val srcW = srcBuf.width
            val srcH = srcBuf.height
            val longest = maxOf(srcW, srcH).coerceAtLeast(1)

            // CRITICAL: Downscale natively via libwebrtc BEFORE calling toI420() & Kotlin conversion
            val workingBuf = if (longest > MAX_FILTER_LONG_SIDE) {
                val scale = MAX_FILTER_LONG_SIDE.toFloat() / longest.toFloat()
                val scaledW = ((srcW * scale).toInt() and 1.inv()).coerceAtLeast(2)
                val scaledH = ((srcH * scale).toInt() and 1.inv()).coerceAtLeast(2)
                scaledBuffer = srcBuf.cropAndScale(0, 0, srcW, srcH, scaledW, scaledH)
                scaledBuffer
            } else {
                srcBuf
            }

            i420 = workingBuf.toI420() ?: run {
                delegate.onFrameCaptured(frame)
                return
            }

            val rawBmp = i420ToBitmapFast(i420)
            val uprightBmp = rotateIfNeeded(rawBmp, frame.rotation)
            val filteredBmp = renderer.processFrame(uprightBmp, filter)

            outI420 = bitmapToI420Fast(filteredBmp)
            val outFrame = VideoFrame(outI420, 0, frame.timestampNs)
            delegate.onFrameCaptured(outFrame)
            outFrame.release()
            outI420 = null // ownership released with outFrame
        } catch (_: Throwable) {
            // Fall back safely to unfiltered frame if anything fails on this device
            runCatching { delegate.onFrameCaptured(frame) }
        } finally {
            runCatching { outI420?.release() }
            runCatching { i420?.release() }
            runCatching { scaledBuffer?.release() }
            busy.set(false)
        }
    }

    private fun ensureRowBuffers(width: Int, uvWidth: Int) {
        if (yRowBytes.size < width) yRowBytes = ByteArray(width)
        if (uRowBytes.size < uvWidth) uRowBytes = ByteArray(uvWidth)
        if (vRowBytes.size < uvWidth) vRowBytes = ByteArray(uvWidth)
    }

    private fun i420ToBitmapFast(i420: VideoFrame.I420Buffer): Bitmap {
        val w = i420.width
        val h = i420.height
        val uvW = (w + 1) shr 1
        val total = w * h
        if (argbPixels.size < total) {
            argbPixels = IntArray(total)
        }
        ensureRowBuffers(w, uvW)

        val yBuf = i420.dataY.duplicate()
        val uBuf = i420.dataU.duplicate()
        val vBuf = i420.dataV.duplicate()
        val yStride = i420.strideY
        val uStride = i420.strideU
        val vStride = i420.strideV
        val pixels = argbPixels
        val yRowArr = yRowBytes
        val uRowArr = uRowBytes
        val vRowArr = vRowBytes

        var p = 0
        for (row in 0 until h) {
            yBuf.position(row * yStride)
            yBuf.get(yRowArr, 0, w)
            // Read U/V chroma rows only once per 2 luma rows
            if ((row and 1) == 0) {
                val uvRow = row shr 1
                uBuf.position(uvRow * uStride)
                uBuf.get(uRowArr, 0, uvW)
                vBuf.position(uvRow * vStride)
                vBuf.get(vRowArr, 0, uvW)
            }
            for (col in 0 until w) {
                val y = (yRowArr[col].toInt() and 0xFF) - 16
                val uvCol = col shr 1
                val u = (uRowArr[uvCol].toInt() and 0xFF) - 128
                val v = (vRowArr[uvCol].toInt() and 0xFF) - 128
                val y1192 = 1192 * (if (y > 0) y else 0)
                var r = (y1192 + 1634 * v) shr 10
                var g = (y1192 - 833 * v - 400 * u) shr 10
                var b = (y1192 + 2066 * u) shr 10
                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255
                pixels[p++] = -0x1000000 or (r shl 16) or (g shl 8) or b
            }
        }

        val bmp = rawBuffer?.takeIf { !it.isRecycled && it.width == w && it.height == h }
            ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { rawBuffer = it }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun rotateIfNeeded(src: Bitmap, rotationDeg: Int): Bitmap {
        val rot = ((rotationDeg % 360) + 360) % 360
        if (rot == 0) return src

        val targetW = (if (rot == 90 || rot == 270) src.height else src.width) and 1.inv()
        val targetH = (if (rot == 90 || rot == 270) src.width else src.height) and 1.inv()
        val safeW = targetW.coerceAtLeast(2)
        val safeH = targetH.coerceAtLeast(2)

        val existing = uprightBuffer
        val out: Bitmap
        val canvas: Canvas
        if (existing != null && !existing.isRecycled && existing.width == safeW && existing.height == safeH) {
            out = existing
            canvas = uprightCanvas ?: Canvas(out).also { uprightCanvas = it }
        } else {
            out = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888)
            uprightBuffer = out
            canvas = Canvas(out)
            uprightCanvas = canvas
        }

        rotateMatrix.reset()
        rotateMatrix.postTranslate(-src.width * 0.5f, -src.height * 0.5f)
        rotateMatrix.postRotate(rot.toFloat())
        rotateMatrix.postTranslate(safeW * 0.5f, safeH * 0.5f)

        canvas.drawBitmap(src, rotateMatrix, null)
        return out
    }

    private fun bitmapToI420Fast(bitmap: Bitmap): JavaI420Buffer {
        val w = bitmap.width and 1.inv()
        val h = bitmap.height and 1.inv()
        val uvW = w shr 1
        val total = w * h
        if (argbPixels.size < total) {
            argbPixels = IntArray(total)
        }
        ensureRowBuffers(w, uvW)

        val pixels = argbPixels
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val buffer = JavaI420Buffer.allocate(w, h)
        val yBuf = buffer.dataY.duplicate()
        val uBuf = buffer.dataU.duplicate()
        val vBuf = buffer.dataV.duplicate()
        val yStride = buffer.strideY
        val uStride = buffer.strideU
        val vStride = buffer.strideV
        val yRowArr = yRowBytes
        val uRowArr = uRowBytes
        val vRowArr = vRowBytes

        for (row in 0 until h) {
            val srcRow = row * w
            val writeUV = (row and 1) == 0
            if (writeUV) {
                for (col in 0 until w) {
                    val c = pixels[srcRow + col]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    var y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                    if (y < 0) y = 0 else if (y > 255) y = 255
                    yRowArr[col] = y.toByte()
                    if ((col and 1) == 0) {
                        val uvCol = col shr 1
                        var u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                        var v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                        if (u < 0) u = 0 else if (u > 255) u = 255
                        if (v < 0) v = 0 else if (v > 255) v = 255
                        uRowArr[uvCol] = u.toByte()
                        vRowArr[uvCol] = v.toByte()
                    }
                }
                val uvRow = row shr 1
                uBuf.position(uvRow * uStride)
                uBuf.put(uRowArr, 0, uvW)
                vBuf.position(uvRow * vStride)
                vBuf.put(vRowArr, 0, uvW)
            } else {
                for (col in 0 until w) {
                    val c = pixels[srcRow + col]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    var y = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                    if (y < 0) y = 0 else if (y > 255) y = 255
                    yRowArr[col] = y.toByte()
                }
            }
            yBuf.position(row * yStride)
            yBuf.put(yRowArr, 0, w)
        }
        return buffer
    }

    override fun close() {
        renderer.close()
        uprightCanvas = null
        rawBuffer?.let { if (!it.isRecycled) it.recycle() }
        rawBuffer = null
        uprightBuffer?.let { if (!it.isRecycled) it.recycle() }
        uprightBuffer = null
    }
}
