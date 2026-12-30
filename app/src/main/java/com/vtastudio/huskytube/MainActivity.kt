package com.vtastudio.huskytube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference

/**
 * Husky Tube v1.1 — VTA Studio (Võ Thái Anh)
 * Xem YouTube không quảng cáo, tắt màn hình vẫn nghe.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private val main = Handler(Looper.getMainLooper())
    private lateinit var injectJs: String
    private lateinit var chrome: WebChromeClient

    companion object {
        const val HOME = "https://m.youtube.com/"
        private var current: WeakReference<MainActivity>? = null

        /** Gọi từ thông báo / màn hình khoá. */
        fun runJs(js: String) {
            val a = current?.get() ?: return
            a.main.post { a.web.evaluateJavascript(js, null) }
        }

        // Tên miền / đường dẫn quảng cáo + theo dõi bị chặn thẳng.
        private val BLOCK_HOSTS = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "google-analytics.com", "imasdk.googleapis.com", "adservice.google.com",
            "googletagservices.com", "googletagmanager.com"
        )
        private val BLOCK_PATHS = listOf(
            "/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_",
            "/youtubei/v1/log_event"
        )
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        injectJs = assets.open("vta_inject.js").bufferedReader().use { it.readText() }

        root = FrameLayout(this)
        web = BgWebView(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Bridge(), "VTA")

        // Chèn script trước khi trang chạy (quan trọng để xoá quảng cáo kịp lúc).
        val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (docStart) {
            WebViewCompat.addDocumentStartJavaScript(web, injectJs, setOf("https://*.youtube.com", "https://youtube.com"))
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val u = req.url
                val host = u.host ?: return null
                val path = u.path ?: ""
                val blocked = BLOCK_HOSTS.any { host == it || host.endsWith(".$it") } ||
                    (host.contains("youtube.com") && BLOCK_PATHS.any { path.startsWith(it) || path.contains(it) })
                return if (blocked) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val host = req.url.host ?: return false
                if (host.contains("youtube.com") || host.contains("google.com") || host.contains("youtu.be") || host.contains("gstatic.com")) return false
                // Link ngoài → mở bằng trình duyệt khác.
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (_: Exception) {}
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!docStart) view.evaluateJavascript(injectJs, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(injectJs, null) // an toàn: script tự bỏ qua nếu đã chạy
            }
        }

        chrome = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view; fullCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.GONE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideBars(true)
            }

            override fun onHideCustomView() {
                fullView?.let { root.removeView(it) }
                fullView = null
                fullCallback?.onCustomViewHidden(); fullCallback = null
                web.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                hideBars(false)
            }
        }
        web.webChromeClient = chrome

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(urlFrom(intent) ?: HOME)

        Toast.makeText(this, "Husky Tube bản 1.1 • VTA Studio", Toast.LENGTH_SHORT).show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFrom(intent)?.let { web.loadUrl(it) }
    }

    /** Lấy link YouTube từ intent mở link hoặc chia sẻ. */
    private fun urlFrom(i: Intent?): String? {
        if (i == null) return null
        val raw = when (i.action) {
            Intent.ACTION_VIEW -> i.dataString
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)
            else -> null
        } ?: return null
        val m = Regex("https?://\\S+").find(raw)?.value ?: return null
        val u = Uri.parse(m)
        return if (u.host == "youtu.be") "https://m.youtube.com/watch?v=" + u.path?.trim('/') else m
    }

    private fun hideBars(hide: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (hide)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        else 0
        if (hide) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullView != null -> chrome.onHideCustomView()
            web.canGoBack() -> web.goBack()
            else -> moveTaskToBack(true) // không tắt app → nhạc vẫn chạy
        }
    }

    // CHÚ Ý: không gọi web.onPause()/pauseTimers() ở đây → tắt màn hình vẫn phát.
    override fun onPause() {
        super.onPause()
        web.evaluateJavascript("window.__vtaRemember&&__vtaRemember()", null)
        keepPlaying()
    }

    override fun onStop() {
        super.onStop()
        keepPlaying()
    }

    override fun onResume() {
        super.onResume()
        web.onResume(); web.resumeTimers()
        // Bật dịch vụ nền ngay khi app đang mở (Android không cho bật lúc đã tắt màn hình).
        if (PlaybackService.instance == null) {
            val i = Intent(this, PlaybackService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (_: Exception) {}
        }
    }

    /** Nếu video đang phát mà bị dừng do tắt màn hình → cho phát lại. */
    private fun keepPlaying() {
        for (ms in longArrayOf(400, 1200, 2500, 5000)) {
            main.postDelayed({ web.evaluateJavascript("window.__vtaResume&&__vtaResume()", null) }, ms)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        stopService(Intent(this, PlaybackService::class.java))
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    /** WebView luôn tưởng mình đang hiện trên màn hình → không tự dừng video khi tắt màn hình. */
    class BgWebView(ctx: android.content.Context) : WebView(ctx) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
        }
        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
        }
    }

    /** Cầu nối JS → app. */
    inner class Bridge {
        @JavascriptInterface
        fun onState(playing: Boolean, title: String) {
            main.post {
                val svc = PlaybackService.instance
                if (svc != null) {
                    svc.update(playing, title)
                } else if (playing) {
                    val i = Intent(this@MainActivity, PlaybackService::class.java)
                        .putExtra("title", title)
                    try {
                        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
                    } catch (_: Exception) {}
                }
            }
        }
    }
}
