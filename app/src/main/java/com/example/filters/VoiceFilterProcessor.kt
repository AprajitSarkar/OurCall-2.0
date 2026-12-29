package com.example.filters

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Low-latency, zero-allocation real-time voice changer DSP engine.
 *
 * Audio quality architecture:
 * - 4-point Catmull-Rom cubic Hermite interpolation inside the granular pitch shifter
 *   (kills high-frequency aliasing & gritty artifacts on Helium, Chipmunk, Deep, Monster, Autotune).
 * - Equal-power cosine/sine crossfade windowing (gainA^2 + gainB^2 == 1.0) so loudness stays
 *   flat across every window boundary (eliminates the -3 dB midpoint tremolo / robotic flutter).
 * - YIN-style Cumulative Mean Normalized Difference (CMND) pitch detection with parabolic
 *   sub-sample lag interpolation for smooth, musical Autotune pitch snapping.
 * - Per-effect DC blocker + clean biquad tone shaping + soft transparent limiter.
 *
 * Works identically on:
 * - Live WebRTC call microphone frames via `ExternalAudioProcessingFactory`
 *   (handles `stream-webrtc-android`'s `numBands * 160` contiguous `Float32` `[-32768f, 32767f]`
 *    QMF sub-bands AND `Int16` PCM safely)
 * - In-app `FilteredMp4Recorder` microphone PCM16 chunks before AAC encoding
 * - In-app `VoiceFilterPreviewer` live playback preview (16 kHz = exact match to WebRTC Band 0)
 */
class VoiceFilterProcessor(initialSampleRate: Int = 48_000) {

    enum class DetectedWebRtcFormat {
        UNKNOWN,
        FLOAT32_INT16_SCALE,
        INT16
    }

    @Volatile
    var activeFilter: VoiceFilterId = VoiceFilterId.NONE
        set(value) {
            if (field != value) {
                field = value
                pendingReset = true
            }
        }

    @Volatile
    private var pendingReset = false

    @Volatile
    var lastOutputLevel: Float = 0f
        private set

    @Volatile
    var detectedFormat: DetectedWebRtcFormat = DetectedWebRtcFormat.UNKNOWN
        private set

    @Volatile
    var processedFrameCount: Long = 0L
        private set

    private val dspLock = Any()
    private var sampleRate: Int = initialSampleRate.coerceIn(8_000, 48_000)
    private var activeBandSampleRate: Int = sampleRate
    private var loggedFirstFrame = false
    private var lastLoggedFilter: VoiceFilterId? = null
    private var silentOutStreak = 0

    // Circular buffer for granular pitch shifting (~170 ms at 48 kHz, ~512 ms at 16 kHz)
    private val pitchBufSize = 8192
    private val pitchBufMask = pitchBufSize - 1
    private val pitchBuf = FloatArray(pitchBufSize)
    private var pitchWritePos = 0
    private var phaseA = 0f

    // Autotune analysis buffer & YIN CMND scratch (zero GC on audio threads)
    private val analysisSize = 1024
    private val analysisBuf = FloatArray(analysisSize)
    private val yinDiff = FloatArray(320)
    private var analysisWritePos = 0
    private var analysisHopCounter = 0
    private var currentAutotuneRatio = 1.0f
    private var targetAutotuneRatio = 1.0f
    private var autotuneConfidence = 0f

    // Echo / Cave / Chorus / Phaser delay buffer (~680 ms at 48 kHz, ~2 s at 16 kHz)
    private val delayBufSize = 32768
    private val delayBufMask = delayBufSize - 1
    private val delayBuf = FloatArray(delayBufSize)
    private var delayWritePos = 0

    // Modulation LFO phases (radians)
    private var modPhase = 0.0
    private var modPhase2 = 0.0
    private var lfoPhase = 0.0

    // One-pole DC blocker state
    private var dcPrevIn = 0f
    private var dcPrevOut = 0f

    // Three biquads for clean musical tone shaping / resonant vocoding
    private val bq1 = BiquadFilter()
    private val bq2 = BiquadFilter()
    private val bq3 = BiquadFilter()
    private var configuredBiquadFilter: VoiceFilterId? = null
    private var configuredBiquadRate: Int = 0

    // Reusable scratch & fail-safe backup buffers (zero GC on audio threads)
    private var scratch = FloatArray(2048)
    private var backup = FloatArray(2048)

    fun setSampleRate(newRate: Int) {
        val clamped = newRate.coerceIn(8_000, 48_000)
        synchronized(dspLock) {
            if (clamped != sampleRate) {
                sampleRate = clamped
                activeBandSampleRate = clamped
                configuredBiquadRate = 0
                resetStateLocked()
            }
        }
    }

    fun resetState() {
        synchronized(dspLock) {
            resetStateLocked()
            detectedFormat = DetectedWebRtcFormat.UNKNOWN
            loggedFirstFrame = false
            lastLoggedFilter = null
            processedFrameCount = 0L
        }
    }

    private fun resetStateLocked() {
        pitchBuf.fill(0f)
        analysisBuf.fill(0f)
        yinDiff.fill(0f)
        delayBuf.fill(0f)
        pitchWritePos = 0
        analysisWritePos = 0
        analysisHopCounter = 0
        delayWritePos = 0
        phaseA = 0f
        modPhase = 0.0
        modPhase2 = 0.0
        lfoPhase = 0.0
        currentAutotuneRatio = 1.0f
        targetAutotuneRatio = 1.0f
        autotuneConfidence = 0f
        dcPrevIn = 0f
        dcPrevOut = 0f
        bq1.reset()
        bq2.reset()
        bq3.reset()
        silentOutStreak = 0
        pendingReset = false
    }

