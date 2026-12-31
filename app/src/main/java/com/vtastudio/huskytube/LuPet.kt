package com.vtastudio.huskytube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Lu (chó vàng trong game Lu Troll) chạy lung tung trong app.
 * Cùng bộ hình và nhịp đứng yên như game: gãi đầu → ngó → giơ chân đái → lặp lại.
 * Chạm: nhảy. Kéo: xách Lu lên (mặt hoảng), thả ra thì rơi xuống. Giữ lâu: hỏi ẩn Lu.
 *
 * Cho nhẹ máy: chỉ là một ô nhỏ cỡ con chó, di chuyển bằng translation (không đo lại bố cục),
 * chỉ vẽ lại khi đổi khung hình, đứng yên thì chạy ~30 khung/giây, app ở nền thì dừng hẳn.
 */
@SuppressLint("ViewConstructor")
class LuPet(ctx: Context, private val onLongPress: () -> Unit) : View(ctx) {

    private class Anim(val y: Int, val w: Int, val h: Int, val n: Int, val ax: Float, val ay: Float)

    // Toạ độ từng hàng trong lu-anim.png, lấy y nguyên từ game Lu Troll (LUA)
    private val anims = mapOf(
        "idle" to Anim(0, 47, 40, 31, 23.1f, 37.3f),
        "look" to Anim(40, 55, 41, 46, 29.3f, 38.6f),
        "run" to Anim(81, 47, 39, 31, 22.9f, 37.3f),
        "jump" to Anim(120, 56, 48, 31, 27.5f, 44f),
        "dead" to Anim(168, 59, 46, 31, 26.5f, 41.8f),
        "scratch" to Anim(214, 50, 39, 46, 25.6f, 37.1f),
        "pee" to Anim(253, 54, 44, 46, 27.5f, 42.1f)
    )

    // Nhịp đứng yên giống game (giây): gãi đầu, ngó, đái, rồi lặp lại sau 14 giây
    private val scratchA = 1.5f; private val scratchB = 4.57f
    private val lookA = 5.5f; private val lookB = 8.57f
    private val peeA = 9.5f; private val peeStream = 10.67f; private val peeB = 12.57f
    private val idleLoop = 14f

