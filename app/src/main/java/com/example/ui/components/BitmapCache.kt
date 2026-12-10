package com.example.ui.components

import android.content.Context
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.example.crypto.LocalVaultCrypto
import java.io.File

/**
 * Memory-bounded LruCache for Home and Chat image thumbnails so rapid scrolling
 * stays locked at 90-165Hz without repeated disk decoding.
 * Transparently decrypts AES-256-GCM (`OCF1`) local vault images in RAM with zero plaintext disk writes.
 */
object OurCallBitmapCache {
    private val cache = LruCache<String, ImageBitmap>(48)

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun loadThumbnail(path: String?, maxDimPx: Int = 512): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        val key = "$path#$maxDimPx"
        cache.get(key)?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val ctx = appContext
            val bmp = if (ctx != null && LocalVaultCrypto.isEncryptedFile(file)) {
                val bytes = LocalVaultCrypto.readDecryptedLocalBytes(ctx, file) ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap() ?: return null
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(path, opts)?.asImageBitmap() ?: return null
            }
            cache.put(key, bmp)
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun getThumbnail(path: String?, sampleSize: Int = 2): ImageBitmap? {
        val maxDim = when {
            sampleSize >= 6 -> 180
            sampleSize >= 4 -> 320
            sampleSize >= 2 -> 640
            else -> 1280
        }
        return loadThumbnail(path, maxDim)
    }

    fun evict(path: String?) {
        if (path.isNullOrBlank()) return
        cache.evictAll()
    }
}
