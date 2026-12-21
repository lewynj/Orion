package com.orion.browser.browser

import android.os.Bundle
import android.webkit.WebView
import com.orion.browser.data.BrowserTab

/**
 * Single-WebView Tab Manager designed for minimal RAM usage.
 * Keeps all inactive tabs hibernated as lightweight metadata + optional saved Bundle,
 * so only the active tab occupies WebView renderer memory.
 */
class TabManager(private val isPrivateWindow: Boolean) {

    private val _tabs = mutableListOf<BrowserTab>()
    val tabs: List<BrowserTab> get() = _tabs

    var activeIndex: Int = 0
        private set

    val activeTab: BrowserTab
        get() {
            if (_tabs.isEmpty()) {
                _tabs.add(BrowserTab(isPrivate = isPrivateWindow))
                activeIndex = 0
            }
            return _tabs[activeIndex.coerceIn(0, _tabs.lastIndex)]
        }

    init {
        _tabs.add(BrowserTab(isPrivate = isPrivateWindow))
    }

    fun newTab(url: String? = null): BrowserTab {
        val tab = BrowserTab(
            title = if (url.isNullOrBlank()) "New Tab" else url,
            url = url.orEmpty(),
            isHome = url.isNullOrBlank(),
            isPrivate = isPrivateWindow
        )
        _tabs.add(tab)
        activeIndex = _tabs.lastIndex
        return tab
    }

    fun saveCurrentState(webView: WebView?) {
        val tab = _tabs.getOrNull(activeIndex) ?: return
        if (webView != null && !tab.isHome && tab.url.isNotBlank()) {
            val bundle = Bundle()
            webView.saveState(bundle)
            tab.savedState = bundle
        }
        tab.lastActiveAt = System.currentTimeMillis()
    }

    fun switchTo(index: Int, currentWebView: WebView?): BrowserTab {
        if (index == activeIndex && index in _tabs.indices) return _tabs[index]
        saveCurrentState(currentWebView)
        activeIndex = index.coerceIn(0, _tabs.lastIndex)
        return activeTab
    }

    fun closeTab(index: Int): BrowserTab {
        if (index !in _tabs.indices) return activeTab
        _tabs.removeAt(index)
        if (_tabs.isEmpty()) {
            _tabs.add(BrowserTab(isPrivate = isPrivateWindow))
            activeIndex = 0
        } else if (activeIndex >= _tabs.size) {
            activeIndex = _tabs.lastIndex
        } else if (index < activeIndex) {
            activeIndex = (activeIndex - 1).coerceAtLeast(0)
        }
        return activeTab
    }

    fun closeAllTabs(): BrowserTab {
        _tabs.clear()
        val fresh = BrowserTab(isPrivate = isPrivateWindow)
        _tabs.add(fresh)
        activeIndex = 0
        return fresh
    }

    /**
     * Releases saved WebView state bundles from inactive tabs under low-memory pressure.
     * Tabs still remember their URL and reload cleanly on demand.
     */
    fun trimInactiveTabStates() {
        _tabs.forEachIndexed { idx, tab ->
            if (idx != activeIndex) {
                tab.savedState = null
            }
        }
    }
}
