package com.siso.browser

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Trợ lý AI dùng chung cho toàn Siso Browser (gọi Claude qua khóa API người dùng tự nhập, lưu trên máy). */
object Ai {
    const val DEFAULT_MODEL = "claude-sonnet-5-5"
    const val SYS = "Bạn là trợ lý AI tích hợp trong Siso Browser. Trả lời bằng tiếng Việt, ngắn gọn, rõ ràng, đi thẳng vào ý chính. Code đặt trong khối ```."
    private val ui = Handler(Looper.getMainLooper())

    private fun sp(c: Context) = c.getSharedPreferences("siso_ai", Context.MODE_PRIVATE)
    fun key(c: Context): String = sp(c).getString("key", "") ?: ""
    fun hasKey(c: Context): Boolean = key(c).isNotBlank()
    fun model(c: Context): String {
        val m = sp(c).getString("model", "") ?: ""
        return if (m.isBlank()) DEFAULT_MODEL else m
    }

    /** Gọi API ở luồng nền, trả kết quả về luồng giao diện. */
    fun chat(c: Context, system: String, messages: JSONArray, done: (Boolean, String) -> Unit) {
        val app = c.applicationContext
        val k = key(app)
        val m = model(app)
        if (k.isBlank()) { done(false, "Chưa có khóa API. Vào Cài đặt → Trợ lý AI để nhập."); return }
        Thread {
            var ok = false
            var out = ""
            try {
                val body = JSONObject().put("model", m).put("max_tokens", 2048).put("system", system).put("messages", messages)
                val con = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
                con.requestMethod = "POST"
                con.connectTimeout = 20000
                con.readTimeout = 90000
                con.doOutput = true
                con.setRequestProperty("content-type", "application/json")
                con.setRequestProperty("x-api-key", k)
                con.setRequestProperty("anthropic-version", "2023-06-01")
                con.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = con.responseCode
                val stream = if (code in 200..299) con.inputStream else con.errorStream
                val txt = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                if (code in 200..299) {
                    val arr = JSONObject(txt).optJSONArray("content") ?: JSONArray()
                    val sb = StringBuilder()
                    for (i in 0 until arr.length()) {
                        val b = arr.getJSONObject(i)
                        if (b.optString("type") == "text") sb.append(b.optString("text"))
                    }
                    out = if (sb.isBlank()) "(AI không trả lời)" else sb.toString()
                    ok = true
                } else {
                    val msg = try { JSONObject(txt).getJSONObject("error").getString("message") } catch (e: Exception) { txt.take(200) }
                    out = when (code) {
                        401 -> "Khóa API không đúng hoặc đã bị thu hồi."
                        429 -> "Đang bị giới hạn tốc độ, thử lại sau ít phút."
                        else -> "Lỗi $code: $msg"
                    }
                }
            } catch (e: Exception) {
                out = "Không kết nối được: " + (e.message ?: e.javaClass.simpleName)
            }
            val r = out
            val o = ok
            ui.post { done(o, r) }
        }.start()
    }

    /** Cho các trang HTML (Launcher, Siso Code, Studio) gọi AI qua cầu JavaScript. */
    fun bridgeChat(a: Activity, web: WebView, id: Int, system: String, msgs: String) {
        val arr = try { JSONArray(msgs) } catch (e: Exception) { JSONArray() }
        val sys = if (system.isBlank()) SYS else system
        chat(a, sys, arr) { ok, text ->
            web.evaluateJavascript("window.__aiDone&&window.__aiDone($id,$ok,${JSONObject.quote(text)})", null)
        }
    }

