package com.litetv.browser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class SearchEngine(val label: String, val queryUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/search?q=");

    companion object {
        fun fromName(name: String?): SearchEngine =
            entries.firstOrNull { it.name == name } ?: GOOGLE
    }
}

class PrefsManager(context: Context) {

    private val prefs = context.getSharedPreferences("lite_tv_browser_prefs", Context.MODE_PRIVATE)

    var adBlockEnabled: Boolean
        get() = prefs.getBoolean(KEY_ADBLOCK, true)
        set(value) = prefs.edit().putBoolean(KEY_ADBLOCK, value).apply()

    var blockPopupsEnabled: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_POPUPS, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_POPUPS, value).apply()

    var desktopMode: Boolean
        get() = prefs.getBoolean(KEY_DESKTOP_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_DESKTOP_MODE, value).apply()

    var incognitoMode: Boolean
        get() = prefs.getBoolean(KEY_INCOGNITO, false)
        set(value) = prefs.edit().putBoolean(KEY_INCOGNITO, value).apply()

    var searchEngine: SearchEngine
        get() = SearchEngine.fromName(prefs.getString(KEY_SEARCH_ENGINE, SearchEngine.GOOGLE.name))
        set(value) = prefs.edit().putString(KEY_SEARCH_ENGINE, value.name).apply()

    var cursorSpeedMultiplier: Float
        get() = prefs.getFloat(KEY_CURSOR_SPEED, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_CURSOR_SPEED, value.coerceIn(0.6f, 2.0f)).apply()

    var lastAdblockUpdateMs: Long
        get() = prefs.getLong(KEY_ADBLOCK_UPDATED, 0L)
        set(value) = prefs.edit().putLong(KEY_ADBLOCK_UPDATED, value).apply()

    fun getBookmarks(): MutableList<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return defaultBookmarks()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<Bookmark>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    Bookmark(
                        title = obj.getString("title"),
                        url = obj.getString("url"),
                        accentColor = obj.optInt("color", 0xFF22C55E.toInt())
                    )
                )
            }
            if (result.isEmpty()) defaultBookmarks() else result
        } catch (_: Exception) {
            defaultBookmarks()
        }
    }

    fun saveBookmarks(list: List<Bookmark>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("color", item.accentColor)
                }
            )
        }
        prefs.edit().putString(KEY_BOOKMARKS, arr.toString()).apply()
    }

    fun addBookmark(bookmark: Bookmark) {
        val list = getBookmarks()
        if (list.none { it.url.equals(bookmark.url, ignoreCase = true) }) {
            list.add(bookmark)
            saveBookmarks(list)
        }
    }

    fun removeBookmark(url: String) {
        val list = getBookmarks()
        list.removeAll { it.url.equals(url, ignoreCase = true) }
        saveBookmarks(list)
    }

    fun isBookmarked(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        return getBookmarks().any { it.url.equals(url, ignoreCase = true) }
    }

    private fun defaultBookmarks(): MutableList<Bookmark> = mutableListOf(
        Bookmark("YouTube", "https://m.youtube.com", 0xFFDC2626.toInt()),
        Bookmark("Facebook", "https://m.facebook.com", 0xFF1877F2.toInt()),
        Bookmark("Google", "https://www.google.com", 0xFF2563EB.toInt()),
        Bookmark("VnExpress", "https://vnexpress.net", 0xFF9F1239.toInt()),
        Bookmark("Dân Trí", "https://dantri.com.vn", 0xFF15803D.toInt()),
        Bookmark("Tuổi Trẻ", "https://tuoitre.vn", 0xFF0284C7.toInt())
    )

    companion object {
        private const val KEY_ADBLOCK = "adblock_enabled"
        private const val KEY_BLOCK_POPUPS = "block_popups_enabled"
        private const val KEY_DESKTOP_MODE = "desktop_mode"
        private const val KEY_INCOGNITO = "incognito_mode"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_CURSOR_SPEED = "cursor_speed"
        private const val KEY_BOOKMARKS = "bookmarks_json"
        private const val KEY_ADBLOCK_UPDATED = "adblock_updated_ms"
    }
}