    /**
     * In-place processing for WebRTC `ExternalAudioProcessingFactory.AudioProcessing.process`.
     *
     * Key correctness guarantees:
     * 1. WebRTC `AudioBuffer` floats are on `[-32768f, 32767f]` scale (NOT `[-1f, 1f]`).
     * 2. Properly distinguishes `Float32` vs `Int16` even for single-band buffers while `numBands > 1`.
     * 3. For `stream-webrtc-android:1.3.10`'s contiguous QMF multi-band buffer (`numBands * 160` floats,
     *    e.g., 3 x 160 = 480 floats / 1920 bytes at 48 kHz while `numFrames == 480`), processes ONLY
     *    Band 0 (0–8 kHz speech @ 16 kHz) and silences spectrum-inverted upper QMF bands so no
     *    100 Hz sawtooth buzz or unshifted sibilance ever leaks through.
     * 4. Fail-safe backup only trips on NaN/Inf or sustained dead silence (12 consecutive frames / 120 ms).
     */
    fun processWebRtcBuffer(
        numBands: Int,
        numFrames: Int,
        buffer: ByteBuffer,
        onDiagnostic: ((String) -> Unit)? = null
    ) {
        val filter = activeFilter
        if (filter == VoiceFilterId.NONE) {
            lastOutputLevel = 0f
            return
        }
        if (numBands <= 0 || numFrames <= 0) return

        val byteView = buffer.duplicate().order(ByteOrder.nativeOrder())
        val totalBytes = if (byteView.remaining() > 0 && byteView.remaining() < byteView.capacity()) {
            byteView.remaining()
        } else {
            byteView.clear()
            byteView.capacity()
        }
        if (totalBytes <= 0) return

        synchronized(dspLock) {
            val baseOffset = byteView.position()
            val format = resolveWebRtcFormat(byteView, baseOffset, totalBytes, numBands, numFrames)

            val isMultiBandContiguous = when (format) {
                DetectedWebRtcFormat.FLOAT32_INT16_SCALE -> {
                    val floatCount = totalBytes / 4
                    numBands > 1 && floatCount >= numBands * 2 && floatCount % numBands == 0
                }
                DetectedWebRtcFormat.INT16 -> {
                    val shortCount = totalBytes / 2
                    numBands > 1 && shortCount >= numBands * 2 && shortCount % numBands == 0
                }
                DetectedWebRtcFormat.UNKNOWN -> false
            }

            if (format == DetectedWebRtcFormat.FLOAT32_INT16_SCALE) {
                val floatCount = totalBytes / 4
                if (floatCount <= 0) return
                ensureScratch(floatCount)
                val fb = byteView.slice().order(ByteOrder.nativeOrder()).asFloatBuffer()
                var inPeak = 0f
                for (i in 0 until floatCount) {
                    val v = fb.get(i)
                    val safe = if (v.isFinite()) v else 0f
                    backup[i] = safe
                    val norm = (safe * INV_32768).coerceIn(-2f, 2f)
                    scratch[i] = norm
                    val a = abs(norm)
                    if (a > inPeak) inPeak = a
                }

                if (isMultiBandContiguous) {
                    val framesPerBand = floatCount / numBands
                    activeBandSampleRate = if (framesPerBand in 70..170) {
                        (framesPerBand * 100).coerceIn(8_000, 16_000)
                    } else {
                        sampleRate
                    }
                    processNormalizedInPlace(filter, scratch, framesPerBand)
                    val upperGain = upperBandGainFor(filter)
                    if (upperGain == 0f) {
                        for (i in framesPerBand until floatCount) {
                            scratch[i] = 0f
                        }
                    } else {
                        for (i in framesPerBand until floatCount) {
                            scratch[i] *= upperGain
                        }
                    }
                } else {
                    activeBandSampleRate = if (numFrames in 70..170 && numBands > 1) {
                        (numFrames * 100).coerceIn(8_000, 24_000)
                    } else {
                        sampleRate
                    }
                    processNormalizedInPlace(filter, scratch, floatCount)
                }

                var outPeak = 0f
                var hasBad = false
                for (i in 0 until floatCount) {
                    val v = scratch[i]
                    if (!v.isFinite()) {
                        hasBad = true
                        break
                    }
                    val a = abs(v)
                    if (a > outPeak) outPeak = a
                }

                val looksDead = inPeak > 0.02f && outPeak < 0.00005f
                if (looksDead) silentOutStreak++ else silentOutStreak = 0

                val restoredBackup = hasBad || silentOutStreak >= 12
                if (restoredBackup) {
                    for (i in 0 until floatCount) {
                        fb.put(i, backup[i])
                    }
                    lastOutputLevel = inPeak.coerceIn(0f, 1f)
                } else {
                    for (i in 0 until floatCount) {
                        fb.put(i, (scratch[i] * 32768f).coerceIn(-32768f, 32767f))
                    }
                    lastOutputLevel = outPeak.coerceIn(0f, 1f)
                    processedFrameCount++
                }

                if ((!loggedFirstFrame || lastLoggedFilter != filter) && onDiagnostic != null) {
                    loggedFirstFrame = true
                    lastLoggedFilter = filter
                    onDiagnostic(
                        "APM filter=$filter fmt=$format bands=$numBands frames=$numFrames bytes=$totalBytes " +
                            "sr=$sampleRate bandSr=$activeBandSampleRate multiBand=$isMultiBandContiguous " +
                            "inPeak=${"%.3f".format(inPeak)} outPeak=${"%.3f".format(outPeak)} " +
                            "bad=$hasBad backup=$restoredBackup count=$processedFrameCount"
                    )
                }
            } else if (format == DetectedWebRtcFormat.INT16) {
                val shortCount = totalBytes / 2
                if (shortCount <= 0) return
                ensureScratch(shortCount)
                val sb = byteView.slice().order(ByteOrder.nativeOrder()).asShortBuffer()
                var inPeak = 0f
                for (i in 0 until shortCount) {
                    val s = sb.get(i)
                    val norm = s * INV_32768
                    backup[i] = s.toFloat()
                    scratch[i] = norm
                    val a = abs(norm)
                    if (a > inPeak) inPeak = a
                }

                if (isMultiBandContiguous) {
                    val framesPerBand = shortCount / numBands
                    activeBandSampleRate = if (framesPerBand in 70..170) {
                        (framesPerBand * 100).coerceIn(8_000, 16_000)
                    } else {
                        sampleRate
                    }
                    processNormalizedInPlace(filter, scratch, framesPerBand)
                    val upperGain = upperBandGainFor(filter)
                    if (upperGain == 0f) {
                        for (i in framesPerBand until shortCount) {
                            scratch[i] = 0f
                        }
                    } else {
                        for (i in framesPerBand until shortCount) {
                            scratch[i] *= upperGain
                        }
                    }
                } else {
                    activeBandSampleRate = sampleRate
                    processNormalizedInPlace(filter, scratch, shortCount)
                }

                var outPeak = 0f
                var hasBad = false
                for (i in 0 until shortCount) {
                    val v = scratch[i]
                    if (!v.isFinite()) {
                        hasBad = true
                        break
                    }
                    val a = abs(v)
                    if (a > outPeak) outPeak = a
                }

                val looksDead = inPeak > 0.02f && outPeak < 0.00005f
                if (looksDead) silentOutStreak++ else silentOutStreak = 0

                val restoredBackup = hasBad || silentOutStreak >= 12
                if (restoredBackup) {
                    for (i in 0 until shortCount) {
                        sb.put(i, backup[i].toInt().coerceIn(-32768, 32767).toShort())
                    }
                    lastOutputLevel = inPeak.coerceIn(0f, 1f)
                } else {
                    for (i in 0 until shortCount) {
                        sb.put(i, (scratch[i] * 32767f).coerceIn(-32768f, 32767f).toInt().toShort())
                    }
                    lastOutputLevel = outPeak.coerceIn(0f, 1f)
                    processedFrameCount++
                }

                if ((!loggedFirstFrame || lastLoggedFilter != filter) && onDiagnostic != null) {
                    loggedFirstFrame = true
                    lastLoggedFilter = filter
                    onDiagnostic(
                        "APM filter=$filter fmt=$format bands=$numBands frames=$numFrames bytes=$totalBytes " +
                            "sr=$sampleRate bandSr=$activeBandSampleRate multiBand=$isMultiBandContiguous " +
                            "inPeak=${"%.3f".format(inPeak)} outPeak=${"%.3f".format(outPeak)} " +
                            "bad=$hasBad backup=$restoredBackup count=$processedFrameCount"
                    )
                }
            }
        }
    }

