package com.example.btproject2.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Base64
import android.util.LruCache
import com.example.btproject2.models.MomentPhoto
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Single photo storage & caching helper for Family Moments.
 *
 * Resizes selected photos on-device to <= 720px and <= 160 KB JPEG, caches decoded Bitmaps
 * locally in RAM + disk cacheDir, and transparently supports future external cloud URLs (photoUrl).
 */
object MomentPhotoStorageHelper {

    private const val MAX_EDGE_PX = 720
    private const val TARGET_MAX_RAW_BYTES = 160 * 1024
    private const val CACHE_DIR_NAME = "moment_photos_cache"

    private val memoryCache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxKb / 10).coerceIn(4096, 20480)
        object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, value: Bitmap): Int {
                return (value.byteCount / 1024).coerceAtLeast(1)
            }
        }
    }

    fun compressUriToMomentPhoto(context: Context, uri: Uri): MomentPhoto? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) return null

            var inSample = 1
            val maxSrc = max(srcW, srcH)
            while (maxSrc / (inSample * 2) >= MAX_EDGE_PX) {
                inSample *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val result = compressBitmapToMomentPhoto(context, decoded)
            if (!decoded.isRecycled && result == null) {
                decoded.recycle()
            }
            result
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun compressBitmapToMomentPhoto(context: Context, srcBitmap: Bitmap): MomentPhoto? {
        return try {
            val scaled = scaleDownIfNeeded(srcBitmap, MAX_EDGE_PX)
            val compressedBytes = compressToTargetSize(scaled, TARGET_MAX_RAW_BYTES)
            val photoId = "mp_${UUID.randomUUID().toString().take(12)}"
            val base64 = Base64.encodeToString(compressedBytes, Base64.NO_WRAP)
            val sizeKb = (compressedBytes.size / 1024).coerceAtLeast(1)

            cacheBytesToDisk(context, photoId, compressedBytes)
            memoryCache.put(photoId, scaled)

            MomentPhoto(
                id = photoId,
                photoUrl = "",
                photoBase64 = base64,
                width = scaled.width,
                height = scaled.height,
                sizeKb = sizeKb
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun loadBitmap(context: Context, photo: MomentPhoto): Bitmap? {
        val cacheKey = cacheKeyFor(photo)
        memoryCache.get(cacheKey)?.takeIf { !it.isRecycled }?.let { return it }

        val diskFile = getDiskCacheFile(context, cacheKey)
        if (diskFile.exists() && diskFile.length() > 0L) {
            val fromDisk = BitmapFactory.decodeFile(diskFile.absolutePath)
            if (fromDisk != null) {
                memoryCache.put(cacheKey, fromDisk)
                return fromDisk
            }
        }

        if (photo.photoUrl.startsWith("http", ignoreCase = true)) {
            val downloaded = downloadBytes(photo.photoUrl)
            if (downloaded != null && downloaded.isNotEmpty()) {
                val bmp = BitmapFactory.decodeByteArray(downloaded, 0, downloaded.size)
                if (bmp != null) {
                    cacheBytesToDisk(context, cacheKey, downloaded)
                    memoryCache.put(cacheKey, bmp)
                    return bmp
                }
            }
        }

        if (photo.photoBase64.isNotBlank()) {
            return try {
                val bytes = Base64.decode(photo.photoBase64, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bmp != null) {
                    cacheBytesToDisk(context, cacheKey, bytes)
                    memoryCache.put(cacheKey, bmp)
                }
                bmp
            } catch (_: Exception) {
                null
            }
        }

        return null
    }

    fun getMemoryCachedBitmap(photo: MomentPhoto): Bitmap? {
        return memoryCache.get(cacheKeyFor(photo))?.takeIf { !it.isRecycled }
    }

    private fun cacheKeyFor(photo: MomentPhoto): String {
        return photo.id.ifBlank {
            "h_${(photo.photoUrl.ifBlank { photo.photoBase64.take(64) }).hashCode()}"
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxEdge: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = max(w, h)
        if (longest <= maxEdge) return src
        val ratio = min(maxEdge.toFloat() / w, maxEdge.toFloat() / h)
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        val matrix = Matrix().apply { postScale(targetW.toFloat() / w, targetH.toFloat() / h) }
        return Bitmap.createBitmap(src, 0, 0, w, h, matrix, true)
    }

    private fun compressToTargetSize(bitmap: Bitmap, targetBytes: Int): ByteArray {
        var quality = 82
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        while (baos.size() > targetBytes && quality > 42) {
            baos.reset()
            quality -= 10
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        }
        return baos.toByteArray()
    }

    private fun getDiskCacheFile(context: Context, key: String): File {
        val safeName = key.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val dir = File(context.cacheDir, CACHE_DIR_NAME).apply { if (!exists()) mkdirs() }
        return File(dir, "$safeName.jpg")
    }

    private fun cacheBytesToDisk(context: Context, key: String, bytes: ByteArray) {
        try {
            val file = getDiskCacheFile(context, key)
            FileOutputStream(file).use { out ->
                out.write(bytes)
                out.flush()
            }
        } catch (_: Exception) {
        }
    }

    private fun downloadBytes(urlStr: String): ByteArray? {
        return try {
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        }
    }
}
