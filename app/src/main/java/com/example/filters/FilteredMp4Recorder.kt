package com.example.filters

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight MP4 recorder that encodes filtered [Bitmap] frames directly via
 * `MediaCodec` H.264 Input Surface + `MediaMuxer` (with optional AAC microphone audio),
 * ensuring funny face warps and hats/glasses/ears are truly baked into saved videos.
 */
class FilteredMp4Recorder(
    private val outputFile: File,
    rawWidth: Int,
    rawHeight: Int,
    private val recordAudio: Boolean,
    private val bitRate: Int = 3_000_000,
    private val frameRate: Int = 24,
    private val voiceFilterProvider: () -> VoiceFilterId = { VoiceFilterId.NONE }
) {
    // H.264 encoders require even dimensions
    val width: Int = (rawWidth / 2) * 2
    val height: Int = (rawHeight / 2) * 2

    private val isRecording = AtomicBoolean(false)
    private val muxerLock = Any()
    private var muxer: MediaMuxer? = null
    private var muxerStarted = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1

    private var videoEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var audioThread: Thread? = null

    private var startTimeNs = 0L
    private val drawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val drawMatrix = Matrix()

    fun start(): Boolean {
        if (width < 64 || height < 64) return false
        return try {
            outputFile.parentFile?.mkdirs()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            val vCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vCodec.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = vCodec.createInputSurface()
            vCodec.start()
            videoEncoder = vCodec

            startTimeNs = System.nanoTime()
            isRecording.set(true)

            if (recordAudio) {
                startAudioCapture()
            }
            true
        } catch (_: Throwable) {
            stopAndRelease()
            false
        }
    }

    /**
     * Draws one filtered upright [Bitmap] onto the H.264 encoder surface and drains encoded samples.
     */
    fun appendFrame(bitmap: Bitmap) {
        if (!isRecording.get()) return
        val surface = inputSurface ?: return
        val vCodec = videoEncoder ?: return
        try {
            val canvas = surface.lockCanvas(null)
            try {
                canvas.drawColor(Color.BLACK, PorterDuff.Mode.SRC)
                // Aspect-fill into encoder frame dimensions
                val scale = maxOf(
                    width.toFloat() / bitmap.width.toFloat(),
                    height.toFloat() / bitmap.height.toFloat()
                )
                val dx = (width - bitmap.width * scale) * 0.5f
                val dy = (height - bitmap.height * scale) * 0.5f
                drawMatrix.reset()
                drawMatrix.postScale(scale, scale)
                drawMatrix.postTranslate(dx, dy)
                canvas.drawBitmap(bitmap, drawMatrix, drawPaint)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            drainVideoEncoder(vCodec, endOfStream = false)
        } catch (_: Throwable) {
        }
    }

    fun stopAndRelease(): Boolean {
        if (!isRecording.compareAndSet(true, false)) {
            releaseResources()
            return outputFile.exists() && outputFile.length() > 0L
        }

        // Stop audio thread first so no more audio samples arrive
        runCatching { audioThread?.join(800L) }
        audioThread = null

        videoEncoder?.let { vCodec ->
            runCatching { vCodec.signalEndOfInputStream() }
            drainVideoEncoder(vCodec, endOfStream = true)
        }
        releaseResources()
        return outputFile.exists() && outputFile.length() > 1024L
    }

    @SuppressLint("MissingPermission")
    private fun startAudioCapture() {
        try {
            val sampleRate = 44100
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuf <= 0) return

            val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 64_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(minBuf * 2, 16384))
            }
            val aCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            aCodec.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            aCodec.start()
            audioEncoder = aCodec

            val recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                channelConfig,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, 8192)
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                recorder.release()
                aCodec.stop()
                aCodec.release()
                audioEncoder = null
                return
            }
            recorder.startRecording()
            audioRecord = recorder

            audioThread = Thread {
                val readBuf = ByteArray(2048)
                val info = MediaCodec.BufferInfo()
                val voiceProcessor = VoiceFilterProcessor(sampleRate)
                while (isRecording.get()) {
                    val read = try {
                        recorder.read(readBuf, 0, readBuf.size)
                    } catch (_: Throwable) {
                        break
                    }
                    if (read > 0) {
                        val activeVoice = voiceFilterProvider()
                        if (activeVoice != VoiceFilterId.NONE) {
                            voiceProcessor.activeFilter = activeVoice
                            voiceProcessor.processPcm16BytesInPlace(readBuf, read, sampleRate)
                        } else if (voiceProcessor.activeFilter != VoiceFilterId.NONE) {
                            voiceProcessor.activeFilter = VoiceFilterId.NONE
                        }
                        val inIdx = try {
                            aCodec.dequeueInputBuffer(10_000L)
                        } catch (_: Throwable) {
                            -1
                        }
                        if (inIdx >= 0) {
                            val inBuf = aCodec.getInputBuffer(inIdx)
                            inBuf?.clear()
                            inBuf?.put(readBuf, 0, read)
                            val ptsUs = (System.nanoTime() - startTimeNs) / 1000L
                            runCatching { aCodec.queueInputBuffer(inIdx, 0, read, ptsUs.coerceAtLeast(0L), 0) }
                        }
                        drainAudioEncoder(aCodec, info, endOfStream = false)
                    }
                }
                // Signal audio EOS
                val eosIdx = runCatching { aCodec.dequeueInputBuffer(10_000L) }.getOrDefault(-1)
                if (eosIdx >= 0) {
                    val ptsUs = (System.nanoTime() - startTimeNs) / 1000L
                    runCatching {
                        aCodec.queueInputBuffer(eosIdx, 0, 0, ptsUs.coerceAtLeast(0L), MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    }
                }
                drainAudioEncoder(aCodec, info, endOfStream = true)
            }.apply {
                name = "FilteredMp4Audio"
                isDaemon = true
                start()
            }
        } catch (_: Throwable) {
            runCatching { audioRecord?.release() }
            audioRecord = null
            runCatching { audioEncoder?.stop(); audioEncoder?.release() }
            audioEncoder = null
        }
    }

    private fun drainVideoEncoder(vCodec: MediaCodec, endOfStream: Boolean) {
        val info = MediaCodec.BufferInfo()
        val deadline = System.currentTimeMillis() + 1200L
        while (true) {
            val outIdx = try {
                vCodec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            } catch (_: Throwable) {
                break
            }
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || System.currentTimeMillis() > deadline) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (videoTrackIndex == -1) {
                            videoTrackIndex = muxer?.addTrack(vCodec.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIdx >= 0 -> {
                    val encodedData: ByteBuffer? = vCodec.getOutputBuffer(outIdx)
                    if (encodedData != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && videoTrackIndex >= 0) {
                                encodedData.position(info.offset)
                                encodedData.limit(info.offset + info.size)
                                runCatching { muxer?.writeSampleData(videoTrackIndex, encodedData, info) }
                            }
                        }
                    }
                    vCodec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun drainAudioEncoder(aCodec: MediaCodec, info: MediaCodec.BufferInfo, endOfStream: Boolean) {
        val deadline = System.currentTimeMillis() + 600L
        while (true) {
            val outIdx = try {
                aCodec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
            } catch (_: Throwable) {
                break
            }
            when {
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || System.currentTimeMillis() > deadline) break
                }
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audioTrackIndex == -1) {
                            audioTrackIndex = muxer?.addTrack(aCodec.outputFormat) ?: -1
                            maybeStartMuxerLocked()
                        }
                    }
                }
                outIdx >= 0 -> {
                    val encodedData = aCodec.getOutputBuffer(outIdx)
                    if (encodedData != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        synchronized(muxerLock) {
                            if (muxerStarted && audioTrackIndex >= 0) {
                                encodedData.position(info.offset)
                                encodedData.limit(info.offset + info.size)
                                runCatching { muxer?.writeSampleData(audioTrackIndex, encodedData, info) }
                            }
                        }
                    }
                    aCodec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                }
            }
        }
    }

    private fun maybeStartMuxerLocked() {
        if (muxerStarted) return
        val needAudio = audioEncoder != null
        val ready = videoTrackIndex >= 0 && (!needAudio || audioTrackIndex >= 0)
        if (ready) {
            runCatching {
                muxer?.start()
                muxerStarted = true
            }
        }
    }

    private fun releaseResources() {
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null
        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null
        runCatching { inputSurface?.release() }
        inputSurface = null
        synchronized(muxerLock) {
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
        }
    }
}
