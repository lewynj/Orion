package com.orion.browser.browser

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight, zero-lag built-in Ad & Tracker Blocker for Orion.
 *
 * - Network layer: O(1) parent-domain HashSet matching on Chromium's IO thread inside
 *   WebViewClient.shouldInterceptRequest, plus subresource ad-path heuristics.
 * - Navigation layer: Blocks known pop-under / ad-redirect hijack domains.
 * - Cosmetic layer: Hides leftover empty ad slots cleanly without breaking site layouts.
 */
object AdBlocker {

    private val sessionBlockedCount = AtomicInteger(0)
    private val pageBlockedCount = AtomicInteger(0)

    val totalBlocked: Int
        get() = sessionBlockedCount.get()

    val currentPageBlocked: Int
        get() = pageBlockedCount.get()

    fun resetPageCounter() {
        pageBlockedCount.set(0)
    }

    fun recordBlocked() {
        sessionBlockedCount.incrementAndGet()
        pageBlockedCount.incrementAndGet()
    }

    /**
     * Returns an empty HTTP 200 WebResourceResponse for blocked ad/tracker requests.
     */
    fun createEmptyResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            200,
            "OK",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    /**
     * Fast check invoked on WebView's background networking thread.
     * Never blocks main-frame document navigations unless the host itself is a pure ad/popunder domain.
     */
    fun shouldBlockRequest(request: WebResourceRequest?): Boolean {
        val uri = request?.url ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme != "http" && scheme != "https") return false

        val host = uri.host?.lowercase()?.removePrefix("www.") ?: return false
        if (isBlockedHost(host)) return true

