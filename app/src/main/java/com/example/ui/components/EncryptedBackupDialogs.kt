package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.backup.BackupMode
import com.example.backup.BackupOperationPhase
import com.example.backup.BackupUiState
import com.example.backup.EncryptedBackupManager
import com.example.backup.InspectedBackupHeader
import com.example.chat.ChatMediaStorage
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.OnlinePulseGreen
import kotlinx.coroutines.launch

/**
 * Settings section for Encrypted ZIP Backup & Restore with real-time progress,
 * zero-plaintext password vault dialogs, optional device lock, and local vault status.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EncryptedBackupSettingsSection(
    backupState: BackupUiState,
    onInspectBackupZip: suspend (Uri) -> Result<InspectedBackupHeader>,
    onStartBackup: (password: String, lockToThisDevice: Boolean) -> Unit,
    onStartRestore: (uri: Uri, password: String) -> Unit,
    onCancelOperation: () -> Unit,
    onDismissStatus: () -> Unit,
    onOpenBackupFolder: () -> Unit,
    onShareBackupZip: (Uri, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var showCreateDialog by remember { mutableStateOf(false) }
    var inspectedHeader by remember { mutableStateOf<InspectedBackupHeader?>(null) }
    var inspectError by remember { mutableStateOf<String?>(null) }

    val zipPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            inspectError = null
            scope.launch {
                val res = onInspectBackupZip(uri)
                res.onSuccess { header ->
                    inspectedHeader = header
                }.onFailure { err ->
                    inspectError = err.message ?: "Selected file is not a valid OurCall backup ZIP."
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateEncryptedBackupDialog(
            onDismiss = { showCreateDialog = false },
            onConfirm = { password, lockToDevice ->
                showCreateDialog = false
                onStartBackup(password, lockToDevice)
            }
        )
    }

    val pendingRestoreHeader = inspectedHeader
    if (pendingRestoreHeader != null) {
        RestoreEncryptedBackupDialog(
            header = pendingRestoreHeader,
            onDismiss = { inspectedHeader = null },
            onConfirm = { password ->
                val uri = pendingRestoreHeader.uri
                inspectedHeader = null
                onStartRestore(uri, password)
            }
        )
    }

    if (inspectError != null) {
        AlertDialog(
            onDismissRequest = { inspectError = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            icon = {
                Icon(
                    imageVector = Icons.Filled.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text("Invalid Backup File") },
            text = { Text(inspectError.orEmpty()) },
            confirmButton = {
                Button(onClick = { inspectError = null }) {
                    Text("OK")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active At-Rest Local Vault Encryption Badge
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(0.8.dp, OnlinePulseGreen.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(OnlinePulseGreen.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.EnhancedEncryption,
                        contentDescription = null,
                        tint = OnlinePulseGreen,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "AES-256-GCM Local Vault Active",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "All chats, media & backups are encrypted at rest. Backups save into Downloads/${EncryptedBackupManager.BACKUP_FOLDER_NAME} as password-locked ZIP archives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Primary Two Options: Backup & Restore
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { showCreateDialog = true },
                enabled = !backupState.isRunning,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("backup_chats_button")
            ) {
                Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Backup", maxLines = 1, fontWeight = FontWeight.SemiBold)
            }

            FilledTonalButton(
                onClick = {
                    zipPickerLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                },
                enabled = !backupState.isRunning,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("restore_backup_button")
            ) {
                Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Restore", maxLines = 1, fontWeight = FontWeight.SemiBold)
            }
        }

        // Live Progress / Completion / Error Card
        AnimatedVisibility(
            visible = backupState.isRunning ||
                backupState.phase == BackupOperationPhase.COMPLETED ||
                backupState.phase == BackupOperationPhase.ERROR
        ) {
            val animatedProgress by animateFloatAsState(
                targetValue = backupState.progress.coerceIn(0f, 1f),
                animationSpec = tween(220),
                label = "backup_progress"
            )
            val borderColor = when (backupState.phase) {
                BackupOperationPhase.ERROR -> MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                BackupOperationPhase.COMPLETED -> OnlinePulseGreen.copy(alpha = 0.65f)
                else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, borderColor, RoundedCornerShape(18.dp))
                    .testTag("backup_progress_card")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = when (backupState.phase) {
                                    BackupOperationPhase.ERROR -> Icons.Filled.ErrorOutline
                                    BackupOperationPhase.COMPLETED -> Icons.Filled.CheckCircle
                                    else -> Icons.Filled.FolderZip
                                },
                                contentDescription = null,
                                tint = when (backupState.phase) {
                                    BackupOperationPhase.ERROR -> MaterialTheme.colorScheme.error
                                    BackupOperationPhase.COMPLETED -> OnlinePulseGreen
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = when (backupState.phase) {
                                    BackupOperationPhase.ERROR -> if (backupState.mode == BackupMode.RESTORE) "Restore Failed" else "Backup Failed"
                                    else -> backupState.statusText
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = when (backupState.phase) {
                                    BackupOperationPhase.ERROR -> MaterialTheme.colorScheme.error
                                    BackupOperationPhase.COMPLETED -> OnlinePulseGreen
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }

                        if (backupState.isRunning) {
                            Text(
                                text = "${(animatedProgress * 100f).toInt()}%",
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            IconButton(
                                onClick = onDismissStatus,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss backup status",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    if (backupState.isRunning) {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(50))
                                .testTag("backup_linear_progress"),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )
                        if (backupState.detailText.isNotBlank()) {
                            Text(
                                text = backupState.detailText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelOperation,
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .testTag("cancel_backup_button")
                        ) {
                            Text("Cancel")
                        }
                    } else if (backupState.phase == BackupOperationPhase.COMPLETED) {
                        LinearProgressIndicator(
                            progress = { 1f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(RoundedCornerShape(50)),
                            color = OnlinePulseGreen,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round
                        )

                        if (backupState.mode == BackupMode.BACKUP && backupState.savedFileName != null) {
                            Text(
                                text = "Saved inside ${backupState.savedFolderLabel ?: EncryptedBackupManager.BACKUP_FOLDER_NAME}:\n${backupState.savedFileName} (${ChatMediaStorage.formatBytes(backupState.savedSizeBytes)})",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (backupState.isDeviceLocked) {
                                    "Device-Locked + Password Encrypted (only this device + password can unlock it)."
                                } else {
                                    "Password Encrypted (import on any device or username with your password)."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenBackupFolder,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(42.dp)
                                        .testTag("open_backup_folder_button")
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open Folder", maxLines = 1)
                                }
                                val uri = backupState.savedUri
                                if (uri != null) {
                                    FilledTonalButton(
                                        onClick = { onShareBackupZip(uri, backupState.savedFileName) },
                                        shape = RoundedCornerShape(50),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .testTag("share_backup_zip_button")
                                    ) {
                                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share ZIP", maxLines = 1)
                                    }
                                }
                            }
                        } else if (backupState.mode == BackupMode.RESTORE && backupState.restoredSummary != null) {
                            val s = backupState.restoredSummary
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                RestoredStatPill("${s.messagesRestored} Messages")
                                RestoredStatPill("${s.friendsRestored} Friends")
                                RestoredStatPill("${s.callRecordsRestored} Calls")
                                RestoredStatPill("${s.mediaFilesRestored} Media")
                                if (s.avatarsRestored > 0) {
                                    RestoredStatPill("${s.avatarsRestored} Avatars")
                                }
                            }
                        }
                    } else if (backupState.phase == BackupOperationPhase.ERROR) {
                        Text(
                            text = backupState.errorMessage ?: "An unexpected error occurred.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RestoredStatPill(label: String) {
    Surface(
        color = OnlinePulseGreen.copy(alpha = 0.14f),
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = OnlinePulseGreen,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun CreateEncryptedBackupDialog(
    title: String = "Create Encrypted Backup",
    description: String = "Set a password to encrypt all chats, friends, call history, media, avatars, and settings into an AES-256-GCM protected ZIP inside Downloads/${EncryptedBackupManager.BACKUP_FOLDER_NAME}.",
    onDismiss: () -> Unit,
    onConfirm: (password: String, lockToThisDevice: Boolean) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var lockToThisDevice by remember { mutableStateOf(false) }

    val passwordsMatch = password == confirmPassword
    val isStrongEnough = password.length >= 6
    val canStart = password.length >= 4 && confirmPassword.isNotEmpty() && passwordsMatch

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    singleLine = true,
                    label = { Text("Backup Password") },
                    placeholder = { Text("At least 6 characters recommended") },
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password"
                            )
                        }
                    },
                    supportingText = if (password.isNotEmpty()) {
                        {
                            Text(
                                text = when {
                                    password.length < 4 -> "Minimum 4 characters required"
                                    !isStrongEnough -> "Usable — 8+ characters recommended for maximum protection"
                                    password.length >= 10 -> "Strong password (310,000-round PBKDF2 + AES-256-GCM)"
                                    else -> "Good password (310,000-round PBKDF2 + AES-256-GCM)"
                                },
                                color = if (password.length < 4) MaterialTheme.colorScheme.error else OnlinePulseGreen
                            )
                        }
                    } else null,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_password_input")
                )

                OutlinedTextField(
                    value = confirmPassword,
                    onValueChange = { confirmPassword = it },
                    singleLine = true,
                    label = { Text("Confirm Password") },
                    isError = confirmPassword.isNotEmpty() && !passwordsMatch,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    supportingText = if (confirmPassword.isNotEmpty() && !passwordsMatch) {
                        { Text("Passwords do not match") }
                    } else null,
                    colors = fieldColors,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_confirm_password_input")
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PhoneAndroid,
                            contentDescription = null,
                            tint = if (lockToThisDevice) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Lock to this device only",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (lockToThisDevice) {
                                    "Only THIS phone + your password can decrypt this ZIP."
                                } else {
                                    "Off: restore on any phone or username using your password."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = lockToThisDevice,
                            onCheckedChange = { lockToThisDevice = it },
                            modifier = Modifier.testTag("backup_device_lock_switch")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canStart,
                onClick = { onConfirm(password, lockToThisDevice) },
                modifier = Modifier.testTag("confirm_start_backup_button")
            ) {
                Text("Start Backup")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RestoreEncryptedBackupDialog(
    header: InspectedBackupHeader,
    title: String = "Restore Encrypted Backup",
    description: String = "Enter the backup password to verify, unzip, decrypt, and restore all chats, friends, call history, media, and settings into your current account.",
    onDismiss: () -> Unit,
    onConfirm: (password: String) -> Unit
) {
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    val blockedByDeviceLock = header.isDeviceLocked && !header.matchesCurrentDevice

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = MaterialTheme.colorScheme.onSurface,
        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = if (blockedByDeviceLock) Icons.Filled.ErrorOutline else Icons.Filled.Restore,
                contentDescription = null,
                tint = if (blockedByDeviceLock) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderZip,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = header.fileName,
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = MonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = buildString {
                                    if (header.sizeBytes > 0L) {
                                        append(ChatMediaStorage.formatBytes(header.sizeBytes))
                                        append(" • ")
                                    }
                                    if (header.backupScope == "PEER_CHAT" && header.peerUsername.isNotBlank()) {
                                        append("Chat: @${header.peerUsername} • ")
                                    }
                                    append(if (header.isDeviceLocked) "Device-Locked Vault" else "Portable Encrypted Vault")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (blockedByDeviceLock) {
                    Text(
                        text = "This backup was created with Device Lock enabled on a different phone. It cannot be decrypted on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        singleLine = true,
                        label = { Text("Backup Password") },
                        placeholder = { Text("Enter password set during backup") },
                        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon = {
                            IconButton(onClick = { showPassword = !showPassword }) {
                                Icon(
                                    imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showPassword) "Hide password" else "Show password"
                                )
                            }
                        },
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("restore_password_input")
                    )
                }
            }
        },
        confirmButton = {
            if (!blockedByDeviceLock) {
                Button(
                    enabled = password.isNotBlank(),
                    onClick = { onConfirm(password) },
                    modifier = Modifier.testTag("confirm_start_restore_button")
                ) {
                    Text("Start Restore")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(if (blockedByDeviceLock) "Close" else "Cancel")
            }
        }
    )
}

/**
 * Compact modal dialog displaying real-time progress, completion (with Open Folder / Share ZIP),
 * or errors during individual chat backup & restore inside ChatScreen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeerChatBackupProgressDialog(
    peerUsername: String,
    backupState: BackupUiState,
    onCancelOperation: () -> Unit,
    onDismiss: () -> Unit,
    onOpenBackupFolder: () -> Unit,
    onShareBackupZip: (Uri, String) -> Unit
) {
    val animatedProgress by animateFloatAsState(
        targetValue = backupState.progress.coerceIn(0f, 1f),
        animationSpec = tween(220),
        label = "peer_backup_progress"
    )
    val isRestore = backupState.mode == BackupMode.RESTORE
    val isError = backupState.phase == BackupOperationPhase.ERROR
    val isDone = backupState.phase == BackupOperationPhase.COMPLETED

    AlertDialog(
        onDismissRequest = { if (!backupState.isRunning) onDismiss() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        icon = {
            Icon(
                imageVector = when {
                    isError -> Icons.Filled.ErrorOutline
                    isDone -> Icons.Filled.CheckCircle
                    isRestore -> Icons.Filled.Restore
                    else -> Icons.Filled.Backup
                },
                contentDescription = null,
                tint = when {
                    isError -> MaterialTheme.colorScheme.error
                    isDone -> OnlinePulseGreen
                    else -> MaterialTheme.colorScheme.primary
                }
            )
        },
        title = {
            Text(
                text = when {
                    isError -> if (isRestore) "Chat Restore Failed" else "Chat Backup Failed"
                    isDone -> if (isRestore) "Chat Restored!" else "Chat Backup Ready!"
                    isRestore -> "Restoring @$peerUsername…"
                    else -> "Backing Up @$peerUsername…"
                },
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (backupState.isRunning) {
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    Text(
                        text = "${backupState.statusText} (${(animatedProgress * 100f).toInt()}%)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (backupState.detailText.isNotBlank()) {
                        Text(
                            text = backupState.detailText,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else if (isDone) {
                    LinearProgressIndicator(
                        progress = { 1f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(50)),
                        color = OnlinePulseGreen,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round
                    )
                    if (!isRestore && backupState.savedFileName != null) {
                        Text(
                            text = "Saved inside ${backupState.savedFolderLabel ?: EncryptedBackupManager.BACKUP_FOLDER_NAME}:\n${backupState.savedFileName} (${ChatMediaStorage.formatBytes(backupState.savedSizeBytes)})",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = MonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenBackupFolder,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Folder", maxLines = 1)
                            }
                            val savedUri = backupState.savedUri
                            if (savedUri != null) {
                                FilledTonalButton(
                                    onClick = { onShareBackupZip(savedUri, backupState.savedFileName) },
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share", maxLines = 1)
                                }
                            }
                        }
                    } else if (isRestore && backupState.restoredSummary != null) {
                        val s = backupState.restoredSummary
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            RestoredStatPill("${s.messagesRestored} Messages")
                            RestoredStatPill("${s.mediaFilesRestored} Media")
                            if (s.avatarsRestored > 0) {
                                RestoredStatPill("${s.avatarsRestored} Avatar")
                            }
                        }
                    }
                } else if (isError) {
                    Text(
                        text = backupState.errorMessage ?: "An unexpected error occurred.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            if (backupState.isRunning) {
                TextButton(onClick = onCancelOperation) {
                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                }
            } else {
                Button(onClick = onDismiss) {
                    Text("Done")
                }
            }
        }
    )
}