    private fun resolveWebRtcFormat(
        byteView: ByteBuffer,
        offset: Int,
        totalBytes: Int,
        numBands: Int,
        numFrames: Int
    ): DetectedWebRtcFormat {
        val existing = detectedFormat
        if (existing != DetectedWebRtcFormat.UNKNOWN) return existing

        val expectedFloatAll = numBands * numFrames * 4
        val expectedFloatSplit = numBands * 160 * 4
        val expectedFloatOne = numFrames * 4
        val expectedShortAll = numBands * numFrames * 2
        val expectedShortSplit = numBands * 160 * 2
        val expectedShortOne = numFrames * 2

        val isAmbiguousSize =
            (totalBytes == expectedFloatSplit && totalBytes == expectedShortAll) ||
                (totalBytes == expectedFloatOne && totalBytes == expectedShortAll) ||
                (totalBytes == expectedShortOne && totalBytes == expectedFloatOne)
        val isUnambiguousFloat =
            (totalBytes == expectedFloatSplit && totalBytes != expectedShortAll) ||
                (totalBytes == expectedFloatAll && totalBytes != expectedShortAll) ||
                (totalBytes == expectedFloatOne && totalBytes != expectedShortAll && totalBytes != expectedShortSplit)
        val isUnambiguousShort =
            (totalBytes == expectedShortOne && totalBytes != expectedFloatOne && totalBytes != expectedFloatSplit)

        val chosen = when {
            isUnambiguousFloat -> DetectedWebRtcFormat.FLOAT32_INT16_SCALE
            isUnambiguousShort -> DetectedWebRtcFormat.INT16
            totalBytes % 4 == 0 && looksLikeWebRtcFloat32(byteView, offset, totalBytes) -> {
                DetectedWebRtcFormat.FLOAT32_INT16_SCALE
            }
            totalBytes % 2 == 0 -> DetectedWebRtcFormat.INT16
            else -> DetectedWebRtcFormat.UNKNOWN
        }

        if (chosen != DetectedWebRtcFormat.UNKNOWN &&
            (isUnambiguousFloat || isUnambiguousShort || (!isAmbiguousSize && hasSignalBytes(byteView, offset, totalBytes)))
        ) {
            detectedFormat = chosen
        }
        return chosen
    }

    private fun hasSignalBytes(byteView: ByteBuffer, offset: Int, totalBytes: Int): Boolean {
        val end = (offset + totalBytes).coerceAtMost(byteView.capacity())
        var idx = offset
        while (idx < end) {
            if (byteView.get(idx).toInt() != 0) return true
            idx++
        }
        return false
    }

