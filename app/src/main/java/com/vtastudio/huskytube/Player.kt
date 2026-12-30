package com.vtastudio.huskytube

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.webkit.WebView
import java.lang.ref.WeakReference

/** Trang web nào đang phát nhạc/video → thông báo & màn hình khoá điều khiển trang đó. */
object Player {
    var target: WeakReference<WebView>? = null

    fun run(js: String) {
        val w = target?.get() ?: return
        w.post { w.evaluateJavascript(js, null) }
    }

    fun pipParams(ctx: Context, vw: Int, vh: Int, playing: Boolean, auto: Boolean): PictureInPictureParams? {
        if (Build.VERSION.SDK_INT < 26) return null
        var r = Rational(vw.coerceAtLeast(1), vh.coerceAtLeast(1))
        val f = r.toFloat()
        if (f > 2.39f) r = Rational(239, 100) else if (f < 0.42f) r = Rational(42, 100)
        val icon = Icon.createWithResource(ctx,
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        val pi = PendingIntent.getService(ctx, 9,
            Intent(ctx, PlaybackService::class.java).setAction(PlaybackService.A_TOGGLE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = PictureInPictureParams.Builder()
            .setAspectRatio(r)
            .setActions(listOf(RemoteAction(icon, if (playing) "Dừng" else "Phát", "Phát/Dừng", pi)))
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(auto)
            b.setSeamlessResizeEnabled(true)
        }
        return b.build()
    }

    fun startService(ctx: Context, title: String? = null) {
        if (PlaybackService.instance != null) return
        val i = Intent(ctx, PlaybackService::class.java)
        if (title != null) i.putExtra("title", title)
        try { if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i) } catch (_: Exception) {}
    }
}
