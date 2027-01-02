package com.litetv.browser.browser

import android.net.Uri
import com.litetv.browser.data.PrefsManager
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

data class SearchSuggestion(
    val text: String,
    val subtitle: String? = null,
    val targetUrl: String? = null,
    val isHistory: Boolean = false
)

/**
 * Chrome-style omnibox suggestion provider:
 * Combines matching local Bookmarks & History with live Google Suggest autocomplete.
 */
class SearchSuggestHelper(private val prefs: PrefsManager) {

    private val executor = Executors.newSingleThreadExecutor()
    private val requestSeq = AtomicInteger(0)

    fun fetchSuggestions(query: String, callback: (List<SearchSuggestion>) -> Unit) {
        val trimmed = query.trim()
        val seq = requestSeq.incrementAndGet()

        if (trimmed.isEmpty()) {
            callback(emptyList())
            return
        }

        executor.execute {
            val results = mutableListOf<SearchSuggestion>()
            val seen = HashSet<String>()
            val lower = trimmed.lowercase(Locale.getDefault())

            // 1. Matching local bookmarks & history first (skipped in Incognito for privacy)
            if (!prefs.incognitoMode) {
                for (bm in prefs.getBookmarks()) {
                    if (bm.title.lowercase(Locale.getDefault()).contains(lower) ||
                        bm.url.lowercase(Locale.US).contains(lower)
                    ) {
                        if (seen.add(bm.url.lowercase(Locale.US))) {
                            results.add(
                                SearchSuggestion(
                                    text = bm.title,
                                    subtitle = bm.url.removePrefix("https://").removePrefix("http://"),
                                    targetUrl = bm.url,
                                    isHistory = true
                                )
                            )
                        }
                        if (results.size >= 2) break
                    }
                }

                for (h in prefs.getHistory()) {
                    if (h.title.lowercase(Locale.getDefault()).contains(lower) ||
                        h.url.lowercase(Locale.US).contains(lower)
                    ) {
                        if (seen.add(h.url.lowercase(Locale.US))) {
                            results.add(
                                SearchSuggestion(
                                    text = h.title,
                                    subtitle = h.url.removePrefix("https://").removePrefix("http://"),
                                    targetUrl = h.url,
                                    isHistory = true
                                )
                            )
                        }
                        if (results.size >= 4) break
                    }
                }
            }

            // 2. Live Google autocomplete suggestions
            if (seq == requestSeq.get() && !trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                val remote = queryGoogleSuggest(trimmed)
                for (item in remote) {
                    if (seen.add(item.lowercase(Locale.getDefault()))) {
                        results.add(SearchSuggestion(text = item))
                    }
                    if (results.size >= 6) break
                }
            }

            if (seq == requestSeq.get()) {
                callback(results)
            }
        }
    }

    private fun queryGoogleSuggest(query: String): List<String> {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL("https://suggestqueries.google.com/complete/search?client=firefox&hl=vi&q=${Uri.encode(query)}")
            conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONArray(body)
            val arr = root.optJSONArray(1) ?: return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length().coerceAtMost(5)) {
                val s = arr.optString(i)
                if (s.isNotBlank()) out.add(s)
            }
            out
        } catch (_: Exception) {
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }
}
