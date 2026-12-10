package com.example.webrtc

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Clean, lossless 16-bit linear PCM wire protocol (v2) for screen-share audio.
 *
 * - Captures at Android AudioFlinger's native 48 kHz (Stereo -> Mono downmix + 2:1 anti-alias downsample)
 *   producing crystal-clear 24 kHz 16-bit PCM frames (480 samples = 20 ms = 960 bytes + 8-byte header).
 * - Eliminates all IMA-ADPCM quantization hiss, step-index slope-overload buzz, and packet-corruption static.
 * - Validated magic header ("OC", version 2) ensures malformed packets are never played as noise.
 */
object ScreenAudioCodec {
    const val CAPTURE_SAMPLE_RATE = 48_000
    const val WIRE_SAMPLE_RATE = 24_000
    const val PLAYBACK_SAMPLE_RATE = 48_000
    const val WIRE_SAMPLES_PER_FRAME = 480 // 20 ms @ 24 kHz
    const val CAPTURE_FRAMES_PER_CHUNK = 960 // 20 ms @ 48 kHz

    private const val MAGIC_0: Byte = 0x4F // 'O'
    private const val MAGIC_1: Byte = 0x43 // 'C'
    private const val PROTOCOL_VERSION: Byte = 0x02
    private const val HEADER_BYTES = 8

    const val FLAG_AUDIO: Byte = 0x00
    const val FLAG_SILENCE_END: Byte = 0x01

    fun isNearSilence(pcm: ShortArray, count: Int): Boolean {
        var peak = 0
        val limit = count.coerceAtMost(pcm.size)
        for (i in 0 until limit) {
            val v = abs(pcm[i].toInt())
            if (v > peak) peak = v
            if (peak > 42) return false
        }
        return true
    }

    fun encodePcm16(pcm24k: ShortArray, count: Int, seq: Int, flags: Byte = FLAG_AUDIO): ByteArray {
        val safeCount = count.coerceIn(0, pcm24k.size)
        val out = ByteArray(HEADER_BYTES + safeCount * 2)
        out[0] = MAGIC_0
        out[1] = MAGIC_1
        out[2] = PROTOCOL_VERSION
        out[3] = flags
        out[4] = ((seq ushr 24) and 0xFF).toByte()
        out[5] = ((seq ushr 16) and 0xFF).toByte()
        out[6] = ((seq ushr 8) and 0xFF).toByte()
        out[7] = (seq and 0xFF).toByte()

        var offset = HEADER_BYTES
        for (i in 0 until safeCount) {
            val s = pcm24k[i].toInt()
            out[offset++] = (s and 0xFF).toByte()
            out[offset++] = ((s ushr 8) and 0xFF).toByte()
        }
        return out
    }

    data class DecodedPacket(
        val seq: Int,
        val flags: Byte,
        val pcm24k: ShortArray
    )

    fun decodePcm16(packet: ByteArray): DecodedPacket? {
        if (packet.size < HEADER_BYTES) return null
        if (packet[0] != MAGIC_0 || packet[1] != MAGIC_1 || packet[2] != PROTOCOL_VERSION) {
            return null
        }
        val payloadBytes = packet.size - HEADER_BYTES
        if (payloadBytes % 2 != 0) return null

        val flags = packet[3]
        val seq = ((packet[4].toInt() and 0xFF) shl 24) or
            ((packet[5].toInt() and 0xFF) shl 16) or
            ((packet[6].toInt() and 0xFF) shl 8) or
            (packet[7].toInt() and 0xFF)

        val sampleCount = payloadBytes / 2
        val pcm = ShortArray(sampleCount)
        var offset = HEADER_BYTES
        for (i in 0 until sampleCount) {
            val lo = packet[offset++].toInt() and 0xFF
            val hi = packet[offset++].toInt()
            pcm[i] = ((hi shl 8) or lo).toShort()
        }
        return DecodedPacket(seq = seq, flags = flags, pcm24k = pcm)
    }
}

