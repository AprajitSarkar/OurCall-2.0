package com.example.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * Memory-bounded LruCache for Home and Chat image thumbnails so rapid scrolling
 * stays locked at 90-165Hz without repeated disk decoding.
 */
object OurCallBitmapCache {
    private val cache = LruCache<String, ImageBitmap>(48)

    fun loadThumbnail(path: String?, maxDimPx: Int = 512): ImageBitmap? {
        if (path.isNullOrBlank()) return null
        val key = "$path#$maxDimPx"
        cache.get(key)?.let { return it }
        val file = File(path)
        if (!file.exists()) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > maxDimPx || bounds.outHeight / sample > maxDimPx) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(path, opts)?.asImageBitmap() ?: return null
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
