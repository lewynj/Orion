package com.orion.browser.extensions

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.webkit.WebView
import com.orion.browser.data.ExtensionPack
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipInputStream

/**
 * Orion Extension Pack Manager with Chrome Web Store (.crx CRX2/CRX3),
 * Load Unpacked directory (SAF DocumentsContract), .zip, and .json support.
 * Uses in-memory caching and background disk persistence for zero main-thread I/O lag.
 */
class ExtensionManager(context: Context) {

    private val appContext = context.applicationContext
    private val extRootDir = File(appContext.filesDir, "extensions").apply { if (!exists()) mkdirs() }
    private val indexFile = File(extRootDir, "index.json")

    companion object {
        const val CHROME_WEB_STORE_URL = "https://chromewebstore.google.com"
        private val CHROME_EXT_ID_REGEX = Regex("([a-p]{32})", RegexOption.IGNORE_CASE)
        private val MSG_PLACEHOLDER_REGEX = Regex("__MSG_([A-Za-z0-9_@]+)__")

        private val lock = Any()
        private val ioExecutor = Executors.newSingleThreadExecutor()
        private val mainHandler = Handler(Looper.getMainLooper())

        @Volatile
        private var cachedPacks: List<ExtensionPack>? = null

        /**
         * Extracts a 32-character Chrome extension ID from a Chrome Web Store URL or raw ID.
         */
        fun extractChromeExtensionId(input: String): String? {
            val trimmed = input.trim()
            if (trimmed.matches(Regex("^[a-p]{32}$", RegexOption.IGNORE_CASE))) {
                return trimmed.lowercase()
            }
            if (!trimmed.contains("chromewebstore.google.com", ignoreCase = true) &&
                !trimmed.contains("chrome.google.com/webstore", ignoreCase = true)
            ) {
                return null
            }
            val segments = try {
                Uri.parse(trimmed).pathSegments
            } catch (_: Exception) {
                emptyList()
            }
            val exactSegment = segments.lastOrNull { it.matches(Regex("^[a-p]{32}$", RegexOption.IGNORE_CASE)) }
            if (exactSegment != null) return exactSegment.lowercase()
            return CHROME_EXT_ID_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.lowercase()
        }
    }

    fun getLoadedPacks(): List<ExtensionPack> {
        cachedPacks?.let { return it }
        synchronized(lock) {
            cachedPacks?.let { return it }
            val loaded = readIndexFromDisk()
            cachedPacks = loaded
            return loaded
        }
    }

    /**
     * Downloads and installs a Chrome extension directly from the Chrome Web Store by URL or 32-char ID.
     */
    fun installFromChromeWebStoreAsync(
        urlOrId: String,
        onResult: (Result<ExtensionPack>) -> Unit
    ) {
        val extId = extractChromeExtensionId(urlOrId)
        if (extId == null) {
            onResult(Result.failure(IllegalArgumentException("Invalid Chrome Web Store URL or Extension ID.")))
            return
        }

        ioExecutor.execute {
            val result = try {
                val crxUrl = "https://clients2.google.com/service/update2/crx" +
                    "?response=redirect&os=android&arch=arm64&os_arch=arm64" +
                    "&nacl_arch=arm&prod=chromiumcrx&prodchannel=stable" +
                    "&prodversion=132.0.6834.83&acceptformat=crx2,crx3" +
                    "&x=id%3D${extId}%26uc"

                val bytes = downloadBytesFollowingRedirects(crxUrl)
                if (bytes.size < 16) {
                    throw IllegalStateException("Chrome Web Store returned an empty package.")
                }
                val zipBytes = stripCrxHeaderIfNeeded(bytes)
                val pack = parseZipBytes(zipBytes, forcedId = extId, fallbackSource = "Chrome Web Store")
                upsertPack(pack)
                Result.success(pack)
            } catch (e: Exception) {
                Result.failure(e)
            }
            mainHandler.post { onResult(result) }
        }
    }

