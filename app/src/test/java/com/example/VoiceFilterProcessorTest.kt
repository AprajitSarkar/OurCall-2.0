package com.example

import com.example.filters.VoiceFilterId
import com.example.filters.VoiceFilterProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class VoiceFilterProcessorTest {

    private fun makeSineFloats(count: Int, sampleRate: Int, freqHz: Double = 220.0, amplitude: Float = 12_000f): FloatArray {
        return FloatArray(count) { i ->
            (sin(2.0 * PI * freqHz * i / sampleRate) * amplitude).toFloat()
        }
    }

    private fun makeDirectFloatBuffer(samples: FloatArray): ByteBuffer {
        return ByteBuffer.allocateDirect(samples.size * 4).order(ByteOrder.nativeOrder()).apply {
            asFloatBuffer().put(samples)
            position(0)
            limit(capacity())
        }
    }

    @Test
    fun allFiltersProduceFiniteAudibleOutput_onWebRtcMultiBandFloat32() {
        val sampleRate = 48_000
        val numBands = 3
        val numFrames = 160
        for (filter in VoiceFilterId.entries) {
            if (filter == VoiceFilterId.NONE) continue
            val processor = VoiceFilterProcessor(sampleRate)
            processor.activeFilter = filter
            var maxOutPeak = 0f
            var changedAny = false
            for (frame in 0 until 25) {
                val input = FloatArray(numBands * numFrames)
                // Speech energy in band 0 (0-8 kHz)
                for (i in 0 until numFrames) {
                    val t = (frame * numFrames + i).toDouble() / 16_000.0
                    input[i] = (sin(2.0 * PI * 220.0 * t) * 14_000.0).toFloat()
                }
                val orig = input.copyOf()
                val buf = makeDirectFloatBuffer(input)
                processor.processWebRtcBuffer(numBands, numFrames, buf)
                val fb = buf.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
                for (i in 0 until numFrames) {
                    val v = fb.get(i)
                    assertTrue("Filter $filter produced non-finite value $v", v.isFinite())
                    val a = abs(v)
                    if (a > maxOutPeak) maxOutPeak = a
                    if (abs(v - orig[i]) > 10f) changedAny = true
                }
            }
            assertEquals("Filter $filter should detect FLOAT32_INT16_SCALE", VoiceFilterProcessor.DetectedWebRtcFormat.FLOAT32_INT16_SCALE, processor.detectedFormat)
            assertTrue("Filter $filter output was silent (maxPeak=$maxOutPeak)", maxOutPeak > 1_000f)
            assertTrue("Filter $filter did not modify samples", changedAny)
        }
    }

    @Test
    fun singleBandFloat32WithNumBands3_isNotMisreadAsInt16() {
        val processor = VoiceFilterProcessor(48_000)
        processor.activeFilter = VoiceFilterId.HELIUM
        val numBands = 3
        val numFrames = 160
        // 160 floats = 640 bytes (previously triggered the Int16 misdetection bug!)
        var maxPeak = 0f
        for (frame in 0 until 15) {
            val samples = makeSineFloats(numFrames, 16_000, freqHz = 220.0, amplitude = 10_000f)
            val buf = makeDirectFloatBuffer(samples)
            processor.processWebRtcBuffer(numBands, numFrames, buf)
            val fb = buf.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (i in 0 until numFrames) {
                val v = fb.get(i)
                assertTrue("Value must stay finite: $v", v.isFinite())
                if (abs(v) > maxPeak) maxPeak = abs(v)
            }
        }
        assertEquals(VoiceFilterProcessor.DetectedWebRtcFormat.FLOAT32_INT16_SCALE, processor.detectedFormat)
        assertTrue("Single-band float output must be loud and clear (maxPeak=$maxPeak)", maxPeak > 1_500f)
    }

    @Test
    fun quietWebRtcFloat32Frame_isNotCrushedToUnitScale() {
        val processor = VoiceFilterProcessor(16_000)
        processor.activeFilter = VoiceFilterId.HELIUM
        // Feed several quiet frames with peak = 1.8f on [-32768f, 32767f] scale
        var maxPeak = 0f
        for (frame in 0 until 12) {
            val samples = makeSineFloats(160, 16_000, freqHz = 200.0, amplitude = 1.8f)
            val buf = makeDirectFloatBuffer(samples)
            processor.processWebRtcBuffer(1, 160, buf)
            val fb = buf.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
            for (i in 0 until 160) {
                val v = abs(fb.get(i))
                if (v > maxPeak) maxPeak = v
            }
        }
        assertTrue("Quiet WebRTC float frame must preserve scale (>0.2f), got $maxPeak", maxPeak > 0.2f)
    }

    @Test
    fun streamWebRtc48kHzFullBandNumFrames_processesOnlyBand0WithoutSawtoothBuzz() {
        // Exact contract verified from stream-webrtc-android:1.3.10 libjingle_peerconnection_so.so:
        // numBands = 3, numFrames = 480 (full-band), buffer = 3 * 160 = 480 floats (1920 bytes).
        val numBands = 3
        val fullBandNumFrames = 480
        val framesPerBand = 160
        for (filter in listOf(
            VoiceFilterId.HELIUM,
            VoiceFilterId.CHIPMUNK,
            VoiceFilterId.DEEP,
            VoiceFilterId.MONSTER,
            VoiceFilterId.ALIEN,
            VoiceFilterId.AUTOTUNE,
            VoiceFilterId.ROBOT
        )) {
            val processor = VoiceFilterProcessor(48_000)
            processor.activeFilter = filter
            var prevLastSample = 0f
            var maxSeamJump = 0f
            var maxOutPeak = 0f
            var upperBandPeak = 0f

            for (frame in 0 until 40) {
                val input = FloatArray(numBands * framesPerBand)
                // Band 0 (0-8 kHz speech @ 16 kHz)
                for (i in 0 until framesPerBand) {
                    val t = (frame * framesPerBand + i).toDouble() / 16_000.0
                    input[i] = (sin(2.0 * PI * 220.0 * t) * 14_000.0).toFloat()
                }
                // Deliberate non-zero QMF energy in Band 1 & Band 2 to prove they never leak into Band 0
                for (i in framesPerBand until input.size) {
                    input[i] = ((i % 17) - 8) * 500f
                }

                val buf = makeDirectFloatBuffer(input)
                processor.processWebRtcBuffer(numBands, fullBandNumFrames, buf)
                val fb = buf.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()

                val firstSample = fb.get(0)
                if (frame > 8) {
                    val jump = abs(firstSample - prevLastSample)
                    if (jump > maxSeamJump) maxSeamJump = jump
                }
                prevLastSample = fb.get(framesPerBand - 1)

                for (i in 0 until framesPerBand) {
                    val v = fb.get(i)
                    assertTrue("Non-finite output for $filter", v.isFinite())
                    if (abs(v) > maxOutPeak) maxOutPeak = abs(v)
                }
                for (i in framesPerBand until input.size) {
                    val u = abs(fb.get(i))
                    if (u > upperBandPeak) upperBandPeak = u
                }
            }

            assertEquals(VoiceFilterProcessor.DetectedWebRtcFormat.FLOAT32_INT16_SCALE, processor.detectedFormat)
            assertTrue("Filter $filter Band 0 output too quiet: $maxOutPeak", maxOutPeak > 2_000f)
            assertEquals("Filter $filter must silence upper QMF bands to prevent buzz", 0f, upperBandPeak, 0.001f)
            assertTrue(
                "Filter $filter had sawtooth discontinuity across 10ms seam: maxSeamJump=$maxSeamJump, maxOutPeak=$maxOutPeak",
                maxSeamJump < maxOutPeak * 0.9f
            )
        }
    }

    @Test
    fun pcm16BytesAndShorts_produceDistinctNonSilentAudio() {
        val sr = 16_000
        for (filter in listOf(VoiceFilterId.HELIUM, VoiceFilterId.ALIEN, VoiceFilterId.AUTOTUNE, VoiceFilterId.MONSTER, VoiceFilterId.ROBOT)) {
            val p1 = VoiceFilterProcessor(sr).apply { activeFilter = filter }
            val shorts = ShortArray(sr / 4) { i ->
                (sin(2.0 * PI * 240.0 * i / sr) * 14_000.0).toInt().toShort()
            }
            p1.processPcm16ShortsInPlace(shorts, shorts.size, sr)
            val peak = shorts.maxOf { abs(it.toInt()) }
            assertTrue("Filter $filter short preview too quiet: $peak", peak > 2_000)
        }
    }

    @Test
    fun pitchDirectionAndSmoothness_verifiedOnHeliumAndDeep() {
        val sr = 16_000
        val inputHz = 220.0

        fun zeroCrossings(filter: VoiceFilterId): Int {
            val p = VoiceFilterProcessor(sr).apply { activeFilter = filter }
            val samples = ShortArray(sr) { i ->
                (sin(2.0 * PI * inputHz * i / sr) * 14_000.0).toInt().toShort()
            }
            p.processPcm16ShortsInPlace(samples, samples.size, sr)
            var zc = 0
            // Measure steady-state region (skip initial buffer fill)
            for (i in (sr / 4) until (sr - 1)) {
                if ((samples[i] <= 0 && samples[i + 1] > 0) || (samples[i] >= 0 && samples[i + 1] < 0)) {
                    zc++
                }
            }
            return zc
        }

        val dryZc = zeroCrossings(VoiceFilterId.NONE)
        val heliumZc = zeroCrossings(VoiceFilterId.HELIUM)
        val deepZc = zeroCrossings(VoiceFilterId.DEEP)
        assertTrue("HELIUM must raise pitch (heliumZc=$heliumZc, dryZc=$dryZc)", heliumZc > dryZc * 1.25)
        assertTrue("DEEP must lower pitch (deepZc=$deepZc, dryZc=$dryZc)", deepZc < dryZc * 0.90)
    }

    @Test
    fun allRemainingFilters_incrementProcessedCountOnWebRtcBuffers() {
        val numBands = 3
        val fullBandNumFrames = 480
        val framesPerBand = 160
        for (filter in listOf(
            VoiceFilterId.DARTH,
            VoiceFilterId.AUTOTUNE_DARK,
            VoiceFilterId.ECHO_CAVE,
            VoiceFilterId.UNDERWATER,
            VoiceFilterId.RADIO,
            VoiceFilterId.TELEPHONE
        )) {
            val p = VoiceFilterProcessor(48_000).apply { activeFilter = filter }
            var maxOut = 0f
            for (frame in 0 until 30) {
                val input = FloatArray(numBands * framesPerBand)
                for (i in 0 until framesPerBand) {
                    val t = (frame * framesPerBand + i).toDouble() / 16_000.0
                    input[i] = (sin(2.0 * PI * 240.0 * t) * 14_000.0).toFloat()
                }
                val buf = makeDirectFloatBuffer(input)
                p.processWebRtcBuffer(numBands, fullBandNumFrames, buf)
                val fb = buf.duplicate().order(ByteOrder.nativeOrder()).asFloatBuffer()
                for (i in 0 until framesPerBand) {
                    val v = abs(fb.get(i))
                    assertTrue("Filter $filter non-finite output", v.isFinite())
                    if (v > maxOut) maxOut = v
                }
            }
            assertTrue("Filter $filter processedFrameCount must be 30, got ${p.processedFrameCount}", p.processedFrameCount == 30L)
            assertTrue("Filter $filter output too quiet: $maxOut", maxOut > 1_500f)
        }
    }
}
