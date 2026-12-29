package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.chat.AvatarStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Holds state & triggers for choosing a profile photo via Camera or Gallery,
 * then opening the interactive circular crop & adjust dialog.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilePhotoPickerHost(
    showSourceDialog: Boolean,
    hasExistingAvatar: Boolean,
    onDismissSourceDialog: () -> Unit,
    onCroppedBitmap: (Bitmap) -> Unit,
    onRemoveAvatar: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var pendingCropBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isDecoding by remember { mutableStateOf(false) }

    fun cleanupCameraFile() {
        pendingCameraFile?.let { runCatching { it.delete() } }
        pendingCameraFile = null
    }

    fun handlePickedUri(uri: Uri, deleteCameraTemp: Boolean) {
        isDecoding = true
        scope.launch {
            val decoded = withContext(Dispatchers.IO) {
                AvatarStore.decodeUriForCropper(context, uri)
            }
            if (deleteCameraTemp) cleanupCameraFile()
            isDecoding = false
            if (decoded != null) {
                pendingCropBitmap?.let { if (!it.isRecycled && it !== decoded) it.recycle() }
                pendingCropBitmap = decoded
            } else {
                onMessage("Could not load that image. Please try another photo.")
            }
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            handlePickedUri(uri, deleteCameraTemp = false)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingCameraFile
        if (success && file != null && file.exists() && file.length() > 0L) {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            handlePickedUri(uri, deleteCameraTemp = true)
        } else {
            cleanupCameraFile()
        }
    }

    fun launchCameraCapture() {
        runCatching {
            val file = File(context.cacheDir, "profile_capture_${System.currentTimeMillis()}.jpg")
            pendingCameraFile = file
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            cameraLauncher.launch(uri)
        }.onFailure {
            cleanupCameraFile()
            onMessage("Unable to open camera on this device.")
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            launchCameraCapture()
        } else {
            onMessage("Camera permission is needed to take a profile photo.")
        }
    }

    if (showSourceDialog) {
        ModalBottomSheet(
            onDismissRequest = onDismissSourceDialog,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Profile Photo",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                ProfilePhotoSourceOptionRow(
                    icon = Icons.Filled.PhotoCamera,
                    title = "Take Photo",
                    subtitle = "Capture a new picture with your camera",
                    testTag = "profile_photo_take_camera",
                    onClick = {
                        onDismissSourceDialog()
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            launchCameraCapture()
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                )

                ProfilePhotoSourceOptionRow(
                    icon = Icons.Filled.PhotoLibrary,
                    title = "Choose from Gallery",
                    subtitle = "Pick an existing photo and adjust crop",
                    testTag = "profile_photo_choose_gallery",
                    onClick = {
                        onDismissSourceDialog()
                        galleryLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                )

                if (hasExistingAvatar) {
                    ProfilePhotoSourceOptionRow(
                        icon = Icons.Filled.DeleteOutline,
                        title = "Remove Photo",
                        subtitle = "Revert to your monogram avatar",
                        iconTint = MaterialTheme.colorScheme.error,
                        titleColor = MaterialTheme.colorScheme.error,
                        testTag = "profile_photo_remove_option",
                        onClick = {
                            onDismissSourceDialog()
                            onRemoveAvatar()
                        }
                    )
                }
            }
        }
    }

    if (isDecoding) {
        Dialog(onDismissRequest = {}) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Text("Loading photo…", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    val cropTarget = pendingCropBitmap
    if (cropTarget != null && !cropTarget.isRecycled) {
        ProfilePhotoCropDialog(
            sourceBitmap = cropTarget,
            onCancel = {
                pendingCropBitmap = null
                if (!cropTarget.isRecycled) cropTarget.recycle()
            },
            onSaveCropped = { cropped ->
                pendingCropBitmap = null
                onCroppedBitmap(cropped)
                if (!cropTarget.isRecycled) cropTarget.recycle()
            }
        )
    }
}

@Composable
private fun ProfilePhotoSourceOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun ProfilePhotoCropDialog(
    sourceBitmap: Bitmap,
    onCancel: () -> Unit,
    onSaveCropped: (Bitmap) -> Unit
) {
    var rotationDegrees by remember(sourceBitmap) { mutableIntStateOf(0) }
    var userZoom by remember(sourceBitmap) { mutableFloatStateOf(1f) }
    var offsetX by remember(sourceBitmap) { mutableFloatStateOf(0f) }
    var offsetY by remember(sourceBitmap) { mutableFloatStateOf(0f) }

    val drawPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // Top Action Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("crop_cancel_icon_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Cancel crop",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Adjust Photo",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 4.dp)
                )
                IconButton(
                    onClick = {
                        rotationDegrees = (rotationDegrees + 90) % 360
                        offsetX = 0f
                        offsetY = 0f
                    },
                    modifier = Modifier.testTag("crop_rotate_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                        contentDescription = "Rotate 90 degrees",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = {
                        rotationDegrees = 0
                        userZoom = 1f
                        offsetX = 0f
                        offsetY = 0f
                    },
                    modifier = Modifier.testTag("crop_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reset adjustments",
                        tint = Color.White
                    )
                }
            }

            // Interactive Circular Crop Viewport
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val stageW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val stageH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
                val cropSizePx = (min(stageW, stageH) * 0.84f).coerceAtLeast(1f)
                val cropRadius = cropSizePx / 2f

                val rotW = if (rotationDegrees % 180 == 0) sourceBitmap.width.toFloat() else sourceBitmap.height.toFloat()
                val rotH = if (rotationDegrees % 180 == 0) sourceBitmap.height.toFloat() else sourceBitmap.width.toFloat()
                val baseScale = max(cropSizePx / rotW.coerceAtLeast(1f), cropSizePx / rotH.coerceAtLeast(1f))

                fun clampOffsets(rawX: Float, rawY: Float, zoom: Float): Pair<Float, Float> {
                    val displayScale = baseScale * zoom
                    val maxX = max(0f, (rotW * displayScale) / 2f - cropRadius)
                    val maxY = max(0f, (rotH * displayScale) / 2f - cropRadius)
                    return rawX.coerceIn(-maxX, maxX) to rawY.coerceIn(-maxY, maxY)
                }

                // Re-clamp cleanly whenever zoom or rotation changes
                LaunchedEffect(userZoom, rotationDegrees, stageW, stageH) {
                    val (cx, cy) = clampOffsets(offsetX, offsetY, userZoom)
                    offsetX = cx
                    offsetY = cy
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(rotationDegrees, baseScale, cropRadius) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextZoom = (userZoom * zoom).coerceIn(1f, 4f)
                                val (clampedX, clampedY) = clampOffsets(
                                    offsetX + pan.x,
                                    offsetY + pan.y,
                                    nextZoom
                                )
                                userZoom = nextZoom
                                offsetX = clampedX
                                offsetY = clampedY
                            }
                        }
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val displayScale = baseScale * userZoom

                    val matrix = Matrix().apply {
                        postTranslate(-sourceBitmap.width / 2f, -sourceBitmap.height / 2f)
                        postRotate(rotationDegrees.toFloat())
                        postScale(displayScale, displayScale)
                        postTranslate(cx + offsetX, cy + offsetY)
                    }

                    drawIntoCanvas { canvas ->
                        canvas.nativeCanvas.drawBitmap(sourceBitmap, matrix, drawPaint)
                    }

                    // Dimmed outer scrim with circular cutout
                    val scrimPath = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(0f, 0f, size.width, size.height))
                        addOval(
                            Rect(
                                left = cx - cropRadius,
                                top = cy - cropRadius,
                                right = cx + cropRadius,
                                bottom = cy + cropRadius
                            )
                        )
                    }
                    drawPath(path = scrimPath, color = Color.Black.copy(alpha = 0.62f))

                    // Subtle circle guide ring
                    drawCircle(
                        color = Color.White.copy(alpha = 0.92f),
                        radius = cropRadius,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                // Bottom-of-stage Save/Cancel helper captured with exact geometry
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.72f))
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Pinch to zoom • Drag to reposition",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "1×",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                            Slider(
                                value = userZoom,
                                onValueChange = { nextZoom ->
                                    userZoom = nextZoom
                                    val (clampedX, clampedY) = clampOffsets(offsetX, offsetY, nextZoom)
                                    offsetX = clampedX
                                    offsetY = clampedY
                                },
                                valueRange = 1f..4f,
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("crop_zoom_slider")
                            )
                            Text(
                                text = "4×",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.7f)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onCancel,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("crop_cancel_button")
                            ) {
                                Text("Cancel", color = Color.White)
                            }
                            Spacer(Modifier.width(4.dp))
                            Button(
                                onClick = {
                                    val outSize = 512
                                    val output = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888)
                                    val canvas = AndroidCanvas(output)
                                    canvas.drawColor(AndroidColor.BLACK)
                                    val k = outSize.toFloat() / cropSizePx
                                    val totalScale = baseScale * userZoom * k
                                    val exportMatrix = Matrix().apply {
                                        postTranslate(-sourceBitmap.width / 2f, -sourceBitmap.height / 2f)
                                        postRotate(rotationDegrees.toFloat())
                                        postScale(totalScale, totalScale)
                                        postTranslate(outSize / 2f + offsetX * k, outSize / 2f + offsetY * k)
                                    }
                                    canvas.drawBitmap(sourceBitmap, exportMatrix, drawPaint)
                                    onSaveCropped(output)
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("crop_save_button")
                            ) {
                                Text("Use Photo", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
