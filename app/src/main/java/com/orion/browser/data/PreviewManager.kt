package com.orion.browser.data

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.LruCache
import android.view.PixelCopy
import android.view.View
import android.webkit.WebView
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Low-RAM, jank-free website preview manager.
 * Uses GPU-backed PixelCopy on API 26+ so capturing website thumbnails never stalls the UI thread.
 * Downscales to 360px RGB_565 JPEGs on a background worker with a strict 4 MB in-memory LruCache.
 */
object PreviewManager {

    private const val PREVIEW_TARGET_WIDTH = 360
    private const val JPEG_QUALITY = 70
    private const val MAX_CACHE_KB = 4 * 1024 // 4 MB strict RAM cap

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val pixelCopyThread by lazy {
        HandlerThread("OrionPixelCopy").apply { start() }
    }
    private val pixelCopyHandler by lazy { Handler(pixelCopyThread.looper) }

    private val bitmapCache = object : LruCache<String, Bitmap>(MAX_CACHE_KB) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return (bitmap.byteCount / 1024).coerceAtLeast(1)
        }
    }

    fun clearMemoryCache() {
        bitmapCache.evictAll()
    }

    fun getCachedPreview(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        val cached = bitmapCache.get(path)
        return if (cached != null && !cached.isRecycled) cached else null
    }

    fun getPreviewFile(context: Context, url: String): File {
        val dir = File(context.applicationContext.filesDir, "previews").apply {
            if (!exists()) mkdirs()
        }
        return File(dir, "${hashUrl(url)}.jpg")
    }

    fun captureAndSave(
        activity: Activity,
        webView: WebView,
        url: String,
        onSaved: (String) -> Unit
    ) {
        if (url.isBlank() ||
            !webView.isAttachedToWindow ||
            webView.visibility != View.VISIBLE ||
            webView.width <= 0 ||
            webView.height <= 0
        ) {
            return
        }

        val scale = PREVIEW_TARGET_WIDTH.toFloat() / webView.width.toFloat()
        val targetWidth = PREVIEW_TARGET_WIDTH
        val targetHeight = (webView.height * scale).toInt().coerceIn(220, 420)
        val appContext = activity.applicationContext

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val window = activity.window ?: return
            val location = IntArray(2)
            webView.getLocationInWindow(location)
            val left = location[0].coerceAtLeast(0)
            val top = location[1].coerceAtLeast(0)
            val right = left + webView.width
            val bottom = top + webView.height
            if (right <= left || bottom <= top) return

            val srcRect = Rect(left, top, right, bottom)
            try {
                // PixelCopy scales directly into our small target bitmap on the GPU thread
                val destBitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                PixelCopy.request(
                    window,
                    srcRect,
                    destBitmap,
                    { copyResult ->
                        if (copyResult == PixelCopy.SUCCESS) {
                            ioExecutor.execute {
                                processAndPersistBitmap(appContext, destBitmap, url, onSaved)
                            }
                        } else {
                            destBitmap.recycle()
                        }
                    },
                    pixelCopyHandler
                )
            } catch (_: Throwable) {
                // Window surface may not be ready; fail silently without jank
            }
        } else {
            // Fallback for API 24-25
            try {
                val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.RGB_565)
                val canvas = Canvas(bitmap)
                canvas.scale(scale, scale)
                webView.draw(canvas)
                ioExecutor.execute {
                    processAndPersistBitmap(appContext, bitmap, url, onSaved)
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun processAndPersistBitmap(
        context: Context,
        source: Bitmap,
        url: String,
        onSaved: (String) -> Unit
    ) {
        try {
            if (isMostlyUniformBlank(source)) {
                source.recycle()
                return
            }

            // Convert to compact RGB_565 if needed to halve RAM footprint
            val compact = if (source.config != Bitmap.Config.RGB_565) {
                val converted = source.copy(Bitmap.Config.RGB_565, false)
                source.recycle()
                converted ?: return
            } else {
                source
            }

            val file = getPreviewFile(context, url)
            FileOutputStream(file).use { out ->
                compact.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
            }
            bitmapCache.put(file.absolutePath, compact)
            onSaved(file.absolutePath)
        } catch (_: Throwable) {
            if (!source.isRecycled) source.recycle()
        }
    }

    /**
     * Samples a lightweight 6x6 grid across the captured thumbnail to avoid saving completely
     * blank white/solid pages that haven't finished painting yet.
     */
    private fun isMostlyUniformBlank(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w < 12 || h < 12) return true
        val first = bitmap.getPixel(w / 6, h / 6)
        var differentCount = 0
        for (gx in 1..6) {
            val x = ((w * gx) / 7).coerceIn(0, w - 1)
            for (gy in 1..6) {
                val y = ((h * gy) / 7).coerceIn(0, h - 1)
                if (bitmap.getPixel(x, y) != first) {
                    differentCount++
                    if (differentCount >= 4) return false
                }
            }
        }
        return true
    }

    fun loadPreviewAsync(path: String?, onLoaded: (Bitmap?) -> Unit) {
        if (path.isNullOrBlank()) {
            onLoaded(null)
            return
        }
        val cached = getCachedPreview(path)
        if (cached != null) {
            onLoaded(cached)
            return
        }
        ioExecutor.execute {
            val file = File(path)
            if (!file.exists()) {
                onLoaded(null)
                return@execute
            }
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val bmp = try {
                BitmapFactory.decodeFile(path, opts)
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) {
                bitmapCache.put(path, bmp)
            }
            onLoaded(bmp)
        }
    }

    private fun hashUrl(url: String): String {
        val normalized = url.trim().lowercase()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }
}