    /**
     * Load an unpacked extension directory selected via Android's OpenDocumentTree (SAF).
     */
    fun loadUnpackedFromTreeUriAsync(
        treeUri: Uri,
        onResult: (Result<ExtensionPack>) -> Unit
    ) {
        ioExecutor.execute {
            val result = try {
                val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                val files = mutableMapOf<String, String>()
                collectTreeTextFiles(treeUri, rootDocId, "", files, depth = 0)
                val pack = buildPackFromFileMap(
                    files = files,
                    packId = UUID.randomUUID().toString().take(8),
                    fallbackSource = "Unpacked Folder"
                )
                upsertPack(pack)
                Result.success(pack)
            } catch (e: Exception) {
                Result.failure(e)
            }
            mainHandler.post { onResult(result) }
        }
    }

    /**
     * Load a .crx, .zip, or .json extension pack from a content Uri asynchronously.
     */
    fun loadPackFromUriAsync(uri: Uri, onResult: (Result<ExtensionPack>) -> Unit) {
        ioExecutor.execute {
            val result = try {
                val bytes = appContext.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalArgumentException("Could not open selected extension file.")

                val pack = when {
                    isCrxBytes(bytes) -> {
                        val zipBytes = stripCrxHeaderIfNeeded(bytes)
                        parseZipBytes(zipBytes, forcedId = null, fallbackSource = "CRX Extension")
                    }
                    isZipBytes(bytes) -> {
                        parseZipBytes(bytes, forcedId = null, fallbackSource = "ZIP Extension")
                    }
                    else -> {
                        parseJsonPack(bytes.toString(Charsets.UTF_8))
                    }
                }
                upsertPack(pack)
                Result.success(pack)
            } catch (e: Exception) {
                Result.failure(e)
            }
            mainHandler.post { onResult(result) }
        }
    }

    /**
     * Install a built-in minimalist demo pack so users can test loading, toggling, and unloading right away.
     */
    fun loadBuiltInDemoPack(): ExtensionPack {
        val pack = ExtensionPack(
            id = "orion-focus-demo",
            name = "Orion Focus Reader",
            version = "1.0.0",
            description = "Improves readability with smoother typography and clean rendering.",
            matches = listOf("*"),
            enabled = true,
            jsCode = "console.log('Orion Focus Reader active on ' + location.hostname);",
            cssCode = "body { -webkit-font-smoothing: antialiased; text-rendering: optimizeLegibility; }",
            installedAt = System.currentTimeMillis()
        )
        upsertPack(pack)
        return pack
    }

    fun setPackEnabled(id: String, enabled: Boolean) {
        val updated: List<ExtensionPack>
        synchronized(lock) {
            updated = (cachedPacks ?: readIndexFromDisk()).map {
                if (it.id == id) it.copy(enabled = enabled) else it
            }
            cachedPacks = updated
        }
        ioExecutor.execute { saveIndexToDisk(updated) }
    }

    /**
     * Unload an extension pack and delete any extracted files asynchronously.
     */
    fun unloadPack(id: String) {
        val updated: List<ExtensionPack>
        synchronized(lock) {
            updated = (cachedPacks ?: readIndexFromDisk()).filterNot { it.id == id }
            cachedPacks = updated
        }
        ioExecutor.execute {
            saveIndexToDisk(updated)
            val dir = File(extRootDir, id)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
        }
    }

    /**
     * Inject all enabled extension packs matching [url] into [webView].
     */
    fun injectMatchingExtensions(webView: WebView, url: String?) {
        if (url.isNullOrBlank() || (!url.startsWith("http://") && !url.startsWith("https://"))) return
        val enabledPacks = getLoadedPacks().filter { it.enabled && matchesUrl(it.matches, url) }
        if (enabledPacks.isEmpty()) return

        for (pack in enabledPacks) {
            if (pack.cssCode.isNotBlank()) {
                val escapedCss = JSONObject.quote(pack.cssCode)
                val cssScript = """
                    (function(){
                        var id = 'orion-ext-css-${pack.id}';
                        if (!document.getElementById(id)) {
                            var s = document.createElement('style');
                            s.id = id;
                            s.textContent = $escapedCss;
                            (document.head || document.documentElement).appendChild(s);
                        }
                    })();
                """.trimIndent()
                webView.evaluateJavascript(cssScript, null)
            }
            if (pack.jsCode.isNotBlank()) {
                val wrappedJs = "(function(){ try { ${pack.jsCode} } catch(e) { console.error(e); } })();"
                webView.evaluateJavascript(wrappedJs, null)
            }
        }
    }

