package com.siso.browser

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import androidx.core.view.WindowInsetsControllerCompat

/** Màu dùng chung: các màn phụ (Studio, Trình code) theo đúng chủ đề sáng/tối và màu nhấn của trình duyệt. */
object SisoTheme {
    private fun p(c: Context) = c.getSharedPreferences("siso", Context.MODE_PRIVATE)

    fun dark(c: Context): Boolean = when (p(c).getInt("night", 1)) {
        1 -> false
        2 -> true
        else -> (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun accent(c: Context): Int {
        val i = p(c).getInt("accent", 1).coerceIn(0, MainActivity.ACCENTS.size - 1)
        return if (i == 0) (if (dark(c)) 0xFF8FA3C7.toInt() else 0xFF2A3350.toInt()) else MainActivity.ACCENTS[i]
    }

    fun accentHex(c: Context): String = String.format("#%06X", accent(c) and 0xFFFFFF)

    fun bg(dark: Boolean): Int = if (dark) 0xFF0F1117.toInt() else 0xFFF4F5F9.toInt()

    fun applyBars(a: Activity, dark: Boolean) {
        a.window.statusBarColor = if (dark) 0xFF1D2130.toInt() else 0xFFEEF0F6.toInt()
        a.window.navigationBarColor = bg(dark)
        val ctl = WindowInsetsControllerCompat(a.window, a.window.decorView)
        ctl.isAppearanceLightStatusBars = !dark
        ctl.isAppearanceLightNavigationBars = !dark
        a.window.decorView.setBackgroundColor(bg(dark))
    }
}