    fun keyDialog(a: Activity, after: (() -> Unit)? = null) {
        val pad = (20 * a.resources.displayMetrics.density).toInt()
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(pad, pad / 2, pad, 0)
        val tip = TextView(a)
        tip.text = "Dán khóa API Anthropic (lấy ở console.anthropic.com). Khóa chỉ lưu trên máy này và chỉ được gửi tới api.anthropic.com."
        tip.textSize = 13f
        val k = EditText(a)
        k.hint = "sk-ant-..."
        k.setSingleLine()
        k.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        k.setText(key(a))
        val m = EditText(a)
        m.hint = "Mô hình (để trống = $DEFAULT_MODEL)"
        m.setSingleLine()
        m.setText(sp(a).getString("model", "") ?: "")
        box.addView(tip)
        box.addView(k)
        box.addView(m)
        android.app.AlertDialog.Builder(a)
            .setTitle("Trợ lý AI")
            .setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                sp(a).edit().putString("key", k.text.toString().trim()).putString("model", m.text.toString().trim()).apply()
                after?.invoke()
            }
            .setNegativeButton("Hủy", null)
            .setNeutralButton("Xóa khóa") { _, _ -> sp(a).edit().remove("key").apply() }
            .show()
    }

    /** Hộp chat AI toàn màn hình (dùng cho trình duyệt và terminal). ctxText = nội dung đang xem, chips = câu hỏi gợi ý. */
    fun showChat(a: Activity, title: String, ctxText: String?, chips: List<String>, first: String?) {
        val dark = SisoTheme.dark(a)
        val density = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val bg = if (dark) 0xFF141A2B.toInt() else 0xFFFFFFFF.toInt()
        val fg = if (dark) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val card = if (dark) 0xFF232C47.toInt() else 0xFFF0EEFB.toInt()
        val accent = try { Color.parseColor(SisoTheme.accentHex(a)) } catch (e: Exception) { 0xFF6E5BFF.toInt() }

        val d = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true
        root.setBackgroundColor(bg)

        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16), dp(10), dp(8), dp(10))
        val ttl = TextView(a)
        ttl.text = "✦ $title"
        ttl.textSize = 17f
        ttl.setTextColor(fg)
        ttl.setTypeface(ttl.typeface, android.graphics.Typeface.BOLD)
        head.addView(ttl, LinearLayout.LayoutParams(0, -2, 1f))
        fun hbtn(t: String, f: () -> Unit): TextView {
            val b = TextView(a)
            b.text = t
            b.textSize = 18f
            b.setTextColor(fg)
            b.gravity = Gravity.CENTER
            b.setPadding(dp(12), dp(6), dp(12), dp(6))
            b.setOnClickListener { f() }
            return b
        }
        head.addView(hbtn("⚙︎") { keyDialog(a) })
        head.addView(hbtn("✕") { d.dismiss() })
        root.addView(head, LinearLayout.LayoutParams(-1, -2))

        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(12), dp(4), dp(12), dp(12))
        val sv = ScrollView(a)
        sv.addView(list)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1f))

        fun bubble(text: String, mine: Boolean): TextView {
            val tv = TextView(a)
            tv.text = text
            tv.textSize = 15f
            tv.setTextColor(if (mine) Color.WHITE else fg)
            tv.setTextIsSelectable(true)
            val g = GradientDrawable()
            g.cornerRadius = dp(16).toFloat()
            g.setColor(if (mine) accent else card)
            tv.background = g
            tv.setPadding(dp(14), dp(10), dp(14), dp(10))
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.topMargin = dp(8)
            lp.gravity = if (mine) Gravity.END else Gravity.START
            if (mine) lp.leftMargin = dp(48) else lp.rightMargin = dp(32)
            list.addView(tv, lp)
            sv.post { sv.fullScroll(View.FOCUS_DOWN) }
            return tv
        }

        val hist = JSONArray()
        val sys = SYS + (if (!ctxText.isNullOrBlank()) "\n\nNgữ cảnh người dùng đang xem:\n" + ctxText.take(14000) else "")
        var busy = false
        fun send(q: String) {
            if (busy || q.isBlank()) return
            if (!hasKey(a)) { keyDialog(a) { }; bubble("Chưa có khóa API. Nhập khóa ở hộp vừa hiện rồi hỏi lại.", false); return }
            busy = true
            bubble(q, true)
            hist.put(JSONObject().put("role", "user").put("content", q))
            val wait = bubble("…", false)
            chat(a, sys, hist) { ok, text ->
                busy = false
                wait.text = text
                if (ok) hist.put(JSONObject().put("role", "assistant").put("content", text))
                else hist.remove(hist.length() - 1)
                sv.post { sv.fullScroll(View.FOCUS_DOWN) }
            }
        }

        if (chips.isNotEmpty()) {
            val row = LinearLayout(a)
            row.orientation = LinearLayout.HORIZONTAL
            row.setPadding(dp(8), dp(4), dp(8), dp(4))
            for (c in chips) {
                val t = TextView(a)
                t.text = c
                t.textSize = 13f
                t.setTextColor(fg)
                val g = GradientDrawable()
                g.cornerRadius = dp(99).toFloat()
                g.setColor(card)
                t.background = g
                t.setPadding(dp(12), dp(7), dp(12), dp(7))
                t.setOnClickListener { send(c) }
                val lp = LinearLayout.LayoutParams(-2, -2)
                lp.setMargins(dp(4), 0, dp(4), 0)
                row.addView(t, lp)
            }
            val hs = HorizontalScrollView(a)
            hs.isHorizontalScrollBarEnabled = false
            hs.addView(row)
            root.addView(hs, LinearLayout.LayoutParams(-1, -2))
        }

        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(10), dp(6), dp(10), dp(10))
        val et = EditText(a)
        et.hint = "Hỏi AI…"
        et.setTextColor(fg)
        et.setHintTextColor(0x88888888.toInt())
        et.maxLines = 4
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val eg = GradientDrawable()
        eg.cornerRadius = dp(22).toFloat()
        eg.setColor(card)
        et.background = eg
        et.setPadding(dp(16), dp(10), dp(16), dp(10))
        bar.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        val sb = TextView(a)
        sb.text = "➤"
        sb.textSize = 20f
        sb.setTextColor(Color.WHITE)
        sb.gravity = Gravity.CENTER
        val sg = GradientDrawable()
        sg.shape = GradientDrawable.OVAL
        sg.setColor(accent)
        sb.background = sg
        sb.setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isNotEmpty()) { et.setText(""); send(q) }
        }
        val slp = LinearLayout.LayoutParams(dp(44), dp(44))
        slp.leftMargin = dp(8)
        bar.addView(sb, slp)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))

        d.setContentView(root)
        d.window?.setLayout(-1, -1)
        d.show()
        if (!first.isNullOrBlank()) send(first)
    }
}
