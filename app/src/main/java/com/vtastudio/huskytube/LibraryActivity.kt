package com.vtastudio.huskytube

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

/**
 * Thư viện riêng của HuskyTube (không cần đăng nhập): kênh theo dõi, hàng chờ,
 * danh sách phát, lịch sử, danh sách chặn. Giao diện là trang assets/library.html.
 */
class LibraryActivity : Activity() {
    private lateinit var web: WebView
    private val main = Handler(Looper.getMainLooper())

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeUtil.apply(this)
        super.onCreate(savedInstanceState)
        Store.init(this)
        web = WebView(this)
        web.setBackgroundColor(if (ThemeUtil.isDark(this)) Color.parseColor("#0F0F0F") else Color.WHITE)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Lib(), "LIB")
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest) = true
        }
        web.webChromeClient = WebChromeClient()   // cho hộp hỏi "Xoá hết?" hiện lên
        setContentView(web)
        val tab = intent.getStringExtra("tab") ?: "feed"
        web.loadUrl("file:///android_asset/library.html?dark=${ThemeUtil.isDark(this)}&tab=$tab")
    }

    override fun onResume() {
        super.onResume()
        web.evaluateJavascript("window.refresh&&refresh()", null)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        web.destroy()
        super.onDestroy()
    }

    private fun openVideo(id: String) {
        startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
            .setData(Uri.parse("https://m.youtube.com/watch?v=$id")))
        finish()
    }

    inner class Lib {
        @JavascriptInterface fun data(key: String): String = Store.json(key)

        @JavascriptInterface fun feed(force: Boolean) {
            Thread {
                val r = try { Feed.load(force).toString() } catch (_: Exception) { "[]" }
                main.post { if (!isDestroyed) web.evaluateJavascript("window.onFeed&&onFeed($r)", null) }
            }.start()
        }

        @JavascriptInterface fun play(id: String) { if (id.length == 11) main.post { openVideo(id) } }

        /** Phát cả danh sách: video đầu mở ngay, còn lại vào hàng chờ. */
        @JavascriptInterface fun playList(name: String) {
            val a = Store.listGet(name)
            if (a.length() == 0) return
            val rest = JSONArray()
            for (i in 1 until a.length()) rest.put(a.opt(i))
            Store.queueSet(rest)
            val first = a.optJSONObject(0)?.optString("id") ?: return
            main.post { openVideo(first) }
        }

        /** Phát hàng chờ từ đầu. */
        @JavascriptInterface fun playQueue() {
            val v = Store.queuePop() ?: return
            main.post { openVideo(v.optString("id")) }
        }

        @JavascriptInterface fun toQueue(json: String) {
            val ok = try { Store.queueAdd(JSONObject(json)) } catch (_: Exception) { false }
            toast(if (ok) "Đã thêm vào hàng chờ" else "Video đã có trong hàng chờ")
        }

        @JavascriptInterface fun remove(key: String, id: String) = Store.remove(key, id)
        @JavascriptInterface fun clear(key: String) = Store.clear(key)
        @JavascriptInterface fun listRemoveItem(name: String, id: String) = Store.listRemoveItem(name, id)
        @JavascriptInterface fun listDelete(name: String) = Store.listDelete(name)
        @JavascriptInterface fun unfollow(ch: String) = Store.unfollow(ch)
        @JavascriptInterface fun blockAdd(type: String, v: String) = Store.blockAdd(type, v)
        @JavascriptInterface fun blockRemove(type: String, v: String) = Store.blockRemove(type, v)
        @JavascriptInterface fun close() { main.post { finish() } }
        @JavascriptInterface fun toast(t: String) { main.post { Toast.makeText(this@LibraryActivity, t, Toast.LENGTH_SHORT).show() } }
    }
}
