package com.example.filters

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

/**
 * Draws crisp, shaded, head-tilt-tracked Snapchat/WhatsApp-style face props
 * (hats, crowns, sunglasses, ears, noses, whiskers, mustache, horns, hearts).
 */
internal object FaceFilterPropsDrawer {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    fun drawProps(canvas: Canvas, face: PixelFaceGeometry, filter: FaceFilterId) {
        val eyeAngleDeg = Math.toDegrees(
            atan2(
                (face.rightEyeY - face.leftEyeY).toDouble(),
                (face.rightEyeX - face.leftEyeX).toDouble()
            )
        ).toFloat()
        // Use eye-line angle when eyes are horizontally ordered; fallback to ML Kit roll angle
        val tiltDeg = if (face.rightEyeX > face.leftEyeX + 4f) eyeAngleDeg else -face.rollDeg

        when (filter) {
            FaceFilterId.COWBOY_HAT -> drawCowboyHat(canvas, face, tiltDeg)
            FaceFilterId.PARTY_HAT -> drawPartyHat(canvas, face, tiltDeg)
            FaceFilterId.GOLD_CROWN -> drawGoldCrown(canvas, face, tiltDeg)
            FaceFilterId.GRAD_CAP -> drawGradCap(canvas, face, tiltDeg)
            FaceFilterId.WIZARD_HAT -> drawWizardHat(canvas, face, tiltDeg)
            FaceFilterId.COOL_SUNGLASSES -> drawSunglasses(canvas, face, tiltDeg)
            FaceFilterId.MUSTACHE -> drawMustacheAndGlasses(canvas, face, tiltDeg)
            FaceFilterId.CLOWN_NOSE -> drawClown(canvas, face, tiltDeg)
            FaceFilterId.DOG_PUPPY -> drawPuppy(canvas, face, tiltDeg)
            FaceFilterId.BUNNY_EARS -> drawBunny(canvas, face, tiltDeg)
            FaceFilterId.CAT_EARS -> drawCat(canvas, face, tiltDeg)
            FaceFilterId.DEVIL_HORNS -> drawDevilHorns(canvas, face, tiltDeg)
            FaceFilterId.HEART_EYES -> drawHeartEyes(canvas, face, tiltDeg)
            else -> Unit
        }
    }

    private fun headAnchor(face: PixelFaceGeometry): Pair<Float, Float> {
        val eyeMidX = (face.leftEyeX + face.rightEyeX) * 0.5f
        val eyeMidY = (face.leftEyeY + face.rightEyeY) * 0.5f
        return eyeMidX to (eyeMidY - face.height * 0.36f)
    }

