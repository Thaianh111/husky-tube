package com.vtastudio.huskytube

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Video mới của các kênh theo dõi, lấy từ RSS công khai của YouTube (không cần đăng nhập). */
object Feed {
    @Volatile private var cache: JSONArray? = null
    @Volatile private var at = 0L

    fun invalidate() { at = 0L }

    /** Chạy ở luồng phụ. Kết quả giữ 20 phút. */
    fun load(force: Boolean): JSONArray {
        val c = cache
        if (!force && c != null && System.currentTimeMillis() - at < 20 * 60_000L) return c
        val chans = Store.channels()
        val pool = Executors.newFixedThreadPool(4)
        val jobs = (0 until chans.length()).mapNotNull { chans.optJSONObject(it) }.map { ch ->
            pool.submit(Callable { fetch(ch.optString("id"), ch.optString("name")) })
        }
        val all = ArrayList<JSONObject>()
        for (j in jobs) try { all.addAll(j.get(15, TimeUnit.SECONDS)) } catch (_: Exception) {}
        pool.shutdownNow()
        all.sortByDescending { it.optString("pub") }
        val out = JSONArray()
        all.take(150).forEach { out.put(it) }
        cache = out; at = System.currentTimeMillis()
        return out
    }

    private fun unesc(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")

    private fun tag(s: String, t: String) =
        Regex("<$t>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(s)?.groupValues?.get(1)?.trim() ?: ""

    private fun fetch(ch: String, name: String): List<JSONObject> {
        if (!ch.startsWith("UC")) return emptyList()
        val c = URL("https://www.youtube.com/feeds/videos.xml?channel_id=$ch").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 10000
        val xml = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        return xml.split("<entry>").drop(1).take(15).mapNotNull { e ->
            val id = tag(e, "yt:videoId")
            if (id.length != 11) null
            else JSONObject().put("id", id).put("title", unesc(tag(e, "title")))
                .put("author", unesc(tag(e, "name")).ifEmpty { name }).put("ch", ch)
                .put("pub", tag(e, "published"))
        }
    }
}
