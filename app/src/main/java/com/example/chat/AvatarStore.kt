package com.example.chat

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.crypto.LocalVaultCrypto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight, encrypted-at-rest local avatar store for OurCall.
 * Stores the user's own compressed square profile photo and peer profile photos synced
 * automatically over E2EE P2P signaling, encrypted on disk via LocalVaultCrypto.
 */
object AvatarStore {
    private const val AVATAR_DIR = "avatars"
    private const val MY_AVATAR_FILE = "my_avatar.jpg"
    private const val MY_AVATAR_HASH_FILE = "my_avatar.hash"
    private const val TARGET_SIZE_PX = 512
    private const val JPEG_QUALITY = 82
    private const val MAX_SINGLE_PACKET_BYTES = 52 * 1024

    @Volatile
    private var appContext: Context? = null

    private val _myAvatarVersion = MutableStateFlow(0L)
    val myAvatarVersion: StateFlow<Long> = _myAvatarVersion.asStateFlow()

    private val _peerAvatarVersions = MutableStateFlow<Map<String, Long>>(emptyMap())
    val peerAvatarVersions: StateFlow<Map<String, Long>> = _peerAvatarVersions.asStateFlow()

    // Maps lowercase username -> deviceId so screens that only have a username can also display avatars
    private val usernameToDeviceId = ConcurrentHashMap<String, String>()
    private val bitmapMemoryCache = ConcurrentHashMap<String, Pair<Long, Bitmap>>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun dir(context: Context): File {
        appContext = context.applicationContext
        val d = File(context.applicationContext.filesDir, AVATAR_DIR)
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun safeId(deviceId: String): String {
        return deviceId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
    }

    fun registerPeerUsername(deviceId: String, username: String) {
        if (deviceId.isNotBlank() && username.isNotBlank()) {
            usernameToDeviceId[username.trim().lowercase()] = deviceId
        }
    }

    fun resolveDeviceIdForUsername(username: String): String? {
        if (username.isBlank()) return null
        return usernameToDeviceId[username.trim().lowercase()]
    }

    fun getMyAvatarFile(context: Context): File = File(dir(context), MY_AVATAR_FILE)

    fun getPeerAvatarFile(context: Context, peerDeviceId: String): File =
        File(dir(context), "peer_${safeId(peerDeviceId)}.jpg")

    fun getMyAvatarHash(context: Context): String {
        val hashFile = File(dir(context), MY_AVATAR_HASH_FILE)
        val imgFile = getMyAvatarFile(context)
        if (!imgFile.exists() || imgFile.length() <= 0L) return ""
        return runCatching { hashFile.readText().trim() }.getOrDefault("")
    }

    fun getPeerAvatarHash(context: Context, peerDeviceId: String): String {
        val hashFile = File(dir(context), "peer_${safeId(peerDeviceId)}.hash")
        val imgFile = getPeerAvatarFile(context, peerDeviceId)
        if (!imgFile.exists() || imgFile.length() <= 0L) return ""
        return runCatching { hashFile.readText().trim() }.getOrDefault("")
    }

    fun getMyAvatarBytes(context: Context): ByteArray? {
        val file = getMyAvatarFile(context)
        if (!file.exists() || file.length() <= 0L) return null
        return LocalVaultCrypto.readDecryptedLocalBytes(context, file)
    }

    fun getPeerAvatarBytes(context: Context, peerDeviceId: String): ByteArray? {
        if (peerDeviceId.isBlank()) return null
        val file = getPeerAvatarFile(context, peerDeviceId)
        if (!file.exists() || file.length() <= 0L) return null
        return LocalVaultCrypto.readDecryptedLocalBytes(context, file)
    }

    fun copyPeerAvatar(context: Context, oldPeerDeviceId: String, newPeerDeviceId: String): Boolean {
        if (oldPeerDeviceId.isBlank() || newPeerDeviceId.isBlank() || oldPeerDeviceId == newPeerDeviceId) {
            return false
        }
        val bytes = getPeerAvatarBytes(context, oldPeerDeviceId) ?: return false
        val hash = getPeerAvatarHash(context, oldPeerDeviceId)
        val saved = savePeerAvatarBytes(context, newPeerDeviceId, hash, bytes)
        if (saved) {
            clearPeerAvatar(context, oldPeerDeviceId)
        }
        return saved
    }

    fun loadCachedBitmap(file: File, versionStamp: Long): Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        val key = file.absolutePath
        val existing = bitmapMemoryCache[key]
        val effectiveStamp = if (versionStamp > 0L) versionStamp else file.lastModified()
        if (existing != null && existing.first == effectiveStamp && !existing.second.isRecycled) {
            return existing.second
        }
        val decoded = runCatching {
            val ctx = appContext
            if (ctx != null && LocalVaultCrypto.isEncryptedFile(file)) {
                val bytes = LocalVaultCrypto.readDecryptedLocalBytes(ctx, file) ?: return null
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            } else {
                BitmapFactory.decodeFile(file.absolutePath)
            }
        }.getOrNull() ?: return null
        if (bitmapMemoryCache.size > 48) {
            bitmapMemoryCache.clear()
        }
        bitmapMemoryCache[key] = effectiveStamp to decoded
        return decoded
    }