    private val sheet: Bitmap? = try {
        context.assets.open("lu-anim.png").use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inScaled = false }) }
    } catch (_: Exception) { null }
    private val paint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }   // giữ nét pixel
    private val src = Rect()
    private val dst = RectF()

    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Float) = v * density
    private val s = dp(54f) / 40f                       // 1 điểm ảnh của Lu = s điểm ảnh màn hình
    private val vw = (64 * s).roundToInt()
    private val vh = (52 * s).roundToInt()

    private var mode = "idle"
    private var modeT = 0f
    private var idleFor = 5f
    private var anim = "idle"
    private var animT = 0f
    private var frame = -1
    private var face = 1
    private var drawnFace = 1
    private var x = -1f
    private var y = 0f
    private var vx = 0f
    private var vy = 0f
    private var target = 0f
    private var zoomLegs = 0
    private var peed = false

    private var running = false
    private var last = 0L
    private val cb = Choreographer.FrameCallback { step(it) }

    init {
        layoutParams = FrameLayout.LayoutParams(vw, vh)
        contentDescription = "Lu"
        isClickable = true
    }

    // ------------------------------------------------------------ bật / dừng
    fun start() {
        if (running || sheet == null) return
        running = true; last = 0L
        Choreographer.getInstance().postFrameCallback(cb)
    }

    fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(cb)
    }

    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }

    private fun moving() = mode != "idle"

    private fun step(now: Long) {
        if (!running) return
        val dt = if (last == 0L) 0.016f else ((now - last) / 1e9f).coerceIn(0f, 0.06f)
        last = now
        update(dt)
        // đang chạy/nhảy: mượt theo màn hình; đứng yên: ~30 khung/giây là đủ, đỡ tốn pin
        if (moving()) Choreographer.getInstance().postFrameCallback(cb)
        else Choreographer.getInstance().postFrameCallbackDelayed(cb, 28)
    }

    // ------------------------------------------------------------ hành vi
    private fun floorY(): Float {
        val p = parent as? View ?: return 0f
        return p.height - dp(60f)                        // đứng trên thanh menu dưới của YouTube
    }

    private fun toIdle() {
        mode = "idle"; modeT = 0f; peed = false
        idleFor = 3f + Random.nextFloat() * 13f            // có khi đứng chơi lâu tới lúc giơ chân đái
        vx = 0f; vy = 0f
    }

    private fun pickNext() {
        val p = parent as? View ?: return
        val minX = vw / 2f; val maxX = p.width - vw / 2f
        val r = Random.nextFloat()
        when {
            r < 0.55f -> {                                 // đi dạo tới chỗ khác
                var tx: Float
                var tries = 0
                do { tx = minX + Random.nextFloat() * (maxX - minX); tries++ } while (abs(tx - x) < dp(80f) && tries < 5)
                target = tx; mode = "walk"
            }
            r < 0.72f -> {                                 // chạy vòng vòng (zoomies) qua lại cả màn hình
                zoomLegs = 2 + Random.nextInt(2)
                target = if (x < p.width / 2f) maxX else minX
                mode = "zoom"
            }
            r < 0.88f -> jump(face * dp(70f))
            else -> toIdle()
        }
        modeT = 0f
    }

    /** Chạy vòng vòng qua lại cả màn hình vài lượt. */
    fun zoomies() {
        val p = parent as? View ?: return
        zoomLegs = 3
        target = if (x < p.width / 2f) p.width - vw / 2f else vw / 2f
        mode = "zoom"; modeT = 0f
    }

    private fun jump(side: Float) {
        mode = "jump"; modeT = 0f
        vy = -dp(560f); vx = side
    }

    private fun idlePose(t: Float): Pair<String, Float> {
        val k = t % idleLoop
        return when {
            k >= scratchA && k < scratchB -> "scratch" to (k - scratchA)
            k >= lookA && k < lookB -> "look" to (k - lookA)
            k >= peeA && k < peeB -> "pee" to (k - peeA)
            else -> "idle" to t
        }
    }

    private fun update(dt: Float) {
        val p = parent as? View ?: return
        if (p.width == 0) return
        val floor = floorY()
        val minX = vw / 2f; val maxX = p.width - vw / 2f
        if (x < 0) { x = p.width * 0.78f; y = floor; toIdle() }
        x = x.coerceIn(minX, maxX.coerceAtLeast(minX))

        modeT += dt
        var want: String
        var wantT: Float
        var fps = 30f
        when (mode) {
            "idle" -> {
                y = floor
                val k = modeT % idleLoop
                val pose = idlePose(modeT)
                want = pose.first; wantT = pose.second
                if (!peed && k >= peeStream && k < peeB) { peed = true; puddle() }
                if (k < peeStream) peed = false
                val inPee = k >= peeA && k < peeB
                if (modeT >= idleFor && !inPee) pickNext()
            }
            "walk", "zoom" -> {
                y = floor
                val zoom = mode == "zoom"
                val sp = dp(if (zoom) 270f else 85f)
                val d = target - x
                face = if (d >= 0) 1 else -1
                val stepX = sp * dt
                if (abs(d) <= stepX) {
                    x = target
                    if (zoom && zoomLegs > 0) { zoomLegs--; target = if (target > p.width / 2f) minX else maxX }
                    else toIdle()
                } else x += face * stepX
                want = "run"; wantT = animT + dt; fps = if (zoom) 48f else 30f
            }
            "jump", "fall" -> {
                vy += dp(1700f) * dt
                y += vy * dt
                x = (x + vx * dt).coerceIn(minX, maxX)
                if (vx != 0f) face = if (vx > 0) 1 else -1
                want = "jump"
                // khung nhảy chạy theo vận tốc: đang bay lên là nửa đầu bộ hình, rơi xuống là nửa sau
                wantT = ((vy + dp(560f)) / dp(1120f)).coerceIn(0f, 0.999f)
                if (y >= floor && vy > 0) { y = floor; toIdle() }
            }
            else -> { want = "dead"; wantT = animT + dt }    // đang bị xách lên
        }

        if (want != anim) anim = want
        animT = wantT
        val a = anims[anim] ?: return
        val f = if (mode == "jump" || mode == "fall") (animT * a.n).toInt().coerceIn(0, a.n - 1)
        else (animT * fps).toInt() % a.n
        if (f != frame || face != drawnFace) { frame = f; drawnFace = face; invalidate() }
        translationX = x - vw / 2f
        translationY = y - vh
    }

    /** Vũng nước nhỏ sau đuôi Lu, mờ dần rồi biến mất. */
    private fun puddle() {
        val p = parent as? FrameLayout ?: return
        val w = dp(22f).roundToInt(); val h = dp(6f).roundToInt()
        val v = View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xAAF2D13A.toInt()) }
            layoutParams = FrameLayout.LayoutParams(w, h)
            translationX = x - face * vw * 0.3f - w / 2f
            translationY = floorY() - h / 2f
            alpha = 0f
        }
        p.addView(v, p.indexOfChild(this).coerceAtLeast(0))
        v.animate().alpha(1f).setDuration(1200).withEndAction {
            v.animate().alpha(0f).setStartDelay(3500).setDuration(1500).withEndAction { p.removeView(v) }.start()
        }.start()
    }

    // ------------------------------------------------------------ vẽ
    override fun onDraw(c: Canvas) {
        val b = sheet ?: return
        val a = anims[anim] ?: return
        val f = frame.coerceIn(0, a.n - 1)
        src.set(f * a.w, a.y, f * a.w + a.w, a.y + a.h)
        val fx = vw / 2f; val fy = vh - s
        dst.set(fx - a.ax * s, fy - a.ay * s, fx + (a.w - a.ax) * s, fy + (a.h - a.ay) * s)
        if (drawnFace < 0) { c.save(); c.scale(-1f, 1f, fx, 0f) }
        c.drawBitmap(b, src, dst, paint)
        if (drawnFace < 0) c.restore()
    }

    // ------------------------------------------------------------ chạm
    private var downX = 0f; private var downY = 0f
    private var dragged = false; private var longFired = false
    private val pLoc = IntArray(2)
    private val longRun = Runnable { longFired = true; onLongPress() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; dragged = false; longFired = false
                (parent as? View)?.getLocationOnScreen(pLoc)
                postDelayed(longRun, 650)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragged && (abs(e.rawX - downX) > dp(10f) || abs(e.rawY - downY) > dp(10f))) {
                    dragged = true; removeCallbacks(longRun)
                    mode = "drag"; modeT = 0f
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragged) {
                    x = e.rawX - pLoc[0]
                    y = (e.rawY - pLoc[1] + vh * 0.45f).coerceAtMost(floorY())
                    translationX = x - vw / 2f; translationY = y - vh
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRun)
                when {
                    dragged -> { mode = "fall"; modeT = 0f; vx = 0f; vy = 0f }
                    !longFired && e.actionMasked == MotionEvent.ACTION_UP -> jump(0f)    // chạm: nhảy cẫng lên
                }
            }
        }
        return true
    }
}