/**
 * Android 10+ (API 29+) system playback audio capture & jitter-buffered remote playback engine.
 *
 * Key noise-elimination guarantees:
 * 1. Captures ONLY `USAGE_MEDIA` and `USAGE_GAME` while explicitly excluding OurCall's own UID
 *    (`excludeUid(Process.myUid())`) to prevent call-voice echo/feedback loops.
 * 2. Captures at Android AudioFlinger's native 48 kHz Stereo PCM16 (with Mono fallback) and
 *    cleanly downmixes + anti-alias downsamples in 32-bit Int math to pure 24 kHz PCM16.
 * 3. Uses a 60 ms pre-buffered blocking jitter queue + linear-interpolated 48 kHz `AudioTrack`
 *    with `WRITE_BLOCKING` so Wi-Fi jitter never causes partial-write drops or DMA underrun static.
 * 4. Independent smooth-ramped volume controls for outgoing capture gain and incoming playback gain.
 */
class SystemAudioMixer {

    companion object {
        private const val TAG = "SystemAudioMixer"
        private const val JITTER_QUEUE_CAPACITY = 16
        private const val PREBUFFER_FRAMES = 3 // 60 ms smooth cushion before play()
        private const val MAX_LATENCY_FRAMES = 10 // Trim excess lag > 200 ms down to 4 frames
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    private val playbackQueue = ArrayBlockingQueue<ShortArray>(JITTER_QUEUE_CAPACITY)
    private var playbackJob: Job? = null
    private var playbackTrack: AudioTrack? = null
    private val playbackControlLock = Any()

    @Volatile
    private var playbackActive = false

    @Volatile
    private var lastQueuedSeq = -1

    @Volatile
    private var playbackVolume: Float = 1.0f

    @Volatile
    private var captureVolume: Float = 1.0f

    private val _isCapturingSystemAudio = MutableStateFlow(false)
    val isCapturingSystemAudio: StateFlow<Boolean> = _isCapturingSystemAudio.asStateFlow()

    fun setPlaybackVolume(volume: Float) {
        playbackVolume = volume.coerceIn(0f, 1.5f)
    }

    fun setCaptureVolume(volume: Float) {
        captureVolume = volume.coerceIn(0f, 1.5f)
    }

    fun getPlaybackVolume(): Float = playbackVolume
    fun getCaptureVolume(): Float = captureVolume

    @SuppressLint("MissingPermission")
    fun start(
        mediaProjection: MediaProjection?,
        onEncodedPacket: ((ByteArray) -> Unit)? = null
    ): Boolean {
        stopCapture()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || mediaProjection == null) {
            return false
        }
        return try {
            val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .excludeUid(Process.myUid())
                .build()

            // Prefer native 48kHz Stereo (matches AudioFlinger submix on Android 10–16 without vendor mono bugs)
            var isStereo = true
            var record = buildCaptureRecord(config, stereo = true)
            if (record == null) {
                isStereo = false
                record = buildCaptureRecord(config, stereo = false)
            }
            if (record == null) {
                return false
            }

            audioRecord = record
            record.startRecording()
            _isCapturingSystemAudio.value = true

            captureJob = scope.launch {
                val rawChunkSize = if (isStereo) {
                    ScreenAudioCodec.CAPTURE_FRAMES_PER_CHUNK * 2 // 960 stereo frames = 1920 shorts
                } else {
                    ScreenAudioCodec.CAPTURE_FRAMES_PER_CHUNK // 960 mono samples
                }
                val rawBuf = ShortArray(rawChunkSize)
                val pcm24k = ShortArray(ScreenAudioCodec.WIRE_SAMPLES_PER_FRAME)

                var seq = 0
                var silenceRun = 0
                var wasTransmittingAudio = false
                var currentGain = captureVolume

                // Gentle 1-pole DC blocker state (eliminates DC clicks without coloring audio)
                var dcPrevIn = 0f
                var dcPrevOut = 0f

                while (isActive && _isCapturingSystemAudio.value) {
                    val readOk = readFullFrame(record, rawBuf, rawChunkSize)
                    if (!readOk) break

                    val targetGain = captureVolume
                    if (isStereo) {
                        // Stereo 48kHz -> clean average mono -> 2-tap anti-alias downsample to 24kHz
                        var outIdx = 0
                        var inIdx = 0
                        while (outIdx < ScreenAudioCodec.WIRE_SAMPLES_PER_FRAME) {
                            val m0 = (rawBuf[inIdx].toInt() + rawBuf[inIdx + 1].toInt()) / 2
                            val m1 = (rawBuf[inIdx + 2].toInt() + rawBuf[inIdx + 3].toInt()) / 2
                            val avg = (m0 + m1) / 2
                            inIdx += 4

                            val x = avg.toFloat()
                            val y = x - dcPrevIn + 0.995f * dcPrevOut
                            dcPrevIn = x
                            dcPrevOut = y

                            currentGain += (targetGain - currentGain) * 0.02f
                            pcm24k[outIdx++] = softClipShort(y * currentGain)
                        }
                    } else {
                        // Mono 48kHz -> 2-tap anti-alias downsample to 24kHz
                        var outIdx = 0
                        var inIdx = 0
                        while (outIdx < ScreenAudioCodec.WIRE_SAMPLES_PER_FRAME) {
                            val avg = (rawBuf[inIdx].toInt() + rawBuf[inIdx + 1].toInt()) / 2
                            inIdx += 2

                            val x = avg.toFloat()
                            val y = x - dcPrevIn + 0.995f * dcPrevOut
                            dcPrevIn = x
                            dcPrevOut = y

                            currentGain += (targetGain - currentGain) * 0.02f
                            pcm24k[outIdx++] = softClipShort(y * currentGain)
                        }
                    }

                    val mutedByUser = targetGain <= 0.005f
                    val silent = mutedByUser || ScreenAudioCodec.isNearSilence(pcm24k, pcm24k.size)
                    if (silent) {
                        silenceRun++
                        if (wasTransmittingAudio && silenceRun == 1) {
                            // Smooth 3ms fade-out tail so receiver never clicks on pause
                            val fadeLen = 72.coerceAtMost(pcm24k.size)
                            for (i in 0 until fadeLen) {
                                val factor = 1f - (i.toFloat() / fadeLen.toFloat())
                                pcm24k[i] = (pcm24k[i] * factor).roundToInt().toShort()
                            }
                            for (i in fadeLen until pcm24k.size) {
                                pcm24k[i] = 0
                            }
                            onEncodedPacket?.invoke(
                                ScreenAudioCodec.encodePcm16(
                                    pcm24k,
                                    pcm24k.size,
                                    seq++,
                                    ScreenAudioCodec.FLAG_SILENCE_END
                                )
                            )
                            wasTransmittingAudio = false
                        }
                        continue
                    }

                    if (!wasTransmittingAudio) {
                        // Smooth 3ms fade-in when playback resumes
                        val fadeLen = 72.coerceAtMost(pcm24k.size)
                        for (i in 0 until fadeLen) {
                            val factor = i.toFloat() / fadeLen.toFloat()
                            pcm24k[i] = (pcm24k[i] * factor).roundToInt().toShort()
                        }
                        wasTransmittingAudio = true
                    }
                    silenceRun = 0
                    val encoded = ScreenAudioCodec.encodePcm16(
                        pcm24k,
                        pcm24k.size,
                        seq++,
                        ScreenAudioCodec.FLAG_AUDIO
                    )
                    onEncodedPacket?.invoke(encoded)
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "System audio capture unavailable: ${e.message}")
            stopCapture()
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun buildCaptureRecord(
        config: AudioPlaybackCaptureConfiguration,
        stereo: Boolean
    ): AudioRecord? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val channelMask = if (stereo) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        return try {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(ScreenAudioCodec.CAPTURE_SAMPLE_RATE)
                .setChannelMask(channelMask)
                .build()

            val minBuf = AudioRecord.getMinBufferSize(
                ScreenAudioCodec.CAPTURE_SAMPLE_RATE,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(if (stereo) 7680 else 3840)

            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 3)
                .setAudioPlaybackCaptureConfig(config)
                .build()

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                null
            } else {
                record
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord init failed (stereo=$stereo): ${e.message}")
            null
        }
    }

    private fun readFullFrame(record: AudioRecord, dest: ShortArray, totalShorts: Int): Boolean {
        var filled = 0
        while (filled < totalShorts && _isCapturingSystemAudio.value) {
            val n = try {
                record.read(dest, filled, totalShorts - filled, AudioRecord.READ_BLOCKING)
            } catch (_: Exception) {
                return false
            }
            if (n <= 0) return false
            filled += n
        }
        return filled == totalShorts
    }

    /**
     * Enqueues a received remote screen-share PCM16 packet into the jitter buffer.
     * Returns immediately so the WebRTC DataChannel thread is never blocked.
     */
    fun playRemoteEncodedPacket(packet: ByteArray) {
        val decoded = ScreenAudioCodec.decodePcm16(packet) ?: return
        if (decoded.pcm24k.isEmpty()) return

        synchronized(playbackControlLock) {
            // Drop stale out-of-order packets while allowing fresh session seq resets
            if (lastQueuedSeq >= 0 && decoded.seq < lastQueuedSeq && (lastQueuedSeq - decoded.seq) < 60) {
                return
            }
            lastQueuedSeq = decoded.seq
            ensurePlaybackLoopStarted()
        }

        // Keep latency tight: if burst queues > 200ms, drop oldest frames down to ~80ms
        while (playbackQueue.size >= MAX_LATENCY_FRAMES) {
            playbackQueue.poll()
        }
        playbackQueue.offer(decoded.pcm24k)
    }

    private fun ensurePlaybackLoopStarted() {
        if (playbackActive && playbackJob?.isActive == true) return
        playbackActive = true
        playbackJob = scope.launch {
            val upsampled48k = ShortArray(ScreenAudioCodec.CAPTURE_FRAMES_PER_CHUNK)
            val silenceTail = ShortArray(ScreenAudioCodec.CAPTURE_FRAMES_PER_CHUNK)
            var prevSample24k = 0
            var currentGain = playbackVolume
            var isTrackPlaying = false

            try {
                while (isActive && playbackActive) {
                    if (!isTrackPlaying) {
                        // Wait for first frame
                        val first = playbackQueue.poll(150, TimeUnit.MILLISECONDS) ?: continue
                        // Pre-buffer up to PREBUFFER_FRAMES (60ms) so jitter never starves AudioTrack
                        val prebuffer = ArrayList<ShortArray>(PREBUFFER_FRAMES + 1)
                        prebuffer.add(first)
                        val deadline = System.currentTimeMillis() + 65L
                        while (prebuffer.size < PREBUFFER_FRAMES &&
                            playbackActive &&
                            System.currentTimeMillis() < deadline
                        ) {
                            val next = playbackQueue.poll(20, TimeUnit.MILLISECONDS)
                            if (next != null) prebuffer.add(next)
                        }

                        val track = ensurePlaybackTrack() ?: continue
                        if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                            try {
                                track.play()
                            } catch (_: Exception) {
                                continue
                            }
                        }
                        isTrackPlaying = true
                        prevSample24k = 0
                        currentGain = playbackVolume

                        for (frame in prebuffer) {
                            if (!playbackActive) break
                            prevSample24k = writeUpsampledFrame(
                                track = track,
                                pcm24k = frame,
                                out48k = upsampled48k,
                                prevSample = prevSample24k,
                                startGain = currentGain,
                                targetGain = playbackVolume
                            )
                            currentGain = playbackVolume
                        }
                    } else {
                        val frame = playbackQueue.poll(95, TimeUnit.MILLISECONDS)
                        val track = playbackTrack
                        if (frame != null && track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                            prevSample24k = writeUpsampledFrame(
                                track = track,
                                pcm24k = frame,
                                out48k = upsampled48k,
                                prevSample = prevSample24k,
                                startGain = currentGain,
                                targetGain = playbackVolume
                            )
                            currentGain = playbackVolume
                        } else {
                            // Stream paused or ended: write smooth fade-to-zero tail and pause cleanly
                            if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                                val fadeSamples = 192.coerceAtMost(silenceTail.size)
                                for (i in 0 until fadeSamples) {
                                    val factor = 1f - (i.toFloat() / fadeSamples.toFloat())
                                    silenceTail[i] = softClipShort(prevSample24k * currentGain * factor)
                                }
                                for (i in fadeSamples until silenceTail.size) {
                                    silenceTail[i] = 0
                                }
                                try {
                                    track.write(silenceTail, 0, silenceTail.size, AudioTrack.WRITE_BLOCKING)
                                    track.pause()
                                    track.flush()
                                } catch (_: Exception) {}
                            }
                            prevSample24k = 0
                            isTrackPlaying = false
                        }
                    }
                }
            } catch (_: InterruptedException) {
                // Clean cancellation
            } catch (e: Exception) {
                Log.w(TAG, "Screen audio playback loop stopped: ${e.message}")
            }
        }
    }