    private fun upsertPack(pack: ExtensionPack) {
        val updated: List<ExtensionPack>
        synchronized(lock) {
            val list = (cachedPacks ?: readIndexFromDisk()).toMutableList()
            list.removeAll { it.id == pack.id || it.name.equals(pack.name, ignoreCase = true) }
            list.add(0, pack)
            updated = list.toList()
            cachedPacks = updated
        }
        ioExecutor.execute { saveIndexToDisk(updated) }
    }

    private fun downloadBytesFollowingRedirects(urlStr: String, maxRedirects: Int = 5): ByteArray {
        var currentUrl = urlStr
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 20_000
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Mobile Safari/537.36"
                )
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Missing redirect location.")
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    return@repeat
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw IllegalStateException("Download failed (HTTP $code).")
                }
                return conn.inputStream.use { readLimitedBytes(it, maxBytes = 25 * 1024 * 1024) }
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects while downloading extension.")
    }

    private fun readLimitedBytes(input: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalStateException("Extension package exceeds 25 MB limit.")
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun isCrxBytes(bytes: ByteArray): Boolean =
        bytes.size >= 12 &&
            bytes[0] == 'C'.code.toByte() &&
            bytes[1] == 'r'.code.toByte() &&
            bytes[2] == '2'.code.toByte() &&
            bytes[3] == '4'.code.toByte()

    private fun isZipBytes(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()

    /**
     * Strips CRX2 or CRX3 binary headers so standard ZipInputStream can read the Chrome extension archive.
     */
    private fun stripCrxHeaderIfNeeded(bytes: ByteArray): ByteArray {
        if (!isCrxBytes(bytes)) return bytes
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.getInt(4)
        val zipOffset = when (version) {
            2 -> {
                val pubKeyLen = buf.getInt(8)
                val sigLen = buf.getInt(12)
                16 + pubKeyLen + sigLen
            }
            3 -> {
                val headerSize = buf.getInt(8)
                12 + headerSize
            }
            else -> findZipSignatureOffset(bytes)
        }
        val safeOffset = if (zipOffset in 1 until bytes.size - 4 &&
            bytes[zipOffset] == 0x50.toByte() &&
            bytes[zipOffset + 1] == 0x4B.toByte()
        ) {
            zipOffset
        } else {
            findZipSignatureOffset(bytes)
        }
        if (safeOffset < 0) {
            throw IllegalArgumentException("Unsupported CRX archive format.")
        }
        return bytes.copyOfRange(safeOffset, bytes.size)
    }

    private fun findZipSignatureOffset(bytes: ByteArray): Int {
        for (i in 0 until bytes.size - 3) {
            if (bytes[i] == 0x50.toByte() &&
                bytes[i + 1] == 0x4B.toByte() &&
                bytes[i + 2] == 0x03.toByte() &&
                bytes[i + 3] == 0x04.toByte()
            ) {
                return i
            }
        }
        return -1
    }

    private fun parseZipBytes(
        zipBytes: ByteArray,
        forcedId: String?,
        fallbackSource: String
    ): ExtensionPack {
        val packId = forcedId ?: UUID.randomUUID().toString().take(8)
        val files = mutableMapOf<String, String>()

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val normalizedPath = entry.name.replace('\\', '/').trimStart('/')
                    if (isRelevantExtensionTextFile(normalizedPath)) {
                        val content = readLimitedBytes(zis, maxBytes = 2 * 1024 * 1024)
                            .toString(Charsets.UTF_8)
                        files[normalizedPath] = content
                        files[File(normalizedPath).name] = content
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return buildPackFromFileMap(files, packId, fallbackSource)
    }

    private fun collectTreeTextFiles(
        treeUri: Uri,
        parentDocId: String,
        prefix: String,
        outFiles: MutableMap<String, String>,
        depth: Int
    ) {
        if (depth > 5) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx)
                val name = cursor.getString(nameIdx) ?: continue
                val mime = cursor.getString(mimeIdx) ?: ""
                val relPath = if (prefix.isEmpty()) name else "$prefix/$name"

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    collectTreeTextFiles(treeUri, docId, relPath, outFiles, depth + 1)
                } else if (isRelevantExtensionTextFile(relPath)) {
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    val content = appContext.contentResolver.openInputStream(docUri)?.use {
                        readLimitedBytes(it, maxBytes = 2 * 1024 * 1024).toString(Charsets.UTF_8)
                    } ?: continue
                    outFiles[relPath] = content
                    outFiles[name] = content
                }
            }
        }
    }

    private fun isRelevantExtensionTextFile(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith("manifest.json") ||
            lower.endsWith("messages.json") ||
            lower.endsWith(".js") ||
            lower.endsWith(".css") ||
            lower.endsWith(".json")
    }

    private fun buildPackFromFileMap(
        files: Map<String, String>,
        packId: String,
        fallbackSource: String
    ): ExtensionPack {
        val manifestEntry = files.entries.firstOrNull {
            it.key.equals("manifest.json", ignoreCase = true) ||
                it.key.endsWith("/manifest.json", ignoreCase = true)
        } ?: throw IllegalArgumentException("Extension must contain a manifest.json file.")

        val manifestPrefix = manifestEntry.key.substringBeforeLast("manifest.json", "")
        val manifest = JSONObject(manifestEntry.value)
        val localeMessages = loadDefaultLocaleMessages(files, manifestPrefix, manifest)

        val jsBuilder = StringBuilder()
        val cssBuilder = StringBuilder()
        val matches = mutableListOf<String>()

        val contentScripts = manifest.optJSONArray("content_scripts")
        if (contentScripts != null && contentScripts.length() > 0) {
            for (i in 0 until contentScripts.length()) {
                val cs = contentScripts.getJSONObject(i)
                matches.addAll(extractMatches(cs.optJSONArray("matches")))
                val jsFiles = cs.optJSONArray("js")
                if (jsFiles != null) {
                    for (j in 0 until jsFiles.length()) {
                        resolveScriptContent(files, manifestPrefix, jsFiles.getString(j))
                            ?.let { jsBuilder.append(it).append('\n') }
                    }
                }
                val cssFiles = cs.optJSONArray("css")
                if (cssFiles != null) {
                    for (c in 0 until cssFiles.length()) {
                        resolveScriptContent(files, manifestPrefix, cssFiles.getString(c))
                            ?.let { cssBuilder.append(it).append('\n') }
                    }
                }
            }
        } else {
            matches.addAll(extractMatches(manifest.optJSONArray("matches")))
            val jsFile = manifest.optString("js", "")
            val cssFile = manifest.optString("css", "")
            if (jsFile.isNotBlank()) {
                jsBuilder.append(resolveScriptContent(files, manifestPrefix, jsFile) ?: jsFile)
            }
            if (cssFile.isNotBlank()) {
                cssBuilder.append(resolveScriptContent(files, manifestPrefix, cssFile) ?: cssFile)
            }
        }

        val rawName = manifest.optString("name", fallbackSource)
        val rawDesc = manifest.optString("description", "Loaded from $fallbackSource")
        val resolvedName = resolveLocalePlaceholder(rawName, localeMessages).ifBlank { fallbackSource }
        val resolvedDesc = resolveLocalePlaceholder(rawDesc, localeMessages)
            .ifBlank { "Loaded from $fallbackSource" }

        return ExtensionPack(
            id = packId,
            name = resolvedName,
            version = manifest.optString("version", "1.0.0"),
            description = resolvedDesc,
            matches = matches.distinct().ifEmpty { listOf("*") },
            enabled = true,
            jsCode = jsBuilder.toString(),
            cssCode = cssBuilder.toString(),
            installedAt = System.currentTimeMillis()
        )
    }

    private fun resolveScriptContent(
        files: Map<String, String>,
        prefix: String,
        scriptPath: String
    ): String? {
        val clean = scriptPath.replace('\\', '/').trimStart('/')
        return files["$prefix$clean"]
            ?: files[clean]
            ?: files[File(clean).name]
    }

    private fun loadDefaultLocaleMessages(
        files: Map<String, String>,
        prefix: String,
        manifest: JSONObject
    ): JSONObject? {
        val defaultLocale = manifest.optString("default_locale", "en").ifBlank { "en" }
        val candidates = listOf(
            "${prefix}_locales/$defaultLocale/messages.json",
            "${prefix}_locales/en/messages.json",
            "${prefix}_locales/en_US/messages.json",
            "_locales/$defaultLocale/messages.json",
            "_locales/en/messages.json"
        )
        val text = candidates.firstNotNullOfOrNull { files[it] } ?: return null
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveLocalePlaceholder(value: String, messages: JSONObject?): String {
        if (messages == null || !value.contains("__MSG_")) return value
        return MSG_PLACEHOLDER_REGEX.replace(value) { match ->
            val key = match.groupValues[1]
            messages.optJSONObject(key)?.optString("message")?.takeIf { it.isNotBlank() }
                ?: match.value
        }
    }

    private fun parseJsonPack(text: String): ExtensionPack {
        val obj = JSONObject(text)
        val matches = extractMatches(obj.optJSONArray("matches"))
        return ExtensionPack(
            id = UUID.randomUUID().toString().take(8),
            name = obj.optString("name", "Custom Extension"),
            version = obj.optString("version", "1.0.0"),
            description = obj.optString("description", "Loaded from JSON extension pack"),
            matches = matches,
            enabled = true,
            jsCode = obj.optString("js", ""),
            cssCode = obj.optString("css", ""),
            installedAt = System.currentTimeMillis()
        )
    }

    private fun readIndexFromDisk(): List<ExtensionPack> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val matchesArr = obj.optJSONArray("matches")
                    val matches = buildList {
                        if (matchesArr != null) {
                            for (m in 0 until matchesArr.length()) {
                                add(matchesArr.getString(m))
                            }
                        }
                    }.ifEmpty { listOf("*") }

                    add(
                        ExtensionPack(
                            id = obj.getString("id"),
                            name = obj.optString("name", "Unnamed Pack"),
                            version = obj.optString("version", "1.0"),
                            description = obj.optString("description", ""),
                            matches = matches,
                            enabled = obj.optBoolean("enabled", true),
                            jsCode = obj.optString("jsCode", ""),
                            cssCode = obj.optString("cssCode", ""),
                            installedAt = obj.optLong("installedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractMatches(arr: JSONArray?): List<String> {
        if (arr == null || arr.length() == 0) return listOf("*")
        return buildList {
            for (i in 0 until arr.length()) {
                add(arr.getString(i))
            }
        }
    }

    private fun matchesUrl(patterns: List<String>, url: String): Boolean {
        return patterns.any { pattern ->
            if (pattern == "*" || pattern == "<all_urls>" || pattern == "*://*/*") {
                true
            } else {
                val regex = Regex(
                    "^" + Regex.escape(pattern).replace("\\*", ".*") + "$",
                    RegexOption.IGNORE_CASE
                )
                regex.matches(url) || url.contains(pattern.replace("*", ""), ignoreCase = true)
            }
        }
    }

    private fun saveIndexToDisk(packs: List<ExtensionPack>) {
        try {
            val arr = JSONArray()
            packs.forEach { pack ->
                arr.put(
                    JSONObject().apply {
                        put("id", pack.id)
                        put("name", pack.name)
                        put("version", pack.version)
                        put("description", pack.description)
                        put("matches", JSONArray(pack.matches))
                        put("enabled", pack.enabled)
                        put("jsCode", pack.jsCode)
                        put("cssCode", pack.cssCode)
                        put("installedAt", pack.installedAt)
                    }
                )
            }
            indexFile.writeText(arr.toString())
        } catch (_: Exception) {
        }
    }
}