    private fun looksLikeWebRtcFloat32(byteView: ByteBuffer, offset: Int, totalBytes: Int): Boolean {
        val count = totalBytes / 4
        if (count <= 0) return false
        val fb = byteView.duplicate().apply {
            position(offset)
            limit((offset + totalBytes).coerceAtMost(capacity()))
        }.slice().order(ByteOrder.nativeOrder()).asFloatBuffer()

        var nonZero = 0
        var plausible = 0
        for (i in 0 until count) {
            val v = fb.get(i)
            if (!v.isFinite()) return false
            val a = abs(v)
            if (a > 131_072f) return false
            if (a > 0f) {
                nonZero++
                if (a >= 1e-6f) plausible++
            }
        }
        return nonZero == 0 || plausible * 2 >= nonZero
    }

    private fun upperBandGainFor(filter: VoiceFilterId): Float = when (filter) {
        // Keep a touch of natural air only on non-pitch-shifted cave echo; silence upper QMF bands
        // on all pitch/modulation filters so unshifted / spectrum-inverted 8-24 kHz content never leaks.
        VoiceFilterId.ECHO_CAVE -> 0.22f
        VoiceFilterId.NONE -> 1.0f
        else -> 0.0f
    }

    /**
     * In-place processing for little-endian 16-bit mono PCM byte arrays (used by `FilteredMp4Recorder`).
     */
    fun processPcm16BytesInPlace(bytes: ByteArray, lengthBytes: Int, sampleRateHz: Int = sampleRate) {
        val filter = activeFilter
        if (filter == VoiceFilterId.NONE) {
            lastOutputLevel = 0f
            return
        }
        val count = (lengthBytes and 1.inv()) / 2
        if (count <= 0) return

        synchronized(dspLock) {
            sampleRate = sampleRateHz.coerceIn(8_000, 48_000)
            activeBandSampleRate = sampleRate
            ensureScratch(count)
            var off = 0
            for (i in 0 until count) {
                val lo = bytes[off++].toInt() and 0xFF
                val hi = bytes[off++].toInt()
                val s = ((hi shl 8) or lo).toShort()
                scratch[i] = s * INV_32768
            }
            processNormalizedInPlace(filter, scratch, count)
            var peak = 0f
            off = 0
            for (i in 0 until count) {
                val v = scratch[i].let { if (it.isFinite()) it else 0f }
                val a = abs(v)
                if (a > peak) peak = a
                val out = (v * 32767f).coerceIn(-32768f, 32767f).toInt()
                bytes[off++] = (out and 0xFF).toByte()
                bytes[off++] = ((out ushr 8) and 0xFF).toByte()
            }
            lastOutputLevel = peak.coerceIn(0f, 1f)
        }
    }

