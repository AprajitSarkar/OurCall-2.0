package com.example.filters

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.os.SystemClock
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Offline, on-device real-time face filter renderer powered by ML Kit Face Detection
 * + GPU/Skia-accelerated `Canvas.drawBitmapMesh` warps + vector face props.
 *
 * Works identically for both live WebRTC video calls and CameraX photo/video capture:
 * - Zero API keys, 100% offline.
 * - Async non-blocking face detection on a small downscaled frame so rendering stays fast.
 * - Exponential moving average smoothing + short holdover eliminates landmark jitter & flicker.
 */
class FaceFilterRenderer : Closeable {

    companion object {
        private const val MESH_COLS = 16
        private const val MESH_ROWS = 16
        private const val MAX_DETECT_SIDE = 280
        private const val DETECT_INTERVAL_MS = 120L
        private const val FACE_HOLDOVER_MS = 450L
        private const val SMOOTH_ALPHA = 0.46f
        private const val MAX_FACES = 4
    }

    private val detector: FaceDetector by lazy {
        val options = FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.14f)
            .enableTracking()
            .build()
        FaceDetection.getClient(options)
    }

    private val detectInFlight = AtomicBoolean(false)
    @Volatile
    private var lastDetectScheduleMs: Long = 0L
    @Volatile
    private var pendingDetectRecycle = false
    @Volatile
    private var lastDetectedFaces: List<NormalizedFaceGeometry> = emptyList()
    @Volatile
    private var closed = false

    private val meshVerts = FloatArray((MESH_COLS + 1) * (MESH_ROWS + 1) * 2)
    private var warpOutX = 0f
    private var warpOutY = 0f
    private val pixelFaceBuffer = ArrayList<PixelFaceGeometry>(MAX_FACES)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val alienTintPaint = Paint().apply {
        color = Color.argb(46, 34, 197, 94)
    }
    private val comicPaint: Paint by lazy {
        val cm = ColorMatrix().apply {
            setSaturation(1.48f)
            val c = 1.18f
            val t = (-0.5f * c + 0.5f) * 255f
            postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }

    private var scratchOutput: Bitmap? = null
    private var scratchCanvas: Canvas? = null
    private var detectBuffer: Bitmap? = null
    private var detectCanvas: Canvas? = null

    /**
     * Processes an upright [source] Bitmap with [filter].
     * Returns a reusable output Bitmap (valid until next call on this renderer) when filtering
     * is applied, or [source] directly when [filter] is [FaceFilterId.NONE].
     */
    fun processFrame(source: Bitmap, filter: FaceFilterId): Bitmap {
        if (closed || filter == FaceFilterId.NONE) return source

        val now = SystemClock.elapsedRealtime()
        if (filter.needsFaceTracking) {
            maybeScheduleFaceDetection(source, now)
        }

        val w = source.width.toFloat()
        val h = source.height.toFloat()
        pixelFaceBuffer.clear()
        if (filter.needsFaceTracking) {
            val facesSnap = lastDetectedFaces
            for (i in facesSnap.indices) {
                val f = facesSnap[i]
                if (now - f.updatedAtMs <= FACE_HOLDOVER_MS) {
                    pixelFaceBuffer.add(f.toPixelSpace(w, h))
                }
            }
        }

        val out = obtainScratchBitmap(source.width, source.height)
        val canvas = scratchCanvas ?: Canvas(out).also { scratchCanvas = it }
        canvas.drawColor(Color.BLACK, PorterDuff.Mode.SRC)

        val hasFaces = pixelFaceBuffer.isNotEmpty()
        val needsMeshWarp = when (filter) {
            FaceFilterId.FISH_EYE -> true
            FaceFilterId.BIG_HEAD,
            FaceFilterId.BIG_EYES,
            FaceFilterId.SMALL_EYES,
            FaceFilterId.ALIEN_HEAD,
            FaceFilterId.WIDE_FACE,
            FaceFilterId.TINY_FACE,
            FaceFilterId.BIG_SMILE -> hasFaces
            else -> false
        }

        if (needsMeshWarp) {
            buildWarpedMesh(w, h, pixelFaceBuffer, filter)
            canvas.drawBitmapMesh(
                source,
                MESH_COLS,
                MESH_ROWS,
                meshVerts,
                0,
                null,
                0,
                if (filter == FaceFilterId.COMIC_POP) comicPaint else bitmapPaint
            )
        } else {
            canvas.drawBitmap(
                source,
                0f,
                0f,
                if (filter == FaceFilterId.COMIC_POP) comicPaint else bitmapPaint
            )
        }

        if (filter == FaceFilterId.ALIEN_HEAD && hasFaces) {
            canvas.drawRect(0f, 0f, w, h, alienTintPaint)
        }

        if (hasFaces) {
            for (i in pixelFaceBuffer.indices) {
                FaceFilterPropsDrawer.drawProps(canvas, pixelFaceBuffer[i], filter)
            }
        }

        return out
    }

    /**
     * Produces a fresh standalone copy of the filtered frame (safe for saving to JPEG or passing
     * to another thread while live rendering continues).
     */
    fun processFrameCopy(source: Bitmap, filter: FaceFilterId): Bitmap {
        val result = processFrame(source, filter)
        return if (result === source) source.copy(Bitmap.Config.ARGB_8888, false)
        else result.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun obtainScratchBitmap(width: Int, height: Int): Bitmap {
        val existing = scratchOutput
        if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
            return existing
        }
        val created = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        scratchOutput = created
        scratchCanvas = Canvas(created)
        return created
    }

    private fun maybeScheduleFaceDetection(source: Bitmap, nowMs: Long) {
        if (closed) return
        if (nowMs - lastDetectScheduleMs < DETECT_INTERVAL_MS) return
        if (!detectInFlight.compareAndSet(false, true)) return
        lastDetectScheduleMs = nowMs

        val detectBitmap: Bitmap
        try {
            val longest = max(source.width, source.height).coerceAtLeast(1)
            val scale = (MAX_DETECT_SIDE.toFloat() / longest).coerceAtMost(1f)
            val dw = (source.width * scale).toInt().coerceAtLeast(32)
            val dh = (source.height * scale).toInt().coerceAtLeast(32)
            val existing = detectBuffer
            val bmp: Bitmap
            val c: Canvas
            if (existing != null && !existing.isRecycled && existing.width == dw && existing.height == dh) {
                bmp = existing
                c = detectCanvas ?: Canvas(bmp).also { detectCanvas = it }
            } else {
                bmp = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888)
                c = Canvas(bmp)
                detectBuffer = bmp
                detectCanvas = c
            }
            c.drawColor(Color.BLACK, PorterDuff.Mode.SRC)
            c.drawBitmap(source, null, android.graphics.Rect(0, 0, dw, dh), null)
            detectBitmap = bmp
        } catch (_: Throwable) {
            detectInFlight.set(false)
            return
        }

        val inputW = detectBitmap.width.toFloat()
        val inputH = detectBitmap.height.toFloat()
        val image = try {
            InputImage.fromBitmap(detectBitmap, 0)
        } catch (_: Throwable) {
            detectInFlight.set(false)
            return
        }

        try {
            detector.process(image)
                .addOnSuccessListener { faces ->
                    if (!closed) {
                        val updated = faces
                            .sortedByDescending { it.boundingBox.width() * it.boundingBox.height() }
                            .take(MAX_FACES)
                            .map { f -> toNormalizedGeometry(f, inputW, inputH, nowMs) }
                        if (updated.isNotEmpty()) {
                            lastDetectedFaces = smoothFaces(lastDetectedFaces, updated)
                        }
                    }
                }
                .addOnCompleteListener {
                    detectInFlight.set(false)
                    if (pendingDetectRecycle) {
                        pendingDetectRecycle = false
                        detectCanvas = null
                        detectBuffer?.let { if (!it.isRecycled) it.recycle() }
                        detectBuffer = null
                    }
                }
        } catch (_: Throwable) {
            detectInFlight.set(false)
        }
    }

    private fun toNormalizedGeometry(
        face: Face,
        imgW: Float,
        imgH: Float,
        nowMs: Long
    ): NormalizedFaceGeometry {
        val box = face.boundingBox
        val cx = box.exactCenterX() / imgW
        val cy = box.exactCenterY() / imgH
        val bw = (box.width() / imgW).coerceIn(0.05f, 1.0f)
        val bh = (box.height() / imgH).coerceIn(0.05f, 1.0f)

        val lEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
        val rEye = face.getLandmark(FaceLandmark.RIGHT_EYE)?.position
        val nose = face.getLandmark(FaceLandmark.NOSE_BASE)?.position
        val mLeft = face.getLandmark(FaceLandmark.MOUTH_LEFT)?.position
        val mRight = face.getLandmark(FaceLandmark.MOUTH_RIGHT)?.position
        val mBottom = face.getLandmark(FaceLandmark.MOUTH_BOTTOM)?.position

        // Order left/right in image space so props & eye warps stay intuitive
        val p1x = (lEye?.x ?: (box.exactCenterX() - box.width() * 0.22f)) / imgW
        val p1y = (lEye?.y ?: (box.exactCenterY() - box.height() * 0.14f)) / imgH
        val p2x = (rEye?.x ?: (box.exactCenterX() + box.width() * 0.22f)) / imgW
        val p2y = (rEye?.y ?: (box.exactCenterY() - box.height() * 0.14f)) / imgH

        val (leftEx, leftEy, rightEx, rightEy) = if (p1x <= p2x) {
            Quad(p1x, p1y, p2x, p2y)
        } else {
            Quad(p2x, p2y, p1x, p1y)
        }

        val noseX = (nose?.x ?: box.exactCenterX()) / imgW
        val noseY = (nose?.y ?: (box.exactCenterY() + box.height() * 0.04f)) / imgH

        val mouthX = when {
            mLeft != null && mRight != null -> (mLeft.x + mRight.x) * 0.5f / imgW
            mBottom != null -> mBottom.x / imgW
            else -> cx
        }
        val mouthY = when {
            mLeft != null && mRight != null -> (mLeft.y + mRight.y) * 0.5f / imgH
            mBottom != null -> mBottom.y / imgH
            else -> cy + bh * 0.25f
        }
        val mouthW = if (mLeft != null && mRight != null) {
            (hypot(mRight.x - mLeft.x, mRight.y - mLeft.y) / imgW).coerceIn(bw * 0.2f, bw * 0.78f)
        } else {
            bw * 0.42f
        }
        val eyeDist = FaceFilterPropsDrawer.safeEyeDistance(leftEx, leftEy, rightEx, rightEy, bw)

        return NormalizedFaceGeometry(
            trackingId = face.trackingId ?: -1,
            centerX = cx,
            centerY = cy,
            width = bw,
            height = bh,
            leftEyeX = leftEx,
            leftEyeY = leftEy,
            rightEyeX = rightEx,
            rightEyeY = rightEy,
            noseX = noseX,
            noseY = noseY,
            mouthX = mouthX,
            mouthY = mouthY,
            mouthWidth = mouthW,
            eyeDistance = eyeDist,
            rollDeg = face.headEulerAngleZ,
            yawDeg = face.headEulerAngleY,
            updatedAtMs = nowMs
        )
    }

    private fun smoothFaces(
        previous: List<NormalizedFaceGeometry>,
        current: List<NormalizedFaceGeometry>
    ): List<NormalizedFaceGeometry> {
        if (previous.isEmpty()) return current
        return current.mapIndexed { idx, cur ->
            val prev = previous.firstOrNull { cur.trackingId != -1 && it.trackingId == cur.trackingId }
                ?: previous.getOrNull(idx)?.takeIf {
                    abs(it.centerX - cur.centerX) < 0.25f && abs(it.centerY - cur.centerY) < 0.25f
                }
            if (prev == null) cur else lerpFace(prev, cur, SMOOTH_ALPHA)
        }
    }

    private fun lerpFace(a: NormalizedFaceGeometry, b: NormalizedFaceGeometry, t: Float): NormalizedFaceGeometry {
        fun l(x: Float, y: Float) = x + (y - x) * t
        return NormalizedFaceGeometry(
            trackingId = b.trackingId,
            centerX = l(a.centerX, b.centerX),
            centerY = l(a.centerY, b.centerY),
            width = l(a.width, b.width),
            height = l(a.height, b.height),
            leftEyeX = l(a.leftEyeX, b.leftEyeX),
            leftEyeY = l(a.leftEyeY, b.leftEyeY),
            rightEyeX = l(a.rightEyeX, b.rightEyeX),
            rightEyeY = l(a.rightEyeY, b.rightEyeY),
            noseX = l(a.noseX, b.noseX),
            noseY = l(a.noseY, b.noseY),
            mouthX = l(a.mouthX, b.mouthX),
            mouthY = l(a.mouthY, b.mouthY),
            mouthWidth = l(a.mouthWidth, b.mouthWidth),
            eyeDistance = l(a.eyeDistance, b.eyeDistance),
            rollDeg = l(a.rollDeg, b.rollDeg),
            yawDeg = l(a.yawDeg, b.yawDeg),
            updatedAtMs = b.updatedAtMs
        )
    }

    private fun buildWarpedMesh(
        width: Float,
        height: Float,
        faces: List<PixelFaceGeometry>,
        filter: FaceFilterId
    ) {
        val verts = meshVerts
        var idx = 0
        for (row in 0..MESH_ROWS) {
            val baseY = height * row / MESH_ROWS
            val isBorderY = row == 0 || row == MESH_ROWS
            for (col in 0..MESH_COLS) {
                val baseX = width * col / MESH_COLS
                val isBorderX = col == 0 || col == MESH_COLS

                if (isBorderX || isBorderY) {
                    verts[idx++] = baseX
                    verts[idx++] = baseY
                    continue
                }

                warpOutX = baseX
                warpOutY = baseY

                if (filter == FaceFilterId.FISH_EYE) {
                    val r = min(width, height) * 0.62f
                    applyRadialWarpInPlace(width * 0.5f, height * 0.5f, r, 0.72f, 0.72f)
                } else {
                    for (fi in faces.indices) {
                        val face = faces[fi]
                        when (filter) {
                            FaceFilterId.BIG_HEAD -> {
                                val r = max(face.width, face.height) * 0.85f
                                applyRadialWarpInPlace(face.centerX, face.centerY - face.height * 0.05f, r, 0.62f, 0.58f)
                            }
                            FaceFilterId.BIG_EYES -> {
                                val r = (face.eyeDistance * 0.58f).coerceAtLeast(14f)
                                applyRadialWarpInPlace(face.leftEyeX, face.leftEyeY, r, 0.85f, 0.85f)
                                applyRadialWarpInPlace(face.rightEyeX, face.rightEyeY, r, 0.85f, 0.85f)
                            }
                            FaceFilterId.SMALL_EYES -> {
                                val r = (face.eyeDistance * 0.52f).coerceAtLeast(14f)
                                applyRadialWarpInPlace(face.leftEyeX, face.leftEyeY, r, -0.56f, -0.56f)
                                applyRadialWarpInPlace(face.rightEyeX, face.rightEyeY, r, -0.56f, -0.56f)
                            }
                            FaceFilterId.ALIEN_HEAD -> {
                                val topR = max(face.width, face.height) * 0.68f
                                applyRadialWarpInPlace(face.centerX, face.centerY - face.height * 0.28f, topR, 0.68f, 0.65f)
                                val chinR = max(face.width, face.height) * 0.52f
                                applyRadialWarpInPlace(face.centerX, face.centerY + face.height * 0.34f, chinR, -0.50f, 0.22f)
                                val eyeR = (face.eyeDistance * 0.54f).coerceAtLeast(12f)
                                applyRadialWarpInPlace(face.leftEyeX, face.leftEyeY, eyeR, 0.60f, 0.60f)
                                applyRadialWarpInPlace(face.rightEyeX, face.rightEyeY, eyeR, 0.60f, 0.60f)
                            }
                            FaceFilterId.WIDE_FACE -> {
                                val r = max(face.width, face.height) * 0.80f
                                applyRadialWarpInPlace(face.centerX, face.centerY + face.height * 0.08f, r, 0.72f, 0.14f)
                            }
                            FaceFilterId.TINY_FACE -> {
                                val r = max(face.width, face.height) * 0.72f
                                applyRadialWarpInPlace(face.centerX, face.centerY, r, -0.55f, -0.55f)
                            }
                            FaceFilterId.BIG_SMILE -> {
                                val r = max(face.mouthWidth * 1.15f, face.width * 0.50f)
                                applyRadialWarpInPlace(face.mouthX, face.mouthY, r, 0.70f, 0.44f)
                            }
                            else -> Unit
                        }
                    }
                }

                verts[idx++] = warpOutX.coerceIn(0f, width)
                verts[idx++] = warpOutY.coerceIn(0f, height)
            }
        }
    }

    /**
     * Smooth C1 radial bulge (strength > 0) or pinch (strength < 0) around (cx, cy),
     * mutating [warpOutX] and [warpOutY] in place with zero heap allocations.
     */
    private fun applyRadialWarpInPlace(
        cx: Float,
        cy: Float,
        radius: Float,
        strengthX: Float,
        strengthY: Float
    ) {
        val dx = warpOutX - cx
        val dy = warpOutY - cy
        val distSq = dx * dx + dy * dy
        val rSq = radius * radius
        if (distSq >= rSq || distSq <= 0.0001f) return
        val t = kotlin.math.sqrt(distSq) / radius
        val falloff = (1f - t) * (1f - t)
        val fx = (1f + strengthX * falloff).coerceAtLeast(0.28f)
        val fy = (1f + strengthY * falloff).coerceAtLeast(0.28f)
        warpOutX = cx + dx * fx
        warpOutY = cy + dy * fy
    }

    override fun close() {
        closed = true
        runCatching { detector.close() }
        scratchCanvas = null
        scratchOutput?.let {
            if (!it.isRecycled) it.recycle()
        }
        scratchOutput = null
        if (detectInFlight.get()) {
            pendingDetectRecycle = true
        } else {
            detectCanvas = null
            detectBuffer?.let {
                if (!it.isRecycled) it.recycle()
            }
            detectBuffer = null
        }
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)
}
