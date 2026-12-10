package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.OnlinePulseGreen
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-screen high-precision CameraX + ZXing QR Code scanner.
 * Fixes Android YUV rowStride truncation crashes by packing luminance rows cleanly,
 * applies Hybrid + GlobalHistogram + Inverted decoding, 1280x720 analysis resolution,
 * tap-to-focus, and a live Torch toggle.
 */
@Composable
fun QrScannerDialog(
    onCodeScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var torchOn by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) {
        onDispose {
            try {
                cameraRef?.cameraControl?.enableTorch(false)
            } catch (_: Exception) {
            }
            try {
                cameraProviderRef?.unbindAll()
            } catch (_: Exception) {
            }
            analyzerExecutor.shutdown()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (!hasCameraPermission) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = "Camera permission is required to scan OurCall QR codes.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                        Text("Grant Camera Permission")
                    }
                }
            } else {
                val scannedOnce = remember { AtomicBoolean(false) }

                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        previewViewRef = previewView
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        providerFuture.addListener({
                            try {
                                val provider = providerFuture.get()
                                cameraProviderRef = provider
                                val selector = when {
                                    runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false) ->
                                        CameraSelector.DEFAULT_BACK_CAMERA
                                    runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false) ->
                                        CameraSelector.DEFAULT_FRONT_CAMERA
                                    else -> CameraSelector.DEFAULT_BACK_CAMERA
                                }
                                val preview = Preview.Builder().build().also {
                                    it.surfaceProvider = previewView.surfaceProvider
                                }
                                val reader = MultiFormatReader().apply {
                                    setHints(
                                        mapOf(
                                            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                                            DecodeHintType.TRY_HARDER to true,
                                            DecodeHintType.ALSO_INVERTED to true,
                                            DecodeHintType.CHARACTER_SET to "UTF-8"
                                        )
                                    )
                                }
                                val resolutionSelector = ResolutionSelector.Builder()
                                    .setResolutionStrategy(
                                        ResolutionStrategy(
                                            Size(1280, 720),
                                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                        )
                                    )
                                    .build()

                                val analysis = ImageAnalysis.Builder()
                                    .setResolutionSelector(resolutionSelector)
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { imageAnalysis ->
                                        imageAnalysis.setAnalyzer(analyzerExecutor) { proxy ->
                                            try {
                                                if (!scannedOnce.get()) {
                                                    val decoded = decodeQrRobust(proxy, reader)
                                                    if (!decoded.isNullOrBlank() && scannedOnce.compareAndSet(false, true)) {
                                                        previewView.post {
                                                            onCodeScanned(decoded)
                                                        }
                                                    }
                                                }
                                            } finally {
                                                proxy.close()
                                            }
                                        }
                                    }

                                provider.unbindAll()
                                val cam = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    selector,
                                    preview,
                                    analysis
                                )
                                cameraRef = cam
                            } catch (_: Exception) {
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val pv = previewViewRef ?: return@detectTapGestures
                                val cam = cameraRef ?: return@detectTapGestures
                                try {
                                    val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF)
                                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                        .build()
                                    cam.cameraControl.startFocusAndMetering(action)
                                } catch (_: Exception) {
                                }
                            }
                        }
                )

                // Animated viewfinder frame
                val infinite = rememberInfiniteTransition(label = "qr_laser")
                val laserFraction by infinite.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(1800, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "laser_pos"
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(264.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .border(2.5.dp, OnlinePulseGreen, RoundedCornerShape(24.dp))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .offset(y = (16 + laserFraction * 228).dp)
                            .height(2.5.dp)
                            .background(OnlinePulseGreen.copy(alpha = 0.85f), RoundedCornerShape(2.dp))
                    )
                }

                // Bottom hint pill
                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 44.dp, start = 20.dp, end = 20.dp)
                ) {
                    Text(
                        text = "Align QR inside the frame • Tap anywhere to focus",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }

            // Top bar: Title, Torch toggle, Close
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .displayCutoutPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.62f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "Scan OurCall QR",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasCameraPermission) {
                        IconButton(
                            onClick = {
                                val next = !torchOn
                                torchOn = next
                                try {
                                    cameraRef?.cameraControl?.enableTorch(next)
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.62f))
                                .testTag("qr_scanner_torch")
                        ) {
                            Icon(
                                imageVector = if (torchOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                                contentDescription = "Toggle flashlight",
                                tint = if (torchOn) OnlinePulseGreen else Color.White
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f))
                            .testTag("qr_scanner_close")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close scanner", tint = Color.White)
                    }
                }
            }
        }
    }
}

/**
 * Row-by-row tightly packed Y-plane extractor so ZXing NEVER fails on Android devices where
 * rowStride > width or the final row omits trailing stride padding.
 */
private fun decodeQrRobust(proxy: ImageProxy, reader: MultiFormatReader): String? {
    val plane = proxy.planes.firstOrNull() ?: return null
    val width = proxy.width
    val height = proxy.height
    if (width <= 0 || height <= 0) return null

    val buffer = plane.buffer
    buffer.rewind()
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val yData = ByteArray(width * height)

    try {
        if (pixelStride == 1 && rowStride == width && buffer.remaining() >= yData.size) {
            buffer.get(yData, 0, yData.size)
        } else {
            val rowBuffer = ByteArray(rowStride)
            val totalRemaining = buffer.remaining()
            var offset = 0
            for (row in 0 until height) {
                val rowStart = row * rowStride
                if (rowStart >= totalRemaining) break
                val bytesToRead = minOf(rowStride, totalRemaining - rowStart)
                buffer.position(rowStart)
                buffer.get(rowBuffer, 0, bytesToRead)
                if (pixelStride == 1) {
                    val copyLen = minOf(width, bytesToRead)
                    System.arraycopy(rowBuffer, 0, yData, offset, copyLen)
                } else {
                    for (col in 0 until width) {
                        val srcIdx = col * pixelStride
                        if (srcIdx < bytesToRead) {
                            yData[offset + col] = rowBuffer[srcIdx]
                        }
                    }
                }
                offset += width
            }
        }
    } catch (_: Exception) {
        return null
    }

    // Attempt 1: Full-frame HybridBinarizer
    decodeSource(PlanarYUVLuminanceSource(yData, width, height, 0, 0, width, height, false), reader)?.let {
        return it
    }

    // Attempt 2: Center square crop (speeds up & boosts contrast on dense QR codes)
    val cropSide = (minOf(width, height) * 0.78f).toInt().coerceAtLeast(160)
    val left = ((width - cropSide) / 2).coerceAtLeast(0)
    val top = ((height - cropSide) / 2).coerceAtLeast(0)
    decodeSource(PlanarYUVLuminanceSource(yData, width, height, left, top, cropSide, cropSide, false), reader)?.let {
        return it
    }

    // Attempt 3: 90-degree rotated full-frame for portrait-held QR codes
    val rotated = ByteArray(width * height)
    for (y in 0 until height) {
        val rowOff = y * width
        for (x in 0 until width) {
            rotated[x * height + (height - 1 - y)] = yData[rowOff + x]
        }
    }
    return decodeSource(PlanarYUVLuminanceSource(rotated, height, width, 0, 0, height, width, false), reader)
}

private fun decodeSource(source: PlanarYUVLuminanceSource, reader: MultiFormatReader): String? {
    try {
        return reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text
    } catch (_: Exception) {
    } finally {
        reader.reset()
    }
    return try {
        reader.decodeWithState(BinaryBitmap(GlobalHistogramBinarizer(source))).text
    } catch (_: Exception) {
        null
    } finally {
        reader.reset()
    }
}
