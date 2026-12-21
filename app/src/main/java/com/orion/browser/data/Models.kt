package com.orion.browser.data

import android.os.Bundle
import java.util.UUID

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "New Tab",
    var url: String = "",
    var isHome: Boolean = true,
    var isPrivate: Boolean = false,
    var savedState: Bundle? = null,
    var lastActiveAt: Long = System.currentTimeMillis()
)

data class VisitedSite(
    val url: String,
    val title: String,
    val domain: String,
    val previewPath: String?,
    val visitCount: Int,
    val lastVisitedAt: Long
)

data class HistoryItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String,
    val visitedAt: Long = System.currentTimeMillis()
)

data class BookmarkItem(
    val id: String = UUID.randomUUID().toString(),
    val url: String,
    val title: String,
    val domain: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class DownloadItem(
    val id: String = UUID.randomUUID().toString(),
    val systemDownloadId: Long = -1L,
    val fileName: String,
    val url: String,
    val mimeType: String,
    val sizeBytes: Long = -1L,
    val createdAt: Long = System.currentTimeMillis()
)

data class ExtensionPack(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val matches: List<String>,
    val enabled: Boolean,
    val jsCode: String,
    val cssCode: String,
    val installedAt: Long
)

enum class AccentPreset(val key: String, val label: String, val colorHex: Int) {
    IOS_BLUE("blue", "iOS Blue", 0xFF007AFF.toInt()),
    INDIGO("indigo", "Indigo", 0xFF5856D6.toInt()),
    EMERALD("emerald", "Emerald", 0xFF34C759.toInt()),
    ROSE("rose", "Rose", 0xFFFF2D55.toInt()),
    SLATE("slate", "Slate", 0xFF475569.toInt());

    companion object {
        fun fromKey(key: String?): AccentPreset =
            entries.firstOrNull { it.key == key } ?: IOS_BLUE
    }
}

enum class SearchEngine(
    val key: String,
    val displayName: String,
    val queryTemplate: String
) {
    GOOGLE("google", "Google", "https://www.google.com/search?q=%s"),
    DUCKDUCKGO("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q=%s"),
    BRAVE("brave", "Brave Search", "https://search.brave.com/search?q=%s"),
    BING("bing", "Bing", "https://www.bing.com/search?q=%s"),
    YAHOO("yahoo", "Yahoo", "https://search.yahoo.com/search?p=%s");

    fun buildSearchUrl(encodedQuery: String): String =
        queryTemplate.replace("%s", encodedQuery)

    companion object {
        fun fromKey(key: String?): SearchEngine =
            entries.firstOrNull { it.key == key } ?: GOOGLE
    }
}

enum class DnsProvider(
    val key: String,
    val displayName: String,
    val hostname: String,
    val dohUrl: String,
    val description: String,
    val blocksYoutubeAds: Boolean = false
) {
    CONTROLD_YOUTUBE(
        key = "controld_yt",
        displayName = "Control D (YouTube AdBlock)",
        hostname = "1j3wfcosjhu.dns.controld.com",
        dohUrl = "https://dns.controld.com/1j3wfcosjhu",
        description = "1j3wfcosjhu.dns.controld.com • Blocks YouTube & web ads",
        blocksYoutubeAds = true
    ),
    ADGUARD(
        key = "adguard",
        displayName = "AdGuard DNS",
        hostname = "dns.adguard-dns.com",
        dohUrl = "https://dns.adguard-dns.com/dns-query",
        description = "dns.adguard-dns.com • Ad & tracker filtering"
    ),
    CLOUDFLARE(
        key = "cloudflare",
        displayName = "Cloudflare DNS",
        hostname = "1dot1dot1dot1.cloudflare-dns.com",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        description = "1.1.1.1 • Fast privacy-first resolver"
    ),
    GOOGLE(
        key = "google",
        displayName = "Google DNS",
        hostname = "dns.google",
        dohUrl = "https://dns.google/dns-query",
        description = "8.8.8.8 • Reliable global resolver"
    );

    companion object {
        fun fromKey(key: String?): DnsProvider =
            entries.firstOrNull { it.key == key } ?: CONTROLD_YOUTUBE
    }
}
