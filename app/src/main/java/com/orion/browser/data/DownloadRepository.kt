package com.orion.browser.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Manages browser file downloads via Android's system DownloadManager and persists
 * a lightweight download history in downloads.json.
 */
class DownloadRepository(context: Context) {

    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "downloads.json")

    data class LiveStatus(
        val statusCode: Int,
        val downloadedBytes: Long,
        val totalBytes: Long
    )

    companion object {
        private const val MAX_DOWNLOADS = 200
        private val lock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var cached: List<DownloadItem>? = null
    }

    fun getDownloads(): List<DownloadItem> {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val loaded = readFromDisk()
            cached = loaded
            return loaded
        }
    }

    fun enqueueDownload(
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        contentLength: Long
    ): Result<DownloadItem> {
        return try {
            val uri = Uri.parse(url)
            val scheme = uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                return Result.failure(IllegalArgumentException("Only HTTP/HTTPS downloads are supported."))
            }

            val resolvedMime = mimeType?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
                ?: MimeTypeMap.getFileExtensionFromUrl(url)
                    ?.takeIf { it.isNotBlank() }
                    ?.let { MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.lowercase()) }
                ?: "application/octet-stream"

            val guessedName = URLUtil.guessFileName(url, contentDisposition, resolvedMime)
                .ifBlank { "download_${System.currentTimeMillis()}" }

            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(uri).apply {
                setTitle(guessedName)
                setDescription("Downloading via Orion Browser")
                setMimeType(resolvedMime)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, guessedName)

                val cookies = try {
                    CookieManager.getInstance().getCookie(url)
                } catch (_: Exception) {
                    null
                }
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
            }

            val downloadId = dm.enqueue(request)
            val item = DownloadItem(
                systemDownloadId = downloadId,
                fileName = guessedName,
                url = url,
                mimeType = resolvedMime,
                sizeBytes = contentLength,
                createdAt = System.currentTimeMillis()
            )
            addRecord(item)
            Result.success(item)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun queryLiveStatus(systemDownloadId: Long): LiveStatus? {
        if (systemDownloadId < 0L) return null
        return try {
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val query = DownloadManager.Query().setFilterById(systemDownloadId)
            dm.query(query)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val bytesIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    LiveStatus(
                        statusCode = if (statusIdx >= 0) cursor.getInt(statusIdx) else -1,
                        downloadedBytes = if (bytesIdx >= 0) cursor.getLong(bytesIdx) else -1L,
                        totalBytes = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L
                    )
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getDownloadedFileUri(systemDownloadId: Long): Uri? {
        if (systemDownloadId < 0L) return null
        return try {
            val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.getUriForDownloadedFile(systemDownloadId)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteDownload(item: DownloadItem, removeFileFromSystem: Boolean = false) {
        if (removeFileFromSystem && item.systemDownloadId >= 0L) {
            try {
                val dm = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.remove(item.systemDownloadId)
            } catch (_: Exception) {
            }
        }
        val updated: List<DownloadItem>
        synchronized(lock) {
            updated = (cached ?: readFromDisk()).filterNot { it.id == item.id }
            cached = updated
        }
        ioExecutor.execute { saveToDisk(updated) }
    }

    fun clearHistory() {
        synchronized(lock) {
            cached = emptyList()
        }
        ioExecutor.execute { saveToDisk(emptyList()) }
    }

    private fun addRecord(item: DownloadItem) {
        val updated: List<DownloadItem>
        synchronized(lock) {
            val list = (cached ?: readFromDisk()).toMutableList()
            list.add(0, item)
            updated = list.take(MAX_DOWNLOADS)
            cached = updated
        }
        ioExecutor.execute { saveToDisk(updated) }
    }

    private fun readFromDisk(): List<DownloadItem> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        DownloadItem(
                            id = obj.optString("id", i.toString()),
                            systemDownloadId = obj.optLong("systemDownloadId", -1L),
                            fileName = obj.optString("fileName", "download"),
                            url = obj.optString("url", ""),
                            mimeType = obj.optString("mimeType", "application/octet-stream"),
                            sizeBytes = obj.optLong("sizeBytes", -1L),
                            createdAt = obj.optLong("createdAt", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveToDisk(items: List<DownloadItem>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("systemDownloadId", item.systemDownloadId)
                        put("fileName", item.fileName)
                        put("url", item.url)
                        put("mimeType", item.mimeType)
                        put("sizeBytes", item.sizeBytes)
                        put("createdAt", item.createdAt)
                    }
                )
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
