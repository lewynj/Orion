package com.orion.browser.browser

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.orion.browser.data.DnsProvider
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Encrypted DNS-over-HTTPS (RFC 8484) resolver for Orion's Custom DNS feature.
 *
 * Supports:
 * - Control D (1j3wfcosjhu.dns.controld.com -> https://dns.controld.com/1j3wfcosjhu)
 * - AdGuard DNS (https://dns.adguard-dns.com/dns-query)
 * - Cloudflare DNS (https://cloudflare-dns.com/dns-query)
 * - Google DNS (https://dns.google/dns-query)
 *
 * Enforces DNS-level ad/tracker/YouTube-ad sinkhole responses (0.0.0.0, ::, NXDOMAIN, REFUSED)
 * with a fast TTL in-memory cache so repeat lookups are O(1) with zero jank.
 */
object CustomDnsResolver {

    private data class CacheEntry(
        val blocked: Boolean,
        val expiresAtMs: Long
    )

    private const val CACHE_TTL_MS = 10 * 60 * 1000L // 10 minutes
    private const val CONNECT_TIMEOUT_MS = 1100
    private const val READ_TIMEOUT_MS = 1200

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val testExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val dnsBlockedCounter = AtomicInteger(0)

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var activeProvider: DnsProvider = DnsProvider.CONTROLD_YOUTUBE
        private set

    val dnsBlockedCount: Int
        get() = dnsBlockedCounter.get()

    fun configure(isEnabled: Boolean, provider: DnsProvider) {
        val changed = (enabled != isEnabled) || (activeProvider != provider)
        enabled = isEnabled
        activeProvider = provider
        if (changed) {
            cache.clear()
        }
    }

    fun clearCache() {
        cache.clear()
    }

    /**
     * Checks if [host] is sinkholed/blocked by the currently enabled Custom DNS provider.
     * Invoked on Chromium's IO thread from WebViewClient.shouldInterceptRequest.
     */
    fun isHostBlockedByCustomDns(host: String?): Boolean {
        if (!enabled || host.isNullOrBlank()) return false
        val cleanHost = host.trim().lowercase().trimEnd('.')
        if (cleanHost.isEmpty() || isIpLiteral(cleanHost) || isDohInfrastructureHost(cleanHost)) {
            return false
        }

        val provider = activeProvider
        val cacheKey = "${provider.key}:$cleanHost"
        val now = SystemClock.elapsedRealtime()
        cache[cacheKey]?.let { entry ->
            if (now < entry.expiresAtMs) {
                if (entry.blocked) dnsBlockedCounter.incrementAndGet()
                return entry.blocked
            }
        }

        val blocked = queryDohBlocked(provider, cleanHost)
        cache[cacheKey] = CacheEntry(blocked = blocked, expiresAtMs = now + CACHE_TTL_MS)
        if (blocked) {
            dnsBlockedCounter.incrementAndGet()
        }
        return blocked
    }

    /**
     * Live connectivity & latency check for the Settings UI.
     */
    fun testProviderAsync(
        provider: DnsProvider,
        onResult: (ok: Boolean, latencyMs: Long, message: String) -> Unit
    ) {
        testExecutor.execute {
            val start = SystemClock.elapsedRealtime()
            val result = try {
                val wireQuery = buildDnsAQuery("example.com")
                val response = sendDohPost(provider.dohUrl, wireQuery, timeoutMs = 4000)
                val elapsed = SystemClock.elapsedRealtime() - start
                if (response != null && response.size >= 12) {
                    Triple(true, elapsed, "Connected (${elapsed} ms) • ${provider.hostname}")
                } else {
                    Triple(false, elapsed, "No valid DNS response from ${provider.hostname}")
                }
            } catch (e: Exception) {
                val elapsed = SystemClock.elapsedRealtime() - start
                Triple(false, elapsed, "Failed: ${e.localizedMessage ?: "Network error"}")
            }
            mainHandler.post { onResult(result.first, result.second, result.third) }
        }
    }

    private fun queryDohBlocked(provider: DnsProvider, host: String): Boolean {
        return try {
            val query = buildDnsAQuery(host)
            val response = sendDohPost(provider.dohUrl, query, timeoutMs = READ_TIMEOUT_MS)
                ?: return false
            isDnsResponseBlocked(response)
        } catch (_: Exception) {
            // Fail open on transient network timeouts so browsing stays reliable
            false
        }
    }

    private fun sendDohPost(dohUrl: String, wireQuery: ByteArray, timeoutMs: Int): ByteArray? {
        val conn = (URL(dohUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = CONNECT_TIMEOUT_MS.coerceAtMost(timeoutMs)
            readTimeout = timeoutMs
            setRequestProperty("Content-Type", "application/dns-message")
            setRequestProperty("Accept", "application/dns-message")
        }
        return try {
            conn.outputStream.use { it.write(wireQuery) }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Builds a minimal RFC 1035 DNS A-record query packet.
     */
    private fun buildDnsAQuery(domain: String): ByteArray {
        val out = ByteArrayOutputStream(64)
        // Header: ID=0x1234, Flags=0x0100 (standard query, RD=1), QDCOUNT=1, AN/NS/AR=0
        out.write(0x12); out.write(0x34)
        out.write(0x01); out.write(0x00)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)
        out.write(0x00); out.write(0x00)

        // QNAME labels
        for (label in domain.split('.')) {
            if (label.isEmpty() || label.length > 63) continue
            val bytes = label.toByteArray(Charsets.US_ASCII)
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0x00) // terminator
        // QTYPE = A (1), QCLASS = IN (1)
        out.write(0x00); out.write(0x01)
        out.write(0x00); out.write(0x01)
        return out.toByteArray()
    }

    /**
     * Parses RFC 1035 DNS response to detect ad-blocking sinkholes:
     * - RCODE 3 (NXDOMAIN) or RCODE 5 (REFUSED)
     * - A record resolving to 0.0.0.0 or 127.0.0.1
     * - AAAA record resolving to :: (all zeros)
     */
    private fun isDnsResponseBlocked(pkt: ByteArray): Boolean {
        if (pkt.size < 12) return false
        val rcode = pkt[3].toInt() and 0x0F
        if (rcode == 3 || rcode == 5) return true // NXDOMAIN or REFUSED
        if (rcode != 0) return false

        val qdCount = ((pkt[4].toInt() and 0xFF) shl 8) or (pkt[5].toInt() and 0xFF)
        val anCount = ((pkt[6].toInt() and 0xFF) shl 8) or (pkt[7].toInt() and 0xFF)
        if (anCount == 0) return false

        var offset = 12
        // Skip Question section
        repeat(qdCount) {
            offset = skipDnsName(pkt, offset)
            if (offset < 0 || offset + 4 > pkt.size) return false
            offset += 4
        }

        // Inspect Answer records
        repeat(anCount) {
            offset = skipDnsName(pkt, offset)
            if (offset < 0 || offset + 10 > pkt.size) return false
            val type = ((pkt[offset].toInt() and 0xFF) shl 8) or (pkt[offset + 1].toInt() and 0xFF)
            val rdLen = ((pkt[offset + 8].toInt() and 0xFF) shl 8) or (pkt[offset + 9].toInt() and 0xFF)
            offset += 10
            if (offset + rdLen > pkt.size) return false

            if (type == 1 && rdLen == 4) {
                val b0 = pkt[offset].toInt() and 0xFF
                val b1 = pkt[offset + 1].toInt() and 0xFF
                val b2 = pkt[offset + 2].toInt() and 0xFF
                val b3 = pkt[offset + 3].toInt() and 0xFF
                val isZeroIp = (b0 == 0 && b1 == 0 && b2 == 0 && b3 == 0)
                val isLoopback = (b0 == 127 && b1 == 0 && b2 == 0 && b3 == 1)
                if (isZeroIp || isLoopback) return true
            } else if (type == 28 && rdLen == 16) {
                var allZero = true
                for (i in 0 until 16) {
                    if (pkt[offset + i].toInt() != 0) {
                        allZero = false
                        break
                    }
                }
                if (allZero) return true
            }
            offset += rdLen
        }
        return false
    }

    private fun skipDnsName(pkt: ByteArray, start: Int): Int {
        var idx = start
        while (idx < pkt.size) {
            val len = pkt[idx].toInt() and 0xFF
            if (len == 0) return idx + 1
            if ((len and 0xC0) == 0xC0) {
                return if (idx + 2 <= pkt.size) idx + 2 else -1
            }
            idx += 1 + len
        }
        return -1
    }

    private fun isIpLiteral(host: String): Boolean {
        if (host.contains(':')) return true
        return host.all { it.isDigit() || it == '.' }
    }

    private fun isDohInfrastructureHost(host: String): Boolean {
        return host == "dns.controld.com" ||
            host.endsWith(".dns.controld.com") ||
            host == "dns.adguard-dns.com" ||
            host == "cloudflare-dns.com" ||
            host == "dns.google"
    }
}
