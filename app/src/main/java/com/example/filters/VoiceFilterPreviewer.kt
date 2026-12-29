package com.example.filters

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

sealed interface VoicePreviewUiState {
    data object Idle : VoicePreviewUiState
    data class Recording(val secondsLeft: Int, val level: Float) : VoicePreviewUiState
    data class Playing(
        val filter: VoiceFilterId,
        val isSynthesizedDemo: Boolean,
        val level: Float
    ) : VoicePreviewUiState
}

/**
 * Feedback-free Voice Filter Previewer:
 * - **Record & Hear (3 seconds):** Records a short clip of the user's own voice into RAM,
 *   releases the mic immediately (zero speaker feedback howl!), and loops it through the
 *   EXACT SAME [VoiceFilterProcessor] used in calls & camera recordings so tapping ANY filter
 *   (Helium, Alien, Autotune, Monster, Robot, etc.) transforms their voice LIVE.
 * - **Built-in Demo Voice Sample:** Plays a rich multi-harmonic melodic vocal-like phrase
 *   instantly even when mic permission is absent or busy during an active WebRTC call.
 */
class VoiceFilterPreviewer(private val context: Context) {

    private val _state = MutableStateFlow<VoicePreviewUiState>(VoicePreviewUiState.Idle)
    val state: StateFlow<VoicePreviewUiState> = _state.asStateFlow()

    @Volatile
    private var currentFilter: VoiceFilterId = VoiceFilterId.NONE

    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    @Volatile
    private var recordedClip: ShortArray? = null

    @Volatile
    private var clipIsSynthesized: Boolean = false

    private val processor = VoiceFilterProcessor(SAMPLE_RATE)

    fun setFilter(filter: VoiceFilterId) {
        currentFilter = filter
        processor.activeFilter = filter
        val cur = _state.value
        if (cur is VoicePreviewUiState.Playing) {
            _state.value = cur.copy(filter = filter)
        }
    }

    /**
     * If we already have a recorded clip and [forceRecordNew] is false, replays it immediately;
     * otherwise records a fresh 3-second voice clip (with graceful demo fallback if mic is busy/denied).
     */
    fun startMyVoicePreview(filter: VoiceFilterId, forceRecordNew: Boolean = false) {
        stop()
        currentFilter = filter
        processor.activeFilter = filter

        val existing = recordedClip
        if (!forceRecordNew && existing != null && !clipIsSynthesized && existing.size > SAMPLE_RATE / 2) {
            startPlaybackThread(existing, isDemo = false)
            return
        }

        val hasMicPerm = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMicPerm) {
            startDemoPreview(filter)
            return
        }

