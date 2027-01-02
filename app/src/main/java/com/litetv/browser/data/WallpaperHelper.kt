package com.litetv.browser.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * Safely imports, downscales (max 1280x720), and caches a custom home wallpaper image
 * in internal storage so 2GB RAM TVs never hit OOM even with 4K source images.
 */
class WallpaperHelper(private val context: Context) {

    private val wallpaperFile: File
        get() = File(context.filesDir, "custom_home_wallpaper.jpg")

    fun hasCustomWallpaper(): Boolean = wallpaperFile.exists() && wallpaperFile.length() > 0L

    fun loadWallpaperBitmap(): Bitmap? {
        val file = wallpaperFile
        if (!file.exists()) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    fun saveFromUri(uri: Uri): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sampleSize = 1
            while (bounds.outWidth / sampleSize > MAX_WIDTH * 2 ||
                bounds.outHeight / sampleSize > MAX_HEIGHT * 2
            ) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.RGB_565 // Half RAM compared to ARGB_8888
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return false

            val scaled = scaleDownIfNeeded(decoded)
            FileOutputStream(wallpaperFile).use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (scaled !== decoded) scaled.recycle()
            decoded.recycle()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun clearWallpaper() {
        try {
            if (wallpaperFile.exists()) wallpaperFile.delete()
        } catch (_: Exception) {
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= MAX_WIDTH && h <= MAX_HEIGHT) return src
        val ratio = minOf(MAX_WIDTH.toFloat() / w, MAX_HEIGHT.toFloat() / h)
        val targetW = (w * ratio).toInt().coerceAtLeast(1)
        val targetH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, targetW, targetH, true)
    }

    companion object {
        private const val MAX_WIDTH = 1280
        private const val MAX_HEIGHT = 720
    }
}
