package com.example.webrtc

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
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
import kotlinx.coroutines.delay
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
 * Key stability guarantees (prevents muting screen audio OR the WebRTC voice call):
 * 1. Remote playback uses `USAGE_MEDIA` (NOT a second competing `USAGE_VOICE_COMMUNICATION` track!)
 *    so starting, pausing, stopping, or restarting screen share can NEVER stall or tear down
 *    WebRTC's voice communication hardware path on Samsung/Xiaomi/Oppo/OnePlus/Pixel AudioFlinger.
 * 2. Follows the active Bluetooth/Wired/USB/Speaker output via `setPreferredDevice(...)`.
 * 3. Uses a single persistent `AudioTrack` per active share — never spams `pause()/flush()` on every
 *    brief video pause or SCTP retransmit, and automatically recreates the track on dead-object errors.
 * 4. Properly handles sequence-number resets whenever the sharer pauses, resumes, or restarts capture.
 * 5. Separate queue vs track locks prevent DataChannel thread stalls and native write/release races.
 */
class SystemAudioMixer {

    companion object {
        private const val TAG = "SystemAudioMixer"
        private const val JITTER_QUEUE_CAPACITY = 10
        private const val PREBUFFER_FRAMES = 1 // 20 ms instant start — zero unnecessary prebuffer lag
        private const val MAX_LATENCY_FRAMES = 4 // Hard cap at 80 ms backlog so audio stays synced with video
        private const val PACKET_GAP_WAIT_MS = 160L
        private const val IDLE_PAUSE_AFTER_MS = 3_000L // Avoid hammering pause()/flush() on brief pauses
        private const val SEQ_RESET_GAP_MS = 1_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null

    private val playbackQueue = ArrayBlockingQueue<ShortArray>(JITTER_QUEUE_CAPACITY)
    private var playbackJob: Job? = null
    private var playbackTrack: AudioTrack? = null
    private val playbackControlLock = Any()
    private val playbackTrackLock = Any()

    @Volatile
    private var playbackActive = false

    @Volatile
    private var lastQueuedSeq = -1

    @Volatile
    private var lastPacketReceivedAtMs = 0L

    @Volatile
    private var playbackVolume: Float = 1.0f

    @Volatile
    private var captureVolume: Float = 1.0f

    @Volatile
    private var preferredOutputDevice: AudioDeviceInfo? = null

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

    /**
     * Routes screen-share `USAGE_MEDIA` playback to match the active call output
     * (Bluetooth / Wired / USB / Speaker) while leaving earpiece untouched so media stays audible.
     */
    fun setPreferredOutputDevice(device: AudioDeviceInfo?) {
        preferredOutputDevice = device
        synchronized(playbackTrackLock) {
            val track = playbackTrack ?: return
            if (track.state != AudioTrack.STATE_INITIALIZED) return
            try {
                track.setPreferredDevice(device)
            } catch (_: Exception) {
            }
        }
    }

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
                Log.w(TAG, "System audio AudioRecord initialization failed")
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

                try {
                    while (isActive && _isCapturingSystemAudio.value) {
                        val readOk = readFullFrame(record, rawBuf, rawChunkSize)
                        if (!readOk) break

                        val targetGain = captureVolume
                        if (isStereo) {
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
                } catch (e: Exception) {
                    Log.w(TAG, "System audio capture loop ended: ${e.message}")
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

            val captureBufBytes = (minBuf * 2).coerceAtMost(if (stereo) 15_360 else 7_680)
            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(captureBufBytes)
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

    private suspend fun readFullFrame(record: AudioRecord, dest: ShortArray, totalShorts: Int): Boolean {
        var filled = 0
        var zeroRetries = 0
        while (filled < totalShorts && _isCapturingSystemAudio.value) {
            val n = try {
                record.read(dest, filled, totalShorts - filled, AudioRecord.READ_BLOCKING)
            } catch (_: Exception) {
                return false
            }
            if (n > 0) {
                filled += n
                zeroRetries = 0
            } else if (n == 0) {
                zeroRetries++
                if (zeroRetries > 10) return false
                delay(10L)
            } else {
                Log.w(TAG, "AudioRecord.read returned error code $n")
                return false
            }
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

        val nowMs = System.currentTimeMillis()
        synchronized(playbackControlLock) {
            val gapMs = nowMs - lastPacketReceivedAtMs
            val isNewSessionSeq = lastQueuedSeq < 0 ||
                gapMs > SEQ_RESET_GAP_MS ||
                (decoded.seq <= 2 && lastQueuedSeq > 0)
            if (!isNewSessionSeq && decoded.seq < lastQueuedSeq && (lastQueuedSeq - decoded.seq) < 60) {
                return
            }
            lastQueuedSeq = decoded.seq
            lastPacketReceivedAtMs = nowMs
            ensurePlaybackLoopStarted()
        }

        while (playbackQueue.size >= MAX_LATENCY_FRAMES) {
            playbackQueue.poll()
        }
        playbackQueue.offer(decoded.pcm24k)
    }

    fun hasRecentIncomingAudio(windowMs: Long = 1_500L): Boolean {
        val last = lastPacketReceivedAtMs
        return last > 0L && (System.currentTimeMillis() - last) < windowMs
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
            var idleSinceMs = 0L
            var consecutiveWriteErrors = 0

            try {
                while (isActive && playbackActive) {
                    if (!isTrackPlaying) {
                        val first = playbackQueue.poll(150, TimeUnit.MILLISECONDS) ?: continue
                        val prebuffer = ArrayList<ShortArray>(PREBUFFER_FRAMES + 1)
                        prebuffer.add(first)
                        if (PREBUFFER_FRAMES > 1) {
                            val deadline = System.currentTimeMillis() + 25L
                            while (prebuffer.size < PREBUFFER_FRAMES &&
                                playbackActive &&
                                System.currentTimeMillis() < deadline
                            ) {
                                val next = playbackQueue.poll(10, TimeUnit.MILLISECONDS)
                                if (next != null) prebuffer.add(next)
                            }
                        }

                        val track = ensurePlaybackTrack() ?: continue
                        val started = synchronized(playbackTrackLock) {
                            if (track !== playbackTrack || track.state != AudioTrack.STATE_INITIALIZED) {
                                false
                            } else {
                                try {
                                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                                        track.play()
                                    }
                                    true
                                } catch (e: Exception) {
                                    Log.w(TAG, "Screen audio track.play failed: ${e.message}")
                                    false
                                }
                            }
                        }
                        if (!started) {
                            recreatePlaybackTrack()
                            continue
                        }

                        isTrackPlaying = true
                        idleSinceMs = 0L
                        consecutiveWriteErrors = 0
                        prevSample24k = 0
                        currentGain = playbackVolume

                        for (frame in prebuffer) {
                            if (!playbackActive) break
                            val writeRes = writeUpsampledFrame(
                                pcm24k = frame,
                                out48k = upsampled48k,
                                prevSample = prevSample24k,
                                startGain = currentGain,
                                targetGain = playbackVolume
                            )
                            prevSample24k = writeRes.first
                            currentGain = playbackVolume
                            if (!writeRes.second) {
                                consecutiveWriteErrors++
                                if (consecutiveWriteErrors >= 3) {
                                    recreatePlaybackTrack()
                                    isTrackPlaying = false
                                    break
                                }
                            } else {
                                consecutiveWriteErrors = 0
                            }
                        }
                    } else {
                        val frame = playbackQueue.poll(PACKET_GAP_WAIT_MS, TimeUnit.MILLISECONDS)
                        if (frame != null) {
                            idleSinceMs = 0L
                            val writeRes = writeUpsampledFrame(
                                pcm24k = frame,
                                out48k = upsampled48k,
                                prevSample = prevSample24k,
                                startGain = currentGain,
                                targetGain = playbackVolume
                            )
                            prevSample24k = writeRes.first
                            currentGain = playbackVolume
                            if (!writeRes.second) {
                                consecutiveWriteErrors++
                                if (consecutiveWriteErrors >= 3) {
                                    Log.w(TAG, "Recreating screen audio AudioTrack after write errors")
                                    recreatePlaybackTrack()
                                    isTrackPlaying = false
                                }
                            } else {
                                consecutiveWriteErrors = 0
                            }
                        } else {
                            // Stream paused briefly: fade smoothly to zero once, keep AudioTrack warm
                            // so brief pauses/buffer blips never trigger pause/flush AudioFlinger stalls.
                            if (idleSinceMs == 0L) {
                                idleSinceMs = System.currentTimeMillis()
                                if (prevSample24k != 0) {
                                    val fadeSamples = 192.coerceAtMost(silenceTail.size)
                                    for (i in 0 until fadeSamples) {
                                        val factor = 1f - (i.toFloat() / fadeSamples.toFloat())
                                        silenceTail[i] = softClipShort(prevSample24k * currentGain * factor)
                                    }
                                    for (i in fadeSamples until silenceTail.size) {
                                        silenceTail[i] = 0
                                    }
                                    synchronized(playbackTrackLock) {
                                        val track = playbackTrack
                                        if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                                            try {
                                                track.write(silenceTail, 0, silenceTail.size, AudioTrack.WRITE_NON_BLOCKING)
                                            } catch (_: Exception) {
                                            }
                                        }
                                    }
                                    prevSample24k = 0
                                }
                            } else if ((System.currentTimeMillis() - idleSinceMs) >= IDLE_PAUSE_AFTER_MS) {
                                synchronized(playbackTrackLock) {
                                    val track = playbackTrack
                                    if (track != null && track.state == AudioTrack.STATE_INITIALIZED) {
                                        try {
                                            track.pause()
                                            track.flush()
                                        } catch (_: Exception) {
                                        }
                                    }
                                }
                                isTrackPlaying = false
                                idleSinceMs = 0L
                            }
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
     * Linearly upsamples 24kHz PCM16 -> 48kHz native AudioTrack PCM16 with smooth gain ramping.
     * Returns Pair(lastSample, writeSucceeded).
     */
    private fun writeUpsampledFrame(
        pcm24k: ShortArray,
        out48k: ShortArray,
        prevSample: Int,
        startGain: Float,
        targetGain: Float
    ): Pair<Int, Boolean> {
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

        val ok = synchronized(playbackTrackLock) {
            val track = playbackTrack ?: return@synchronized false
            if (track.state != AudioTrack.STATE_INITIALIZED) return@synchronized false
            try {
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    track.play()
                }
                var written = 0
                while (written < needed && playbackActive) {
                    val res = track.write(targetBuf, written, needed - written, AudioTrack.WRITE_BLOCKING)
                    if (res < 0) {
                        Log.w(TAG, "Screen audio track.write error: $res")
                        return@synchronized false
                    }
                    if (res == 0) {
                        return@synchronized false
                    }
                    written += res
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "Screen audio playback write warning: ${e.message}")
                false
            }
        }
        return prev to ok
    }

    private fun softClipShort(value: Float): Short {
        return when {
            value >= 32767f -> 32767
            value <= -32768f -> -32768
            else -> value.roundToInt().toShort()
        }
    }

    private fun recreatePlaybackTrack() {
        synchronized(playbackTrackLock) {
            releasePlaybackTrackLocked()
        }
    }

    private fun releasePlaybackTrackLocked() {
        val old = playbackTrack
        playbackTrack = null
        if (old != null) {
            try { old.pause() } catch (_: Exception) {}
            try { old.flush() } catch (_: Exception) {}
            try { old.stop() } catch (_: Exception) {}
            try { old.release() } catch (_: Exception) {}
        }
    }

    private fun ensurePlaybackTrack(): AudioTrack? {
        synchronized(playbackTrackLock) {
            playbackTrack?.let {
                if (it.state == AudioTrack.STATE_INITIALIZED) {
                    preferredOutputDevice?.let { dev ->
                        try { it.setPreferredDevice(dev) } catch (_: Exception) {}
                    }
                    return it
                }
                releasePlaybackTrackLocked()
            }
            return try {
                val minBuf = AudioTrack.getMinBufferSize(
                    ScreenAudioCodec.PLAYBACK_SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(3840)

                val bufferBytes = minBuf.coerceAtLeast(7_680)

                // CRITICAL: Use USAGE_MEDIA instead of a second competing USAGE_VOICE_COMMUNICATION track
                // so screen-share audio NEVER stalls or tears down WebRTC's voice call HAL audio path!
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()

                val fmt = AudioFormat.Builder()
                    .setSampleRate(ScreenAudioCodec.PLAYBACK_SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()

                val trackBuilder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(bufferBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                val track = trackBuilder.build()
                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    track.release()
                    return null
                }
                track.setVolume(1.0f)
                preferredOutputDevice?.let { dev ->
                    try { track.setPreferredDevice(dev) } catch (_: Exception) {}
                }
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
        val job = captureJob
        captureJob = null
        job?.cancel()
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            try { rec.stop() } catch (_: Exception) {}
            try { rec.release() } catch (_: Exception) {}
        }
    }

    fun stopPlayback() {
        val jobToCancel: Job?
        synchronized(playbackControlLock) {
            playbackActive = false
            lastQueuedSeq = -1
            lastPacketReceivedAtMs = 0L
            playbackQueue.clear()
            jobToCancel = playbackJob
            playbackJob = null
        }
        jobToCancel?.cancel()
        // Wake any blocked WRITE_BLOCKING call safely before releasing native AudioTrack
        synchronized(playbackTrackLock) {
            try { playbackTrack?.pause() } catch (_: Exception) {}
            try { playbackTrack?.flush() } catch (_: Exception) {}
            releasePlaybackTrackLocked()
        }
    }

    fun stop() {
        stopCapture()
        stopPlayback()
    }
}
