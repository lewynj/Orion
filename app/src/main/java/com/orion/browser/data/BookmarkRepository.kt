package com.orion.browser.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Memory-cached, async-persisted JSON store for browser bookmarks.
 */
class BookmarkRepository(context: Context) {

    private val file = File(context.applicationContext.filesDir, "bookmarks.json")

    companion object {
        private const val MAX_BOOKMARKS = 500
        private val lock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()

        @Volatile
        private var cached: List<BookmarkItem>? = null
    }

    fun getBookmarks(): List<BookmarkItem> {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val loaded = readFromDisk()
            cached = loaded
            return loaded
        }
    }

    fun isBookmarked(url: String): Boolean {
        if (url.isBlank()) return false
        val key = normalizeUrl(url)
        return getBookmarks().any { normalizeUrl(it.url) == key }
    }

    /**
     * Toggles bookmark status for [url]. Returns true if added, false if removed.
     */
    fun toggleBookmark(url: String, title: String): Boolean {
        if (url.isBlank()) return false
        val key = normalizeUrl(url)
        val domain = extractDomain(url)
        val cleanTitle = title.ifBlank { domain }
        val added: Boolean
        val updated: List<BookmarkItem>

        synchronized(lock) {
            val list = (cached ?: readFromDisk()).toMutableList()
            val existingIdx = list.indexOfFirst { normalizeUrl(it.url) == key }
            if (existingIdx >= 0) {
                list.removeAt(existingIdx)
                added = false
            } else {
                list.add(
                    0,
                    BookmarkItem(
                        url = url,
                        title = cleanTitle,
                        domain = domain,
                        createdAt = System.currentTimeMillis()
                    )
                )
                added = true
            }
            updated = list.take(MAX_BOOKMARKS)
            cached = updated
        }

        ioExecutor.execute { saveToDisk(updated) }
        return added
    }

    fun deleteBookmark(id: String) {
        val updated: List<BookmarkItem>
        synchronized(lock) {
            updated = (cached ?: readFromDisk()).filterNot { it.id == id }
            cached = updated
        }
        ioExecutor.execute { saveToDisk(updated) }
    }

    fun clearBookmarks() {
        synchronized(lock) {
            cached = emptyList()
        }
        ioExecutor.execute { saveToDisk(emptyList()) }
    }

    private fun readFromDisk(): List<BookmarkItem> {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.getString("url")
                    add(
                        BookmarkItem(
                            id = obj.optString("id", i.toString()),
                            url = url,
                            title = obj.optString("title", url),
                            domain = obj.optString("domain", extractDomain(url)),
                            createdAt = obj.optLong("createdAt", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveToDisk(items: List<BookmarkItem>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("url", item.url)
                        put("title", item.title)
                        put("domain", item.domain)
                        put("createdAt", item.createdAt)
                    }
                )
            }
            file.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun normalizeUrl(url: String): String =
        url.trim().trimEnd('/').lowercase()

    private fun extractDomain(url: String): String =
        try {
            Uri.parse(url).host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
}
