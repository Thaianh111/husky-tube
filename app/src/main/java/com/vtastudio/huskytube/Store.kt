package com.vtastudio.huskytube

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * Dữ liệu lưu ngay trong máy, không cần đăng nhập:
 * kênh theo dõi, hàng chờ, danh sách phát, lịch sử xem, danh sách chặn.
 * Giữ sẵn trong bộ nhớ, ghi xuống máy kiểu không chờ (apply) để không làm khựng màn hình.
 */
object Store {
    private var p: SharedPreferences? = null
    private val cache = HashMap<String, Any>()
    private const val MAX_HISTORY = 300

    fun init(ctx: Context) {
        if (p == null) p = ctx.applicationContext.getSharedPreferences("husky_data", Context.MODE_PRIVATE)
    }

    @Synchronized
    private fun arr(key: String): JSONArray = cache.getOrPut(key) {
        try { JSONArray(p?.getString(key, "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
    } as JSONArray

    @Synchronized
    private fun obj(key: String): JSONObject = cache.getOrPut(key) {
        try { JSONObject(p?.getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
    } as JSONObject

    @Synchronized
    private fun save(key: String, v: Any) {
        cache[key] = v
        p?.edit()?.putString(key, v.toString())?.apply()
    }

    private fun indexOf(a: JSONArray, id: String, field: String = "id"): Int {
        for (i in 0 until a.length()) if (a.optJSONObject(i)?.optString(field) == id) return i
        return -1
    }

    private fun without(a: JSONArray, id: String, field: String = "id"): JSONArray {
        val n = JSONArray()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (o.optString(field) != id) n.put(o)
        }
        return n
    }

    fun video(id: String, title: String, author: String, ch: String): JSONObject =
        JSONObject().put("id", id).put("title", title).put("author", author).put("ch", ch)

    /** Chuỗi JSON để trang Thư viện đọc. */
    @Synchronized
    fun json(key: String): String = when (key) {
        "lists", "block" -> obj(key).toString()
        else -> arr(key).toString()
    }

    // ------------------------------------------------------------ hàng chờ
    @Synchronized
    fun queueAdd(v: JSONObject): Boolean {
        val a = arr("queue")
        if (indexOf(a, v.optString("id")) >= 0) return false
        a.put(v); save("queue", a); return true
    }

    @Synchronized
    fun queuePop(): JSONObject? {
        val a = arr("queue")
        if (a.length() == 0) return null
        val v = a.optJSONObject(0)
        val n = JSONArray()
        for (i in 1 until a.length()) n.put(a.opt(i))
        save("queue", n)
        return v
    }

    @Synchronized fun queueSize() = arr("queue").length()

    @Synchronized
    fun queueSet(a: JSONArray) = save("queue", a)

    @Synchronized
    fun remove(key: String, id: String) {
        if (key == "lists") return
        save(key, without(arr(key), id))
    }

    @Synchronized
    fun clear(key: String) = save(key, if (key == "lists" || key == "block") JSONObject() else JSONArray())

    // ------------------------------------------------------------ danh sách phát
    @Synchronized
    fun listNames(): List<String> = obj("lists").keys().asSequence().toList()

    @Synchronized
    fun listAdd(name: String, v: JSONObject) {
        val o = obj("lists")
        val a = o.optJSONArray(name) ?: JSONArray()
        if (indexOf(a, v.optString("id")) < 0) a.put(v)
        o.put(name, a); save("lists", o)
    }

    @Synchronized
    fun listGet(name: String): JSONArray = obj("lists").optJSONArray(name) ?: JSONArray()

    @Synchronized
    fun listRemoveItem(name: String, id: String) {
        val o = obj("lists")
        o.put(name, without(o.optJSONArray(name) ?: JSONArray(), id)); save("lists", o)
    }

    @Synchronized
    fun listDelete(name: String) {
        val o = obj("lists"); o.remove(name); save("lists", o)
    }

    // ------------------------------------------------------------ lịch sử + xem tiếp
    private var histDirty = false
    private var lastFlush = 0L

    /** Ghi lịch sử xuống máy (gọi khi rời app). */
    @Synchronized
    fun flush() {
        if (!histDirty) return
        histDirty = false; lastFlush = System.currentTimeMillis()
        p?.edit()?.putString("history", arr("history").toString())?.apply()
    }

    /** Cập nhật lịch sử trong bộ nhớ; chỉ ghi xuống máy mỗi phút một lần cho nhẹ. */
    @Synchronized
    fun progress(v: JSONObject) {
        val a = arr("history")
        val n = JSONArray().put(v)
        val id = v.optString("id")
        for (i in 0 until a.length()) {
            if (n.length() >= MAX_HISTORY) break
            val o = a.optJSONObject(i) ?: continue
            if (o.optString("id") != id) n.put(o)
        }
        cache["history"] = n
        histDirty = true
        if (System.currentTimeMillis() - lastFlush > 60_000) flush()
    }

    /** Giây đã xem lần trước (0 nếu chưa xem hoặc đã xem gần hết). */
    @Synchronized
    fun resumeAt(id: String): Double {
        val a = arr("history")
        val i = indexOf(a, id)
        if (i < 0) return 0.0
        val o = a.getJSONObject(i)
        val t = o.optDouble("t", 0.0)
        val d = o.optDouble("dur", 0.0)
        return if (t > 30 && (d <= 0 || t < d - 20)) t else 0.0
    }

    // ------------------------------------------------------------ kênh theo dõi
    @Synchronized
    fun channels(): JSONArray = arr("channels")

    @Synchronized
    fun following(ch: String) = ch.isNotEmpty() && indexOf(arr("channels"), ch) >= 0

    @Synchronized
    fun follow(ch: String, name: String) {
        val a = arr("channels")
        if (ch.isEmpty() || indexOf(a, ch) >= 0) return
        a.put(JSONObject().put("id", ch).put("name", name)); save("channels", a)
        Feed.invalidate()
    }

    @Synchronized
    fun unfollow(ch: String) { save("channels", without(arr("channels"), ch)); Feed.invalidate() }

    // ------------------------------------------------------------ chặn kênh / từ khoá
    @Synchronized
    fun blockAdd(type: String, value: String) {
        val v = value.trim()
        if (v.isEmpty()) return
        val o = obj("block")
        val a = o.optJSONArray(type) ?: JSONArray()
        for (i in 0 until a.length()) if (a.optString(i).equals(v, true)) return
        a.put(v); o.put(type, a); save("block", o)
    }

    @Synchronized
    fun blockRemove(type: String, value: String) {
        val o = obj("block")
        val a = o.optJSONArray(type) ?: return
        val n = JSONArray()
        for (i in 0 until a.length()) if (a.optString(i) != value) n.put(a.optString(i))
        o.put(type, n); save("block", o)
    }
}
