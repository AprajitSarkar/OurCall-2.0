package com.example.backup

import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.example.chat.AvatarStore
import com.example.chat.ChatMediaStorage
import com.example.crypto.CryptoManager
import com.example.crypto.LocalVaultCrypto
import com.example.data.PulseCallRepository
import com.example.data.local.AppBackgroundStyle
import com.example.data.local.AppThemePreset
import com.example.data.local.CallRecordEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.FpsOption
import com.example.data.local.FriendEntity
import com.example.data.local.ResolutionOption
import com.example.data.local.ThemeMode
import com.example.data.local.UserSettings
import com.example.data.local.VideoQualityPreset
import com.example.diagnostics.AppDiagnosticsLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class BackupMode {
    BACKUP,
    RESTORE
}

enum class BackupOperationPhase {
    IDLE,
    PREPARING,
    DERIVING_KEY,
    ENCRYPTING_DATA,
    ENCRYPTING_MEDIA,
    WRITING_ARCHIVE,
    READING_ARCHIVE,
    VERIFYING_PASSWORD,
    DECRYPTING_DATA,
    RESTORING_MEDIA,
    COMPLETED,
    ERROR
}

data class RestoredBackupSummary(
    val friendsRestored: Int,
    val messagesRestored: Int,
    val callRecordsRestored: Int,
    val mediaFilesRestored: Int,
    val avatarsRestored: Int
)

data class InspectedBackupHeader(
    val uri: Uri,
    val fileName: String,
    val sizeBytes: Long,
    val formatVersion: Int,
    val isDeviceLocked: Boolean,
    val matchesCurrentDevice: Boolean,
    val backupScope: String = "FULL",
    val peerUsername: String = "",
    val peerDeviceId: String = ""
)

data class BackupUiState(
    val isRunning: Boolean = false,
    val mode: BackupMode? = null,
    val phase: BackupOperationPhase = BackupOperationPhase.IDLE,
    val progress: Float = 0f,
    val statusText: String = "",
    val detailText: String = "",
    val processedItems: Int = 0,
    val totalItems: Int = 0,
    val savedFileName: String? = null,
    val savedFolderLabel: String? = null,
    val savedUri: Uri? = null,
    val savedSizeBytes: Long = 0L,
    val isDeviceLocked: Boolean = false,
    val restoredSummary: RestoredBackupSummary? = null,
    val errorMessage: String? = null
)

/**
 * Zero-plaintext, password-protected encrypted ZIP Backup & Restore Engine for OurCall.
 *
 * Security Architecture:
 * - Password is NEVER stored anywhere in plaintext or fast hash.
 * - Master key derived with PBKDF2WithHmacSHA256 (310,000 iterations, random 32-byte salt).
 * - Optional Device Lock binds the derived master key to this device's hardware/persistent ID
 *   via HMAC-SHA256 so even with the password, only this exact device can decrypt it.
 * - Independent HKDF-SHA256 subkeys separate password verification, manifest metadata,
 *   database payload, and streaming chunked media blobs (`OCF1`).
 * - Every file inside the ZIP is opaque ciphertext (`vault_header.json`, `vault_payload.enc`,
 *   `blobs/000001.enc` ...). Unzipping manually exposes zero messages, zero filenames, and zero media.
 * - Saves to `Downloads/OurCall Backup/OurCall_Backup_YYYYMMDD_HHMMSS.zip` with zero storage permissions.
 * - Strictly validates ZIP entry paths (blocking Zip Slip / path traversal) and entry sizes.
 */
