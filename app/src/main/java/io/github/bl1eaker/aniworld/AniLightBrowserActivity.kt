package io.github.bl1eaker.aniworld

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.bl1eaker.aniworld.ui.AniLightBrowserScreen
import io.github.bl1eaker.aniworld.ui.AniharbourTheme

/** A website visit has no result callback. The downloader never receives browser data. */
class AniLightBrowserActivity : ComponentActivity() {
    private var browser by mutableStateOf<WebView?>(null)
    private var notice by mutableStateOf("")
    private var loading by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = intent.getStringExtra(Intent.EXTRA_TEXT)
        val title = intent.getStringExtra(Intent.EXTRA_TITLE)
        if (title.isNullOrBlank() || page == null || (page != ANILIGHT_HOME && !isAniLightRelease(page))) {
            finish()
            return
        }
        enableEdgeToEdge()
        try {
            val view = WebView(this)
            browser = view
            configure(view)
            view.loadUrl(page)
        } catch (_: RuntimeException) {
            releaseBrowser()
            notice = "Android System WebView is unavailable. Check that it’s installed and enabled."
        }
        setContent {
            AniharbourTheme {
                AniLightBrowserScreen(title, browser, notice, loading, close = ::finish)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled") // The site requires scripts. Expose no native bridge.
    private fun configure(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowContentAccess = false
            allowFileAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            // With no onCreateWindow handler, new windows are discarded.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
        }
        view.setDownloadListener { _, _, _, _, _ ->
            notice = "Website downloads are disabled. Use the episode picker in Aniharbour."
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage) = true
            override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        }
        view.webViewClient = object : WebViewClient() {
            // WebView skips shouldOverrideUrlLoading for form POSTs. Check these before dispatch too.
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                if (!request.isForMainFrame || isAniLightNavigation(request.url.toString())) return null
                return WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", emptyMap(),
                    "Only links on anilight.live can open here.".byteInputStream())
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (!request.isForMainFrame) return request.url.scheme != "https"
                if (isAniLightNavigation(request.url.toString())) return false
                notice = "Only links on anilight.live can open here."
                return true
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!isAniLightNavigation(url)) {
                    view.stopLoading()
                    notice = "Blocked a redirect outside AniLight."
                    loading = false
                    return
                }
                loading = true
                notice = ""
            }

            override fun onPageFinished(view: WebView, url: String) {
                loading = false
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    notice = "Couldn’t load AniLight. Reload the page or close the browser."
                    loading = false
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                releaseBrowser()
                notice = "The browser stopped. Close it and open AniLight again."
                return true
            }
        }
    }

    override fun onPause() {
        browser?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        browser?.onResume()
    }

    override fun onDestroy() {
        releaseBrowser()
        super.onDestroy()
    }

    private fun releaseBrowser() {
        val view = browser ?: return
        browser = null
        loading = false
        (view.parent as? ViewGroup)?.removeView(view)
        view.destroy()
    }
}
