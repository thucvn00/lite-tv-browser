package com.litetv.browser

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.litetv.browser.browser.AdBlocker
import com.litetv.browser.browser.BrowserController
import com.litetv.browser.browser.SearchSuggestHelper
import com.litetv.browser.data.Bookmark
import com.litetv.browser.data.DownloadHelper
import com.litetv.browser.data.DownloadedFile
import com.litetv.browser.data.HistoryItem
import com.litetv.browser.data.PrefsManager
import com.litetv.browser.data.SearchEngine
import com.litetv.browser.data.WallpaperHelper
import com.litetv.browser.databinding.ActivityMainBinding
import com.litetv.browser.ui.BookmarkAdapter
import com.litetv.browser.ui.DownloadAdapter
import com.litetv.browser.ui.HistoryAdapter
import com.litetv.browser.ui.SuggestionAdapter
import java.io.File
import java.util.Locale

class MainActivity : AppCompatActivity(), BrowserController.Listener {

    private enum class HomeTab { HOME, HISTORY, DOWNLOADS, SETTINGS }
    private enum class SettingCategory { ADBLOCK, SEARCH, CURSOR, WALLPAPER, DARK_WEB, CLEAR_DATA }

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var adBlocker: AdBlocker
    private lateinit var downloadHelper: DownloadHelper
    private lateinit var wallpaperHelper: WallpaperHelper
    private lateinit var suggestHelper: SearchSuggestHelper
    private lateinit var controller: BrowserController
    private lateinit var bookmarkAdapter: BookmarkAdapter
    private lateinit var historyAdapter: HistoryAdapter
    private lateinit var downloadAdapter: DownloadAdapter
    private lateinit var homeSuggestAdapter: SuggestionAdapter
    private lateinit var floatingSuggestAdapter: SuggestionAdapter

    private val suggestHandler = Handler(Looper.getMainLooper())
    private var pendingSuggestRunnable: Runnable? = null
    private var suppressSuggest = false

