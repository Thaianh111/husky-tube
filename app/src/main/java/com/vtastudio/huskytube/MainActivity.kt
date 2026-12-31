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
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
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
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * HuskyTube v2.0 — VTA Studio (Võ Thái Anh)
 * YouTube không quảng cáo, nghe khi tắt màn hình, trình phát thu nhỏ trong app, cửa sổ nổi,
 * vuốt chỉnh sáng/âm lượng/tua, chuyển qua trình duyệt AK, chiếu lên tivi, tự giảm chất lượng khi mạng yếu.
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
    private lateinit var castBtn: TextView         // nút chiếu lên tivi cạnh nút ⌄
    private lateinit var moreBtn: TextView         // nút ⋯ tuỳ chọn video (lặp, âm lượng, hàng chờ...)
    private lateinit var lockBtn: TextView         // nút 🔒 khi khoá cảm ứng
    private var locked = false
    private val unlockRun = Runnable { setLock(false) }
    @Volatile private var bgNow = false            // app đang ở nền / cửa sổ nổi / tắt màn hình
    @Volatile private var cell = false             // đang dùng 4G
    private var sleepEnd = false                   // hẹn tắt khi hết video
    private var lu: LuPet? = null                  // Lu chạy chơi trong app (game Lu Troll)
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

    // ----- mạng: "ok" / "weak" / "bad" — để chọn chất lượng video và ảnh xem trước
    @Volatile private var net = "ok"
    @Volatile private var stallWeak = false        // trang báo video bị khựng nhiều lần
    @Volatile private var lightThumbs = false      // đang dùng ảnh xem trước nhẹ
    private var netCb: ConnectivityManager.NetworkCallback? = null

    companion object {
        const val HOME = "https://m.youtube.com/"
        const val VERSION = "2.0"

        private val BLOCK_HOSTS = listOf(
            "doubleclick.net", "googleadservices.com", "googlesyndication.com",
            "google-analytics.com", "imasdk.googleapis.com", "adservice.google.com",
            "googletagservices.com", "googletagmanager.com"
        )
        private val BLOCK_PATHS = listOf("/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_", "/youtubei/v1/log_event",
            "/api/stats/qoe", "/api/stats/delayplay", "/csi_204")
        // ảnh xem trước lớn → đổi sang ảnh 320x180 (~10KB thay vì 40–100KB) khi mạng yếu
        private val BIG_THUMB = Regex("^/vi(?:_webp)?/([\\w-]{11})/(?:hq720|hqdefault|sddefault|maxresdefault|hq720_\\d+)\\.(?:jpg|webp)")
        private val VID = Regex("^[\\w-]{11}$")

        /** Ghi lại từng bản cập nhật — hiện trong Bánh răng → "Có gì mới". */
        val CHANGELOG = """
Bản 2.0
• Lu (chó vàng trong game Lu Troll) vào ở trong app: đi dạo, chạy vòng vòng, nhảy, đứng yên thì gãi đầu, ngó nghiêng, giơ chân đái y như trong game.
• Chạm Lu: nhảy. Kéo Lu: xách lên, thả ra rơi xuống. Giữ lâu: ẩn Lu.
• Bật / tắt Lu: Bánh răng → "Lu chạy chơi trong app". Xem video toàn màn hình hoặc cửa sổ nổi thì Lu tự trốn.
• Mượt hơn: lịch sử xem ghi xuống máy ít lần hơn, trang YouTube mở nhanh hơn chút, trình phát ít bị máy tắt khi nghe nền, phần dò giao diện chạy thưa hơn.

Bản 1.9
• Nút ⋯ trên video: lặp lại video, lặp một đoạn A–B, tăng âm lượng tới 300%, đổi tốc độ, thêm vào hàng chờ / danh sách phát, theo dõi hoặc chặn kênh, chia sẻ link sạch, khoá cảm ứng.
• Thư viện riêng (Bánh răng → Thư viện), không cần đăng nhập: video mới của kênh theo dõi, hàng chờ, danh sách phát, lịch sử xem, danh sách chặn.
• Hàng chờ: hết video app tự phát video kế tiếp, kể cả lúc tắt màn hình.
• Xem tiếp chỗ đang dở khi mở lại video.
• Chặn kênh và từ khoá: video bị chặn không hiện ở trang chủ, gợi ý.
• Tự bỏ qua thêm intro, outro, đoạn nói chuyện trong video nhạc (chọn trong Bánh răng).
• Dọn giao diện: ẩn bình luận, thẻ cuối video, video gợi ý, Shorts, logo Doodle.
• Phụ đề tiếng Việt tự bật, có thể dịch tự động.
• Tắt màn hình khi dùng 4G thì hạ 144p cho đỡ tốn data, mở màn hình lại trả chất lượng cũ.
• Hẹn giờ "khi hết video này".
• Link chia sẻ bỏ mã theo dõi ?si=.
• Mục "Có gì mới" này.

Bản 1.8
• Chiếu lên tivi cùng Wi-Fi (nút 📺 trên video).
• Chọn chất lượng mặc định, tự hạ chất lượng khi mạng yếu hoặc video bị khựng.
• Ảnh xem trước nhẹ hơn khi mạng yếu, chặn bớt request thống kê.
• Tốc độ phát mặc định tới 3x.
• Hiện số lượt không thích (số ước tính).
• Ẩn Shorts.

Bản 1.7
• Ô nhỏ và cửa sổ nổi không làm video dừng nữa; tắt màn hình lúc có cửa sổ nổi vẫn nghe.
• Sao chép nhật ký lỗi để gửi khi báo lỗi.

Bản 1.6
• Sửa lỗi mất nút thu nhỏ, cửa sổ nổi, bánh răng.
• Thêm nút ⌄ ở góc video để thu nhỏ.

Bản 1.5
• Icon mặt husky nền đỏ, trình duyệt đổi tên AK.
• Trang chủ AK chỉ hiện web phim.
• Giao diện Sáng / Tối / Theo máy.
""".trimIndent()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    /** WebView đang phát nhạc (mini nếu có, không thì trang chính). */
    private fun pw(): WebView = mini ?: web

    private fun chromeOf(w: WebView) = w.tag as WebChromeClient

    // ===================================================================== khởi tạo

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtil.apply(this)
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("husky", MODE_PRIVATE)
        Store.init(this)
        injectJs = assets.open("vta_inject.js").bufferedReader().use { it.readText() }
        docStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        CookieManager.getInstance().setAcceptCookie(true)

        root = FrameLayout(this).apply { setBackgroundColor(if (ThemeUtil.isDark(this@MainActivity)) Color.BLACK else Color.WHITE) }
        web = makeWeb()
        root.addView(web, FrameLayout.LayoutParams(-1, -1))

        miniBox = buildMiniBox()
        root.addView(miniBox)

        if (prefs.getBoolean("lu", true)) addLu()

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

        castBtn = TextView(this).apply {
            text = "📺"
            contentDescription = "Chiếu lên tivi"
            textSize = 16f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x88000000.toInt()) }
            visibility = View.GONE
            setOnClickListener { castToTv() }
        }
        root.addView(castBtn, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START))

        moreBtn = TextView(this).apply {
            text = "⋯"
            contentDescription = "Tuỳ chọn video"
            setTextColor(Color.WHITE)
            textSize = 20f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x88000000.toInt()) }
            visibility = View.GONE
            setOnClickListener { videoMenu() }
        }
        root.addView(moreBtn, FrameLayout.LayoutParams(dp(36), dp(36), Gravity.TOP or Gravity.START))

        lockBtn = TextView(this).apply {
            text = "🔒  Giữ 2 giây để mở khoá"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0x99000000.toInt()) }
            visibility = View.GONE
        }
        root.addView(lockBtn, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = dp(40); marginEnd = dp(12) })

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

        watchNet()
        main.postDelayed({ if (prefs.getString("seenVer", "") != VERSION) { prefs.edit().putString("seenVer", VERSION).apply(); whatsNew() } }, 2500)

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
            // bỏ bước kiểm tra Safe Browsing mỗi lần mở trang YouTube → vào trang nhanh hơn chút
            if (Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = false
        }
        // giữ trình phát ưu tiên cao kể cả khi ở nền → đỡ bị máy giết khi tắt màn hình nghe nhạc
        if (Build.VERSION.SDK_INT >= 26) w.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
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
                val blocked = BLOCK_HOSTS.any { host == it || host.endsWith(".$it") } ||
                    (host.contains("youtube.com") && BLOCK_PATHS.any { path.contains(it) }) ||
                    (host == "play.google.com" && path.startsWith("/log"))
                if (blocked) return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                if (lightThumbs && host == "i.ytimg.com") BIG_THUMB.find(path)?.let { m -> smallThumb(m.groupValues[1])?.let { return it } }
                return null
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
                castBtn.visibility = View.GONE
                moreBtn.visibility = View.GONE
                lu?.let { it.visibility = View.GONE; it.stop() }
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
                updateLu()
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

    // ----- Lu: chỉ hiện khi đang lướt bình thường (không che video toàn màn hình / cửa sổ nổi)
    private fun addLu() {
        if (lu != null) return
        val p = LuPet(this) {
            dlg().setTitle("🐶 Lu").setItems(arrayOf("Cho Lu chạy vòng vòng", "Ẩn Lu (bật lại trong bánh răng)")) { _, w ->
                if (w == 1) setLuOn(false) else lu?.zoomies()
            }.show()
        }
        root.addView(p, root.indexOfChild(miniBox).coerceAtLeast(0))
        lu = p
        updateLu()
    }

    private fun setLuOn(on: Boolean) {
        prefs.edit().putBoolean("lu", on).apply()
        if (on) { addLu(); toast("Lu ra chơi nè 🐶") }
        else { lu?.let { it.stop(); root.removeView(it) }; lu = null; toast("Đã cất Lu. Bật lại trong bánh răng") }
    }

    private fun updateLu() {
        val p = lu ?: return
        val show = fullView == null && !fakeFull && !inPip && !stopped && !isFinishing
        p.visibility = if (show) View.VISIBLE else View.GONE
        if (show && hasWindowFocus()) p.start() else if (!show) p.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateLu() else lu?.stop()     // có hộp thoại / kéo thanh thông báo xuống thì Lu nghỉ
    }

    private fun raise() {
        miniBox.bringToFront(); chip.bringToFront(); minBtn.bringToFront(); castBtn.bringToFront(); moreBtn.bringToFront(); gestures.bringToFront(); lockBtn.bringToFront()
    }

    private fun setBg(w: WebView, on: Boolean) =
        w.evaluateJavascript("window.__vtaBg&&__vtaBg($on,$playing)", null)

    /** Thu nhỏ video đang xem xuống góc, quay lại trang trước để lướt tiếp. */
    fun minimize() {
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
        bgNow = false
        updateLu()
        if (!inPip) { unfreeze(web); if (mini == null) setBg(web, false) }
        web.onResume(); web.resumeTimers()
        Player.startService(this)
        if (Player.target?.get() == null) Player.target = WeakReference(pw())
        updateKeepScreen()
    }

    override fun onPause() {
        super.onPause()
        ev("pause playing=$playing pip=$inPip")
        bgNow = true
        lu?.stop()
        Store.flush()                                  // ghi lịch sử xuống máy lúc rời app
        // Chạy trước khi cửa sổ nhỏ lại, nên trang giữ được kích thước cũ. onResume sẽ trả về bình thường.
        if (!inPip && fullView == null) { freeze(web); mini?.let { freeze(it) } }
        setBg(pw(), true)
        updateKeepScreen()
    }

    override fun onStart() {
        super.onStart(); stopped = false
        updateLu()
        pw().evaluateJavascript("window.__vtaLow&&__vtaLow(false)", null)
    }

    // Không dừng nhạc ở đây: tắt màn hình lúc đang có cửa sổ nổi cũng chạy vào hàm này.
    override fun onStop() {
        super.onStop()
        stopped = true
        ev("stop pip=$inPip")
        // không ai nhìn màn hình → hạ 144p nếu có bật tiết kiệm data
        pw().evaluateJavascript("window.__vtaLow&&__vtaLow(true)", null)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        netCb?.let { try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it) } catch (_: Exception) {} }
        if (isFinishing) stopService(Intent(this, PlaybackService::class.java))
        mini?.destroy()
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val url = web.url ?: ""
        if (locked) { toast("Đang khoá. Giữ nút 🔒 2 giây để mở"); return }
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
        updateLu()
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
        castBtn.visibility = minBtn.visibility
        moreBtn.visibility = minBtn.visibility
        if (show) {
            minBtn.x = (videoRect.left + dp(8)).toFloat(); minBtn.y = (videoRect.top + dp(8)).toFloat()
            castBtn.x = (videoRect.left + dp(52)).toFloat(); castBtn.y = minBtn.y
            moreBtn.x = (videoRect.left + dp(96)).toFloat(); moreBtn.y = minBtn.y
        }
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
        updateLu()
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
        if (locked) {
            val r = Rect()
            val onBtn = lockBtn.getGlobalVisibleRect(r) && r.contains(ev.x.toInt(), ev.y.toInt())
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lockBtn.visibility = View.VISIBLE
                    if (onBtn) main.postDelayed(unlockRun, 2000)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> main.removeCallbacks(unlockRun)
            }
            return true
        }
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
        val left = if (sleepEnd) "khi hết video" else if (sleepAt > System.currentTimeMillis())
            "còn ${((sleepAt - System.currentTimeMillis()) / 60000) + 1} phút" else "Tắt"
        fun item(t: String, f: () -> Unit) = Pair(t, f)
        val subsName = when (prefs.getString("subs", "off")) { "vi" -> "Bật khi có"; "vi_tr" -> "Bật + dịch tự động"; else -> "Tắt" }
        val lowName = when (prefs.getString("low", "cell")) { "always" -> "Luôn luôn"; "off" -> "Tắt"; else -> "Khi dùng 4G" }
        val items = listOf(
            item("📚  Thư viện: kênh theo dõi, hàng chờ, lịch sử") { openLibrary() },
            item("📺  Chiếu lên tivi (cùng Wi-Fi)") { castToTv() },
            item("🌐  Mở AK (trình duyệt xem phim)") { openWeb() },
            item("🎞  Chất lượng video: ${qualityName()}") { qualityMenu() },
            item("⏩  Tốc độ phát mặc định: ${speedName(prefs.getFloat("speed", 1f))}") { speedMenu() },
            item("🎧  Tắt màn hình thì hạ 144p cho đỡ tốn data: $lowName") { lowMenu() },
            item("⏰  Hẹn giờ tắt nhạc: $left") { sleepMenu() },
            item("⏭  Tự bỏ qua đoạn tài trợ, intro, outro…") { sponsorMenu() },
            item("🧹  Dọn giao diện (ẩn bình luận, Shorts…)") { cleanMenu() },
            item("💬  Phụ đề tiếng Việt: $subsName") { subsMenu() },
            item("↩️  Xem tiếp chỗ đang dở: ${sw("resume")}") { flip("resume") },
            item("👎  Hiện số lượt không thích: ${sw("dislike")}") { flip("dislike") },
            item("🐶  Lu chạy chơi trong app: ${sw("lu")}") { setLuOn(!prefs.getBoolean("lu", true)) },
            item("🌗  Giao diện: ${ThemeUtil.label(this)}") { ThemeUtil.pick(this) },
            item("🪟  Cửa sổ nổi ngay") { if (!enterPip()) toast("Mở một video trước đã nhé") },
            item("🏠  Tự cửa sổ nổi khi về màn hình chính: ${sw("pip")}") { flip("pip"); updatePip() },
            item("👆  Vuốt sáng / âm lượng / tua khi toàn màn hình: ${sw("gesture")}") { flip("gesture") },
            item("📱  Xoay ngang là toàn màn hình: ${sw("rotate")}") { flip("rotate") },
            item("🔄  Tải lại trang") { web.reload() },
            item("📝  Có gì mới (bản $VERSION)") { whatsNew() },
            item("🐺  Về HuskyTube") {
                AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("HuskyTube bản $VERSION")
                    .setMessage("Xem YouTube không quảng cáo, tắt màn hình vẫn nghe, thu nhỏ video, cửa sổ nổi, chiếu lên tivi, " +
                        "thư viện riêng không cần đăng nhập, kèm trình duyệt xem phim AK.\n\n© VTA Studio — Võ Thái Anh")
                    .setPositiveButton("OK", null).show()
            },
            item("🐞  Sao chép nhật ký lỗi") { copyLog() }
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("HuskyTube")
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }
            .show()
    }

    private fun dlg() = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)

    fun openLibrary(tab: String = "feed") {
        startActivity(Intent(this, LibraryActivity::class.java).putExtra("tab", tab))
    }

    private fun shareText(url: String) {
        if (url.isBlank()) return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), "Chia sẻ"))
    }

    // ----- khoá cảm ứng (con nít bấm không được)
    private fun setLock(on: Boolean) {
        locked = on
        main.removeCallbacks(unlockRun)
        lockBtn.visibility = if (on) View.VISIBLE else View.GONE
        if (on) { lockBtn.bringToFront(); toast("Đã khoá cảm ứng. Giữ nút 🔒 2 giây để mở") } else toast("Đã mở khoá")
    }

    // ----- nút ⋯ trên video
    private fun mmss(t: Double): String {
        val s = t.toInt().coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }

    fun videoMenu() {
        pw().evaluateJavascript("window.__vtaInfo?__vtaInfo():''") { r ->
            val js = try { org.json.JSONArray("[$r]").optString(0) } catch (_: Exception) { "" }
            val o = try { org.json.JSONObject(js) } catch (_: Exception) { null }
            val id = o?.optString("id") ?: ""
            if (o == null || !VID.matches(id)) { toast("Mở một video trước đã nhé"); return@evaluateJavascript }
            showVideoMenu(o, id)
        }
    }

    private fun showVideoMenu(o: org.json.JSONObject, id: String) {
        val t = o.optDouble("t", 0.0)
        val a = o.optDouble("a", -1.0)
        val b = o.optDouble("b", -1.0)
        val title = o.optString("title")
        val author = o.optString("author")
        val ch = o.optString("ch")
        val loop = o.optBoolean("loop")
        val v = Store.video(id, title, author, ch)
        fun item(t2: String, f: () -> Unit) = Pair(t2, f)
        val items = mutableListOf(
            item("🔁  Lặp lại video: ${if (loop) "Bật" else "Tắt"}") {
                pw().evaluateJavascript("__vtaLoop(${!loop})", null); toast(if (loop) "Tắt lặp" else "Video này sẽ lặp lại")
            },
            when {
                a < 0 -> item("🅰  Lặp đoạn: đặt điểm bắt đầu tại ${mmss(t)}") {
                    pw().evaluateJavascript("__vtaAB('a')", null); toast("Đã đặt A. Tới chỗ kết thúc thì bấm ⋯ → đặt điểm B")
                }
                b < 0 -> item("🅱  Lặp đoạn: đặt điểm kết thúc tại ${mmss(t)}") {
                    pw().evaluateJavascript("__vtaAB('b')", null); toast("Đang lặp đoạn ${mmss(a)} – ${mmss(t)}")
                }
                else -> item("✖  Tắt lặp đoạn ${mmss(a)} – ${mmss(b)}") { pw().evaluateJavascript("__vtaAB('')", null) }
            },
            item("🔊  Âm lượng: ${(prefs.getFloat("gain", 1f) * 100).roundToInt()}%") { gainMenu() },
            item("⏩  Tốc độ video này: ${speedName(o.optDouble("rate", 1.0).toFloat())}") {
                dlg().setTitle("Tốc độ video này").setItems(speeds.map { speedName(it) }.toTypedArray()) { _, w ->
                    pw().evaluateJavascript("__vtaRate(${speeds[w]})", null)
                }.show()
            },
            item("➕  Thêm vào hàng chờ (${Store.queueSize()} video)") {
                toast(if (Store.queueAdd(v)) "Đã thêm. Hết video đang xem sẽ tự phát" else "Video đã có trong hàng chờ")
            },
            item("📃  Thêm vào danh sách phát…") { addToList(v) }
        )
        if (ch.startsWith("UC")) {
            if (Store.following(ch)) items.add(item("⭐  Bỏ theo dõi kênh $author") { Store.unfollow(ch); toast("Đã bỏ theo dõi") })
            else items.add(item("⭐  Theo dõi kênh $author (không cần đăng nhập)") {
                Store.follow(ch, author); toast("Đã theo dõi. Xem video mới trong Thư viện")
            })
        }
        if (author.isNotBlank()) items.add(item("🚫  Chặn kênh $author") {
            dlg().setTitle("Chặn kênh $author?")
                .setMessage("Video của kênh này sẽ không hiện ở trang chủ và gợi ý nữa. Bỏ chặn trong Thư viện → Chặn.")
                .setPositiveButton("Chặn") { _, _ -> Store.blockAdd("channels", author); pushCfg(false); toast("Đã chặn") }
                .setNegativeButton("Huỷ", null).show()
        })
        items.add(item("📤  Chia sẻ link sạch (không mã theo dõi)") {
            val sec = t.toInt()
            shareText("https://youtu.be/$id" + if (sec > 5) "?t=$sec" else "")
        })
        items.add(item("🔒  Khoá cảm ứng (cho con nít xem)") { setLock(true) })
        items.add(item("📺  Chiếu lên tivi") { castToTv() })
        items.add(item("📚  Mở Thư viện") { openLibrary() })
        dlg().setTitle(title.take(60).ifEmpty { "Video" })
            .setItems(items.map { it.first }.toTypedArray()) { _, w -> items[w].second() }
            .show()
    }

    private fun gainMenu() {
        val g = floatArrayOf(1f, 1.5f, 2f, 2.5f, 3f)
        dlg().setTitle("Âm lượng (vượt 100% để nghe video nói nhỏ)")
            .setItems(g.map { "${(it * 100).roundToInt()}%" }.toTypedArray()) { _, w ->
                prefs.edit().putFloat("gain", g[w]).apply()
                pw().evaluateJavascript("__vtaGain(${g[w]})", null)
                if (g[w] > 2f) toast("Âm lớn có thể bị rè, chỉnh nhỏ lại nếu nghe không rõ")
            }.show()
    }

    private fun addToList(v: org.json.JSONObject) {
        val names = Store.listNames()
        val opts = (names.map { "📃  $it" } + "＋  Danh sách mới…").toTypedArray()
        dlg().setTitle("Thêm vào danh sách phát").setItems(opts) { _, w ->
            if (w < names.size) { Store.listAdd(names[w], v); toast("Đã thêm vào \"${names[w]}\"") }
            else {
                val input = EditText(this).apply { hint = "Tên danh sách, vd: Nhạc chill"; setSingleLine() }
                dlg().setTitle("Danh sách mới").setView(input)
                    .setPositiveButton("Tạo") { _, _ ->
                        val n = input.text.toString().trim().take(40)
                        if (n.isNotEmpty()) { Store.listAdd(n, v); toast("Đã tạo \"$n\" và thêm video") }
                    }.setNegativeButton("Huỷ", null).show()
            }
        }.show()
    }

    // ----- bỏ qua đoạn trong video (SponsorBlock)
    private val sbKeys = arrayOf("sponsor", "selfpromo", "interaction", "intro", "outro", "music_offtopic", "preview", "filler")
    private val sbNames = arrayOf("Quảng cáo nhà tài trợ", "Kênh tự quảng cáo", "Nhắc đăng ký / bấm like", "Đoạn mở đầu (intro)",
        "Đoạn kết (outro)", "Đoạn nói chuyện trong video nhạc", "Đoạn xem trước / tóm tắt", "Đoạn lan man ngoài lề")

    private fun sbCats(): List<String> =
        (prefs.getString("sbcats", null) ?: if (prefs.getBoolean("sponsor", true)) "sponsor,selfpromo,interaction" else "")
            .split(",").filter { it in sbKeys }

    private fun sponsorMenu() {
        val on = sbCats()
        val checked = BooleanArray(sbKeys.size) { sbKeys[it] in on }
        dlg().setTitle("Tự bỏ qua các đoạn")
            .setMultiChoiceItems(sbNames, checked) { _, w, c -> checked[w] = c }
            .setPositiveButton("Lưu") { _, _ ->
                prefs.edit().putString("sbcats", sbKeys.filterIndexed { i, _ -> checked[i] }.joinToString(",")).apply()
                pushCfg(false); toast("Áp dụng từ video kế tiếp")
            }.setNegativeButton("Huỷ", null).show()
    }

    // ----- dọn giao diện
    private fun cleanMenu() {
        val keys = arrayOf("hc", "hend", "hrel", "noshorts", "hdood")
        val names = arrayOf("Ẩn bình luận", "Ẩn thẻ, màn hình cuối video", "Ẩn video gợi ý dưới video", "Ẩn Shorts", "Ẩn logo Doodle")
        val checked = BooleanArray(keys.size) { prefs.getBoolean(keys[it], false) }
        dlg().setTitle("Dọn giao diện")
            .setMultiChoiceItems(names, checked) { _, w, c -> checked[w] = c }
            .setPositiveButton("Lưu") { _, _ ->
                val e = prefs.edit()
                keys.forEachIndexed { i, k -> e.putBoolean(k, checked[i]) }
                e.apply(); pushCfg(false)
            }.setNegativeButton("Huỷ", null).show()
    }

    private fun subsMenu() {
        val keys = arrayOf("off", "vi", "vi_tr")
        dlg().setTitle("Phụ đề tiếng Việt")
            .setItems(arrayOf("Tắt", "Bật khi video có phụ đề Việt", "Bật, video không có thì dịch tự động sang Việt")) { _, w ->
                prefs.edit().putString("subs", keys[w]).apply(); pushCfg(false); toast("Áp dụng từ video kế tiếp")
            }.show()
    }

    private fun lowMenu() {
        val keys = arrayOf("cell", "always", "off")
        dlg().setTitle("Tắt màn hình thì hạ 144p")
            .setItems(arrayOf("Khi dùng 4G (khuyên dùng)", "Luôn luôn", "Tắt")) { _, w ->
                prefs.edit().putString("low", keys[w]).apply(); pushCfg(false)
                toast("Nghe nền tốn ít data hơn, mở màn hình lại là trả chất lượng cũ")
            }.show()
    }

    // ----- có gì mới
    fun whatsNew() {
        val tv = TextView(this).apply {
            text = CHANGELOG
            textSize = 14f
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setTextColor(if (ThemeUtil.isDark(this@MainActivity)) Color.WHITE else Color.BLACK)
        }
        val sv = android.widget.ScrollView(this).apply { addView(tv) }
        AlertDialog.Builder(this, if (ThemeUtil.isDark(this)) android.R.style.Theme_DeviceDefault_Dialog_Alert
            else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("📝 Có gì mới — HuskyTube")
            .setView(sv)
            .setPositiveButton("OK", null).show()
    }

    // ===================================================================== chất lượng & tốc độ

    private val qKeys = arrayOf("auto", "saver", "360", "480", "720", "1080", "max")
    private val qNames = arrayOf("Tự động theo mạng", "Tiết kiệm dữ liệu (240p)", "360p", "480p", "720p", "1080p", "Cao nhất có thể")

    private fun qualityName() = qNames[qKeys.indexOf(prefs.getString("q", "auto")).coerceAtLeast(0)]

    private fun qualityMenu() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Chất lượng video mặc định")
            .setItems(qNames) { _, w ->
                prefs.edit().putString("q", qKeys[w]).apply()
                updateThumbs(); pushCfg(true)
                toast(if (w == 0) "Mạng yếu sẽ tự hạ chất lượng cho đỡ giật" else "Đã chọn ${qNames[w]}")
            }.show()
    }

    private val speeds = floatArrayOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    private fun speedName(f: Float) = (if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()) + "x"

    private fun speedMenu() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Tốc độ phát mặc định")
            .setItems(speeds.map { speedName(it) }.toTypedArray()) { _, w ->
                prefs.edit().putFloat("speed", speeds[w]).apply()
                pushCfg(true)
                toast("Video sẽ phát ${speedName(speeds[w])}")
            }.show()
    }

    /** Báo trang đọc lại cài đặt; [now] = áp dụng luôn cho video đang xem. */
    private fun pushCfg(now: Boolean) {
        val js = "window.__vtaCfg&&__vtaCfg($now)"
        web.evaluateJavascript(js, null)
        mini?.evaluateJavascript(js, null)
    }

    // ===================================================================== mạng yếu

    private fun rate(c: NetworkCapabilities?): String {
        val k = c?.linkDownstreamBandwidthKbps ?: 0
        return when {
            k in 1..1500 -> "bad"
            k in 1..4000 -> "weak"
            else -> "ok"
        }
    }

    private fun watchNet() {
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            val c0 = cm.getNetworkCapabilities(cm.activeNetwork)
            net = rate(c0)
            cell = c0?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
                    net = rate(c); cell = c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR); updateThumbs()
                }
                override fun onLost(n: Network) { net = "ok"; updateThumbs() }
            }
            cm.registerDefaultNetworkCallback(cb)
            netCb = cb
        } catch (_: Exception) {}
        updateThumbs()
    }

    private fun netNow() = if (net == "ok" && stallWeak) "weak" else net

    private fun updateThumbs() {
        val q = prefs.getString("q", "auto")
        lightThumbs = q == "saver" || (q == "auto" && netNow() != "ok")
    }

    /** Tải ảnh xem trước cỡ nhỏ thay cho ảnh lớn (chạy ở luồng mạng của WebView). */
    private fun smallThumb(id: String): WebResourceResponse? = try {
        val c = URL("https://i.ytimg.com/vi/$id/mqdefault.jpg").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        if (c.responseCode == 200) WebResourceResponse("image/jpeg", null, 200, "OK",
            mapOf("Cache-Control" to "public, max-age=86400", "Access-Control-Allow-Origin" to "*"), c.inputStream)
        else { c.disconnect(); null }
    } catch (_: Exception) { null }

    // ===================================================================== chiếu lên tivi

    private fun onWifi(): Boolean = try {
        val cm = getSystemService(ConnectivityManager::class.java)
        val c = cm.getNetworkCapabilities(cm.activeNetwork)
        c != null && (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
    } catch (_: Exception) { true }

    fun castToTv() {
        pw().evaluateJavascript("window.__vtaCastInfo?__vtaCastInfo():''") { r ->
            val js = try { org.json.JSONArray("[$r]").optString(0) } catch (_: Exception) { "" }
            val a = try { org.json.JSONArray(js) } catch (_: Exception) { null }
            val id = a?.optString(0) ?: ""
            val t = a?.optInt(1) ?: 0
            if (!VID.matches(id)) { toast("Mở một video rồi bấm chiếu nhé"); return@evaluateJavascript }
            if (!onWifi()) { toast("Điện thoại phải bắt cùng Wi-Fi với tivi"); return@evaluateJavascript }
            findTv(id, t)
        }
    }

    private fun findTv(id: String, t: Int) {
        var cancelled = false
        val wait = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Chiếu lên tivi")
            .setMessage("Đang tìm tivi cùng Wi-Fi…")
            .setNegativeButton("Huỷ") { _, _ -> cancelled = true }
            .setOnCancelListener { cancelled = true }
            .show()
        Thread {
            val found = CastTv.discover(this).toMutableList()
            val lastName = prefs.getString("tvName", null)
            val lastApp = prefs.getString("tvApp", null)
            if (lastName != null && lastApp != null && found.none { it.appUrl == lastApp })
                found.add(CastTv.Tv("$lastName (lần trước)", lastApp))
            main.post {
                if (cancelled || isFinishing || isDestroyed) return@post
                try { wait.dismiss() } catch (_: Exception) {}
                if (found.isEmpty()) {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Không thấy tivi nào")
                        .setMessage("Kiểm tra giúp anh:\n• Tivi đang bật và có app YouTube\n• Tivi và điện thoại cùng một Wi-Fi\n" +
                            "• Một số tivi phải bật \"Kết nối với điện thoại\" trong cài đặt YouTube của tivi\n• Wi-Fi khách / Wi-Fi quán thường chặn việc này")
                        .setPositiveButton("Tìm lại") { _, _ -> findTv(id, t) }
                        .setNegativeButton("Đóng", null).show()
                } else {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("Chọn tivi")
                        .setItems(found.map { "📺  " + it.name }.toTypedArray()) { _, w -> sendToTv(found[w], id, t) }
                        .setNegativeButton("Huỷ", null).show()
                }
            }
        }.start()
    }

    private fun sendToTv(tv: CastTv.Tv, id: String, t: Int) {
        toast("Đang mở trên ${tv.name}…")
        Thread {
            val code = CastTv.play(tv, id, t)
            main.post {
                if (isFinishing || isDestroyed) return@post
                if (code in 200..299) {
                    prefs.edit().putString("tvName", tv.name.removeSuffix(" (lần trước)")).putString("tvApp", tv.appUrl).apply()
                    pw().evaluateJavascript("window.__vtaPause&&__vtaPause()", null)
                    toast("Đã chiếu lên ${tv.name}")
                } else toast("Tivi không nhận (mã $code). Mở app YouTube trên tivi rồi thử lại")
            }
        }.start()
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

    private fun flip(key: String, def: Boolean = true) {
        val v = !prefs.getBoolean(key, def)
        prefs.edit().putBoolean(key, v).apply()
        pushCfg(false)
        toast(if (v) "Đã bật" else "Đã tắt")
    }

    private fun sleepMenu() {
        val mins = intArrayOf(0, -1, 15, 30, 45, 60, 90, 120)
        val names = mins.map { if (it == 0) "Không hẹn giờ" else if (it < 0) "Khi hết video này" else "$it phút" }.toTypedArray()
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Hẹn giờ tắt nhạc")
            .setItems(names) { _, w ->
                main.removeCallbacks(sleepRun)
                sleepEnd = mins[w] < 0
                pw().evaluateJavascript("window.__vtaStopEnd&&__vtaStopEnd($sleepEnd)", null)
                if (mins[w] < 0) { sleepAt = 0; toast("Hết video này sẽ dừng") }
                else if (mins[w] == 0) { sleepAt = 0; toast("Đã huỷ hẹn giờ") }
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
        fun cfg(): String = org.json.JSONObject()
            .put("sponsor", prefs.getBoolean("sponsor", true))
            .put("quality", prefs.getString("q", "auto"))
            .put("speed", prefs.getFloat("speed", 1f).toDouble())
            .put("net", netNow())
            .put("dislike", prefs.getBoolean("dislike", true))
            .put("noshorts", prefs.getBoolean("noshorts", false))
            .put("sbcats", org.json.JSONArray(sbCats()))
            .put("hc", prefs.getBoolean("hc", false))
            .put("hend", prefs.getBoolean("hend", false))
            .put("hrel", prefs.getBoolean("hrel", false))
            .put("hdood", prefs.getBoolean("hdood", false))
            .put("subs", prefs.getString("subs", "off"))
            .put("resume", prefs.getBoolean("resume", true))
            .put("low", prefs.getString("low", "cell"))
            .put("cell", cell)
            .put("gain", prefs.getFloat("gain", 1f).toDouble())
            .put("block", org.json.JSONObject(Store.json("block")))
            .toString()

        /** Lưu lịch sử / chỗ đang xem (gọi mỗi 10 giây khi đang phát). */
        @JavascriptInterface
        fun progress(id: String, t: Double, dur: Double, title: String, author: String, ch: String) {
            if (!VID.matches(id)) return
            Store.progress(Store.video(id, title, author, ch).put("t", t).put("dur", dur).put("at", System.currentTimeMillis()))
        }

        @JavascriptInterface
        fun resumeAt(id: String): Double = if (VID.matches(id)) Store.resumeAt(id) else 0.0

        /** Hết video: lấy video kế tiếp trong hàng chờ ("" nếu trống). */
        @JavascriptInterface
        fun queueNext(): String {
            val v = Store.queuePop() ?: return ""
            val id = v.optString("id")
            if (!VID.matches(id)) return ""
            main.post { this@MainActivity.toast("Phát tiếp từ hàng chờ: " + v.optString("title").take(40)) }
            return id
        }

        @JavascriptInterface
        fun isBg(): Boolean = bgNow

        @JavascriptInterface
        fun sleepDone() { main.post { sleepEnd = false; this@MainActivity.toast("Hết video — đã dừng như anh hẹn") } }

        @JavascriptInterface
        fun share(url: String, title: String) { main.post { shareText(url) } }

        /** Trang báo video bị khựng nhiều lần → coi như mạng yếu (ảnh xem trước nhẹ). */
        @JavascriptInterface
        fun setWeak(weak: Boolean) { stallWeak = weak; updateThumbs() }

        /** Lấy số lượt không thích (Return YouTube Dislike, số ước tính). */
        @JavascriptInterface
        fun fetchDislike(id: String) {
            if (!VID.matches(id)) return
            Thread {
                val n = try {
                    val c = URL("https://returnyoutubedislikeapi.com/votes?videoId=$id").openConnection() as HttpURLConnection
                    c.connectTimeout = 6000; c.readTimeout = 6000
                    val txt = c.inputStream.bufferedReader().use { it.readText() }
                    org.json.JSONObject(txt).optLong("dislikes", -1)
                } catch (_: Exception) { -1L }
                if (n >= 0) main.post { owner.evaluateJavascript("window.__vtaDislike&&__vtaDislike('$id',$n)", null) }
            }.start()
        }

        @JavascriptInterface
        fun castTv() { main.post { this@MainActivity.castToTv() } }

        @JavascriptInterface
        fun openMenu() { main.post { this@MainActivity.openMenu() } }

        @JavascriptInterface
        fun openWeb() { main.post { this@MainActivity.openWeb() } }

        @JavascriptInterface
        fun toast(t: String) { main.post { this@MainActivity.toast(t) } }
    }
}
