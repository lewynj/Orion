package com.orion.browser

import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.orion.browser.browser.AdBlocker
import com.orion.browser.browser.CustomDnsResolver
import com.orion.browser.browser.TabManager
import com.orion.browser.data.ActivityTracker
import com.orion.browser.data.BrowserTab
import com.orion.browser.data.DnsProvider
import com.orion.browser.data.PreferencesManager
import com.orion.browser.data.PreviewManager
import com.orion.browser.data.SiteRepository
import com.orion.browser.databinding.ActivityMainBinding
import com.orion.browser.databinding.ItemTabBinding
import com.orion.browser.databinding.SheetBrowserSettingsBinding
import com.orion.browser.databinding.SheetTabsBinding
import com.orion.browser.extensions.ExtensionManager
import com.orion.browser.ui.AboutActivity
import com.orion.browser.ui.AppearanceActivity
import com.orion.browser.ui.ExtensionsActivity
import com.orion.browser.ui.HistoryActivity
import com.orion.browser.ui.RecentSitesAdapter

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PRIVATE_MODE = "extra_private_mode"
        const val EXTRA_OPEN_URL = "extra_open_url"
        const val RESULT_HISTORY_URL = "result_history_url"
        const val RESULT_OPEN_URL = "result_open_url"
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PreferencesManager
    private lateinit var siteRepo: SiteRepository
    private lateinit var activityTracker: ActivityTracker
    private lateinit var extensionManager: ExtensionManager
    private lateinit var tabManager: TabManager
    private lateinit var recentSitesAdapter: RecentSitesAdapter

    private var webView: WebView? = null
    private var customFullscreenView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var detectedChromeExtId: String? = null
    private var isPrivateWindow: Boolean = false
    private var isPageLoading: Boolean = false
    private var recentSitesDirty: Boolean = true
    @Volatile
    private var adBlockerActive: Boolean = true
    private var lastCanBack: Boolean? = null
    private var lastCanForward: Boolean? = null
    private var progressAnimator: ObjectAnimator? = null

    private val historyLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val url = result.data?.getStringExtra(RESULT_HISTORY_URL)
        if (!url.isNullOrBlank()) {
            loadUrlInActiveTab(url)
        }
    }

    private val extensionsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val url = result.data?.getStringExtra(RESULT_OPEN_URL)
        if (!url.isNullOrBlank()) {
            loadUrlInActiveTab(url)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PreferencesManager(this)
        adBlockerActive = prefs.adBlockerEnabled
        CustomDnsResolver.configure(prefs.customDnsEnabled, prefs.dnsProvider)

        siteRepo = SiteRepository(this)
        activityTracker = ActivityTracker(this)
        extensionManager = ExtensionManager(this)

        isPrivateWindow = intent.getBooleanExtra(EXTRA_PRIVATE_MODE, false)
        tabManager = TabManager(isPrivateWindow)

        if (!isPrivateWindow) {
            activityTracker.recordActivity(1)
        }

        setupWindowInsets()
        setupHomescreen()
        setupChromeStoreInstallBanner()
        setupNavigationBar()
        setupPrivateWindowChrome()
        setupBackNavigation()

        val incomingUrl = intent.dataString ?: intent.getStringExtra(EXTRA_OPEN_URL)
        if (!incomingUrl.isNullOrBlank()) {
            loadUrlInActiveTab(incomingUrl)
        } else {
            showHomescreen()
        }
    }

    override fun onResume() {
        super.onResume()
        applyAppearancePreferences()
        if (tabManager.activeTab.isHome) {
            binding.pulseGameView.resumeIfNeeded()
            refreshActivityHeatmap()
            if (recentSitesDirty) {
                refreshRecentSites()
            }
        }
        webView?.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.pulseGameView.pauseGame()
        webView?.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (prefs.aggressiveRamSaver && tabManager.activeTab.isHome && customFullscreenView == null) {
            releaseWebViewIfIdle()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            PreviewManager.clearMemoryCache()
            tabManager.trimInactiveTabStates()
            webView?.clearCache(false)
            if (tabManager.activeTab.isHome && prefs.aggressiveRamSaver && customFullscreenView == null) {
                releaseWebViewIfIdle()
            }
        }
    }

    override fun onDestroy() {
        exitFullscreenVideo()
        progressAnimator?.cancel()
        if (isPrivateWindow) {
            clearPrivateSessionData()
        }
        destroyWebView()
        super.onDestroy()
    }

    private fun setupWindowInsets() {
        val density = resources.displayMetrics.density
        val imePillBottomPaddingPx = (8 * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            // While watching fullscreen video (e.g. YouTube landscape), fill 100% edge-to-edge
            if (customFullscreenView != null) {
                binding.rootContainer.updatePadding(left = 0, top = 0, right = 0, bottom = 0)
                return@setOnApplyWindowInsetsListener insets
            }

            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())

            binding.rootContainer.updatePadding(
                left = systemBars.left,
                top = systemBars.top,
                right = systemBars.right,
                bottom = 0
            )

            val bottomInset = if (imeVisible) {
                if (tabManager.activeTab.isHome) {
                    ime.bottom
                } else {
                    ime.bottom + imePillBottomPaddingPx
                }
            } else {
                systemBars.bottom
            }
            binding.navBarContainer.updatePadding(bottom = bottomInset)
            binding.navActionsRow.visibility = if (imeVisible) View.GONE else View.VISIBLE

            if (imeVisible && tabManager.activeTab.isHome && binding.etHomeSearch.hasFocus()) {
                binding.homescreenContainer.post {
                    binding.homescreenContainer.smoothScrollTo(
                        0,
                        binding.homeSearchPillContainer.bottom
                    )
                }
            }

            insets
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun setupHomescreen() {
        // 1. Unique Gravity-Flip Game (Orion Pulse)
        binding.pulseGameView.setHighScore(prefs.gameHighScore)
        binding.pulseGameView.onHighScoreChanged = { newHigh ->
            prefs.gameHighScore = newHigh
        }
        binding.pulseGameView.onGameStarted = {
            if (!isPrivateWindow) {
                activityTracker.recordActivity(1)
                refreshActivityHeatmap()
            }
        }

        // 2. Homepage Search Bar (Directly Under Game)
        binding.etHomeSearch.setOnFocusChangeListener { _, hasFocus ->
            if (!isPrivateWindow) {
                binding.homeSearchPillContainer.setBackgroundResource(
                    if (hasFocus) R.drawable.bg_pill_focused else R.drawable.bg_pill
                )
            }
            binding.btnClearHomeSearch.visibility =
                if (hasFocus && !binding.etHomeSearch.text.isNullOrEmpty()) View.VISIBLE else View.GONE
            if (hasFocus) {
                binding.pulseGameView.pauseGame()
            }
        }

        binding.etHomeSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (binding.etHomeSearch.hasFocus()) {
                    binding.btnClearHomeSearch.visibility =
                        if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etHomeSearch.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
                val input = v.text?.toString().orEmpty().trim()
                if (input.isNotEmpty()) {
                    clearAllSearchFocus()
                    binding.etHomeSearch.setText("")
                    loadUrlInActiveTab(normalizeInputToUrl(input))
                }
                true
            } else {
                false
            }
        }

        binding.btnClearHomeSearch.setOnClickListener {
            binding.etHomeSearch.setText("")
            binding.etHomeSearch.requestFocus()
        }

        // 3. Recently Visited Websites (Left-to-Right Horizontal Strip Below Search Bar)
        recentSitesAdapter = RecentSitesAdapter(
            onSiteClick = { site ->
                clearAllSearchFocus()
                loadUrlInActiveTab(site.url)
            },
            onSiteLongClick = { site ->
                AlertDialog.Builder(this)
                    .setTitle(site.title)
                    .setMessage("Remove ${site.domain} from recently visited?")
                    .setPositiveButton("Remove") { _, _ ->
                        siteRepo.removeVisitedSite(site.url)
                        recentSitesDirty = true
                        refreshRecentSites()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        binding.rvRecentSites.apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = recentSitesAdapter
            setHasFixedSize(true)
        }

        refreshActivityHeatmap()
        refreshRecentSites()
    }

    private fun refreshActivityHeatmap() {
        val snapshot = activityTracker.getSnapshot(days = 140)
        binding.activityHeatmapView.setDailyCounts(snapshot.dailyCounts)
        val streakLabel = if (snapshot.currentStreak == 1) "1 day streak" else "${snapshot.currentStreak}d streak"
        binding.tvActivitySummary.text = "${snapshot.todayCount} today • $streakLabel"
    }

    private fun refreshRecentSites() {
        recentSitesDirty = false
        siteRepo.getVisitedSitesAsync { sites ->
            if (isFinishing || isDestroyed) return@getVisitedSitesAsync
            recentSitesAdapter.submitList(sites)
            val vis = if (sites.isEmpty()) View.GONE else View.VISIBLE
            binding.tvRecentTitle.visibility = vis
            binding.rvRecentSites.visibility = vis
        }
    }

    private fun setupChromeStoreInstallBanner() {
        binding.btnInstallChromeExt.setOnClickListener {
            val extId = detectedChromeExtId ?: return@setOnClickListener
            binding.btnInstallChromeExt.isEnabled = false
            binding.btnInstallChromeExt.text = "Installing..."
            extensionManager.installFromChromeWebStoreAsync(extId) { result ->
                if (isFinishing || isDestroyed) return@installFromChromeWebStoreAsync
                binding.btnInstallChromeExt.isEnabled = true
                binding.btnInstallChromeExt.text = getString(R.string.install_to_orion)
                result.onSuccess { pack ->
                    binding.chromeStoreInstallBanner.visibility = View.GONE
                    Toast.makeText(this, "Installed ${pack.name} into Orion!", Toast.LENGTH_LONG).show()
                }.onFailure { err ->
                    Toast.makeText(
                        this,
                        err.localizedMessage ?: "Failed to download Chrome extension",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun updateChromeStoreBanner(url: String?) {
        if (url.isNullOrBlank() || tabManager.activeTab.isHome) {
            detectedChromeExtId = null
            binding.chromeStoreInstallBanner.visibility = View.GONE
            return
        }
        val extId = ExtensionManager.extractChromeExtensionId(url)
        if (extId != null) {
            detectedChromeExtId = extId
            binding.tvChromeExtId.text = "ID: $extId"
            binding.chromeStoreInstallBanner.visibility = View.VISIBLE
        } else {
            detectedChromeExtId = null
            binding.chromeStoreInstallBanner.visibility = View.GONE
        }
    }

    private fun setupNavigationBar() {
        binding.etAddressBar.setOnFocusChangeListener { _, hasFocus ->
            updateAddressBarFocusUi(hasFocus)
        }

        binding.etAddressBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (binding.etAddressBar.hasFocus()) {
                    binding.btnClearAddress.visibility =
                        if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
                }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        binding.etAddressBar.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_SEARCH) {
                val input = v.text?.toString().orEmpty().trim()
                if (input.isNotEmpty()) {
                    clearAllSearchFocus()
                    loadUrlInActiveTab(normalizeInputToUrl(input))
                }
                true
            } else {
                false
            }
        }

        binding.btnClearAddress.setOnClickListener {
            binding.etAddressBar.setText("")
            binding.etAddressBar.requestFocus()
        }

        binding.btnReloadOrStop.setOnClickListener {
            if (tabManager.activeTab.isHome) return@setOnClickListener
            if (isPageLoading) {
                webView?.stopLoading()
            } else {
                webView?.reload()
            }
        }

        binding.btnBack.setOnClickListener {
            val wv = webView
            if (!tabManager.activeTab.isHome && wv != null && wv.canGoBack()) {
                wv.goBack()
            } else if (!tabManager.activeTab.isHome) {
                showHomescreen()
            }
        }

        binding.btnForward.setOnClickListener {
            val wv = webView
            if (!tabManager.activeTab.isHome && wv != null && wv.canGoForward()) {
                wv.goForward()
            }
        }

        // Center Back-to-Home button
        binding.btnHome.setOnClickListener {
            clearAllSearchFocus()
            if (customFullscreenView != null) {
                exitFullscreenVideo()
            }
            if (!tabManager.activeTab.isHome) {
                showHomescreen()
            } else {
                binding.homescreenContainer.smoothScrollTo(0, 0)
            }
        }

        binding.btnTabs.setOnClickListener {
            clearAllSearchFocus()
            showTabsSheet()
        }
        binding.btnBrowserSettings.setOnClickListener {
            clearAllSearchFocus()
            showBrowserSettingsSheet()
        }
        updateTabCountBadge()
        updateNavButtonsState()
    }

    private fun updateAddressBarFocusUi(hasFocus: Boolean) {
        if (hasFocus) {
            if (!isPrivateWindow) {
                binding.urlPillContainer.setBackgroundResource(R.drawable.bg_pill_focused)
            }
            val currentUrl = tabManager.activeTab.url
            if (!tabManager.activeTab.isHome && currentUrl.isNotBlank()) {
                binding.etAddressBar.setText(currentUrl)
                binding.etAddressBar.selectAll()
            }
            binding.btnReloadOrStop.visibility = View.GONE
            binding.btnClearAddress.visibility =
                if (binding.etAddressBar.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        } else {
            if (!isPrivateWindow) {
                binding.urlPillContainer.setBackgroundResource(R.drawable.bg_pill)
            }
            binding.btnClearAddress.visibility = View.GONE
            binding.btnReloadOrStop.visibility = View.VISIBLE
            if (tabManager.activeTab.isHome) {
                binding.etAddressBar.setText("")
            } else {
                binding.etAddressBar.setText(formatDisplayAddress(tabManager.activeTab.url))
            }
        }
    }

    private fun formatDisplayAddress(url: String): String {
        if (url.isBlank()) return ""
        val domain = siteRepo.extractDomain(url)
        return domain.ifBlank { url }
    }

    private fun setupPrivateWindowChrome() {
        if (!isPrivateWindow) return
        val privateBg = ContextCompat.getColor(this, R.color.orion_private_bg)
        val privateSurface = ContextCompat.getColor(this, R.color.orion_private_surface)
        val privatePill = ContextCompat.getColor(this, R.color.orion_private_pill)
        val privateAccent = ContextCompat.getColor(this, R.color.orion_private_accent)

        binding.rootContainer.setBackgroundColor(privateBg)
        binding.navBarContainer.setBackgroundColor(privateSurface)
        binding.urlPillContainer.backgroundTintList = ColorStateList.valueOf(privatePill)
        binding.homeSearchPillContainer.backgroundTintList = ColorStateList.valueOf(privatePill)
        binding.activityHeatmapCard.setCardBackgroundColor(privateSurface)
        binding.gameCard.setCardBackgroundColor(privateSurface)
        binding.tvPrivateChip.visibility = View.VISIBLE
        binding.tvHomeSubtitle.visibility = View.VISIBLE
        binding.ivSecurityIcon.setImageResource(R.drawable.ic_shield)
        binding.ivSecurityIcon.imageTintList = ColorStateList.valueOf(privateAccent)
        binding.ivHomeSearchIcon.setImageResource(R.drawable.ic_shield)
        binding.ivHomeSearchIcon.imageTintList = ColorStateList.valueOf(privateAccent)

        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = false
        insetsController.isAppearanceLightNavigationBars = false
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (customFullscreenView != null) {
                    exitFullscreenVideo()
                    return
                }
                if (binding.etAddressBar.hasFocus() || binding.etHomeSearch.hasFocus()) {
                    clearAllSearchFocus()
                    return
                }
                val wv = webView
                if (!tabManager.activeTab.isHome && wv != null && wv.canGoBack()) {
                    wv.goBack()
                } else if (!tabManager.activeTab.isHome) {
                    showHomescreen()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })
    }

    private fun applyAppearancePreferences() {
        adBlockerActive = prefs.adBlockerEnabled
        CustomDnsResolver.configure(prefs.customDnsEnabled, prefs.dnsProvider)

        val accent = if (isPrivateWindow) {
            ContextCompat.getColor(this, R.color.orion_private_accent)
        } else {
            prefs.accentPreset.colorHex
        }
        binding.pageProgressBar.progressTintList = ColorStateList.valueOf(accent)
        binding.pulseGameView.setAccentColor(accent)
        webView?.settings?.textZoom = prefs.textZoom

        val actionHeightDp = if (prefs.compactNavBar) 38 else 46
        val px = (actionHeightDp * resources.displayMetrics.density).toInt()
        val lp = binding.navActionsRow.layoutParams
        if (lp.height != px) {
            lp.height = px
            binding.navActionsRow.layoutParams = lp
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(): WebView {
        webView?.let { return it }

        val wv = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            overScrollMode = View.OVER_SCROLL_NEVER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
            }
        }

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = !isPrivateWindow
            databaseEnabled = false
            setGeolocationEnabled(false)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            textZoom = prefs.textZoom
            cacheMode = if (isPrivateWindow) {
                WebSettings.LOAD_NO_CACHE
            } else {
                WebSettings.LOAD_DEFAULT
            }
            saveFormData = false
        }

        CookieManager.getInstance().setAcceptCookie(!isPrivateWindow)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false)

        wv.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView?,
                request: WebResourceRequest?
            ): WebResourceResponse? {
                if (adBlockerActive && AdBlocker.shouldBlockRequest(request)) {
                    AdBlocker.recordBlocked()
                    return AdBlocker.createEmptyResponse()
                }
                if (CustomDnsResolver.enabled &&
                    CustomDnsResolver.isHostBlockedByCustomDns(request?.url?.host)
                ) {
                    AdBlocker.recordBlocked()
                    return AdBlocker.createEmptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    if (adBlockerActive && AdBlocker.shouldBlockNavigation(url)) {
                        AdBlocker.recordBlocked()
                        return true
                    }
                    return false
                } else {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {
                    }
                    return true
                }
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                super.onPageStarted(view, url, favicon)
                AdBlocker.resetPageCounter()
                isPageLoading = true
                binding.btnReloadOrStop.setImageResource(R.drawable.ic_close)
                showProgressBar(15)
                if (!url.isNullOrBlank()) {
                    tabManager.activeTab.url = url
                    tabManager.activeTab.isHome = false
                    updateAddressBar(url)
                    updateChromeStoreBanner(url)
                }
                updateNavButtonsState()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                isPageLoading = false
                binding.btnReloadOrStop.setImageResource(R.drawable.ic_refresh)
                hideProgressBar()

                if (!url.isNullOrBlank() && view != null) {
                    val pageTitle = view.title?.takeIf { it.isNotBlank() } ?: siteRepo.extractDomain(url)
                    tabManager.activeTab.url = url
                    tabManager.activeTab.title = pageTitle
                    updateAddressBar(url)
                    updateChromeStoreBanner(url)

                    if (adBlockerActive) {
                        AdBlocker.injectCosmeticFilter(view, url)
                    } else if (CustomDnsResolver.enabled &&
                        CustomDnsResolver.activeProvider.blocksYoutubeAds &&
                        AdBlocker.isYoutubeUrl(url)
                    ) {
                        AdBlocker.injectYoutubeAdShield(view)
                    }

                    // Inject enabled Chrome / Orion extensions (memory-cached, zero disk I/O)
                    extensionManager.injectMatchingExtensions(view, url)

                    if (!isPrivateWindow) {
                        siteRepo.recordVisit(url, pageTitle)
                        activityTracker.recordActivity(1)
                        recentSitesDirty = true
                    }
                }
                updateNavButtonsState()
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress >= 100) {
                    hideProgressBar()
                } else if (newProgress > 0) {
                    showProgressBar(newProgress)
                }
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (!title.isNullOrBlank()) {
                    tabManager.activeTab.title = title
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null) {
                    callback?.onCustomViewHidden()
                    return
                }
                enterFullscreenVideo(view, callback)
            }

            override fun onHideCustomView() {
                exitFullscreenVideo()
            }
        }

        binding.webViewHost.removeAllViews()
        binding.webViewHost.addView(wv)
        webView = wv
        return wv
    }

    private fun enterFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback?) {
        if (customFullscreenView != null) {
            exitFullscreenVideo()
        }

        clearAllSearchFocus()
        customFullscreenView = view
        customViewCallback = callback

        binding.fullscreenContainer.removeAllViews()
        binding.fullscreenContainer.addView(
            view,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        binding.fullscreenContainer.visibility = View.VISIBLE
        binding.navBarContainer.visibility = View.GONE
        binding.pageProgressBar.visibility = View.GONE
        binding.chromeStoreInstallBanner.visibility = View.GONE
        binding.rootContainer.updatePadding(left = 0, top = 0, right = 0, bottom = 0)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    private fun exitFullscreenVideo() {
        val view = customFullscreenView ?: return
        customFullscreenView = null

        binding.fullscreenContainer.removeView(view)
        binding.fullscreenContainer.visibility = View.GONE
        binding.navBarContainer.visibility = View.VISIBLE

        val callback = customViewCallback
        customViewCallback = null
        try {
            callback?.onCustomViewHidden()
        } catch (_: Exception) {
        }

        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.show(WindowInsetsCompat.Type.systemBars())

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun showProgressBar(progress: Int) {
        if (customFullscreenView != null) return
        if (binding.pageProgressBar.visibility != View.VISIBLE) {
            binding.pageProgressBar.alpha = 1f
            binding.pageProgressBar.progress = 0
            binding.pageProgressBar.visibility = View.VISIBLE
        }
        val target = progress.coerceIn(binding.pageProgressBar.progress, 100)
        progressAnimator?.cancel()
        progressAnimator = ObjectAnimator.ofInt(
            binding.pageProgressBar,
            "progress",
            binding.pageProgressBar.progress,
            target
        ).apply {
            duration = 160L
            interpolator = DecelerateInterpolator()
            start()
        }
    }

    private fun hideProgressBar() {
        if (binding.pageProgressBar.visibility != View.VISIBLE) return
        progressAnimator?.cancel()
        binding.pageProgressBar.progress = 100
        binding.pageProgressBar.animate()
            .alpha(0f)
            .setDuration(180L)
            .withEndAction {
                binding.pageProgressBar.visibility = View.GONE
                binding.pageProgressBar.alpha = 1f
            }
            .start()
    }

    private fun loadUrlInActiveTab(url: String) {
        val tab = tabManager.activeTab
        tab.url = url
        tab.isHome = false
        tab.title = siteRepo.extractDomain(url)

        binding.pulseGameView.pauseGame()
        binding.homescreenContainer.visibility = View.GONE
        binding.webViewHost.visibility = View.VISIBLE
        binding.urlPillContainer.visibility = View.VISIBLE
        updateChromeStoreBanner(url)

        val wv = ensureWebView()
        wv.onResume()
        wv.loadUrl(url)
        updateAddressBar(url)
        updateNavButtonsState()
    }

    private fun showHomescreen() {
        if (customFullscreenView != null) {
            exitFullscreenVideo()
        }
        val tab = tabManager.activeTab
        tab.isHome = true
        binding.webViewHost.visibility = View.GONE
        binding.chromeStoreInstallBanner.visibility = View.GONE
        binding.homescreenContainer.visibility = View.VISIBLE
        binding.urlPillContainer.visibility = View.GONE
        binding.pageProgressBar.visibility = View.GONE
        if (!binding.etAddressBar.hasFocus()) {
            binding.etAddressBar.setText("")
        }
        updateSecurityIcon(null)
        refreshActivityHeatmap()
        if (recentSitesDirty) {
            refreshRecentSites()
        }
        updateNavButtonsState()

        if (prefs.aggressiveRamSaver) {
            webView?.onPause()
        }
    }

    private fun releaseWebViewIfIdle() {
        val wv = webView ?: return
        tabManager.saveCurrentState(wv)
        destroyWebView()
    }

    private fun destroyWebView() {
        webView?.let { wv ->
            wv.stopLoading()
            if (isPrivateWindow) {
                wv.clearHistory()
                wv.clearCache(true)
            }
            binding.webViewHost.removeView(wv)
            wv.destroy()
        }
        webView = null
    }

    private fun clearPrivateSessionData() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        webView?.clearCache(true)
        webView?.clearFormData()
        webView?.clearHistory()
    }

    private fun updateAddressBar(url: String) {
        if (!binding.etAddressBar.hasFocus()) {
            val display = formatDisplayAddress(url)
            if (binding.etAddressBar.text?.toString() != display) {
                binding.etAddressBar.setText(display)
            }
        }
        updateSecurityIcon(url)
    }

    private fun updateSecurityIcon(url: String?) {
        if (isPrivateWindow) {
            binding.ivSecurityIcon.setImageResource(R.drawable.ic_shield)
            return
        }
        if (url != null && url.startsWith("https://")) {
            binding.ivSecurityIcon.setImageResource(R.drawable.ic_lock)
            binding.ivSecurityIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.orion_success))
        } else {
            binding.ivSecurityIcon.setImageResource(R.drawable.ic_search)
            binding.ivSecurityIcon.imageTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.orion_text_secondary))
        }
    }

    private fun updateNavButtonsState() {
        val inWeb = !tabManager.activeTab.isHome
        val canBack = inWeb && (webView?.canGoBack() == true || tabManager.activeTab.url.isNotBlank())
        val canForward = inWeb && webView?.canGoForward() == true

        if (lastCanBack != canBack) {
            lastCanBack = canBack
            binding.btnBack.alpha = if (canBack) 1.0f else 0.30f
            binding.btnBack.isEnabled = canBack
        }
        if (lastCanForward != canForward) {
            lastCanForward = canForward
            binding.btnForward.alpha = if (canForward) 1.0f else 0.30f
            binding.btnForward.isEnabled = canForward
        }
        binding.btnHome.alpha = if (inWeb) 1.0f else 0.55f
    }

    private fun updateTabCountBadge() {
        val count = tabManager.tabs.size
        binding.tvTabCount.text = if (count > 99) "99" else count.toString()
    }

    private fun activateTab(tab: BrowserTab) {
        updateTabCountBadge()
        if (tab.isHome || tab.url.isBlank()) {
            showHomescreen()
        } else {
            binding.pulseGameView.pauseGame()
            binding.homescreenContainer.visibility = View.GONE
            binding.webViewHost.visibility = View.VISIBLE
            binding.urlPillContainer.visibility = View.VISIBLE
            updateChromeStoreBanner(tab.url)
            val wv = ensureWebView()
            wv.onResume()
            val saved = tab.savedState
            if (saved != null) {
                wv.restoreState(saved)
            } else {
                wv.loadUrl(tab.url)
            }
            updateAddressBar(tab.url)
            updateNavButtonsState()
        }
    }

    private fun openNewWindow(privateMode: Boolean) {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            putExtra(EXTRA_PRIVATE_MODE, privateMode)
        }
        startActivity(intent)
    }

    private fun showBrowserSettingsSheet() {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = SheetBrowserSettingsBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        fun updateAdBlockerStatsLabel(enabled: Boolean) {
            sheetBinding.tvAdBlockerStats.text = if (enabled) {
                val pageBlocked = AdBlocker.currentPageBlocked
                val totalBlocked = AdBlocker.totalBlocked
                if (totalBlocked > 0) {
                    "Active • $pageBlocked on page, $totalBlocked blocked"
                } else {
                    "Active • Blocking ads, pop-ups & trackers"
                }
            } else {
                "Paused • Tap to enable ad blocking"
            }
        }

        fun updateDnsStatusLabel(enabled: Boolean, provider: DnsProvider) {
            sheetBinding.tvCustomDnsStatus.text = if (enabled) {
                "${provider.displayName} • Tap to change"
            } else {
                "Off • Tap to select DNS server"
            }
        }

        sheetBinding.switchAdBlocker.isChecked = adBlockerActive
        updateAdBlockerStatsLabel(adBlockerActive)
        sheetBinding.switchAdBlocker.setOnCheckedChangeListener { _, isChecked ->
            prefs.adBlockerEnabled = isChecked
            adBlockerActive = isChecked
            updateAdBlockerStatsLabel(isChecked)
            if (!tabManager.activeTab.isHome) {
                webView?.reload()
            }
        }
        sheetBinding.actionAdBlocker.setOnClickListener {
            sheetBinding.switchAdBlocker.toggle()
        }

        // Custom DNS Toggle & Server Picker
        sheetBinding.switchCustomDns.isChecked = prefs.customDnsEnabled
        updateDnsStatusLabel(prefs.customDnsEnabled, prefs.dnsProvider)
        sheetBinding.switchCustomDns.setOnCheckedChangeListener { _, isChecked ->
            prefs.customDnsEnabled = isChecked
            CustomDnsResolver.configure(isChecked, prefs.dnsProvider)
            updateDnsStatusLabel(isChecked, prefs.dnsProvider)
            if (!tabManager.activeTab.isHome) {
                webView?.reload()
            }
        }
        sheetBinding.actionCustomDns.setOnClickListener {
            showDnsPickerDialog { selected ->
                prefs.dnsProvider = selected
                prefs.customDnsEnabled = true
                CustomDnsResolver.configure(true, selected)
                sheetBinding.switchCustomDns.isChecked = true
                updateDnsStatusLabel(true, selected)
                Toast.makeText(this, "DNS set to ${selected.displayName}", Toast.LENGTH_SHORT).show()
                if (!tabManager.activeTab.isHome) {
                    webView?.reload()
                }
            }
        }

        val enabledExtCount = extensionManager.getLoadedPacks().count { it.enabled }
        sheetBinding.tvExtensionsCount.text =
            if (enabledExtCount > 0) "$enabledExtCount active" else ""

        sheetBinding.actionNewTab.setOnClickListener {
            dialog.dismiss()
            tabManager.saveCurrentState(webView)
            val newTab = tabManager.newTab()
            activateTab(newTab)
        }

        sheetBinding.actionNewWindow.setOnClickListener {
            dialog.dismiss()
            openNewWindow(privateMode = false)
        }

        sheetBinding.actionNewPrivateWindow.setOnClickListener {
            dialog.dismiss()
            openNewWindow(privateMode = true)
        }

        sheetBinding.actionExtensions.setOnClickListener {
            dialog.dismiss()
            extensionsLauncher.launch(Intent(this, ExtensionsActivity::class.java))
        }

        sheetBinding.actionAppearance.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, AppearanceActivity::class.java))
        }

        sheetBinding.actionHistory.setOnClickListener {
            dialog.dismiss()
            historyLauncher.launch(Intent(this, HistoryActivity::class.java))
        }

        sheetBinding.actionAbout.setOnClickListener {
            dialog.dismiss()
            startActivity(Intent(this, AboutActivity::class.java))
        }

        dialog.show()
    }

    private fun showDnsPickerDialog(onSelected: (DnsProvider) -> Unit) {
        val providers = DnsProvider.entries
        val labels = providers.map { "${it.displayName}\n${it.hostname}" }.toTypedArray()
        val currentIdx = providers.indexOf(prefs.dnsProvider).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle("Select Custom DNS Server")
            .setSingleChoiceItems(labels, currentIdx) { dlg, which ->
                dlg.dismiss()
                onSelected(providers[which])
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showTabsSheet() {
        val dialog = BottomSheetDialog(this)
        val sheetBinding = SheetTabsBinding.inflate(layoutInflater)
        dialog.setContentView(sheetBinding.root)

        sheetBinding.rvTabs.layoutManager = LinearLayoutManager(this)
        lateinit var adapter: TabsSheetAdapter
        adapter = TabsSheetAdapter(
            tabsProvider = { tabManager.tabs },
            activeIndexProvider = { tabManager.activeIndex },
            onSelect = { index ->
                dialog.dismiss()
                val target = tabManager.switchTo(index, webView)
                activateTab(target)
            },
            onClose = { index ->
                val next = tabManager.closeTab(index)
                adapter.notifyDataSetChanged()
                activateTab(next)
            }
        )
        sheetBinding.rvTabs.adapter = adapter

        sheetBinding.btnAddTabFromSheet.setOnClickListener {
            dialog.dismiss()
            tabManager.saveCurrentState(webView)
            val created = tabManager.newTab()
            activateTab(created)
        }

        sheetBinding.btnCloseAllTabs.setOnClickListener {
            dialog.dismiss()
            val fresh = tabManager.closeAllTabs()
            if (prefs.aggressiveRamSaver) releaseWebViewIfIdle()
            activateTab(fresh)
            Toast.makeText(this, "Closed all tabs", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
    }

    private fun normalizeInputToUrl(input: String): String {
        val trimmed = input.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }
        val looksLikeDomain = !trimmed.contains(" ") && trimmed.contains(".")
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
    }

    private fun clearAllSearchFocus() {
        hideKeyboard()
        if (binding.etAddressBar.hasFocus()) {
            binding.etAddressBar.clearFocus()
        }
        if (binding.etHomeSearch.hasFocus()) {
            binding.etHomeSearch.clearFocus()
        }
    }

    private fun hideKeyboard() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
        val focused = currentFocus ?: binding.rootContainer
        imm?.hideSoftInputFromWindow(focused.windowToken, 0)
    }

    private class TabsSheetAdapter(
        private val tabsProvider: () -> List<BrowserTab>,
        private val activeIndexProvider: () -> Int,
        private val onSelect: (Int) -> Unit,
        private val onClose: (Int) -> Unit
    ) : RecyclerView.Adapter<TabsSheetAdapter.TabVH>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TabVH {
            val b = ItemTabBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return TabVH(b)
        }

        override fun onBindViewHolder(holder: TabVH, position: Int) {
            val tab = tabsProvider()[position]
            val isActive = position == activeIndexProvider()
            holder.bind(tab, isActive, position)
        }

        override fun getItemCount(): Int = tabsProvider().size

        inner class TabVH(private val b: ItemTabBinding) : RecyclerView.ViewHolder(b.root) {
            fun bind(tab: BrowserTab, isActive: Boolean, position: Int) {
                b.tvTabTitle.text = if (tab.isHome) "Orion Home" else tab.title
                b.tvTabUrl.text = if (tab.isHome) "Homescreen" else tab.url
                b.tvTabStatus.text = if (isActive) "Active" else "Low RAM"
                b.root.setBackgroundResource(
                    if (isActive) R.drawable.bg_card_active_tab else R.drawable.bg_card_rounded
                )
                b.root.alpha = if (isActive) 1.0f else 0.88f
                b.root.setOnClickListener { onSelect(position) }
                b.btnCloseTab.setOnClickListener { onClose(position) }
            }
        }
    }
}