    private var wallpaperBitmap: Bitmap? = null
    private var isAdjustingWallpaper = false
    private var webView: WebView? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var isBrowsing = false
    private var isFloatingMenuVisible = false
    private var currentHomeTab = HomeTab.HOME
    private var currentSettingCategory = SettingCategory.ADBLOCK
    private var lastBackPressMs = 0L

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val query = matches?.firstOrNull()
            if (!query.isNullOrBlank()) {
                openUrl(query)
            }
        }
    }

    private val wallpaperPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val saved = wallpaperHelper.saveFromUri(uri)
            if (saved) {
                loadCustomWallpaper()
                if (currentHomeTab == HomeTab.SETTINGS && currentSettingCategory == SettingCategory.WALLPAPER) {
                    renderSettingDetail(SettingCategory.WALLPAPER)
                }
                toast("Đã cập nhật ảnh nền trang chủ")
            } else {
                toast("Không thể đọc ảnh này, hãy thử ảnh khác")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enterImmersiveMode()

        prefs = PrefsManager(this)
        adBlocker = AdBlocker(this, prefs)
        downloadHelper = DownloadHelper(this)
        wallpaperHelper = WallpaperHelper(this)
        suggestHelper = SearchSuggestHelper(prefs)
        controller = BrowserController(prefs, adBlocker, this)

        setupHomeScreen()
        setupFloatingMenu()
        setupCursorLayout()
        loadCustomWallpaper()
        updateToggleVisuals()

        val initialUrl = intent?.dataString
        if (!initialUrl.isNullOrBlank()) {
            openUrl(initialUrl)
        } else {
            showHomeScreen(HomeTab.HOME)
        }
    }

    private fun setupHomeScreen() {
        bookmarkAdapter = BookmarkAdapter(
            items = prefs.getBookmarks(),
            onClick = { openUrl(it.url) },
            onLongClick = { confirmRemoveBookmark(it) },
            onAddClick = { showAddBookmarkDialog() }
        )
        binding.rvBookmarks.layoutManager = GridLayoutManager(this, 4)
        binding.rvBookmarks.adapter = bookmarkAdapter

        historyAdapter = HistoryAdapter(
            items = prefs.getHistory(),
            onClick = { openUrl(it.url) },
            onDelete = { confirmDeleteHistoryItem(it) }
        )
        binding.rvHistory.layoutManager = LinearLayoutManager(this)
        binding.rvHistory.adapter = historyAdapter

        downloadAdapter = DownloadAdapter(
            items = downloadHelper.getDownloadedFiles(),
            onClick = { openDownloadedFile(it) },
            onDelete = { confirmDeleteDownload(it) }
        )
        binding.rvDownloads.layoutManager = LinearLayoutManager(this)
        binding.rvDownloads.adapter = downloadAdapter

        // Chrome-style Home suggestions
        homeSuggestAdapter = SuggestionAdapter { suggestion ->
            hideAllSuggestions()
            openUrl(suggestion.targetUrl ?: suggestion.text)
        }
        binding.rvHomeSuggestions.layoutManager = LinearLayoutManager(this)
        binding.rvHomeSuggestions.adapter = homeSuggestAdapter

        // Left sidebar navigation (pure Coji TV: Home, History, Downloads, Settings)
        binding.navHome.setOnClickListener { switchHomeTab(HomeTab.HOME) }
        binding.navHistory.setOnClickListener { switchHomeTab(HomeTab.HISTORY) }
        binding.navDownloads.setOnClickListener { switchHomeTab(HomeTab.DOWNLOADS) }
        binding.navSettings.setOnClickListener { switchHomeTab(HomeTab.SETTINGS) }
        binding.btnClearHistory.setOnClickListener { confirmClearAllHistory() }
        setupSettingsPanel()

        // Home search bar + Chrome-style live autocomplete
        binding.etHomeSearch.setOnEditorActionListener { v, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                hideAllSuggestions()
                openUrl(v.text.toString())
                true
            } else {
                false
            }
        }
        binding.etHomeSearch.addTextChangedListener(createSuggestWatcher(isFloating = false))

        // Action pills
        binding.btnActionBrowse.setOnClickListener {
            openUrl(prefs.lastVisitedUrl ?: "https://www.google.com")
        }
        binding.btnActionVoice.setOnClickListener { startVoiceSearch() }
        binding.btnActionIncognito.setOnClickListener {
            prefs.incognitoMode = !prefs.incognitoMode
            if (prefs.incognitoMode) {
                controller.clearBrowsingData(webView)
                toast("Đã bật chế độ Ẩn danh")
            } else {
                toast("Đã tắt chế độ Ẩn danh")
            }
            updateToggleVisuals()
        }
    }

    private fun setupFloatingMenu() {
        binding.floatingMenuBackdrop.setOnClickListener { setFloatingMenuVisible(false) }

        floatingSuggestAdapter = SuggestionAdapter { suggestion ->
            hideAllSuggestions()
            openUrl(suggestion.targetUrl ?: suggestion.text)
        }
        binding.rvFloatingSuggestions.layoutManager = LinearLayoutManager(this)
        binding.rvFloatingSuggestions.adapter = floatingSuggestAdapter

        binding.btnBack.setOnClickListener {
            setFloatingMenuVisible(false)
            if (webView?.canGoBack() == true) webView?.goBack() else showHomeScreen(HomeTab.HOME)
        }
        binding.btnForward.setOnClickListener {
            setFloatingMenuVisible(false)
            if (webView?.canGoForward() == true) webView?.goForward()
        }
        binding.btnReload.setOnClickListener {
            webView?.reload()
            setFloatingMenuVisible(false)
        }
        binding.btnHome.setOnClickListener { showHomeScreen(HomeTab.HOME) }
        binding.btnVoice.setOnClickListener {
            setFloatingMenuVisible(false)
            startVoiceSearch()
        }

        binding.etUrlBar.setOnEditorActionListener { v, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                hideAllSuggestions()
                openUrl(v.text.toString())
                true
            } else {
                false
            }
        }
        binding.etUrlBar.addTextChangedListener(createSuggestWatcher(isFloating = true))

        binding.btnBookmark.setOnClickListener {
            val url = controller.currentUrl ?: return@setOnClickListener
            if (prefs.isBookmarked(url)) {
                prefs.removeBookmark(url)
                toast("Đã xóa khỏi dấu trang")
            } else {
                val title = controller.currentTitle.ifBlank { url }
                prefs.addBookmark(Bookmark(title.take(24), url))
                toast("Đã lưu dấu trang")
            }
            bookmarkAdapter.updateData(prefs.getBookmarks())
            updateBookmarksSectionVisibility()
            updateToggleVisuals()
        }

        binding.btnUserAgent.setOnClickListener {
            prefs.desktopMode = !prefs.desktopMode
            webView?.let { wv ->
                controller.applyUserAgent(wv, prefs.desktopMode)
                wv.reload()
            }
            updateToggleVisuals()
            toast(if (prefs.desktopMode) "Chế độ Máy tính (Desktop)" else "Chế độ Di động (Nhẹ RAM)")
            setFloatingMenuVisible(false)
        }

        binding.btnToggleAdblock.setOnClickListener {
            prefs.adBlockEnabled = !prefs.adBlockEnabled
            updateToggleVisuals()
            toast(if (prefs.adBlockEnabled) "Đã bật Chặn quảng cáo" else "Đã tắt Chặn quảng cáo")
            webView?.reload()
        }

        binding.btnTogglePopup.setOnClickListener {
            prefs.blockPopupsEnabled = !prefs.blockPopupsEnabled
            webView?.let { controller.applyPopupSetting(it, prefs.blockPopupsEnabled) }
            updateToggleVisuals()
            toast(if (prefs.blockPopupsEnabled) "Đã bật Chặn cửa sổ bật lên" else "Đã tắt Chặn cửa sổ bật lên")
        }
    }

    private fun createSuggestWatcher(isFloating: Boolean): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) {
            if (suppressSuggest) return
            val query = s?.toString().orEmpty()
            pendingSuggestRunnable?.let { suggestHandler.removeCallbacks(it) }
            if (query.trim().isEmpty()) {
                hideAllSuggestions()
                return
            }
            val runnable = Runnable {
                suggestHelper.fetchSuggestions(query) { list ->
                    runOnUiThread {
                        if (isFloating) {
                            if (!isFloatingMenuVisible || list.isEmpty()) {
                                binding.rvFloatingSuggestions.visibility = View.GONE
                            } else {
                                floatingSuggestAdapter.updateData(list)
                                binding.rvFloatingSuggestions.visibility = View.VISIBLE
                            }
                        } else {
                            if (isBrowsing || currentHomeTab != HomeTab.HOME || list.isEmpty()) {
                                binding.rvHomeSuggestions.visibility = View.GONE
                            } else {
                                homeSuggestAdapter.updateData(list)
                                binding.rvHomeSuggestions.visibility = View.VISIBLE
                            }
                        }
                    }
                }
            }
            pendingSuggestRunnable = runnable
            suggestHandler.postDelayed(runnable, 200L)
        }
    }

    private fun hideAllSuggestions() {
        pendingSuggestRunnable?.let { suggestHandler.removeCallbacks(it) }
        binding.rvHomeSuggestions.visibility = View.GONE
        binding.rvFloatingSuggestions.visibility = View.GONE
    }

    private fun setupCursorLayout() {
        binding.cursorLayout.speedMultiplier = prefs.cursorSpeedMultiplier
        binding.cursorLayout.grabSpeedMultiplier = prefs.grabSpeedMultiplier
        binding.cursorLayout.grabFeatureEnabled = prefs.grabModeEnabled
        binding.cursorLayout.onGrabModeChanged = { grabbing ->
            binding.tvGrabHint.visibility = if (grabbing) View.VISIBLE else View.GONE
        }
        binding.cursorLayout.onTopEdgeReached = {
            if (isBrowsing && !isFloatingMenuVisible && fullscreenView == null) {
                setFloatingMenuVisible(true)
            }
        }
    }

    private fun loadCustomWallpaper() {
        wallpaperBitmap?.recycle()
        wallpaperBitmap = wallpaperHelper.loadWallpaperBitmap()
        val bmp = wallpaperBitmap
        if (bmp != null) {
            binding.ivHomeWallpaper.setImageBitmap(bmp)
            binding.ivHomeWallpaper.visibility = View.VISIBLE
            binding.homeWallpaperScrim.alpha = (100 - prefs.wallpaperBrightness) / 100f
            binding.homeWallpaperScrim.visibility = View.VISIBLE
            applyWallpaperTransform()
        } else {
            binding.ivHomeWallpaper.setImageDrawable(null)
            binding.ivHomeWallpaper.visibility = View.GONE
            binding.homeWallpaperScrim.visibility = View.GONE
        }
    }

    private fun applyWallpaperTransform() {
        val bmp = wallpaperBitmap ?: return
        val iv = binding.ivHomeWallpaper
        iv.post {
            val vw = iv.width.toFloat()
            val vh = iv.height.toFloat()
            val bw = bmp.width.toFloat()
            val bh = bmp.height.toFloat()
            if (vw <= 0f || vh <= 0f || bw <= 0f || bh <= 0f) return@post

            when (prefs.wallpaperScaleMode) {
                1 -> iv.scaleType = ImageView.ScaleType.FIT_CENTER
                2 -> iv.scaleType = ImageView.ScaleType.FIT_XY
                else -> {
                    // CENTER_CROP with user-adjustable pan (0..100% X/Y)
                    iv.scaleType = ImageView.ScaleType.MATRIX
                    val scale = maxOf(vw / bw, vh / bh)
                    val scaledW = bw * scale
                    val scaledH = bh * scale
                    val dx = (vw - scaledW) * (prefs.wallpaperPosX / 100f)
                    val dy = (vh - scaledH) * (prefs.wallpaperPosY / 100f)
                    iv.imageMatrix = Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(dx, dy)
                    }
                }
            }
        }
    }

    private fun setWallpaperAdjustMode(active: Boolean) {
        isAdjustingWallpaper = active
        binding.settingsPanel.visibility = if (active) View.GONE else View.VISIBLE
        binding.sidebarContainer.visibility = if (active) View.GONE else View.VISIBLE
        binding.tvGrabHint.text = if (active) {
            "Dùng D-pad ⬆⬇⬅➡ để kéo chỉnh ảnh nền • Bấm OK hoặc Back để lưu"
        } else {
            getString(R.string.grab_hint)
        }
        binding.tvGrabHint.visibility = if (active) View.VISIBLE else View.GONE
        if (!active && currentHomeTab == HomeTab.SETTINGS) {
            renderSettingDetail(SettingCategory.WALLPAPER)
            binding.btnSettingOption2.requestFocus()
        }
    }

    private fun showWallpaperDialog() {
        val options = if (wallpaperHelper.hasCustomWallpaper()) {
            arrayOf("Chọn ảnh nền tùy chỉnh từ máy / USB", "Xóa ảnh nền (dùng nền mặc định)")
        } else {
            arrayOf("Chọn ảnh nền tùy chỉnh từ máy / USB")
        }
        AlertDialog.Builder(this)
            .setTitle("Ảnh nền trang chủ")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        try {
                            wallpaperPickerLauncher.launch(arrayOf("image/*"))
                        } catch (_: Exception) {
                            toast("TV không có trình chọn tệp ảnh mặc định")
                        }
                    }
                    1 -> {
                        wallpaperHelper.clearWallpaper()
                        loadCustomWallpaper()
                        toast("Đã khôi phục nền mặc định")
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    private fun switchHomeTab(tab: HomeTab) {
        currentHomeTab = tab
        hideAllSuggestions()
        binding.navHome.isSelected = tab == HomeTab.HOME
        binding.navHistory.isSelected = tab == HomeTab.HISTORY
        binding.navDownloads.isSelected = tab == HomeTab.DOWNLOADS
        binding.navSettings.isSelected = tab == HomeTab.SETTINGS

        binding.homeMainContent.visibility = if (tab == HomeTab.HOME) View.VISIBLE else View.GONE
        binding.historyPanel.visibility = if (tab == HomeTab.HISTORY) View.VISIBLE else View.GONE
        binding.downloadsPanel.visibility = if (tab == HomeTab.DOWNLOADS) View.VISIBLE else View.GONE
        binding.settingsPanel.visibility = if (tab == HomeTab.SETTINGS) View.VISIBLE else View.GONE

        when (tab) {
            HomeTab.HOME -> {
                bookmarkAdapter.updateData(prefs.getBookmarks())
                binding.etHomeSearch.requestFocus()
            }
            HomeTab.HISTORY -> refreshHistoryList()
            HomeTab.DOWNLOADS -> refreshDownloadsList()
            HomeTab.SETTINGS -> {
                renderSettingDetail(currentSettingCategory)
                binding.settingItemAdblock.requestFocus()
            }
        }
    }

    private fun setupSettingsPanel() {
        val map = listOf(
            binding.settingItemAdblock to SettingCategory.ADBLOCK,
            binding.settingItemSearch to SettingCategory.SEARCH,
            binding.settingItemCursor to SettingCategory.CURSOR,
            binding.settingItemWallpaper to SettingCategory.WALLPAPER,
            binding.settingItemDarkWeb to SettingCategory.DARK_WEB,
            binding.settingItemClearData to SettingCategory.CLEAR_DATA
        )
        for ((view, cat) in map) {
            view.setOnClickListener { renderSettingDetail(cat) }
            view.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) renderSettingDetail(cat)
            }
        }
    }

    private fun renderSettingDetail(category: SettingCategory) {
        currentSettingCategory = category
        binding.settingItemAdblock.isSelected = category == SettingCategory.ADBLOCK
        binding.settingItemSearch.isSelected = category == SettingCategory.SEARCH
        binding.settingItemCursor.isSelected = category == SettingCategory.CURSOR
        binding.settingItemWallpaper.isSelected = category == SettingCategory.WALLPAPER
        binding.settingItemDarkWeb.isSelected = category == SettingCategory.DARK_WEB
        binding.settingItemClearData.isSelected = category == SettingCategory.CLEAR_DATA

        val b1 = binding.btnSettingOption1
        val b2 = binding.btnSettingOption2
        val b3 = binding.btnSettingOption3
        val b4 = binding.btnSettingOption4
        b2.visibility = View.VISIBLE
        b3.visibility = View.GONE
        b4.visibility = View.GONE

        when (category) {
            SettingCategory.ADBLOCK -> {
                binding.tvSettingDetailTitle.text = "Chặn quảng cáo"
                binding.tvSettingDetailSubtitle.text = "Bộ lọc bên thứ 3 Peter Lowe + ABPVN (${adBlocker.hostCount} tên miền)"
                b1.text = if (!prefs.adBlockEnabled) "● Tắt" else "○ Tắt"
                b2.text = if (prefs.adBlockEnabled) "● Bật" else "○ Bật"
                b3.visibility = View.VISIBLE
                b3.text = "Cập nhật danh sách chặn"
                b1.setOnClickListener {
                    prefs.adBlockEnabled = false
                    renderSettingDetail(category)
                }
                b2.setOnClickListener {
                    prefs.adBlockEnabled = true
                    renderSettingDetail(category)
                }
                b3.setOnClickListener {
                    toast("Đang cập nhật bộ lọc AdBlock...")
                    adBlocker.refreshThirdPartyListsIfNeeded(force = true) { count ->
                        runOnUiThread {
                            toast("Đã cập nhật ($count tên miền)")
                            if (currentSettingCategory == SettingCategory.ADBLOCK) {
                                renderSettingDetail(SettingCategory.ADBLOCK)
                            }
                        }
                    }
                }
            }
            SettingCategory.SEARCH -> {
                binding.tvSettingDetailTitle.text = "Công cụ tìm kiếm"
                binding.tvSettingDetailSubtitle.text = "Chọn công cụ mặc định cho thanh tìm kiếm"
                val cur = prefs.searchEngine
                b1.text = if (cur == SearchEngine.GOOGLE) "● Google" else "○ Google"
                b2.text = if (cur == SearchEngine.DUCKDUCKGO) "● DuckDuckGo" else "○ DuckDuckGo"
                b3.visibility = View.VISIBLE
                b3.text = if (cur == SearchEngine.BING) "● Bing" else "○ Bing"
                b1.setOnClickListener { prefs.searchEngine = SearchEngine.GOOGLE; renderSettingDetail(category) }
                b2.setOnClickListener { prefs.searchEngine = SearchEngine.DUCKDUCKGO; renderSettingDetail(category) }
                b3.setOnClickListener { prefs.searchEngine = SearchEngine.BING; renderSettingDetail(category) }
            }
            SettingCategory.CURSOR -> {
                val cursorSpd = String.format(Locale.US, "%.2fx", prefs.cursorSpeedMultiplier)
                val grabSpd = String.format(Locale.US, "%.2fx", prefs.grabSpeedMultiplier)
                val grabStatus = if (prefs.grabModeEnabled) "Đang bật" else "Đang tắt"
                binding.tvSettingDetailTitle.text = "Con trỏ chuột & Kéo trang"
                binding.tvSettingDetailSubtitle.text =
                    "Tốc độ chuột: $cursorSpd • Tốc độ kéo: $grabSpd • Chế độ kéo: $grabStatus"
                b1.text = "Tốc độ chuột: $cursorSpd"
                b2.text = "Tốc độ kéo: $grabSpd"
                b3.visibility = View.VISIBLE
                b3.text = if (prefs.grabModeEnabled) "● Chế độ giữ OK kéo: Bật" else "○ Chế độ giữ OK kéo: Tắt"
                val speedSteps = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
                b1.setOnClickListener {
                    val curIdx = speedSteps.indexOfFirst { kotlin.math.abs(it - prefs.cursorSpeedMultiplier) < 0.05f }
                    val next = speedSteps[(curIdx + 1) % speedSteps.size]
                    prefs.cursorSpeedMultiplier = next
                    binding.cursorLayout.speedMultiplier = next
                    renderSettingDetail(category)
                }
                b2.setOnClickListener {
                    val curIdx = speedSteps.indexOfFirst { kotlin.math.abs(it - prefs.grabSpeedMultiplier) < 0.05f }
                    val next = speedSteps[(curIdx + 1) % speedSteps.size]
                    prefs.grabSpeedMultiplier = next
                    binding.cursorLayout.grabSpeedMultiplier = next
                    renderSettingDetail(category)
                }
                b3.setOnClickListener {
                    prefs.grabModeEnabled = !prefs.grabModeEnabled
                    binding.cursorLayout.grabFeatureEnabled = prefs.grabModeEnabled
                    renderSettingDetail(category)
                }
            }
            SettingCategory.WALLPAPER -> {
                val hasWp = wallpaperHelper.hasCustomWallpaper()
                binding.tvSettingDetailTitle.text = "Ảnh nền trang chủ"
                binding.tvSettingDetailSubtitle.text =
                    if (hasWp) {
                        "Vị trí: X ${prefs.wallpaperPosX.toInt()}% • Y ${prefs.wallpaperPosY.toInt()}% • Độ sáng: ${prefs.wallpaperBrightness}%"
                    } else {
                        "Đang dùng nền mặc định của trình duyệt"
                    }
                b1.text = "Chọn ảnh từ máy / USB"
                b2.text = "Kéo chỉnh vị trí (⬆⬇⬅➡)"
                b2.visibility = if (hasWp) View.VISIBLE else View.GONE
                b3.visibility = if (hasWp) View.VISIBLE else View.GONE
                b3.text = "Độ sáng nền: ${prefs.wallpaperBrightness}%"
                b4.visibility = if (hasWp) View.VISIBLE else View.GONE
                b4.text = "Dùng nền mặc định"
                val brightnessSteps = intArrayOf(25, 40, 55, 70, 85, 100)
                b1.setOnClickListener {
                    try {
                        wallpaperPickerLauncher.launch(arrayOf("image/*"))
                    } catch (_: Exception) {
                        toast("TV không có trình chọn tệp ảnh mặc định")
                    }
                }
                b2.setOnClickListener {
                    prefs.wallpaperScaleMode = 0
                    applyWallpaperTransform()
                    setWallpaperAdjustMode(true)
                }
                b3.setOnClickListener {
                    val curIdx = brightnessSteps.indexOfFirst { kotlin.math.abs(it - prefs.wallpaperBrightness) <= 7 }
                    val next = brightnessSteps[(curIdx + 1) % brightnessSteps.size]
                    prefs.wallpaperBrightness = next
                    binding.homeWallpaperScrim.alpha = (100 - next) / 100f
                    renderSettingDetail(category)
                }
                b4.setOnClickListener {
                    wallpaperHelper.clearWallpaper()
                    prefs.wallpaperPosX = 50f
                    prefs.wallpaperPosY = 50f
                    prefs.wallpaperBrightness = 55
                    loadCustomWallpaper()
                    renderSettingDetail(category)
                    toast("Đã khôi phục nền mặc định")
                }
            }
            SettingCategory.DARK_WEB -> {
                binding.tvSettingDetailTitle.text = "Duyệt web chế độ tối"
                binding.tvSettingDetailSubtitle.text = "Hiển thị giao diện trang web trên nền màu tối"
                b1.text = if (!prefs.darkWebMode) "● Tắt" else "○ Tắt"
                b2.text = if (prefs.darkWebMode) "● Bật" else "○ Bật"
                b1.setOnClickListener {
                    prefs.darkWebMode = false
                    webView?.let { controller.applyDarkWebMode(it, false) }
                    renderSettingDetail(category)
                }
                b2.setOnClickListener {
                    prefs.darkWebMode = true
                    webView?.let { controller.applyDarkWebMode(it, true) }
                    renderSettingDetail(category)
                }
            }
            SettingCategory.CLEAR_DATA -> {
                binding.tvSettingDetailTitle.text = "Xóa dữ liệu duyệt web"
                binding.tvSettingDetailSubtitle.text = "Xóa cache, cookie và lịch sử để giải phóng RAM cho TV"
                b1.text = "Xóa cache & cookie"
                b2.text = "Xóa toàn bộ + Lịch sử"
                b1.setOnClickListener {
                    controller.clearBrowsingData(webView)
                    toast("Đã xóa cache & cookie")
                }
                b2.setOnClickListener {
                    controller.clearBrowsingData(webView)
                    prefs.clearHistory()
                    toast("Đã xóa toàn bộ dữ liệu & lịch sử")
                }
            }
        }
    }

    private fun updateBookmarksSectionVisibility() {
        // Quick Access section stays visible with the "+ Thêm trang web" tile (Coji TV style)
        binding.bookmarksSection.visibility = View.VISIBLE
    }

    private fun refreshHistoryList() {
        val items = prefs.getHistory()
        historyAdapter.updateData(items)
        binding.tvHistoryEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmDeleteHistoryItem(item: HistoryItem) {
        AlertDialog.Builder(this)
            .setTitle("Xóa khỏi lịch sử?")
            .setMessage(item.title)
            .setPositiveButton("Xóa") { _, _ ->
                prefs.removeHistoryItem(item.url)
                refreshHistoryList()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun confirmClearAllHistory() {
        AlertDialog.Builder(this)
            .setTitle("Xóa toàn bộ lịch sử?")
            .setMessage("Xóa tất cả trang đã truy cập?")
            .setPositiveButton("Xóa tất cả") { _, _ ->
                prefs.clearHistory()
                refreshHistoryList()
                toast("Đã xóa toàn bộ lịch sử")
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun refreshDownloadsList() {
        val files = downloadHelper.getDownloadedFiles()
        downloadAdapter.updateData(files)
        binding.tvDownloadsEmpty.visibility = if (files.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun openDownloadedFile(file: DownloadedFile) {
        val lower = file.name.lowercase(Locale.US)
        if (lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".m3u8")) {
            startActivity(
                Intent(this, VideoPlayerActivity::class.java).putExtra(
                    VideoPlayerActivity.EXTRA_VIDEO_URL,
                    Uri.fromFile(File(file.path)).toString()
                )
            )
            return
        }
        toast("Đã lưu tại: ${file.path}")
    }

    private fun confirmDeleteDownload(file: DownloadedFile) {
        AlertDialog.Builder(this)
            .setTitle("Xóa tệp đã tải?")
            .setMessage("Xóa \"${file.name}\"?")
            .setPositiveButton("Xóa") { _, _ ->
                downloadHelper.deleteFile(file.path)
                refreshDownloadsList()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun ensureWebView(): WebView {
        webView?.let { return it }
        val wv = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        controller.configure(wv)
        binding.webViewContainer.removeAllViews()
        binding.webViewContainer.addView(wv)
        binding.cursorLayout.targetWebView = wv
        webView = wv
        return wv
    }

    private fun destroyWebView() {
        binding.cursorLayout.targetWebView = null
        binding.cursorLayout.fullscreenTargetView = null
        webView?.let { wv ->
            wv.stopLoading()
            if (prefs.incognitoMode) {
                controller.clearBrowsingData(wv)
            }
            binding.webViewContainer.removeView(wv)
            wv.removeAllViews()
            wv.destroy()
        }
        webView = null
    }

    private fun recreateWebView(reloadUrl: String?) {
        destroyWebView()
        if (!reloadUrl.isNullOrBlank()) {
            ensureWebView().loadUrl(reloadUrl)
        }
    }

    private fun openUrl(rawInput: String) {
        val url = controller.normalizeInputToUrl(rawInput)
        hideAllSuggestions()
        isBrowsing = true
        binding.homeOverlay.visibility = View.GONE
        binding.cursorLayout.visibility = View.VISIBLE
        setFloatingMenuVisible(false)
        setTextSilently(binding.etUrlBar, url)
        ensureWebView().loadUrl(url)
    }

    private fun showHomeScreen(tab: HomeTab) {
        isBrowsing = false
        setFloatingMenuVisible(false)
        binding.cursorLayout.cursorEnabled = false
        binding.cursorLayout.visibility = View.GONE
        binding.homeOverlay.visibility = View.VISIBLE
        destroyWebView()
        setTextSilently(binding.etHomeSearch, "")
        switchHomeTab(tab)
    }

    private fun setFloatingMenuVisible(visible: Boolean) {
        isFloatingMenuVisible = visible
        hideAllSuggestions()
        binding.floatingMenuBackdrop.visibility = if (visible) View.VISIBLE else View.GONE
        binding.cursorLayout.cursorEnabled = isBrowsing && !visible
        if (visible) {
            if (prefs.incognitoMode) {
                // Solid pure-black backdrop + hidden URL to completely conceal page content in Incognito
                binding.floatingMenuBackdrop.setBackgroundColor(Color.BLACK)
                binding.ivFloatingBrand.setImageResource(R.drawable.ic_incognito)
                binding.tvFloatingHeader.text = "Chế độ ẩn danh"
                setTextSilently(binding.etUrlBar, "")
            } else {
                binding.floatingMenuBackdrop.setBackgroundColor(0xAA000000.toInt())
                binding.ivFloatingBrand.setImageResource(R.drawable.ic_launcher_tv)
                val pageTitle = controller.currentTitle.ifBlank {
                    controller.currentUrl?.removePrefix("https://")?.removePrefix("http://")
                        ?: getString(R.string.app_name)
                }
                binding.tvFloatingHeader.text = pageTitle
                setTextSilently(binding.etUrlBar, controller.currentUrl.orEmpty())
            }
            updateToggleVisuals()
            binding.btnBack.requestFocus()
        }
    }

    private fun setTextSilently(editText: EditText, text: String) {
        suppressSuggest = true
        editText.setText(text)
        suppressSuggest = false
    }

    private fun updateToggleVisuals() {
        binding.ivCheckAdblock.setImageResource(
            if (prefs.adBlockEnabled) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.ivCheckPopup.setImageResource(
            if (prefs.blockPopupsEnabled) R.drawable.ic_check_on else R.drawable.ic_check_off
        )
        binding.btnUserAgent.alpha = if (prefs.desktopMode) 1.0f else 0.55f
        binding.btnBookmark.alpha = if (prefs.isBookmarked(controller.currentUrl)) 1.0f else 0.55f
        binding.tvIncognitoState.text = if (prefs.incognitoMode) "Ẩn danh: Bật" else "Ẩn danh: Tắt"
        binding.btnBack.alpha = if (webView?.canGoBack() == true) 1.0f else 0.45f
        binding.btnForward.alpha = if (webView?.canGoForward() == true) 1.0f else 0.45f
    }

    private fun startVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói nội dung cần tìm kiếm...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            toast("TV không hỗ trợ tìm kiếm giọng nói")
        }
    }

    private fun showAddBookmarkDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val etTitle = EditText(this).apply { hint = "Tên trang (VD: Thể thao)" }
        val etUrl = EditText(this).apply { hint = "Địa chỉ (VD: vnexpress.net)" }
        layout.addView(etTitle)
        layout.addView(etUrl)

        AlertDialog.Builder(this)
            .setTitle("Thêm trang gợi ý")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                val title = etTitle.text.toString().trim()
                val rawUrl = etUrl.text.toString().trim()
                if (rawUrl.isNotEmpty()) {
                    val normalized = controller.normalizeInputToUrl(rawUrl)
                    prefs.addBookmark(Bookmark(title.ifEmpty { rawUrl }, normalized))
                    bookmarkAdapter.updateData(prefs.getBookmarks())
                    updateBookmarksSectionVisibility()
                }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun confirmRemoveBookmark(bookmark: Bookmark) {
        AlertDialog.Builder(this)
            .setTitle("Xóa dấu trang?")
            .setMessage("Xóa \"${bookmark.title}\" khỏi màn hình chính?")
            .setPositiveButton("Xóa") { _, _ ->
                prefs.removeBookmark(bookmark.url)
                bookmarkAdapter.updateData(prefs.getBookmarks())
                updateBookmarksSectionVisibility()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showSettingsDialog() {
        val engines = SearchEngine.entries
        val items = arrayOf(
            "Ảnh nền trang chủ: ${if (wallpaperHelper.hasCustomWallpaper()) "Ảnh tùy chỉnh" else "Mặc định"}",
            "Công cụ tìm kiếm: ${prefs.searchEngine.label}",
            "Tốc độ con trỏ: ${String.format(Locale.US, "%.1fx", prefs.cursorSpeedMultiplier)}",
            "Cập nhật bộ lọc AdBlock bên thứ 3 (${adBlocker.hostCount} tên miền)",
            "Xóa toàn bộ cache, cookie & lịch sử"
        )
        AlertDialog.Builder(this)
            .setTitle("Cài đặt LiteTV Browser")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> showWallpaperDialog()
                    1 -> {
                        val nextIdx = (engines.indexOf(prefs.searchEngine) + 1) % engines.size
                        prefs.searchEngine = engines[nextIdx]
                        toast("Đã chuyển tìm kiếm sang ${prefs.searchEngine.label}")
                    }
                    2 -> {
                        val nextSpeed = when {
                            prefs.cursorSpeedMultiplier < 0.9f -> 1.0f
                            prefs.cursorSpeedMultiplier < 1.3f -> 1.4f
                            prefs.cursorSpeedMultiplier < 1.7f -> 1.8f
                            else -> 0.7f
                        }
                        prefs.cursorSpeedMultiplier = nextSpeed
                        binding.cursorLayout.speedMultiplier = nextSpeed
                        toast("Tốc độ con trỏ: ${String.format(Locale.US, "%.1fx", nextSpeed)}")
                    }
                    3 -> {
                        toast("Đang cập nhật danh sách chặn quảng cáo...")
                        adBlocker.refreshThirdPartyListsIfNeeded(force = true) { count ->
                            runOnUiThread { toast("Đã cập nhật AdBlock ($count tên miền)") }
                        }
                    }
                    4 -> {
                        controller.clearBrowsingData(webView)
                        prefs.clearHistory()
                        toast("Đã dọn dẹp cache, cookie & lịch sử")
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    // --- Remote Key Dispatch ---

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 0. Fullscreen live wallpaper pan adjustment with D-pad
        if (isAdjustingWallpaper) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        prefs.wallpaperPosY = (prefs.wallpaperPosY - 5f).coerceIn(0f, 100f)
                        applyWallpaperTransform()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        prefs.wallpaperPosY = (prefs.wallpaperPosY + 5f).coerceIn(0f, 100f)
                        applyWallpaperTransform()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        prefs.wallpaperPosX = (prefs.wallpaperPosX - 5f).coerceIn(0f, 100f)
                        applyWallpaperTransform()
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        prefs.wallpaperPosX = (prefs.wallpaperPosX + 5f).coerceIn(0f, 100f)
                        applyWallpaperTransform()
                        return true
                    }
                }
            } else if (event.action == KeyEvent.ACTION_UP) {
                if (event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.keyCode == KeyEvent.KEYCODE_ENTER ||
                    event.keyCode == KeyEvent.KEYCODE_BACK
                ) {
                    setWallpaperAdjustMode(false)
                    toast("Đã lưu vị trí ảnh nền")
                    return true
                }
            }
            return true
        }

        // 1. Fullscreen HTML5 video: keep Coji cursor active so user can move & click controls!
        if (fullscreenView != null) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP) {
                    if (binding.cursorLayout.isInGrabMode()) {
                        binding.cursorLayout.exitGrabMode()
                    } else {
                        onHideFullscreenVideo()
                    }
                }
                return true
            }
            if (binding.cursorLayout.handleKeyEvent(event)) {
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 2. Menu button toggles floating menu while browsing
        if (event.keyCode == KeyEvent.KEYCODE_MENU && isBrowsing) {
            if (event.action == KeyEvent.ACTION_UP) {
                setFloatingMenuVisible(!isFloatingMenuVisible)
            }
            return true
        }

        // 3. Cursor & Hold-OK Grab-to-Scroll while browsing without floating menu
        if (isBrowsing && !isFloatingMenuVisible) {
            if (binding.cursorLayout.handleKeyEvent(event)) {
                return true
            }
        }

        // 4. Back key handling
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) {
                handleBackNavigation()
            }
            return true
        }

        return super.dispatchKeyEvent(event)
    }

    private fun handleBackNavigation() {
        when {
            fullscreenView != null -> onHideFullscreenVideo()
            binding.cursorLayout.isInGrabMode() -> binding.cursorLayout.exitGrabMode()
            binding.rvHomeSuggestions.visibility == View.VISIBLE ||
                binding.rvFloatingSuggestions.visibility == View.VISIBLE -> hideAllSuggestions()
            isBrowsing && !isFloatingMenuVisible -> setFloatingMenuVisible(true)
            isBrowsing && isFloatingMenuVisible -> setFloatingMenuVisible(false)
            !isBrowsing && currentHomeTab != HomeTab.HOME -> switchHomeTab(HomeTab.HOME)
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    finish()
                } else {
                    lastBackPressMs = now
                    toast("Bấm Back lần nữa để thoát")
                }
            }
        }
    }

    // --- BrowserController.Listener ---

    override fun onPageStarted(url: String) {
        runOnUiThread {
            binding.progressBar.visibility = View.VISIBLE
            setTextSilently(binding.etUrlBar, url)
            updateToggleVisuals()
        }
    }

    override fun onPageFinished(url: String, title: String) {
        if (!prefs.incognitoMode && url.startsWith("http")) {
            prefs.lastVisitedUrl = url
        }
        prefs.addHistory(title, url)
        runOnUiThread {
            binding.progressBar.visibility = View.GONE
            setTextSilently(binding.etUrlBar, url)
            updateToggleVisuals()
        }
    }

    override fun onProgressChanged(progress: Int) {
        runOnUiThread {
            binding.progressBar.progress = progress
            binding.progressBar.visibility = if (progress in 1..99) View.VISIBLE else View.GONE
        }
    }

    override fun onDownloadRequested(
        url: String,
        userAgent: String,
        contentDisposition: String?,
        mimeType: String?
    ) {
        val fileName = downloadHelper.enqueueDownload(url, userAgent, contentDisposition, mimeType)
        runOnUiThread {
            if (fileName != null) {
                toast("Đang tải xuống: $fileName")
            } else {
                toast("Không thể tải tệp này")
            }
        }
    }

    override fun onShowFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback) {
        runOnUiThread {
            if (fullscreenView != null) {
                callback.onCustomViewHidden()
                return@runOnUiThread
            }
            fullscreenView = view
            fullscreenCallback = callback
            binding.floatingMenuBackdrop.visibility = View.GONE
            isFloatingMenuVisible = false
            binding.fullscreenContainer.removeAllViews()
            binding.fullscreenContainer.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            binding.fullscreenContainer.visibility = View.VISIBLE
            // Keep Coji cursor enabled and pointing at fullscreen video view!
            binding.cursorLayout.fullscreenTargetView = view
            binding.cursorLayout.cursorEnabled = true
        }
    }

    override fun onHideFullscreenVideo() {
        runOnUiThread {
            fullscreenView?.let { binding.fullscreenContainer.removeView(it) }
            fullscreenView = null
            fullscreenCallback?.onCustomViewHidden()
            fullscreenCallback = null
            binding.fullscreenContainer.visibility = View.GONE
            binding.cursorLayout.fullscreenTargetView = null
            binding.cursorLayout.cursorEnabled = isBrowsing && !isFloatingMenuVisible
        }
    }

    override fun onRenderProcessCrashed(lastUrl: String?) {
        runOnUiThread {
            toast("Đang tối ưu lại bộ nhớ trang...")
            recreateWebView(lastUrl)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            webView?.clearCache(false)
        }
    }

    override fun onDestroy() {
        hideAllSuggestions()
        destroyWebView()
        wallpaperBitmap?.recycle()
        wallpaperBitmap = null
        super.onDestroy()
    }

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, binding.root).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}