    /**
     * In-place processing for `ShortArray` 16-bit mono PCM (used by `VoiceFilterPreviewer`).
     */
    fun processPcm16ShortsInPlace(samples: ShortArray, count: Int, sampleRateHz: Int = sampleRate) {
        val filter = activeFilter
        val safeCount = count.coerceIn(0, samples.size)
        if (filter == VoiceFilterId.NONE || safeCount == 0) {
            var peak = 0f
            for (i in 0 until safeCount) {
                val a = abs(samples[i].toInt()) * INV_32768
                if (a > peak) peak = a
            }
            lastOutputLevel = peak.coerceIn(0f, 1f)
            return
        }

        synchronized(dspLock) {
            sampleRate = sampleRateHz.coerceIn(8_000, 48_000)
            activeBandSampleRate = sampleRate
            ensureScratch(safeCount)
            for (i in 0 until safeCount) {
                scratch[i] = samples[i] * INV_32768
            }
            processNormalizedInPlace(filter, scratch, safeCount)
            var peak = 0f
            for (i in 0 until safeCount) {
                val v = scratch[i].let { if (it.isFinite()) it else 0f }
                val a = abs(v)
                if (a > peak) peak = a
                samples[i] = (v * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
            }
            lastOutputLevel = peak.coerceIn(0f, 1f)
        }
    }

    private fun ensureScratch(needed: Int) {
        if (scratch.size < needed) {
            scratch = FloatArray(needed)
        }
        if (backup.size < needed) {
            backup = FloatArray(needed)
        }
    }

    private fun configureFiltersIfNeeded(filter: VoiceFilterId, effectiveRate: Int) {
        if (pendingReset) {
            resetStateLocked()
        }
        if (configuredBiquadFilter == filter && configuredBiquadRate == effectiveRate) return
        configuredBiquadFilter = filter
        configuredBiquadRate = effectiveRate
        bq1.reset()
        bq2.reset()
        bq3.reset()

        val sr = effectiveRate.toFloat()
        when (filter) {
            VoiceFilterId.HELIUM -> {
                bq1.setHighPass(sr, 220f, 0.707f)
                bq2.setPeak(sr, 1600f, 1.0f, 2.5f)
                bq3.setLowPass(sr, 6200f, 0.707f)
            }
            VoiceFilterId.CHIPMUNK -> {
                bq1.setHighPass(sr, 280f, 0.707f)
                bq2.setPeak(sr, 2100f, 1.1f, 3.0f)
                bq3.setLowPass(sr, 6500f, 0.707f)
            }
            VoiceFilterId.DEEP -> {
                bq1.setLowShelf(sr, 190f, 4.8f)
                bq2.setPeak(sr, 1250f, 0.9f, -1.5f)
                bq3.setLowPass(sr, 4800f, 0.707f)
            }
            VoiceFilterId.MONSTER -> {
                bq1.setLowShelf(sr, 160f, 6.2f)
                bq2.setPeak(sr, 950f, 0.9f, 2.0f)
                bq3.setLowPass(sr, 3600f, 0.75f)
            }
            VoiceFilterId.DARTH -> {
                bq1.setHighPass(sr, 110f, 0.707f)
                bq2.setPeak(sr, 650f, 1.6f, 3.8f)
                bq3.setLowPass(sr, 2600f, 0.85f)
            }
            VoiceFilterId.ALIEN -> {
                bq1.setHighPass(sr, 180f, 0.707f)
                bq2.setPeak(sr, 1450f, 1.8f, 3.2f)
                bq3.setLowPass(sr, 5200f, 0.707f)
            }
            VoiceFilterId.AUTOTUNE, VoiceFilterId.AUTOTUNE_DARK -> {
                bq1.setHighPass(sr, 90f, 0.707f)
                bq2.setPeak(sr, 2600f, 0.9f, 2.6f)
                bq3.setLowPass(sr, 6800f, 0.707f)
            }
            VoiceFilterId.ROBOT -> {
                bq1.setHighPass(sr, 190f, 0.75f)
                bq2.setPeak(sr, 1150f, 2.0f, 3.5f)
                bq3.setLowPass(sr, 3900f, 0.85f)
            }
            VoiceFilterId.ECHO_CAVE -> {
                bq1.setHighPass(sr, 140f, 0.707f)
                bq2.setLowPass(sr, 3800f, 0.707f)
                bq3.setBypass()
            }
            VoiceFilterId.UNDERWATER -> {
                bq1.setLowPass(sr, 620f, 1.35f)
                bq2.setLowShelf(sr, 220f, 3.2f)
                bq3.setLowPass(sr, 900f, 0.707f)
            }
            VoiceFilterId.RADIO -> {
                bq1.setHighPass(sr, 460f, 0.85f)
                bq2.setPeak(sr, 1750f, 1.2f, 3.0f)
                bq3.setLowPass(sr, 2750f, 1.0f)
            }
            VoiceFilterId.TELEPHONE -> {
                bq1.setHighPass(sr, 340f, 0.75f)
                bq2.setLowPass(sr, 3100f, 0.80f)
                bq3.setBypass()
            }
            else -> {
                bq1.setBypass()
                bq2.setBypass()
                bq3.setBypass()
            }
        }
    }

    private fun processNormalizedInPlace(filter: VoiceFilterId, samples: FloatArray, count: Int) {
        val effRate = activeBandSampleRate.coerceIn(8_000, 48_000)
        configureFiltersIfNeeded(filter, effRate)
        val sr = effRate.toFloat()

        when (filter) {
            VoiceFilterId.NONE -> return

            VoiceFilterId.HELIUM -> {
                // Tighter 23 ms equal-power window + musical 1.46x ratio = clean funny helium, zero echo
                val win = (sr * 0.023f).toInt().coerceIn(220, 1400)
                for (i in 0 until count) {
                    val shifted = pitchShiftSample(samples[i], 1.46f, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))
                    samples[i] = softClip(dcBlock(toned) * 1.18f)
                }
            }

            VoiceFilterId.CHIPMUNK -> {
                val win = (sr * 0.020f).toInt().coerceIn(192, 1200)
                for (i in 0 until count) {
                    val shifted = pitchShiftSample(samples[i], 1.72f, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))
                    samples[i] = softClip(dcBlock(toned) * 1.22f)
                }
            }

            VoiceFilterId.DEEP -> {
                // Smooth 36 ms equal-power window + 0.78x baritone ratio = natural rich deep voice
                val win = (sr * 0.036f).toInt().coerceIn(300, 2048)
                for (i in 0 until count) {
                    val shifted = pitchShiftSample(samples[i], 0.78f, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))
                    samples[i] = softClip(dcBlock(toned) * 1.16f)
                }
            }