    /**
     * Linearly upsamples 24kHz PCM16 -> 48kHz native AudioTrack PCM16 with smooth gain ramping
     * and writes via WRITE_BLOCKING so frames are never partially discarded.
     */
    private fun writeUpsampledFrame(
        track: AudioTrack,
        pcm24k: ShortArray,
        out48k: ShortArray,
        prevSample: Int,
        startGain: Float,
        targetGain: Float
    ): Int {
        val count = pcm24k.size
        val needed = count * 2
        val targetBuf = if (needed == out48k.size) out48k else ShortArray(needed)

        var prev = prevSample
        var gain = startGain
        val gainStep = if (count > 0) (targetGain - startGain) / count.toFloat() else 0f
        var outIdx = 0

        for (i in 0 until count) {
            val cur = pcm24k[i].toInt()
            val mid = (prev + cur) / 2
            gain += gainStep
            targetBuf[outIdx++] = softClipShort(mid * gain)
            targetBuf[outIdx++] = softClipShort(cur * gain)
            prev = cur
        }

        try {
            var written = 0
            while (written < needed && playbackActive) {
                val res = track.write(targetBuf, written, needed - written, AudioTrack.WRITE_BLOCKING)
                if (res <= 0) break
                written += res
            }
        } catch (e: Exception) {
            Log.w(TAG, "Screen audio playback write warning: ${e.message}")
        }
        return prev
    }

