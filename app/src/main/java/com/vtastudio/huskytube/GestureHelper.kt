package com.vtastudio.huskytube

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Vuốt trên video: nửa trái lên/xuống = độ sáng, nửa phải = âm lượng, vuốt ngang = tua.
 * zone() trả về vùng video (toạ độ cửa sổ) hoặc null nếu không bật cử chỉ.
 */
class GestureHelper(
    private val act: Activity,
    private val root: FrameLayout,
    private val zone: () -> Rect?,
    private val onSeek: (Int) -> Unit,
    private val inline: () -> Boolean = { false },     // video đang nằm trong trang (chưa toàn màn hình)
    private val onMinimize: () -> Unit = {}
) {
    private val main = Handler(Looper.getMainLooper())
    private val d = act.resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()

    val hud = TextView(act).apply {
        setTextColor(Color.WHITE)
        textSize = 22f
        setPadding(dp(22), dp(12), dp(22), dp(12))
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xAA000000.toInt()) }
        visibility = View.GONE
        elevation = dp(8).toFloat()
    }

    init { root.addView(hud, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }

    private var sx = 0f
    private var sy = 0f
    private var mode = -1     // 0 chưa rõ, 1 sáng, 2 âm lượng, 3 tua, 4 kéo xuống thu nhỏ, -1 bỏ qua
    private var mini = false
    private var base = 0f
    private var seek = 0
    private var z = Rect()
    private val hide = Runnable { hud.visibility = View.GONE }

    fun bringToFront() = hud.bringToFront()

    fun handle(ev: MotionEvent, sup: (MotionEvent) -> Boolean): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val zz = zone()
                mode = if (zz != null && zz.contains(ev.x.toInt(), ev.y.toInt()) &&
                    ev.y > dp(40) && ev.y < root.height - dp(40)) 0 else -1
                sx = ev.x; sy = ev.y; z = zz ?: Rect()
                mini = mode == 0 && inline()
            }
            MotionEvent.ACTION_MOVE -> if (mode >= 0) {
                val dx = ev.x - sx
                val dy = ev.y - sy
                if (mode == 0 && mini && (abs(dx) > dp(18) || abs(dy) > dp(18))) {
                    // Video trong trang: chỉ kéo xuống để thu nhỏ (giống app gốc), hướng khác để YouTube tự xử lý
                    if (dy > 0 && abs(dy) > abs(dx)) {
                        mode = 4
                        val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                        sup(c); c.recycle()
                    } else mode = -1
                }
                if (mode == 4) {
                    if (dy > dp(70)) show("⤵  Thả tay để thu nhỏ") else show("⤵")
                    return true
                }
                if (mode == 0 && (abs(dx) > dp(18) || abs(dy) > dp(18))) {
                    mode = if (abs(dy) > abs(dx)) (if (sx < z.centerX()) 1 else 2) else 3
                    base = when (mode) { 1 -> brightness(); 2 -> volume().toFloat(); else -> 0f }
                    val c = MotionEvent.obtain(ev); c.action = MotionEvent.ACTION_CANCEL
                    sup(c); c.recycle()
                }
                if (mode > 0) { apply(dx, dy); return true }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (mode > 0) {
                if (mode == 3 && seek != 0) onSeek(seek)
                if (mode == 4 && ev.actionMasked == MotionEvent.ACTION_UP && ev.y - sy > dp(70)) onMinimize()
                mode = -1; seek = 0
                main.removeCallbacks(hide); main.postDelayed(hide, 600)
                return true
            } else mode = -1
        }
        return sup(ev)
    }

    private fun apply(dx: Float, dy: Float) {
        val h = z.height().coerceAtLeast(dp(150)).toFloat()
        when (mode) {
            1 -> {
                val v = (base - dy / h).coerceIn(0.01f, 1f)
                act.window.attributes = act.window.attributes.apply { screenBrightness = v }
                show("☀  ${(v * 100).roundToInt()}%")
            }
            2 -> {
                val am = act.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val v = (base - dy / h * max).roundToInt().coerceIn(0, max)
                if (v != am.getStreamVolume(AudioManager.STREAM_MUSIC)) am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0)
                show((if (v == 0) "🔇" else "🔊") + "  ${v * 100 / max}%")
            }
            3 -> {
                seek = (dx / z.width().coerceAtLeast(1) * 120).roundToInt()
                show((if (seek >= 0) "⏩  +" else "⏪  ") + "${seek}s")
            }
        }
    }

    private fun brightness(): Float {
        val b = act.window.attributes.screenBrightness
        if (b >= 0) return b
        return try { Settings.System.getInt(act.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (_: Exception) { 0.5f }
    }

    private fun volume() =
        (act.getSystemService(Context.AUDIO_SERVICE) as AudioManager).getStreamVolume(AudioManager.STREAM_MUSIC)

    private fun show(t: String) {
        main.removeCallbacks(hide)
        hud.text = t
        hud.visibility = View.VISIBLE
    }
}
