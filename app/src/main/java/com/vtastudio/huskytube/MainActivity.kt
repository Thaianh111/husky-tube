package com.vtastudio.huskytube

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Rational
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
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * HuskyTube v1.2 — VTA Studio (Võ Thái Anh)
 * YouTube không quảng cáo, nghe khi tắt màn hình, cửa sổ nổi, vuốt chỉnh sáng/âm lượng/tua.
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var hud: TextView
    private lateinit var chrome: WebChromeClient
    private lateinit var prefs: SharedPreferences
    private lateinit var injectJs: String
    private val main = Handler(Looper.getMainLooper())

    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var inPip = false
    private var fakeFull = false          // toàn màn hình khi xoay ngang
    private var playing = false
    private var videoRect = Rect()        // vị trí khung video (pixel màn hình)
    private var videoW = 16
    private var videoH = 9
    private var sleepAt = 0L
    private val sleepRun = Runnable { sleepNow() }

    companion object {
        const val HOME = "https://m.youtube.com/"
        const val VERSION = "1.2"
        private var current: WeakReference<MainActivity>? = null

        fun runJs(js: String) {
            val a = current?.get() ?: return
            a.main.post { a.web.evaluateJavascript(js, null) }
        }

        private val BLOCK_HOSTS = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "google-analytics.com", "imasdk.googleapis.com", "adservice.google.com",
            "googletagservices.com", "googletagmanager.com"
        )
        private val BLOCK_PATHS = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_", "/youtubei/v1/log_event")
    }

    // ===================================================================== khởi tạo

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        prefs = getSharedPreferences("husky", MODE_PRIVATE)
        injectJs = assets.open("vta_inject.js").bufferedReader().use { it.readText() }

        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        web = BgWebView(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        hud = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            setPadding(dp(22), dp(12), dp(22), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xAA000000.toInt()) }
            visibility = View.GONE
            elevation = dp(8).toFloat()
        }
        root.addView(hud, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        setContentView(root)

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
            builtInZoomControls = false
        }
        web.isLongClickable = false
        web.setOnLongClickListener { true }   // tắt menu chạm lâu của trình duyệt → giống app gốc
        web.isHapticFeedbackEnabled = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Bridge(), "VTA")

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
                    (host.contains("youtube.com") && BLOCK_PATHS.any { path.contains(it) })
                return if (blocked) WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val scheme = req.url.scheme ?: return true
                if (scheme != "http" && scheme != "https") return true   // chặn intent:// mở app YouTube gốc
                val host = req.url.host ?: return false
                if (host.contains("youtube.com") || host.contains("google.com") || host.contains("youtu.be") ||
                    host.contains("gstatic.com") || host.contains("googleusercontent.com")) return false
                try { startActivity(Intent(Intent.ACTION_VIEW, req.url)) } catch (_: Exception) {}
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!docStart) view.evaluateJavascript(injectJs, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(injectJs, null)
            }
        }

        chrome = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view; fullCallback = callback
                root.addView(view, 1, FrameLayout.LayoutParams(-1, -1))
                web.visibility = View.INVISIBLE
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
            }
        }
        web.webChromeClient = chrome

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else web.loadUrl(urlFrom(intent) ?: HOME)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        urlFrom(intent)?.let { web.loadUrl(it) }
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

    private fun hideBars(hide: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (hide)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        else 0
    }

    // ===================================================================== vòng đời

    override fun onResume() {
        super.onResume()
        web.onResume(); web.resumeTimers()
        if (PlaybackService.instance == null) {
            val i = Intent(this, PlaybackService::class.java)
            try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (_: Exception) {}
        }
        updateKeepScreen()
    }

    // KHÔNG gọi web.onPause()/pauseTimers() → tắt màn hình vẫn phát.
    override fun onPause() {
        super.onPause()
        if (!inPip) {
            web.evaluateJavascript("window.__vtaRemember&&__vtaRemember()", null)
            keepPlaying()
        }
        updateKeepScreen()
    }

    override fun onStop() {
        super.onStop()
        val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        if (inPip && screenOn) {
            // Người dùng tắt cửa sổ nổi (bấm X) → dừng như app gốc
            web.evaluateJavascript("__vtaPause()", null)
        } else keepPlaying()
    }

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
        main.removeCallbacksAndMessages(null)
        stopService(Intent(this, PlaybackService::class.java))
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullView != null -> chrome.onHideCustomView()
            fakeFull -> setFakeFull(false)
            web.canGoBack() -> web.goBack()
            else -> moveTaskToBack(true)
        }
    }

    private fun updateKeepScreen() {
        // Đang xem video thì không cho màn hình tự tắt (giống app gốc)
        if (playing && !inPip) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // ===================================================================== xoay ngang = toàn màn hình

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (inPip || fullView != null) return
        val land = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        if (land && hasVideo() && prefs.getBoolean("rotate", true)) setFakeFull(true)
        else if (!land && fakeFull) setFakeFull(false)
    }

    private fun hasVideo() = videoRect.width() > 0

    private fun setFakeFull(on: Boolean) {
        fakeFull = on
        web.evaluateJavascript("window.__vtaBig&&__vtaBig($on,false)", null)
        hideBars(on)
        if (!on && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        if (!on) main.postDelayed({ requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }, 1500)
    }

    // ===================================================================== cửa sổ nổi (PiP)

    private fun pipParams(): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        var r = Rational(videoW.coerceAtLeast(1), videoH.coerceAtLeast(1))
        val f = r.toFloat()
        if (f > 2.39f) r = Rational(239, 100) else if (f < 0.42f) r = Rational(42, 100)
        val icon = Icon.createWithResource(this,
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        val pi = PendingIntent.getService(this, 9,
            Intent(this, PlaybackService::class.java).setAction(PlaybackService.A_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(r)
            .setActions(listOf(RemoteAction(icon, if (playing) "Dừng" else "Phát", "Phát/Dừng", pi)))
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(playing && hasVideo() && prefs.getBoolean("pip", true))
            b.setSeamlessResizeEnabled(true)
        }
        return b.build()
    }

    private fun updatePip() {
        if (Build.VERSION.SDK_INT >= 26) try { setPictureInPictureParams(pipParams()!!) } catch (_: Exception) {}
    }

    fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !hasVideo()) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return try { enterPictureInPictureMode(pipParams()!!) } catch (_: Exception) { false }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 8–11: tự vào cửa sổ nổi khi bấm Home lúc đang xem video
        if (Build.VERSION.SDK_INT in 26..30 && playing && prefs.getBoolean("pip", true)) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        hud.visibility = View.GONE
        if (fullView == null) web.evaluateJavascript("window.__vtaBig&&__vtaBig($inPip,true)", null)
        if (!inPip && fakeFull) web.evaluateJavascript("__vtaBig(true,false)", null)
        updateKeepScreen()
    }

    // ===================================================================== vuốt: sáng / âm lượng / tua

    private var gStartX = 0f
    private var gStartY = 0f
    private var gMode = 0            // 0 chưa rõ, 1 sáng, 2 âm lượng, 3 tua, -1 bỏ qua
    private var gBase = 0f
    private var gSeek = 0
    private var gZone = Rect()

    private fun gestureZone(): Rect? {
        if (!prefs.getBoolean("gesture", true) || inPip) return null
        if (fullView != null || fakeFull) return Rect(0, 0, root.width, root.height)
        if (!hasVideo()) return null
        val loc = IntArray(2); web.getLocationInWindow(loc)
        return Rect(videoRect).apply { offset(loc[0], loc[1]) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val z = gestureZone()
                // chừa mép trên/dưới để không đụng thanh thông báo và thanh điều khiển
                gMode = if (z != null && z.contains(ev.x.toInt(), ev.y.toInt()) &&
                    ev.y > dp(40) && ev.y < root.height - dp(40)) 0 else -1
                gStartX = ev.x; gStartY = ev.y; gZone = z ?: Rect()
            }
            MotionEvent.ACTION_MOVE -> if (gMode >= 0) {
                val dx = ev.x - gStartX
                val dy = ev.y - gStartY
                if (gMode == 0 && (abs(dx) > dp(18) || abs(dy) > dp(18))) {
                    gMode = if (abs(dy) > abs(dx)) {
                        if (gStartX < gZone.centerX()) 1 else 2
                    } else 3
                    gBase = when (gMode) { 1 -> currentBrightness(); 2 -> currentVolume().toFloat(); else -> 0f }
                    // huỷ chạm bên trong web để YouTube không hiểu nhầm là bấm
                    val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(c); c.recycle()
                }
                if (gMode > 0) { onGesture(dx, dy); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (gMode > 0) {
                if (gMode == 3 && gSeek != 0) web.evaluateJavascript("__vtaSeek($gSeek)", null)
                gMode = -1; gSeek = 0
                main.postDelayed({ hud.visibility = View.GONE }, 600)
                return true
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun onGesture(dx: Float, dy: Float) {
        val h = gZone.height().coerceAtLeast(dp(150)).toFloat()
        when (gMode) {
            1 -> {
                val v = (gBase - dy / h).coerceIn(0.01f, 1f)
                window.attributes = window.attributes.apply { screenBrightness = v }
                showHud("☀  ${(v * 100).roundToInt()}%")
            }
            2 -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val v = (gBase - dy / h * max).roundToInt().coerceIn(0, max)
                if (v != am.getStreamVolume(AudioManager.STREAM_MUSIC)) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                showHud((if (v == 0) "🔇" else "🔊") + "  ${v * 100 / max}%")
            }
            3 -> {
                gSeek = (dx / gZone.width().coerceAtLeast(1) * 120).roundToInt()
                showHud((if (gSeek >= 0) "⏩  +" else "⏪  ") + "${gSeek}s")
            }
        }
    }

    private fun currentBrightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0) return b
        return try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { 0.5f }
    }

    private fun currentVolume() =
        (getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_MUSIC)

    private fun showHud(t: String) {
        hud.text = t
        hud.visibility = View.VISIBLE
    }

    // ===================================================================== menu HuskyTube

    private fun sw(key: String, def: Boolean = true) = if (prefs.getBoolean(key, def)) "Bật" else "Tắt"

    fun openMenu() {
        val left = if (sleepAt > System.currentTimeMillis())
            "còn ${((sleepAt - System.currentTimeMillis()) / 60000) + 1} phút" else "Tắt"
        val items = arrayOf(
            "🪟  Cửa sổ nổi ngay",
            "⏰  Hẹn giờ tắt nhạc: $left",
            "⏭  Bỏ qua đoạn tài trợ trong video: ${sw("sponsor")}",
            "🏠  Tự cửa sổ nổi khi về màn hình chính: ${sw("pip")}",
            "👆  Vuốt chỉnh sáng / âm lượng / tua: ${sw("gesture")}",
            "📱  Xoay ngang là toàn màn hình: ${sw("rotate")}",
            "🔄  Tải lại trang",
            "🐺  Về HuskyTube"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("HuskyTube")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> if (!enterPip()) toast("Mở một video trước đã nhé")
                    1 -> sleepMenu()
                    2 -> flip("sponsor")
                    3 -> { flip("pip"); updatePip() }
                    4 -> flip("gesture")
                    5 -> flip("rotate")
                    6 -> web.reload()
                    7 -> AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("HuskyTube bản $VERSION")
                        .setMessage("Xem YouTube không quảng cáo, tắt màn hình vẫn nghe, cửa sổ nổi.\n\n© VTA Studio — Võ Thái Anh")
                        .setPositiveButton("OK", null).show()
                }
            }.show()
    }

    private fun flip(key: String) {
        val v = !prefs.getBoolean(key, true)
        prefs.edit().putBoolean(key, v).apply()
        toast((if (v) "Đã bật" else "Đã tắt"))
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
        web.evaluateJavascript("__vtaPause()", null)
        toast("Hết giờ hẹn — đã dừng nhạc")
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    // ===================================================================== WebView luôn "đang hiện"

    class BgWebView(ctx: Context) : WebView(ctx) {
        override fun onWindowVisibilityChanged(visibility: Int) {
            if (visibility != View.GONE) super.onWindowVisibilityChanged(View.VISIBLE)
        }
        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
        }
    }

    // ===================================================================== cầu nối JS → app

    inner class Bridge {
        @JavascriptInterface
        fun onState(isPlaying: Boolean, title: String) {
            main.post {
                playing = isPlaying
                updateKeepScreen()
                updatePip()
                val svc = PlaybackService.instance
                if (svc != null) svc.update(isPlaying, title)
                else if (isPlaying) {
                    val i = Intent(this@MainActivity, PlaybackService::class.java).putExtra("title", title)
                    try { if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i) } catch (_: Exception) {}
                }
            }
        }

        @JavascriptInterface
        fun onRect(l: Float, t: Float, w: Float, h: Float, vw: Int, vh: Int) {
            main.post {
                val d = resources.displayMetrics.density
                videoRect = Rect((l * d).roundToInt(), (t * d).roundToInt(), ((l + w) * d).roundToInt(), ((t + h) * d).roundToInt())
                if (vw > 0 && vh > 0) { videoW = vw; videoH = vh }
                updatePip()
            }
        }

        @JavascriptInterface
        fun cfg(): String =
            "{\"sponsor\":${prefs.getBoolean("sponsor", true)}}"

        @JavascriptInterface
        fun openMenu() { main.post { this@MainActivity.openMenu() } }

        @JavascriptInterface
        fun toast(t: String) { main.post { this@MainActivity.toast(t) } }
    }
}