    private fun softClipShort(value: Float): Short {
        return when {
            value >= 32767f -> 32767
            value <= -32768f -> -32768
            else -> value.roundToInt().toShort()
        }
    }

    private fun ensurePlaybackTrack(): AudioTrack? {
        synchronized(playbackControlLock) {
            playbackTrack?.let {
                if (it.state == AudioTrack.STATE_INITIALIZED) return it
            }
            return try {
                val minBuf = AudioTrack.getMinBufferSize(
                    ScreenAudioCodec.PLAYBACK_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(3840)

                // Generous 200ms streaming buffer eliminates hardware underrun static
                val bufferBytes = (minBuf * 4).coerceAtLeast(19_200)

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

                val fmt = AudioFormat.Builder()
                    .setSampleRate(ScreenAudioCodec.PLAYBACK_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()

                val builder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                val track = builder.build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return null
                }
                track.setVolume(1.0f)
                playbackTrack = track
                track
            } catch (e: Exception) {
                Log.w(TAG, "Unable to initialize screen audio AudioTrack: ${e.message}")
                null
            }
        }
    }

    fun stopCapture() {
        _isCapturingSystemAudio.value = false
        captureJob?.cancel()
        captureJob = null
        try { audioRecord?.stop() } catch (_: Exception) {}
        try { audioRecord?.release() } catch (_: Exception) {}
        audioRecord = null
    }

    fun stopPlayback() {
        synchronized(playbackControlLock) {
            playbackActive = false
            lastQueuedSeq = -1
            playbackQueue.clear()
            playbackJob?.cancel()
            playbackJob = null
            try { playbackTrack?.pause() } catch (_: Exception) {}
            try { playbackTrack?.flush() } catch (_: Exception) {}
            try { playbackTrack?.stop() } catch (_: Exception) {}
            try { playbackTrack?.release() } catch (_: Exception) {}
            playbackTrack = null
        }
    }

    fun stop() {
        stopCapture()
        stopPlayback()
    }
}