        running.set(true)
        workerThread = Thread({
            val recorded = captureThreeSeconds()
            if (!running.get()) {
                _state.value = VoicePreviewUiState.Idle
                return@Thread
            }
            if (recorded != null && recorded.size > SAMPLE_RATE / 3) {
                recordedClip = recorded
                clipIsSynthesized = false
                playLoop(recorded, isDemo = false)
            } else {
                // Mic busy (e.g. active WebRTC call) -> fall back seamlessly to built-in voice sample
                val demo = buildDemoVocalClip()
                recordedClip = demo
                clipIsSynthesized = true
                playLoop(demo, isDemo = true)
            }
        }, "VoicePreviewRec").apply {
            isDaemon = true
            start()
        }
    }

    /**
     * Plays the built-in melodic voice-like sample through the selected filter immediately
     * (never touches the microphone — safe anytime during live calls!).
     */
    fun startDemoPreview(filter: VoiceFilterId) {
        stop()
        currentFilter = filter
        processor.activeFilter = filter
        val demo = if (recordedClip != null && clipIsSynthesized) {
            recordedClip!!
        } else {
            buildDemoVocalClip().also {
                recordedClip = it
                clipIsSynthesized = true
            }
        }
        startPlaybackThread(demo, isDemo = true)
    }

    fun hasRecordedUserVoice(): Boolean {
        return recordedClip != null && !clipIsSynthesized
    }

    fun stop() {
        running.set(false)
        val t = workerThread
        workerThread = null
        if (t != null && t !== Thread.currentThread()) {
            runCatching { t.interrupt() }
            runCatching { t.join(250L) }
        }
        _state.value = VoicePreviewUiState.Idle
    }

    private fun startPlaybackThread(clip: ShortArray, isDemo: Boolean) {
        running.set(true)
        workerThread = Thread({
            playLoop(clip, isDemo)
        }, "VoicePreviewPlay").apply {
            isDaemon = true
            start()
        }
    }

    @SuppressLint("MissingPermission")
    private fun captureThreeSeconds(): ShortArray? {
        val totalSamples = SAMPLE_RATE * RECORD_SECONDS
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null

        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 4096)
            )
        } catch (_: Throwable) {
            return null
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            return null
        }

        val dest = ShortArray(totalSamples)
        var written = 0
        var peakOverall = 0

        try {
            recorder.startRecording()
            val chunk = ShortArray(320) // 20 ms
            while (running.get() && written < totalSamples) {
                val read = recorder.read(chunk, 0, chunk.size)
                if (read > 0) {
                    val copyLen = read.coerceAtMost(totalSamples - written)
                    System.arraycopy(chunk, 0, dest, written, copyLen)
                    var localPeak = 0
                    for (i in 0 until copyLen) {
                        val a = abs(chunk[i].toInt())
                        if (a > localPeak) localPeak = a
                    }
                    if (localPeak > peakOverall) peakOverall = localPeak
                    written += copyLen
                    val remainingSec = ((totalSamples - written + SAMPLE_RATE - 1) / SAMPLE_RATE).coerceIn(1, RECORD_SECONDS)
                    _state.value = VoicePreviewUiState.Recording(
                        secondsLeft = remainingSec,
                        level = (localPeak / 24000f).coerceIn(0f, 1f)
                    )
                } else if (read < 0) {
                    break
                }
            }
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }

        if (written < SAMPLE_RATE / 2 || peakOverall < 120) {
            // Very quiet/empty capture -> trigger demo sample so preview still sounds clear
            return null
        }
        return if (written == totalSamples) dest else dest.copyOf(written)
    }

    private fun playLoop(clip: ShortArray, isDemo: Boolean) {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            _state.value = VoicePreviewUiState.Idle
            return
        }

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf * 2, 4096))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Throwable) {
            _state.value = VoicePreviewUiState.Idle
            return
        }

        if (track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track.release() }
            _state.value = VoicePreviewUiState.Idle
            return
        }

        processor.resetState()
        processor.activeFilter = currentFilter

        val chunkSize = 320 // 20 ms
        val workBuf = ShortArray(chunkSize)
        var pos = 0
        var uiTick = 0

        try {
            track.play()
            while (running.get()) {
                val filterNow = currentFilter
                processor.activeFilter = filterNow

                val copyLen = chunkSize.coerceAtMost(clip.size - pos)
                System.arraycopy(clip, pos, workBuf, 0, copyLen)
                if (copyLen < chunkSize) {
                    workBuf.fill(0, copyLen, chunkSize)
                }
                pos += copyLen
                if (pos >= clip.size) {
                    pos = 0
                }

                processor.processPcm16ShortsInPlace(workBuf, chunkSize, SAMPLE_RATE)
                val written = track.write(workBuf, 0, chunkSize)
                if (written < 0) break

                uiTick++
                if (uiTick % 3 == 0) {
                    _state.value = VoicePreviewUiState.Playing(
                        filter = filterNow,
                        isSynthesizedDemo = isDemo,
                        level = processor.lastOutputLevel.coerceIn(0f, 1f)
                    )
                }
            }
        } catch (_: Throwable) {
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            if (!running.get()) {
                _state.value = VoicePreviewUiState.Idle
            }
        }
    }

    /**
     * Generates a warm, natural-sounding formant-shaped vocal phrase (2.6s) gliding through
     * smooth vowels ("ah -> ee -> oh -> oo") so every filter preview sounds clean and realistic.
     */
    private fun buildDemoVocalClip(): ShortArray {
        val total = (SAMPLE_RATE * 2.6).toInt()
        val out = ShortArray(total)
        var phase = 0.0
        var f1Y1 = 0.0
        var f1Y2 = 0.0
        var f2Y1 = 0.0
        var f2Y2 = 0.0

        for (i in 0 until total) {
            val t = i.toDouble() / SAMPLE_RATE
            val seg = (t / 0.65).toInt().coerceIn(0, 3)
            val localT = t - seg * 0.65

            // Natural melodic contour across 4 spoken/sung syllables
            val baseHz = when (seg) {
                0 -> 148.0 + 42.0 * (localT / 0.65)
                1 -> 208.0 + 28.0 * sin(PI * localT / 0.65)
                2 -> 244.0 - 62.0 * (localT / 0.65)
                else -> 178.0 - 30.0 * (localT / 0.65)
            }
            val vibrato = 1.0 + 0.011 * sin(2.0 * PI * 4.8 * t)
            val freq = baseHz * vibrato
            phase += freq / SAMPLE_RATE
            if (phase >= 1.0) phase -= 1.0

            // Soft Rosenberg-like glottal pulse (much warmer & less buzzy than raw sine stacking)
            val glottal = if (phase < 0.42) {
                0.5 * (1.0 - kotlin.math.cos(PI * phase / 0.42))
            } else if (phase < 0.58) {
                kotlin.math.cos(PI * (phase - 0.42) / 0.32)
            } else {
                0.0
            } - 0.25

            // Vowel formant frequencies (F1, F2): ah -> ee -> oh -> oo
            val f1 = when (seg) {
                0 -> 700.0
                1 -> 330.0
                2 -> 500.0
                else -> 320.0
            }
            val f2 = when (seg) {
                0 -> 1220.0
                1 -> 2150.0
                2 -> 920.0
                else -> 760.0
            }

            // Two gentle 2-pole resonant formant filters
            val r1 = exp(-PI * 95.0 / SAMPLE_RATE)
            val a1F1 = -2.0 * r1 * kotlin.math.cos(2.0 * PI * f1 / SAMPLE_RATE)
            val a2F1 = r1 * r1
            val y1 = glottal - a1F1 * f1Y1 - a2F1 * f1Y2
            f1Y2 = f1Y1
            f1Y1 = y1

            val r2 = exp(-PI * 120.0 / SAMPLE_RATE)
            val a1F2 = -2.0 * r2 * kotlin.math.cos(2.0 * PI * f2 / SAMPLE_RATE)
            val a2F2 = r2 * r2
            val y2 = glottal - a1F2 * f2Y1 - a2F2 * f2Y2
            f2Y2 = f2Y1
            f2Y1 = y2

            // Smooth syllable envelope with soft breath spacing
            val env = when {
                localT < 0.055 -> localT / 0.055
                localT > 0.53 -> ((0.65 - localT) / 0.12).coerceAtLeast(0.0)
                else -> 0.92 + 0.08 * sin(2.0 * PI * 2.4 * localT)
            } * exp(-0.14 * localT)

            val voice = (y1 * 0.65 + y2 * 0.35) * 0.24
            val sample = (voice * env * 23_000.0).coerceIn(-29_000.0, 29_000.0)
            out[i] = sample.toInt().toShort()
        }
        return out
    }

    private companion object {
        const val SAMPLE_RATE = 16_000
        const val RECORD_SECONDS = 3
    }
}
