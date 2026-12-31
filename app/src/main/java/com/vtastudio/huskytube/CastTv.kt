package com.vtastudio.huskytube

import android.content.Context
import android.net.wifi.WifiManager
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Chiếu video lên tivi cùng Wi-Fi bằng DIAL — cùng cách app YouTube gốc mở video trên Smart TV
 * (Samsung, LG, Sony, Android TV, TCL, Chromecast...). Tivi tự phát bằng app YouTube của nó,
 * điện thoại chỉ gửi mã video và giây đang xem.
 */
object CastTv {
    data class Tv(val name: String, val appUrl: String)

    private const val ST = "urn:dial-multiscreen-org:service:dial:1"

    /** Dò tivi trong mạng (chạy ở luồng phụ, mất khoảng 3 giây). */
    fun discover(ctx: Context, timeoutMs: Long = 3000): List<Tv> {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("huskytube-dial").apply { setReferenceCounted(false) }
        val locations = LinkedHashSet<String>()
        try {
            lock.acquire()
            DatagramSocket().use { s ->
                s.soTimeout = 400
                val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\n" +
                    "MX: 2\r\nST: $ST\r\n\r\n").toByteArray()
                val group = InetAddress.getByName("239.255.255.250")
                repeat(3) { s.send(DatagramPacket(msg, msg.size, group, 1900)) }
                val buf = ByteArray(4096)
                val end = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < end) {
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val txt = String(p.data, 0, p.length)
                        Regex("(?im)^location:\\s*(\\S+)").find(txt)?.groupValues?.get(1)?.let { locations.add(it) }
                    } catch (_: SocketTimeoutException) {
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            try { lock.release() } catch (_: Exception) {}
        }
        return locations.mapNotNull { describe(it) }.distinctBy { it.appUrl }
    }

    private fun describe(location: String): Tv? = try {
        val c = URL(location).openConnection() as HttpURLConnection
        c.connectTimeout = 2500; c.readTimeout = 2500
        val app = c.getHeaderField("Application-URL")
        val body = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        if (app == null) null else {
            val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.trim()
                ?.replace("&amp;", "&")?.replace("&apos;", "'")?.replace("&quot;", "\"")
                ?.takeIf { it.isNotEmpty() } ?: (URL(location).host ?: "Tivi")
            Tv(name, app.trimEnd('/'))
        }
    } catch (_: Exception) { null }

    /** Mở video trên tivi. Trả về mã HTTP (200/201 là được), -1 nếu không kết nối được. */
    fun play(tv: Tv, videoId: String, seconds: Int): Int = try {
        val c = URL(tv.appUrl + "/YouTube").openConnection() as HttpURLConnection
        c.connectTimeout = 4000; c.readTimeout = 6000
        c.requestMethod = "POST"
        c.doOutput = true
        c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        val body = "v=$videoId&t=${seconds.coerceAtLeast(0)}"
        c.outputStream.use { it.write(body.toByteArray()) }
        val code = c.responseCode
        c.disconnect()
        code
    } catch (_: Exception) { -1 }
}