        // Only apply URL path heuristics to subresources (scripts, iframes, XHR, images),
        // never to user-initiated main-frame document loads.
        if (!request.isForMainFrame) {
            val pathAndQuery = (uri.encodedPath.orEmpty() + "?" + uri.encodedQuery.orEmpty()).lowercase()
            if (matchesAdSubresourcePattern(pathAndQuery)) {
                return true
            }
        }
        return false
    }

    /**
     * Checks if a top-level navigation redirect points to an ad/pop-under/redirect domain.
     */
    fun shouldBlockNavigation(url: String): Boolean {
        val host = try {
            Uri.parse(url).host?.lowercase()?.removePrefix("www.")
        } catch (_: Exception) {
            null
        } ?: return false
        return isBlockedHost(host)
    }

    /**
     * Walks parent domain suffixes (e.g. a.b.doubleclick.net -> b.doubleclick.net -> doubleclick.net)
     * for O(labels) lookup with zero regex overhead.
     */
    fun isBlockedHost(host: String): Boolean {
        if (host.isEmpty()) return false
        if (BLOCKED_DOMAINS.contains(host)) return true

        var dotIndex = host.indexOf('.')
        while (dotIndex != -1 && dotIndex < host.length - 1) {
            val parent = host.substring(dotIndex + 1)
            if (BLOCKED_DOMAINS.contains(parent)) return true
            dotIndex = host.indexOf('.', dotIndex + 1)
        }

        // Catch common ad-serving subdomains like ads.example.com / adserver.example.com
        val firstLabel = host.substringBefore('.')
        if (firstLabel in AD_SUBDOMAIN_PREFIXES) {
            return true
        }
        return false
    }

    private fun matchesAdSubresourcePattern(pathAndQuery: String): Boolean {
        for (token in AD_PATH_TOKENS) {
            if (pathAndQuery.contains(token)) return true
        }
        return false
    }

    /**
     * Injects safe, targeted cosmetic CSS to collapse empty ad containers and sticky ad banners.
     */
    fun injectCosmeticFilter(webView: WebView, url: String? = null) {
        webView.evaluateJavascript(COSMETIC_FILTER_JS, null)
        if (!url.isNullOrBlank() && isYoutubeUrl(url)) {
            injectYoutubeAdShield(webView)
        }
    }

    /**
     * Dedicated YouTube ad-blocking shield (active when AdBlocker or Control D DNS is enabled).
     * Hides promoted feed items/banners and auto-skips/mutes in-stream video ads immediately.
     */
    fun injectYoutubeAdShield(webView: WebView) {
        webView.evaluateJavascript(YOUTUBE_AD_SHIELD_JS, null)
    }

    fun isYoutubeUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("://m.youtube.com") ||
            lower.contains("://www.youtube.com") ||
            lower.contains("://youtube.com") ||
            lower.contains("://youtu.be")
    }

    private val AD_SUBDOMAIN_PREFIXES = hashSetOf(
        "ad", "ads", "adserver", "adservice", "adserv", "adclick", "adtrack",
        "adsystem", "adnetwork", "adtech", "adx", "pagead", "pagead2",
        "banner", "banners", "popads", "popunder"
    )

    private val AD_PATH_TOKENS = arrayOf(
        "/pagead/",
        "/adsbygoogle.js",
        "/gpt.js",
        "/pubads_impl",
        "/adserver/",
        "/adservice/",
        "/prebid.js",
        "/prebid.min.js",
        "/popunder",
        "/popads",
        "/vast.xml",
        "/vpaid",
        "/api/stats/ads",
        "/get_midroll_info",
        "/ptracking",
        "adformat=",
        "&oad=",
        "googlesyndication.com",
        "doubleclick.net",
        "amazon-adsystem.com"
    )

    /**
     * Curated high-impact ad networks, pop-under/redirect networks, video ad exchanges, and trackers.
     */
    private val BLOCKED_DOMAINS = hashSetOf(
        // Google Ads & DoubleClick
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "adsense.google.com",
        "googletagservices.com",
        "imasdk.googleapis.com",
        "fundingchoicesmessages.google.com",
        "google-analytics.com",
        "googletagmanager.com",

        // Major Programmatic Ad Exchanges & SSPs/DSPs
        "adnxs.com",
        "adsrvr.org",
        "amazon-adsystem.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "indexww.com",
        "smartadserver.com",
        "bidswitch.net",
        "sharethrough.com",
        "triplelift.com",
        "33across.com",
        "yieldmo.com",
        "contextweb.com",
        "lijit.com",
        "sovrn.com",
        "gumgum.com",
        "teads.tv",
        "spotxchange.com",
        "spotx.tv",
        "springserve.com",
        "freewheel.tv",
        "fwmrm.net",
        "media.net",
        "yieldlab.net",
        "adform.net",
        "adroll.com",
        "turn.com",
        "rlcdn.com",
        "crwdcntrl.net",
        "bluekai.com",
        "demdex.net",
        "krxd.net",
        "exelator.com",
        "tapad.com",
        "eyeota.net",
        "lotame.com",
        "quantserve.com",
        "scorecardresearch.com",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "serving-sys.com",
        "sizmek.com",
        "flashtalking.com",
        "innovid.com",
        "undertone.com",
        "kargo.com",
        "connatix.com",
        "primis.tech",
        "anyclip.com",
        "mediavine.com",
        "adthrive.com",
        "raptive.com",
        "ezoic.net",
        "ezojs.com",
        "ezoic.com",
        "monumetric.com",
        "freestar.com",
        "nitropay.com",
        "playwire.com",
        "snigelweb.com",
        "buysellads.com",
        "carbonads.com",
        "carbonads.net",

        // Native / Chumbox / Content Recommendation Ads
        "taboola.com",
        "outbrain.com",
        "outbrainimg.com",
        "mgid.com",
        "revcontent.com",
        "zemanta.com",
        "nativo.com",
        "plista.com",
        "ligatus.com",
        "content.ad",
        "dianomi.com",
        "adblade.com",

        // Aggressive Mobile Pop-under, Redirect & Streaming Site Ad Networks
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "onclickads.net",
        "onclickmax.com",
        "onclickperformance.com",
        "adsterra.com",
        "adsterratools.com",
        "highperformanceformat.com",
        "highcpmrevenuegate.com",
        "effectivegatecpm.com",
        "profitablegatecpm.com",
        "topcreativeformat.com",
        "pl18477600.highcpmgate.com",
        "monetag.com",
        "alwingulla.com",
        "glizauvo.net",
        "exoclick.com",
        "exosrv.com",
        "realsrv.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficstars.com",
        "trafficfactory.biz",
        "ero-advertising.com",
        "adcash.com",
        "acscdn.com",
        "hilltopads.net",
        "clickadu.com",
        "clickadilla.com",
        "richpush.co",
        "richads.com",
        "galaksion.com",
        "admaven.com",
        "ad-maven.com",
        "pushame.com",
        "pushnami.com",
        "izooto.com",
        "adf.ly",
        "ouo.io",
        "shorte.st",
        "linkvertise.com",
        "zedo.com",
        "infolinks.com",
        "chitika.net",
        "bidvertiser.com",
        "revenuehits.com",
        "yllix.com",
        "a-ads.com",
        "coinzilla.com",
        "cointraffic.io",

        // Mobile Ad SDKs & Attribution Trackers
        "unityads.unity3d.com",
        "applovin.com",
        "applvn.com",
        "vungle.com",
        "inmobi.com",
        "chartboost.com",
        "adcolony.com",
        "ironsrc.com",
        "supersonicads.com",
        "fyber.com",
        "inner-active.mobi",
        "mopub.com",
        "startappservice.com",
        "startappexchange.com",
        "smaato.net",
        "verve.com",
        "pubnative.net",
        "adj.st",
        "adjust.com",
        "appsflyer.com",
        "branch.io",
        "app.link",
        "kochava.com",
        "singular.net",

        // Social & Analytics Trackers
        "ads.twitter.com",
        "analytics.twitter.com",
        "static.ads-twitter.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        "ads.linkedin.com",
        "px.ads.linkedin.com",
        "snap.licdn.com",
        "tr.snapchat.com",
        "sc-static.net",
        "ct.pinterest.com",
        "ads.reddit.com",
        "alb.reddit.com",
        "ad.doubleclick.net",
        "an.facebook.com",
        "pixel.facebook.com",
        "hotjar.com",
        "hotjar.io",
        "fullstory.com",
        "mouseflow.com",
        "crazyegg.com",
        "clarity.ms",
        "mixpanel.com",
        "amplitude.com",
        "segment.io",
        "segment.com",
        "heapanalytics.com",
        "newrelic.com",
        "nr-data.net",
        "bugsnag.com",
        "omtrdc.net",
        "2o7.net",
        "chartbeat.com",
        "chartbeat.net",
        "parsely.com",
        "taboolasyndication.com",
        "adobedtm.com",
        "bat.bing.com",
        "ads.yahoo.com",
        "gemini.yahoo.com",
        "advertising.com",
        "mc.yandex.ru",
        "an.yandex.ru"
    )

    private const val COSMETIC_CSS =
        "ins.adsbygoogle," +
        ".adsbygoogle," +
        "amp-ad," +
        "amp-embed," +
        "[id^=\"google_ads_iframe\"]," +
        "[id^=\"div-gpt-ad\"]," +
        "[data-google-query-id]," +
        "[data-ad-slot]," +
        "[data-ad-unit]," +
        ".ad-container," +
        ".ad-wrapper," +
        ".ad-banner," +
        ".ad-slot," +
        ".ad-box," +
        ".adsbox," +
        ".sponsored-content," +
        ".taboola-container," +
        "#taboola-below-article-thumbnails," +
        ".OUTBRAIN," +
        "iframe[src*=\"doubleclick.net\"]," +
        "iframe[src*=\"googlesyndication.com\"]," +
        "iframe[src*=\"adnxs.com\"]," +
        "iframe[src*=\"taboola.com\"]," +
        "iframe[src*=\"outbrain.com\"]," +
        "iframe[src*=\"amazon-adsystem.com\"]," +
        "iframe[id^=\"google_ads\"]" +
        "{display:none!important;height:0!important;min-height:0!important;visibility:hidden!important;}"

    private val COSMETIC_FILTER_JS = """
        (function(){
            var id = 'orion-adblock-cosmetic';
            if (!document.getElementById(id)) {
                var style = document.createElement('style');
                style.id = id;
                style.textContent = '$COSMETIC_CSS';
                (document.head || document.documentElement).appendChild(style);
            }
        })();
    """.trimIndent()

    private val YOUTUBE_AD_SHIELD_JS = """
        (function(){
            if (window.__orionYtShield) return;
            window.__orionYtShield = true;
            var css = 'ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytd-ad-slot-renderer,ad-slot-renderer,ytd-in-feed-ad-layout-renderer,ytd-banner-promo-renderer,ytm-companion-ad-renderer,.ytp-ad-overlay-container,.ytp-ad-text-overlay,.ad-container,.video-ads{display:none!important;height:0!important;}';
            var st = document.createElement('style');
            st.id = 'orion-yt-ad-css';
            st.textContent = css;
            (document.head || document.documentElement).appendChild(st);
            function skipYtAds(){
                try {
                    var skip = document.querySelector('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button');
                    if (skip) skip.click();
                    var player = document.querySelector('.html5-video-player');
                    if (player && player.classList.contains('ad-showing')) {
                        var v = player.querySelector('video');
                        if (v) {
                            v.muted = true;
                            if (isFinite(v.duration) && v.duration > 0) {
                                v.currentTime = v.duration;
                            } else {
                                v.playbackRate = 16;
                            }
                        }
                    }
                } catch(e) {}
            }
            setInterval(skipYtAds, 500);
            skipYtAds();
        })();
    """.trimIndent()
}
