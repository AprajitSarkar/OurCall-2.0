package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.content.MediaType
import androidx.compose.foundation.content.ReceiveContentListener
import androidx.compose.foundation.content.TransferableContent
import androidx.compose.foundation.content.consume
import androidx.compose.foundation.content.contentReceiver
import androidx.compose.foundation.content.hasMediaType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.LooksOne
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import com.example.backup.BackupOperationPhase
import com.example.backup.BackupUiState
import com.example.backup.EncryptedBackupManager
import com.example.backup.InspectedBackupHeader
import com.example.chat.ChatMediaStorage
import com.example.data.local.CallType
import com.example.data.local.ChatDeliveryStatus
import com.example.data.local.ChatMessageEntity
import com.example.data.local.ChatMessageType
import com.example.data.local.FriendEntity
import com.example.ui.components.CreateEncryptedBackupDialog
import com.example.ui.components.CustomAppStatusRow
import com.example.ui.components.EmojiReactionMoreSheet
import com.example.ui.components.FullscreenAvatarViewerDialog
import com.example.ui.components.HairlineDivider
import com.example.ui.components.LinkifiedChatText
import com.example.ui.components.MessageReactionBadge
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.OurCallBitmapCache
import com.example.ui.components.PeerChatBackupProgressDialog
import com.example.ui.components.ReactionActionRow
import com.example.ui.components.ReactionPickerBar
import com.example.ui.components.RestoreEncryptedBackupDialog
import com.example.ui.components.SelfDestructTimerPicker
import com.example.ui.components.SelfDestructTimerUtil
import com.example.ui.components.parseMessageReactions
import com.example.p2p.PeerPresenceState
import com.example.ui.theme.CallCrimsonDark
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.OurCallWallpaperCanvas
import com.example.ui.theme.PresenceAwayAmber
import com.example.ui.theme.ReadReceiptBlue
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

private sealed interface ChatTimelineItem {
    val key: String

    data class Message(val msg: ChatMessageEntity) : ChatTimelineItem {
        override val key: String get() = msg.messageId
    }

    data class CallEndedMarker(
        override val key: String,
        val startAt: Long,
        val endAt: Long,
        val callType: String?
    ) : ChatTimelineItem
}

