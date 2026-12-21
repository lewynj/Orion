package com.orion.browser.data

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Memory-cached, async-persisted JSON repository for visited sites (2xN homescreen) and history.
 * Eliminates synchronous disk I/O from the main UI thread so browsing and navigation stay 60fps+.
 */
class SiteRepository(context: Context) {

    private val appContext = context.applicationContext
    private val sitesFile = File(appContext.filesDir, "visited_sites.json")
    private val historyFile = File(appContext.filesDir, "history.json")

    companion object {
        private const val MAX_SITES = 40
        private const val MAX_HISTORY = 300

        private val lock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var cachedSites: List<VisitedSite>? = null

        @Volatile
        private var cachedHistory: List<HistoryItem>? = null
    }

    fun getVisitedSitesAsync(onLoaded: (List<VisitedSite>) -> Unit) {
        cachedSites?.let { snapshot ->
            onLoaded(snapshot)
            return
        }
        ioExecutor.execute {
            val loaded = getVisitedSites()
            mainHandler.post { onLoaded(loaded) }
        }
    }

    fun getVisitedSites(): List<VisitedSite> {
        cachedSites?.let { return it }
        synchronized(lock) {
            cachedSites?.let { return it }
            val loaded = readVisitedSitesFromDisk()
            cachedSites = loaded
            return loaded
        }
    }

    fun recordVisit(url: String, title: String, previewPath: String? = null) {
        if (url.isBlank() || url.startsWith("about:") || url.startsWith("data:")) return
        val domain = extractDomain(url)
        val cleanTitle = title.ifBlank { domain }
        val now = System.currentTimeMillis()

        val updatedSites: List<VisitedSite>
        val updatedHistory: List<HistoryItem>?

        synchronized(lock) {
            // 1. Update visited sites in memory (deduplicated by domain + path)
            val sites = (cachedSites ?: readVisitedSitesFromDisk()).toMutableList()
            val key = normalizeKey(url)
            val existingIdx = sites.indexOfFirst { normalizeKey(it.url) == key }
            if (existingIdx >= 0) {
                val old = sites[existingIdx]
                sites[existingIdx] = old.copy(
                    url = url,
                    title = cleanTitle,
                    domain = domain,
                    previewPath = previewPath ?: old.previewPath,
                    visitCount = old.visitCount + 1,
                    lastVisitedAt = now
                )
            } else {
                sites.add(
                    0,
                    VisitedSite(
                        url = url,
                        title = cleanTitle,
                        domain = domain,
                        previewPath = previewPath,
                        visitCount = 1,
                        lastVisitedAt = now
                    )
                )
            }
            updatedSites = sites.sortedByDescending { it.lastVisitedAt }.take(MAX_SITES)
            cachedSites = updatedSites

            // 2. Append to history in memory
            val history = (cachedHistory ?: readHistoryFromDisk()).toMutableList()
            val last = history.firstOrNull()
            updatedHistory = if (last == null || last.url != url || (now - last.visitedAt) > 15_000L) {
                history.add(0, HistoryItem(url = url, title = cleanTitle, visitedAt = now))
                val trimmed = history.take(MAX_HISTORY)
                cachedHistory = trimmed
                trimmed
            } else {
                null
            }
        }

        // Persist asynchronously off the UI thread
        ioExecutor.execute {
            saveVisitedSitesToDisk(updatedSites)
            if (updatedHistory != null) {
                saveHistoryToDisk(updatedHistory)
            }
        }
    }

    fun updatePreviewPath(url: String, previewPath: String) {
        val updatedSites: List<VisitedSite>?
        synchronized(lock) {
            val sites = (cachedSites ?: readVisitedSitesFromDisk()).toMutableList()
            val key = normalizeKey(url)
            val idx = sites.indexOfFirst { normalizeKey(it.url) == key }
            if (idx >= 0 && sites[idx].previewPath != previewPath) {
                sites[idx] = sites[idx].copy(previewPath = previewPath)
                cachedSites = sites
                updatedSites = sites.toList()
            } else {
                updatedSites = null
            }
        }
        if (updatedSites != null) {
            ioExecutor.execute { saveVisitedSitesToDisk(updatedSites) }
        }
    }

