package com.litetv.browser.browser

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * Ultra-lightweight in-memory domain & URL-pattern ad blocker.
 * Uses only a few hundred KB of RAM compared to ~30MB+ native libraries.
 */
class AdBlocker(context: Context) {

    private val blockedHosts = HashSet<String>(512)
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

    init {
        loadHosts(context)
    }

    private fun loadHosts(context: Context) {
        try {
            context.assets.open("adblock_hosts.txt").bufferedReader().useLines { lines ->
                lines.forEach { raw ->
                    val line = raw.trim().lowercase(Locale.US)
                    if (line.isNotEmpty() && !line.startsWith("#")) {
                        blockedHosts.add(line)
                    }
                }
            }
        } catch (_: Exception) {
            // Keep running safely if asset is missing
        }
    }

    fun isAd(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val lower = url.lowercase(Locale.US)
        val uri = try {
            Uri.parse(lower)
        } catch (_: Exception) {
            return false
        }
        val host = uri.host ?: return false

        // Exact host or parent-domain match (e.g. a.b.doubleclick.net -> doubleclick.net)
        var candidate = host
        while (candidate.contains('.')) {
            if (blockedHosts.contains(candidate)) return true
            val dotIndex = candidate.indexOf('.')
            if (dotIndex < 0 || dotIndex + 1 >= candidate.length) break
            candidate = candidate.substring(dotIndex + 1)
        }

        // Fast keyword check for obvious ad paths
        for (keyword in blockedUrlKeywords) {
            if (lower.contains(keyword)) return true
        }
        return false
    }

    fun createEmptyResponse(): WebResourceResponse =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
}