private fun buildChatTimelineItems(messages: List<ChatMessageEntity>): List<ChatTimelineItem> {
    if (messages.isEmpty()) return emptyList()
    val result = ArrayList<ChatTimelineItem>(messages.size + 4)
    var i = 0
    while (i < messages.size) {
        val msg = messages[i]
        result.add(ChatTimelineItem.Message(msg))
        if (msg.messageType == ChatMessageType.CALL_LOG.name && msg.callEndAt > msg.createdAt) {
            val nextMessages = mutableListOf<ChatMessageEntity>()
            var j = i + 1
            while (j < messages.size && messages[j].messageType != ChatMessageType.CALL_LOG.name) {
                nextMessages.add(messages[j])
                j++
            }
            if (nextMessages.isNotEmpty()) {
                val duringCall = nextMessages.filter { it.createdAt <= msg.callEndAt }
                val afterCall = nextMessages.filter { it.createdAt > msg.callEndAt }
                duringCall.forEach { result.add(ChatTimelineItem.Message(it)) }
                result.add(
                    ChatTimelineItem.CallEndedMarker(
                        key = "call_ended_${msg.messageId}",
                        startAt = msg.createdAt,
                        endAt = msg.callEndAt,
                        callType = msg.callType
                    )
                )
                afterCall.forEach { result.add(ChatTimelineItem.Message(it)) }
                i = j
                continue
            }
        }
        i++
    }
    return result
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    friend: FriendEntity,
    isOnline: Boolean,
    isPeerTyping: Boolean,
    peerPresenceState: PeerPresenceState = if (isOnline) PeerPresenceState.ONLINE else PeerPresenceState.OFFLINE,
    messages: List<ChatMessageEntity>,
    sharedMedia: List<ChatMessageEntity>,
    transferProgress: Map<String, Float>,
    onBack: () -> Unit,
    onVoiceCall: () -> Unit,
    onVideoCall: () -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onSendText: (text: String, replyToMessageId: String?, replyToSender: String?, replyToPreview: String?) -> Unit,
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
    backupState: BackupUiState = BackupUiState(),
    onInspectBackupZip: suspend (Uri) -> Result<InspectedBackupHeader> = { Result.failure(IllegalStateException("Unavailable")) },
    onStartPeerChatBackup: (password: String, lockToThisDevice: Boolean) -> Unit = { _, _ -> },
    onStartPeerChatRestore: (uri: Uri, password: String) -> Unit = { _, _ -> },
    onCancelBackupOperation: () -> Unit = {},
    onResetBackupState: () -> Unit = {},
    onOpenBackupFolder: () -> Unit = {},
    onShareBackupZip: (Uri, String) -> Unit = { _, _ -> },
    myDeviceId: String = "",
    onToggleReaction: (messageId: String, emoji: String) -> Unit = { _, _ -> },
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val draftState = rememberTextFieldState()
    val hasDraftText by remember { derivedStateOf { draftState.text.isNotBlank() } }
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
    var showProfileMoreMenu by remember { mutableStateOf(false) }
    var showPeerBackupDialog by remember { mutableStateOf(false) }
    var showPeerBackupProgressDialog by remember { mutableStateOf(false) }
    var inspectedPeerRestoreHeader by remember { mutableStateOf<InspectedBackupHeader?>(null) }
    var peerRestoreInspectError by remember { mutableStateOf<String?>(null) }

    // Multi-select message deletion & separate single-message emoji reaction state
    var selectedMessageIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var reactingMessageId by remember { mutableStateOf<String?>(null) }
    var reactingAnchorBounds by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    val rowBoundsMap = remember { mutableMapOf<String, Pair<Float, Float>>() }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var reactionMoreSheetMessageId by remember { mutableStateOf<String?>(null) }
    val inSelectionMode = selectedMessageIds.isNotEmpty()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(reactingMessageId) {
        val id = reactingMessageId
        reactingAnchorBounds = if (id == null) null else rowBoundsMap[id]
    }

    // WhatsApp-style Reply state & jump-to-highlight pulse
    val uiScope = rememberCoroutineScope()
    var replyTarget by remember { mutableStateOf<ChatMessageEntity?>(null) }
    var highlightedMessageId by remember { mutableStateOf<String?>(null) }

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

    // Helper: import a clipboard/IME/drag-drop image, GIF, or video URI into encrypted storage -> Pre-Send Preview
    fun importMediaUriToPreview(
        uri: Uri,
        hintMime: String? = null,
        holdTransferable: TransferableContent? = null,
        sourceLabel: String = "clipboard"
    ) {
        uiScope.launch {
            val result = withContext(Dispatchers.IO) {
                val resolvedMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                    ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                    ?: hintMime?.takeIf { it.isNotBlank() }
                    ?: "image/png"
                val isVideo = resolvedMime.startsWith("video/")
                val fallbackExt = when {
                    resolvedMime.equals("image/gif", ignoreCase = true) -> "gif"
                    resolvedMime.equals("image/webp", ignoreCase = true) -> "webp"
                    resolvedMime.equals("image/png", ignoreCase = true) -> "png"
                    isVideo -> "mp4"
                    else -> "jpg"
                }
                val copied = ChatMediaStorage.copyUriToPrivateFile(
                    context = context,
                    uri = uri,
                    fallbackExt = fallbackExt,
                    peerId = friend.friendDeviceId
                )
                // Keep reference alive until copy completes so IME InputContentInfo permissions remain valid
                holdTransferable?.let { Unit }
                if (copied != null) {
                    Triple(copied, resolvedMime, isVideo)
                } else {
                    null
                }
            }
            if (result != null) {
                val (copied, resolvedMime, isVideo) = result
                draftCaption = ""
                draftViewOnce = false
                draftViewOnceTimerSeconds = 0L
                pendingDraft = PendingMediaDraft(
                    file = copied.first,
                    type = if (isVideo) ChatMessageType.VIDEO else ChatMessageType.IMAGE,
                    mime = resolvedMime,
                    displayName = copied.second,
                    sizeBytes = copied.third
                )
            } else {
                onShowMessage("Could not load photo from $sourceLabel")
            }
        }
    }

    // Track clipboard image availability silently via primaryClipDescription (zero Android 12+ toast spam!)
    val clipboardManager = remember(context) {
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    }
    var hasClipboardImage by remember { mutableStateOf(false) }
    var dismissedClipboardHint by remember { mutableStateOf(false) }
    val lifecycleOwner = LocalLifecycleOwner.current

    fun refreshClipboardImageHint() {
        val desc = runCatching { clipboardManager?.primaryClipDescription }.getOrNull()
        val hasImg = desc != null && (
            desc.hasMimeType("image/*") ||
                desc.hasMimeType("image/png") ||
                desc.hasMimeType("image/jpeg") ||
                desc.hasMimeType("image/webp") ||
                desc.hasMimeType("image/gif")
            )
        hasClipboardImage = hasImg
        if (!hasImg) dismissedClipboardHint = false
    }

    DisposableEffect(clipboardManager, lifecycleOwner) {
        val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
            dismissedClipboardHint = false
            refreshClipboardImageHint()
        }
        runCatching { clipboardManager?.addPrimaryClipChangedListener(clipListener) }
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshClipboardImageHint()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        refreshClipboardImageHint()
        onDispose {
            runCatching { clipboardManager?.removePrimaryClipChangedListener(clipListener) }
            lifecycleOwner.lifecycle.removeObserver(obs)
        }
    }

    fun pastePhotoFromSystemClipboard(showEmptyToast: Boolean) {
        val clip: ClipData? = runCatching { clipboardManager?.primaryClip }.getOrNull()
        if (clip == null || clip.itemCount == 0) {
            if (showEmptyToast) onShowMessage("No photo found on your clipboard")
            return
        }
        val desc = clip.description
        val hintMime = (0 until (desc?.mimeTypeCount ?: 0))
            .mapNotNull { idx -> desc?.getMimeType(idx) }
            .firstOrNull { it.startsWith("image/") || it.startsWith("video/") }
        var matchedUri: Uri? = null
        for (i in 0 until clip.itemCount) {
            val u = clip.getItemAt(i)?.uri ?: continue
            val m = runCatching { context.contentResolver.getType(u) }.getOrNull() ?: hintMime
            if (m == null || m.startsWith("image/") || m.startsWith("video/") || m == "application/octet-stream") {
                matchedUri = u
                break
            }
        }
        if (matchedUri != null) {
            dismissedClipboardHint = true
            importMediaUriToPreview(matchedUri, hintMime = hintMime, sourceLabel = "clipboard")
        } else if (showEmptyToast) {
            onShowMessage("Clipboard does not contain a photo")
        }
    }

    // Typing indicator bridge for TextFieldState
    LaunchedEffect(draftState) {
        snapshotFlow { draftState.text.toString().isNotBlank() }
            .collect { isTyping -> onTypingChanged(isTyping) }
    }

    // ReceiveContentListener for Gboard / Samsung / SwiftKey clipboard images, GIFs & drag-and-drop
    @OptIn(ExperimentalFoundationApi::class)
    val mediaReceiveContentListener = remember(friend.friendDeviceId) {
        ReceiveContentListener { transferableContent ->
            if (!transferableContent.hasMediaType(MediaType.Image)) {
                return@ReceiveContentListener transferableContent
            }
            var handledAny = false
            val remaining = transferableContent.consume { item ->
                val uri = item.uri
                if (uri != null && !handledAny) {
                    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                        ?: run {
                            val d = transferableContent.clipMetadata.clipDescription
                            (0 until d.mimeTypeCount)
                                .map { d.getMimeType(it) }
                                .firstOrNull { it.startsWith("image/") || it.startsWith("video/") }
                        }
                    if (mime == null || mime.startsWith("image/") || mime.startsWith("video/") || mime == "application/octet-stream") {
                        handledAny = true
                        importMediaUriToPreview(
                            uri = uri,
                            hintMime = mime,
                            holdTransferable = transferableContent,
                            sourceLabel = "keyboard clipboard"
                        )
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            remaining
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

    val timelineItems = remember(messages) { buildChatTimelineItems(messages) }
    val reversedTimelineItems = remember(timelineItems) { timelineItems.asReversed() }
    val showScrollToBottom by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 1 || listState.firstVisibleItemScrollOffset > 180
        }
    }
    // With reverseLayout = true, opening ANY chat lands instantly at the latest message (index 0)
    // and NEVER jumps to top on keyboard resize or runs laggy auto-scroll animations on send/receive.
    // Wherever the user scrolls, the viewport stays right there unless they tap the jump-to-bottom button.

    BackHandler {
        when {
            reactingMessageId != null -> reactingMessageId = null
            inSelectionMode -> selectedMessageIds = emptySet()
            replyTarget != null -> replyTarget = null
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

    val peerBackupZipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            peerRestoreInspectError = null
            uiScope.launch {
                val res = onInspectBackupZip(uri)
                res.onSuccess { header ->
                    inspectedPeerRestoreHeader = header
                }.onFailure { err ->
                    peerRestoreInspectError = err.message ?: "Selected file is not a valid OurCall backup ZIP."
                }
            }
        }
    }

    if (showPeerBackupDialog) {
        CreateEncryptedBackupDialog(
            title = "Backup Chat: @${friend.username}",
            description = "Set a password to encrypt ONLY your messages, media files, and avatar for @${friend.username} into an AES-256-GCM protected ZIP inside Downloads/${EncryptedBackupManager.BACKUP_FOLDER_NAME}.",
            onDismiss = { showPeerBackupDialog = false },
            onConfirm = { password, lockToDevice ->
                showPeerBackupDialog = false
                showPeerBackupProgressDialog = true
                onStartPeerChatBackup(password, lockToDevice)
            }
        )
    }

    val pendingPeerRestore = inspectedPeerRestoreHeader
    if (pendingPeerRestore != null) {
        RestoreEncryptedBackupDialog(
            header = pendingPeerRestore,
            title = "Restore Chat: @${friend.username}",
            description = if (pendingPeerRestore.backupScope == "PEER_CHAT") {
                "Enter the backup password to decrypt and restore all messages and media into your chat with @${friend.username}. Other chats and settings won't be changed."
            } else {
                "This is a full backup ZIP. Enter its password to restore ONLY messages and media for @${friend.username} without touching other chats or settings."
            },
            onDismiss = { inspectedPeerRestoreHeader = null },
            onConfirm = { password ->
                val uri = pendingPeerRestore.uri
                inspectedPeerRestoreHeader = null
                showPeerBackupProgressDialog = true
                onStartPeerChatRestore(uri, password)
            }
        )
    }

    if (peerRestoreInspectError != null) {
        AlertDialog(
            onDismissRequest = { peerRestoreInspectError = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = { Text("Invalid Backup File") },
            text = { Text(peerRestoreInspectError.orEmpty()) },
            confirmButton = {
                Button(onClick = { peerRestoreInspectError = null }) { Text("OK") }
            }
        )
    }

    if (showPeerBackupProgressDialog &&
        (backupState.isRunning ||
            backupState.phase == BackupOperationPhase.COMPLETED ||
            backupState.phase == BackupOperationPhase.ERROR)
    ) {
        PeerChatBackupProgressDialog(
            peerUsername = friend.username,
            backupState = backupState,
            onCancelOperation = onCancelBackupOperation,
            onDismiss = {
                showPeerBackupProgressDialog = false
                onResetBackupState()
            },
            onOpenBackupFolder = onOpenBackupFolder,
            onShareBackupZip = onShareBackupZip
        )
    }

    // Peer Profile Sheet split into Media vs Files tabs + Theme + 3-dot Individual Chat Backup/Restore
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
            onDismissRequest = {
                showProfileMoreMenu = false
                showSharedProfileSheet = false
            },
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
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
                            isOnline = peerPresenceState != PeerPresenceState.OFFLINE,
                            presenceState = peerPresenceState,
                            size = 64.dp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(friend.username, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = when (peerPresenceState) {
                                PeerPresenceState.ONLINE -> "Online • Direct E2EE"
                                else -> "Last seen ${timeFmt.format(Date(friend.lastSeenAt))}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Filled.Palette, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Theme", maxLines = 1)
                    }
                    Box {
                        IconButton(
                            onClick = { showProfileMoreMenu = true },
                            modifier = Modifier.testTag("chat_profile_more_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More chat options",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = showProfileMoreMenu,
                            onDismissRequest = { showProfileMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Backup Chat") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Backup,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                enabled = !backupState.isRunning,
                                onClick = {
                                    showProfileMoreMenu = false
                                    showSharedProfileSheet = false
                                    showPeerBackupDialog = true
                                },
                                modifier = Modifier.testTag("peer_chat_backup_menu_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Restore Chat") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Restore,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                },
                                enabled = !backupState.isRunning,
                                onClick = {
                                    showProfileMoreMenu = false
                                    showSharedProfileSheet = false
                                    peerBackupZipPicker.launch(
                                        arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                                    )
                                },
                                modifier = Modifier.testTag("peer_chat_restore_menu_item")
                            )
                        }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Start
                ) {
                    Spacer(Modifier.width(24.dp))
                    AttachOption(
                        icon = Icons.Filled.ContentPaste,
                        label = "Clipboard",
                        testTag = "attach_clipboard_option"
                    ) {
                        showAttachSheet = false
                        pastePhotoFromSystemClipboard(showEmptyToast = true)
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
                            if (selectedMessageIds.size == 1) {
                                val singleSelected = messages.firstOrNull { it.messageId in selectedMessageIds }
                                if (singleSelected != null && singleSelected.messageType != ChatMessageType.CALL_LOG.name) {
                                    IconButton(
                                        onClick = {
                                            replyTarget = singleSelected
                                            selectedMessageIds = emptySet()
                                        },
                                        modifier = Modifier.testTag("chat_reply_selection_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Reply,
                                            contentDescription = "Reply to message",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                            val savableSelected = remember(messages, selectedMessageIds) {
                                messages.filter { msg ->
                                    msg.messageId in selectedMessageIds &&
                                        !msg.isViewOnce &&
                                        !msg.mediaPath.isNullOrBlank() &&
                                        (msg.messageType == ChatMessageType.IMAGE.name ||
                                            msg.messageType == ChatMessageType.VIDEO.name ||
                                            msg.messageType == ChatMessageType.AUDIO.name ||
                                            msg.messageType == ChatMessageType.FILE.name)
                                }
                            }
                            if (savableSelected.isNotEmpty()) {
                                IconButton(
                                    onClick = {
                                        val toSave = savableSelected
                                        selectedMessageIds = emptySet()
                                        uiScope.launch {
                                            val savedCount = withContext(Dispatchers.IO) {
                                                var okCount = 0
                                                toSave.forEach { m ->
                                                    val f = m.mediaPath?.let { File(it) }
                                                    if (f != null && f.exists()) {
                                                        val ok = ChatMediaStorage.saveFileToPublicGallery(
                                                            context = context,
                                                            file = f,
                                                            mimeType = m.mediaMime ?: "application/octet-stream"
                                                        )
                                                        if (ok) okCount++
                                                    }
                                                }
                                                okCount
                                            }
                                            val label = when {
                                                savedCount == 0 -> "Could not save selected media"
                                                toSave.size == 1 -> "Saved to Gallery"
                                                savedCount == toSave.size -> "Saved $savedCount items to Gallery"
                                                else -> "Saved $savedCount of ${toSave.size} items to Gallery"
                                            }
                                            onShowMessage(label)
                                        }
                                    },
                                    modifier = Modifier.testTag("chat_save_selected_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Download,
                                        contentDescription = "Save selected to gallery",
                                        tint = OnlinePulseGreen
                                    )
                                }
                            }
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
                                    isOnline = peerPresenceState != PeerPresenceState.OFFLINE,
                                    presenceState = peerPresenceState,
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
                                            peerPresenceState == PeerPresenceState.ONLINE -> "Online"
                                            else -> "Last seen ${timeFmt.format(Date(friend.lastSeenAt))}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isPeerTyping || peerPresenceState == PeerPresenceState.ONLINE) {
                                            OnlinePulseGreen
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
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

            // Messages List (reverseLayout = true opens instantly at the latest message with zero bounce!)
            var messageAreaTopPx by remember { mutableFloatStateOf(0f) }
            var messageAreaHeightPx by remember { mutableFloatStateOf(0f) }
            var reactionPopupHeightPx by remember { mutableIntStateOf(0) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(horizontalSafeInsets)
                    .onGloballyPositioned { coords ->
                        messageAreaTopPx = coords.positionInRoot().y
                        messageAreaHeightPx = coords.size.height.toFloat()
                    }
            ) {
                LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 42.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)
                ) {
                    items(reversedTimelineItems, key = { it.key }) { item ->
                    if (item is ChatTimelineItem.CallEndedMarker) {
                        InlineCallEndedPill(
                            startAt = item.startAt,
                            endAt = item.endAt,
                            callType = item.callType,
                            timeFmt = timeFmt
                        )
                        return@items
                    }
                    val msg = (item as ChatTimelineItem.Message).msg
                    val isSelected = msg.messageId in selectedMessageIds
                    val isReacting = !inSelectionMode && reactingMessageId == msg.messageId
                    val isHighlighted = highlightedMessageId == msg.messageId
                    val canSwipeReply = !inSelectionMode && msg.messageType != ChatMessageType.CALL_LOG.name
                    SwipeToReplyContainer(
                        enabled = canSwipeReply,
                        onReply = {
                            reactingMessageId = null
                            replyTarget = msg
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { coords ->
                                val topY = coords.positionInRoot().y
                                val bottomY = topY + coords.size.height
                                rowBoundsMap[msg.messageId] = topY to bottomY
                                if (reactingMessageId == msg.messageId) {
                                    val prev = reactingAnchorBounds
                                    if (prev == null || abs(prev.first - topY) > 1f || abs(prev.second - bottomY) > 1f) {
                                        reactingAnchorBounds = topY to bottomY
                                    }
                                }
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                when {
                                    isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                    isReacting -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    isHighlighted -> OnlinePulseGreen.copy(alpha = 0.20f)
                                    else -> Color.Transparent
                                }
                            )
                            .combinedClickable(
                                onClick = {
                                    when {
                                        reactingMessageId != null -> reactingMessageId = null
                                        inSelectionMode -> {
                                            selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                        }
                                    }
                                },
                                onLongClick = {
                                    if (inSelectionMode) {
                                        selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                    } else if (msg.messageType == ChatMessageType.CALL_LOG.name) {
                                        selectedMessageIds = setOf(msg.messageId)
                                    } else {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        reactingAnchorBounds = rowBoundsMap[msg.messageId]
                                        reactingMessageId = if (isReacting) null else msg.messageId
                                    }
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
                                        myDeviceId = myDeviceId,
                                        progress = transferProgress[msg.messageId],
                                        isPlayingAudio = playingMessageId == msg.messageId,
                                        audioProgress = if (playingMessageId == msg.messageId) audioProgressFraction else 0f,
                                        timeFmt = timeFmt,
                                        onOpenMedia = {
                                            if (reactingMessageId != null) {
                                                reactingMessageId = null
                                            } else if (inSelectionMode) {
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
                                            if (reactingMessageId != null) {
                                                reactingMessageId = null
                                            } else if (msg.isViewOnce && msg.isViewed) {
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
                                            if (reactingMessageId != null) {
                                                reactingMessageId = null
                                            } else if (msg.isViewOnce && msg.isViewed) {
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
                                            if (reactingMessageId != null) {
                                                reactingMessageId = null
                                            } else if (inSelectionMode) {
                                                selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                            } else {
                                                viewingLocationMessageId = msg.messageId
                                            }
                                        },
                                        onStopLiveLocation = { onStopLiveLocation(msg.messageId) },
                                        onTapReplyQuote = { targetId ->
                                            reactingMessageId = null
                                            val idx = reversedTimelineItems.indexOfFirst {
                                                it is ChatTimelineItem.Message && it.msg.messageId == targetId
                                            }
                                            if (idx >= 0) {
                                                uiScope.launch {
                                                    listState.animateScrollToItem(idx)
                                                    highlightedMessageId = targetId
                                                    delay(1300L)
                                                    if (highlightedMessageId == targetId) {
                                                        highlightedMessageId = null
                                                    }
                                                }
                                            } else {
                                                onShowMessage("Original message is no longer available")
                                            }
                                        },
                                        onTapReactionBadge = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            if (inSelectionMode) {
                                                selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                            } else {
                                                reactingAnchorBounds = rowBoundsMap[msg.messageId]
                                                reactingMessageId = if (isReacting) null else msg.messageId
                                            }
                                        },
                                        linksEnabled = !inSelectionMode && reactingMessageId == null,
                                        onPlainTextClick = {
                                            when {
                                                reactingMessageId != null -> reactingMessageId = null
                                                inSelectionMode -> {
                                                    selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                                }
                                            }
                                        },
                                        onLongClickMessage = {
                                            if (inSelectionMode) {
                                                selectedMessageIds = if (isSelected) selectedMessageIds - msg.messageId else selectedMessageIds + msg.messageId
                                            } else {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                reactingAnchorBounds = rowBoundsMap[msg.messageId]
                                                reactingMessageId = if (isReacting) null else msg.messageId
                                            }
                                        },
                                        onLinkError = onShowMessage
                                    )
                                }
                            }
                        }
                    }
                    }
                }

                // Floating WhatsApp-style emoji reaction bar + quick actions (completely separate from multi-select mode)
                val reactingMessage = if (!inSelectionMode && reactingMessageId != null) {
                    messages.firstOrNull {
                        it.messageId == reactingMessageId && it.messageType != ChatMessageType.CALL_LOG.name
                    }
                } else null
                val mySelectedReaction = remember(reactingMessage?.reactionsJson, myDeviceId) {
                    if (reactingMessage != null && myDeviceId.isNotBlank()) {
                        parseMessageReactions(reactingMessage.reactionsJson)[myDeviceId]
                    } else null
                }
                val densityForPopup = LocalDensity.current
                val popupGapPx = with(densityForPopup) { 8.dp.toPx() }
                val popupMarginPx = with(densityForPopup) { 8.dp.toPx() }
                val estPopupHeightPx = if (reactionPopupHeightPx > 0) reactionPopupHeightPx.toFloat() else with(densityForPopup) { 112.dp.toPx() }
                val anchorBounds = reactingAnchorBounds
                val popupOffsetYPx = if (anchorBounds != null && messageAreaHeightPx > 0f) {
                    val relTop = anchorBounds.first - messageAreaTopPx
                    val relBottom = anchorBounds.second - messageAreaTopPx
                    val aboveY = relTop - estPopupHeightPx - popupGapPx
                    val belowY = relBottom + popupGapPx
                    val maxValidY = (messageAreaHeightPx - estPopupHeightPx - popupMarginPx).coerceAtLeast(popupMarginPx)
                    when {
                        aboveY >= popupMarginPx -> aboveY
                        belowY + estPopupHeightPx <= messageAreaHeightPx - popupMarginPx -> belowY
                        else -> (relTop + (relBottom - relTop - estPopupHeightPx) * 0.5f).coerceIn(popupMarginPx, maxValidY)
                    }
                } else {
                    (messageAreaHeightPx * 0.4f).coerceAtLeast(popupMarginPx)
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = reactingMessage != null,
                    enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.86f, animationSpec = tween(170)),
                    exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.86f, animationSpec = tween(140)),
                    modifier = Modifier
                        .align(if (reactingMessage?.isOutgoing == true) Alignment.TopEnd else Alignment.TopStart)
                        .padding(horizontal = 10.dp)
                        .offset { IntOffset(0, popupOffsetYPx.roundToInt()) }
                        .onSizeChanged { reactionPopupHeightPx = it.height }
                ) {
                    val targetMsg = reactingMessage
                    if (targetMsg != null) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReactionPickerBar(
                                selectedEmoji = mySelectedReaction,
                                onSelectEmoji = { emoji ->
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onToggleReaction(targetMsg.messageId, emoji)
                                    reactingMessageId = null
                                },
                                onMoreClick = {
                                    reactionMoreSheetMessageId = targetMsg.messageId
                                }
                            )
                            ReactionActionRow(
                                onReply = {
                                    reactingMessageId = null
                                    replyTarget = targetMsg
                                },
                                onSelect = {
                                    reactingMessageId = null
                                    selectedMessageIds = setOf(targetMsg.messageId)
                                },
                                onDelete = {
                                    reactingMessageId = null
                                    selectedMessageIds = setOf(targetMsg.messageId)
                                    showDeleteConfirm = true
                                },
                                onDismiss = {
                                    reactingMessageId = null
                                }
                            )
                        }
                    }
                }

                val moreEmojiMsgId = reactionMoreSheetMessageId
                if (moreEmojiMsgId != null) {
                    val moreMsg = messages.firstOrNull { it.messageId == moreEmojiMsgId }
                    val moreMyEmoji = if (moreMsg != null && myDeviceId.isNotBlank()) {
                        parseMessageReactions(moreMsg.reactionsJson)[myDeviceId]
                    } else null
                    EmojiReactionMoreSheet(
                        selectedEmoji = moreMyEmoji,
                        onSelectEmoji = { emoji ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onToggleReaction(moreEmojiMsgId, emoji)
                            reactionMoreSheetMessageId = null
                            reactingMessageId = null
                        },
                        onDismiss = { reactionMoreSheetMessageId = null }
                    )
                }

                // Fixed overlay slot for typing bubble so messages NEVER shift/bounce up or down!
                androidx.compose.animation.AnimatedVisibility(
                    visible = isPeerTyping,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(150)),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, bottom = 6.dp)
                ) {
                    BouncingTypingBubble()
                }

                // WhatsApp-style floating scroll-to-bottom arrow button
                androidx.compose.animation.AnimatedVisibility(
                    visible = showScrollToBottom,
                    enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.78f, animationSpec = tween(180)),
                    exit = fadeOut(tween(140)) + scaleOut(targetScale = 0.78f, animationSpec = tween(150)),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 10.dp)
                ) {
                    Surface(
                        onClick = {
                            uiScope.launch { listState.animateScrollToItem(0) }
                        },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = 4.dp,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("chat_scroll_to_bottom_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Jump to latest message",
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            // Bottom Composer Bar: ALWAYS respects 3-button nav bar, gesture nav bar, soft keyboard & landscape cutouts
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(horizontalSafeInsets)
                        .windowInsetsPadding(composerBottomInsets)
                ) {
                    // Animated WhatsApp-style Reply Preview Bar
                    AnimatedVisibility(
                        visible = replyTarget != null && !isRecordingVoice,
                        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
                    ) {
                        val target = replyTarget
                        if (target != null) {
                            ReplyPreviewComposerBar(
                                senderLabel = if (target.isOutgoing) "You" else friend.username,
                                previewText = formatReplyPreview(target),
                                onCancel = { replyTarget = null }
                            )
                        }
                    }
                    // Smart 1-tap "Paste photo" pill shown silently when an image is on the clipboard
                    AnimatedVisibility(
                        visible = hasClipboardImage && !dismissedClipboardHint && !isRecordingVoice && replyTarget == null,
                        enter = expandVertically(tween(180)) + fadeIn(tween(160)),
                        exit = shrinkVertically(tween(150)) + fadeOut(tween(120))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = { pastePhotoFromSystemClipboard(showEmptyToast = true) },
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.testTag("chat_paste_clipboard_pill")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ContentPaste,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Paste photo from clipboard",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                            IconButton(
                                onClick = { dismissedClipboardHint = true },
                                modifier = Modifier.testTag("chat_dismiss_clipboard_pill")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss clipboard suggestion",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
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
                                        if (draftState.text.isEmpty()) {
                                            Text("Message", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        @OptIn(ExperimentalFoundationApi::class)
                                        BasicTextField(
                                            state = draftState,
                                            lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .contentReceiver(mediaReceiveContentListener)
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

                        if (!isRecordingVoice && hasDraftText) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                                    .clickable {
                                        val toSend = draftState.text.toString()
                                        val currentReply = replyTarget
                                        draftState.clearText()
                                        replyTarget = null
                                        onTypingChanged(false)
                                        onSendText(
                                            toSend,
                                            currentReply?.messageId,
                                            currentReply?.let { if (it.isOutgoing) "You" else friend.username },
                                            currentReply?.let { formatReplyPreview(it) }
                                        )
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

        // Full-Screen In-App Media Viewer (WhatsApp-style HorizontalPager swipe + Pinch-Zoom + Video + Timed View-Once)
        viewingMessage?.let { initialMsg ->
            val viewerMediaItems = remember(messages, initialMsg.messageId, initialMsg.isViewOnce) {
                if (initialMsg.isViewOnce ||
                    (initialMsg.messageType != ChatMessageType.IMAGE.name && initialMsg.messageType != ChatMessageType.VIDEO.name)
                ) {
                    listOf(initialMsg)
                } else {
                    val list = messages.filter { m ->
                        !m.isViewOnce &&
                            (m.messageType == ChatMessageType.IMAGE.name || m.messageType == ChatMessageType.VIDEO.name) &&
                            !m.mediaPath.isNullOrBlank() &&
                            File(m.mediaPath).exists()
                    }
                    if (list.any { it.messageId == initialMsg.messageId }) list else listOf(initialMsg)
                }
            }
            InAppMediaViewerOverlay(
                mediaItems = viewerMediaItems,
                initialMessageId = initialMsg.messageId,
                onSaveToGallery = { targetMsg ->
                    val file = targetMsg.mediaPath?.let { File(it) }
                    if (file != null && file.exists()) {
                        uiScope.launch {
                            val saved = withContext(Dispatchers.IO) {
                                ChatMediaStorage.saveFileToPublicGallery(
                                    context = context,
                                    file = file,
                                    mimeType = targetMsg.mediaMime ?: "application/octet-stream"
                                )
                            }
                            onShowMessage(if (saved) "Saved to Gallery" else "Could not save file")
                        }
                    }
                },
                onOpenExternal = { targetMsg ->
                    val opened = ChatMediaStorage.openWithSupportedApp(context, targetMsg.mediaPath, targetMsg.mediaMime)
                    if (!opened) onShowMessage("No installed app can open this file")
                },
                onClose = { closedMsg ->
                    viewingMessage = null
                    if (closedMsg.isViewOnce && !closedMsg.isOutgoing) {
                        onConsumeViewOnce(closedMsg.messageId)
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
                            text = "Started ${timeFmt.format(Date(msg.createdAt))}$endStr",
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
private fun InlineCallEndedPill(
    startAt: Long,
    endAt: Long,
    callType: String?,
    timeFmt: SimpleDateFormat
) {
    val label = if (callType == CallType.VIDEO.name) "Video call ended" else "Call ended"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .testTag("chat_call_ended_marker"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(50),
            modifier = Modifier.border(0.8.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CallEnd,
                    contentDescription = null,
                    tint = CallCrimsonDark,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "$label • ${timeFmt.format(Date(endAt))} (started ${timeFmt.format(Date(startAt))})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ChatBubbleItem(
    msg: ChatMessageEntity,
    peerUsername: String,
    myDeviceId: String = "",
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
    onStopLiveLocation: () -> Unit = {},
    onTapReplyQuote: (String) -> Unit = {},
    onTapReactionBadge: () -> Unit = {},
    linksEnabled: Boolean = true,
    onPlainTextClick: () -> Unit = {},
    onLongClickMessage: () -> Unit = {},
    onLinkError: (String) -> Unit = {}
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
    val horizontalAlign = if (msg.isOutgoing) Alignment.End else Alignment.Start
    val reactions = remember(msg.reactionsJson) { parseMessageReactions(msg.reactionsJson) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = horizontalAlign,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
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
                if (!msg.replyToMessageId.isNullOrBlank()) {
                    val quotedSender = msg.replyToSender?.takeIf { it.isNotBlank() } ?: peerUsername
                    val quotedPreview = msg.replyToPreview?.takeIf { it.isNotBlank() } ?: "Message"
                    ReplyQuoteCard(
                        senderLabel = quotedSender,
                        previewText = quotedPreview,
                        isOutgoingBubble = msg.isOutgoing,
                        onClick = { onTapReplyQuote(msg.replyToMessageId) }
                    )
                }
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
                            LinkifiedChatText(
                                text = msg.textContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor,
                                linksEnabled = linksEnabled,
                                onPlainTextClick = onPlainTextClick,
                                onLongClick = onLongClickMessage,
                                onLinkError = onLinkError
                            )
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
                            LinkifiedChatText(
                                text = msg.textContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor,
                                linksEnabled = linksEnabled,
                                onPlainTextClick = onPlainTextClick,
                                onLongClick = onLongClickMessage,
                                onLinkError = onLinkError
                            )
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
                            LinkifiedChatText(
                                text = msg.textContent,
                                style = MaterialTheme.typography.bodyMedium,
                                color = textColor,
                                linksEnabled = linksEnabled,
                                onPlainTextClick = onPlainTextClick,
                                onLongClick = onLongClickMessage,
                                onLinkError = onLinkError
                            )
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
                        LinkifiedChatText(
                            text = msg.textContent,
                            style = MaterialTheme.typography.bodyMedium,
                            color = textColor,
                            linksEnabled = linksEnabled,
                            onPlainTextClick = onPlainTextClick,
                            onLongClick = onLongClickMessage,
                            onLinkError = onLinkError
                        )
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
                            ChatDeliveryStatus.READ.name -> {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = "Read",
                                    tint = ReadReceiptBlue,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .testTag("message_read_tick_icon")
                                )
                            }
                            ChatDeliveryStatus.DELIVERED.name -> {
                                Icon(
                                    imageVector = Icons.Filled.DoneAll,
                                    contentDescription = "Delivered",
                                    tint = textColor.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .size(14.dp)
                                        .testTag("message_delivered_tick_icon")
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
        if (reactions.isNotEmpty()) {
            MessageReactionBadge(
                reactions = reactions,
                myDeviceId = myDeviceId,
                isOutgoing = msg.isOutgoing,
                onClick = onTapReactionBadge
            )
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
    mediaItems: List<ChatMessageEntity>,
    initialMessageId: String,
    onSaveToGallery: (ChatMessageEntity) -> Unit,
    onOpenExternal: (ChatMessageEntity) -> Unit,
    onClose: (ChatMessageEntity) -> Unit
) {
    val context = LocalContext.current
    val initialIndex = remember(mediaItems, initialMessageId) {
        mediaItems.indexOfFirst { it.messageId == initialMessageId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialIndex,
        pageCount = { mediaItems.size.coerceAtLeast(1) }
    )
    val message = mediaItems.getOrNull(pagerState.currentPage) ?: mediaItems.first()
    var isCurrentPageZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
    }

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
            onClose(message)
        }
    }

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
                IconButton(onClick = { onClose(message) }) {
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
                    } else if (mediaItems.size > 1) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${mediaItems.size} • Swipe to browse",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f)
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
                        IconButton(onClick = { onOpenExternal(message) }) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open with external app", tint = Color.White)
                        }
                        IconButton(onClick = { onSaveToGallery(message) }) {
                            Icon(Icons.Filled.Download, contentDescription = "Save to Gallery", tint = OnlinePulseGreen)
                        }
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }

            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !isCurrentPageZoomed && mediaItems.size > 1,
                beyondViewportPageCount = 1,
                key = { page -> mediaItems[page].messageId },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val pageMsg = mediaItems[page]
                val isCurrentPage = page == pagerState.currentPage
                var scale by remember(pageMsg.messageId) { mutableFloatStateOf(1f) }
                var offsetX by remember(pageMsg.messageId) { mutableFloatStateOf(0f) }
                var offsetY by remember(pageMsg.messageId) { mutableFloatStateOf(0f) }

                LaunchedEffect(isCurrentPage) {
                    if (!isCurrentPage && scale != 1f) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    }
                }

                LaunchedEffect(scale, isCurrentPage) {
                    if (isCurrentPage) {
                        isCurrentPageZoomed = scale > 1.02f
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    val path = pageMsg.mediaPath
                    when {
                        path.isNullOrBlank() || !File(path).exists() -> {
                            Text("Media unavailable", color = Color.White.copy(alpha = 0.7f))
                        }
                        pageMsg.messageType == ChatMessageType.IMAGE.name -> {
                            val isGif = pageMsg.mediaMime.equals("image/gif", ignoreCase = true) ||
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
                                            .pointerInput(pageMsg.messageId) {
                                                // Only consume drag when multi-touch pinching or already zoomed,
                                                // so single-finger horizontal swipes cleanly flip HorizontalPager pages!
                                                awaitEachGesture {
                                                    awaitFirstDown(requireUnconsumed = false)
                                                    do {
                                                        val event = awaitPointerEvent()
                                                        val pressedCount = event.changes.count { it.pressed }
                                                        if (pressedCount >= 2 || scale > 1.02f) {
                                                            val zoomChange = event.calculateZoom()
                                                            val panChange = event.calculatePan()
                                                            val nextScale = (scale * zoomChange).coerceIn(1f, 4.5f)
                                                            scale = nextScale
                                                            if (nextScale > 1.02f) {
                                                                offsetX += panChange.x
                                                                offsetY += panChange.y
                                                                event.changes.forEach { change ->
                                                                    if (change.positionChanged()) change.consume()
                                                                }
                                                            } else {
                                                                offsetX = 0f
                                                                offsetY = 0f
                                                            }
                                                        }
                                                    } while (event.changes.any { it.pressed })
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
                        pageMsg.messageType == ChatMessageType.VIDEO.name -> {
                            if (isCurrentPage) {
                                AndroidView(
                                    factory = { ctx ->
                                        val playbackPath = ChatMediaStorage.prepareEphemeralPlaybackFile(ctx, path, pageMsg.fileName)?.absolutePath ?: path
                                        VideoView(ctx).apply {
                                            setVideoPath(playbackPath)
                                            val controller = MediaController(ctx)
                                            controller.setAnchorView(this)
                                            setMediaController(controller)
                                            start()
                                        }
                                    },
                                    onRelease = { videoView ->
                                        runCatching { videoView.stopPlayback() }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = "Video",
                                    tint = Color.White.copy(alpha = 0.7f),
                                    modifier = Modifier.size(64.dp)
                                )
                            }
                        }
                        else -> {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(Icons.Filled.InsertDriveFile, contentDescription = null, tint = OnlinePulseGreen, modifier = Modifier.size(56.dp))
                                Text(pageMsg.fileName ?: "File", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                Text(ChatMediaStorage.formatBytes(pageMsg.fileSizeBytes), color = Color.White.copy(alpha = 0.7f))
                                Button(onClick = { onOpenExternal(pageMsg) }, shape = RoundedCornerShape(50)) {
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
}

private fun formatReplyPreview(msg: ChatMessageEntity): String {
    val cleanText = msg.textContent.trim()
    return when (msg.messageType) {
        ChatMessageType.TEXT.name -> cleanText.ifBlank { "Message" }
        ChatMessageType.IMAGE.name -> if (msg.isViewOnce) "View-once photo" else cleanText.ifBlank { "Photo" }
        ChatMessageType.VIDEO.name -> if (msg.isViewOnce) "View-once video" else cleanText.ifBlank { "Video" }
        ChatMessageType.VOICE_NOTE.name -> "Voice note"
        ChatMessageType.AUDIO.name -> msg.fileName?.takeIf { it.isNotBlank() } ?: "Audio"
        ChatMessageType.FILE.name -> msg.fileName?.takeIf { it.isNotBlank() } ?: "File"
        ChatMessageType.LOCATION.name -> "Location"
        ChatMessageType.LIVE_LOCATION.name -> "Live location"
        else -> cleanText.ifBlank { "Message" }
    }.take(120)
}

@Composable
private fun SwipeToReplyContainer(
    enabled: Boolean,
    onReply: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val offsetX = remember { Animatable(0f) }
    val thresholdPx = with(density) { 52.dp.toPx() }
    val maxDragPx = with(density) { 78.dp.toPx() }
    var triggeredHaptic by remember { mutableStateOf(false) }

    val dragProgress = (offsetX.value / thresholdPx).coerceIn(0f, 1f)

    Box(
        modifier = modifier.let { base ->
            if (!enabled) base
            else base.pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { change, dragAmount ->
                        if (dragAmount > 0f || offsetX.value > 0f) {
                            change.consume()
                            val next = (offsetX.value + dragAmount * 0.85f).coerceIn(0f, maxDragPx)
                            scope.launch { offsetX.snapTo(next) }
                            if (next >= thresholdPx && !triggeredHaptic) {
                                triggeredHaptic = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            } else if (next < thresholdPx * 0.85f) {
                                triggeredHaptic = false
                            }
                        }
                    },
                    onDragEnd = {
                        val shouldReply = offsetX.value >= thresholdPx
                        triggeredHaptic = false
                        scope.launch {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f)
                            )
                        }
                        if (shouldReply) onReply()
                    },
                    onDragCancel = {
                        triggeredHaptic = false
                        scope.launch {
                            offsetX.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 460f)
                            )
                        }
                    }
                )
            }
        }
    ) {
        if (offsetX.value > 4f) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 12.dp)
                    .size(34.dp)
                    .graphicsLayer {
                        val s = 0.55f + 0.45f * dragProgress
                        scaleX = s
                        scaleY = s
                        alpha = dragProgress
                    }
                    .clip(CircleShape)
                    .background(
                        if (dragProgress >= 0.99f) OnlinePulseGreen
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Reply,
                    contentDescription = "Reply",
                    tint = if (dragProgress >= 0.99f) Color(0xFF002410) else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
        ) {
            content()
        }
    }
}

@Composable
private fun ReplyPreviewComposerBar(
    senderLabel: String,
    previewText: String,
    onCancel: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 6.dp, top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
            .testTag("chat_reply_preview_bar"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(48.dp)
                .background(OnlinePulseGreen)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = senderLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = OnlinePulseGreen,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onCancel,
            modifier = Modifier.testTag("chat_reply_cancel_button")
        ) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Cancel reply",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun ReplyQuoteCard(
    senderLabel: String,
    previewText: String,
    isOutgoingBubble: Boolean,
    onClick: () -> Unit
) {
    val bg = if (isOutgoingBubble) Color.Black.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.08f)
    val accent = if (senderLabel == "You") OnlinePulseGreen else MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .testTag("chat_bubble_reply_quote"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(42.dp)
                .background(accent)
        )
        Column(
            modifier = Modifier
                .padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = senderLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = previewText,
                style = MaterialTheme.typography.bodySmall,
                color = if (isOutgoingBubble) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.76f)
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

