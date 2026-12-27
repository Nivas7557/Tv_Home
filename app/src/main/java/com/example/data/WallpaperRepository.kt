/*
 * ============================================================================
 * File: WallpaperRepository.kt
 * Why it exists: Stores, downsamples, and caches custom single & slideshow
 *                wallpapers inside app-private storage (zero storage perms).
 * What it does: Offloads bitmap decoding off the main thread, caps resolution
 *               to display bounds with RGB_565 (half RAM), and keeps at most
 *               2 active bitmaps in an LruCache for zero GC jitter.
 * ============================================================================
 */
package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

class WallpaperRepository(private val context: Context) {

    private val dir = File(context.filesDir, "wallpapers").apply { if (!exists()) mkdirs() }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cache = LruCache<String, Bitmap>(2)

    companion object {
        const val MAX_SLIDES = 12
        private const val MAX_DIM_PX = 1920

        // Computes a GPU-ready center-crop Matrix with user zoom (1.0..2.5) and normalized pan (-1..1).
        fun applyTransformMatrix(
            view: ImageView,
            bitmapW: Int,
            bitmapH: Int,
            viewW: Int,
            viewH: Int,
            zoom: Float,
            offsetX: Float,
            offsetY: Float
        ) {
            if (bitmapW <= 0 || bitmapH <= 0 || viewW <= 0 || viewH <= 0) return
            val baseScale = max(viewW.toFloat() / bitmapW, viewH.toFloat() / bitmapH)
            val safeZoom = zoom.coerceIn(1.0f, 2.5f)
            val finalScale = baseScale * safeZoom

            val scaledW = bitmapW * finalScale
            val scaledH = bitmapH * finalScale
            val extraX = max(0f, (scaledW - viewW) * 0.5f)
            val extraY = max(0f, (scaledH - viewH) * 0.5f)

            val tx = (viewW - scaledW) * 0.5f + offsetX.coerceIn(-1f, 1f) * extraX
            val ty = (viewH - scaledH) * 0.5f + offsetY.coerceIn(-1f, 1f) * extraY

            val matrix = Matrix().apply {
                setScale(finalScale, finalScale)
                postTranslate(tx, ty)
            }
            view.scaleType = ImageView.ScaleType.MATRIX
            view.imageMatrix = matrix
        }
    }

    // Imports picked URIs into downsampled JPEGs inside app-private storage on a background thread.
    fun importImages(
        uris: List<Uri>,
        existing: List<String>,
        replaceAll: Boolean,
        onDone: (List<String>, Int) -> Unit
    ) {
        if (uris.isEmpty()) {
            onDone(existing, 0)
            return
        }
        Thread {
            if (!dir.exists()) dir.mkdirs()
            val result = if (replaceAll) mutableListOf() else existing.toMutableList()
            if (replaceAll) {
                existing.forEach { runCatching { File(dir, it).delete() } }
                cache.evictAll()
            }
            val now = System.currentTimeMillis()
            var added = 0
            for ((idx, uri) in uris.withIndex()) {
                if (result.size >= MAX_SLIDES) break
                val name = "wp_${now}_$idx.jpg"
                val outFile = File(dir, name)
                val saved = downsampleAndSave(uri, outFile)
                if (saved) {
                    result.add(name)
                    added++
                }
            }
            mainHandler.post { onDone(result, added) }
        }.apply {
            name = "WallpaperImport"
            isDaemon = true
            start()
        }
    }

    // Loads a cached RGB_565 display-sized bitmap asynchronously for silky zero-stutter switches.
    fun loadAsync(fileName: String, reqW: Int, reqH: Int, onLoaded: (Bitmap?) -> Unit) {
        cache.get(fileName)?.takeIf { !it.isRecycled }?.let {
            onLoaded(it)
            return
        }
        val file = File(dir, fileName)
        if (!file.exists()) {
            onLoaded(null)
            return
        }
        Thread {
            val bmp = decodeSampledFile(file, reqW.coerceAtLeast(640), reqH.coerceAtLeast(360))
            if (bmp != null) cache.put(fileName, bmp)
            mainHandler.post { onLoaded(bmp) }
        }.apply {
            name = "WallpaperDecode"
            isDaemon = true
            start()
        }
    }

    fun existingValidNames(names: List<String>): List<String> {
        return names.filter { name ->
            name.isNotBlank() && !name.contains("/") && !name.contains("..") && File(dir, name).exists()
        }
    }

    fun clearAll() {
        cache.evictAll()
        Thread {
            dir.listFiles()?.forEach { runCatching { it.delete() } }
        }.start()
    }

    fun evictCache() {
        cache.evictAll()
    }

    fun trimCacheKeep(keepFile: String?) {
        val kept = keepFile?.let { cache.get(it) }?.takeIf { !it.isRecycled }
        cache.evictAll()
        if (keepFile != null && kept != null) {
            cache.put(keepFile, kept)
        }
    }

    private fun downsampleAndSave(uri: Uri, outFile: File): Boolean {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, bounds)
            } ?: return false
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            var w = bounds.outWidth
            var h = bounds.outHeight
            while (w / 2 >= MAX_DIM_PX || h / 2 >= MAX_DIM_PX) {
                w /= 2
                h /= 2
                sample *= 2
            }

            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            } ?: return false

            val maxSide = max(decoded.width, decoded.height)
            val finalBmp = if (maxSide > MAX_DIM_PX) {
                val scale = MAX_DIM_PX.toFloat() / maxSide
                val tw = (decoded.width * scale).roundToInt().coerceAtLeast(1)
                val th = (decoded.height * scale).roundToInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(decoded, tw, th, true)
                if (scaled !== decoded) decoded.recycle()
                scaled
            } else {
                decoded
            }

            FileOutputStream(outFile).use { fos ->
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 88, fos)
            }
            finalBmp.recycle()
            true
        } catch (_: Throwable) {
            runCatching { outFile.delete() }
            false
        }
    }

    private fun decodeSampledFile(file: File, reqW: Int, reqH: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while ((bounds.outWidth / (sample * 2)) >= reqW && (bounds.outHeight / (sample * 2)) >= reqH) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }
}
