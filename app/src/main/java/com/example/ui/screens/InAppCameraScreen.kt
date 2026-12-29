package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.CamcorderProfile
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.chat.ChatMediaStorage
import com.example.data.local.ChatMessageType
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.filters.FaceFilterId
import com.example.filters.FaceFilterRenderer
import com.example.filters.FilteredMp4Recorder
import com.example.filters.VoiceFilterId
import com.example.ui.components.MediaFilterStudioPanel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * Unified in-app CameraX Photo & Video capture screen with live Snapchat/WhatsApp-style
 * funny face filters (Big Head, Big Eyes, Tiny Eyes, Alien, hats, crowns, glasses, ears, etc.):
 * - When filter is Off: runs full native CameraX Preview / ImageCapture / VideoCapture.
 * - When a filter is active: processes live upright RGBA frames with [FaceFilterRenderer] and
 *   bakes the exact filtered effect straight into both saved JPEG photos and MP4 videos.
 * - Captured file routes directly to ChatScreen's Pre-Send Preview (never auto-sends).
 */
@SuppressLint("MissingPermission")
@Composable
fun InAppCameraDialog(
    peerId: String,
    onCaptured: (file: File, type: ChatMessageType, mime: String, durationSeconds: Long) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiScope = rememberCoroutineScope()

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        hasCameraPerm = grants[Manifest.permission.CAMERA] == true || hasCameraPerm
        hasAudioPerm = grants[Manifest.permission.RECORD_AUDIO] == true || hasAudioPerm
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm || !hasAudioPerm) {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    var isVideoMode by remember { mutableStateOf(false) }
    var useFrontCamera by remember { mutableStateOf(true) }
    var flashEnabled by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var isUsingFilteredRecorder by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var cameraBindVersion by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Live Funny Face Filter + Voice Changer Audio Filter state
    var selectedFilter by remember { mutableStateOf(FaceFilterId.NONE) }
    var selectedVoiceFilter by remember { mutableStateOf(VoiceFilterId.NONE) }
    var showFilterPanel by remember { mutableStateOf(false) }
    val latestSelectedFilter by rememberUpdatedState(selectedFilter)
    val latestSelectedVoiceFilter by rememberUpdatedState(selectedVoiceFilter)
    val latestUseFrontCamera by rememberUpdatedState(useFrontCamera)
    val isFilterPipelineActive =
        selectedFilter != FaceFilterId.NONE || (isVideoMode && selectedVoiceFilter != VoiceFilterId.NONE)

    var filteredPreviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    val latestFilteredBitmapRef = remember { AtomicReference<Bitmap?>(null) }
    val activeFilteredRecorderRef = remember { AtomicReference<FilteredMp4Recorder?>(null) }
    val activeFilteredVideoFileRef = remember { AtomicReference<File?>(null) }
    val filterRenderer = remember { FaceFilterRenderer() }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor { r -> Thread(r, "OurCallCamFilter") } }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var cameraControlRef by remember { mutableStateOf<androidx.camera.core.CameraControl?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingSeconds = 0L
            while (isRecording) {
                delay(1000L)
                recordingSeconds++
            }
        }
    }

    var cameraNeedsRebind by remember { mutableStateOf(false) }
    var activeCameraRef by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }

    DisposableEffect(lifecycleOwner, hasCameraPerm) {
        if (!hasCameraPerm) return@DisposableEffect onDispose {}
        var wasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> wasPaused = true
                Lifecycle.Event.ON_RESUME -> {
                    if (wasPaused || cameraNeedsRebind || errorMessage != null) {
                        wasPaused = false
                        cameraNeedsRebind = false
                        errorMessage = null
                        cameraBindVersion++
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        val camManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val availabilityCallback = object : CameraManager.AvailabilityCallback() {
            override fun onCameraAvailable(cameraId: String) {
                val isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (isResumed && (cameraNeedsRebind || errorMessage != null)) {
                    cameraNeedsRebind = false
                    errorMessage = null
                    cameraBindVersion++
                }
            }
        }
        runCatching {
            camManager?.registerAvailabilityCallback(availabilityCallback, Handler(Looper.getMainLooper()))
        }

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { camManager?.unregisterAvailabilityCallback(availabilityCallback) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { activeFilteredRecorderRef.getAndSet(null)?.stopAndRelease() }
            runCatching { cameraProviderRef?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
            runCatching { filterRenderer.close() }
        }
    }

    LaunchedEffect(previewViewRef, hasCameraPerm, useFrontCamera, cameraBindVersion, isFilterPipelineActive) {
        val previewView = previewViewRef ?: return@LaunchedEffect
        if (!hasCameraPerm) return@LaunchedEffect
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                cameraProviderRef = provider
                val requestedSelector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                val resolvedSelector = when {
                    runCatching { provider.hasCamera(requestedSelector) }.getOrDefault(false) -> requestedSelector
                    runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_BACK_CAMERA
                    runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> requestedSelector
                }
                val resolvedIsFront = resolvedSelector == CameraSelector.DEFAULT_FRONT_CAMERA

                provider.unbindAll()

                if (isFilterPipelineActive) {
                    // Filtered mode: CameraX ImageAnalysis RGBA_8888 -> FaceFilterRenderer -> live Image + Photo/MP4 recording
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(720, 1280),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                            )
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setResolutionSelector(resolutionSelector)
                        .build()
                    analysis.setAnalyzer(analysisExecutor) { proxy ->
                        processFilterAnalysisFrame(
                            proxy = proxy,
                            mirror = resolvedIsFront || latestUseFrontCamera,
                            filter = latestSelectedFilter,
                            renderer = filterRenderer,
                            onFrameReady = { frameCopy ->
                                latestFilteredBitmapRef.set(frameCopy)
                                activeFilteredRecorderRef.get()?.appendFrame(frameCopy)
                                filteredPreviewBitmap = frameCopy.asImageBitmap()
                            }
                        )
                    }
                    val camera = provider.bindToLifecycle(
                        lifecycleOwner,
                        resolvedSelector,
                        analysis
                    )
                    activeCameraRef = camera
                    var hasOpened = false
                    camera.cameraInfo.cameraState.observe(lifecycleOwner) { st ->
                        if (activeCameraRef !== camera) return@observe
                        if (st.type == CameraState.Type.OPEN) hasOpened = true
                        val isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        if (st.error != null || (hasOpened && st.type == CameraState.Type.CLOSED && isResumed)) {
                            cameraNeedsRebind = true
                        }
                    }
                    imageCapture = null
                    videoCapture = null
                    cameraControlRef = camera.cameraControl
                    errorMessage = null
                    cameraNeedsRebind = false
                    runCatching {
                        camera.cameraControl.enableTorch(flashEnabled && !resolvedIsFront && isVideoMode)
                    }
                } else {
                    filteredPreviewBitmap = null
                    latestFilteredBitmapRef.set(null)
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    val imgCap = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()

                    val supportsVideoProfiles = hasSupportedVideoEncoderProfiles(context, resolvedIsFront)
                    val vidCap = if (supportsVideoProfiles) {
                        val qualitySelector = QualitySelector.fromOrderedList(
                            listOf(Quality.HD, Quality.FHD, Quality.SD, Quality.LOWEST),
                            FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                        )
                        val recorder = Recorder.Builder()
                            .setQualitySelector(qualitySelector)
                            .build()
                        VideoCapture.withOutput(recorder)
                    } else {
                        null
                    }

                    val camera = if (vidCap != null) {
                        try {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                resolvedSelector,
                                preview,
                                imgCap,
                                vidCap
                            ).also { videoCapture = vidCap }
                        } catch (_: Exception) {
                            videoCapture = null
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, resolvedSelector, preview, imgCap)
                        }
                    } else {
                        videoCapture = null
                        provider.bindToLifecycle(lifecycleOwner, resolvedSelector, preview, imgCap)
                    }

                    activeCameraRef = camera
                    var hasOpened = false
                    camera.cameraInfo.cameraState.observe(lifecycleOwner) { st ->
                        if (activeCameraRef !== camera) return@observe
                        if (st.type == CameraState.Type.OPEN) hasOpened = true
                        val isResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                        if (st.error != null || (hasOpened && st.type == CameraState.Type.CLOSED && isResumed)) {
                            cameraNeedsRebind = true
                        }
                    }
                    imageCapture = imgCap
                    cameraControlRef = camera.cameraControl
                    errorMessage = null
                    cameraNeedsRebind = false
                    runCatching {
                        camera.cameraControl.enableTorch(flashEnabled && !resolvedIsFront && isVideoMode)
                    }
                }
            } catch (e: Exception) {
                cameraNeedsRebind = true
                AppDiagnosticsLogger.logError("Camera", "Failed binding CameraX use cases", e)
                errorMessage = "Camera unavailable: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun takePhoto() {
        if (isFilterPipelineActive) {
            val frame = latestFilteredBitmapRef.get()
            if (frame == null || frame.isRecycled) {
                errorMessage = "Camera warming up, please try again"
                return
            }
            val safeCopy = runCatching { frame.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return
            val destFile = ChatMediaStorage.createCameraCaptureFile(context, peerId, isVideo = false)
            uiScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        FileOutputStream(destFile).use { fos ->
                            safeCopy.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                        }
                        destFile.exists() && destFile.length() > 0L
                    }.getOrDefault(false)
                }
                if (!safeCopy.isRecycled) safeCopy.recycle()
                if (ok) {
                    onCaptured(destFile, ChatMessageType.IMAGE, "image/jpeg", 0L)
                } else {
                    errorMessage = "Failed to save filtered photo"
                }
            }
            return
        }

        val capture = imageCapture ?: return
        val destFile = ChatMediaStorage.createCameraCaptureFile(context, peerId, isVideo = false)
        val options = ImageCapture.OutputFileOptions.Builder(destFile).build()
        capture.flashMode = if (flashEnabled) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        capture.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    onCaptured(destFile, ChatMessageType.IMAGE, "image/jpeg", 0L)
                }

                override fun onError(exception: ImageCaptureException) {
                    AppDiagnosticsLogger.logError("Camera", "Photo capture failed", exception)
                    errorMessage = "Capture failed: ${exception.message}"
                }
            }
        )
    }

    fun startVideoRecording() {
        if (isRecording) return
        if (isFilterPipelineActive) {
            val sampleFrame = latestFilteredBitmapRef.get()
            if (sampleFrame == null || sampleFrame.isRecycled) {
                errorMessage = "Camera warming up, please try again"
                return
            }
            val destFile = ChatMediaStorage.createCameraCaptureFile(context, peerId, isVideo = true)
            val recorder = FilteredMp4Recorder(
                outputFile = destFile,
                rawWidth = sampleFrame.width,
                rawHeight = sampleFrame.height,
                recordAudio = hasAudioPerm,
                voiceFilterProvider = { latestSelectedVoiceFilter }
            )
            if (recorder.start()) {
                activeFilteredVideoFileRef.set(destFile)
                activeFilteredRecorderRef.set(recorder)
                isUsingFilteredRecorder = true
                isRecording = true
                errorMessage = null
            } else {
                destFile.delete()
                errorMessage = "Could not start filtered video recording"
            }
            return
        }

        val vc = videoCapture
        if (vc == null) {
            errorMessage = "Video recording is not supported on this camera"
            return
        }
        val destFile = ChatMediaStorage.createCameraCaptureFile(context, peerId, isVideo = true)
        val outputOptions = FileOutputOptions.Builder(destFile).build()
        try {
            var pending = vc.output.prepareRecording(context, outputOptions)
            if (hasAudioPerm) {
                pending = pending.withAudioEnabled()
            }
            activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        isUsingFilteredRecorder = false
                        isRecording = true
                    }
                    is VideoRecordEvent.Finalize -> {
                        val elapsed = recordingSeconds.coerceAtLeast(1L)
                        isRecording = false
                        activeRecording = null
                        if (!event.hasError() && destFile.exists() && destFile.length() > 0L) {
                            onCaptured(destFile, ChatMessageType.VIDEO, "video/mp4", elapsed)
                        } else {
                            destFile.delete()
                            if (event.error != VideoRecordEvent.Finalize.ERROR_NONE) {
                                errorMessage = "Video recording stopped (${event.error})"
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("Camera", "Video capture failed to start", e)
            errorMessage = "Could not record video: ${e.message}"
        }
    }

    fun stopVideoRecording() {
        if (isUsingFilteredRecorder) {
            val recorder = activeFilteredRecorderRef.getAndSet(null)
            val destFile = activeFilteredVideoFileRef.getAndSet(null)
            val elapsed = recordingSeconds.coerceAtLeast(1L)
            isRecording = false
            isUsingFilteredRecorder = false
            if (recorder != null && destFile != null) {
                uiScope.launch {
                    val ok = withContext(Dispatchers.IO) { recorder.stopAndRelease() }
                    if (ok && destFile.exists() && destFile.length() > 0L) {
                        onCaptured(destFile, ChatMessageType.VIDEO, "video/mp4", elapsed)
                    } else {
                        destFile.delete()
                        errorMessage = "Recorded video was empty"
                    }
                }
            }
        } else {
            runCatching { activeRecording?.stop() }
        }
    }

    Dialog(
        onDismissRequest = {
            if (isRecording) stopVideoRecording()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler {
            when {
                isRecording -> stopVideoRecording()
                showFilterPanel -> showFilterPanel = false
                else -> onDismiss()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPerm) {
                // Keep PreviewView mounted so switching Off <-> Filtered rebinds immediately
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }.also { previewViewRef = it }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                if (isFilterPipelineActive) {
                    val bmp = filteredPreviewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = "Filtered camera preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Starting filter…",
                                color = Color.White.copy(alpha = 0.8f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Camera permission needed", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    Button(
                        onClick = {
                            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
                        }
                    ) {
                        Text("Grant Camera Access")
                    }
                }
            }

            // Top bar: Close, Recording timer pill, Filters, Flash & Flip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = {
                        if (isRecording) stopVideoRecording()
                        onDismiss()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close camera", tint = Color.White)
                }

                if (isRecording) {
                    Surface(
                        color = Color(0xFFDC2626),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = "REC  ${formatDuration(recordingSeconds)}",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                } else if (selectedFilter != FaceFilterId.NONE || selectedVoiceFilter != VoiceFilterId.NONE) {
                    val pillText = buildString {
                        if (selectedFilter != FaceFilterId.NONE) {
                            append("${selectedFilter.emoji} ${selectedFilter.label}")
                        }
                        if (selectedVoiceFilter != VoiceFilterId.NONE) {
                            if (isNotEmpty()) append(" • ")
                            append("${selectedVoiceFilter.emoji} ${selectedVoiceFilter.label}")
                        }
                    }
                    val pillColor = if (selectedFilter != FaceFilterId.NONE) {
                        selectedFilter.accentColor
                    } else {
                        selectedVoiceFilter.accentColor
                    }
                    Surface(
                        color = pillColor.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = pillText,
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.size(1.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Dual Visual + Audio Filters toggle button
                    val hasAnyFilter = selectedFilter != FaceFilterId.NONE || selectedVoiceFilter != VoiceFilterId.NONE
                    IconButton(
                        onClick = { showFilterPanel = !showFilterPanel },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    showFilterPanel -> MaterialTheme.colorScheme.primary
                                    hasAnyFilter -> (if (selectedFilter != FaceFilterId.NONE) selectedFilter.accentColor else selectedVoiceFilter.accentColor).copy(alpha = 0.85f)
                                    else -> Color.Black.copy(alpha = 0.55f)
                                }
                            )
                    ) {
                        if (hasAnyFilter && !showFilterPanel) {
                            Text(
                                text = if (selectedFilter != FaceFilterId.NONE) selectedFilter.emoji else selectedVoiceFilter.emoji,
                                fontSize = 20.sp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "Visual and audio filters",
                                tint = Color.White
                            )
                        }
                    }

                    if (!useFrontCamera) {
                        IconButton(
                            onClick = {
                                flashEnabled = !flashEnabled
                                cameraControlRef?.enableTorch(flashEnabled && isVideoMode)
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.55f))
                        ) {
                            Icon(
                                imageVector = if (flashEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                contentDescription = "Toggle flash",
                                tint = if (flashEnabled) Color(0xFFFACC15) else Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (!isRecording) {
                                useFrontCamera = !useFrontCamera
                                cameraBindVersion++
                            }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.55f))
                    ) {
                        Icon(Icons.Filled.Cameraswitch, contentDescription = "Flip camera", tint = Color.White)
                    }
                }
            }

            errorMessage?.let { msg ->
                Surface(
                    color = Color.Black.copy(alpha = 0.78f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Text(msg, color = Color(0xFFFCA5A5), modifier = Modifier.padding(14.dp))
                }
            }

            // Bottom capture controls + Snapchat-style face filter carousel
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AnimatedVisibility(
                    visible = showFilterPanel,
                    enter = fadeIn() + slideInVertically { it / 2 },
                    exit = fadeOut() + slideOutVertically { it / 2 },
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    MediaFilterStudioPanel(
                        selectedFaceFilter = selectedFilter,
                        onSelectFaceFilter = { chosen ->
                            // While actively recording, allow switching between filtered effects without tearing down the recorder
                            if (isRecording) {
                                if (isUsingFilteredRecorder) {
                                    selectedFilter = chosen
                                } else {
                                    errorMessage = "Stop recording to switch visual filter mode"
                                }
                            } else {
                                selectedFilter = chosen
                                errorMessage = null
                            }
                        },
                        selectedVoiceFilter = selectedVoiceFilter,
                        onSelectVoiceFilter = { chosenVoice ->
                            if (isRecording) {
                                if (isUsingFilteredRecorder) {
                                    selectedVoiceFilter = chosenVoice
                                } else {
                                    errorMessage = "Stop recording to enable voice changer"
                                }
                            } else {
                                selectedVoiceFilter = chosenVoice
                                errorMessage = null
                            }
                        },
                        showVisualTab = true,
                        showAudioTab = true,
                        showBackdrop = true
                    )
                }

                // Mode toggle pills: Photo | Video
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (!isVideoMode) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = false }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.PhotoCamera, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text("Photo", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                    Surface(
                        color = if (isVideoMode) Color(0xFFDC2626) else Color.Black.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.clickable(enabled = !isRecording) { isVideoMode = true }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Videocam, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Text("Video", color = Color.White, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                // Shutter button: tap for photo/video-toggle, hold for instant video recording
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(if (isRecording) RoundedCornerShape(16.dp) else CircleShape)
                        .background(
                            when {
                                isRecording -> Color(0xFFDC2626)
                                isVideoMode -> Color(0xFFEF4444)
                                else -> Color.White
                            }
                        )
                        .pointerInput(isVideoMode, isRecording, isFilterPipelineActive) {
                            detectTapGestures(
                                onTap = {
                                    if (isVideoMode) {
                                        if (isRecording) stopVideoRecording() else startVideoRecording()
                                    } else {
                                        takePhoto()
                                    }
                                },
                                onLongPress = {
                                    if (!isRecording) {
                                        startVideoRecording()
                                    }
                                },
                                onPress = {
                                    val released = tryAwaitRelease()
                                    if (released && isRecording && !isVideoMode) {
                                        stopVideoRecording()
                                    }
                                }
                            )
                        }
                )

                Text(
                    text = when {
                        isRecording -> "Tap to stop recording"
                        isVideoMode -> "Tap to record video"
                        else -> "Tap for photo • Hold for video"
                    },
                    color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

private fun processFilterAnalysisFrame(
    proxy: ImageProxy,
    mirror: Boolean,
    filter: FaceFilterId,
    renderer: FaceFilterRenderer,
    onFrameReady: (Bitmap) -> Unit
) {
    try {
        val raw = proxy.toBitmap()
        val rot = proxy.imageInfo.rotationDegrees
        val upright = if (rot != 0 || mirror) {
            val matrix = Matrix().apply {
                if (rot != 0) postRotate(rot.toFloat())
                if (mirror) postScale(-1f, 1f)
            }
            val transformed = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (transformed !== raw) raw.recycle()
            transformed
        } else {
            raw
        }

        val filtered = if (filter == FaceFilterId.NONE) {
            upright
        } else {
            renderer.processFrameCopy(upright, filter).also {
                if (!upright.isRecycled) upright.recycle()
            }
        }
        onFrameReady(filtered)
    } catch (_: Throwable) {
    } finally {
        proxy.close()
    }
}

/**
 * Verifies whether the requested camera lens exposes at least one valid Camcorder / EncoderProfile
 * before creating a CameraX VideoCapture use case, preventing `CapabilitiesByQuality: No supported EncoderProfiles`.
 */
private fun hasSupportedVideoEncoderProfiles(context: Context, useFrontCamera: Boolean): Boolean {
    return try {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return false
        val targetFacing = if (useFrontCamera) {
            CameraCharacteristics.LENS_FACING_FRONT
        } else {
            CameraCharacteristics.LENS_FACING_BACK
        }
        val cameraId = manager.cameraIdList.firstOrNull { id ->
            runCatching {
                manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == targetFacing
            }.getOrDefault(false)
        } ?: manager.cameraIdList.firstOrNull() ?: return false

        val qualities = intArrayOf(
            CamcorderProfile.QUALITY_HIGH,
            CamcorderProfile.QUALITY_1080P,
            CamcorderProfile.QUALITY_720P,
            CamcorderProfile.QUALITY_480P,
            CamcorderProfile.QUALITY_LOW
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            qualities.any { q ->
                runCatching {
                    CamcorderProfile.getAll(cameraId, q)?.videoProfiles?.isNotEmpty() == true
                }.getOrDefault(false)
            }
        } else {
            val numericId = cameraId.toIntOrNull() ?: return false
            qualities.any { q ->
                runCatching {
                    CamcorderProfile.hasProfile(numericId, q)
                }.getOrDefault(false)
            }
        }
    } catch (_: Exception) {
        false
    }
}