class EncryptedBackupManager(
    private val context: Context,
    private val repository: PulseCallRepository
) {
    companion object {
        const val BACKUP_FOLDER_NAME = "OurCall Backup"
        const val FORMAT_VERSION = 1
        const val PBKDF2_ITERATIONS = 310_000
        private const val SALT_BYTES = 32
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128

        private const val ENTRY_HEADER = "vault_header.json"
        private const val ENTRY_PAYLOAD = "vault_payload.enc"
        private val BLOB_ENTRY_REGEX = Regex("^blobs/\\d{6}\\.enc$")

        private const val VERIFIER_PLAINTEXT = "OURCALL_ENCRYPTED_BACKUP_VAULT_V1_VERIFIED"
        private const val AAD_VERIFIER = "ourcall-backup-verifier-v1"
        private const val AAD_MANIFEST = "ourcall-backup-manifest-v1"
        private const val AAD_PAYLOAD = "ourcall-backup-payload-v1"

        private const val MAX_HEADER_BYTES = 256 * 1024L
        private const val MAX_PAYLOAD_BYTES = 64 * 1024 * 1024L
        private const val MAX_SINGLE_BLOB_BYTES = 512 * 1024 * 1024L

        private val secureRandom = SecureRandom()

        data class DerivedBackupKeys(
            val verifierKey: ByteArray,
            val manifestKey: ByteArray,
            val payloadKey: ByteArray,
            val mediaKey: ByteArray
        ) {
            fun zeroize() {
                LocalVaultCrypto.zeroize(verifierKey)
                LocalVaultCrypto.zeroize(manifestKey)
                LocalVaultCrypto.zeroize(payloadKey)
                LocalVaultCrypto.zeroize(mediaKey)
            }
        }

        fun deriveBackupKeys(
            passwordChars: CharArray,
            salt: ByteArray,
            iterations: Int,
            deviceLocked: Boolean,
            deviceId: String
        ): DerivedBackupKeys {
            val spec = PBEKeySpec(passwordChars, salt, iterations, 256)
            val pbkdf2Key = try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }

            val masterKey = try {
                if (deviceLocked) {
                    val mac = Mac.getInstance("HmacSHA256")
                    mac.init(SecretKeySpec(pbkdf2Key, "HmacSHA256"))
                    mac.doFinal("ourcall-device-lock-v1|$deviceId".toByteArray(Charsets.UTF_8))
                } else {
                    pbkdf2Key.copyOf()
                }
            } finally {
                LocalVaultCrypto.zeroize(pbkdf2Key)
            }

            return try {
                DerivedBackupKeys(
                    verifierKey = hkdfExpand(masterKey, "ourcall-backup-subkey-verifier-v1"),
                    manifestKey = hkdfExpand(masterKey, "ourcall-backup-subkey-manifest-v1"),
                    payloadKey = hkdfExpand(masterKey, "ourcall-backup-subkey-payload-v1"),
                    mediaKey = hkdfExpand(masterKey, "ourcall-backup-subkey-media-v1")
                )
            } finally {
                LocalVaultCrypto.zeroize(masterKey)
            }
        }

        fun computeDeviceLockHint(salt: ByteArray, deviceId: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(salt, "HmacSHA256"))
            val digest = mac.doFinal("ourcall-device-hint-v1|$deviceId".toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(digest.copyOf(16), Base64.NO_WRAP)
        }

        fun encryptGcmBytes(key: ByteArray, plaintext: ByteArray, aad: String): ByteArray {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val ciphertext = cipher.doFinal(plaintext)
            return ByteBuffer.allocate(iv.size + ciphertext.size)
                .put(iv)
                .put(ciphertext)
                .array()
        }

        fun decryptGcmBytes(key: ByteArray, combined: ByteArray, aad: String): ByteArray {
            require(combined.size > GCM_IV_BYTES + 16) { "Corrupted encrypted payload" }
            val iv = combined.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            return cipher.doFinal(ciphertext)
        }

        fun isAllowedZipEntryName(name: String): Boolean {
            if (name.contains("..") || name.startsWith("/") || name.startsWith("\\") || name.contains("\\")) {
                return false
            }
            return name == ENTRY_HEADER || name == ENTRY_PAYLOAD || BLOB_ENTRY_REGEX.matches(name)
        }

        fun generateSalt(): ByteArray = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }

        fun buildVerifierToken(verifierKey: ByteArray): String {
            val enc = encryptGcmBytes(
                verifierKey,
                VERIFIER_PLAINTEXT.toByteArray(Charsets.UTF_8),
                AAD_VERIFIER
            )
            return Base64.encodeToString(enc, Base64.NO_WRAP)
        }

        fun verifyPasswordToken(verifierKey: ByteArray, verifierCiphertextBase64: String): Boolean {
            return try {
                val combined = Base64.decode(verifierCiphertextBase64, Base64.NO_WRAP)
                val decrypted = decryptGcmBytes(verifierKey, combined, AAD_VERIFIER)
                String(decrypted, Charsets.UTF_8) == VERIFIER_PLAINTEXT
            } catch (_: Exception) {
                false
            }
        }

        private fun hkdfExpand(prk: ByteArray, info: String): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            mac.update(info.toByteArray(Charsets.UTF_8))
            mac.update(0x01.toByte())
            return mac.doFinal()
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    fun resetState() {
        if (!_state.value.isRunning) {
            _state.value = BackupUiState()
        }
    }

    fun cancelActiveOperation() {
        activeJob?.cancel()
        activeJob = null
    }

    /**
     * Inspects a user-selected ZIP URI without requiring a password yet.
     * Confirms it is a valid OurCall encrypted backup archive and checks whether it is device-locked.
     */
    suspend fun inspectBackupZip(uri: Uri): Result<InspectedBackupHeader> {
        return try {
            var fileName = "OurCall_Backup.zip"
            var sizeBytes = 0L
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { fileName = it }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                }
            }

            val headerJson = context.contentResolver.openInputStream(uri)?.use { rawIn ->
                extractHeaderJsonFromZip(rawIn)
            } ?: return Result.failure(IllegalArgumentException("Unable to open the selected ZIP file."))

            val formatVersion = headerJson.optInt("formatVersion", 0)
            if (formatVersion != FORMAT_VERSION) {
                return Result.failure(IllegalArgumentException("This ZIP is not a supported OurCall encrypted backup."))
            }
            val saltBase64 = headerJson.optString("saltBase64", "")
            val verifier = headerJson.optString("verifierCiphertext", "")
            if (saltBase64.isBlank() || verifier.isBlank()) {
                return Result.failure(IllegalArgumentException("Backup vault header is incomplete or corrupted."))
            }
            val deviceLocked = headerJson.optBoolean("deviceLocked", false)
            val expectedHint = headerJson.optString("deviceLockHint", "")
            val matchesDevice = if (!deviceLocked) {
                true
            } else {
                val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
                val currentDeviceId = repository.getProfileOnce()?.deviceId ?: repository.getPersistentDeviceId()
                val actualHint = computeDeviceLockHint(salt, currentDeviceId)
                expectedHint.isNotBlank() && actualHint == expectedHint
            }

            Result.success(
                InspectedBackupHeader(
                    uri = uri,
                    fileName = fileName,
                    sizeBytes = sizeBytes,
                    formatVersion = formatVersion,
                    isDeviceLocked = deviceLocked,
                    matchesCurrentDevice = matchesDevice,
                    backupScope = headerJson.optString("backupScope", "FULL").ifBlank { "FULL" },
                    peerUsername = headerJson.optString("peerUsername", ""),
                    peerDeviceId = headerJson.optString("peerDeviceId", "")
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(e.message ?: "Selected file is not a valid OurCall backup ZIP."))
        }
    }

    /**
     * Starts creating a full encrypted password-protected backup ZIP saved inside
     * `Downloads/OurCall Backup/OurCall_Backup_YYYYMMDD_HHMMSS.zip`.
     */
    fun startPeerChatBackup(
        peer: FriendEntity,
        password: String,
        lockToThisDevice: Boolean,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) = startEncryptedBackup(
        password = password,
        lockToThisDevice = lockToThisDevice,
        targetPeer = peer,
        onComplete = onComplete
    )

    fun startEncryptedBackup(
        password: String,
        lockToThisDevice: Boolean,
        targetPeer: FriendEntity? = null,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        if (_state.value.isRunning) return
        if (password.length < 4) {
            _state.value = BackupUiState(
                mode = BackupMode.BACKUP,
                phase = BackupOperationPhase.ERROR,
                errorMessage = "Please set a backup password with at least 4 characters."
            )
            return
        }

        val passwordChars = password.toCharArray()
        activeJob?.cancel()
        activeJob = scope.launch {
            var keys: DerivedBackupKeys? = null
            var tempZipFile: File? = null
            var mediaStoreUri: Uri? = null
            var legacyDestFile: File? = null

            try {
                val isSingleChat = targetPeer != null
                _state.value = BackupUiState(
                    isRunning = true,
                    mode = BackupMode.BACKUP,
                    phase = BackupOperationPhase.PREPARING,
                    progress = 0.04f,
                    statusText = if (isSingleChat) {
                        "Gathering chat & media with ${targetPeer.username}…"
                    } else {
                        "Gathering chats, friends, calls & media…"
                    },
                    detailText = "Scanning local encrypted vault",
                    isDeviceLocked = lockToThisDevice
                )

                val profile = repository.getProfileOnce()
                val currentDeviceId = profile?.deviceId ?: repository.getPersistentDeviceId()
                val friends = if (isSingleChat) {
                    listOf(targetPeer)
                } else {
                    repository.getFriendsOnce()
                }
                val callRecords = if (isSingleChat) {
                    emptyList()
                } else {
                    repository.getAllCallRecordsOnce()
                }
                val chatMessages = if (isSingleChat) {
                    repository.getAllChatMessagesOnce().filter { it.peerDeviceId == targetPeer.friendDeviceId }
                } else {
                    repository.getAllChatMessagesOnce()
                }
                val settings = repository.settingsFlow.first()

                // Collect media files & avatars to encrypt into blobs/
                data class MediaBlobTask(
                    val blobId: String,
                    val sourceFile: File,
                    val label: String
                )

                val mediaTasks = mutableListOf<MediaBlobTask>()
                val messageIdToBlobId = mutableMapOf<String, String>()
                var nextBlobNumber = 1

                chatMessages.forEach { msg ->
                    val path = msg.mediaPath
                    if (!path.isNullOrBlank()) {
                        val f = File(path)
                        if (f.exists() && f.isFile && f.length() > 0L) {
                            val blobId = String.format(Locale.US, "%06d", nextBlobNumber++)
                            messageIdToBlobId[msg.messageId] = blobId
                            mediaTasks.add(MediaBlobTask(blobId, f, msg.fileName ?: f.name))
                        }
                    }
                }

                // My avatar (only included in full backups)
                val myAvatarFile = AvatarStore.getMyAvatarFile(context)
                val myAvatarHash = if (isSingleChat) "" else AvatarStore.getMyAvatarHash(context)
                val myAvatarBlobId = if (!isSingleChat && myAvatarFile.exists() && myAvatarFile.length() > 0L) {
                    val id = String.format(Locale.US, "%06d", nextBlobNumber++)
                    mediaTasks.add(MediaBlobTask(id, myAvatarFile, "Profile avatar"))
                    id
                } else null

                // Peer avatars
                val peerAvatarEntries = mutableListOf<Triple<String, String, String>>() // peerId, hash, blobId
                friends.forEach { friend ->
                    val pFile = AvatarStore.getPeerAvatarFile(context, friend.friendDeviceId)
                    val pHash = AvatarStore.getPeerAvatarHash(context, friend.friendDeviceId)
                    if (pFile.exists() && pFile.length() > 0L) {
                        val id = String.format(Locale.US, "%06d", nextBlobNumber++)
                        mediaTasks.add(MediaBlobTask(id, pFile, "Avatar @${friend.username}"))
                        peerAvatarEntries.add(Triple(friend.friendDeviceId, pHash, id))
                    }
                }

                val totalSteps = (mediaTasks.size + 4).coerceAtLeast(4)
                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.DERIVING_KEY,
                        progress = 0.12f,
                        statusText = "Deriving AES-256 encryption key…",
                        detailText = if (lockToThisDevice) {
                            "PBKDF2-SHA256 (310,000 rounds) + Device Lock"
                        } else {
                            "PBKDF2-SHA256 (310,000 rounds) + Random Salt"
                        },
                        processedItems = 0,
                        totalItems = mediaTasks.size
                    )
                }

                val salt = generateSalt()
                keys = deriveBackupKeys(
                    passwordChars = passwordChars,
                    salt = salt,
                    iterations = PBKDF2_ITERATIONS,
                    deviceLocked = lockToThisDevice,
                    deviceId = currentDeviceId
                )
                LocalVaultCrypto.zeroize(passwordChars)

                if (!isActive) throw CancellationException("Backup cancelled")

                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.ENCRYPTING_DATA,
                        progress = 0.24f,
                        statusText = if (isSingleChat) {
                            "Encrypting chat with ${targetPeer.username}…"
                        } else {
                            "Encrypting messages, friends, calls & settings…"
                        },
                        detailText = if (isSingleChat) {
                            "${chatMessages.size} messages • ${mediaTasks.size} media/avatar files"
                        } else {
                            "${chatMessages.size} messages • ${friends.size} friends • ${callRecords.size} calls"
                        }
                    )
                }

                val createdAt = System.currentTimeMillis()
                val payloadJson = buildPayloadJson(
                    createdAt = createdAt,
                    sourceUsername = profile?.username.orEmpty(),
                    sourceDeviceId = currentDeviceId,
                    friends = friends,
                    callRecords = callRecords,
                    chatMessages = chatMessages,
                    messageIdToBlobId = messageIdToBlobId,
                    settings = settings,
                    myAvatarBlobId = myAvatarBlobId,
                    myAvatarHash = myAvatarHash,
                    peerAvatarEntries = peerAvatarEntries
                )
                val encryptedPayload = encryptGcmBytes(
                    key = keys.payloadKey,
                    plaintext = payloadJson.toString().toByteArray(Charsets.UTF_8),
                    aad = AAD_PAYLOAD
                )

                val manifestJson = JSONObject().apply {
                    put("createdAt", createdAt)
                    put("appVersion", BuildConfig.VERSION_NAME)
                    put("friendsCount", friends.size)
                    put("messagesCount", chatMessages.size)
                    put("callsCount", callRecords.size)
                    put("mediaBlobCount", mediaTasks.size)
                    put("deviceLocked", lockToThisDevice)
                }
                val encryptedManifest = Base64.encodeToString(
                    encryptGcmBytes(
                        key = keys.manifestKey,
                        plaintext = manifestJson.toString().toByteArray(Charsets.UTF_8),
                        aad = AAD_MANIFEST
                    ),
                    Base64.NO_WRAP
                )

                val headerJson = JSONObject().apply {
                    put("formatVersion", FORMAT_VERSION)
                    put("app", "OurCall")
                    put("backupScope", if (isSingleChat) "PEER_CHAT" else "FULL")
                    if (isSingleChat) {
                        put("peerUsername", targetPeer.username)
                        put("peerDeviceId", targetPeer.friendDeviceId)
                    }
                    put("kdf", "PBKDF2WithHmacSHA256")
                    put("iterations", PBKDF2_ITERATIONS)
                    put("saltBase64", Base64.encodeToString(salt, Base64.NO_WRAP))
                    put("deviceLocked", lockToThisDevice)
                    if (lockToThisDevice) {
                        put("deviceLockHint", computeDeviceLockHint(salt, currentDeviceId))
                    }
                    put("verifierCiphertext", buildVerifierToken(keys.verifierKey))
                    put("encryptedManifest", encryptedManifest)
                }

                val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(createdAt))
                val zipFileName = if (isSingleChat) {
                    val safeName = targetPeer.username.replace(Regex("[^A-Za-z0-9._-]"), "_").take(24).ifBlank { "Peer" }
                    "OurCall_Chat_${safeName}_$timestamp.zip"
                } else {
                    "OurCall_Backup_$timestamp.zip"
                }
                tempZipFile = File(context.cacheDir, "tmp_$zipFileName")

                ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZipFile))).use { zos ->
                    // 1. Cryptographic header (zero sensitive data)
                    zos.putNextEntry(ZipEntry(ENTRY_HEADER))
                    zos.write(headerJson.toString(2).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()

                    // 2. AES-256-GCM encrypted database & settings payload
                    zos.putNextEntry(ZipEntry(ENTRY_PAYLOAD))
                    zos.write(encryptedPayload)
                    zos.closeEntry()

                    // 3. Individually AES-256-GCM encrypted media & avatar blobs
                    mediaTasks.forEachIndexed { idx, task ->
                        if (!isActive) throw CancellationException("Backup cancelled")
                        val frac = 0.28f + (0.60f * ((idx + 1).toFloat() / mediaTasks.size.coerceAtLeast(1).toFloat()))
                        _state.update {
                            it.copy(
                                phase = BackupOperationPhase.ENCRYPTING_MEDIA,
                                progress = frac.coerceIn(0.28f, 0.88f),
                                statusText = "Encrypting media (${idx + 1}/${mediaTasks.size})…",
                                detailText = "AES-256-GCM chunked blob blobs/${task.blobId}.enc",
                                processedItems = idx + 1,
                                totalItems = mediaTasks.size
                            )
                        }

                        zos.putNextEntry(ZipEntry("blobs/${task.blobId}.enc"))
                        LocalVaultCrypto.openDecryptedLocalInputStream(context, task.sourceFile).use { plainIn ->
                            LocalVaultCrypto.encryptStreamWithKey(
                                input = plainIn,
                                output = zos,
                                aesKey = keys.mediaKey,
                                plaintextLengthHint = LocalVaultCrypto.getLocalPlaintextLength(task.sourceFile),
                                aadPrefix = "backup-blob:${task.blobId}"
                            )
                        }
                        zos.closeEntry()
                    }
                    zos.flush()
                }

                if (!isActive) throw CancellationException("Backup cancelled")

                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.WRITING_ARCHIVE,
                        progress = 0.93f,
                        statusText = "Saving ZIP to $BACKUP_FOLDER_NAME folder…",
                        detailText = zipFileName
                    )
                }

                val savedSize = tempZipFile.length()
                val (savedUri, folderLabel) = saveZipToOurCallBackupFolder(tempZipFile, zipFileName)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    mediaStoreUri = savedUri
                } else {
                    legacyDestFile = File(
                        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir, BACKUP_FOLDER_NAME),
                        zipFileName
                    )
                }

                // Clean up temporary cache zip
                runCatching { tempZipFile.delete() }
                tempZipFile = null

                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.BACKUP,
                    phase = BackupOperationPhase.COMPLETED,
                    progress = 1f,
                    statusText = "Encrypted backup created!",
                    detailText = "$folderLabel/$zipFileName (${ChatMediaStorage.formatBytes(savedSize)})",
                    processedItems = mediaTasks.size,
                    totalItems = mediaTasks.size,
                    savedFileName = zipFileName,
                    savedFolderLabel = folderLabel,
                    savedUri = savedUri,
                    savedSizeBytes = savedSize,
                    isDeviceLocked = lockToThisDevice
                )
                onComplete?.invoke(true, "Backup saved to $folderLabel/$zipFileName")
            } catch (ce: CancellationException) {
                runCatching { tempZipFile?.delete() }
                cleanupPartialSavedZip(mediaStoreUri, legacyDestFile)
                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.BACKUP,
                    phase = BackupOperationPhase.IDLE,
                    statusText = "Backup cancelled"
                )
            } catch (e: Exception) {
                runCatching { tempZipFile?.delete() }
                cleanupPartialSavedZip(mediaStoreUri, legacyDestFile)
                AppDiagnosticsLogger.logError("Backup", "Encrypted backup failed", e)
                val msg = e.message ?: "Could not complete encrypted backup."
                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.BACKUP,
                    phase = BackupOperationPhase.ERROR,
                    errorMessage = msg
                )
                onComplete?.invoke(false, msg)
            } finally {
                LocalVaultCrypto.zeroize(passwordChars)
                keys?.zeroize()
            }
        }
    }

    /**
     * Restores an encrypted OurCall backup ZIP after verifying the password (and device lock if enabled).
     * Automatically unzips, decrypts every message, friend, call record, setting, avatar, and media file,
     * and re-encrypts everything into this device's hardware-backed local vault!
     */
    fun startPeerChatRestore(
        targetPeer: FriendEntity,
        zipUri: Uri,
        password: String,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) = startEncryptedRestore(
        zipUri = zipUri,
        password = password,
        targetPeer = targetPeer,
        onComplete = onComplete
    )

    fun startEncryptedRestore(
        zipUri: Uri,
        password: String,
        targetPeer: FriendEntity? = null,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        if (_state.value.isRunning) return
        if (password.isBlank()) {
            _state.value = BackupUiState(
                mode = BackupMode.RESTORE,
                phase = BackupOperationPhase.ERROR,
                errorMessage = "Please enter the backup password."
            )
            return
        }

        val passwordChars = password.toCharArray()
        activeJob?.cancel()
        activeJob = scope.launch {
            var keys: DerivedBackupKeys? = null
            val stagingDir = File(context.cacheDir, "restore_staging_${System.currentTimeMillis()}")
            try {
                _state.value = BackupUiState(
                    isRunning = true,
                    mode = BackupMode.RESTORE,
                    phase = BackupOperationPhase.READING_ARCHIVE,
                    progress = 0.06f,
                    statusText = "Reading encrypted backup archive…",
                    detailText = "Validating archive integrity & security boundaries"
                )

                stagingDir.mkdirs()
                val headerJson = context.contentResolver.openInputStream(zipUri)?.use { rawIn ->
                    extractHeaderJsonFromZip(rawIn)
                } ?: throw IllegalArgumentException("Could not read backup ZIP file.")

                val formatVersion = headerJson.optInt("formatVersion", 0)
                if (formatVersion != FORMAT_VERSION) {
                    throw IllegalArgumentException("Unsupported OurCall backup format.")
                }
                val iterations = headerJson.optInt("iterations", PBKDF2_ITERATIONS)
                    .coerceIn(10_000, 1_000_000)
                val salt = Base64.decode(headerJson.getString("saltBase64"), Base64.NO_WRAP)
                val deviceLocked = headerJson.optBoolean("deviceLocked", false)
                val verifierCiphertext = headerJson.getString("verifierCiphertext")

                val currentProfile = repository.getProfileOnce()
                val currentDeviceId = currentProfile?.deviceId ?: repository.getPersistentDeviceId()

                if (deviceLocked) {
                    val expectedHint = headerJson.optString("deviceLockHint", "")
                    val actualHint = computeDeviceLockHint(salt, currentDeviceId)
                    if (expectedHint.isNotBlank() && actualHint != expectedHint) {
                        throw SecurityException(
                            "This backup is locked to the original device and cannot be decrypted on another device."
                        )
                    }
                }

                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.VERIFYING_PASSWORD,
                        progress = 0.16f,
                        statusText = "Verifying password & unlocking vault…",
                        detailText = "PBKDF2-SHA256 ($iterations rounds) + AES-256-GCM",
                        isDeviceLocked = deviceLocked
                    )
                }

                keys = deriveBackupKeys(
                    passwordChars = passwordChars,
                    salt = salt,
                    iterations = iterations,
                    deviceLocked = deviceLocked,
                    deviceId = currentDeviceId
                )
                LocalVaultCrypto.zeroize(passwordChars)

                if (!verifyPasswordToken(keys.verifierKey, verifierCiphertext)) {
                    throw SecurityException(
                        if (deviceLocked) {
                            "Incorrect backup password or wrong device. Decryption denied."
                        } else {
                            "Incorrect backup password. Please try again."
                        }
                    )
                }

                if (!isActive) throw CancellationException("Restore cancelled")

                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.DECRYPTING_DATA,
                        progress = 0.28f,
                        statusText = "Unzipping & decrypting database…",
                        detailText = "Extracting encrypted payload & media blobs"
                    )
                }

                // Extract strictly allowlisted entries into staging directory (prevents Zip Slip & Zip Bombs)
                var encryptedPayloadBytes: ByteArray? = null
                val blobFiles = mutableMapOf<String, File>()

                context.contentResolver.openInputStream(zipUri)?.use { rawIn ->
                    ZipInputStream(BufferedInputStream(rawIn)).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            if (!isActive) throw CancellationException("Restore cancelled")
                            val name = entry.name
                            if (!entry.isDirectory) {
                                if (!isAllowedZipEntryName(name)) {
                                    throw SecurityException("Backup archive contains unexpected path: $name")
                                }
                                when {
                                    name == ENTRY_HEADER -> {
                                        // Already validated
                                    }
                                    name == ENTRY_PAYLOAD -> {
                                        encryptedPayloadBytes = readBoundedBytes(zis, MAX_PAYLOAD_BYTES)
                                    }
                                    BLOB_ENTRY_REGEX.matches(name) -> {
                                        val blobId = name.removePrefix("blobs/").removeSuffix(".enc")
                                        val dest = File(stagingDir, "blob_$blobId.enc")
                                        copyBoundedStream(zis, dest, MAX_SINGLE_BLOB_BYTES)
                                        blobFiles[blobId] = dest
                                    }
                                }
                            }
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                } ?: throw IllegalArgumentException("Could not open backup ZIP stream.")

                val payloadEnc = encryptedPayloadBytes
                    ?: throw IllegalArgumentException("Backup archive is missing encrypted chat payload.")

                val decryptedPayloadJson = try {
                    val plainBytes = decryptGcmBytes(keys.payloadKey, payloadEnc, AAD_PAYLOAD)
                    JSONObject(String(plainBytes, Charsets.UTF_8))
                } catch (_: Exception) {
                    throw SecurityException("Encrypted payload failed integrity verification.")
                }

                // Parse friends, call records, messages, settings, avatars
                val friendsArr = decryptedPayloadJson.optJSONArray("friends") ?: JSONArray()
                val callsArr = decryptedPayloadJson.optJSONArray("callRecords") ?: JSONArray()
                val msgsArr = decryptedPayloadJson.optJSONArray("chatMessages") ?: JSONArray()
                val settingsObj = decryptedPayloadJson.optJSONObject("settings")
                val avatarsObj = decryptedPayloadJson.optJSONObject("avatars")

                val restoredFriends = mutableListOf<FriendEntity>()
                for (i in 0 until friendsArr.length()) {
                    val f = friendsArr.getJSONObject(i)
                    val peerPubKey = f.optString("publicKeyBase64", "")
                    val recomputedSafety = if (currentProfile != null && peerPubKey.isNotBlank()) {
                        CryptoManager.computeSafetyCode(currentProfile.publicKeyBase64, peerPubKey)
                    } else {
                        f.optString("safetyCode", "")
                    }
                    restoredFriends.add(
                        FriendEntity(
                            friendDeviceId = f.getString("friendDeviceId"),
                            username = f.getString("username"),
                            publicKeyBase64 = peerPubKey,
                            safetyCode = recomputedSafety,
                            lastHostAddress = f.optString("lastHostAddress", "").ifBlank { null },
                            lastPort = f.optInt("lastPort", 0),
                            addedAt = f.optLong("addedAt", System.currentTimeMillis()),
                            lastSeenAt = f.optLong("lastSeenAt", System.currentTimeMillis()),
                            isFavorite = f.optBoolean("isFavorite", false),
                            pairingSource = f.optString("pairingSource", "")
                        )
                    )
                }

                val restoredCalls = mutableListOf<CallRecordEntity>()
                for (i in 0 until callsArr.length()) {
                    val c = callsArr.getJSONObject(i)
                    restoredCalls.add(
                        CallRecordEntity(
                            callId = c.getString("callId"),
                            friendDeviceId = c.getString("friendDeviceId"),
                            friendUsername = c.optString("friendUsername", "Peer"),
                            callType = c.optString("callType", "VIDEO"),
                            direction = c.optString("direction", "INCOMING"),
                            status = c.optString("status", "COMPLETED"),
                            startedAt = c.optLong("startedAt", System.currentTimeMillis()),
                            durationSeconds = c.optLong("durationSeconds", 0L)
                        )
                    )
                }

                val archiveScope = headerJson.optString("backupScope", "FULL").ifBlank { "FULL" }
                val isSingleChatRestore = targetPeer != null

                // For single-chat restore from a FULL backup, resolve matching peer deviceId(s) by ID or username
                val matchingPeerIdsForFilter: Set<String> = if (isSingleChatRestore && archiveScope != "PEER_CHAT") {
                    val matched = mutableSetOf(targetPeer.friendDeviceId)
                    restoredFriends.filter {
                        it.friendDeviceId == targetPeer.friendDeviceId ||
                            it.username.equals(targetPeer.username, ignoreCase = true)
                    }.forEach { matched.add(it.friendDeviceId) }
                    matched
                } else {
                    emptySet()
                }

                // Restore encrypted media files into this device's hardware-backed Local Vault
                val totalBlobs = blobFiles.size
                var restoredMediaCount = 0
                var restoredAvatarCount = 0
                var processedBlobs = 0

                val restoredMessages = mutableListOf<ChatMessageEntity>()
                for (i in 0 until msgsArr.length()) {
                    if (!isActive) throw CancellationException("Restore cancelled")
                    val m = msgsArr.getJSONObject(i)
                    val rawPeerId = m.getString("peerDeviceId")
                    if (isSingleChatRestore && archiveScope != "PEER_CHAT" && rawPeerId !in matchingPeerIdsForFilter) {
                        continue
                    }
                    val peerId = if (isSingleChatRestore) targetPeer.friendDeviceId else rawPeerId
                    val isOutgoing = m.optBoolean("isOutgoing", false)
                    val senderId = if (isOutgoing) {
                        currentDeviceId
                    } else if (isSingleChatRestore) {
                        targetPeer.friendDeviceId
                    } else {
                        m.optString("senderDeviceId", peerId)
                    }
                    val fileName = m.optString("fileName", "").ifBlank { null }
                    val mime = m.optString("mediaMime", "").ifBlank { null }
                    val blobId = m.optString("mediaBlobId", "").ifBlank { null }

                    var restoredMediaPath: String? = null
                    if (blobId != null) {
                        val encBlob = blobFiles[blobId]
                        if (encBlob != null && encBlob.exists()) {
                            processedBlobs++
                            val frac = 0.34f + (0.52f * (processedBlobs.toFloat() / totalBlobs.coerceAtLeast(1).toFloat()))
                            _state.update {
                                it.copy(
                                    phase = BackupOperationPhase.RESTORING_MEDIA,
                                    progress = frac.coerceIn(0.34f, 0.86f),
                                    statusText = "Decrypting & restoring media ($processedBlobs/$totalBlobs)…",
                                    detailText = "Re-encrypting into this device's private vault",
                                    processedItems = processedBlobs,
                                    totalItems = totalBlobs
                                )
                            }
                            val fallbackExt = mime?.substringAfter('/')?.take(8) ?: "bin"
                            val destFile = ChatMediaStorage.createIncomingMediaFile(
                                context = context,
                                fileName = fileName,
                                fallbackExt = fallbackExt,
                                peerId = peerId
                            )
                            val tempDecrypted = File(stagingDir, "dec_$blobId.tmp")
                            try {
                                FileInputStream(encBlob).use { fis ->
                                    FileOutputStream(tempDecrypted).use { fos ->
                                        LocalVaultCrypto.decryptStreamWithKey(
                                            input = fis,
                                            output = fos,
                                            aesKey = keys.mediaKey,
                                            aadPrefix = "backup-blob:$blobId"
                                        )
                                    }
                                }
                                FileInputStream(tempDecrypted).use { plainIn ->
                                    LocalVaultCrypto.encryptStreamToLocalFile(
                                        context = context,
                                        input = plainIn,
                                        destFile = destFile,
                                        lengthHint = tempDecrypted.length()
                                    )
                                }
                                restoredMediaPath = destFile.absolutePath
                                restoredMediaCount++
                            } finally {
                                runCatching { tempDecrypted.delete() }
                            }
                        }
                    }

                    restoredMessages.add(
                        ChatMessageEntity(
                            messageId = m.getString("messageId"),
                            peerDeviceId = peerId,
                            senderDeviceId = senderId,
                            isOutgoing = isOutgoing,
                            messageType = m.optString("messageType", "TEXT"),
                            textContent = m.optString("textContent", ""),
                            mediaPath = restoredMediaPath,
                            mediaMime = mime,
                            fileName = fileName,
                            fileSizeBytes = m.optLong("fileSizeBytes", 0L),
                            durationSeconds = m.optLong("durationSeconds", 0L),
                            isViewOnce = m.optBoolean("isViewOnce", false),
                            isViewed = m.optBoolean("isViewed", false),
                            deliveryStatus = m.optString("deliveryStatus", "DELIVERED"),
                            isUnread = m.optBoolean("isUnread", false),
                            createdAt = m.optLong("createdAt", System.currentTimeMillis()),
                            callType = m.optString("callType", "").ifBlank { null },
                            callEndAt = m.optLong("callEndAt", 0L),
                            isVoiceNote = m.optBoolean("isVoiceNote", false),
                            viewOnceDurationSeconds = m.optLong("viewOnceDurationSeconds", 0L),
                            replyToMessageId = m.optString("replyToMessageId", "").ifBlank { null },
                            replyToSender = m.optString("replyToSender", "").ifBlank { null },
                            replyToPreview = m.optString("replyToPreview", "").ifBlank { null },
                            reactionsJson = m.optString("reactionsJson", "").ifBlank { null }
                        )
                    )
                }

                // Restore avatars (single-chat restore only updates this peer's avatar, never my avatar or other friends)
                if (avatarsObj != null) {
                    if (!isSingleChatRestore) {
                        val myBlobId = avatarsObj.optString("myAvatarBlobId", "").ifBlank { null }
                        val myHash = avatarsObj.optString("myAvatarHash", "")
                        if (myBlobId != null) {
                            blobFiles[myBlobId]?.let { encBlob ->
                                val baos = ByteArrayOutputStream()
                                FileInputStream(encBlob).use { fis ->
                                    LocalVaultCrypto.decryptStreamWithKey(
                                        input = fis,
                                        output = baos,
                                        aesKey = keys.mediaKey,
                                        aadPrefix = "backup-blob:$myBlobId"
                                    )
                                }
                                if (AvatarStore.restoreMyAvatarBytes(context, baos.toByteArray(), myHash)) {
                                    restoredAvatarCount++
                                }
                            }
                        }
                    }
                    val peersArr = avatarsObj.optJSONArray("peerAvatars") ?: JSONArray()
                    for (i in 0 until peersArr.length()) {
                        val p = peersArr.getJSONObject(i)
                        val rawPId = p.optString("peerDeviceId", "")
                        val pHash = p.optString("hash", "")
                        val bId = p.optString("blobId", "")
                        if (isSingleChatRestore && archiveScope != "PEER_CHAT" && rawPId !in matchingPeerIdsForFilter) {
                            continue
                        }
                        val targetPeerId = if (isSingleChatRestore) targetPeer.friendDeviceId else rawPId
                        if (targetPeerId.isNotBlank() && bId.isNotBlank()) {
                            blobFiles[bId]?.let { encBlob ->
                                val baos = ByteArrayOutputStream()
                                FileInputStream(encBlob).use { fis ->
                                    LocalVaultCrypto.decryptStreamWithKey(
                                        input = fis,
                                        output = baos,
                                        aesKey = keys.mediaKey,
                                        aadPrefix = "backup-blob:$bId"
                                    )
                                }
                                if (AvatarStore.savePeerAvatarBytes(context, targetPeerId, pHash, baos.toByteArray())) {
                                    restoredAvatarCount++
                                }
                            }
                        }
                    }
                }

                _state.update {
                    it.copy(
                        phase = BackupOperationPhase.WRITING_ARCHIVE,
                        progress = 0.92f,
                        statusText = if (isSingleChatRestore) {
                            "Importing chat with ${targetPeer.username}…"
                        } else {
                            "Importing into encrypted local database…"
                        },
                        detailText = if (isSingleChatRestore) {
                            "${restoredMessages.size} messages • $restoredMediaCount media files"
                        } else {
                            "${restoredMessages.size} messages • ${restoredFriends.size} friends • ${restoredCalls.size} calls"
                        }
                    )
                }

                if (isSingleChatRestore) {
                    repository.restoreBackupData(
                        friends = emptyList(),
                        callRecords = emptyList(),
                        chatMessages = restoredMessages
                    )
                } else {
                    repository.restoreBackupData(
                        friends = restoredFriends,
                        callRecords = restoredCalls,
                        chatMessages = restoredMessages
                    )
                    if (settingsObj != null) {
                        restoreSettings(settingsObj)
                    }
                }

                val summary = RestoredBackupSummary(
                    friendsRestored = if (isSingleChatRestore) 0 else restoredFriends.size,
                    messagesRestored = restoredMessages.size,
                    callRecordsRestored = if (isSingleChatRestore) 0 else restoredCalls.size,
                    mediaFilesRestored = restoredMediaCount,
                    avatarsRestored = restoredAvatarCount
                )

                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.RESTORE,
                    phase = BackupOperationPhase.COMPLETED,
                    progress = 1f,
                    statusText = if (isSingleChatRestore) {
                        "Chat with ${targetPeer.username} restored!"
                    } else {
                        "Backup restored & encrypted locally!"
                    },
                    detailText = if (isSingleChatRestore) {
                        "${summary.messagesRestored} messages • ${summary.mediaFilesRestored} media files"
                    } else {
                        "${summary.messagesRestored} messages • ${summary.friendsRestored} friends • ${summary.mediaFilesRestored} media files"
                    },
                    processedItems = totalBlobs,
                    totalItems = totalBlobs,
                    isDeviceLocked = deviceLocked,
                    restoredSummary = summary
                )
                onComplete?.invoke(
                    true,
                    if (isSingleChatRestore) {
                        "Restored ${summary.messagesRestored} messages & ${summary.mediaFilesRestored} media files for ${targetPeer.username}"
                    } else {
                        "Restored ${summary.messagesRestored} messages, ${summary.friendsRestored} friends & ${summary.mediaFilesRestored} media files"
                    }
                )
            } catch (ce: CancellationException) {
                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.RESTORE,
                    phase = BackupOperationPhase.IDLE,
                    statusText = "Restore cancelled"
                )
            } catch (e: Exception) {
                AppDiagnosticsLogger.logError("Backup", "Encrypted restore failed", e)
                val msg = e.message ?: "Failed to decrypt or restore backup."
                _state.value = BackupUiState(
                    isRunning = false,
                    mode = BackupMode.RESTORE,
                    phase = BackupOperationPhase.ERROR,
                    errorMessage = msg
                )
                onComplete?.invoke(false, msg)
            } finally {
                LocalVaultCrypto.zeroize(passwordChars)
                keys?.zeroize()
                runCatching { stagingDir.deleteRecursively() }
            }
        }
    }

    fun openBackupFolder(context: Context): Boolean {
        return try {
            val intent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareBackupZip(context: Context, uri: Uri, fileName: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, fileName)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Share Encrypted Backup ZIP").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun saveZipToOurCallBackupFolder(sourceZip: File, zipFileName: String): Pair<Uri, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relativeDir = "${Environment.DIRECTORY_DOWNLOADS}/$BACKUP_FOLDER_NAME"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, zipFileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, relativeDir)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create backup ZIP in Downloads/$BACKUP_FOLDER_NAME")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceZip).use { input ->
                    input.copyTo(out, 64 * 1024)
                }
            } ?: throw IllegalStateException("Could not write backup ZIP to Downloads/$BACKUP_FOLDER_NAME")
            val doneValues = ContentValues().apply {
                put(MediaStore.Downloads.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            uri to "Downloads/$BACKUP_FOLDER_NAME"
        } else {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val folder = File(baseDir, BACKUP_FOLDER_NAME).apply { mkdirs() }
            val dest = File(folder, zipFileName)
            FileInputStream(sourceZip).use { input ->
                FileOutputStream(dest).use { out ->
                    input.copyTo(out, 64 * 1024)
                }
            }
            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, dest)
            uri to "OurCall/$BACKUP_FOLDER_NAME"
        }
    }

    private fun cleanupPartialSavedZip(mediaStoreUri: Uri?, legacyFile: File?) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mediaStoreUri != null) {
                context.contentResolver.delete(mediaStoreUri, null, null)
            }
            legacyFile?.delete()
        } catch (_: Exception) {
        }
    }

    private fun extractHeaderJsonFromZip(input: InputStream): JSONObject? {
        ZipInputStream(BufferedInputStream(input)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name == ENTRY_HEADER) {
                    val bytes = readBoundedBytes(zis, MAX_HEADER_BYTES)
                    return JSONObject(String(bytes, Charsets.UTF_8))
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return null
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Long): ByteArray {
        val baos = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw SecurityException("Backup entry exceeded safe size limit.")
            }
            baos.write(buf, 0, read)
        }
        return baos.toByteArray()
    }

    private fun copyBoundedStream(input: InputStream, dest: File, maxBytes: Long) {
        val buf = ByteArray(32 * 1024)
        var total = 0L
        FileOutputStream(dest).use { out ->
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw SecurityException("Encrypted media blob exceeded safe size limit.")
                }
                out.write(buf, 0, read)
            }
            out.flush()
        }
    }

    private fun buildPayloadJson(
        createdAt: Long,
        sourceUsername: String,
        sourceDeviceId: String,
        friends: List<FriendEntity>,
        callRecords: List<CallRecordEntity>,
        chatMessages: List<ChatMessageEntity>,
        messageIdToBlobId: Map<String, String>,
        settings: UserSettings,
        myAvatarBlobId: String?,
        myAvatarHash: String,
        peerAvatarEntries: List<Triple<String, String, String>>
    ): JSONObject {
        val friendsArr = JSONArray()
        friends.forEach { f ->
            friendsArr.put(
                JSONObject().apply {
                    put("friendDeviceId", f.friendDeviceId)
                    put("username", f.username)
                    put("publicKeyBase64", f.publicKeyBase64)
                    put("safetyCode", f.safetyCode)
                    put("lastHostAddress", f.lastHostAddress.orEmpty())
                    put("lastPort", f.lastPort)
                    put("addedAt", f.addedAt)
                    put("lastSeenAt", f.lastSeenAt)
                    put("isFavorite", f.isFavorite)
                    put("pairingSource", f.pairingSource)
                }
            )
        }

        val callsArr = JSONArray()
        callRecords.forEach { c ->
            callsArr.put(
                JSONObject().apply {
                    put("callId", c.callId)
                    put("friendDeviceId", c.friendDeviceId)
                    put("friendUsername", c.friendUsername)
                    put("callType", c.callType)
                    put("direction", c.direction)
                    put("status", c.status)
                    put("startedAt", c.startedAt)
                    put("durationSeconds", c.durationSeconds)
                }
            )
        }

        val msgsArr = JSONArray()
        chatMessages.forEach { m ->
            msgsArr.put(
                JSONObject().apply {
                    put("messageId", m.messageId)
                    put("peerDeviceId", m.peerDeviceId)
                    put("senderDeviceId", m.senderDeviceId)
                    put("isOutgoing", m.isOutgoing)
                    put("messageType", m.messageType)
                    put("textContent", m.textContent)
                    put("mediaBlobId", messageIdToBlobId[m.messageId].orEmpty())
                    put("mediaMime", m.mediaMime.orEmpty())
                    put("fileName", m.fileName.orEmpty())
                    put("fileSizeBytes", m.fileSizeBytes)
                    put("durationSeconds", m.durationSeconds)
                    put("isViewOnce", m.isViewOnce)
                    put("isViewed", m.isViewed)
                    put("deliveryStatus", m.deliveryStatus)
                    put("isUnread", m.isUnread)
                    put("createdAt", m.createdAt)
                    put("callType", m.callType.orEmpty())
                    put("callEndAt", m.callEndAt)
                    put("isVoiceNote", m.isVoiceNote)
                    put("viewOnceDurationSeconds", m.viewOnceDurationSeconds)
                    put("replyToMessageId", m.replyToMessageId.orEmpty())
                    put("replyToSender", m.replyToSender.orEmpty())
                    put("replyToPreview", m.replyToPreview.orEmpty())
                    put("reactionsJson", m.reactionsJson.orEmpty())
                }
            )
        }

        val settingsObj = JSONObject().apply {
            put("publicDiscoverable", settings.publicDiscoverable)
            put("secureScreenEnabled", settings.secureScreenEnabled)
            put("noiseSuppressionEnabled", settings.noiseSuppressionEnabled)
            put("themeMode", settings.themeMode.name)
            put("themePreset", settings.themePreset.name)
            put("backgroundStyle", settings.backgroundStyle.name)
            put("surfaceTransparency", settings.surfaceTransparency.toDouble())
            put("videoQualityPreset", settings.videoQualityPreset.name)
            put("cameraResolution", settings.cameraResolution.name)
            put("cameraFps", settings.cameraFps.fps)
            put("screenShareResolution", settings.screenShareResolution.name)
            put("screenShareFps", settings.screenShareFps.fps)
            put("adaptiveBitrateEnabled", settings.adaptiveBitrateEnabled)
            put("saveChatMediaToGallery", settings.saveChatMediaToGallery)
            put("autoCheckUpdates", settings.autoCheckUpdates)
        }

        val peerAvatarsArr = JSONArray()
        peerAvatarEntries.forEach { (peerId, hash, blobId) ->
            peerAvatarsArr.put(
                JSONObject().apply {
                    put("peerDeviceId", peerId)
                    put("hash", hash)
                    put("blobId", blobId)
                }
            )
        }
        val avatarsObj = JSONObject().apply {
            put("myAvatarBlobId", myAvatarBlobId.orEmpty())
            put("myAvatarHash", myAvatarHash)
            put("peerAvatars", peerAvatarsArr)
        }

        return JSONObject().apply {
            put("backupVersion", FORMAT_VERSION)
            put("createdAt", createdAt)
            put("sourceUsername", sourceUsername)
            put("sourceDeviceId", sourceDeviceId)
            put("friends", friendsArr)
            put("callRecords", callsArr)
            put("chatMessages", msgsArr)
            put("settings", settingsObj)
            put("avatars", avatarsObj)
        }
    }

    private suspend fun restoreSettings(obj: JSONObject) {
        if (obj.has("publicDiscoverable")) repository.setPublicDiscoverable(obj.optBoolean("publicDiscoverable", true))
        if (obj.has("secureScreenEnabled")) repository.setSecureScreenEnabled(obj.optBoolean("secureScreenEnabled", false))
        if (obj.has("noiseSuppressionEnabled")) repository.setNoiseSuppressionEnabled(obj.optBoolean("noiseSuppressionEnabled", true))
        ThemeMode.entries.firstOrNull { it.name == obj.optString("themeMode") }?.let { repository.setThemeMode(it) }
        AppThemePreset.entries.firstOrNull { it.name == obj.optString("themePreset") }?.let { repository.setThemePreset(it) }
        AppBackgroundStyle.entries.firstOrNull { it.name == obj.optString("backgroundStyle") }?.let { repository.setBackgroundStyle(it) }
        if (obj.has("surfaceTransparency")) {
            repository.setSurfaceTransparency(obj.optDouble("surfaceTransparency", 0.94).toFloat())
        }
        VideoQualityPreset.entries.firstOrNull { it.name == obj.optString("videoQualityPreset") }?.let {
            repository.setVideoQualityPreset(it)
        }
        ResolutionOption.entries.firstOrNull { it.name == obj.optString("cameraResolution") }?.let {
            repository.setCameraResolution(it)
        }
        FpsOption.entries.firstOrNull { it.fps == obj.optInt("cameraFps", 60) }?.let {
            repository.setCameraFps(it)
        }
        ResolutionOption.entries.firstOrNull { it.name == obj.optString("screenShareResolution") }?.let {
            repository.setScreenShareResolution(it)
        }
        FpsOption.entries.firstOrNull { it.fps == obj.optInt("screenShareFps", 60) }?.let {
            repository.setScreenShareFps(it)
        }
        if (obj.has("adaptiveBitrateEnabled")) {
            repository.setAdaptiveBitrateEnabled(obj.optBoolean("adaptiveBitrateEnabled", true))
        }
        if (obj.has("saveChatMediaToGallery")) {
            repository.setSaveChatMediaToGallery(obj.optBoolean("saveChatMediaToGallery", false))
        }
        if (obj.has("autoCheckUpdates")) {
            repository.setAutoCheckUpdates(obj.optBoolean("autoCheckUpdates", true))
        }
    }
}
