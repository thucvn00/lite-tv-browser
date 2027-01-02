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

    var darkWebMode: Boolean
        get() = prefs.getBoolean(KEY_DARK_WEB_MODE, false)
        set(value) = prefs.edit().putBoolean(KEY_DARK_WEB_MODE, value).apply()

    var incognitoMode: Boolean
        get() = prefs.getBoolean(KEY_INCOGNITO, false)
        set(value) = prefs.edit().putBoolean(KEY_INCOGNITO, value).apply()

    var searchEngine: SearchEngine
        get() = SearchEngine.fromName(prefs.getString(KEY_SEARCH_ENGINE, SearchEngine.GOOGLE.name))
        set(value) = prefs.edit().putString(KEY_SEARCH_ENGINE, value.name).apply()

    var cursorSpeedMultiplier: Float
        get() = prefs.getFloat(KEY_CURSOR_SPEED, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_CURSOR_SPEED, value.coerceIn(0.5f, 2.0f)).apply()

    var grabSpeedMultiplier: Float
        get() = prefs.getFloat(KEY_GRAB_SPEED, 1.0f)
        set(value) = prefs.edit().putFloat(KEY_GRAB_SPEED, value.coerceIn(0.5f, 2.0f)).apply()

    var grabModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_GRAB_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_GRAB_ENABLED, value).apply()

    // 0 = CENTER_CROP (Đầy màn hình), 1 = FIT_CENTER (Vừa khung), 2 = FIT_XY (Khít 16:9)
    var wallpaperScaleMode: Int
        get() = prefs.getInt(KEY_WALLPAPER_SCALE, 0)
        set(value) = prefs.edit().putInt(KEY_WALLPAPER_SCALE, value.coerceIn(0, 2)).apply()

    // Focal position in percent (0f..100f, default 50f = centered)
    var wallpaperPosX: Float
        get() = prefs.getFloat(KEY_WALLPAPER_POS_X, 50f)
        set(value) = prefs.edit().putFloat(KEY_WALLPAPER_POS_X, value.coerceIn(0f, 100f)).apply()

    var wallpaperPosY: Float
        get() = prefs.getFloat(KEY_WALLPAPER_POS_Y, 50f)
        set(value) = prefs.edit().putFloat(KEY_WALLPAPER_POS_Y, value.coerceIn(0f, 100f)).apply()

    // Wallpaper brightness 20..100 (100 = full bright, 20 = heavily dimmed)
    var wallpaperBrightness: Int
        get() = prefs.getInt(KEY_WALLPAPER_BRIGHTNESS, 55)
        set(value) = prefs.edit().putInt(KEY_WALLPAPER_BRIGHTNESS, value.coerceIn(20, 100)).apply()

    var lastAdblockUpdateMs: Long
        get() = prefs.getLong(KEY_ADBLOCK_UPDATED, 0L)
        set(value) = prefs.edit().putLong(KEY_ADBLOCK_UPDATED, value).apply()

    var lastVisitedUrl: String?
        get() = prefs.getString(KEY_LAST_URL, null)
        set(value) = prefs.edit().putString(KEY_LAST_URL, value).apply()

    val blockedAdsCount: Long
        get() = prefs.getLong(KEY_BLOCKED_ADS_COUNT, 0L)

    fun incrementBlockedAds() {
        val next = blockedAdsCount + 1L
        prefs.edit().putLong(KEY_BLOCKED_ADS_COUNT, next).apply()
    }

    // --- Bookmarks ---

    fun getBookmarks(): MutableList<Bookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return mutableListOf()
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
            result
        } catch (_: Exception) {
            mutableListOf()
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

    // --- Browsing History (capped at 100 entries for 2GB RAM efficiency) ---

    fun getHistory(): MutableList<HistoryItem> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            val result = mutableListOf<HistoryItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                result.add(
                    HistoryItem(
                        title = obj.optString("title", ""),
                        url = obj.getString("url"),
                        timestamp = obj.optLong("ts", 0L)
                    )
                )
            }
            result
        } catch (_: Exception) {
            mutableListOf()
        }
    }

    fun addHistory(title: String, url: String) {
        if (incognitoMode || url.isBlank() || url == "about:blank") return
        val list = getHistory()
        list.removeAll { it.url.equals(url, ignoreCase = true) }
        list.add(0, HistoryItem(title.ifBlank { url }, url, System.currentTimeMillis()))
        val trimmed = if (list.size > MAX_HISTORY_ITEMS) list.subList(0, MAX_HISTORY_ITEMS) else list
        saveHistory(trimmed)
    }

    fun removeHistoryItem(url: String) {
        val list = getHistory()
        list.removeAll { it.url.equals(url, ignoreCase = true) }
        saveHistory(list)
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private fun saveHistory(list: List<HistoryItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("title", item.title)
                    put("url", item.url)
                    put("ts", item.timestamp)
                }
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    companion object {
        private const val MAX_HISTORY_ITEMS = 100
        private const val KEY_ADBLOCK = "adblock_enabled"
        private const val KEY_BLOCK_POPUPS = "block_popups_enabled"
        private const val KEY_DESKTOP_MODE = "desktop_mode"
        private const val KEY_DARK_WEB_MODE = "dark_web_mode"
        private const val KEY_INCOGNITO = "incognito_mode"
        private const val KEY_SEARCH_ENGINE = "search_engine"
        private const val KEY_CURSOR_SPEED = "cursor_speed"
        private const val KEY_GRAB_SPEED = "grab_speed"
        private const val KEY_GRAB_ENABLED = "grab_enabled"
        private const val KEY_WALLPAPER_SCALE = "wallpaper_scale_mode"
        private const val KEY_WALLPAPER_POS_X = "wallpaper_pos_x"
        private const val KEY_WALLPAPER_POS_Y = "wallpaper_pos_y"
        private const val KEY_WALLPAPER_BRIGHTNESS = "wallpaper_brightness"
        private const val KEY_BOOKMARKS = "bookmarks_json"
        private const val KEY_HISTORY = "history_json"
        private const val KEY_ADBLOCK_UPDATED = "adblock_updated_ms"
        private const val KEY_LAST_URL = "last_visited_url"
        private const val KEY_BLOCKED_ADS_COUNT = "blocked_ads_count"
    }
}
