package com.siso.browser

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog

/** Chọn và nhớ giao diện SISO OS mặc định: "ask" (hỏi mỗi lần), "pc" hoặc "pe". */
object OsDefault {
    private fun sp(c: Context) = c.getSharedPreferences("siso_os_default", Context.MODE_PRIVATE)

    fun get(c: Context): String = sp(c).getString("mode", "ask") ?: "ask"

    fun label(m: String) = when (m) {
        "pc" -> "PC (máy tính)"
        "pe" -> "PE (điện thoại)"
        else -> "Hỏi mỗi lần"
    }

    fun start(c: Context, mode: String) {
        c.startActivity(Intent(c, OsActivity::class.java).putExtra(OsActivity.EXTRA_MODE, mode))
    }

    fun pickDefault(c: Context, after: (() -> Unit)? = null) {
        val modes = arrayOf("ask", "pc", "pe")
        AlertDialog.Builder(c)
            .setTitle("Giao diện SISO OS mặc định")
            .setSingleChoiceItems(modes.map { label(it) }.toTypedArray(), modes.indexOf(get(c))) { d, w ->
                sp(c).edit().putString("mode", modes[w]).apply()
                d.dismiss()
                after?.invoke()
            }
            .setNegativeButton("Đóng", null)
            .show()
    }

    /** ask = true: luôn hiện bảng chọn; false: mở thẳng giao diện mặc định (nếu đã đặt). */
    fun open(c: Context, ask: Boolean) {
        val d = get(c)
        if (!ask && d != "ask") { start(c, d); return }
        val mark = { m: String -> if (get(c) == m) "  (mặc định)" else "" }
        AlertDialog.Builder(c)
            .setTitle("SISO OS")
            .setItems(arrayOf(
                "PC  -  bản máy tính (giao diện desktop)" + mark("pc"),
                "PE  -  bản điện thoại (launcher thật)" + mark("pe"),
                "Đặt giao diện mặc định..."
            )) { _, w ->
                when (w) { 0 -> start(c, "pc"); 1 -> start(c, "pe"); else -> pickDefault(c) }
            }
            .setNegativeButton("Hủy", null)
            .show()
    }
}
