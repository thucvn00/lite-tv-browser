package com.litetv.browser

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import com.litetv.browser.browser.AdBlocker
import com.litetv.browser.browser.BrowserController
import com.litetv.browser.data.Bookmark
import com.litetv.browser.data.PrefsManager
import com.litetv.browser.data.SearchEngine
import com.litetv.browser.databinding.ActivityMainBinding
import com.litetv.browser.ui.BookmarkAdapter

class MainActivity : AppCompatActivity(), BrowserController.Listener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: PrefsManager
    private lateinit var adBlocker: AdBlocker
    private lateinit var controller: BrowserController
    private lateinit var bookmarkAdapter: BookmarkAdapter

    private var webView: WebView? = null
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    @Volatile
    private var detectedVideoUrl: String? = null
    private var isBrowsing = false
    private var isToolbarVisible = false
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        enterImmersiveMode()

        prefs = PrefsManager(this)
        adBlocker = AdBlocker(this)
        controller = BrowserController(prefs, adBlocker, this)

        setupHomeScreen()
        setupToolbar()
        setupCursorLayout()
        updateToggleVisuals()

        val initialUrl = intent?.dataString
        if (!initialUrl.isNullOrBlank()) {
            openUrl(initialUrl)
        } else {
            showHomeScreen()
        }
    }

    private fun setupHomeScreen() {
        bookmarkAdapter = BookmarkAdapter(
            items = prefs.getBookmarks(),
            onClick = { openUrl(it.url) },
            onLongClick = { confirmRemoveBookmark(it) }
        )
        binding.rvBookmarks.layoutManager = GridLayoutManager(this, 4)
        binding.rvBookmarks.adapter = bookmarkAdapter

        binding.etHomeSearch.setOnEditorActionListener { v, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                openUrl(v.text.toString())
                true
            } else {
                false
            }
        }

        binding.btnHomeVoice.setOnClickListener { startVoiceSearch() }
        binding.btnHomeAddBookmark.setOnClickListener { showAddBookmarkDialog() }
        binding.btnHomeSettings.setOnClickListener { showSettingsDialog() }
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener {
            if (webView?.canGoBack() == true) webView?.goBack() else showHomeScreen()
        }
        binding.btnForward.setOnClickListener {
            if (webView?.canGoForward() == true) webView?.goForward()
        }
        binding.btnReload.setOnClickListener {
            webView?.reload()
            setToolbarVisible(false)
        }
        binding.btnHome.setOnClickListener { showHomeScreen() }
        binding.btnVoice.setOnClickListener { startVoiceSearch() }

        binding.etUrlBar.setOnEditorActionListener { v, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_SEARCH ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                openUrl(v.text.toString())
                true
            } else {
                false
            }
        }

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
            setToolbarVisible(false)
        }

        binding.btnAdblock.setOnClickListener {
            prefs.adBlockEnabled = !prefs.adBlockEnabled
            updateToggleVisuals()
            toast(if (prefs.adBlockEnabled) "Đã bật Chặn quảng cáo" else "Đã tắt Chặn quảng cáo")
            webView?.reload()
        }

        binding.btnIncognito.setOnClickListener {
            prefs.incognitoMode = !prefs.incognitoMode
            if (prefs.incognitoMode) {
                controller.clearBrowsingData(webView)
                toast("Đã bật chế độ Ẩn danh")
            } else {
                toast("Đã tắt chế độ Ẩn danh")
            }
            recreateWebView(controller.currentUrl)
            updateToggleVisuals()
        }

        binding.btnPlayExternal.setOnClickListener {
            val videoUrl = detectedVideoUrl ?: return@setOnClickListener
            startActivity(
                Intent(this, VideoPlayerActivity::class.java).putExtra(
                    VideoPlayerActivity.EXTRA_VIDEO_URL,
                    videoUrl
                )
            )
        }

        binding.btnSettings.setOnClickListener { showSettingsDialog() }
    }

    private fun setupCursorLayout() {
        binding.cursorLayout.speedMultiplier = prefs.cursorSpeedMultiplier
        binding.cursorLayout.onGrabModeChanged = { grabbing ->
            binding.tvGrabHint.visibility = if (grabbing) View.VISIBLE else View.GONE
        }
        binding.cursorLayout.onTopEdgeReached = {
            if (isBrowsing && !isToolbarVisible && fullscreenView == null) {
                setToolbarVisible(true)
            }
        }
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
        detectedVideoUrl = null
        binding.btnPlayExternal.visibility = View.GONE
    }

    private fun recreateWebView(reloadUrl: String?) {
        destroyWebView()
        if (!reloadUrl.isNullOrBlank()) {
            ensureWebView().loadUrl(reloadUrl)
        }
    }

    private fun openUrl(rawInput: String) {
        val url = controller.normalizeInputToUrl(rawInput)
        detectedVideoUrl = null
        binding.btnPlayExternal.visibility = View.GONE
        isBrowsing = true
        binding.homeOverlay.visibility = View.GONE
        binding.cursorLayout.visibility = View.VISIBLE
        setToolbarVisible(false)
        binding.etUrlBar.setText(url)
        ensureWebView().loadUrl(url)
    }

    private fun showHomeScreen() {
        isBrowsing = false
        setToolbarVisible(false)
        binding.cursorLayout.cursorEnabled = false
        binding.cursorLayout.visibility = View.GONE
        binding.homeOverlay.visibility = View.VISIBLE
        // Free WebView RAM when returning to Home on 2GB RAM TV
        destroyWebView()
        bookmarkAdapter.updateData(prefs.getBookmarks())
        binding.etHomeSearch.setText("")
        binding.etHomeSearch.requestFocus()
    }

    private fun setToolbarVisible(visible: Boolean) {
        isToolbarVisible = visible
        binding.toolbarContainer.visibility = if (visible) View.VISIBLE else View.GONE
        binding.cursorLayout.cursorEnabled = isBrowsing && !visible && fullscreenView == null
        if (visible) {
            binding.etUrlBar.setText(controller.currentUrl.orEmpty())
            binding.btnBack.requestFocus()
        }
    }

    private fun updateToggleVisuals() {
        binding.btnAdblock.alpha = if (prefs.adBlockEnabled) 1.0f else 0.45f
        binding.btnIncognito.alpha = if (prefs.incognitoMode) 1.0f else 0.45f
        binding.btnUserAgent.text = if (prefs.desktopMode) "PC" else "MB"
        binding.btnBookmark.alpha = if (prefs.isBookmarked(controller.currentUrl)) 1.0f else 0.55f
        binding.tvIncognitoBadge.visibility = if (prefs.incognitoMode) View.VISIBLE else View.GONE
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
            .setTitle("Thêm trang nhanh")
            .setView(layout)
            .setPositiveButton("Lưu") { _, _ ->
                val title = etTitle.text.toString().trim()
                val rawUrl = etUrl.text.toString().trim()
                if (rawUrl.isNotEmpty()) {
                    val normalized = controller.normalizeInputToUrl(rawUrl)
                    prefs.addBookmark(Bookmark(title.ifEmpty { rawUrl }, normalized))
                    bookmarkAdapter.updateData(prefs.getBookmarks())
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
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun showSettingsDialog() {
        val engines = SearchEngine.entries
        val items = arrayOf(
            "Công cụ tìm kiếm: ${prefs.searchEngine.label}",
            "Tốc độ con trỏ: ${String.format("%.1fx", prefs.cursorSpeedMultiplier)}",
            "Xóa toàn bộ cache & cookie (giải phóng RAM)"
        )
        AlertDialog.Builder(this)
            .setTitle("Cài đặt LiteTV Browser")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val nextIdx = (engines.indexOf(prefs.searchEngine) + 1) % engines.size
                        prefs.searchEngine = engines[nextIdx]
                        toast("Đã chuyển tìm kiếm sang ${prefs.searchEngine.label}")
                    }
                    1 -> {
                        val nextSpeed = when {
                            prefs.cursorSpeedMultiplier < 0.9f -> 1.0f
                            prefs.cursorSpeedMultiplier < 1.3f -> 1.4f
                            prefs.cursorSpeedMultiplier < 1.7f -> 1.8f
                            else -> 0.7f
                        }
                        prefs.cursorSpeedMultiplier = nextSpeed
                        binding.cursorLayout.speedMultiplier = nextSpeed
                        toast("Tốc độ con trỏ: ${String.format("%.1fx", nextSpeed)}")
                    }
                    2 -> {
                        controller.clearBrowsingData(webView)
                        toast("Đã dọn dẹp cache & cookie")
                    }
                }
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    // --- Remote Key Dispatch ---

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // 1. Fullscreen HTML5 video
        if (fullscreenView != null) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                onHideFullscreenVideo()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        // 2. Menu button toggles toolbar while browsing
        if (event.keyCode == KeyEvent.KEYCODE_MENU && isBrowsing) {
            if (event.action == KeyEvent.ACTION_UP) {
                setToolbarVisible(!isToolbarVisible)
            }
            return true
        }

        // 3. Cursor & Hold-OK Grab-to-Scroll when browsing without toolbar
        if (isBrowsing && !isToolbarVisible) {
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
            isBrowsing && isToolbarVisible -> setToolbarVisible(false)
            isBrowsing && webView?.canGoBack() == true -> webView?.goBack()
            isBrowsing -> showHomeScreen()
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
            binding.etUrlBar.setText(url)
            updateToggleVisuals()
        }
    }

    override fun onPageFinished(url: String, title: String) {
        runOnUiThread {
            binding.progressBar.visibility = View.GONE
            binding.etUrlBar.setText(url)
            updateToggleVisuals()
        }
    }

    override fun onProgressChanged(progress: Int) {
        runOnUiThread {
            binding.progressBar.progress = progress
            binding.progressBar.visibility = if (progress in 1..99) View.VISIBLE else View.GONE
        }
    }

    override fun onVideoStreamDetected(videoUrl: String) {
        detectedVideoUrl = videoUrl
        runOnUiThread {
            binding.btnPlayExternal.visibility = View.VISIBLE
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
            binding.cursorLayout.cursorEnabled = false
            binding.toolbarContainer.visibility = View.GONE
            binding.fullscreenContainer.addView(
                view,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            binding.fullscreenContainer.visibility = View.VISIBLE
        }
    }

    override fun onHideFullscreenVideo() {
        runOnUiThread {
            fullscreenView?.let { binding.fullscreenContainer.removeView(it) }
            fullscreenView = null
            fullscreenCallback?.onCustomViewHidden()
            fullscreenCallback = null
            binding.fullscreenContainer.visibility = View.GONE
            binding.cursorLayout.cursorEnabled = isBrowsing && !isToolbarVisible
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
        destroyWebView()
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
