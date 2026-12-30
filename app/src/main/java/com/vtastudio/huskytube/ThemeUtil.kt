package com.vtastudio.huskytube

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.webkit.CookieManager

/** Giao diện sáng / tối cho cả app (0 = theo máy, 1 = sáng, 2 = tối). */
object ThemeUtil {
    private fun prefs(c: Context) = c.getSharedPreferences("husky", Context.MODE_PRIVATE)

    fun mode(c: Context) = prefs(c).getInt("theme", 0)

    fun isDark(c: Context): Boolean = when (mode(c)) {
        1 -> false
        2 -> true
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    /** Gọi trước super.onCreate() */
    fun apply(a: Activity) {
        a.setTheme(if (isDark(a)) R.style.AppTheme else R.style.AppTheme_Light)
        syncYoutube(a)
    }

    fun label(c: Context) = when (mode(c)) { 1 -> "Sáng"; 2 -> "Tối"; else -> "Theo máy" }

    /** Báo cho YouTube biết giao diện sáng/tối (cookie PREF f6). */
    fun syncYoutube(c: Context) {
        val dark: Boolean? = when (mode(c)) { 1 -> false; 2 -> true; else -> null }
        val cm = CookieManager.getInstance()
        val all = cm.getCookie("https://m.youtube.com") ?: ""
        val pref = all.split(";").map { it.trim() }.firstOrNull { it.startsWith("PREF=") }?.removePrefix("PREF=") ?: ""
        val parts = pref.split("&").filter { it.isNotBlank() && !it.startsWith("f6=") }.toMutableList()
        when (dark) { true -> parts.add("f6=400"); false -> parts.add("f6=80000"); null -> {} }
        if (parts.isEmpty() && pref.isEmpty()) return
        cm.setCookie("https://m.youtube.com", "PREF=${parts.joinToString("&")}; Domain=.youtube.com; Path=/; Max-Age=63072000; Secure")
        cm.flush()
    }

    fun pick(a: Activity) {
        AlertDialog.Builder(a, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Giao diện")
            .setSingleChoiceItems(arrayOf("Theo máy", "Sáng", "Tối"), mode(a)) { d, w ->
                prefs(a).edit().putInt("theme", w).commit()
                syncYoutube(a)
                d.dismiss()
                a.recreate()
            }.show()
    }
}
