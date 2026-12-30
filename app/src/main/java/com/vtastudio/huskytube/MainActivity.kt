package com.vtastudio.huskytube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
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
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * HuskyTube v1.7 — VTA Studio (Võ Thái Anh)
 * YouTube không quảng cáo, nghe khi tắt màn hình, trình phát thu nhỏ trong app, cửa sổ nổi,
 * vuốt chỉnh sáng/âm lượng/tua, chuyển qua trình duyệt AK.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: BgWebView              // trang đang lướt
    @Volatile private var mini: BgWebView? = null              // video đang thu nhỏ (trình phát mini)
    private lateinit var miniBox: FrameLayout
    private lateinit var miniBtns: View
    private var miniRect = Rect()                  // khung video bên trong trang đang thu nhỏ
    private var miniX = 0f
    private var miniY = 0f
    private var miniW = 0
    private var stopped = false
    private val events = ArrayDeque<String>()
    private lateinit var minBtn: TextView          // nút ⌄ thu nhỏ trên góc video
    private lateinit var chip: TextView            // nút AK dự phòng nếu không gắn được vào thanh YouTube
    private lateinit var gestures: GestureHelper
    private lateinit var prefs: SharedPreferences
    private lateinit var injectJs: String
    private var docStart = false
    private val main = Handler(Looper.getMainLooper())

    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var inPip = false
    private var fakeFull = false
    private var playing = false
    private var videoRect = Rect()                 // khung video của trang đang lướt
    private var videoW = 16
    private var videoH = 9
    private var sleepAt = 0L
    private val sleepRun = Runnable { sleepNow() }

    companion object {
        const val HOME = "https://m.youtube.com/"
        const val VERSION = "1.7"

        private val BLOCK_HOSTS = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "google-analytics.com", "imasdk.googleapis.com", "adservice.google.com",
            "googletagservices.com", "googletagmanager.com"
        )
        private val BLOCK_PATHS = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_", "/youtubei/v1/log_event")
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    /** WebView đang phát nhạc (mini nếu có, không thì trang chính). */
    private fun pw(): WebView = mini ?: web

    private fun chromeOf(w: WebView) = w.tag as WebChromeClient

    // ===================================================================== khởi tạo

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtil.apply(this)
        super.onCreate(savedInstanceState)
        WebView.setWebContentsDebuggingEnabled(true)
        prefs = getSharedPreferences("husky", MODE_PRIVATE)
        injectJs = assets.open("vta_inject.js").bufferedReader().use { it.readText() }
        docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        CookieManager.getInstance().setAcceptCookie(true)

        root = FrameLayout(this).apply { setBackgroundColor(if (ThemeUtil.isDark(this@MainActivity)) Color.BLACK else Color.WHITE) }
        web = makeWeb()
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        miniBox = buildMiniBox()
        root.addView(miniBox)

        chip = TextView(this).apply {
            text = "AK"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFFE62117.toInt()) }
            visibility = View.GONE
            setOnClickListener { openWeb() }
            setOnLongClickListener { openMenu(); true }
        }
        root.addView(chip, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })

        minBtn = TextView(this).apply {
            text = "⌄"
            contentDescription = "Thu nhỏ video"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x88000000.toInt()) }
            visibility = View.GONE
            setOnClickListener { minimize() }
        }
        root.addView(minBtn, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START))

        gestures = GestureHelper(this, root, { gestureZone() },
            { pw().evaluateJavascript("__vtaSeek($it)", null) },
            { fullView == null && !fakeFull && mini == null },
            { minimize() })
        setContentView(root)
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) root.post { relayout() }
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(urlFrom(intent) ?: HOME)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWeb(): BgWebView {
        val w = BgWebView(this)
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
        }
        w.isLongClickable = false
        w.setOnLongClickListener { true }
        w.isHapticFeedbackEnabled = false
        w.overScrollMode = View.OVER_SCROLL_NEVER
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true)
        w.addJavascriptInterface(Bridge(w), "VTA")
        if (docStart) WebViewCompat.addDocumentStartJavaScript(w, injectJs, setOf("https://*.youtube.com", "https://youtube.com"))

        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                val host = req.url.host ?: return null
                val path = req.url.path ?: ""
                if (path == "/vtamock.webm") return WebResourceResponse("video/webm", null, assets.open("mock.webm"))
                if (req.isForMainFrame && req.url.query?.contains("vtamock") == true) return WebResourceResponse("text/html", "utf-8", assets.open("mock.html"))
                val blocked = BLOCK_HOSTS.any { host == it || host.endsWith(".$it") } ||
                    (host.contains("youtube.com") && BLOCK_PATHS.any { path.contains(it) })
                return if (blocked) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val scheme = req.url.scheme ?: return true
                if (scheme != "http" && scheme != "https") return true
                val host = req.url.host ?: return false
                if (host.contains("youtube.com") || host.contains("google.com") || host.contains("youtu.be") ||
                    host.contains("gstatic.com") || host.contains("googleusercontent.com")) return false
                // link ngoài → mở trong AK
                startActivity(Intent(this@MainActivity, BrowserActivity::class.java).setData(req.url))
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!docStart) view.evaluateJavascript(injectJs, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(injectJs, null)
            }
        }

        val cc = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (w !== web || fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view; fullCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1)); gestures.bringToFront()
                web.visibility = View.INVISIBLE
                miniBox.visibility = View.GONE
                chip.visibility = View.GONE
                minBtn.visibility = View.GONE
                requestedOrientation = if (videoH > videoW) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideBars(true)
            }

            override fun onHideCustomView() {
                fullView?.let { root.removeView(it) }
                fullView = null
                fullCallback?.onCustomViewHidden(); fullCallback = null
                web.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                hideBars(false)
                updateMinBtn()
            }
        }
        w.webChromeClient = cc
        w.tag = cc
        return w
    }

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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFrom(intent)?.let { closeMini(); web.loadUrl(it) }
    }

    private fun hideBars(hide: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (hide)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        else 0
    }

    fun openWeb() {
        startActivity(Intent(this, BrowserActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    // ===================================================================== trình phát thu nhỏ trong app

    private fun buildMiniBox(): FrameLayout {
        val box = FrameLayout(this).apply {
            visibility = View.GONE
            // chỉ là lớp nút bấm trong suốt nằm trên hình video thu nhỏ
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); setStroke(dp(1), 0x66888888) }
        }
        // lớp phủ trong suốt: chạm = mở lớn, kéo = di chuyển
        val cover = View(this)
        box.addView(cover, FrameLayout.LayoutParams(-1, -1))
        var bx = 0f; var by = 0f; var sx = 0f; var sy = 0f; var moved = false
        cover.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; bx = miniX; by = miniY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(e.rawX - sx) > dp(8) || abs(e.rawY - sy) > dp(8)) moved = true
                    if (moved) {
                        miniX = (bx + e.rawX - sx).coerceIn(0f, (root.width - box.width).coerceAtLeast(0).toFloat())
                        miniY = (by + e.rawY - sy).coerceIn(dp(24).toFloat(), (root.height - box.height).coerceAtLeast(dp(24)).toFloat())
                        applyMini()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) expand()
            }
            true
        }
        val btns = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun b(t: String, f: () -> Unit) = TextView(this).apply {
            text = t; textSize = 17f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x99000000.toInt()) }
            setOnClickListener { f() }
        }
        btns.addView(b("⏯") { mini?.evaluateJavascript("__vtaToggle()", null) },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(dp(6), dp(6), dp(4), dp(6)) })
        btns.addView(b("⧉") { if (!enterPip()) toast("Máy không hỗ trợ cửa sổ nổi") },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) })
        btns.addView(b("✕") { closeMini() },
            LinearLayout.LayoutParams(dp(36), dp(36)).apply { setMargins(dp(4), dp(6), dp(6), dp(6)) })
        box.addView(btns, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END))
        miniBtns = btns
        return box
    }

    private fun ev(m: String) {
        events.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " app " + m)
        if (events.size > 60) events.removeFirst()
    }

    /** Cố định kích thước trang: cửa sổ có nhỏ lại thì YouTube cũng không thấy gì thay đổi. */
    private fun freeze(w: BgWebView) {
        if (w.width > 0 && w.layoutParams.width <= 0) w.layoutParams = FrameLayout.LayoutParams(w.width, w.height)
    }

    private fun unfreeze(w: BgWebView) {
        w.scaleX = 1f; w.scaleY = 1f; w.translationX = 0f; w.translationY = 0f
        w.clipBounds = null
        w.layoutParams = FrameLayout.LayoutParams(-1, -1)
    }

    /** Phóng/thu riêng phần hình video [r] của trang vào khung (x, y, bw, bh) trên màn hình. */
    private fun fit(w: BgWebView, r: Rect, x: Float, y: Float, bw: Int, bh: Int) {
        if (r.width() <= 0 || r.height() <= 0) return
        val k = minOf(bw.toFloat() / r.width(), bh.toFloat() / r.height())
        w.pivotX = 0f; w.pivotY = 0f
        w.scaleX = k; w.scaleY = k
        w.translationX = x + (bw - r.width() * k) / 2 - r.left * k
        w.translationY = y + (bh - r.height() * k) / 2 - r.top * k
        w.clipBounds = r
    }

    private fun placeMini() {
        val land = root.width > root.height
        miniW = (root.width * if (land) 0.35 else 0.55).roundToInt()
        val h = miniH()
        miniX = (root.width - miniW - dp(10)).toFloat()
        miniY = (root.height - h - dp(72)).toFloat()
        applyMini()
    }

    private fun miniH() = if (miniRect.width() > 0) miniW * miniRect.height() / miniRect.width() else miniW * 9 / 16

    private fun applyMini() {
        val m = mini ?: return
        if (inPip) return
        val h = miniH()
        fit(m, miniRect, miniX, miniY, miniW, h)
        val lp = miniBox.layoutParams
        if (lp.width != miniW || lp.height != h) miniBox.layoutParams = FrameLayout.LayoutParams(miniW, h)
        miniBox.x = miniX; miniBox.y = miniY
    }

    /** Cửa sổ đổi kích thước (vào/ra cửa sổ nổi, xoay máy). */
    private fun relayout() {
        if (inPip) {
            if (fullView != null) return
            val m = mini
            if (m != null) fit(m, miniRect, 0f, 0f, root.width, root.height)
            else { freeze(web); fit(web, videoRect, 0f, 0f, root.width, root.height) }
        } else if (mini != null) placeMini()
    }

    private fun raise() {
        miniBox.bringToFront(); chip.bringToFront(); minBtn.bringToFront(); gestures.bringToFront()
    }

    private fun setBg(w: WebView, on: Boolean) =
        w.evaluateJavascript("window.__vtaBg&&__vtaBg($on,$playing)", null)

    /** Thu nhỏ video đang xem xuống góc, quay lại trang trước để lướt tiếp. */
    fun minimize() {
        android.util.Log.i("VTATEST", "minimize inPip=$inPip mini=${mini != null} rect=$videoRect url=${web.url}")
        if (inPip || mini != null || !hasVideo()) return
        ev("minimize playing=$playing")
        if (fakeFull) setFakeFull(false)
        val watch = web
        val list = watch.copyBackForwardList()
        val back = if (list.currentIndex > 0) list.getItemAtIndex(list.currentIndex - 1).url else HOME

        // Trang đang phát giữ nguyên chỗ, không tháo ra: tháo ra gắn lại là YouTube dừng video.
        setBg(watch, true)
        freeze(watch)
        watch.passive = true
        miniRect = Rect(videoRect)
        mini = watch
        Player.target = WeakReference(watch)

        web = makeWeb()
        root.addView(web, 0, FrameLayout.LayoutParams(-1, -1))
        web.loadUrl(if (back.contains("/watch") || back.contains("/shorts/")) HOME else back)
        videoRect = Rect()

        miniBox.visibility = View.VISIBLE
        raise()
        placeMini()
        updatePip()
    }

    /** Mở lớn video mini trở lại. */
    fun expand() {
        val m = mini ?: return
        ev("expand")
        val old = web
        root.removeView(old)
        old.destroy()
        miniBox.visibility = View.GONE
        m.passive = false
        unfreeze(m)
        web = m
        mini = null
        videoRect = Rect(miniRect)
        setBg(m, false)
        raise()
        updatePip()
    }

    fun closeMini() {
        android.util.Log.i("VTATEST", "closeMini mini=${mini != null}")
        val m = mini ?: return
        ev("closeMini")
        m.evaluateJavascript("window.__vtaPause&&__vtaPause()", null)
        root.removeView(m)
        miniBox.visibility = View.GONE
        mini = null
        main.postDelayed({ m.destroy() }, 300)
        Player.target = WeakReference(web)
        playing = false
        PlaybackService.instance?.update(false, "")
        updatePip(); updateKeepScreen()
    }

    // ===================================================================== vòng đời

    override fun onResume() {
        super.onResume()
        ev("resume")
        if (!inPip) { unfreeze(web); if (mini == null) setBg(web, false) }
        web.onResume(); web.resumeTimers()
        Player.startService(this)
        if (Player.target?.get() == null) Player.target = WeakReference(pw())
        updateKeepScreen()
    }

    override fun onPause() {
        super.onPause()
        ev("pause playing=$playing pip=$inPip")
        // Chạy trước khi cửa sổ nhỏ lại, nên trang giữ được kích thước cũ. onResume sẽ trả về bình thường.
        if (!inPip && fullView == null) { freeze(web); mini?.let { freeze(it) } }
        setBg(pw(), true)
        updateKeepScreen()
    }

    override fun onStart() { super.onStart(); stopped = false }

    // Không dừng nhạc ở đây: tắt màn hình lúc đang có cửa sổ nổi cũng chạy vào hàm này.
    override fun onStop() {
        super.onStop()
        stopped = true
        ev("stop pip=$inPip")
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (isFinishing) stopService(Intent(this, PlaybackService::class.java))
        mini?.destroy()
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val url = web.url ?: ""
        when {
            fullView != null -> chromeOf(web).onHideCustomView()
            fakeFull -> setFakeFull(false)
            // đang xem video mà bấm Back → thu nhỏ như app gốc
            mini == null && hasVideo() && url.contains("/watch") -> minimize()
            web.canGoBack() -> web.goBack()
            else -> moveTaskToBack(true)
        }
    }

    private fun updateKeepScreen() {
        if (playing && !inPip) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ===================================================================== xoay ngang = toàn màn hình

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (inPip || fullView != null || mini != null) return
        val land = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (land && hasVideo() && prefs.getBoolean("rotate", true)) setFakeFull(true)
        else if (!land && fakeFull) setFakeFull(false)
    }

    private fun hasVideo() = videoRect.width() > 0

    private fun setFakeFull(on: Boolean) {
        fakeFull = on
        web.evaluateJavascript("window.__vtaBig&&__vtaBig($on,false)", null)
        hideBars(on)
        updateMinBtn()
        chip.visibility = View.GONE
        if (!on && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (!on) main.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, 1500)
    }

    // ===================================================================== cửa sổ nổi (PiP) — thu nhỏ ra ngoài app

    private fun canPip() = playing && (hasVideo() || mini != null) && prefs.getBoolean("pip", true)

    private fun updateMinBtn() {
        val show = hasVideo() && mini == null && fullView == null && !fakeFull && !inPip && (web.url ?: "").contains("/watch")
        minBtn.visibility = if (show) View.VISIBLE else View.GONE
        if (show) { minBtn.x = (videoRect.left + dp(8)).toFloat(); minBtn.y = (videoRect.top + dp(8)).toFloat() }
    }

    private fun updatePip() {
        updateMinBtn()
        if (Build.VERSION.SDK_INT >= 26) try {
            setPictureInPictureParams(Player.pipParams(this, videoW, videoH, playing, canPip())!!)
        } catch (_: Exception) {}
    }

    fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || (!hasVideo() && mini == null)) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        setBg(pw(), true); if (fullView == null) freeze(pw() as BgWebView)
        return try { enterPictureInPictureMode(Player.pipParams(this, videoW, videoH, playing, false)!!) } catch (_: Exception) { false }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        ev("leave playing=$playing")
        if (canPip() && fullView == null) freeze(pw() as BgWebView)
        if (Build.VERSION.SDK_INT in 26..30 && canPip()) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        updateMinBtn()
        gestures.hud.visibility = View.GONE
        chip.visibility = View.GONE
        ev("pip=$inPip stopped=$stopped")
        miniBtns.visibility = if (inPip) View.GONE else View.VISIBLE
        miniBox.visibility = if (!inPip && mini != null) View.VISIBLE else View.GONE
        root.setBackgroundColor(if (inPip || ThemeUtil.isDark(this)) Color.BLACK else Color.WHITE)
        if (inPip) {
            if (mini != null) web.visibility = View.INVISIBLE
            root.post { relayout() }
        } else {
            if (fullView == null) web.visibility = View.VISIBLE
            if (stopped) {
                // người dùng bấm X đóng cửa sổ nổi
                pw().evaluateJavascript("window.__vtaPause&&__vtaPause()", null)
            }
            if (fullView == null) unfreeze(web)
            if (mini == null && fullView == null) {
                if (!stopped) setBg(web, false)
                if (fakeFull && root.height >= root.width) root.post { setFakeFull(false) }
            }
            root.post { relayout() }
        }
        updateKeepScreen()
    }

    // ===================================================================== vuốt

    private fun gestureZone(): Rect? {
        if (inPip) return null
        if (fullView != null || fakeFull) return if (prefs.getBoolean("gesture", true)) Rect(0, 0, root.width, root.height) else null
        if (!hasVideo()) return null
        val loc = IntArray(2); web.getLocationInWindow(loc)
        return Rect(videoRect).apply { offset(loc[0], loc[1]) }
    }

    private var miniTouch = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        // chạm bắt đầu trong ô nhỏ → cả cú chạm đó để ô nhỏ tự xử lý (bấm, kéo)
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            val r = Rect()
            miniTouch = mini != null && miniBox.visibility == View.VISIBLE &&
                miniBox.getGlobalVisibleRect(r) && r.contains(ev.x.toInt(), ev.y.toInt())
        }
        if (miniTouch) return super.dispatchTouchEvent(ev)
        return gestures.handle(ev) { super.dispatchTouchEvent(it) }
    }

    // ===================================================================== menu

    private fun sw(key: String, def: Boolean = true) = if (prefs.getBoolean(key, def)) "Bật" else "Tắt"

    fun openMenu() {
        val left = if (sleepAt > System.currentTimeMillis())
            "còn ${((sleepAt - System.currentTimeMillis()) / 60000) + 1} phút" else "Tắt"
        val items = arrayOf(
            "🌐  Mở AK (trình duyệt xem phim)",
            "🌗  Giao diện: ${ThemeUtil.label(this)}",
            "🪟  Cửa sổ nổi ngay",
            "⏰  Hẹn giờ tắt nhạc: $left",
            "⏭  Bỏ qua đoạn tài trợ trong video: ${sw("sponsor")}",
            "🏠  Tự cửa sổ nổi khi về màn hình chính: ${sw("pip")}",
            "👆  Vuốt sáng / âm lượng / tua khi toàn màn hình: ${sw("gesture")}",
            "📱  Xoay ngang là toàn màn hình: ${sw("rotate")}",
            "🔄  Tải lại trang",
            "🐺  Về HuskyTube",
            "🐞  Sao chép nhật ký lỗi"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("HuskyTube")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> openWeb()
                    1 -> ThemeUtil.pick(this)
                    2 -> if (!enterPip()) toast("Mở một video trước đã nhé")
                    3 -> sleepMenu()
                    4 -> flip("sponsor")
                    5 -> { flip("pip"); updatePip() }
                    6 -> flip("gesture")
                    7 -> flip("rotate")
                    8 -> web.reload()
                    9 -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("HuskyTube bản $VERSION")
                        .setMessage("Xem YouTube không quảng cáo, tắt màn hình vẫn nghe, thu nhỏ video, cửa sổ nổi, kèm trình duyệt xem phim AK.\n\n© VTA Studio — Võ Thái Anh")
                        .setPositiveButton("OK", null).show()
                    10 -> copyLog()
                }
            }.show()
    }

    /** Nhật ký phát/dừng, để dán gửi khi báo lỗi. Không có tên hay mã video. */
    private fun copyLog() {
        pw().evaluateJavascript("window.__vtaDump?__vtaDump():'(trống)'") { r ->
            val js = try { org.json.JSONArray("[$r]").optString(0) } catch (_: Exception) { r ?: "" }
            val wv = WebViewCompat.getCurrentWebViewPackage(this)?.versionName
            val t = "HuskyTube $VERSION | Android ${Build.VERSION.RELEASE} | ${Build.MANUFACTURER} ${Build.MODEL} | WebView $wv\n" +
                events.joinToString("\n") + "\n---\n" + js
            (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("HuskyTube", t))
            toast("Đã chép nhật ký, dán vào tin nhắn để gửi")
        }
    }

    private fun flip(key: String) {
        val v = !prefs.getBoolean(key, true)
        prefs.edit().putBoolean(key, v).apply()
        toast(if (v) "Đã bật" else "Đã tắt")
    }

    private fun sleepMenu() {
        val mins = intArrayOf(0, 15, 30, 45, 60, 90, 120)
        val names = mins.map { if (it == 0) "Không hẹn giờ" else "$it phút" }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Hẹn giờ tắt nhạc")
            .setItems(names) { _, w ->
                main.removeCallbacks(sleepRun)
                if (mins[w] == 0) { sleepAt = 0; toast("Đã huỷ hẹn giờ") }
                else {
                    sleepAt = System.currentTimeMillis() + mins[w] * 60_000L
                    main.postDelayed(sleepRun, mins[w] * 60_000L)
                    toast("Sẽ tắt nhạc sau ${mins[w]} phút")
                }
            }.show()
    }

    private fun sleepNow() {
        sleepAt = 0
        Player.run("window.__vtaPause&&__vtaPause()")
        toast("Hết giờ hẹn — đã dừng nhạc")
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    // ===================================================================== WebView luôn "đang hiện"

    class BgWebView(ctx: Context) : WebView(ctx) {
        /** Đang là ô nhỏ: không nhận chạm, để chạm lọt xuống trang bên dưới. */
        var passive = false
        override fun dispatchTouchEvent(ev: MotionEvent) = if (passive) false else super.dispatchTouchEvent(ev)
        override fun onWindowVisibilityChanged(visibility: Int) {
            if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
        }
        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
        }
    }

    // ===================================================================== cầu nối JS → app

    inner class Bridge(private val owner: WebView) {
        @JavascriptInterface
        fun onState(isPlaying: Boolean, title: String) {
            android.util.Log.i("VTATEST", "onState $isPlaying $title")
            main.post {
                // đang có video mini mà mở video khác ở trang chính → tắt mini
                if (isPlaying && owner === web && mini != null && (web.url ?: "").let { it.contains("/watch") || it.contains("/shorts") }) closeMini()
                if (owner !== pw()) return@post
                playing = isPlaying
                if (isPlaying) Player.target = WeakReference(owner)
                updateKeepScreen(); updatePip()
                val svc = PlaybackService.instance
                if (svc != null) svc.update(isPlaying, title) else if (isPlaying) Player.startService(this@MainActivity, title)
            }
        }

        @JavascriptInterface
        fun onRect(l: Float, t: Float, w: Float, h: Float, vw: Int, vh: Int) {
            android.util.Log.i("VTATEST", "onRect $l $t $w $h $vw $vh")
            main.post {
                if (vw > 0 && vh > 0 && owner === pw()) { videoW = vw; videoH = vh }
                val d = resources.displayMetrics.density
                val now = Rect((l * d).roundToInt(), (t * d).roundToInt(), ((l + w) * d).roundToInt(), ((t + h) * d).roundToInt())
                if (owner === mini) {
                    if (now.width() > 0 && now.height() > 0 && now != miniRect) { miniRect = now; if (inPip) relayout() else applyMini() }
                    return@post
                }
                if (owner !== web) return@post
                videoRect = now
                if (inPip) relayout()
                updatePip()
            }
        }

        @JavascriptInterface
        fun miniOn(): Boolean = mini != null && owner !== mini

        @JavascriptInterface
        fun headerOk(ok: Boolean) {
            main.post {
                if (owner !== web) return@post
                chip.visibility = if (!ok && fullView == null && !fakeFull && !inPip) View.VISIBLE else View.GONE
            }
        }

        @JavascriptInterface
        fun cfg(): String = "{\"sponsor\":${prefs.getBoolean("sponsor", true)}}"

        @JavascriptInterface
        fun openMenu() { main.post { this@MainActivity.openMenu() } }

        @JavascriptInterface
        fun openWeb() { main.post { this@MainActivity.openWeb() } }

        @JavascriptInterface
        fun toast(t: String) { main.post { this@MainActivity.toast(t) } }
    }
}