            VoiceFilterId.MONSTER -> {
                val win = (sr * 0.042f).toInt().coerceIn(340, 2400)
                val slapDelay = (sr * 0.026f).toInt().coerceIn(96, delayBufSize - 2)
                for (i in 0 until count) {
                    val shifted = pitchShiftSample(samples[i], 0.62f, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))
                    val doubleTap = delayBuf[(delayWritePos - slapDelay) and delayBufMask]
                    val mixed = toned * 0.90f + doubleTap * 0.22f
                    delayBuf[delayWritePos] = (toned * 0.35f).coerceIn(-1f, 1f)
                    delayWritePos = (delayWritePos + 1) and delayBufMask
                    samples[i] = softClip(dcBlock(mixed) * 1.26f)
                }
            }

            VoiceFilterId.DARTH -> {
                // Clean masked chamber voice: 0.70x pitch + controlled mid-hollow resonance + short room slap
                val win = (sr * 0.038f).toInt().coerceIn(320, 2200)
                val chamberDelay = (sr * 0.019f).toInt().coerceIn(64, delayBufSize - 2)
                for (i in 0 until count) {
                    val shifted = pitchShiftSample(samples[i], 0.70f, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))
                    val maskRes = delayBuf[(delayWritePos - chamberDelay) and delayBufMask]
                    val mixed = toned * 0.88f + maskRes * 0.22f
                    delayBuf[delayWritePos] = (toned * 0.32f).coerceIn(-1f, 1f)
                    delayWritePos = (delayWritePos + 1) and delayBufMask
                    samples[i] = softClip(dcBlock(mixed) * 1.28f)
                }
            }

            VoiceFilterId.ALIEN -> {
                // Silky sci-fi alien wobble: smooth 3.4 Hz pitch vibrato + gentle modulated chorus (no harsh buzz!)
                val win = (sr * 0.028f).toInt().coerceIn(240, 1600)
                val lfoInc = (TWO_PI * 3.4) / sr
                val baseDelay = (sr * 0.014f).toInt().coerceIn(64, delayBufSize - 512)
                val span = (sr * 0.0045f).toInt().coerceIn(16, 160)
                val shimmerInc = (TWO_PI * 24.0) / sr
                for (i in 0 until count) {
                    val lfo = sin(lfoPhase).toFloat()
                    lfoPhase += lfoInc
                    if (lfoPhase > TWO_PI) lfoPhase -= TWO_PI

                    val ratio = 1.15f + 0.11f * lfo
                    val shifted = pitchShiftSample(samples[i], ratio, win)
                    val toned = bq3.process(bq2.process(bq1.process(shifted)))

                    // Very gentle low-rate shimmer (adds otherworldly texture without obscuring speech)
                    val shimmer = sin(modPhase).toFloat()
                    modPhase += shimmerInc
                    if (modPhase > TWO_PI) modPhase -= TWO_PI

                    val tap = (baseDelay + (lfo * span).toInt()).coerceIn(8, delayBufSize - 2)
                    val chorus = delayBuf[(delayWritePos - tap) and delayBufMask]
                    delayBuf[delayWritePos] = toned
                    delayWritePos = (delayWritePos + 1) and delayBufMask

                    val wet = toned * (0.82f + 0.18f * shimmer) + chorus * 0.28f
                    samples[i] = softClip(dcBlock(wet) * 1.16f)
                }
            }

            VoiceFilterId.AUTOTUNE, VoiceFilterId.AUTOTUNE_DARK -> {
                val isMinor = filter == VoiceFilterId.AUTOTUNE_DARK
                val hopSamples = (effRate / 100).coerceAtLeast(64) // update every 10 ms for tight pitch lock
                val tunedWin = (sr * 0.025f).toInt().coerceIn(220, 1500)
                val retuneSpeed = if (isMinor) 0.0085f else 0.012f // crisp musical snap without zipper clicks

                for (i in 0 until count) {
                    val x = if (samples[i].isFinite()) samples[i] else 0f
                    analysisBuf[analysisWritePos] = x
                    analysisWritePos = (analysisWritePos + 1) % analysisSize
                    analysisHopCounter++
                    if (analysisHopCounter >= hopSamples) {
                        analysisHopCounter = 0
                        updateAutotunePitchTargetYin(isMinor, effRate)
                    }

                    // Per-sample smooth glide prevents stepped zipper noise between analysis hops
                    currentAutotuneRatio += (targetAutotuneRatio - currentAutotuneRatio) * retuneSpeed

                    val tuned = pitchShiftSample(x, currentAutotuneRatio, tunedWin)
                    val blended = tuned * 0.88f + x * 0.12f
                    val polished = bq3.process(bq2.process(bq1.process(blended)))
                    samples[i] = softClip(dcBlock(polished) * 1.15f)
                }
            }

            VoiceFilterId.ROBOT -> {
                // Clean dual-harmonic vocoder-style robot: intelligible words + unmistakable metallic tone
                val c1Inc = (TWO_PI * 105.0) / sr
                val c2Inc = (TWO_PI * 210.0) / sr
                val combDelay = (sr * 0.0075f).toInt().coerceIn(32, delayBufSize - 2)
                for (i in 0 until count) {
                    val clean = bq3.process(bq2.process(bq1.process(samples[i])))
                    val carrier = 0.65f * sin(modPhase).toFloat() + 0.35f * sin(modPhase2).toFloat()
                    modPhase += c1Inc
                    modPhase2 += c2Inc
                    if (modPhase > TWO_PI) modPhase -= TWO_PI
                    if (modPhase2 > TWO_PI) modPhase2 -= TWO_PI

                    val robotCore = clean * (0.30f + 0.70f * carrier)
                    val comb = delayBuf[(delayWritePos - combDelay) and delayBufMask]
                    val out = robotCore * 0.82f + comb * 0.30f
                    delayBuf[delayWritePos] = (robotCore * 0.48f).coerceIn(-1f, 1f)
                    delayWritePos = (delayWritePos + 1) and delayBufMask
                    samples[i] = softClip(dcBlock(out) * 1.28f)
                }
            }

            VoiceFilterId.ECHO_CAVE -> {
                val tap1 = (sr * 0.175f).toInt().coerceIn(256, delayBufSize - 2)
                val tap2 = (sr * 0.34f).toInt().coerceIn(512, delayBufSize - 2)
                for (i in 0 until count) {
                    val dry = samples[i]
                    val e1 = delayBuf[(delayWritePos - tap1) and delayBufMask]
                    val e2 = delayBuf[(delayWritePos - tap2) and delayBufMask]
                    val wet = bq2.process(bq1.process(e1 * 0.56f + e2 * 0.36f))
                    delayBuf[delayWritePos] = (dry * 0.68f + wet * 0.46f).coerceIn(-1f, 1f)
                    delayWritePos = (delayWritePos + 1) and delayBufMask
                    samples[i] = softClip(dcBlock(dry * 0.86f + wet * 0.64f))
                }
            }

            VoiceFilterId.UNDERWATER -> {
                val bubbleInc = (TWO_PI * 2.8) / sr
                val wobDelayBase = (sr * 0.013f).toInt().coerceIn(64, delayBufSize - 512)
                val wobSpan = (sr * 0.004f).toInt().coerceIn(16, 160)
                for (i in 0 until count) {
                    val x = bq3.process(bq2.process(bq1.process(samples[i])))
                    val lfo = sin(lfoPhase).toFloat()
                    lfoPhase += bubbleInc
                    if (lfoPhase > TWO_PI) lfoPhase -= TWO_PI
                    val tap = (wobDelayBase + (lfo * wobSpan).toInt()).coerceIn(8, delayBufSize - 2)
                    delayBuf[delayWritePos] = x
                    val wet = delayBuf[(delayWritePos - tap) and delayBufMask]
                    delayWritePos = (delayWritePos + 1) and delayBufMask
                    samples[i] = softClip(dcBlock((x * 0.55f + wet * 0.55f) * (0.86f + 0.14f * lfo) * 1.24f))
                }
            }

            VoiceFilterId.RADIO -> {
                for (i in 0 until count) {
                    val bp = bq3.process(bq2.process(bq1.process(samples[i])))
                    val warmDrive = tanh((bp * 2.2f).toDouble()).toFloat()
                    samples[i] = (warmDrive * 0.88f).coerceIn(-1f, 1f)
                }
            }

            VoiceFilterId.TELEPHONE -> {
                for (i in 0 until count) {
                    val bp = bq2.process(bq1.process(samples[i]))
                    samples[i] = softClip(bp * 1.32f)
                }
            }
        }
    }

    /**
     * Granular dual-tap pitch shifter using:
     * - Equal-power sin/cos crossfade windowing (constant RMS loudness, zero tremolo!)
     * - 4-point Catmull-Rom cubic Hermite interpolation (crisp, alias-free speech clarity)
     */
    private fun pitchShiftSample(input: Float, ratio: Float, windowSamples: Int): Float {
        val safeIn = if (input.isFinite()) input else 0f
        pitchBuf[pitchWritePos] = safeIn
        val clampedRatio = ratio.coerceIn(0.48f, 2.25f)

        val phaseB = if (phaseA >= 0.5f) phaseA - 0.5f else phaseA + 0.5f
        val delayA = 2f + phaseA * windowSamples
        val delayB = 2f + phaseB * windowSamples

        val sA = readCubicDelayed(delayA)
        val sB = readCubicDelayed(delayB)

        // Equal-power window: sin(pi * phaseA)^2 + sin(pi * (phaseA + 0.5))^2 == sin^2 + cos^2 == 1.0 identically
        val angle = PI_F * phaseA
        val gainA = sin(angle)
        val gainB = abs(cos(angle))

        phaseA += (1.0f - clampedRatio) / windowSamples.toFloat()
        if (phaseA >= 1.0f) phaseA -= 1.0f
        else if (phaseA < 0.0f) phaseA += 1.0f

        pitchWritePos = (pitchWritePos + 1) and pitchBufMask
        return sA * gainA + sB * gainB
    }

    /**
     * 4-point Catmull-Rom cubic Hermite interpolation in circular delay buffer.
     */
    private fun readCubicDelayed(delaySamples: Float): Float {
        val d = delaySamples.coerceIn(2f, (pitchBufSize - 5).toFloat())
        val intPart = d.toInt()
        val t = d - intPart

        val ym1 = pitchBuf[(pitchWritePos - intPart + 1) and pitchBufMask]
        val y0 = pitchBuf[(pitchWritePos - intPart) and pitchBufMask]
        val y1 = pitchBuf[(pitchWritePos - intPart - 1) and pitchBufMask]
        val y2 = pitchBuf[(pitchWritePos - intPart - 2) and pitchBufMask]

        val c0 = y0
        val c1 = 0.5f * (y1 - ym1)
        val c2 = ym1 - 2.5f * y0 + 2.0f * y1 - 0.5f * y2
        val c3 = 0.5f * (y2 - ym1) + 1.5f * (y0 - y1)
        return ((c3 * t + c2) * t + c1) * t + c0
    }

    private fun dcBlock(x: Float): Float {
        val safeX = if (x.isFinite()) x else 0f
        val y = safeX - dcPrevIn + 0.992f * dcPrevOut
        dcPrevIn = safeX
        dcPrevOut = if (y.isFinite()) y else 0f
        return dcPrevOut
    }

    /**
     * YIN-style Cumulative Mean Normalized Difference (CMND) pitch detector with parabolic
     * lag refinement — eliminates octave-jumping and warbling in Autotune.
     */
    private fun updateAutotunePitchTargetYin(isMinor: Boolean, effRate: Int) {
        val n = 512
        var energy = 0f
        val start = (analysisWritePos - n + analysisSize) % analysisSize
        for (i in 0 until n) {
            val v = analysisBuf[(start + i) % analysisSize]
            energy += v * v
        }
        val rms = sqrt((energy / n).toDouble()).toFloat()
        if (rms < 0.015f) {
            // Gently relax toward neutral during pauses/breaths
            val rest = if (isMinor) 0.92f else 1.0f
            targetAutotuneRatio += (rest - targetAutotuneRatio) * 0.2f
            autotuneConfidence *= 0.8f
            return
        }

        val minLag = (effRate / 520).coerceAtLeast(16)
        val maxLag = (effRate / 82).coerceAtMost(yinDiff.size - 2).coerceAtMost(n / 2 - 2)
        if (minLag >= maxLag) return

        val windowLen = n / 2
        yinDiff[0] = 1f
        var runningSum = 0f
        for (tau in 1..maxLag) {
            var sum = 0f
            val step = if (effRate > 32_000) 2 else 1
            var i = 0
            while (i < windowLen) {
                val a = analysisBuf[(start + i) % analysisSize]
                val b = analysisBuf[(start + i + tau) % analysisSize]
                val delta = a - b
                sum += delta * delta
                i += step
            }
            runningSum += sum
            yinDiff[tau] = if (runningSum > 1e-8f) (sum * tau) / runningSum else 1f
        }

        // First local minimum below threshold (prevents octave errors!)
        val threshold = 0.22f
        var bestTau = -1
        var tau = minLag
        while (tau <= maxLag - 1) {
            if (yinDiff[tau] < threshold) {
                while (tau + 1 <= maxLag - 1 && yinDiff[tau + 1] < yinDiff[tau]) {
                    tau++
                }
                bestTau = tau
                break
            }
            tau++
        }
        if (bestTau == -1) {
            var minVal = Float.MAX_VALUE
            for (k in minLag..maxLag) {
                if (yinDiff[k] < minVal) {
                    minVal = yinDiff[k]
                    bestTau = k
                }
            }
            if (minVal > 0.42f || bestTau <= minLag || bestTau >= maxLag) {
                autotuneConfidence *= 0.85f
                return
            }
        }

        // Parabolic sub-sample refinement for crystal-accurate pitch estimation
        val refinedTau = if (bestTau in (minLag + 1) until maxLag) {
            val s0 = yinDiff[bestTau - 1]
            val s1 = yinDiff[bestTau]
            val s2 = yinDiff[bestTau + 1]
            val denom = 2f * (2f * s1 - s2 - s0)
            if (abs(denom) > 1e-6f) (bestTau + ((s0 - s2) / denom).coerceIn(-0.5f, 0.5f)) else bestTau.toFloat()
        } else {
            bestTau.toFloat()
        }

        val detectedHz = effRate.toFloat() / refinedTau
        if (detectedHz < 78f || detectedHz > 620f) return

        val midiFloat = 69.0 + 12.0 * (ln(detectedHz / 440.0) / LN_2)
        val scale = if (isMinor) C_MINOR_PITCH_CLASSES else C_MAJOR_PITCH_CLASSES
        val nearestMidi = snapToScale(midiFloat, scale)
        // Trap Tune drops a subtle moody -2 semitones only when voiced confidently
        val semitoneShift = ((nearestMidi - midiFloat) + if (isMinor) -2.0 else 0.0).coerceIn(-6.0, 6.0)
        val rawRatio = 2.0.pow(semitoneShift / 12.0).toFloat().coerceIn(0.72f, 1.42f)

        targetAutotuneRatio = rawRatio
        autotuneConfidence = (1f - yinDiff[bestTau]).coerceIn(0f, 1f)
    }

    private fun snapToScale(midiFloat: Double, allowedPitchClasses: IntArray): Double {
        val baseOctave = kotlin.math.floor(midiFloat / 12.0).toInt()
        var bestNote = kotlin.math.round(midiFloat)
        var bestDist = Double.MAX_VALUE
        for (oct in (baseOctave - 1)..(baseOctave + 1)) {
            for (pc in allowedPitchClasses) {
                val candidate = (oct * 12 + pc).toDouble()
                val dist = abs(candidate - midiFloat)
                if (dist < bestDist) {
                    bestDist = dist
                    bestNote = candidate
                }
            }
        }
        return bestNote
    }

    private fun softClip(x: Float): Float {
        if (!x.isFinite()) return 0f
        return when {
            x > 1.35f -> 0.96f
            x < -1.35f -> -0.96f
            abs(x) < 0.85f -> x
            else -> tanh(x.toDouble()).toFloat()
        }
    }

    private class BiquadFilter {
        private var b0 = 1f
        private var b1 = 0f
        private var b2 = 0f
        private var a1 = 0f
        private var a2 = 0f
        private var z1 = 0f
        private var z2 = 0f
        private var bypassed = true

        fun reset() {
            z1 = 0f
            z2 = 0f
        }

        fun setBypass() {
            bypassed = true
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            reset()
        }

        fun setLowPass(sr: Float, freq: Float, q: Float) {
            bypassed = false
            val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 - cosW) / 2.0) / a0).toFloat()
            b1 = ((1.0 - cosW) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setHighPass(sr: Float, freq: Float, q: Float) {
            bypassed = false
            val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha
            b0 = (((1.0 + cosW) / 2.0) / a0).toFloat()
            b1 = (-(1.0 + cosW) / a0).toFloat()
            b2 = b0
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha) / a0).toFloat()
        }

        fun setPeak(sr: Float, freq: Float, q: Float, gainDb: Float) {
            bypassed = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
            val cosW = cos(w0)
            val alpha = sin(w0) / (2.0 * q)
            val a0 = 1.0 + alpha / a
            b0 = ((1.0 + alpha * a) / a0).toFloat()
            b1 = ((-2.0 * cosW) / a0).toFloat()
            b2 = ((1.0 - alpha * a) / a0).toFloat()
            a1 = ((-2.0 * cosW) / a0).toFloat()
            a2 = ((1.0 - alpha / a) / a0).toFloat()
        }

        fun setLowShelf(sr: Float, freq: Float, gainDb: Float) {
            bypassed = false
            val a = 10.0.pow(gainDb / 40.0)
            val w0 = 2.0 * PI * (freq / sr).coerceIn(0.001f, 0.45f)
            val cosW = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
            b0 = ((a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)) / a0).toFloat()
            b1 = ((2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)) / a0).toFloat()
            b2 = ((a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)) / a0).toFloat()
            a1 = ((-2.0 * ((a - 1.0) + (a + 1.0) * cosW)) / a0).toFloat()
            a2 = (((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha) / a0).toFloat()
        }

        fun process(input: Float): Float {
            if (bypassed) return input
            val safeIn = if (input.isFinite()) input else 0f
            val out = b0 * safeIn + z1
            z1 = b1 * safeIn - a1 * out + z2
            z2 = b2 * safeIn - a2 * out
            return if (out.isFinite()) out else 0f
        }
    }

    private companion object {
        const val TWO_PI = 2.0 * PI
        const val PI_F = PI.toFloat()
        const val INV_32768 = 1f / 32768f
        val LN_2 = ln(2.0)
        val C_MAJOR_PITCH_CLASSES = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        val C_MINOR_PITCH_CLASSES = intArrayOf(0, 2, 3, 5, 7, 8, 10)
    }
}
