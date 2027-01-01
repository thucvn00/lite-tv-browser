package com.litetv.browser.browser

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import com.litetv.browser.data.PrefsManager
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Lightweight 3rd-party AdBlocker powered by Peter Lowe's Ad/Tracking List
 * + ABPVN (Vietnam ad filter) with local caching and background refresh.
 * Uses ~1-2MB RAM and adds zero native .so bloat to the APK.
 */
class AdBlocker(private val context: Context, private val prefs: PrefsManager) {

    private val blockedHosts: MutableSet<String> = Collections.synchronizedSet(HashSet(4096))
    private val executor = Executors.newSingleThreadExecutor()

    private val blockedUrlKeywords = listOf(
        "/pagead/",
        "/adservice/",
        "/ads/js/",
        "/popunder",
        "/vast.xml",
        "doubleclick.net",
        "googlesyndication.com",
        "admicro.vn/js/",
        "adserver"
    )

    private val cacheFile: File
        get() = File(context.filesDir, "third_party_adblock_hosts.txt")

    val hostCount: Int
        get() = blockedHosts.size

    init {
        loadBuiltInHosts()
        loadCachedThirdPartyHosts()
        refreshThirdPartyListsIfNeeded(force = false)
    }

    private fun loadBuiltInHosts() {
        try {
            context.assets.open("adblock_hosts.txt").bufferedReader().useLines { lines ->
                parseAndAddLines(lines)
            }
        } catch (_: Exception) {
        }
    }

    private fun loadCachedThirdPartyHosts() {
        val file = cacheFile
        if (!file.exists()) return
        try {
            file.bufferedReader().useLines { lines ->
                parseAndAddLines(lines)
            }
        } catch (_: Exception) {
        }
    }

    fun refreshThirdPartyListsIfNeeded(force: Boolean, onDone: ((Int) -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (!force && cacheFile.exists() && (now - prefs.lastAdblockUpdateMs) < REFRESH_INTERVAL_MS) {
            onDone?.invoke(blockedHosts.size)
            return
        }

        executor.execute {
            val downloaded = HashSet<String>(4096)
            for (sourceUrl in THIRD_PARTY_SOURCES) {
                fetchHostsFromUrl(sourceUrl, downloaded)
            }
            if (downloaded.isNotEmpty()) {
                try {
                    cacheFile.bufferedWriter().use { writer ->
                        for (host in downloaded) {
                            writer.write(host)
                            writer.newLine()
                        }
                    }
                    blockedHosts.addAll(downloaded)
                    prefs.lastAdblockUpdateMs = System.currentTimeMillis()
                } catch (_: Exception) {
                }
            }
            onDone?.invoke(blockedHosts.size)
        }
    }

    private fun fetchHostsFromUrl(urlStr: String, out: MutableSet<String>) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("User-Agent", "LiteTVBrowser/1.1")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return
            conn.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    extractDomain(raw)?.let { domain ->
                        if (out.size < MAX_THIRD_PARTY_DOMAINS) {
                            out.add(domain)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseAndAddLines(lines: Sequence<String>) {
        lines.forEach { raw ->
            extractDomain(raw)?.let { blockedHosts.add(it) }
        }
    }

    /**
     * Supports plain host lists, /etc/hosts format (0.0.0.0 domain),
     * and AdBlock Plus domain rules (||domain.com^).
     */
    private fun extractDomain(raw: String): String? {
        val line = raw.trim().lowercase(Locale.US)
        if (line.isEmpty() || line.startsWith("#") || line.startsWith("!") || line.startsWith("[")) {
            return null
        }

        // AdBlock Plus domain rule: ||example.com^
        if (line.startsWith("||")) {
            val cleaned = line.removePrefix("||")
            val end = cleaned.indexOfAny(charArrayOf('^', '/', '$', '*'))
            val domain = if (end > 0) cleaned.substring(0, end) else cleaned
            return if (isValidDomain(domain)) domain else null
        }

        // Hosts file format: "0.0.0.0 ad.example.com" or "127.0.0.1 ad.example.com"
        val parts = line.split(Regex("\\s+"))
        val candidate = when {
            parts.size >= 2 && (parts[0] == "0.0.0.0" || parts[0] == "127.0.0.1") -> parts[1]
            parts.size == 1 -> parts[0]
            else -> return null
        }
        return if (isValidDomain(candidate)) candidate else null
    }

    private fun isValidDomain(domain: String): Boolean {
        if (domain.length < 4 || domain.length > 120) return false
        if (!domain.contains('.')) return false
        if (domain == "localhost" || domain == "localhost.localdomain") return false
        return domain.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' }
    }

    fun isAd(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        val host = try {
            Uri.parse(lower).host
        } catch (_: Exception) {
            null
        } ?: return false

        var candidate = host
        while (candidate.contains('.')) {
            if (blockedHosts.contains(candidate)) return true
            val dotIndex = candidate.indexOf('.')
            if (dotIndex < 0 || dotIndex + 1 >= candidate.length) break
            candidate = candidate.substring(dotIndex + 1)
        }

        for (keyword in blockedUrlKeywords) {
            if (lower.contains(keyword)) return true
        }
        return false
    }

    fun createEmptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    companion object {
        private const val REFRESH_INTERVAL_MS = 3L * 24L * 60L * 60L * 1000L // 3 days
        private const val MAX_THIRD_PARTY_DOMAINS = 12_000
        private val THIRD_PARTY_SOURCES = listOf(
            // Peter Lowe's lightweight, high-precision Ad & Tracking list (~3,600 domains)
            "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=nohtml&showintro=0&mimetype=plaintext",
            // ABPVN (Vietnam AdBlock list)
            "https://abpvn.com/filter/abpvn-s48632.txt"
        )
    }
}
