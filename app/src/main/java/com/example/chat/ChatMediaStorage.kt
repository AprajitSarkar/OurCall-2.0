package com.example.chat

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.diagnostics.AppDiagnosticsLogger
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Manages strictly private per-peer on-device chat/in-call media storage with
 * zero-permission MediaStore export to public Gallery, FileProvider external opening,
 * and secure View-Once deletion.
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

    fun copyUriToPrivateFile(
        context: Context,
        uri: Uri,
        fallbackExt: String,
        peerId: String = "shared"
    ): Triple<File, String, Long>? {
        return try {
            val resolver = context.contentResolver
            var displayName: String? = null
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = cursor.getString(idx)
                }
            }
            val mime = resolver.getType(uri) ?: "application/octet-stream"
            val extFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            val ext = displayName?.substringAfterLast('.', "")?.takeIf { it.isNotBlank() }
                ?: extFromMime
                ?: fallbackExt
            val dest = createIncomingMediaFile(context, displayName ?: "share.$ext", ext, peerId)
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            Triple(dest, displayName ?: dest.name, dest.length())
        } catch (e: Exception) {
            AppDiagnosticsLogger.logError("MediaStorage", "Failed to copy selected URI", e)
            null
        }
    }

    fun saveBytesToPrivateFile(
        context: Context,
        bytes: ByteArray,
        fileName: String?,
        fallbackExt: String,
        peerId: String = "shared"
    ): File {
        val dest = createIncomingMediaFile(context, fileName, fallbackExt, peerId)
        FileOutputStream(dest).use { it.write(bytes) }
        return dest
    }

    /**
     * Opens any received/sent file (PDF, audio track, APK, ZIP, DOC, image, video) with a
     * supported installed app via Android FileProvider + ACTION_VIEW chooser.
     */
    fun openWithSupportedApp(context: Context, filePath: String?, mimeType: String?): Boolean {
        if (filePath.isNullOrBlank()) return false
        val file = File(filePath)
        if (!file.exists()) return false
        return try {
            val authority = "${context.packageName}.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            val ext = file.extension.lowercase()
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
            AppDiagnosticsLogger.logError("FileOpen", "Unable to open file ${file.name}", e)
            false
        }
    }

    /**
     * Zero-permission MediaStore export to the user's Gallery / Downloads.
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
                FileInputStream(file).use { input ->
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
}
