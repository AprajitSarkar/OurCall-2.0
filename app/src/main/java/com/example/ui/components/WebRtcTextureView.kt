package com.example.ui.components

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * TextureView-backed WebRTC video renderer.
 *
 * Unlike [org.webrtc.SurfaceViewRenderer], rendering through a [TextureView] integrates natively
 * into Jetpack Compose's RenderNode pipeline so:
 *  - `Modifier.clip(RoundedCornerShape(...))` cleanly anti-aliases all four corners on floating
 *    PiP previews without sharp surface punch-through edges.
 *  - `Modifier.graphicsLayer { scaleX; scaleY; translationX; translationY }` enables smooth
 *    Discord-style pinch-to-zoom and panning on full-screen camera and screen-share feeds.
 */
@Composable
fun WebRtcTextureView(
    eglBase: EglBase,
    mirror: Boolean,
    fitInside: Boolean = false,
    onAttachSink: (VideoSink) -> Unit,
    onDetachSink: (VideoSink) -> Unit,
    onVideoAspectRatioChanged: ((Float) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var holderRef by remember { mutableStateOf<TextureEglHolder?>(null) }

    DisposableEffect(eglBase) {
        onDispose {
            holderRef?.let { holder ->
                onDetachSink(holder)
                holder.release()
            }
            holderRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            val textureView = TextureView(ctx).apply {
                isOpaque = false
            }
            val holder = TextureEglHolder(
                textureView = textureView,
                eglBase = eglBase,
                initialMirror = mirror,
                initialFitInside = fitInside,
                onVideoAspectRatioChanged = onVideoAspectRatioChanged
            )
            holderRef = holder
            onAttachSink(holder)
            textureView
        },
        update = {
            holderRef?.updateOptions(
                mirror = mirror,
                fitInside = fitInside,
                onVideoAspectRatioChanged = onVideoAspectRatioChanged
            )
        },
        modifier = modifier
    )
}

private class TextureEglHolder(
    private val textureView: TextureView,
    eglBase: EglBase,
    initialMirror: Boolean,
    initialFitInside: Boolean,
    @Volatile private var onVideoAspectRatioChanged: ((Float) -> Unit)? = null
) : VideoSink, TextureView.SurfaceTextureListener {

    private val eglRenderer = EglRenderer("OurCallTextureView_${System.identityHashCode(this)}")
    private val released = AtomicBoolean(false)
    private val initialized = AtomicBoolean(false)

    @Volatile
    private var fitInside: Boolean = initialFitInside

    @Volatile
    private var viewWidth: Int = 0

    @Volatile
    private var viewHeight: Int = 0

    @Volatile
    private var frameWidth: Int = 0

    @Volatile
    private var frameHeight: Int = 0

    init {
        try {
            eglRenderer.init(eglBase.eglBaseContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
            eglRenderer.setMirror(initialMirror)
            initialized.set(true)
        } catch (_: Throwable) {
            initialized.set(false)
        }
        textureView.surfaceTextureListener = this
        if (initialized.get() && textureView.isAvailable) {
            val st = textureView.surfaceTexture
            if (st != null) {
                onSurfaceTextureAvailable(st, textureView.width, textureView.height)
            }
        }
    }

    fun updateOptions(
        mirror: Boolean,
        fitInside: Boolean,
        onVideoAspectRatioChanged: ((Float) -> Unit)?
    ) {
        if (released.get() || !initialized.get()) return
        this.onVideoAspectRatioChanged = onVideoAspectRatioChanged
        try {
            eglRenderer.setMirror(mirror)
        } catch (_: Throwable) {
        }
        if (this.fitInside != fitInside) {
            this.fitInside = fitInside
            applyAspectLayout()
        }
    }

    override fun onFrame(frame: VideoFrame) {
        if (released.get() || !initialized.get()) return
        val rw = frame.rotatedWidth
        val rh = frame.rotatedHeight
        if (rw > 0 && rh > 0 && (rw != frameWidth || rh != frameHeight)) {
            frameWidth = rw
            frameHeight = rh
            val aspect = rw.toFloat() / rh.toFloat()
            textureView.post {
                if (!released.get()) {
                    onVideoAspectRatioChanged?.invoke(aspect)
                }
            }
            applyAspectLayout()
        }
        try {
            eglRenderer.onFrame(frame)
        } catch (_: Throwable) {
        }
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get() || !initialized.get()) return
        viewWidth = width
        viewHeight = height
        try {
            eglRenderer.createEglSurface(surface)
            applyAspectLayout()
        } catch (_: Throwable) {
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        if (released.get() || !initialized.get()) return
        viewWidth = width
        viewHeight = height
        applyAspectLayout()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        if (!initialized.get()) return true
        val latch = CountDownLatch(1)
        try {
            eglRenderer.releaseEglSurface { latch.countDown() }
            latch.await(500L, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun applyAspectLayout() {
        val vw = viewWidth
        val vh = viewHeight
        if (vw <= 0 || vh <= 0 || released.get() || !initialized.get()) return

        val viewAspect = vw.toFloat() / vh.toFloat()
        try {
            if (!fitInside) {
                // Center-crop inside EGL to match the TextureView aspect ratio with zero distortion.
                eglRenderer.setLayoutAspectRatio(viewAspect)
                textureView.post {
                    if (!released.get()) {
                        textureView.setTransform(Matrix())
                    }
                }
            } else {
                // Preserve the entire remote frame without cropping (ideal for screen sharing).
                val fw = frameWidth
                val fh = frameHeight
                if (fw <= 0 || fh <= 0) {
                    eglRenderer.setLayoutAspectRatio(viewAspect)
                    return
                }
                val videoAspect = fw.toFloat() / fh.toFloat()
                eglRenderer.setLayoutAspectRatio(videoAspect)
                val scaleX: Float
                val scaleY: Float
                if (videoAspect > viewAspect) {
                    scaleX = 1f
                    scaleY = viewAspect / videoAspect
                } else {
                    scaleX = videoAspect / viewAspect
                    scaleY = 1f
                }
                textureView.post {
                    if (!released.get()) {
                        val matrix = Matrix().apply {
                            setScale(scaleX, scaleY, vw / 2f, vh / 2f)
                        }
                        textureView.setTransform(matrix)
                    }
                }
            }
        } catch (_: Throwable) {
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        textureView.surfaceTextureListener = null
        if (!initialized.getAndSet(false)) return
        val latch = CountDownLatch(1)
        try {
            eglRenderer.releaseEglSurface { latch.countDown() }
            latch.await(400L, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
        }
        try {
            eglRenderer.release()
        } catch (_: Throwable) {
        }
    }
}