    private fun drawCowboyHat(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val w = face.width * 1.48f
        val h = face.height * 0.62f

        canvas.save()
        canvas.translate(ax, ay)
        canvas.rotate(tiltDeg)

        // Subtle brim shadow
        fillPaint.shader = null
        fillPaint.color = Color.argb(90, 20, 10, 0)
        canvas.drawOval(RectF(-w * 0.50f, h * 0.04f, w * 0.50f, h * 0.34f), fillPaint)

        // Crown body
        val crownPath = Path().apply {
            moveTo(-w * 0.28f, h * 0.14f)
            cubicTo(-w * 0.30f, -h * 0.58f, -w * 0.14f, -h * 0.72f, -w * 0.06f, -h * 0.58f)
            quadTo(0f, -h * 0.42f, w * 0.06f, -h * 0.58f)
            cubicTo(w * 0.14f, -h * 0.72f, w * 0.30f, -h * 0.58f, w * 0.28f, h * 0.14f)
            close()
        }
        fillPaint.shader = LinearGradient(
            0f, -h * 0.7f, 0f, h * 0.15f,
            intArrayOf(Color.parseColor("#A4602C"), Color.parseColor("#6E3814")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(crownPath, fillPaint)
        fillPaint.shader = null

        // Hat band
        fillPaint.color = Color.parseColor("#3E1F0C")
        canvas.drawRoundRect(RectF(-w * 0.28f, -h * 0.04f, w * 0.28f, h * 0.12f), h * 0.04f, h * 0.04f, fillPaint)

        // Wide curved brim
        val brimPath = Path().apply {
            moveTo(-w * 0.56f, -h * 0.04f)
            quadTo(-w * 0.36f, h * 0.28f, 0f, h * 0.22f)
            quadTo(w * 0.36f, h * 0.28f, w * 0.56f, -h * 0.04f)
            quadTo(w * 0.32f, h * 0.08f, 0f, h * 0.05f)
            quadTo(-w * 0.32f, h * 0.08f, -w * 0.56f, -h * 0.04f)
            close()
        }
        fillPaint.shader = LinearGradient(
            -w * 0.55f, 0f, w * 0.55f, h * 0.2f,
            intArrayOf(Color.parseColor("#5C2D0F"), Color.parseColor("#8C4E22"), Color.parseColor("#5C2D0F")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(brimPath, fillPaint)
        fillPaint.shader = null

        // Gold sheriff star on band
        drawStar(canvas, 0f, h * 0.04f, h * 0.10f, Color.parseColor("#FACC15"))

        strokePaint.strokeWidth = (w * 0.012f).coerceAtLeast(2f)
        strokePaint.color = Color.parseColor("#3E1F0C")
        canvas.drawPath(crownPath, strokePaint)
        canvas.drawPath(brimPath, strokePaint)

        canvas.restore()
    }

    private fun drawPartyHat(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val w = face.width * 0.72f
        val h = face.height * 0.88f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.05f)
        canvas.rotate(tiltDeg - 8f)

        val conePath = Path().apply {
            moveTo(-w * 0.5f, 0f)
            lineTo(0f, -h)
            lineTo(w * 0.5f, 0f)
            quadTo(0f, h * 0.12f, -w * 0.5f, 0f)
            close()
        }
        fillPaint.shader = LinearGradient(
            -w * 0.5f, -h, w * 0.5f, 0f,
            intArrayOf(Color.parseColor("#EC4899"), Color.parseColor("#8B5CF6"), Color.parseColor("#06B6D4")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(conePath, fillPaint)
        fillPaint.shader = null

        // Diagonal festive stripes clipped to cone
        canvas.save()
        canvas.clipPath(conePath)
        strokePaint.color = Color.parseColor("#FDE047")
        strokePaint.strokeWidth = w * 0.09f
        canvas.drawLine(-w * 0.6f, -h * 0.18f, w * 0.6f, -h * 0.42f, strokePaint)
        strokePaint.color = Color.parseColor("#34D399")
        canvas.drawLine(-w * 0.6f, -h * 0.48f, w * 0.6f, -h * 0.72f, strokePaint)
        fillPaint.color = Color.WHITE
        canvas.drawCircle(-w * 0.14f, -h * 0.2f, w * 0.045f, fillPaint)
        canvas.drawCircle(w * 0.18f, -h * 0.12f, w * 0.04f, fillPaint)
        canvas.drawCircle(w * 0.02f, -h * 0.58f, w * 0.04f, fillPaint)
        canvas.restore()

        // Ruffle base trim
        val trimCount = 7
        for (i in 0 until trimCount) {
            val t = i / (trimCount - 1f)
            val tx = -w * 0.48f + w * 0.96f * t
            fillPaint.color = if (i % 2 == 0) Color.parseColor("#FDE047") else Color.WHITE
            canvas.drawCircle(tx, h * 0.02f, w * 0.08f, fillPaint)
        }

        // Fluffy pom-pom on top
        fillPaint.color = Color.parseColor("#FACC15")
        canvas.drawCircle(0f, -h, w * 0.14f, fillPaint)
        fillPaint.color = Color.parseColor("#FEF08A")
        canvas.drawCircle(-w * 0.04f, -h - w * 0.04f, w * 0.06f, fillPaint)

        canvas.restore()
    }

    private fun drawGoldCrown(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val w = face.width * 0.98f
        val h = face.height * 0.48f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.02f)
        canvas.rotate(tiltDeg)

        val crown = Path().apply {
            moveTo(-w * 0.48f, 0f)
            lineTo(-w * 0.52f, -h * 0.80f)
            lineTo(-w * 0.22f, -h * 0.42f)
            lineTo(0f, -h * 1.0f)
            lineTo(w * 0.22f, -h * 0.42f)
            lineTo(w * 0.52f, -h * 0.80f)
            lineTo(w * 0.48f, 0f)
            quadTo(0f, h * 0.18f, -w * 0.48f, 0f)
            close()
        }
        fillPaint.shader = LinearGradient(
            -w * 0.5f, -h, w * 0.5f, h * 0.15f,
            intArrayOf(Color.parseColor("#FDE047"), Color.parseColor("#F59E0B"), Color.parseColor("#FACC15")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(crown, fillPaint)
        fillPaint.shader = null

        strokePaint.color = Color.parseColor("#92400E")
        strokePaint.strokeWidth = (w * 0.018f).coerceAtLeast(2f)
        canvas.drawPath(crown, strokePaint)

        // Base rim & jewels
        fillPaint.color = Color.parseColor("#DC2626")
        canvas.drawCircle(0f, -h * 0.22f, h * 0.14f, fillPaint)
        fillPaint.color = Color.parseColor("#3B82F6")
        canvas.drawCircle(-w * 0.26f, -h * 0.14f, h * 0.10f, fillPaint)
        fillPaint.color = Color.parseColor("#10B981")
        canvas.drawCircle(w * 0.26f, -h * 0.14f, h * 0.10f, fillPaint)

        // Pearls on tips
        fillPaint.color = Color.parseColor("#FEF9C3")
        canvas.drawCircle(-w * 0.52f, -h * 0.82f, h * 0.10f, fillPaint)
        canvas.drawCircle(0f, -h * 1.02f, h * 0.12f, fillPaint)
        canvas.drawCircle(w * 0.52f, -h * 0.82f, h * 0.10f, fillPaint)

        canvas.restore()
    }

    private fun drawGradCap(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val w = face.width * 1.38f
        val h = face.height * 0.42f

        canvas.save()
        canvas.translate(ax, ay)
        canvas.rotate(tiltDeg)

        // Skull cap
        fillPaint.shader = null
        fillPaint.color = Color.parseColor("#18181B")
        canvas.drawArc(RectF(-w * 0.26f, -h * 0.2f, w * 0.26f, h * 0.5f), 180f, 180f, true, fillPaint)

        // Mortarboard diamond
        val board = Path().apply {
            moveTo(0f, -h * 0.85f)
            lineTo(w * 0.54f, -h * 0.25f)
            lineTo(0f, h * 0.25f)
            lineTo(-w * 0.54f, -h * 0.25f)
            close()
        }
        fillPaint.color = Color.parseColor("#27272A")
        canvas.drawPath(board, fillPaint)
        strokePaint.color = Color.parseColor("#09090B")
        strokePaint.strokeWidth = (w * 0.015f).coerceAtLeast(2f)
        canvas.drawPath(board, strokePaint)

        // Gold button & dangling tassel
        strokePaint.color = Color.parseColor("#FACC15")
        strokePaint.strokeWidth = (w * 0.022f).coerceAtLeast(3f)
        canvas.drawLine(0f, -h * 0.25f, w * 0.46f, -h * 0.18f, strokePaint)
        canvas.drawLine(w * 0.46f, -h * 0.18f, w * 0.49f, h * 0.72f, strokePaint)
        fillPaint.color = Color.parseColor("#FACC15")
        canvas.drawCircle(0f, -h * 0.25f, w * 0.035f, fillPaint)
        canvas.drawRoundRect(RectF(w * 0.45f, h * 0.65f, w * 0.53f, h * 0.92f), 6f, 6f, fillPaint)

        canvas.restore()
    }

    private fun drawWizardHat(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val w = face.width * 1.44f
        val h = face.height * 1.05f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.05f)
        canvas.rotate(tiltDeg)

        // Pointed drooping cone
        val cone = Path().apply {
            moveTo(-w * 0.30f, 0f)
            quadTo(-w * 0.12f, -h * 0.60f, w * 0.16f, -h * 0.92f)
            quadTo(w * 0.08f, -h * 0.55f, w * 0.30f, 0f)
            close()
        }
        fillPaint.shader = LinearGradient(
            0f, -h, 0f, 0f,
            intArrayOf(Color.parseColor("#4C1D95"), Color.parseColor("#7C3AED")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawPath(cone, fillPaint)
        fillPaint.shader = null

        // Wide starry brim
        fillPaint.color = Color.parseColor("#5B21B6")
        canvas.drawOval(RectF(-w * 0.52f, -h * 0.12f, w * 0.52f, h * 0.16f), fillPaint)
        strokePaint.color = Color.parseColor("#2E1065")
        strokePaint.strokeWidth = (w * 0.014f).coerceAtLeast(2f)
        canvas.drawOval(RectF(-w * 0.52f, -h * 0.12f, w * 0.52f, h * 0.16f), strokePaint)

        // Stars
        drawStar(canvas, -w * 0.06f, -h * 0.34f, w * 0.055f, Color.parseColor("#FDE047"))
        drawStar(canvas, w * 0.09f, -h * 0.56f, w * 0.038f, Color.parseColor("#FDE047"))
        drawStar(canvas, w * 0.10f, -h * 0.16f, w * 0.042f, Color.parseColor("#E9D5FF"))

        canvas.restore()
    }

    private fun drawSunglasses(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val eyeMidX = (face.leftEyeX + face.rightEyeX) * 0.5f
        val eyeMidY = (face.leftEyeY + face.rightEyeY) * 0.5f
        val dist = face.eyeDistance
        val lensW = dist * 0.88f
        val lensH = dist * 0.62f

        canvas.save()
        canvas.translate(eyeMidX, eyeMidY)
        canvas.rotate(tiltDeg)

        val leftRect = RectF(-dist * 0.50f - lensW * 0.5f, -lensH * 0.42f, -dist * 0.50f + lensW * 0.5f, lensH * 0.58f)
        val rightRect = RectF(dist * 0.50f - lensW * 0.5f, -lensH * 0.42f, dist * 0.50f + lensW * 0.5f, lensH * 0.58f)

        // Aviator lenses with sleek dark gradient
        fillPaint.shader = LinearGradient(
            0f, -lensH * 0.4f, 0f, lensH * 0.6f,
            intArrayOf(Color.parseColor("#0F172A"), Color.parseColor("#1E293B"), Color.parseColor("#09090B")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(leftRect, lensH * 0.42f, lensH * 0.48f, fillPaint)
        canvas.drawRoundRect(rightRect, lensH * 0.42f, lensH * 0.48f, fillPaint)
        fillPaint.shader = null

        // Glossy diagonal reflections
        strokePaint.color = Color.argb(120, 224, 242, 254)
        strokePaint.strokeWidth = (lensW * 0.11f).coerceAtLeast(3f)
        canvas.drawLine(leftRect.left + lensW * 0.2f, leftRect.top + lensH * 0.22f, leftRect.left + lensW * 0.48f, leftRect.top + lensH * 0.64f, strokePaint)
        canvas.drawLine(rightRect.left + lensW * 0.2f, rightRect.top + lensH * 0.22f, rightRect.left + lensW * 0.48f, rightRect.top + lensH * 0.64f, strokePaint)

        // Gold metallic rim & double bridge
        strokePaint.color = Color.parseColor("#F59E0B")
        strokePaint.strokeWidth = (dist * 0.065f).coerceAtLeast(3f)
        canvas.drawRoundRect(leftRect, lensH * 0.42f, lensH * 0.48f, strokePaint)
        canvas.drawRoundRect(rightRect, lensH * 0.42f, lensH * 0.48f, strokePaint)
        canvas.drawLine(-dist * 0.50f + lensW * 0.45f, -lensH * 0.12f, dist * 0.50f - lensW * 0.45f, -lensH * 0.12f, strokePaint)
        canvas.drawLine(-dist * 0.50f + lensW * 0.40f, -lensH * 0.34f, dist * 0.50f - lensW * 0.40f, -lensH * 0.34f, strokePaint)

        canvas.restore()
    }

    private fun drawMustacheAndGlasses(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        // Round gentleman spectacles
        val eyeMidX = (face.leftEyeX + face.rightEyeX) * 0.5f
        val eyeMidY = (face.leftEyeY + face.rightEyeY) * 0.5f
        val r = face.eyeDistance * 0.38f
        canvas.save()
        canvas.translate(eyeMidX, eyeMidY)
        canvas.rotate(tiltDeg)
        strokePaint.color = Color.parseColor("#292524")
        strokePaint.strokeWidth = (r * 0.16f).coerceAtLeast(3f)
        canvas.drawCircle(-face.eyeDistance * 0.5f, 0f, r, strokePaint)
        canvas.drawCircle(face.eyeDistance * 0.5f, 0f, r, strokePaint)
        canvas.drawLine(-face.eyeDistance * 0.5f + r, 0f, face.eyeDistance * 0.5f - r, 0f, strokePaint)
        canvas.restore()

        // Curly mustache centered between nose and mouth
        val mx = (face.noseX + face.mouthX) * 0.5f
        val my = face.noseY + (face.mouthY - face.noseY) * 0.52f
        val mw = (face.mouthWidth * 1.48f).coerceAtLeast(face.width * 0.52f)
        val mh = mw * 0.28f

        canvas.save()
        canvas.translate(mx, my)
        canvas.rotate(tiltDeg)
        val path = Path().apply {
            moveTo(0f, -mh * 0.15f)
            cubicTo(-mw * 0.18f, -mh * 0.65f, -mw * 0.45f, -mh * 0.25f, -mw * 0.54f, -mh * 0.55f)
            cubicTo(-mw * 0.56f, mh * 0.05f, -mw * 0.35f, mh * 0.68f, -mw * 0.04f, mh * 0.25f)
            lineTo(0f, mh * 0.12f)
            lineTo(mw * 0.04f, mh * 0.25f)
            cubicTo(mw * 0.35f, mh * 0.68f, mw * 0.56f, mh * 0.05f, mw * 0.54f, -mh * 0.55f)
            cubicTo(mw * 0.45f, -mh * 0.25f, mw * 0.18f, -mh * 0.65f, 0f, -mh * 0.15f)
            close()
        }
        fillPaint.shader = null
        fillPaint.color = Color.parseColor("#291E1A")
        canvas.drawPath(path, fillPaint)
        canvas.restore()
    }

    private fun drawClown(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val tuftR = face.width * 0.24f

        // Rainbow hair tufts on left & right temples
        canvas.save()
        canvas.translate(ax, ay + face.height * 0.16f)
        canvas.rotate(tiltDeg)
        val leftColors = intArrayOf(Color.parseColor("#EF4444"), Color.parseColor("#F59E0B"), Color.parseColor("#FACC15"))
        val rightColors = intArrayOf(Color.parseColor("#3B82F6"), Color.parseColor("#22C55E"), Color.parseColor("#A855F7"))
        leftColors.forEachIndexed { idx, c ->
            fillPaint.color = c
            canvas.drawCircle(-face.width * 0.52f - idx * tuftR * 0.20f, -idx * tuftR * 0.38f + tuftR * 0.3f, tuftR * 0.72f, fillPaint)
        }
        rightColors.forEachIndexed { idx, c ->
            fillPaint.color = c
            canvas.drawCircle(face.width * 0.52f + idx * tuftR * 0.20f, -idx * tuftR * 0.38f + tuftR * 0.3f, tuftR * 0.72f, fillPaint)
        }
        canvas.restore()

        // Rosy blush cheeks
        fillPaint.color = Color.argb(115, 244, 63, 94)
        val cheekR = face.width * 0.12f
        canvas.drawCircle(face.leftEyeX - face.width * 0.08f, face.noseY + face.height * 0.04f, cheekR, fillPaint)
        canvas.drawCircle(face.rightEyeX + face.width * 0.08f, face.noseY + face.height * 0.04f, cheekR, fillPaint)

        // Shiny red clown nose
        val nr = face.width * 0.16f
        fillPaint.shader = RadialGradient(
            face.noseX - nr * 0.3f, face.noseY - nr * 0.3f, nr * 1.3f,
            intArrayOf(Color.parseColor("#FCA5A5"), Color.parseColor("#DC2626"), Color.parseColor("#7F1D1D")),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(face.noseX, face.noseY, nr, fillPaint)
        fillPaint.shader = null
    }

    private fun drawPuppy(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val earW = face.width * 0.34f
        val earH = face.height * 0.56f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.06f)
        canvas.rotate(tiltDeg)
        fillPaint.shader = null
        fillPaint.color = Color.parseColor("#92400E")
        // Left floppy ear
        canvas.save()
        canvas.translate(-face.width * 0.42f, 0f)
        canvas.rotate(24f)
        canvas.drawOval(RectF(-earW * 0.5f, 0f, earW * 0.5f, earH), fillPaint)
        canvas.restore()
        // Right floppy ear
        canvas.save()
        canvas.translate(face.width * 0.42f, 0f)
        canvas.rotate(-24f)
        canvas.drawOval(RectF(-earW * 0.5f, 0f, earW * 0.5f, earH), fillPaint)
        canvas.restore()
        canvas.restore()

        // Cute wet dog nose
        val nw = face.width * 0.24f
        val nh = face.height * 0.13f
        canvas.save()
        canvas.translate(face.noseX, face.noseY)
        canvas.rotate(tiltDeg)
        fillPaint.color = Color.parseColor("#3E2723")
        canvas.drawOval(RectF(-nw * 0.5f, -nh * 0.5f, nw * 0.5f, nh * 0.5f), fillPaint)
        fillPaint.color = Color.argb(170, 255, 255, 255)
        canvas.drawOval(RectF(-nw * 0.26f, -nh * 0.30f, nw * 0.10f, -nh * 0.05f), fillPaint)
        canvas.restore()

        // Pink playful puppy tongue below mouth
        val tw = face.mouthWidth * 0.48f
        val th = face.height * 0.20f
        canvas.save()
        canvas.translate(face.mouthX, face.mouthY + th * 0.18f)
        canvas.rotate(tiltDeg)
        fillPaint.color = Color.parseColor("#FB7185")
        canvas.drawRoundRect(RectF(-tw * 0.5f, 0f, tw * 0.5f, th), tw * 0.5f, tw * 0.5f, fillPaint)
        strokePaint.color = Color.parseColor("#E11D48")
        strokePaint.strokeWidth = (tw * 0.08f).coerceAtLeast(2f)
        canvas.drawLine(0f, th * 0.08f, 0f, th * 0.72f, strokePaint)
        canvas.restore()
    }

    private fun drawBunny(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val earW = face.width * 0.26f
        val earH = face.height * 0.88f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.06f)
        canvas.rotate(tiltDeg)
        listOf(-1f to -14f, 1f to 14f).forEach { (dir, angle) ->
            canvas.save()
            canvas.translate(dir * face.width * 0.26f, 0f)
            canvas.rotate(angle)
            fillPaint.color = Color.parseColor("#FFFFFF")
            canvas.drawOval(RectF(-earW * 0.5f, -earH, earW * 0.5f, earH * 0.08f), fillPaint)
            fillPaint.color = Color.parseColor("#F9A8D4")
            canvas.drawOval(RectF(-earW * 0.28f, -earH * 0.86f, earW * 0.28f, -earH * 0.02f), fillPaint)
            canvas.restore()
        }
        canvas.restore()

        drawCuteNoseAndWhiskers(canvas, face, tiltDeg, Color.parseColor("#F472B6"))
    }

    private fun drawCat(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val earW = face.width * 0.34f
        val earH = face.height * 0.42f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.12f)
        canvas.rotate(tiltDeg)
        listOf(-1f, 1f).forEach { dir ->
            val outer = Path().apply {
                moveTo(dir * face.width * 0.14f, 0f)
                lineTo(dir * (face.width * 0.36f + earW * 0.25f), -earH)
                lineTo(dir * (face.width * 0.48f), earH * 0.18f)
                close()
            }
            fillPaint.color = Color.parseColor("#1F2937")
            canvas.drawPath(outer, fillPaint)
            val inner = Path().apply {
                moveTo(dir * face.width * 0.20f, 0f)
                lineTo(dir * (face.width * 0.35f + earW * 0.14f), -earH * 0.68f)
                lineTo(dir * (face.width * 0.42f), earH * 0.06f)
                close()
            }
            fillPaint.color = Color.parseColor("#F9A8D4")
            canvas.drawPath(inner, fillPaint)
        }
        canvas.restore()

        drawCuteNoseAndWhiskers(canvas, face, tiltDeg, Color.parseColor("#EC4899"))
    }

    private fun drawCuteNoseAndWhiskers(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float, noseColor: Int) {
        val nw = face.width * 0.14f
        canvas.save()
        canvas.translate(face.noseX, face.noseY)
        canvas.rotate(tiltDeg)
        val nose = Path().apply {
            moveTo(-nw * 0.5f, -nw * 0.28f)
            lineTo(nw * 0.5f, -nw * 0.28f)
            lineTo(0f, nw * 0.34f)
            close()
        }
        fillPaint.color = noseColor
        canvas.drawPath(nose, fillPaint)

        // Whiskers
        strokePaint.color = Color.argb(215, 255, 255, 255)
        strokePaint.strokeWidth = (face.width * 0.012f).coerceAtLeast(2f)
        listOf(-1f, 1f).forEach { dir ->
            canvas.drawLine(dir * nw * 0.9f, -nw * 0.1f, dir * face.width * 0.42f, -nw * 0.55f, strokePaint)
            canvas.drawLine(dir * nw * 0.9f, nw * 0.08f, dir * face.width * 0.44f, nw * 0.08f, strokePaint)
            canvas.drawLine(dir * nw * 0.9f, nw * 0.24f, dir * face.width * 0.40f, nw * 0.65f, strokePaint)
        }
        canvas.restore()
    }

    private fun drawDevilHorns(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val (ax, ay) = headAnchor(face)
        val hw = face.width * 0.22f
        val hh = face.height * 0.48f

        canvas.save()
        canvas.translate(ax, ay + face.height * 0.12f)
        canvas.rotate(tiltDeg)
        listOf(-1f, 1f).forEach { dir ->
            val horn = Path().apply {
                moveTo(dir * face.width * 0.18f, 0f)
                quadTo(dir * (face.width * 0.44f + hw * 0.3f), -hh * 0.45f, dir * face.width * 0.34f, -hh)
                quadTo(dir * face.width * 0.26f, -hh * 0.42f, dir * face.width * 0.34f, 0f)
                close()
            }
            fillPaint.shader = LinearGradient(
                0f, -hh, 0f, 0f,
                intArrayOf(Color.parseColor("#EF4444"), Color.parseColor("#991B1B")),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawPath(horn, fillPaint)
            fillPaint.shader = null
        }
        canvas.restore()
    }

    private fun drawHeartEyes(canvas: Canvas, face: PixelFaceGeometry, tiltDeg: Float) {
        val heartSize = face.eyeDistance * 0.68f
        drawHeart(canvas, face.leftEyeX, face.leftEyeY, heartSize, tiltDeg, Color.parseColor("#FF2D55"))
        drawHeart(canvas, face.rightEyeX, face.rightEyeY, heartSize, tiltDeg, Color.parseColor("#FF2D55"))
        fillPaint.color = Color.argb(90, 255, 77, 109)
        val blushR = face.width * 0.11f
        canvas.drawCircle(face.leftEyeX - face.width * 0.08f, face.noseY + face.height * 0.02f, blushR, fillPaint)
        canvas.drawCircle(face.rightEyeX + face.width * 0.08f, face.noseY + face.height * 0.02f, blushR, fillPaint)
    }

    private fun drawHeart(canvas: Canvas, cx: Float, cy: Float, size: Float, tiltDeg: Float, color: Int) {
        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(tiltDeg)
        val s = size * 0.5f
        val p = Path().apply {
            moveTo(0f, s * 0.85f)
            cubicTo(-s * 1.15f, s * 0.15f, -s * 1.05f, -s * 0.90f, 0f, -s * 0.25f)
            cubicTo(s * 1.05f, -s * 0.90f, s * 1.15f, s * 0.15f, 0f, s * 0.85f)
            close()
        }
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawPath(p, fillPaint)
        fillPaint.color = Color.argb(140, 255, 255, 255)
        canvas.drawCircle(-s * 0.35f, -s * 0.35f, s * 0.18f, fillPaint)
        canvas.restore()
    }

    private fun drawStar(canvas: Canvas, cx: Float, cy: Float, outerR: Float, color: Int) {
        val innerR = outerR * 0.45f
        val path = Path()
        for (i in 0 until 10) {
            val angle = Math.toRadians((i * 36 - 90).toDouble())
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * kotlin.math.cos(angle)).toFloat()
            val y = cy + (r * kotlin.math.sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        fillPaint.shader = null
        fillPaint.color = color
        canvas.drawPath(path, fillPaint)
    }

    /** Computes a safe eye distance fallback if either eye landmark is missing. */
    fun safeEyeDistance(leftX: Float, leftY: Float, rightX: Float, rightY: Float, faceW: Float): Float {
        val d = hypot(rightX - leftX, rightY - leftY)
        return min(faceW * 0.72f, d.coerceAtLeast(faceW * 0.25f))
    }
}