    fun removeVisitedSite(url: String) {
        val updatedSites: List<VisitedSite>
        synchronized(lock) {
            val key = normalizeKey(url)
            updatedSites = (cachedSites ?: readVisitedSitesFromDisk())
                .filterNot { normalizeKey(it.url) == key }
            cachedSites = updatedSites
        }
        ioExecutor.execute { saveVisitedSitesToDisk(updatedSites) }
    }

    fun getHistory(): List<HistoryItem> {
        cachedHistory?.let { return it }
        synchronized(lock) {
            cachedHistory?.let { return it }
            val loaded = readHistoryFromDisk()
            cachedHistory = loaded
            return loaded
        }
    }

    fun deleteHistoryItem(id: String) {
        val updated: List<HistoryItem>
        synchronized(lock) {
            updated = (cachedHistory ?: readHistoryFromDisk()).filterNot { it.id == id }
            cachedHistory = updated
        }
        ioExecutor.execute { saveHistoryToDisk(updated) }
    }

    fun clearHistory() {
        synchronized(lock) {
            cachedHistory = emptyList()
        }
        ioExecutor.execute { saveHistoryToDisk(emptyList()) }
    }

    private fun readVisitedSitesFromDisk(): List<VisitedSite> {
        if (!sitesFile.exists()) {
            val defaults = defaultStarterSites()
            ioExecutor.execute { saveVisitedSitesToDisk(defaults) }
            return defaults
        }
        return try {
            val arr = JSONArray(sitesFile.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.getString("url")
                    add(
                        VisitedSite(
                            url = url,
                            title = obj.optString("title", url),
                            domain = obj.optString("domain", extractDomain(url)),
                            previewPath = obj.optString("previewPath").takeIf { it.isNotBlank() },
                            visitCount = obj.optInt("visitCount", 1),
                            lastVisitedAt = obj.optLong("lastVisitedAt", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.lastVisitedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun readHistoryFromDisk(): List<HistoryItem> {
        if (!historyFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(historyFile.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        HistoryItem(
                            id = obj.optString("id", i.toString()),
                            url = obj.getString("url"),
                            title = obj.optString("title", obj.getString("url")),
                            visitedAt = obj.optLong("visitedAt", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveVisitedSitesToDisk(sites: List<VisitedSite>) {
        try {
            val arr = JSONArray()
            sites.forEach { site ->
                arr.put(
                    JSONObject().apply {
                        put("url", site.url)
                        put("title", site.title)
                        put("domain", site.domain)
                        put("previewPath", site.previewPath ?: "")
                        put("visitCount", site.visitCount)
                        put("lastVisitedAt", site.lastVisitedAt)
                    }
                )
            }
            sitesFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun saveHistoryToDisk(items: List<HistoryItem>) {
        try {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(
                    JSONObject().apply {
                        put("id", item.id)
                        put("url", item.url)
                        put("title", item.title)
                        put("visitedAt", item.visitedAt)
                    }
                )
            }
            historyFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }

    private fun defaultStarterSites(): List<VisitedSite> {
        val now = System.currentTimeMillis()
        return listOf(
            VisitedSite("https://www.google.com", "Google", "google.com", null, 1, now - 1000),
            VisitedSite("https://www.wikipedia.org", "Wikipedia", "wikipedia.org", null, 1, now - 2000),
            VisitedSite("https://github.com", "GitHub", "github.com", null, 1, now - 3000),
            VisitedSite("https://news.ycombinator.com", "Hacker News", "news.ycombinator.com", null, 1, now - 4000)
        )
    }

    private fun normalizeKey(url: String): String {
        val uri = Uri.parse(url.trim().lowercase())
        val host = uri.host?.removePrefix("www.") ?: url.trim().lowercase()
        val path = uri.path?.trimEnd('/') ?: ""
        return "$host$path"
    }

    fun extractDomain(url: String): String {
        return try {
            Uri.parse(url).host?.removePrefix("www.") ?: url
        } catch (_: Exception) {
            url
        }
    }
}
