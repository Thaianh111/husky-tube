package com.vtastudio.huskytube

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
import android.os.PowerManager
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

/**
 * Husky Web — trình duyệt xem phim trong HuskyTube (VTA Studio — Võ Thái Anh).
 * Chặn quảng cáo + popup + chuyển hướng bậy, vuốt sáng/âm lượng/tua, nghe nền, cửa sổ nổi, dấu trang.
 */
class BrowserActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var bar: LinearLayout
    private lateinit var urlBox: EditText
    private lateinit var star: TextView
    private lateinit var progress: ProgressBar
    private lateinit var web: WebView
    private lateinit var chrome: WebChromeClient
    private lateinit var gestures: GestureHelper
    private lateinit var prefs: SharedPreferences
    private lateinit var injectJs: String
    private val main = Handler(Looper.getMainLooper())

    private var fullView: View? = null
    private var fullCallback: WebChromeClient.CustomViewCallback? = null
    private var inPip = false
    private var playing = false
    private var videoRect = Rect()
    private var videoW = 16
    private var videoH = 9
    private var mobileUa = ""
    private var blockedCount = 0

    companion object {
        const val HOME = "husky://home"
        private const val HOME_BASE = "https://husky.home/"

        // Mạng quảng cáo hay gặp trên web phim
        private val AD_HOSTS = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com", "google-analytics.com",
            "adservice.google.com", "googletagservices.com", "googletagmanager.com", "imasdk.googleapis.com",
            "popads.net", "popcash.net", "propellerads.com", "adsterra.com", "adsterratools.com", "exoclick.com",
            "exosrv.com", "juicyads.com", "onclickads.net", "onclickalgo.com", "onclickperformance.com", "adcash.com",
            "hilltopads.net", "hilltopads.com", "trafficjunky.net", "clickadu.com", "mgid.com", "taboola.com",
            "outbrain.com", "adnxs.com", "criteo.com", "criteo.net", "amazon-adsystem.com", "pubmatic.com",
            "rubiconproject.com", "openx.net", "yllix.com", "popmyads.com", "a-ads.com", "bidvertiser.com",
            "revcontent.com", "zeropark.com", "richpush.co", "pushground.com", "galaksion.com", "admaven.com",
            "ad-maven.com", "adspyglass.com", "monetag.com", "realsrv.com", "tsyndicate.com", "highperformanceformat.com",
            "profitablecpmrate.com", "profitablegatecpm.com", "displaycontentnetwork.com", "dolohen.com",
            "cloudfront-ads.com", "adskeeper.com", "adskeeper.co.uk", "vlitag.com", "pushnami.com",
            "aclickads.com", "ad-delivery.net", "adform.net", "smartadserver.com", "yandex.ru", "mc.yandex.ru",
            "histats.com", "clarity.ms", "hotjar.com", "facebook.net"
        )
    }

    // ===================================================================== giao diện

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("husky", MODE_PRIVATE)
        injectJs = assets.open("web_inject.js").bufferedReader().use { it.readText() }

        root = FrameLayout(this).apply { setBackgroundColor(0xFF0F0F0F.toInt()) }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            setBackgroundColor(0xFF0F0F0F.toInt())
        }
        // chữ YouTube: bấm để quay về HuskyTube
        bar.addView(TextView(this).apply {
            text = android.text.Html.fromHtml("<b><font color='#FF1F1F'>▶</font> YouTube</b>", 0)
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(8), dp(6), dp(6), dp(6))
            setOnClickListener { backToYoutube() }
        })
        urlBox = EditText(this).apply {
            setSingleLine()
            textSize = 15f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF888888.toInt())
            hint = "Tìm hoặc nhập trang web phim"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xFF272727.toInt()) }
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    go(text.toString()); hideKeyboard(); true
                } else false
            }
        }
        bar.addView(urlBox, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        star = iconBtn("☆") { toggleBookmark() }
        bar.addView(star)
        bar.addView(iconBtn("⋮") { menu() })
        col.addView(bar, LinearLayout.LayoutParams(-1, -2))

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100; progressTintList = android.content.res.ColorStateList.valueOf(0xFFE62117.toInt())
            visibility = View.GONE
        }
        col.addView(progress, LinearLayout.LayoutParams(-1, dp(3)))

        web = MainActivity.BgWebView(this)
        col.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        gestures = GestureHelper(this, root, { gestureZone() }, { web.evaluateJavascript("__vtaSeek($it)", null) })
        setContentView(root)
        window.statusBarColor = 0xFF0F0F0F.toInt()

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)     // để bắt và chặn popup
            javaScriptCanOpenWindowsAutomatically = false
        }
        mobileUa = web.settings.userAgentString
        if (prefs.getBoolean("web_desktop", false)) web.settings.userAgentString = desktopUa()
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Bridge(), "VTA")

        val docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (docStart) WebViewCompat.addDocumentStartJavaScript(web, injectJs, setOf("*"))

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? {
                if (!prefs.getBoolean("web_adblock", true)) return null
                val host = req.url.host ?: return null
                return if (AD_HOSTS.any { host == it || host.endsWith(".$it") })
                    WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) else null
            }

            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                val scheme = u.scheme ?: return true
                if (scheme == "husky") { showHome(); return true }
                if (scheme != "http" && scheme != "https") return true      // chặn intent:// , market:// ...
                if (!req.isForMainFrame) return false
                val host = u.host ?: return false
                if (prefs.getBoolean("web_adblock", true)) {
                    if (AD_HOSTS.any { host == it || host.endsWith(".$it") }) { blocked(); return true }
                    // Trang tự nhảy sang web khác (không do mình bấm) → thường là quảng cáo
                    val cur = Uri.parse(view.url ?: "").host
                    if (!req.hasGesture() && cur != null && cur != "husky.home" && baseDomain(cur) != baseDomain(host) && !req.isRedirect) {
                        blocked(); return true
                    }
                }
                return false
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (!docStart) view.evaluateJavascript(injectJs, null)
                progress.visibility = View.VISIBLE
                showUrl(url)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                view.evaluateJavascript(injectJs, null)
                progress.visibility = View.GONE
                showUrl(url)
            }
        }

        chrome = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, p: Int) { progress.progress = p }

            // Popup / tab mới: chỉ mở khi người dùng thật sự bấm, và mở ngay trong trang hiện tại
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                if (!isUserGesture && prefs.getBoolean("web_adblock", true)) { blocked(); return false }
                val tmp = WebView(this@BrowserActivity)
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                        val h = r.url.host ?: ""
                        val adblock = prefs.getBoolean("web_adblock", true)
                        if (adblock && (AD_HOSTS.any { h == it || h.endsWith(".$it") } ||
                                baseDomain(h) != baseDomain(Uri.parse(web.url ?: "").host ?: ""))) blocked()
                        else web.loadUrl(r.url.toString())
                        tmp.destroy(); return true
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = tmp
                resultMsg.sendToTarget()
                return true
            }

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (fullView != null) { callback.onCustomViewHidden(); return }
                fullView = view; fullCallback = callback
                root.addView(view, FrameLayout.LayoutParams(-1, -1)); gestures.bringToFront()
                requestedOrientation = if (videoH > videoW) ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                hideBars(true)
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }

            override fun onHideCustomView() {
                fullView?.let { root.removeView(it) }
                fullView = null
                fullCallback?.onCustomViewHidden(); fullCallback = null
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                hideBars(false)
                updateKeepScreen()
            }
        }
        web.webChromeClient = chrome

        web.setDownloadListener { url, _, cd, mime, _ ->
            toast("Không tải file trong WebAK: " + URLUtil.guessFileName(url, cd, mime))
        }

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        else {
            val start = intent?.dataString
            if (start != null) go(start) else showHome()
        }
    }

    private fun iconBtn(t: String, onClick: () -> Unit) = TextView(this).apply {
        text = t
        textSize = 22f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(4), dp(10), dp(4))
        setOnClickListener { onClick() }
    }

    private fun backToYoutube() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun desktopUa() = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private fun hideKeyboard() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlBox.windowToken, 0)
        urlBox.clearFocus()
    }

    private fun hideBars(hide: Boolean) {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (hide)
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        else 0
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun blocked() {
        blockedCount++
        main.post { if (blockedCount % 3 == 1) toast("🛡 Đã chặn quảng cáo / chuyển hướng") }
    }

    private fun baseDomain(h: String): String {
        val p = h.removePrefix("www.").split('.')
        if (p.size <= 2) return p.joinToString(".")
        val two = p.takeLast(2).joinToString(".")
        // tên miền kiểu .com.vn, .net.vn, .co.uk
        return if (p[p.size - 2].length <= 3 && p.last().length == 2) p.takeLast(3).joinToString(".") else two
    }

    // ===================================================================== điều hướng

    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        if (t == HOME) { showHome(); return }
        val url = when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://www.google.com/search?q=" + Uri.encode(t)
        }
        web.loadUrl(url)
    }

    private fun showUrl(url: String?) {
        if (urlBox.hasFocus()) return
        val home = url == null || url.startsWith(HOME_BASE) || url == "about:blank"
        urlBox.setText(if (home) "" else url)
        star.text = if (!home && bookmarks().any { it.optString("u") == url }) "★" else "☆"
        star.setTextColor(if (star.text.toString() == "★") 0xFFFFC107.toInt() else Color.WHITE)
    }

    private fun bookmarks(): List<JSONObject> {
        val a = try { JSONArray(prefs.getString("web_bm", "[]")) } catch (_: Exception) { JSONArray() }
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun saveBookmarks(l: List<JSONObject>) {
        prefs.edit().putString("web_bm", JSONArray(l).toString()).apply()
    }

    private fun toggleBookmark() {
        val url = web.url ?: return
        if (url.startsWith(HOME_BASE)) return
        val l = bookmarks().toMutableList()
        val i = l.indexOfFirst { it.optString("u") == url }
        if (i >= 0) { l.removeAt(i); toast("Đã bỏ dấu trang") }
        else {
            l.add(0, JSONObject().put("u", url).put("t", (web.title ?: Uri.parse(url).host ?: url).take(40)))
            toast("Đã lưu vào trang chủ")
        }
        saveBookmarks(l); showUrl(url)
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun showHome() {
        val tiles = bookmarks().joinToString("") {
            val u = it.optString("u"); val t = it.optString("t")
            val host = Uri.parse(u).host ?: ""
            "<a class='t' href='${esc(u)}'><img src='https://www.google.com/s2/favicons?sz=64&domain=${esc(host)}'>" +
                "<span>${esc(t)}</span></a>"
        }
        val empty = if (tiles.isEmpty())
            "<p class='hint'>Vào web phim anh hay xem rồi bấm ☆ trên thanh địa chỉ để ghim ra đây.</p>" else ""
        val html = """<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>
<style>
body{margin:0;background:#0f0f0f;color:#fff;font-family:sans-serif;padding:28px 16px}
h1{font-size:26px;margin:24px 0 4px;text-align:center}h1 b{color:#e62117}
.sub{text-align:center;color:#999;font-size:13px;margin-bottom:22px}
form{display:flex;margin-bottom:24px}input{flex:1;border:0;border-radius:24px;padding:14px 18px;font-size:16px;background:#272727;color:#fff;outline:none}
.g{display:grid;grid-template-columns:repeat(4,1fr);gap:14px}
.t{display:flex;flex-direction:column;align-items:center;text-decoration:none;color:#ddd;font-size:12px;text-align:center}
.t img{width:48px;height:48px;border-radius:14px;background:#272727;padding:8px;box-sizing:border-box;margin-bottom:6px}
.t span{overflow:hidden;text-overflow:ellipsis;white-space:nowrap;max-width:76px}
.hint{color:#888;text-align:center;font-size:14px;line-height:1.5}
.f{position:fixed;bottom:14px;left:0;right:0;text-align:center;color:#555;font-size:11px}
</style></head><body>
<h1>Web<b>AK</b></h1><div class='sub'>Trình duyệt xem phim — chặn quảng cáo &amp; popup</div>
<form onsubmit="location.href='https://www.google.com/search?q='+encodeURIComponent(this.q.value);return false">
<input name='q' placeholder='Tìm phim trên Google…'></form>
<div class='g'>$tiles</div>$empty
<div class='f'>HuskyTube bản ${MainActivity.VERSION} • © VTA Studio — Võ Thái Anh</div>
</body></html>"""
        web.loadDataWithBaseURL(HOME_BASE, html, "text/html", "utf-8", null)
        urlBox.setText("")
    }

    private fun menu() {
        val desk = prefs.getBoolean("web_desktop", false)
        val ad = prefs.getBoolean("web_adblock", true)
        val items = arrayOf(
            "⌂  Trang chủ WebAK",
            "🪟  Cửa sổ nổi ngay",
            "🔄  Tải lại trang",
            "⭐  Quản lý dấu trang",
            "🛡  Chặn quảng cáo, popup, chuyển hướng: " + (if (ad) "Bật" else "Tắt"),
            "🖥  Chế độ máy tính: " + (if (desk) "Bật" else "Tắt"),
            "🧹  Xoá lịch sử & cookie"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("WebAK")
            .setItems(items) { _, w ->
                when (w) {
                    0 -> showHome()
                    1 -> if (!enterPip()) toast("Mở phim trước đã nhé")
                    2 -> web.reload()
                    3 -> manageBookmarks()
                    4 -> { prefs.edit().putBoolean("web_adblock", !ad).apply(); toast(if (!ad) "Đã bật chặn quảng cáo" else "Đã tắt chặn quảng cáo"); web.reload() }
                    5 -> {
                        prefs.edit().putBoolean("web_desktop", !desk).apply()
                        web.settings.userAgentString = if (!desk) desktopUa() else mobileUa
                        web.reload()
                    }
                    6 -> {
                        web.clearHistory(); web.clearCache(true)
                        CookieManager.getInstance().removeAllCookies(null)
                        toast("Đã xoá")
                    }
                }
            }.show()
    }

    private fun manageBookmarks() {
        val l = bookmarks()
        if (l.isEmpty()) { toast("Chưa có dấu trang"); return }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Dấu trang (chạm để mở, chạm lâu để xoá)")
            .setItems(l.map { it.optString("t") }.toTypedArray()) { _, w -> go(l[w].optString("u")) }
            .create().apply {
                setOnShowListener {
                    listView.setOnItemLongClickListener { _, _, pos, _ ->
                        saveBookmarks(l.filterIndexed { i, _ -> i != pos }); toast("Đã xoá"); dismiss()
                        if ((web.url ?: "").startsWith(HOME_BASE)) showHome()
                        true
                    }
                }
            }.show()
    }

    // ===================================================================== vòng đời, nghe nền, PiP

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.dataString?.let { go(it) }
    }

    override fun onResume() {
        super.onResume()
        web.onResume(); web.resumeTimers()
        Player.startService(this)
        updateKeepScreen()
    }

    override fun onPause() {
        super.onPause()
        if (!inPip) { web.evaluateJavascript("window.__vtaRemember&&__vtaRemember()", null); keepPlaying() }
    }

    override fun onStop() {
        super.onStop()
        val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        if (inPip && screenOn) web.evaluateJavascript("window.__vtaPause&&__vtaPause()", null) else keepPlaying()
    }

    private fun keepPlaying() {
        for (ms in longArrayOf(400, 1200, 2500, 5000))
            main.postDelayed({ web.evaluateJavascript("window.__vtaResume&&__vtaResume()", null) }, ms)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        if (Player.target?.get() === web) Player.target = null
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            fullView != null -> chrome.onHideCustomView()
            web.canGoBack() -> web.goBack()
            else -> super.onBackPressed()
        }
    }

    private fun updateKeepScreen() {
        if ((playing && !inPip) || fullView != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun hasVideo() = videoRect.width() > 0 || fullView != null

    private fun updatePip() {
        if (Build.VERSION.SDK_INT >= 26) try {
            setPictureInPictureParams(Player.pipParams(this, videoW, videoH, playing, playing && hasVideo() && prefs.getBoolean("pip", true))!!)
        } catch (_: Exception) {}
    }

    private fun enterPip(): Boolean {
        if (Build.VERSION.SDK_INT < 26 || !hasVideo()) return false
        if (!packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) return false
        return try { enterPictureInPictureMode(Player.pipParams(this, videoW, videoH, playing, false)!!) } catch (_: Exception) { false }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT in 26..30 && playing && prefs.getBoolean("pip", true)) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPip = isInPictureInPictureMode
        gestures.hud.visibility = View.GONE
        bar.visibility = if (inPip) View.GONE else View.VISIBLE
        if (inPip && fullView == null) {
            // phóng khung phim cho vừa cửa sổ nổi
            web.evaluateJavascript("""(function(){var v=document.querySelector('video')||document.querySelector('iframe');
                if(!v)return;window.__vtaPipEl=v;window.__vtaPipCss=v.getAttribute('style')||'';
                v.setAttribute('style','position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important');})()""", null)
        } else if (!inPip) {
            web.evaluateJavascript("(function(){var v=window.__vtaPipEl;if(v){v.setAttribute('style',window.__vtaPipCss||'');window.__vtaPipEl=null;}})()", null)
        }
        updateKeepScreen()
    }

    // ===================================================================== cử chỉ

    private fun gestureZone(): Rect? {
        if (!prefs.getBoolean("gesture", true) || inPip) return null
        if (fullView != null) return Rect(0, 0, root.width, root.height)
        if (videoRect.width() <= 0) return null
        val loc = IntArray(2); web.getLocationInWindow(loc)
        return Rect(videoRect).apply { offset(loc[0], loc[1]) }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean =
        gestures.handle(ev) { super.dispatchTouchEvent(it) }

    // ===================================================================== cầu nối JS

    inner class Bridge {
        @JavascriptInterface
        fun onState(isPlaying: Boolean, title: String) {
            main.post {
                playing = isPlaying
                updateKeepScreen(); updatePip()
                if (isPlaying) Player.target = WeakReference(web)
                if (Player.target?.get() === web) {
                    val t = title.ifBlank { web.title ?: "WebAK" }
                    val svc = PlaybackService.instance
                    if (svc != null) svc.update(isPlaying, t) else if (isPlaying) Player.startService(this@BrowserActivity, t)
                }
            }
        }

        @JavascriptInterface
        fun onRect(l: Float, t: Float, w: Float, h: Float, vw: Int, vh: Int) {
            main.post {
                @Suppress("DEPRECATION")
                val d = web.scale
                videoRect = Rect((l * d).roundToInt(), (t * d).roundToInt(), ((l + w) * d).roundToInt(), ((t + h) * d).roundToInt())
                if (vw > 0 && vh > 0) { videoW = vw; videoH = vh }
                updatePip()
            }
        }

        @JavascriptInterface
        fun blocked() { this@BrowserActivity.blocked() }

        @JavascriptInterface
        fun toast(t: String) { main.post { this@BrowserActivity.toast(t) } }
    }
}
