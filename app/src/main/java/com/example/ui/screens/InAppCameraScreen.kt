package com.example.ui.screens

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.CamcorderProfile
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.chat.ChatMediaStorage
import com.example.data.local.ChatMessageType
import com.example.diagnostics.AppDiagnosticsLogger
import kotlinx.coroutines.delay
import java.io.File

/**
 * Unified in-app CameraX Photo & Video capture screen:
 * - Single Camera button opens live viewfinder with front/back flip and flash toggle.
 * - Photo mode: tap shutter to snap photo, or press-and-hold shutter to record video.
 * - Video mode: tap shutter to start/stop video recording with live duration indicator.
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
    var useFrontCamera by remember { mutableStateOf(false) }
    var flashEnabled by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var cameraBindVersion by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var videoCapture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
    var activeRecording by remember { mutableStateOf<Recording?>(null) }
    var activeVideoFile by remember { mutableStateOf<File?>(null) }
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

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeRecording?.stop() }
            runCatching { cameraProviderRef?.unbindAll() }
        }
    }

    LaunchedEffect(previewViewRef, hasCameraPerm, useFrontCamera, cameraBindVersion) {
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

                provider.unbindAll()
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

                imageCapture = imgCap
                cameraControlRef = camera.cameraControl
                errorMessage = null
                runCatching {
                    camera.cameraControl.enableTorch(flashEnabled && !resolvedIsFront && isVideoMode)
                }
            } catch (e: Exception) {
                AppDiagnosticsLogger.logError("Camera", "Failed binding CameraX use cases", e)
                errorMessage = "Camera unavailable: ${e.message}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    fun takePhoto() {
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
        val vc = videoCapture
        if (vc == null) {
            errorMessage = "Video recording is not supported on this camera"
            return
        }
        if (isRecording) return
        val destFile = ChatMediaStorage.createCameraCaptureFile(context, peerId, isVideo = true)
        activeVideoFile = destFile
        val outputOptions = FileOutputOptions.Builder(destFile).build()
        try {
            var pending = vc.output.prepareRecording(context, outputOptions)
            if (hasAudioPerm) {
                pending = pending.withAudioEnabled()
            }
            activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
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
        runCatching { activeRecording?.stop() }
    }

    Dialog(
        onDismissRequest = {
            if (isRecording) stopVideoRecording()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler {
            if (isRecording) stopVideoRecording() else onDismiss()
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (hasCameraPerm) {
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }.also { previewViewRef = it }
                    },
                    modifier = Modifier.fillMaxSize()
                )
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

            // Top bar: Close, Recording timer pill, Flash & Flip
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
                        .size(44.dp)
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
                } else {
                    Spacer(Modifier.size(1.dp))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!useFrontCamera) {
                        IconButton(
                            onClick = {
                                flashEnabled = !flashEnabled
                                cameraControlRef?.enableTorch(flashEnabled && isVideoMode)
                            },
                            modifier = Modifier
                                .size(44.dp)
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
                            .size(44.dp)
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

            // Bottom capture controls
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 26.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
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
                        .pointerInput(isVideoMode, isRecording) {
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