    /**
     * Decodes a picked photo Uri via Android Photo Picker, center-crops to a crisp 640x640 JPEG
     * (~35–65 KB for fast P2P sync and sharp full-screen zooming), encrypts locally, and returns the short hash.
     */
    fun saveMyAvatarFromUri(context: Context, uri: Uri): String? {
        return try {
            val resolver = context.applicationContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > TARGET_SIZE_PX * 3 &&
                (bounds.outHeight / sampleSize) > TARGET_SIZE_PX * 3
            ) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
                ?: return null

            val minSide = minOf(raw.width, raw.height).coerceAtLeast(1)
            val cropX = ((raw.width - minSide) / 2).coerceAtLeast(0)
            val cropY = ((raw.height - minSide) / 2).coerceAtLeast(0)
            val cropped = Bitmap.createBitmap(raw, cropX, cropY, minSide, minSide)
            val scaled = if (minSide != TARGET_SIZE_PX) {
                Bitmap.createScaledBitmap(cropped, TARGET_SIZE_PX, TARGET_SIZE_PX, true)
            } else {
                cropped
            }

            saveMyAvatarFromBitmap(context, scaled).also {
                if (scaled !== cropped) scaled.recycle()
                if (cropped !== raw) cropped.recycle()
                raw.recycle()
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decodes a camera or gallery photo Uri into an orientation-corrected Bitmap capped at ~1600px
     * so the interactive circular profile cropper stays responsive and low-memory.
     */
    fun decodeUriForCropper(context: Context, uri: Uri, maxDimensionPx: Int = 1600): Bitmap? {
        return try {
            val resolver = context.applicationContext.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while ((bounds.outWidth / sampleSize) > maxDimensionPx &&
                (bounds.outHeight / sampleSize) > maxDimensionPx
            ) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val orientation = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.preScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.preScale(-1f, 1f)
                }
                else -> return decoded
            }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Compresses an already-cropped Bitmap to a square 512x512 JPEG for fast P2P sync,
     * encrypts locally with LocalVaultCrypto, updates cache/version, and returns the short hash.
     */
    fun saveMyAvatarFromBitmap(context: Context, bitmap: Bitmap): String? {
        return try {
            val minSide = minOf(bitmap.width, bitmap.height).coerceAtLeast(1)
            val square = if (bitmap.width != bitmap.height) {
                val x = ((bitmap.width - minSide) / 2).coerceAtLeast(0)
                val y = ((bitmap.height - minSide) / 2).coerceAtLeast(0)
                Bitmap.createBitmap(bitmap, x, y, minSide, minSide)
            } else {
                bitmap
            }
            val scaled = if (square.width != TARGET_SIZE_PX || square.height != TARGET_SIZE_PX) {
                Bitmap.createScaledBitmap(square, TARGET_SIZE_PX, TARGET_SIZE_PX, true)
            } else {
                square
            }

            val baos = ByteArrayOutputStream()
            var quality = JPEG_QUALITY
            scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            while (baos.size() > MAX_SINGLE_PACKET_BYTES && quality > 54) {
                baos.reset()
                quality -= 10
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            }
            val bytes = baos.toByteArray()

            if (scaled !== square) scaled.recycle()
            if (square !== bitmap) square.recycle()

            if (bytes.isEmpty()) return null
            val hash = sha256Short(bytes)
            val targetFile = getMyAvatarFile(context)
            LocalVaultCrypto.encryptBytesToLocalFile(context, bytes, targetFile)
            File(dir(context), MY_AVATAR_HASH_FILE).writeText(hash)
            bitmapMemoryCache.remove(targetFile.absolutePath)
            _myAvatarVersion.value = System.currentTimeMillis()
            hash
        } catch (_: Exception) {
            null
        }
    }

    fun restoreMyAvatarBytes(context: Context, bytes: ByteArray, expectedHash: String): Boolean {
        if (bytes.isEmpty() || bytes.size > 1024 * 1024) return false
        return try {
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            val targetFile = getMyAvatarFile(context)
            LocalVaultCrypto.encryptBytesToLocalFile(context, bytes, targetFile)
            val hash = expectedHash.ifBlank { sha256Short(bytes) }
            File(dir(context), MY_AVATAR_HASH_FILE).writeText(hash)
            val now = System.currentTimeMillis()
            bitmapMemoryCache[targetFile.absolutePath] = now to decoded
            _myAvatarVersion.value = now
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearMyAvatar(context: Context) {
        val f = getMyAvatarFile(context)
        runCatching { f.delete() }
        runCatching { File(dir(context), MY_AVATAR_HASH_FILE).delete() }
        bitmapMemoryCache.remove(f.absolutePath)
        _myAvatarVersion.value = System.currentTimeMillis()
    }

    fun clearPeerAvatar(context: Context, peerDeviceId: String) {
        if (peerDeviceId.isBlank()) return
        val f = getPeerAvatarFile(context, peerDeviceId)
        runCatching { f.delete() }
        runCatching { File(dir(context), "peer_${safeId(peerDeviceId)}.hash").delete() }
        bitmapMemoryCache.remove(f.absolutePath)
        val now = System.currentTimeMillis()
        _peerAvatarVersions.update { it + (peerDeviceId to now) }
    }

    fun clearAllPeerAvatars(context: Context) {
        runCatching {
            dir(context).listFiles()?.forEach { file ->
                if (file.name.startsWith("peer_")) {
                    file.delete()
                }
            }
        }
        bitmapMemoryCache.clear()
        usernameToDeviceId.clear()
        _peerAvatarVersions.value = emptyMap()
    }

    fun savePeerAvatarBytes(
        context: Context,
        peerDeviceId: String,
        expectedHash: String,
        bytes: ByteArray
    ): Boolean {
        if (peerDeviceId.isBlank() || bytes.isEmpty() || bytes.size > 512 * 1024) return false
        return try {
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return false
            val targetFile = getPeerAvatarFile(context, peerDeviceId)
            LocalVaultCrypto.encryptBytesToLocalFile(context, bytes, targetFile)
            val hash = expectedHash.ifBlank { sha256Short(bytes) }
            File(dir(context), "peer_${safeId(peerDeviceId)}.hash").writeText(hash)
            val now = System.currentTimeMillis()
            bitmapMemoryCache[targetFile.absolutePath] = now to decoded
            _peerAvatarVersions.update { it + (peerDeviceId to now) }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun encryptAllExistingAvatars(context: Context) {
        try {
            val avatarDir = dir(context)
            avatarDir.listFiles()?.forEach { file ->
                if (file.isFile && file.extension.equals("jpg", ignoreCase = true) && !LocalVaultCrypto.isEncryptedFile(file)) {
                    LocalVaultCrypto.ensureLocalFileEncrypted(context, file)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun sha256Short(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
