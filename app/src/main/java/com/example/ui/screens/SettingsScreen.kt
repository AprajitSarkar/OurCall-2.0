package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.SyncLock
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.backup.BackupUiState
import com.example.backup.InspectedBackupHeader
import com.example.chat.AvatarStore
import com.example.crypto.CryptoManager
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.FpsOption
import com.example.data.local.LocalProfileEntity
import com.example.data.local.ResolutionOption
import com.example.data.local.ThemeMode
import com.example.data.local.UserSettings
import com.example.diagnostics.AppDiagnosticsLogger
import com.example.p2p.RemoteUpdateSource
import com.example.p2p.RtdbPresenceStatus
import com.example.ui.components.CustomAppStatusRow
import com.example.ui.components.EncryptedBackupSettingsSection
import com.example.ui.components.HairlineDivider
import com.example.ui.components.OurCallAvatar
import com.example.ui.components.ProfilePhotoPickerHost
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import com.example.ui.theme.OurCallWallpaperCanvas
import com.example.update.GitHubUpdateManager
import com.example.update.UpdateUiState
import com.example.webrtc.CameraCapabilityHelper
import kotlin.math.roundToInt

/**
 * Clean native Signal/WhatsApp Settings with CustomAppStatusRow, non-wrapping FlowRow
 * Resolution & FPS chips for Camera and Screen Share defaults, Adaptive Bitrate,
 * Private Chat Media storage default, Privacy Shield, Discovery, and display Hz readout.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profile: LocalProfileEntity?,
    friendsCount: Int,
    callsCount: Int,
    maxRefreshRateHz: Float,
    settings: UserSettings,
    isAdmin: Boolean = false,
    onBack: () -> Unit,
    onPublicDiscoverableChanged: (Boolean) -> Unit,
    onSecureScreenChanged: (Boolean) -> Unit,
    onSaveChatMediaToGalleryChanged: (Boolean) -> Unit,
    onNoiseSuppressionChanged: (Boolean) -> Unit,
    onCameraResolutionChanged: (ResolutionOption) -> Unit,
    onCameraFpsChanged: (FpsOption) -> Unit,
    onScreenShareResolutionChanged: (ResolutionOption) -> Unit,
    onScreenShareFpsChanged: (FpsOption) -> Unit,
    onAdaptiveBitrateChanged: (Boolean) -> Unit,
    onThemeModeChanged: (ThemeMode) -> Unit,
    onThemePresetChanged: (AppThemePreset) -> Unit = {},
    onBackgroundStyleChanged: (AppBackgroundStyle) -> Unit = {},
    onSurfaceTransparencyChanged: (Float) -> Unit = {},
    updateState: UpdateUiState = UpdateUiState(),
    remoteUpdateSource: RemoteUpdateSource? = null,
    onUpdateGlobalSource: (String) -> Unit = {},
    onGithubRepoSlugChanged: (String) -> Unit = {},
    onAutoCheckUpdatesChanged: (Boolean) -> Unit = {},
    onCheckUpdatesNow: () -> Unit = {},
    onOpenUpdateScreen: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    onProfilePhotoSelected: (Uri) -> Unit = {},
    onProfilePhotoBitmapSelected: (Bitmap) -> Unit = {},
    onRemoveProfilePhoto: () -> Unit = {},
    backupState: BackupUiState = BackupUiState(),
    onInspectBackupZip: suspend (Uri) -> Result<InspectedBackupHeader> = { Result.failure(IllegalStateException()) },
    onStartEncryptedBackup: (String, Boolean) -> Unit = { _, _ -> },
    onStartEncryptedRestore: (Uri, String) -> Unit = { _, _ -> },
    onCancelBackupOperation: () -> Unit = {},
    onResetBackupState: () -> Unit = {},
    onOpenBackupFolder: () -> Unit = {},
    onShareBackupZip: (Uri, String) -> Unit = { _, _ -> },
    onTriggerRecoveryScan: () -> Unit,
    rtdbStatus: RtdbPresenceStatus = RtdbPresenceStatus(),
    onRetryRtdbSync: () -> Unit = {},
    onDeleteAllMessages: () -> Unit = {},
    onLogout: () -> Unit = {},
    onDeleteAccount: () -> Unit = {}
) {
    val context = LocalContext.current
    val deviceCaps = remember(context) { CameraCapabilityHelper.queryDeviceCapabilities(context) }
    val diagnosticsCount = remember(context) { AppDiagnosticsLogger.loadEntries(context).size }
    val effectiveUpdateRepoSlug = remember(remoteUpdateSource?.repoSlug, settings.githubRepoSlug) {
        remoteUpdateSource?.repoSlug?.takeIf { it.isNotBlank() }
            ?: settings.githubRepoSlug.ifBlank { BuildConfig.GITHUB_REPO }
    }
    val effectiveUpdateUrl = remember(remoteUpdateSource?.url, effectiveUpdateRepoSlug) {
        remoteUpdateSource?.url?.takeIf { it.isNotBlank() }
            ?: GitHubUpdateManager.toGitHubRepoUrl(effectiveUpdateRepoSlug)
    }
    var showGitHubRepoDialog by remember { mutableStateOf(false) }
    var repoInput by remember(effectiveUpdateRepoSlug) { mutableStateOf(effectiveUpdateRepoSlug) }
    var showAdminUpdateSourceDialog by remember { mutableStateOf(false) }
    var adminUpdateSourceInput by remember(effectiveUpdateUrl) { mutableStateOf(effectiveUpdateUrl) }
    var cameraQualityExpanded by remember { mutableStateOf(false) }
    var screenShareQualityExpanded by remember { mutableStateOf(false) }
    var showDeleteMessagesDialog by remember { mutableStateOf(false) }
    var showLogoutDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    val myAvatarVer by AvatarStore.myAvatarVersion.collectAsState()
    val hasMyAvatar = remember(myAvatarVer) { AvatarStore.getMyAvatarHash(context).isNotBlank() }

    var showProfilePhotoSourceSheet by remember { mutableStateOf(false) }

    ProfilePhotoPickerHost(
        showSourceDialog = showProfilePhotoSourceSheet,
        hasExistingAvatar = hasMyAvatar,
        onDismissSourceDialog = { showProfilePhotoSourceSheet = false },
        onCroppedBitmap = onProfilePhotoBitmapSelected,
        onRemoveAvatar = onRemoveProfilePhoto,
        onMessage = { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
    )

    if (showGitHubRepoDialog) {
        val normalized = GitHubUpdateManager.normalizeRepoSlug(repoInput)
        val isValid = repoInput.isBlank() || GitHubUpdateManager.isValidRepoSlug(repoInput)
        AlertDialog(
            onDismissRequest = { showGitHubRepoDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = "Link GitHub Repository",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter your GitHub repository (e.g. username/OurCall or full GitHub URL). OurCall checks its latest Release automatically in the background.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = { repoInput = it },
                        singleLine = true,
                        label = { Text("owner/repo") },
                        placeholder = { Text("username/OurCall") },
                        isError = !isValid,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            cursorColor = MaterialTheme.colorScheme.primary
                        ),
                        supportingText = if (!isValid) {
                            { Text("Use format owner/repo (e.g. aprajit/OurCall)") }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("github_repo_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = isValid,
                    onClick = {
                        onGithubRepoSlugChanged(normalized)
                        showGitHubRepoDialog = false
                    },
                    modifier = Modifier.testTag("save_github_repo_button")
                ) {
                    Text("Save & Check")
                }
            },
            dismissButton = {
                TextButton(onClick = { showGitHubRepoDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }

    if (showAdminUpdateSourceDialog && isAdmin) {
        val previewUrl = GitHubUpdateManager.toGitHubRepoUrl(adminUpdateSourceInput)
        val isValidSource = adminUpdateSourceInput.isNotBlank() && GitHubUpdateManager.isValidRepoSlug(adminUpdateSourceInput)
        AlertDialog(
            onDismissRequest = { showAdminUpdateSourceDialog = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            title = {
                Text(
                    text = "Global Update Source",
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Paste a GitHub repository link (or owner/repo). Saved to Firebase Realtime Database so every OurCall user checks this source automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = adminUpdateSourceInput,
                        onValueChange = { adminUpdateSourceInput = it },
                        singleLine = true,
                        label = { Text("GitHub Update Source Link") },
                        placeholder = { Text("https://github.com/owner/OurCall") },
                        isError = adminUpdateSourceInput.isNotBlank() && !isValidSource,
                        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedLabelColor = MaterialTheme.colorScheme.primary,
                            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            cursorColor = MaterialTheme.colorScheme.primary
                        ),
                        supportingText = {
                            if (adminUpdateSourceInput.isNotBlank() && !isValidSource) {
                                Text("Enter a valid GitHub URL (e.g. https://github.com/owner/repo)")
                            } else if (previewUrl.isNotBlank()) {
                                Text("Resolved link: $previewUrl", fontFamily = MonoFontFamily)
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_update_source_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = isValidSource,
                    onClick = {
                        onUpdateGlobalSource(previewUrl)
                        showAdminUpdateSourceDialog = false
                    },
                    modifier = Modifier.testTag("save_admin_update_source_button")
                ) {
                    Text("Save & Check")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAdminUpdateSourceDialog = false }) {
                    Text("Cancel", color = MaterialTheme.colorScheme.primary)
                }
            }
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isLandscape = maxWidth > maxHeight
        val horizontalSafeInsets = WindowInsets.displayCutout
            .only(WindowInsetsSides.Horizontal)
            .union(WindowInsets.navigationBarsIgnoringVisibility.only(WindowInsetsSides.Horizontal))

        OurCallWallpaperCanvas(modifier = Modifier.fillMaxSize())

        Scaffold(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets.navigationBars.union(WindowInsets.navigationBarsIgnoringVisibility),
            topBar = {
                Column(
                    modifier = Modifier
                        .background(MaterialTheme.colorScheme.background.copy(alpha = 0.88f))
                        .windowInsetsPadding(horizontalSafeInsets)
                ) {
                    if (!isLandscape) {
                        CustomAppStatusRow()
                    }
                    TopAppBar(
                        windowInsets = WindowInsets(0, 0, 0, 0),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onBackground,
                            navigationIconContentColor = MaterialTheme.colorScheme.onBackground
                        ),
                        title = {
                            Text(
                                text = stringResource(R.string.settings_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        },
                        navigationIcon = {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("settings_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Navigate back"
                                )
                            }
                        }
                    )
                }
            }
        ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(horizontalSafeInsets),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(bottom = 36.dp)
            ) {
                // Identity, Profile Photo Upload & Hardware Capabilities Header
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clickable {
                                        showProfilePhotoSourceSheet = true
                                    }
                                    .testTag("profile_avatar_upload_button")
                            ) {
                                OurCallAvatar(
                                    username = profile?.username ?: "O",
                                    isOnline = false,
                                    size = 66.dp,
                                    isSelf = true
                                )
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .align(Alignment.BottomEnd)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                        .border(2.dp, MaterialTheme.colorScheme.background, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.CameraAlt,
                                        contentDescription = "Upload profile picture",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "@${profile?.username ?: "local"}",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (isAdmin) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(50),
                                            modifier = Modifier.testTag("admin_badge")
                                        ) {
                                            Text(
                                                text = "ADMIN",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "$friendsCount friends • $callsCount calls stored locally",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Key ${
                                        profile?.publicKeyBase64?.let { CryptoManager.computeShortFingerprint(it) } ?: "—"
                                    }  •  ID ${profile?.deviceId?.take(8) ?: "—"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = MonoFontFamily,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // Profile Picture Upload / Sync Action Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    showProfilePhotoSourceSheet = true
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("upload_profile_photo_button")
                            ) {
                                Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(7.dp))
                                Text(
                                    text = if (hasMyAvatar) "Change Profile Photo" else "Upload Profile Photo",
                                    maxLines = 1
                                )
                            }
                            if (hasMyAvatar) {
                                TextButton(
                                    onClick = onRemoveProfilePhoto,
                                    modifier = Modifier.testTag("remove_profile_photo_button")
                                ) {
                                    Text("Remove", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(
                                onClick = onTriggerRecoveryScan,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("trigger_recovery_button")
                            ) {
                                Icon(Icons.Filled.SyncLock, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.settings_recovery_button), maxLines = 1)
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(50)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Speed,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "${maxRefreshRateHz.roundToInt()}Hz • ${deviceCaps.summaryLabel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = MonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    FullHairline()
                }

                // Section: Encrypted Chat Backup & Restore (Prominent right below profile)
                item {
                    SectionLabel("ENCRYPTED BACKUP & RESTORE")
                    EncryptedBackupSettingsSection(
                        backupState = backupState,
                        onInspectBackupZip = onInspectBackupZip,
                        onStartBackup = onStartEncryptedBackup,
                        onStartRestore = onStartEncryptedRestore,
                        onCancelOperation = onCancelBackupOperation,
                        onDismissStatus = onResetBackupState,
                        onOpenBackupFolder = onOpenBackupFolder,
                        onShareBackupZip = onShareBackupZip
                    )
                    FullHairline()
                }

                // Section: Camera Video Quality Defaults (Collapsed by default)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { cameraQualityExpanded = !cameraQualityExpanded }
                            .padding(horizontal = 20.dp, vertical = 15.dp)
                            .testTag("toggle_camera_quality_section"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Videocam,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Camera Video Quality",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${settings.cameraResolution.label} • ${settings.cameraFps.label}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Icon(
                            imageVector = if (cameraQualityExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (cameraQualityExpanded) "Collapse camera video quality" else "Expand camera video quality",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(
                        visible = cameraQualityExpanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Auto adapts to network speed. Selecting a resolution & FPS locks that exact camera quality for the call.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("Camera Resolution", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ResolutionOption.entries.forEach { option ->
                                    QualityFilterChip(
                                        label = option.label,
                                        selected = settings.cameraResolution == option,
                                        onClick = { onCameraResolutionChanged(option) }
                                    )
                                }
                            }
                            Text("Camera Frame Rate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FpsOption.entries.forEach { option ->
                                    QualityFilterChip(
                                        label = option.label,
                                        selected = settings.cameraFps == option,
                                        onClick = { onCameraFpsChanged(option) }
                                    )
                                }
                            }
                        }
                    }
                    FullHairline()
                }

                // Section: Screen Share Quality Defaults (Collapsed by default)
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { screenShareQualityExpanded = !screenShareQualityExpanded }
                            .padding(horizontal = 20.dp, vertical = 15.dp)
                            .testTag("toggle_screen_share_quality_section"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ScreenShare,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Screen Share Quality",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${settings.screenShareResolution.label} • ${settings.screenShareFps.label}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Icon(
                            imageVector = if (screenShareQualityExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (screenShareQualityExpanded) "Collapse screen share quality" else "Expand screen share quality",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AnimatedVisibility(
                        visible = screenShareQualityExpanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Auto adapts to network speed. Selecting 1080p • 60 FPS (or any target) forces that exact resolution & FPS with system audio.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text("Screen Share Resolution", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                ResolutionOption.entries.forEach { option ->
                                    QualityFilterChip(
                                        label = option.label,
                                        selected = settings.screenShareResolution == option,
                                        onClick = { onScreenShareResolutionChanged(option) }
                                    )
                                }
                            }
                            Text("Frame Rate", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FpsOption.entries.forEach { option ->
                                    QualityFilterChip(
                                        label = option.label,
                                        selected = settings.screenShareFps == option,
                                        onClick = { onScreenShareFpsChanged(option) }
                                    )
                                }
                            }
                        }
                    }
                    HairlineDivider(startIndent = 58.dp)
                    FlatSwitchRow(
                        icon = Icons.Filled.HighQuality,
                        title = "Adaptive High Bitrate",
                        subtitle = "Dynamically protects crisp resolution over Wi-Fi and cellular.",
                        checked = settings.adaptiveBitrateEnabled,
                        testTag = "adaptive_bitrate_switch",
                        onCheckedChange = onAdaptiveBitrateChanged
                    )
                    HairlineDivider(startIndent = 58.dp)
                    FlatSwitchRow(
                        icon = Icons.Filled.Mic,
                        title = stringResource(R.string.settings_noise_title),
                        subtitle = stringResource(R.string.settings_noise_desc),
                        checked = settings.noiseSuppressionEnabled,
                        testTag = "noise_suppression_switch",
                        onCheckedChange = onNoiseSuppressionChanged
                    )
                    FullHairline()
                }

                // Section: Privacy, Discovery & Chat Media Storage
                item {
                    SectionLabel(stringResource(R.string.settings_privacy_section))
                    FlatSwitchRow(
                        icon = Icons.Filled.Public,
                        title = stringResource(R.string.settings_public_title),
                        subtitle = stringResource(R.string.settings_public_desc),
                        checked = settings.publicDiscoverable,
                        testTag = "public_discoverable_switch",
                        onCheckedChange = onPublicDiscoverableChanged
                    )
                    if (isAdmin) {
                        HairlineDivider(startIndent = 58.dp)
                        FlatSwitchRow(
                            icon = Icons.Filled.ScreenshotMonitor,
                            title = stringResource(R.string.settings_secure_screen_title),
                            subtitle = stringResource(R.string.settings_secure_screen_desc),
                            checked = settings.secureScreenEnabled,
                            testTag = "secure_screen_switch",
                            onCheckedChange = onSecureScreenChanged
                        )
                    }
                    HairlineDivider(startIndent = 58.dp)
                    FlatSwitchRow(
                        icon = Icons.Filled.PhotoLibrary,
                        title = "Save Chat Media to Gallery",
                        subtitle = "Off by default: received photos & videos stay strictly private inside OurCall.",
                        checked = settings.saveChatMediaToGallery,
                        testTag = "save_chat_media_switch",
                        onCheckedChange = onSaveChatMediaToGalleryChanged
                    )
                    FullHairline()
                }

                // Section: Live Themes, Wallpapers & Surface Transparency
                item {
                    SectionLabel(stringResource(R.string.settings_appearance_section))
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp)
                    ) {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            SegmentedButton(
                                selected = settings.themeMode == mode,
                                onClick = { onThemeModeChanged(mode) },
                                shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size)
                            ) {
                                Text(mode.label)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Live Color Theme", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppThemePreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = settings.themePreset == preset,
                                    onClick = { onThemePresetChanged(preset) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(Color(preset.accentHex))
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            maxLines = 1,
                                            softWrap = false,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }

                        Text("Wallpaper Style", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AppBackgroundStyle.entries.forEach { style ->
                                QualityFilterChip(
                                    label = style.label,
                                    selected = settings.backgroundStyle == style,
                                    onClick = { onBackgroundStyleChanged(style) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Surface Transparency",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${(settings.surfaceTransparency * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.surfaceTransparency.coerceIn(0.70f, 1.0f),
                            onValueChange = { onSurfaceTransparencyChanged(it) },
                            valueRange = 0.70f..1.0f,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("surface_transparency_slider")
                        )
                    }
                    FullHairline()
                }

                // Section: Anonymous Firebase Realtime Database Handshake Relay
                item {
                    SectionLabel(stringResource(R.string.settings_handshake_section))
                    val isFullySynced = rtdbStatus.isConnected &&
                        rtdbStatus.isUsernameSynced &&
                        rtdbStatus.isPairCodeSynced
                    val hasSyncError = !rtdbStatus.errorMessage.isNullOrBlank() || rtdbStatus.needsRulesPublish
                    val statusIcon = when {
                        isFullySynced -> Icons.Filled.CloudDone
                        hasSyncError -> Icons.Filled.Warning
                        else -> Icons.Filled.Sync
                    }
                    val statusTint = when {
                        isFullySynced -> OnlinePulseGreen
                        hasSyncError -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                    val activeUserLabel = rtdbStatus.activeUsername
                        .ifBlank { profile?.username.orEmpty() }
                        .trim()
                    val statusHeadline = when {
                        isFullySynced && activeUserLabel.isNotBlank() && rtdbStatus.activePairCode.isNotBlank() ->
                            "Online & Synced • @$activeUserLabel • Code ${rtdbStatus.activePairCode}"
                        isFullySynced ->
                            "Online & Synced"
                        rtdbStatus.needsRulesPublish ->
                            "Sync blocked by Firebase rules — deploy database.rules.json or tap Retry"
                        !rtdbStatus.errorMessage.isNullOrBlank() ->
                            rtdbStatus.errorMessage ?: "Sync error"
                        rtdbStatus.isConnected && !rtdbStatus.isUsernameSynced ->
                            "Connected • Syncing username & presence..."
                        rtdbStatus.isConnected && !rtdbStatus.isPairCodeSynced ->
                            "Connected • Syncing peer code..."
                        else ->
                            "Connecting to Firebase Realtime Database..."
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusTint,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Anonymous Firebase Realtime Handshake",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = statusHeadline,
                                style = MaterialTheme.typography.labelMedium,
                                color = statusTint,
                                modifier = Modifier.testTag("rtdb_sync_status_text")
                            )
                            Text(
                                text = "No login required • Signals are E2EE and deleted immediately after delivery. All chats & media stay 100% encrypted locally.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = onRetryRtdbSync,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier.testTag("retry_rtdb_sync_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Sync presence now",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (hasSyncError) "Retry" else "Sync",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    FullHairline()
                }

                // Section: Background Delivery (Calls & Messages when Closed / After Reboot)
                item {
                    SectionLabel("BACKGROUND DELIVERY")
                    var refreshTick by remember { mutableIntStateOf(0) }
                    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                    DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                refreshTick++
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }
                    val pm = remember(context) {
                        context.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager
                    }
                    val isBatteryUnrestricted = remember(context, refreshTick) {
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
                        } else {
                            true
                        }
                    }
                    val notificationsEnabled = remember(context, refreshTick) {
                        com.example.call.CallNotificationManager.areNotificationsEnabledCompat(context)
                    }
                    val chatHeadsUpEnabled = remember(context, refreshTick) {
                        com.example.call.CallNotificationManager.isChatHeadsUpEnabled(context)
                    }
                    val fullScreenAllowed = remember(context, refreshTick) {
                        com.example.call.CallNotificationManager.canUseFullScreenIntentCompat(context)
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val opened = runCatching {
                                    context.startActivity(
                                        Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    )
                                }.isSuccess
                                if (!opened) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.parse("package:${context.packageName}")
                                            ).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_battery_optimization_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = null,
                            tint = if (isBatteryUnrestricted) OnlinePulseGreen else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Background Keep-Alive & Battery",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (isBatteryUnrestricted) {
                                    "Unrestricted • Ready for calls & messages even when closed or after restart."
                                } else {
                                    "Battery optimized • Tap and set OurCall to Unrestricted (and enable Autostart on Xiaomi/MIUI)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isBatteryUnrestricted) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Open battery optimization settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HairlineDivider(startIndent = 58.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                runCatching {
                                    val intent = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    } else {
                                        Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        ).apply {
                                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        }
                                    }
                                    context.startActivity(intent)
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_notifications_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.OpenInNew,
                            contentDescription = null,
                            tint = if (notificationsEnabled) OnlinePulseGreen else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Call & Message Notifications",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    !notificationsEnabled -> "Blocked • Tap to allow notifications so calls and messages alert you."
                                    !chatHeadsUpEnabled -> "Pop-ups muted • Tap → OurCall Messages → turn on Pop on screen / Banners."
                                    else -> "Enabled • Pop-up banners active."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (notificationsEnabled && chatHeadsUpEnabled) OnlinePulseGreen else MaterialTheme.colorScheme.error
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Open notification settings",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        HairlineDivider(startIndent = 58.dp)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                                                Uri.parse("package:${context.packageName}")
                                            ).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp)
                                .testTag("settings_fullscreen_call_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Videocam,
                                contentDescription = null,
                                tint = if (fullScreenAllowed) OnlinePulseGreen else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Full-Screen Incoming Calls",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (fullScreenAllowed) {
                                        "Allowed • Incoming calls wake the lock screen automatically."
                                    } else {
                                        "Disabled • Tap to let incoming calls pop up over your lock screen."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (fullScreenAllowed) OnlinePulseGreen else MaterialTheme.colorScheme.error
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.ChevronRight,
                                contentDescription = "Open full-screen intent settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HairlineDivider(startIndent = 58.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                com.example.call.CallNotificationManager.showChatMessageNotification(
                                    context = context,
                                    peerDeviceId = "ourcall_test_popup",
                                    peerUsername = "OurCall",
                                    previewText = "Pop-up notifications are working!"
                                )
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_test_popup_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.NotificationsActive,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Send Test Pop-up Notification",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Fires a real high-priority heads-up banner on this phone to verify pop-ups.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Send test pop-up",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FullHairline()
                }

                // Section: Admin Controls (Global Update Source via Firebase RTDB)
                if (isAdmin) {
                    item {
                        SectionLabel("ADMIN")
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    adminUpdateSourceInput = effectiveUpdateUrl
                                    showAdminUpdateSourceDialog = true
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp)
                                .testTag("admin_update_source_row"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Public,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Current Update Source",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "Live DB",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = effectiveUpdateUrl.ifBlank { "Tap to set GitHub update source link" },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = if (effectiveUpdateUrl.isNotBlank()) MonoFontFamily else null,
                                    color = if (effectiveUpdateUrl.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = if (remoteUpdateSource != null) {
                                        "Synced in Realtime Database • Tap to change for all users"
                                    } else {
                                        "Tap to publish update source link to Realtime Database"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit global update source",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        FullHairline()
                    }
                }

                // Section: App Updates (GitHub Releases)
                item {
                    SectionLabel("APP UPDATES (GITHUB)")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isAdmin) {
                                    adminUpdateSourceInput = effectiveUpdateUrl
                                    showAdminUpdateSourceDialog = true
                                } else {
                                    repoInput = effectiveUpdateRepoSlug
                                    showGitHubRepoDialog = true
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("link_github_repo_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Update Source",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = effectiveUpdateUrl.ifBlank { "Tap to link owner/repo (auto-linked on GitHub builds)" },
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = if (effectiveUpdateUrl.isNotBlank()) MonoFontFamily else null,
                                color = if (effectiveUpdateUrl.isNotBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Edit GitHub repository",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HairlineDivider(startIndent = 58.dp)
                    FlatSwitchRow(
                        icon = Icons.Filled.CloudDownload,
                        title = "Auto-Check Updates in Background",
                        subtitle = "Detect new GitHub Releases automatically and show the Update Screen.",
                        checked = settings.autoCheckUpdates,
                        testTag = "auto_check_updates_switch",
                        onCheckedChange = onAutoCheckUpdatesChanged
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Installed Version: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.OURCALL_VERSION_CODE} • ${BuildConfig.OURCALL_BUILD_SHA})" +
                                if (updateState.statusMessage.isNotBlank()) "\n${updateState.statusMessage}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = if (updateState.availableUpdate != null) OnlinePulseGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onCheckUpdatesNow,
                                enabled = !updateState.isChecking,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .testTag("check_updates_now_button")
                            ) {
                                if (updateState.isChecking) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Checking…")
                                } else {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Check Now")
                                }
                            }
                            if (updateState.availableUpdate != null) {
                                Button(
                                    onClick = onOpenUpdateScreen,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .testTag("view_available_update_button")
                                ) {
                                    Icon(Icons.Filled.SystemUpdate, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Update")
                                }
                            }
                        }
                    }
                    FullHairline()
                }

                // Section: Diagnostics & Crash Logs
                item {
                    SectionLabel("DIAGNOSTICS & CRASH LOGS")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDiagnostics)
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("open_diagnostics_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BugReport,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Diagnostics & Crash Logs",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$diagnosticsCount logged event(s) saved in OurCallLogs • Copy or clear anytime",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Open Diagnostics Logs",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FullHairline()
                }

                // Section: Account Management (Delete All Messages / Log Out / Delete Account)
                item {
                    SectionLabel("ACCOUNT")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDeleteMessagesDialog = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_delete_all_messages_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = null,
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Delete All Messages",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Clears all chats and private media on this device. Keeps friends and account.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Delete all messages",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HairlineDivider(startIndent = 58.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showLogoutDialog = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_logout_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Log Out",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Returns to the sign-in screen. Your username stays reserved on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Log out",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HairlineDivider(startIndent = 58.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDeleteAccountDialog = true }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("settings_delete_account_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteForever,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Delete Account",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = "Permanently deletes your account, username reservation, friends, chats, media, and call logs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = "Delete account",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    FullHairline()
                }

                // Section: About & Admin Credit
                item {
                    val resolvedRepoSlug = effectiveUpdateRepoSlug
                    val githubUrl = effectiveUpdateUrl

                    SectionLabel("ABOUT")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (githubUrl.isNotBlank()) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(githubUrl)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            }
                                        )
                                    }
                                } else if (isAdmin) {
                                    adminUpdateSourceInput = effectiveUpdateUrl
                                    showAdminUpdateSourceDialog = true
                                } else {
                                    repoInput = settings.githubRepoSlug
                                    showGitHubRepoDialog = true
                                }
                            }
                            .padding(horizontal = 20.dp, vertical = 14.dp)
                            .testTag("about_admin_github_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Aprajit Sarkar",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Text(
                                        text = "Admin",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Creator & Maintainer of OurCall",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (resolvedRepoSlug.isNotBlank()) {
                                    "github.com/$resolvedRepoSlug"
                                } else {
                                    "Tap to link GitHub repository"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = if (resolvedRepoSlug.isNotBlank()) MonoFontFamily else null,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Icon(
                            imageVector = if (resolvedRepoSlug.isNotBlank()) Icons.Filled.OpenInNew else Icons.Filled.ChevronRight,
                            contentDescription = if (resolvedRepoSlug.isNotBlank()) "Open GitHub repository" else "Link GitHub repository",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    FullHairline()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "OurCall v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelLarge,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Version Code ${BuildConfig.OURCALL_VERSION_CODE} • Commit ${BuildConfig.OURCALL_BUILD_SHA}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        )
                    }
                }
            }
        }
        }
    }

    if (showDeleteMessagesDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteMessagesDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = null,
                    tint = Color(0xFFD97706)
                )
            },
            title = { Text("Delete all messages?") },
            text = {
                Text("This permanently wipes every chat message and private media file on this device. Your account, friends, and call logs stay intact.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteMessagesDialog = false
                        onDeleteAllMessages()
                    },
                    modifier = Modifier.testTag("confirm_delete_all_messages_button")
                ) {
                    Text("Delete All", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteMessagesDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Logout,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Log out?") },
            text = {
                Text("You will return to the welcome screen and appear offline to friends. You can sign back in with your username anytime on this phone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutDialog = false
                        onLogout()
                    },
                    modifier = Modifier.testTag("confirm_logout_button")
                ) {
                    Text("Log Out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteAccountDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.DeleteForever,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Delete account permanently?") },
            text = {
                Text("This permanently removes your @${profile?.username.orEmpty().ifBlank { "account" }} username from the server and wipes all friends, chat messages, media, call logs, and profile photos on this device. This cannot be undone.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteAccountDialog = false
                        onDeleteAccount()
                    },
                    modifier = Modifier.testTag("confirm_delete_account_button")
                ) {
                    Text("Delete Forever", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAccountDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun QualityFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                maxLines = 1,
                softWrap = false,
                style = MaterialTheme.typography.labelMedium
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            selectedLabelColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        ),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun FullHairline() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.6.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

@Composable
private fun FlatSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
