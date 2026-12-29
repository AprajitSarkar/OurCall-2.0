package com.example.chat

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.crypto.LocalVaultCrypto
import com.example.diagnostics.AppDiagnosticsLogger
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Manages strictly private per-peer on-device chat/in-call media storage with:
 * - Automatic AES-256-GCM at-rest file encryption (`OCF1` chunked format via LocalVaultCrypto)
 *   so inspecting the app's private directory exposes zero readable images, videos, audio, or files.
 * - Zero-permission MediaStore export to public Gallery (stream-decrypted on demand).
 * - Ephemeral decrypted playback/FileProvider sharing when external apps or VideoView require a file.
 * - Secure View-Once deletion.
 */
object ChatMediaStorage {

    private const val MEDIA_DIR = "ourcall_chat_media"

    private fun ensureDir(context: Context, peerId: String = "shared"): File {
        val safePeer = peerId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(36).ifBlank { "shared" }
        val dir = File(File(context.filesDir, MEDIA_DIR), safePeer)
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun createVoiceNoteFile(context: Context, peerId: String = "shared"): File {
        return File(
            ensureDir(context, peerId),
            "voice_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.m4a"
        )
    }

    fun createCameraCaptureFile(context: Context, peerId: String = "shared", isVideo: Boolean): File {
        val ext = if (isVideo) "mp4" else "jpg"
        val prefix = if (isVideo) "cam_vid" else "cam_img"
        return File(
            ensureDir(context, peerId),
            "${prefix}_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$ext"
        )
    }

    fun createIncomingMediaFile(
        context: Context,
        fileName: String?,
        fallbackExt: String,
        peerId: String = "shared"
    ): File {
        val safeName = fileName
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.take(48)
            ?.takeIf { it.isNotBlank() }
            ?: "media_${System.currentTimeMillis()}.$fallbackExt"
        return File(ensureDir(context, peerId), "${UUID.randomUUID().toString().take(8)}_$safeName")
    }

    /**
     * Copies a user-picked URI directly into an AES-256-GCM encrypted file inside private app storage.
     * Returns (encryptedFile, displayName, originalPlaintextSizeBytes).
     */
    fun copyUriToPrivateFile(
        context: Context,
        uri: Uri,
        fallbackExt: String,
        peerId: String = "shared"
    ): Triple<File, String, Long>? {
        return try {
            val resolver = context.contentResolver
            var displayName: String? = null
            var declaredSize = -1L
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) declaredSize = cursor.getLong(sizeIdx)
                }
            }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val extFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            val ext = displayName?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                ?: extFromMime
                ?: fallbackExt
            val dest = createIncomingMediaFile(context, displayName ?: "share.$ext", ext, peerId)
            var countedBytes = 0L
            resolver.openInputStream(uri)?.use { input ->
                val countingIn = object : InputStream() {
                    override fun read(): Int {
                        val b = input.read()
                        if (b >= 0) countedBytes++
                        return b
                    }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        val n = input.read(b, off, len)
                        if (n > 0) countedBytes += n
                        return n
                    }
                }
                LocalVaultCrypto.encryptStreamToLocalFile(
                    context = context,
                    input = countingIn,
                    destFile = dest,
                    lengthHint = declaredSize
                )
            } ?: return null
            val effectiveSize = if (countedBytes > 0L) countedBytes else declaredSize.coerceAtLeast(dest.length())
            Triple(dest, displayName ?: dest.name, effectiveSize)
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("MediaStorage", "Failed to encrypt selected URI", e)
            null
        }
    }

    /**
     * Saves incoming P2P media bytes directly as an AES-256-GCM encrypted file on disk.
     */
    fun saveBytesToPrivateFile(
        context: Context,
        bytes: ByteArray,
        fileName: String?,
        fallbackExt: String,
        peerId: String = "shared"
    ): File {
        val dest = createIncomingMediaFile(context, fileName, fallbackExt, peerId)
        LocalVaultCrypto.encryptBytesToLocalFile(context, bytes, dest)
        return dest
    }

    /**
     * Encrypts a freshly captured voice note or camera photo/video in-place so nothing remains plaintext on disk.
     */
    fun ensureEncryptedAtRest(context: Context, file: File): Boolean {
        return LocalVaultCrypto.ensureLocalFileEncrypted(context, file)
    }

    /**
     * Background migration helper: encrypts any legacy unencrypted files inside `ourcall_chat_media/`.
     */
    fun encryptAllExistingPrivateMedia(context: Context) {
        try {
            val root = File(context.applicationContext.filesDir, MEDIA_DIR)
            if (!root.exists()) return
            root.walkTopDown()
                .filter { it.isFile && !it.name.endsWith(".tmp") }
                .forEach { file ->
                    if (!LocalVaultCrypto.isEncryptedFile(file)) {
                        LocalVaultCrypto.ensureLocalFileEncrypted(context, file)
                    }
                }
        } catch (_: Exception) {
        }
    }

    fun readDecryptedBytes(context: Context, filePath: String?): ByteArray? {
        if (filePath.isNullOrBlank()) return null
        return LocalVaultCrypto.readDecryptedLocalBytes(context, File(filePath))
    }

    fun readDecryptedBytes(context: Context, file: File): ByteArray? {
        return LocalVaultCrypto.readDecryptedLocalBytes(context, file)
    }

    fun openDecryptedStream(context: Context, file: File): InputStream {
        return LocalVaultCrypto.openDecryptedLocalInputStream(context, file)
    }

    fun getPlaintextSize(file: File): Long {
        return LocalVaultCrypto.getLocalPlaintextLength(file)
    }

    fun prepareEphemeralPlaybackFile(
        context: Context,
        filePath: String?,
        preferredName: String? = null
    ): File? {
        if (filePath.isNullOrBlank()) return null
        return LocalVaultCrypto.materializeEphemeralPlaybackFile(context, File(filePath), preferredName)
    }

    /**
     * Opens any received/sent file (PDF, audio track, ZIP, DOC, image, video) with a
     * supported installed app via Android FileProvider + ACTION_VIEW chooser,
     * transparently decrypting to an ephemeral cache file when encrypted at rest.
     */
    fun openWithSupportedApp(context: Context, filePath: String?, mimeType: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        val sourceFile = File(filePath)
        if (!sourceFile.exists()) return false
        val openableFile = LocalVaultCrypto.materializeEphemeralPlaybackFile(context, sourceFile) ?: return false
        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, openableFile)
            val ext = openableFile.extension.lowercase()
            val resolvedMime = mimeType?.takeIf { it.isNotBlank() && it != "*/*" }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: "*/*"
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, resolvedMime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "Open with").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("FileOpen", "Unable to open file ${sourceFile.name}", e)
            false
        }
    }

    /**
     * Zero-permission MediaStore export to the user's Gallery / Downloads (stream-decrypted on the fly).
     */
    fun saveFileToPublicGallery(context: Context, file: File, mimeType: String): Boolean {
        if (!file.exists()) return false
        return try {
            val resolver = context.contentResolver
            val isImage = mimeType.startsWith("image/")
            val isVideo = mimeType.startsWith("video/")
            val isAudio = mimeType.startsWith("audio/")

            val collection: Uri = when {
                isImage -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                isVideo -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                isAudio -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> MediaStore.Downloads.EXTERNAL_CONTENT_URI
                else -> MediaStore.Files.getContentUri("external")
            }

            val relativeDir = when {
                isImage -> "${Environment.DIRECTORY_PICTURES}/OurCall"
                isVideo -> "${Environment.DIRECTORY_MOVIES}/OurCall"
                isAudio -> "${Environment.DIRECTORY_MUSIC}/OurCall"
                else -> "${Environment.DIRECTORY_DOWNLOADS}/OurCall"
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(collection, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                LocalVaultCrypto.openDecryptedLocalInputStream(context, file).use { input ->
                    input.copyTo(out)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("MediaStorage", "Failed exporting ${file.name} to Gallery", e)
            false
        }
    }

    /**
     * Zero-permission MediaStore export of an in-memory Bitmap directly to the device Gallery
     * (`Pictures/OurCall`) as a high-quality JPEG.
     */
    fun saveBitmapToPublicGallery(
        context: Context,
        bitmap: Bitmap,
        fileName: String,
        quality: Int = 90
    ): Boolean {
        return try {
            val resolver = context.contentResolver
            val safeName = if (fileName.endsWith(".jpg", ignoreCase = true) ||
                fileName.endsWith(".jpeg", ignoreCase = true)
            ) {
                fileName
            } else {
                "$fileName.jpg"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OurCall")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val wrote = resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 100), out)
            } ?: false
            if (!wrote) {
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("MediaStorage", "Failed exporting screenshot $fileName to Gallery", e)
            false
        }
    }

    /**
     * Zero-permission MediaStore export of raw JPEG bytes directly to the device Gallery
     * (`Pictures/OurCall`) without re-encoding.
     */
    fun saveJpegBytesToPublicGallery(context: Context, jpegBytes: ByteArray, fileName: String): Boolean {
        if (jpegBytes.isEmpty()) return false
        return try {
            val resolver = context.contentResolver
            val safeName = if (fileName.endsWith(".jpg", ignoreCase = true) ||
                fileName.endsWith(".jpeg", ignoreCase = true)
            ) {
                fileName
            } else {
                "$fileName.jpg"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OurCall")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return false
            val wrote = resolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
                out.flush()
                true
            } ?: false
            if (!wrote) {
                runCatching { resolver.delete(uri, null, null) }
                return false
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("MediaStorage", "Failed exporting HD photo $fileName to Gallery", e)
            false
        }
    }

    fun secureDelete(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun deleteAllMedia(context: Context) {
        try {
            val root = File(context.applicationContext.filesDir, MEDIA_DIR)
            if (root.exists()) {
                root.deleteRecursively()
            }
        } catch (_: Exception) {
        }
    }
}
