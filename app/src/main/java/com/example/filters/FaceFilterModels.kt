package com.example.filters

import androidx.compose.ui.graphics.Color

enum class FaceFilterCategory(val label: String) {
    ALL("All"),
    FUNNY_FACE("Funny"),
    HATS_PROPS("Hats & Props"),
    CUTE("Cute")
}

enum class FaceFilterId(
    val label: String,
    val emoji: String,
    val category: FaceFilterCategory,
    val accentColor: Color,
    val needsFaceTracking: Boolean = true
) {
    NONE("Off", "✨", FaceFilterCategory.ALL, Color(0xFF94A3B8), needsFaceTracking = false),

    // Funny face shape & distortion filters
    BIG_HEAD("Big Head", "🤯", FaceFilterCategory.FUNNY_FACE, Color(0xFFF59E0B)),
    BIG_EYES("Big Eyes", "👀", FaceFilterCategory.FUNNY_FACE, Color(0xFF38BDF8)),
    SMALL_EYES("Tiny Eyes", "🙄", FaceFilterCategory.FUNNY_FACE, Color(0xFFA78BFA)),
    ALIEN_HEAD("Alien", "👽", FaceFilterCategory.FUNNY_FACE, Color(0xFF22C55E)),
    WIDE_FACE("Chubby", "😂", FaceFilterCategory.FUNNY_FACE, Color(0xFFFB7185)),
    TINY_FACE("Tiny Face", "🤏", FaceFilterCategory.FUNNY_FACE, Color(0xFFF97316)),
    BIG_SMILE("Big Smile", "😁", FaceFilterCategory.FUNNY_FACE, Color(0xFFFACC15)),
    FISH_EYE("Fisheye", "🫧", FaceFilterCategory.FUNNY_FACE, Color(0xFF06B6D4), needsFaceTracking = false),

    // Hats, glasses & props tracked to the face
    COWBOY_HAT("Cowboy", "🤠", FaceFilterCategory.HATS_PROPS, Color(0xFFB45309)),
    PARTY_HAT("Party", "🥳", FaceFilterCategory.HATS_PROPS, Color(0xFFEC4899)),
    GOLD_CROWN("Crown", "👑", FaceFilterCategory.HATS_PROPS, Color(0xFFEAB308)),
    GRAD_CAP("Grad Hat", "🎓", FaceFilterCategory.HATS_PROPS, Color(0xFF6366F1)),
    WIZARD_HAT("Wizard", "🧙", FaceFilterCategory.HATS_PROPS, Color(0xFF8B5CF6)),
    COOL_SUNGLASSES("Shades", "😎", FaceFilterCategory.HATS_PROPS, Color(0xFF0EA5E9)),
    MUSTACHE("Stache", "🥸", FaceFilterCategory.HATS_PROPS, Color(0xFF78350F)),
    CLOWN_NOSE("Clown", "🤡", FaceFilterCategory.HATS_PROPS, Color(0xFFEF4444)),

    // Cute & playful overlays
    DOG_PUPPY("Puppy", "🐶", FaceFilterCategory.CUTE, Color(0xFFD97706)),
    BUNNY_EARS("Bunny", "🐰", FaceFilterCategory.CUTE, Color(0xFFF472B6)),
    CAT_EARS("Cat", "🐱", FaceFilterCategory.CUTE, Color(0xFFE879F9)),
    DEVIL_HORNS("Devil", "😈", FaceFilterCategory.CUTE, Color(0xFFDC2626)),
    HEART_EYES("Love", "😍", FaceFilterCategory.CUTE, Color(0xFFFF4D6D)),
    COMIC_POP("Comic", "💥", FaceFilterCategory.CUTE, Color(0xFF14B8A6), needsFaceTracking = false)
}

val ALL_FACE_FILTERS: List<FaceFilterId> = FaceFilterId.entries

/**
 * Normalized [0..1] face geometry in the upright image coordinate space so
 * cached tracking works cleanly even if preview/capture frame sizes vary.
 */
data class NormalizedFaceGeometry(
    val trackingId: Int,
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val leftEyeX: Float,
    val leftEyeY: Float,
    val rightEyeX: Float,
    val rightEyeY: Float,
    val noseX: Float,
    val noseY: Float,
    val mouthX: Float,
    val mouthY: Float,
    val mouthWidth: Float,
    val eyeDistance: Float,
    val rollDeg: Float,
    val yawDeg: Float,
    val updatedAtMs: Long
) {
    /** Converts normalized geometry to pixel coordinates for a target canvas size. */
    fun toPixelSpace(imgW: Float, imgH: Float): PixelFaceGeometry = PixelFaceGeometry(
        centerX = centerX * imgW,
        centerY = centerY * imgH,
        width = width * imgW,
        height = height * imgH,
        leftEyeX = leftEyeX * imgW,
        leftEyeY = leftEyeY * imgH,
        rightEyeX = rightEyeX * imgW,
        rightEyeY = rightEyeY * imgH,
        noseX = noseX * imgW,
        noseY = noseY * imgH,
        mouthX = mouthX * imgW,
        mouthY = mouthY * imgH,
        mouthWidth = mouthWidth * imgW,
        eyeDistance = (eyeDistance * imgW).coerceAtLeast(width * imgW * 0.28f),
        rollDeg = rollDeg,
        yawDeg = yawDeg
    )
}

data class PixelFaceGeometry(
    val centerX: Float,
    val centerY: Float,
    val width: Float,
    val height: Float,
    val leftEyeX: Float,
    val leftEyeY: Float,
    val rightEyeX: Float,
    val rightEyeY: Float,
    val noseX: Float,
    val noseY: Float,
    val mouthX: Float,
    val mouthY: Float,
    val mouthWidth: Float,
    val eyeDistance: Float,
    val rollDeg: Float,
    val yawDeg: Float
)
