package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.chat.AvatarStore
import com.example.ui.theme.MonoFontFamily
import java.util.Locale

/**
 * Full-screen, pinch-to-zoom (1x–5x), pan, and double-tap zoom profile picture viewer.
 * Reactively observes AvatarStore so any live profile picture update from an online peer
 * refreshes immediately without closing or refreshing.
 */
@Composable
fun FullscreenAvatarViewerDialog(
    username: String,
    deviceId: String?,
    isSelf: Boolean = false,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val myAvatarVer by AvatarStore.myAvatarVersion.collectAsState()
    val peerAvatarVersions by AvatarStore.peerAvatarVersions.collectAsState()

    val resolvedPeerId = remember(deviceId, username, isSelf, peerAvatarVersions) {
        if (isSelf) null else (deviceId?.takeIf { it.isNotBlank() } ?: AvatarStore.resolveDeviceIdForUsername(username))
    }
    val relevantVersion = if (isSelf) {
        myAvatarVer
    } else {
        resolvedPeerId?.let { peerAvatarVersions[it] } ?: 0L
    }
    val avatarBitmap = remember(isSelf, resolvedPeerId, relevantVersion) {
        val file = when {
            isSelf -> AvatarStore.getMyAvatarFile(context)
            !resolvedPeerId.isNullOrBlank() -> AvatarStore.getPeerAvatarFile(context, resolvedPeerId)
            else -> null
        }
        if (file != null) AvatarStore.loadCachedBitmap(file, relevantVersion) else null
    }

    var scale by remember(relevantVersion) { mutableFloatStateOf(1f) }
    var offset by remember(relevantVersion) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        BackHandler(onBack = onDismiss)

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("fullscreen_avatar_viewer")
        ) {
            val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
            val maxH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 5f)
                            scale = newScale
                            if (newScale > 1.02f) {
                                val maxX = ((maxW * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                val maxY = ((maxH * (newScale - 1f)) / 2f).coerceAtLeast(0f)
                                offset = Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                    offset = Offset.Zero
                                }
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                if (avatarBitmap != null) {
                    Image(
                        bitmap = avatarBitmap.asImageBitmap(),
                        contentDescription = "$username profile picture",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            }
                    )
                } else {
                    Box(
                        modifier = Modifier.graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                    ) {
                        OurCallAvatar(
                            username = username,
                            isOnline = false,
                            size = 220.dp,
                            deviceId = deviceId,
                            isSelf = isSelf
                        )
                    }
                }
            }

            // Top bar: username + zoom indicator + close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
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
                        text = username,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (scale > 1.05f) {
                        Surface(
                            onClick = {
                                scale = 1f
                                offset = Offset.Zero
                            },
                            color = Color.Black.copy(alpha = 0.62f),
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("avatar_viewer_reset_zoom")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.ZoomOutMap,
                                    contentDescription = "Reset zoom",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1fx", scale),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = MonoFontFamily,
                                    color = Color.White
                                )
                            }
                        }
                    }

                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        shape = CircleShape
                    ) {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("avatar_viewer_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close profile picture",
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // Subtle bottom hint
            if (avatarBitmap != null && scale <= 1.05f) {
                Surface(
                    color = Color.Black.copy(alpha = 0.54f),
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 24.dp)
                ) {
                    Text(
                        text = "Pinch or double-tap to zoom",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.82f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}
