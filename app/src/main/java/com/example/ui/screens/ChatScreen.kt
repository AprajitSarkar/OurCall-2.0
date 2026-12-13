package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import android.widget.ImageView
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.ShareLocation
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.chat.ChatMediaStorage
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FriendEntity
import com.example.ui.components.CustomAppStatusRow
import com.example.ui.components.FullscreenAvatarViewerDialog
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.OurCallBitmapCache
import com.example.ui.components.SelfDestructTimerPicker
import com.example.ui.components.SelfDestructTimerUtil
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.OurCallWallpaperCanvas
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class PendingMediaDraft(
    val file: File,
    val type: ChatMessageType,
    val mime: String,
    val displayName: String,
    val sizeBytes: Long,
    val durationSeconds: Long = 0L
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    friend: FriendEntity,
    isOnline: Boolean,
    isPeerTyping: Boolean,
    messages: List<ChatMessageEntity>,
    sharedMedia: List<ChatMessageEntity>,
    transferProgress: Map<String, Float>,
    onBack: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onSendText: (String) -> Unit,
    onSendMedia: (File, ChatMessageType, String, String, Boolean, Long, Long) -> Unit,
    onCancelTransfer: (String) -> Unit,
    onConsumeViewOnce: (String) -> Unit,
    onConsumeOneClickFile: (String, Long) -> Unit = { id, _ -> onConsumeViewOnce(id) },
    onDeleteMessages: (List<String>) -> Unit = {},
    onOpenThemeSettings: () -> Unit = {},
    currentLocationFix: com.example.location.DeviceLocationFix? = null,
    isLocationProviderEnabled: Boolean = true,
    onAcquireLocationPreview: () -> Unit = {},
    onReleaseLocationPreview: () -> Unit = {},
    onRefreshLocationFix: () -> Unit = {},
    onSendCurrentLocation: (lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit = { _, _, _, _ -> },
    onStartLiveLocation: (durationMinutes: Int, lat: Double, lng: Double, accuracy: Float, caption: String) -> Unit = { _, _, _, _, _ -> },
    onStopLiveLocation: (messageId: String) -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    var draftText by remember { mutableStateOf("") }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showInAppCamera by remember { mutableStateOf(false) }
    var showLocationPicker by remember { mutableStateOf(false) }
    var viewingLocationMessageId by remember { mutableStateOf<String?>(null) }
    var pendingDraft by remember { mutableStateOf<PendingMediaDraft?>(null) }
    var draftCaption by remember { mutableStateOf("") }
    var draftViewOnce by remember { mutableStateOf(false) }
    var draftViewOnceTimerSeconds by remember { mutableLongStateOf(0L) }
    var viewingMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var pendingOneClickFileMessage by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var showSharedProfileSheet by remember { mutableStateOf(false) }

    // Multi-select message deletion state
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val inSelectionMode = selectedMessageIds.isNotEmpty()

    // Voice note recording state (supports both Tap hands-free & Press-and-Hold PTT)
    var isRecordingVoice by remember { mutableStateOf(false) }
    var isPttHoldMode by remember { mutableStateOf(false) }
    var recordingSeconds by remember { mutableLongStateOf(0L) }
    var mediaRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeVoiceFile by remember { mutableStateOf<File?>(null) }
    var recordingAmplitudes by remember { mutableStateOf(List(22) { 0.14f }) }

    // Inline audio playback & scrubber state
    var playingMessageId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var audioProgressFraction by remember { mutableFloatStateOf(0f) }

    fun stopAudioPlayback() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        playingMessageId = null
        audioProgressFraction = 0f
    }

    fun toggleAudioPlayback(msg: ChatMessageEntity) {
        val path = msg.mediaPath ?: return
        if (playingMessageId == msg.messageId) {
            stopAudioPlayback()
            return
        }
        stopAudioPlayback()
        try {
            val playbackFile = ChatMediaStorage.prepareEphemeralPlaybackFile(context, path, msg.fileName)
            val dataSourcePath = playbackFile?.absolutePath ?: path
            val mp = MediaPlayer().apply {
                setDataSource(dataSourcePath)
                prepare()
                start()
                setOnCompletionListener {
                    stopAudioPlayback()
                }
            }
            mediaPlayer = mp
            playingMessageId = msg.messageId
            audioProgressFraction = 0f
        } catch (_: Exception) {
            onShowMessage("Unable to play audio clip")
        }
    }

    fun seekAudioPlayback(msgId: String, fraction: Float) {
        if (playingMessageId != msgId) return
        val mp = mediaPlayer ?: return
        val dur = runCatching { mp.duration }.getOrDefault(0)
        if (dur > 0) {
            runCatching { mp.seekTo((dur * fraction.coerceIn(0f, 1f)).toInt()) }
            audioProgressFraction = fraction
        }
    }

    LaunchedEffect(playingMessageId) {
        while (playingMessageId != null) {
            val mp = mediaPlayer
            if (mp != null) {
                val dur = runCatching { mp.duration }.getOrDefault(0)
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                if (dur > 0) {
                    audioProgressFraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                }
            }
            delay(180L)
        }
    }

    // Sample live microphone amplitude every 60ms while recording for real-time voice waveform
    LaunchedEffect(isRecordingVoice, mediaRecorder) {
        if (!isRecordingVoice) {
            recordingAmplitudes = List(22) { 0.14f }
            return@LaunchedEffect
        }
        while (isRecordingVoice) {
            val rawAmp = runCatching { mediaRecorder?.maxAmplitude ?: 0 }.getOrDefault(0)
            val normalized = (kotlin.math.sqrt((rawAmp.coerceIn(0, 32767) / 32767.0)).toFloat())
                .coerceIn(0.14f, 1.0f)
            recordingAmplitudes = recordingAmplitudes.drop(1) + normalized
            delay(65L)
        }
    }

    fun startVoiceRecording(pttHold: Boolean) {
        if (isRecordingVoice) return
        try {
            val file = ChatMediaStorage.createVoiceNoteFile(context, peerId = friend.friendDeviceId)
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96_000)
                setAudioSamplingRate(44_100)
                setOutputFile(file.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            activeVoiceFile = file
            recordingSeconds = 0L
            recordingAmplitudes = List(22) { 0.16f }
            isPttHoldMode = pttHold
            isRecordingVoice = true
        } catch (_: Exception) {
            onShowMessage("Unable to start voice recorder")
        }
    }

    fun finishVoiceRecording(send: Boolean) {
        if (!isRecordingVoice && mediaRecorder == null) return
        val file = activeVoiceFile
        val secs = recordingSeconds.coerceAtLeast(1L)
        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        mediaRecorder = null
        isRecordingVoice = false
        isPttHoldMode = false
        activeVoiceFile = null
        recordingAmplitudes = List(22) { 0.14f }
        if (send && file != null && file.exists() && file.length() > 0) {
            onSendMedia(file, ChatMessageType.VOICE_NOTE, "audio/mp4", "", false, secs, 0L)
        } else if (file != null) {
            file.delete()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecording(pttHold = false) else onShowMessage("Microphone permission needed for voice notes")
    }

    // Zero-permission Android Photo Picker (Images, GIFs & Videos -> opens Pre-Send Confirmation Sheet!)
    val visualPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
            val isVideo = mime.startsWith("video/")
            val fallbackExt = when {
                mime.equals("image/gif", ignoreCase = true) -> "gif"
                isVideo -> "mp4"
                else -> "jpg"
            }
            val copied = ChatMediaStorage.copyUriToPrivateFile(context, uri, fallbackExt, peerId = friend.friendDeviceId)
            if (copied != null) {
                draftCaption = ""
                draftViewOnce = false
                draftViewOnceTimerSeconds = 0L
                pendingDraft = PendingMediaDraft(
                    file = copied.first,
                    type = if (isVideo) ChatMessageType.VIDEO else ChatMessageType.IMAGE,
                    mime = mime,
                    displayName = copied.second,
                    sizeBytes = copied.third
                )
            }
        }
    }

    // Zero-permission SAF picker for Audio tracks -> routes to Pre-Send sheet for View-Once/Timer!
    val audioDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "audio/mpeg"
            val copied = ChatMediaStorage.copyUriToPrivateFile(context, uri, "mp3", peerId = friend.friendDeviceId)
            if (copied != null) {
                draftCaption = ""
                draftViewOnce = false
                draftViewOnceTimerSeconds = 0L
                pendingDraft = PendingMediaDraft(
                    file = copied.first,
                    type = ChatMessageType.AUDIO,
                    mime = mime,
                    displayName = copied.second,
                    sizeBytes = copied.third
                )
            }
        }
    }

    // Zero-permission SAF picker for ANY File/Document/APK -> routes to Pre-Send sheet for One-Click/Timer!
    val fileDocLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
            val copied = ChatMediaStorage.copyUriToPrivateFile(context, uri, "bin", peerId = friend.friendDeviceId)
            if (copied != null) {
                draftCaption = ""
                draftViewOnce = false
                draftViewOnceTimerSeconds = 0L
                pendingDraft = PendingMediaDraft(
                    file = copied.first,
                    type = ChatMessageType.FILE,
                    mime = mime,
                    displayName = copied.second,
                    sizeBytes = copied.third
                )
            }
        }
    }

    // Runtime foreground location permission launcher (requested ONLY when user taps Location)
    val locationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            showLocationPicker = true
        } else {
            onShowMessage("Location permission is needed to share your location")
        }
    }

    fun openLocationPickerWithPermission() {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine || hasCoarse) {
            showLocationPicker = true
        } else {
            locationPermLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    // Unified In-App CameraX Photo & Video Capture Dialog -> routes directly to Pre-Send Preview!
    if (showInAppCamera) {
        InAppCameraDialog(
            peerId = friend.friendDeviceId,
            onCaptured = { file, type, mime, dur ->
                showInAppCamera = false
                draftCaption = ""
                draftViewOnce = false
                draftViewOnceTimerSeconds = 0L
                pendingDraft = PendingMediaDraft(
                    file = file,
                    type = type,
                    mime = mime,
                    displayName = file.name,
                    sizeBytes = file.length(),
                    durationSeconds = dur
                )
            },
            onDismiss = { showInAppCamera = false }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            onTypingChanged(false)
            stopAudioPlayback()
            if (isRecordingVoice) finishVoiceRecording(send = false)
        }
    }

    LaunchedEffect(isRecordingVoice) {
        while (isRecordingVoice) {
            delay(1000L)
            recordingSeconds++
        }
    }

    LaunchedEffect(messages.size, isPeerTyping) {
        if (messages.isNotEmpty() && !inSelectionMode) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    BackHandler {
        when {
            inSelectionMode -> selectedMessageIds = emptySet()
            viewingMessage != null -> {
                val m = viewingMessage!!
                viewingMessage = null
                if (m.isViewOnce && !m.isOutgoing) onConsumeViewOnce(m.messageId)
            }
            pendingDraft != null -> {
                pendingDraft?.file?.delete()
                pendingDraft = null
            }
            else -> onBack()
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Delete ${selectedMessageIds.size} message(s)?") },
            text = {
                Text(
                    text = "Selected messages and their local attachments will be permanently removed from this device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteMessages(selectedMessageIds.toList())
                        selectedMessageIds = emptySet()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // One-Click Expiring File / Audio OK Confirmation Dialog
    pendingOneClickFileMessage?.let { oneClickMsg ->
        AlertDialog(
            onDismissRequest = { pendingOneClickFileMessage = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            icon = { Icon(Icons.Filled.LooksOne, contentDescription = null, tint = Color(0xFFF59E0B)) },
            title = { Text("Open One-Click File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = oneClickMsg.fileName ?: "Attachment",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Tap OK to open this file now. Once opened, it will immediately show \"This file is expired\" and be automatically deleted from this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingOneClickFileMessage = null
                        val opened = ChatMediaStorage.openWithSupportedApp(
                            context = context,
                            filePath = oneClickMsg.mediaPath,
                            mimeType = oneClickMsg.mediaMime
                        )
                        if (!opened) {
                            onShowMessage("No installed app can open this file — marked expired")
                        }
                        onConsumeOneClickFile(oneClickMsg.messageId, oneClickMsg.viewOnceDurationSeconds)
                    },
                    modifier = Modifier.testTag("confirm_open_one_click_file_button")
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingOneClickFileMessage = null }) { Text("Cancel") }
            }
        )
    }

    var showZoomedPeerAvatar by remember { mutableStateOf(false) }

    if (showZoomedPeerAvatar) {
        FullscreenAvatarViewerDialog(
            username = friend.username,
            deviceId = friend.friendDeviceId,
            onDismiss = { showZoomedPeerAvatar = false }
        )
    }

    // Peer Profile Sheet split into Media vs Files tabs + Customize Theme shortcut
    if (showSharedProfileSheet) {
        var profileTabIndex by remember { mutableIntStateOf(0) }
        val visualItems = remember(sharedMedia) {
            sharedMedia.filter {
                it.messageType == ChatMessageType.IMAGE.name || it.messageType == ChatMessageType.VIDEO.name
            }
        }
        val fileItems = remember(sharedMedia) {
            sharedMedia.filter {
                it.messageType == ChatMessageType.FILE.name ||
                    it.messageType == ChatMessageType.AUDIO.name ||
                    it.messageType == ChatMessageType.VOICE_NOTE.name
            }
        }
        ModalBottomSheet(
            onDismissRequest = { showSharedProfileSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { showZoomedPeerAvatar = true }
                            .testTag("chat_profile_sheet_avatar")
                    ) {
                        OurCallAvatar(
                            username = friend.username,
                            deviceId = friend.friendDeviceId,
                            isOnline = isOnline,
                            size = 64.dp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(friend.username, style = MaterialTheme.typography.titleLarge)
                        Text(
                            text = if (isOnline) "Online • Direct E2EE" else "Offline • Private Local Chat",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Tap photo to zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            showSharedProfileSheet = false
                            onOpenThemeSettings()
                        },
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Filled.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Theme")
                    }
                }

                TabRow(
                    selectedTabIndex = profileTabIndex,
                    containerColor = Color.Transparent
                ) {
                    Tab(
                        selected = profileTabIndex == 0,
                        onClick = { profileTabIndex = 0 },
                        text = { Text("Media (${visualItems.size})") }
                    )
                    Tab(
                        selected = profileTabIndex == 1,
                        onClick = { profileTabIndex = 1 },
                        text = { Text("Files (${fileItems.size})") }
                    )
                }

                if (profileTabIndex == 0) {
                    if (visualItems.isEmpty()) {
                        Text(
                            text = "No shared photos, GIFs, or videos yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp)
                        ) {
                            items(visualItems, key = { it.messageId }) { item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .aspectRatio(1f)
                                        .clickable {
                                            showSharedProfileSheet = false
                                            viewingMessage = item
                                        }
                                ) {
                                    if (item.messageType == ChatMessageType.IMAGE.name && !item.mediaPath.isNullOrBlank()) {
                                        val bmp = remember(item.mediaPath) {
                                            OurCallBitmapCache.getThumbnail(item.mediaPath, sampleSize = 4)
                                        }
                                        if (bmp != null) {
                                            Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        }
                                    } else {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(Icons.Filled.Videocam, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (fileItems.isEmpty()) {
                        Text(
                            text = "No shared documents or audio files yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 24.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(fileItems, key = { it.messageId }) { item ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val opened = ChatMediaStorage.openWithSupportedApp(
                                                context = context,
                                                filePath = item.mediaPath,
                                                mimeType = item.mediaMime
                                            )
                                            if (!opened) onShowMessage("No installed app can open this file")
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (item.messageType == ChatMessageType.AUDIO.name || item.messageType == ChatMessageType.VOICE_NOTE.name) {
                                                Icons.Filled.MusicNote
                                            } else Icons.Filled.InsertDriveFile,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = item.fileName ?: item.messageType,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = ChatMediaStorage.formatBytes(item.fileSizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = "Open file",
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Attachment Picker Bottom Sheet
    if (showAttachSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAttachSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachOption(Icons.Filled.PhotoCamera, "Camera") {
                        showAttachSheet = false
                        showInAppCamera = true
                    }
                    AttachOption(Icons.Filled.Image, "Photo/GIF") {
                        showAttachSheet = false
                        visualPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                    AttachOption(Icons.Filled.Videocam, "Video") {
                        showAttachSheet = false
                        visualPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    AttachOption(Icons.Filled.AudioFile, "Audio") {
                        showAttachSheet = false
                        audioDocLauncher.launch(arrayOf("audio/*"))
                    }
                    AttachOption(Icons.Filled.InsertDriveFile, "File") {
                        showAttachSheet = false
                        fileDocLauncher.launch(arrayOf("*/*"))
                    }
                    AttachOption(
                        icon = Icons.Filled.LocationOn,
                        label = "Location",
                        testTag = "attach_location_option"
                    ) {
                        showAttachSheet = false
                        openLocationPickerWithPermission()
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    if (showLocationPicker) {
        LocationPickerDialog(
            peerUsername = friend.username,
            currentFix = currentLocationFix,
            isProviderEnabled = isLocationProviderEnabled,
            onAcquireTracking = onAcquireLocationPreview,
            onReleaseTracking = onReleaseLocationPreview,
            onRefreshFix = onRefreshLocationFix,
            onSendCurrentLocation = onSendCurrentLocation,
            onStartLiveLocation = onStartLiveLocation,
            onDismiss = { showLocationPicker = false }
        )
    }

    val viewingLocationMsg = viewingLocationMessageId?.let { id ->
        messages.firstOrNull { it.messageId == id }
    }
    if (viewingLocationMsg != null) {
        val hasLocPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        LiveLocationFullScreenDialog(
            message = viewingLocationMsg,
            peerUsername = friend.username,
            myCurrentFix = currentLocationFix,
            hasLocationPermission = hasLocPerm,
            onAcquireTracking = onAcquireLocationPreview,
            onReleaseTracking = onReleaseLocationPreview,
            onStopSharing = onStopLiveLocation,
            onShareMyLiveLocation = { openLocationPickerWithPermission() },
            onDismiss = { viewingLocationMessageId = null }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val horizontalSafeInsets = WindowInsets.displayCutout
            .only(WindowInsetsSides.Horizontal)
            .union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Horizontal))
        val composerBottomInsets = WindowInsets.navigationBars
            .union(WindowInsets.navigationBarsIgnoringVisibility)
            .union(WindowInsets.ime)
            .only(WindowInsetsSides.Bottom)

        OurCallWallpaperCanvas(modifier = Modifier.fillMaxSize())

        val density = androidx.compose.ui.platform.LocalDensity.current
        val imeBottomPx = WindowInsets.ime.getBottom(density)
        LaunchedEffect(imeBottomPx) {
            if (imeBottomPx > 0 && messages.isNotEmpty() && !inSelectionMode) {
                listState.animateScrollToItem(messages.lastIndex)
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Top Bar (compact in landscape so messages & keyboard keep ample space)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .windowInsetsPadding(horizontalSafeInsets)
            ) {
                if (!isLandscape) {
                    CustomAppStatusRow()
                }
                if (inSelectionMode) {
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        navigationIcon = {
                            IconButton(onClick = { selectedMessageIds = emptySet() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                            }
                        },
                        title = {
                            Text(
                                text = "${selectedMessageIds.size} selected",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        },
                        actions = {
                            IconButton(
                                onClick = {
                                    val allIds = messages.map { it.messageId }.toSet()
                                    selectedMessageIds = if (selectedMessageIds.size == allIds.size) emptySet() else allIds
                                }
                            ) {
                                Icon(Icons.Filled.SelectAll, contentDescription = "Select all messages")
                            }
                            IconButton(onClick = { showDeleteConfirm = true }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete selected messages",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    )
                } else {
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer
                        ),
                        navigationIcon = {
                            IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back_button")) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                        title = {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSharedProfileSheet = true },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OurCallAvatar(
                                    username = friend.username,
                                    deviceId = friend.friendDeviceId,
                                    isOnline = isOnline,
                                    size = if (isLandscape) 32.dp else 38.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = friend.username,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = when {
                                            isPeerTyping -> "typing…"
                                            isOnline -> "Online"
                                            else -> "Last seen ${timeFmt.format(Date(friend.lastSeenAt))}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isPeerTyping || isOnline) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = onVideoCall) {
                                Icon(Icons.Filled.Videocam, contentDescription = "Video call", tint = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = onVoiceCall) {
                                Icon(Icons.Filled.Call, contentDescription = "Voice call", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    )
                }
            }

            // Messages List (automatically resizes cleanly above composer, 3-button nav bar, gesture pill & IME)
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(horizontalSafeInsets),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.messageId }) { msg ->
                    val isSelected = msg.messageId in selectedMessageIds
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                else Color.Transparent
                            )
                            .combinedClickable(
                                onClick = {
                                    if (inSelectionMode) {
                                        selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                    }
                                },
                                onLongClick = {
                                    selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                }
                            )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (inSelectionMode) {
                                Icon(
                                    imageVector = if (isSelected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(end = 6.dp)
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (msg.messageType == ChatMessageType.CALL_LOG.name) {
                                    InlineCallLogPill(msg = msg, timeFmt = timeFmt)
                                } else {
                                    ChatBubbleItem(
                                        msg = msg,
                                        peerUsername = friend.username,
                                        progress = transferProgress[msg.messageId],
                                        isPlayingAudio = playingMessageId == msg.messageId,
                                        audioProgress = if (playingMessageId == msg.messageId) audioProgressFraction else 0f,
                                        timeFmt = timeFmt,
                                        onOpenMedia = {
                                            if (inSelectionMode) {
                                                selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                            } else if (msg.isViewOnce && msg.isViewed) {
                                                onShowMessage("This file is expired")
                                            } else if (msg.isViewOnce && !msg.isOutgoing && (msg.messageType == ChatMessageType.FILE.name || msg.messageType == ChatMessageType.AUDIO.name)) {
                                                pendingOneClickFileMessage = msg
                                            } else if (msg.messageType == ChatMessageType.FILE.name) {
                                                val opened = ChatMediaStorage.openWithSupportedApp(
                                                    context = context,
                                                    filePath = msg.mediaPath,
                                                    mimeType = msg.mediaMime
                                                )
                                                if (!opened) viewingMessage = msg
                                            } else {
                                                viewingMessage = msg
                                            }
                                        },
                                        onOpenExternalFile = {
                                            if (msg.isViewOnce && msg.isViewed) {
                                                onShowMessage("This file is expired")
                                            } else if (msg.isViewOnce && !msg.isOutgoing) {
                                                pendingOneClickFileMessage = msg
                                            } else {
                                                val opened = ChatMediaStorage.openWithSupportedApp(
                                                    context = context,
                                                    filePath = msg.mediaPath,
                                                    mimeType = msg.mediaMime
                                                )
                                                if (!opened) onShowMessage("No installed app can open this file")
                                            }
                                        },
                                        onToggleAudio = {
                                            if (msg.isViewOnce && msg.isViewed) {
                                                onShowMessage("This file is expired")
                                            } else if (msg.isViewOnce && !msg.isOutgoing) {
                                                pendingOneClickFileMessage = msg
                                            } else {
                                                toggleAudioPlayback(msg)
                                            }
                                        },
                                        onSeekAudio = { frac -> seekAudioPlayback(msg.messageId, frac) },
                                        onCancelTransfer = { onCancelTransfer(msg.messageId) },
                                        onOpenLocation = {
                                            if (inSelectionMode) {
                                                selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                            } else {
                                                viewingLocationMessageId = msg.messageId
                                            }
                                        },
                                        onStopLiveLocation = { onStopLiveLocation(msg.messageId) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (isPeerTyping) {
                    item(key = "typing_dots") {
                        BouncingTypingBubble()
                    }
                }
            }

            // Bottom Composer Bar: ALWAYS respects 3-button nav bar, gesture nav bar, soft keyboard & landscape cutouts
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(horizontalSafeInsets)
                        .windowInsetsPadding(composerBottomInsets)
                ) {
                    // Unified composer Row so chat_voice_record_button NEVER unmounts during long-press PTT!
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isRecordingVoice) {
                            IconButton(
                                onClick = { finishVoiceRecording(send = false) },
                                modifier = Modifier.testTag("chat_voice_cancel_button")
                            ) {
                                Icon(Icons.Filled.Delete, contentDescription = "Cancel recording", tint = CallCrimsonDark)
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(CallCrimsonDark)
                                    )
                                    Text(
                                        text = formatDuration(recordingSeconds),
                                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    // Live real-time voice waveform matching audio playback visualizer
                                    Row(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(26.dp),
                                        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        recordingAmplitudes.forEachIndexed { idx, amp ->
                                            val barHeight = (5f + amp * 20f).dp
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(barHeight)
                                                    .clip(RoundedCornerShape(50))
                                                    .background(
                                                        if (amp > 0.28f || idx >= recordingAmplitudes.size - 4) OnlinePulseGreen
                                                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                                    )
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (isPttHoldMode) "Release" else "Live",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = OnlinePulseGreen
                                    )
                                }
                            }
                        } else {
                            IconButton(
                                onClick = { showAttachSheet = true },
                                modifier = Modifier.testTag("chat_attach_button")
                            ) {
                                Icon(Icons.Filled.AttachFile, contentDescription = "Attach media or file", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }

                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(24.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(vertical = 8.dp)
                                    ) {
                                        if (draftText.isEmpty()) {
                                            Text("Message", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        BasicTextField(
                                            value = draftText,
                                            onValueChange = { next ->
                                                draftText = next
                                                onTypingChanged(next.isNotBlank())
                                            },
                                            maxLines = 4,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("chat_message_input")
                                        )
                                    }
                                    IconButton(
                                        onClick = { showInAppCamera = true },
                                        modifier = Modifier
                                            .size(38.dp)
                                            .testTag("chat_camera_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PhotoCamera,
                                            contentDescription = "Open camera for photo or video",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (!isRecordingVoice && draftText.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable {
                                        val toSend = draftText
                                        draftText = ""
                                        onTypingChanged(false)
                                        onSendText(toSend)
                                    }
                                    .testTag("chat_send_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = MaterialTheme.colorScheme.onPrimary)
                            }
                        } else {
                            // Permanently mounted during both idle & recording so long-press NEVER hides or cancels!
                            val recordBg = when {
                                isRecordingVoice && isPttHoldMode -> CallCrimsonDark
                                isRecordingVoice -> OnlinePulseGreen
                                else -> MaterialTheme.colorScheme.primary
                            }
                            val recordTint = if (isRecordingVoice) Color.White else MaterialTheme.colorScheme.onPrimary
                            Box(
                                modifier = Modifier
                                    .size(if (isRecordingVoice && isPttHoldMode) 52.dp else 48.dp)
                                    .clip(CircleShape)
                                    .background(recordBg)
                                    .pointerInput(Unit) {
                                        detectTapGestures(
                                            onTap = {
                                                if (isRecordingVoice) {
                                                    finishVoiceRecording(send = true)
                                                } else {
                                                    val granted = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (granted) startVoiceRecording(pttHold = false)
                                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                }
                                            },
                                            onLongPress = {
                                                if (!isRecordingVoice) {
                                                    val granted = ContextCompat.checkSelfPermission(
                                                        context,
                                                        Manifest.permission.RECORD_AUDIO
                                                    ) == PackageManager.PERMISSION_GRANTED
                                                    if (granted) startVoiceRecording(pttHold = true)
                                                    else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                                }
                                            },
                                            onPress = {
                                                val released = tryAwaitRelease()
                                                if (released && isRecordingVoice && isPttHoldMode) {
                                                    finishVoiceRecording(send = true)
                                                }
                                            }
                                        )
                                    }
                                    .testTag("chat_voice_record_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isRecordingVoice && !isPttHoldMode) Icons.AutoMirrored.Filled.Send else Icons.Filled.Mic,
                                    contentDescription = if (isRecordingVoice) "Send voice note" else "Tap or hold to record voice note",
                                    tint = recordTint
                                )
                            }
                        }
                    }
                }
            }
        }

        // Pre-Send Media Confirmation Sheet (NEVER auto-sends on capture or selection!)
        pendingDraft?.let { draft ->
            PreSendMediaOverlay(
                draft = draft,
                caption = draftCaption,
                isViewOnce = draftViewOnce,
                viewOnceTimerSeconds = draftViewOnceTimerSeconds,
                onCaptionChange = { draftCaption = it },
                onViewOnceChange = { enabled ->
                    draftViewOnce = enabled
                    if (!enabled) draftViewOnceTimerSeconds = 0L
                },
                onViewOnceTimerChange = { draftViewOnceTimerSeconds = it },
                onCancel = {
                    draft.file.delete()
                    pendingDraft = null
                },
                onConfirmSend = {
                    onSendMedia(
                        draft.file,
                        draft.type,
                        draft.mime,
                        draftCaption.trim(),
                        draftViewOnce,
                        draft.durationSeconds,
                        if (draftViewOnce) draftViewOnceTimerSeconds else 0L
                    )
                    pendingDraft = null
                }
            )
        }

        // Full-Screen In-App Media Viewer (Pinch-Zoom Image / Animated GIF / Video + Timed View-Once Countdown)
        viewingMessage?.let { msg ->
            InAppMediaViewerOverlay(
                message = msg,
                onSaveToGallery = {
                    val file = msg.mediaPath?.let { File(it) }
                    if (file != null && file.exists()) {
                        val saved = ChatMediaStorage.saveFileToPublicGallery(
                            context = context,
                            file = file,
                            mimeType = msg.mediaMime ?: "application/octet-stream"
                        )
                        onShowMessage(if (saved) "Saved to Gallery" else "Could not save file")
                    }
                },
                onOpenExternal = {
                    val opened = ChatMediaStorage.openWithSupportedApp(context, msg.mediaPath, msg.mediaMime)
                    if (!opened) onShowMessage("No installed app can open this file")
                },
                onClose = {
                    viewingMessage = null
                    if (msg.isViewOnce && !msg.isOutgoing) {
                        onConsumeViewOnce(msg.messageId)
                    }
                }
            )
        }
    }
}

@Composable
private fun AnimatedGifView(
    path: String,
    modifier: Modifier = Modifier,
    scaleType: ImageView.ScaleType = ImageView.ScaleType.CENTER_CROP
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        AndroidView(
            factory = { ctx ->
                ImageView(ctx).apply {
                    this.scaleType = scaleType
                    runCatching {
                        val bytes = ChatMediaStorage.readDecryptedBytes(ctx, path)
                        val source = if (bytes != null) {
                            ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes))
                        } else {
                            ImageDecoder.createSource(File(path))
                        }
                        val drawable = ImageDecoder.decodeDrawable(source)
                        setImageDrawable(drawable)
                        if (drawable is AnimatedImageDrawable) {
                            drawable.start()
                        }
                    }
                }
            },
            modifier = modifier
        )
    } else {
        val bmp = remember(path) { OurCallBitmapCache.getThumbnail(path, sampleSize = 2) }
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "GIF",
                contentScale = if (scaleType == ImageView.ScaleType.FIT_CENTER) ContentScale.Fit else ContentScale.Crop,
                modifier = modifier
            )
        }
    }
}

@Composable
private fun AttachOption(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
        }
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun InlineCallLogPill(
    msg: ChatMessageEntity,
    timeFmt: SimpleDateFormat
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (msg.callType == CallType.VIDEO.name) Icons.Filled.Videocam else Icons.Filled.Call,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Column {
                    Text(
                        text = "${msg.textContent}${if (msg.durationSeconds > 0) " • ${formatDuration(msg.durationSeconds)}" else ""}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        val endStr = if (msg.callEndAt > msg.createdAt) " – ${timeFmt.format(Date(msg.callEndAt))}" else ""
                        Text(
                            text = "${timeFmt.format(Date(msg.createdAt))}$endStr",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (msg.isOutgoing && msg.deliveryStatus == ChatDeliveryStatus.WAITING_FOR_ONLINE.name) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = "Pending delivery",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                modifier = Modifier
                                    .size(13.dp)
                                    .testTag("pending_call_clock_icon")
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleItem(
    msg: ChatMessageEntity,
    peerUsername: String,
    progress: Float?,
    isPlayingAudio: Boolean,
    audioProgress: Float,
    timeFmt: SimpleDateFormat,
    onOpenMedia: () -> Unit,
    onOpenExternalFile: () -> Unit,
    onToggleAudio: () -> Unit,
    onSeekAudio: (Float) -> Unit,
    onCancelTransfer: () -> Unit,
    onOpenLocation: () -> Unit = {},
    onStopLiveLocation: () -> Unit = {}
) {
    val bubbleColor = if (msg.isOutgoing) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val textColor = if (msg.isOutgoing) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val align = if (msg.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = align) {
        Surface(
            color = bubbleColor,
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (msg.isOutgoing) 16.dp else 4.dp,
                bottomEnd = if (msg.isOutgoing) 4.dp else 16.dp
            ),
            modifier = Modifier.widthIn(min = 104.dp, max = 304.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                when {
                    msg.messageType == ChatMessageType.IMAGE.name || msg.messageType == ChatMessageType.VIDEO.name -> {
                        if (msg.isViewOnce) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.25f))
                                    .clickable(enabled = !msg.isViewed, onClick = onOpenMedia)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (msg.isViewed) Icons.Filled.VisibilityOff else Icons.Filled.LooksOne,
                                    contentDescription = null,
                                    tint = if (msg.isViewed) textColor.copy(alpha = 0.5f) else Color(0xFFF59E0B)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = when {
                                            msg.isViewed -> "This file is expired"
                                            msg.messageType == ChatMessageType.VIDEO.name -> "View-Once Video"
                                            else -> "View-Once Photo"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (msg.isViewed) textColor.copy(alpha = 0.55f) else textColor
                                    )
                                    if (!msg.isViewed && msg.viewOnceDurationSeconds >= 2L) {
                                        Text(
                                            text = "Auto-closes in ${SelfDestructTimerUtil.formatDurationShort(msg.viewOnceDurationSeconds)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFF59E0B)
                                        )
                                    }
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.35f))
                                    .clickable(onClick = onOpenMedia),
                                contentAlignment = Alignment.Center
                            ) {
                                val path = msg.mediaPath
                                val isGif = msg.mediaMime.equals("image/gif", ignoreCase = true) ||
                                    path?.endsWith(".gif", ignoreCase = true) == true
                                if (msg.messageType == ChatMessageType.IMAGE.name && !path.isNullOrBlank()) {
                                    if (isGif) {
                                        AnimatedGifView(path = path, modifier = Modifier.fillMaxSize())
                                    } else {
                                        val bmp = remember(path) {
                                            OurCallBitmapCache.getThumbnail(path, sampleSize = 2)
                                        }
                                        if (bmp != null) {
                                            Image(bitmap = bmp, contentDescription = "Shared photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        }
                                    }
                                    if (isGif) {
                                        Surface(
                                            color = Color.Black.copy(alpha = 0.65f),
                                            shape = RoundedCornerShape(6.dp),
                                            modifier = Modifier
                                                .align(Alignment.TopStart)
                                                .padding(8.dp)
                                        ) {
                                            Text("GIF", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                                        }
                                    }
                                } else {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play video", tint = Color.White, modifier = Modifier.size(44.dp))
                                }

                                if (progress != null) {
                                    TransferSpinnerBadge(progress = progress, onCancel = onCancelTransfer)
                                }
                            }
                        }
                        if (msg.textContent.isNotBlank()) {
                            Text(msg.textContent, style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }

                    // Dedicated Voice Note bubble (waveform + mic badge)
                    msg.isVoiceNote || msg.messageType == ChatMessageType.VOICE_NOTE.name -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                                    .clickable(onClick = onToggleAudio),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlayingAudio) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlayingAudio) "Pause voice note" else "Play voice note",
                                    tint = textColor
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.height(20.dp)
                                ) {
                                    val heights = listOf(8, 14, 18, 10, 16, 20, 12, 15, 9, 17, 13, 10, 16, 11)
                                    heights.forEachIndexed { i, h ->
                                        val activeBar = isPlayingAudio && (i.toFloat() / heights.size) <= audioProgress
                                        Box(
                                            modifier = Modifier
                                                .width(3.dp)
                                                .height(h.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(if (activeBar) OnlinePulseGreen else textColor.copy(alpha = 0.65f))
                                        )
                                    }
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(12.dp))
                                    Text(
                                        text = if (msg.durationSeconds > 0) formatDuration(msg.durationSeconds) else "Voice note",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = textColor.copy(alpha = 0.8f)
                                    )
                                }
                            }
                            if (progress != null) {
                                TransferSpinnerBadge(progress = progress, onCancel = onCancelTransfer)
                            }
                        }
                    }

                    // Separate Audio Track Card (supports View-Once / One-Click expiring & normal scrubber)
                    msg.messageType == ChatMessageType.AUDIO.name -> {
                        if (msg.isViewOnce) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.Black.copy(alpha = 0.24f))
                                    .clickable(enabled = !msg.isViewed, onClick = onOpenMedia)
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (msg.isViewed) Icons.Filled.VisibilityOff else Icons.Filled.LooksOne,
                                    contentDescription = null,
                                    tint = if (msg.isViewed) textColor.copy(alpha = 0.5f) else Color(0xFFF59E0B)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (msg.isViewed) "This file is expired" else (msg.fileName ?: "One-Click Audio"),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (msg.isViewed) textColor.copy(alpha = 0.55f) else textColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!msg.isViewed) {
                                        Text(
                                            text = buildString {
                                                append("One-Click Audio • ${ChatMediaStorage.formatBytes(msg.fileSizeBytes)}")
                                                if (msg.viewOnceDurationSeconds >= 2L) {
                                                    append(" • ${SelfDestructTimerUtil.formatDurationShort(msg.viewOnceDurationSeconds)}")
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFF59E0B)
                                        )
                                    }
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                                            .clickable(onClick = onToggleAudio),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isPlayingAudio) Icons.Filled.Pause else Icons.Filled.MusicNote,
                                            contentDescription = "Play audio track",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = msg.fileName ?: "Audio Track",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = textColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = ChatMediaStorage.formatBytes(msg.fileSizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textColor.copy(alpha = 0.72f)
                                        )
                                    }
                                    IconButton(onClick = onOpenExternalFile, modifier = Modifier.size(34.dp)) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = "Open audio externally",
                                            tint = textColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Slider(
                                    value = audioProgress,
                                    onValueChange = onSeekAudio,
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(24.dp)
                                )
                            }
                        }
                        if (msg.textContent.isNotBlank()) {
                            Text(msg.textContent, style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }

                    // Generic File Card (supports One-Click Expiring Files & normal files)
                    msg.messageType == ChatMessageType.FILE.name -> {
                        val isExpiredOneClick = msg.isViewOnce && msg.isViewed
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = 0.22f))
                                .clickable(enabled = !isExpiredOneClick, onClick = onOpenMedia)
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = when {
                                    isExpiredOneClick -> Icons.Filled.VisibilityOff
                                    msg.isViewOnce -> Icons.Filled.LooksOne
                                    else -> Icons.Filled.InsertDriveFile
                                },
                                contentDescription = null,
                                tint = when {
                                    isExpiredOneClick -> textColor.copy(alpha = 0.5f)
                                    msg.isViewOnce -> Color(0xFFF59E0B)
                                    else -> OnlinePulseGreen
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isExpiredOneClick) "This file is expired" else (msg.fileName ?: "Attachment"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isExpiredOneClick) textColor.copy(alpha = 0.55f) else textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!isExpiredOneClick) {
                                    Text(
                                        text = if (msg.isViewOnce) {
                                            buildString {
                                                append("One-Click File • ${ChatMediaStorage.formatBytes(msg.fileSizeBytes)} • Tap to open")
                                                if (msg.viewOnceDurationSeconds >= 2L) {
                                                    append(" (${SelfDestructTimerUtil.formatDurationShort(msg.viewOnceDurationSeconds)})")
                                                }
                                            }
                                        } else {
                                            "${ChatMediaStorage.formatBytes(msg.fileSizeBytes)} • Tap to open"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (msg.isViewOnce) Color(0xFFF59E0B) else textColor.copy(alpha = 0.72f)
                                    )
                                }
                            }
                            if (!isExpiredOneClick && progress == null) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = "Open file",
                                    tint = textColor.copy(alpha = 0.75f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (msg.textContent.isNotBlank()) {
                            Text(msg.textContent, style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }

                    // WhatsApp-style Location & Live Location Bubble Card (Free Satellite preview)
                    msg.messageType == ChatMessageType.LOCATION.name || msg.messageType == ChatMessageType.LIVE_LOCATION.name -> {
                        val loc = remember(msg.textContent) {
                            com.example.location.LocationMessagePayload.fromJson(msg.textContent)
                        }
                        if (loc != null) {
                            var nowTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
                            LaunchedEffect(loc.isLive, loc.isStopped, loc.expiresAt) {
                                if (loc.isLive && !loc.isStopped) {
                                    while (true) {
                                        nowTick = System.currentTimeMillis()
                                        kotlinx.coroutines.delay(5_000L)
                                    }
                                }
                            }
                            val isLiveNow = loc.isLiveActive(nowTick)
                            val pinLabel = if (msg.isOutgoing) "You" else peerUsername

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenLocation)
                                    .testTag("chat_location_card_${msg.messageId}"),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(148.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            width = 1.dp,
                                            color = if (isLiveNow) OnlinePulseGreen.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                ) {
                                    com.example.ui.components.FreeSlippyMap(
                                        centerLatitude = loc.latitude,
                                        centerLongitude = loc.longitude,
                                        zoom = 15.6f,
                                        layer = com.example.ui.components.FreeMapLayer.SATELLITE,
                                        markers = listOf(
                                            com.example.ui.components.MapPinMarker(
                                                id = msg.messageId,
                                                latitude = loc.latitude,
                                                longitude = loc.longitude,
                                                label = pinLabel,
                                                accentColor = if (isLiveNow) OnlinePulseGreen else Color(0xFFF59E0B),
                                                isLivePulsing = isLiveNow
                                            )
                                        ),
                                        interactive = false,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    // Top badge (LIVE countdown or Pinned Location)
                                    Surface(
                                        color = if (isLiveNow) Color(0xD80A2B1F) else Color.Black.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(if (isLiveNow) OnlinePulseGreen else Color(0xFFF59E0B))
                                            )
                                            Text(
                                                text = when {
                                                    isLiveNow -> "LIVE • ${com.example.location.LocationGeoUtils.formatRemainingTime(loc.remainingMillis(nowTick))}"
                                                    loc.isLive -> "Live location ended"
                                                    else -> "Location"
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = Color.White
                                            )
                                        }
                                    }
                                    Surface(
                                        color = Color.Black.copy(alpha = 0.65f),
                                        shape = RoundedCornerShape(6.dp),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(8.dp)
                                    ) {
                                        Text(
                                            text = "Tap map",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (loc.isLive) Icons.Filled.ShareLocation else Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = if (isLiveNow) OnlinePulseGreen else textColor.copy(alpha = 0.8f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = when {
                                                isLiveNow -> if (msg.isOutgoing) "Sharing live location" else "$peerUsername's live location"
                                                loc.isLive -> "Live location ended"
                                                else -> "Shared location"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = textColor
                                        )
                                        Text(
                                            text = if (loc.isLive) {
                                                com.example.location.LocationGeoUtils.formatRelativeUpdated(loc.updatedAt, nowTick)
                                            } else {
                                                com.example.location.LocationGeoUtils.formatCoordinates(loc.latitude, loc.longitude)
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = textColor.copy(alpha = 0.72f)
                                        )
                                    }
                                }

                                if (loc.caption.isNotBlank()) {
                                    Text(loc.caption, style = MaterialTheme.typography.bodyMedium, color = textColor)
                                }

                                if (msg.isOutgoing && isLiveNow) {
                                    Surface(
                                        color = CallCrimsonDark.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, CallCrimsonDark.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                            .clickable(onClick = onStopLiveLocation)
                                            .testTag("chat_stop_live_location_${msg.messageId}")
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 8.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Filled.StopCircle,
                                                contentDescription = null,
                                                tint = CallCrimsonDark,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Stop sharing",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = CallCrimsonDark
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Text("Location", style = MaterialTheme.typography.bodyMedium, color = textColor)
                        }
                    }

                    else -> {
                        Text(msg.textContent, style = MaterialTheme.typography.bodyMedium, color = textColor)
                    }
                }

                // Live Uploading Progress Bar when actively sending queued/live media/files
                if (msg.isOutgoing && (progress != null || (msg.deliveryStatus == ChatDeliveryStatus.SENDING.name && msg.messageType != ChatMessageType.TEXT.name && msg.messageType != ChatMessageType.LOCATION.name && msg.messageType != ChatMessageType.LIVE_LOCATION.name))) {
                    val pct = ((progress ?: 0.05f) * 100f).toInt().coerceIn(1, 99)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.22f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Uploading… $pct%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = OnlinePulseGreen
                            )
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelSmall,
                                color = CallCrimsonDark,
                                modifier = Modifier.clickable(onClick = onCancelTransfer)
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (progress ?: 0.05f).coerceIn(0f, 1f) },
                            color = OnlinePulseGreen,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(50))
                        )
                    }
                }

                // Footer row: timestamp and WhatsApp-style clock / delivery ticks
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = timeFmt.format(Date(msg.createdAt)),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = textColor.copy(alpha = 0.68f)
                    )
                    if (msg.isOutgoing) {
                        when (msg.deliveryStatus) {
                            ChatDeliveryStatus.WAITING_FOR_ONLINE.name,
                            ChatDeliveryStatus.SENDING.name -> {
                                Icon(
                                    imageVector = Icons.Filled.Schedule,
                                    contentDescription = "Pending",
                                    tint = textColor.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .size(13.dp)
                                        .testTag("pending_message_clock_icon")
                                )
                            }
                            ChatDeliveryStatus.DELIVERED.name -> {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = "Delivered",
                                    tint = OnlinePulseGreen,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            else -> {
                                Icon(
                                    imageVector = Icons.Filled.Done,
                                    contentDescription = "Sent",
                                    tint = textColor.copy(alpha = 0.68f),
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferSpinnerBadge(progress: Float, onCancel: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(onClick = onCancel),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            color = OnlinePulseGreen,
            strokeWidth = 3.dp,
            modifier = Modifier.size(38.dp)
        )
        Icon(Icons.Filled.Close, contentDescription = "Cancel transfer", tint = Color.White, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun BouncingTypingBubble() {
    val infinite = rememberInfiniteTransition(label = "typing_bounce")
    val d1 by infinite.animateFloat(0f, -6f, infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "d1")
    val d2 by infinite.animateFloat(0f, -6f, infiniteRepeatable(tween(420, delayMillis = 120, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "d2")
    val d3 by infinite.animateFloat(0f, -6f, infiniteRepeatable(tween(420, delayMillis = 240, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "d3")

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf(d1, d2, d3).forEach { offsetY ->
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .graphicsLayer { translationY = offsetY }
                        .clip(CircleShape)
                        .background(OnlinePulseGreen)
                )
            }
        }
    }
}

@Composable
private fun PreSendMediaOverlay(
    draft: PendingMediaDraft,
    caption: String,
    isViewOnce: Boolean,
    viewOnceTimerSeconds: Long,
    onCaptionChange: (String) -> Unit,
    onViewOnceChange: (Boolean) -> Unit,
    onViewOnceTimerChange: (Long) -> Unit,
    onCancel: () -> Unit,
    onConfirmSend: () -> Unit
) {
    Surface(
        color = Color.Black,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
        ) {
            CustomAppStatusRow(contentColor = Color.White)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White)
                }
                Text("Preview before sending", style = MaterialTheme.typography.titleMedium, color = Color.White)
                Spacer(Modifier.size(48.dp))
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                when (draft.type) {
                    ChatMessageType.IMAGE -> {
                        val isGif = draft.mime.equals("image/gif", ignoreCase = true) ||
                            draft.file.extension.equals("gif", ignoreCase = true)
                        if (isGif) {
                            AnimatedGifView(
                                path = draft.file.absolutePath,
                                scaleType = ImageView.ScaleType.FIT_CENTER,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            val ctx = LocalContext.current
                            val bmp = remember(draft.file.absolutePath) {
                                runCatching {
                                    val bytes = ChatMediaStorage.readDecryptedBytes(ctx, draft.file)
                                    if (bytes != null) {
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    } else {
                                        BitmapFactory.decodeFile(draft.file.absolutePath)?.asImageBitmap()
                                    }
                                }.getOrNull()
                            }
                            if (bmp != null) {
                                Image(bitmap = bmp, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                    ChatMessageType.VIDEO -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Videocam, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(56.dp))
                            Text(draft.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(ChatMediaStorage.formatBytes(draft.sizeBytes), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    ChatMessageType.AUDIO, ChatMessageType.VOICE_NOTE -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(56.dp))
                            Text(draft.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(ChatMediaStorage.formatBytes(draft.sizeBytes), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    else -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(56.dp))
                            Text(draft.displayName, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(ChatMediaStorage.formatBytes(draft.sizeBytes), color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // View-Once / One-Click & Custom Timer Picker (2, 5, 10, 30, Custom + S/M/H)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                SelfDestructTimerPicker(
                    isViewOnce = isViewOnce,
                    onViewOnceChanged = onViewOnceChange,
                    timerSeconds = viewOnceTimerSeconds,
                    onTimerSecondsChanged = onViewOnceTimerChange,
                    isFileItem = draft.type == ChatMessageType.FILE || draft.type == ChatMessageType.AUDIO,
                    darkOverlayStyle = true
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = onCaptionChange,
                    placeholder = { Text("Add a caption…", color = Color.White.copy(alpha = 0.6f)) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onConfirmSend,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("confirm_send_media_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send media")
                }
            }
        }
    }
}

@Composable
private fun InAppMediaViewerOverlay(
    message: ChatMessageEntity,
    onSaveToGallery: () -> Unit,
    onOpenExternal: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current

    // Enforce FLAG_SECURE ONLY while viewing View-Once media and clear cleanly on close
    DisposableEffect(message.messageId, message.isViewOnce) {
        val activity = context as? Activity
        if (message.isViewOnce) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            if (message.isViewOnce) {
                activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    val hasAutoTimer = message.isViewOnce &&
        !message.isOutgoing &&
        message.viewOnceDurationSeconds >= SelfDestructTimerUtil.MIN_TIMER_SECONDS
    var remainingSeconds by remember(message.messageId) {
        mutableLongStateOf(message.viewOnceDurationSeconds)
    }

    LaunchedEffect(message.messageId, hasAutoTimer) {
        if (hasAutoTimer) {
            var left = message.viewOnceDurationSeconds
            remainingSeconds = left
            while (left > 0L) {
                delay(1000L)
                left--
                remainingSeconds = left
            }
            onClose()
        }
    }

    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            CustomAppStatusRow(contentColor = Color.White)
            if (hasAutoTimer && message.viewOnceDurationSeconds > 0L) {
                val frac = (remainingSeconds.toFloat() / message.viewOnceDurationSeconds.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    color = Color(0xFFF59E0B),
                    trackColor = Color.White.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "Close viewer", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (message.isViewOnce) "View Once (Protected)" else (message.fileName ?: "Media"),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasAutoTimer) {
                        Text(
                            text = "Closes automatically in ${SelfDestructTimerUtil.formatCountdownClock(remainingSeconds)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFF59E0B)
                        )
                    }
                }
                if (hasAutoTimer) {
                    Surface(
                        color = Color(0xFFF59E0B).copy(alpha = 0.22f),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.65f), RoundedCornerShape(50))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Filled.Timer, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(14.dp))
                            Text(
                                text = SelfDestructTimerUtil.formatCountdownClock(remainingSeconds),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                color = Color(0xFFFDE68A)
                            )
                        }
                    }
                } else if (!message.isViewOnce) {
                    Row {
                        IconButton(onClick = onOpenExternal) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open with external app", tint = Color.White)
                        }
                        IconButton(onClick = onSaveToGallery) {
                            Icon(Icons.Filled.Download, contentDescription = "Save to Gallery", tint = OnlinePulseGreen)
                        }
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val path = message.mediaPath
                when {
                    path.isNullOrBlank() || !File(path).exists() -> {
                        Text("Media unavailable", color = Color.White.copy(alpha = 0.7f))
                    }
                    message.messageType == ChatMessageType.IMAGE.name -> {
                        val isGif = message.mediaMime.equals("image/gif", ignoreCase = true) ||
                            path.endsWith(".gif", ignoreCase = true)
                        if (isGif) {
                            AnimatedGifView(
                                path = path,
                                scaleType = ImageView.ScaleType.FIT_CENTER,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            val ctx = LocalContext.current
                            val bmp = remember(path) {
                                runCatching {
                                    val bytes = ChatMediaStorage.readDecryptedBytes(ctx, path)
                                    if (bytes != null) {
                                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                    } else {
                                        BitmapFactory.decodeFile(path)?.asImageBitmap()
                                    }
                                }.getOrNull()
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Zoomable image",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                scale = (scale * zoom).coerceIn(1f, 4.5f)
                                                if (scale > 1f) {
                                                    offsetX += pan.x
                                                    offsetY += pan.y
                                                } else {
                                                    offsetX = 0f
                                                    offsetY = 0f
                                                }
                                            }
                                        }
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                            translationX = offsetX
                                            translationY = offsetY
                                        }
                                )
                            }
                        }
                    }
                    message.messageType == ChatMessageType.VIDEO.name -> {
                        AndroidView(
                            factory = { ctx ->
                                val playbackPath = ChatMediaStorage.prepareEphemeralPlaybackFile(ctx, path, message.fileName)?.absolutePath ?: path
                                VideoView(ctx).apply {
                                    setVideoPath(playbackPath)
                                    val controller = MediaController(ctx)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    start()
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    else -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(56.dp))
                            Text(message.fileName ?: "File", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            Text(ChatMediaStorage.formatBytes(message.fileSizeBytes), color = Color.White.copy(alpha = 0.7f))
                            Button(onClick = onOpenExternal, shape = RoundedCornerShape(50)) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Open with Supported App")
                            }
                        }
                    }
                }
            }
        }
    }
}
