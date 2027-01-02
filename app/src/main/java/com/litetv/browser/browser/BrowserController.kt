package com.litetv.browser.browser

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.litetv.browser.data.PrefsManager
import java.util.Locale

class BrowserController(
    private val prefs: PrefsManager,
    private val adBlocker: AdBlocker,
    private val listener: Listener
) {

    interface Listener {
        fun onPageStarted(url: String)
        fun onPageFinished(url: String, title: String)
        fun onProgressChanged(progress: Int)
        fun onDownloadRequested(url: String, userAgent: String, contentDisposition: String?, mimeType: String?)
        fun onShowFullscreenVideo(view: View, callback: WebChromeClient.CustomViewCallback)
        fun onHideFullscreenVideo()
        fun onRenderProcessCrashed(lastUrl: String?)
    }

    var currentUrl: String? = null
        private set
    var currentTitle: String = ""
        private set

    @SuppressLint("SetJavaScriptEnabled")
    fun configure(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = false
            displayZoomControls = false
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = !prefs.blockPopupsEnabled
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            cacheMode = if (prefs.incognitoMode) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
            userAgentString = resolveUserAgent(prefs.desktopMode)
        }
        applyDarkWebMode(webView, prefs.darkWebMode)

        CookieManager.getInstance().apply {
            setAcceptCookie(!prefs.incognitoMode)
            setAcceptThirdPartyCookies(webView, !prefs.incognitoMode)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        }

        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            listener.onDownloadRequested(url, userAgent, contentDisposition, mimeType)
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url?.toString() ?: return false
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    return true
                }
                if (prefs.adBlockEnabled && adBlocker.isAd(url)) {
                    prefs.incrementBlockedAds()
                    return true
                }
                if (prefs.blockPopupsEnabled && !request.hasGesture() && request.isRedirect && isCrossOrigin(currentUrl, url)) {
                    return true
                }
                return false
            }

            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? {
                val url = request.url?.toString() ?: return null
                if (prefs.adBlockEnabled && !request.isForMainFrame && adBlocker.isAd(url)) {
                    prefs.incrementBlockedAds()
                    return adBlocker.createEmptyResponse()
                }
                return super.shouldInterceptRequest(view, request)
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                currentUrl = url
                listener.onPageStarted(url)
            }

            override fun onPageFinished(view: WebView, url: String) {
                currentUrl = url
                currentTitle = view.title.orEmpty()
                listener.onPageFinished(url, currentTitle)
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                listener.onRenderProcessCrashed(currentUrl)
                return true
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                listener.onProgressChanged(newProgress)
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view != null && callback != null) {
                    listener.onShowFullscreenVideo(view, callback)
                }
            }

            override fun onHideCustomView() {
                listener.onHideFullscreenVideo()
            }
        }
    }

    fun applyUserAgent(webView: WebView, desktop: Boolean) {
        webView.settings.userAgentString = resolveUserAgent(desktop)
    }

    fun applyPopupSetting(webView: WebView, blockPopups: Boolean) {
        webView.settings.javaScriptCanOpenWindowsAutomatically = !blockPopups
    }

    fun applyDarkWebMode(webView: WebView, enabled: Boolean) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, enabled)
        }
    }

    fun normalizeInputToUrl(rawInput: String): String {
        val text = rawInput.trim()
        if (text.isEmpty()) return "https://www.google.com"
        if (text.startsWith("http://") || text.startsWith("https://")) return text
        if (!text.contains(" ") && text.contains(".")) {
            return "https://$text"
        }
        return prefs.searchEngine.queryUrl + Uri.encode(text)
    }

    fun clearBrowsingData(webView: WebView?) {
        webView?.clearCache(true)
        webView?.clearHistory()
        webView?.clearFormData()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    private fun isCrossOrigin(fromUrl: String?, toUrl: String): Boolean {
        if (fromUrl.isNullOrBlank()) return false
        return try {
            val fromHost = Uri.parse(fromUrl).host ?: return false
            val toHost = Uri.parse(toUrl).host ?: return false
            !toHost.endsWith(fromHost) && !fromHost.endsWith(toHost)
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveUserAgent(desktop: Boolean): String =
        if (desktop) DESKTOP_UA else MOBILE_UA

    companion object {
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"
    }
}
