package com.siso.browser

import android.app.TimePickerDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils
import androidx.core.widget.doAfterTextChanged
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Auto Click: 3 tab (Trang chủ / Kịch bản / Cài đặt) và màn hình Tùy chỉnh có xem trước.
 * Bấm BẮT ĐẦU để hiện thanh điều khiển nổi trên mọi ứng dụng.
 */
class ClickerActivity : AppCompatActivity() {

    private lateinit var st: ClickerStore
    private lateinit var scroll: ScrollView
    private lateinit var body: LinearLayout
    private lateinit var bottom: LinearLayout

    // Bảng màu theo chủ đề sáng/tối và màu nhấn của trình duyệt (SisoTheme); lazy vì cần context.
    private val dk by lazy { SisoTheme.dark(this) }
    private val accent by lazy { SisoTheme.accent(this) }
    private val bg by lazy { SisoTheme.bg(dk) }
    private val card by lazy { if (dk) 0xFF1D2130.toInt() else 0xFFFFFFFF.toInt() }
    private val sel by lazy { androidx.core.graphics.ColorUtils.blendARGB(card, accent, if (dk) 0.30f else 0.16f) }
    private val fg by lazy { if (dk) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt() }
    private val sub by lazy { if (dk) 0xFF9099B0.toInt() else 0xFF5C6378.toInt() }
    private val ink by lazy { if (androidx.core.graphics.ColorUtils.calculateLuminance(accent) > 0.5) 0xFF0F1117.toInt() else Color.WHITE }

    private var page = 0
    private var prevPage = 0
    private var cuTab = 0
    private var preview: ClickPreview? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        st = ClickerStore(this)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dk
            isAppearanceLightNavigationBars = !dk
        }
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL
        outer.setBackgroundColor(bg)
        outer.fitsSystemWindows = true
        scroll = ScrollView(this)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), dp(12), dp(16), dp(24))
        scroll.addView(body)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.VERTICAL
        bottom.setBackgroundColor(card)
        outer.addView(bottom, LinearLayout.LayoutParams(-1, -2))
        setContentView(outer)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (page == 3) { page = prevPage; build() }
                else { isEnabled = false; onBackPressedDispatcher.onBackPressed() }
            }
        })
        build()
    }

    override fun onResume() {
        super.onResume()
        if (page != 3) build()
    }

    // ---------------------------------------------------------------- tiện ích giao diện

    private fun cardBg(color: Int, stroke: Int = 0, radius: Int = 14): GradientDrawable {
        val g = GradientDrawable()
        g.cornerRadius = dp(radius).toFloat()
        g.setColor(color)
        if (stroke != 0) g.setStroke(dp(2), stroke)
        return g
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun put(parent: LinearLayout, v: View, top: Int = 8) {
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(top)
        parent.addView(v, lp)
    }

    private fun add(v: View, top: Int = 8) = put(body, v, top)

    private fun section(t: String) = add(text(t, 15f, accent, true), 20)

    private fun box(top: Int = 8): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(14), dp(12), dp(14), dp(12))
        c.background = cardBg(card)
        add(c, top)
        return c
    }

    private fun button(t: String, filled: Boolean, onClick: () -> Unit): TextView {
        val b = text(t, 14f, if (filled) ink else accent, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(16), dp(10), dp(16), dp(10))
        b.background = cardBg(if (filled) accent else sel, 0, 20)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun fmtTime(ms: Long) = SimpleDateFormat("HH:mm dd/MM", Locale.getDefault()).format(Date(ms))

    private fun build() {
        body.removeAllViews()
        bottom.removeAllViews()
        preview = null
        when (page) {
            0 -> home()
            1 -> scriptsPage()
            2 -> settingsPage()
            else -> customize()
        }
        if (page == 0) startBar()
        if (page != 3) nav()
    }

    private fun nav() {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        val items = arrayOf("⌂" to "Trang chủ", "☰" to "Kịch bản", "⚙︎" to "Cài đặt")
        items.forEachIndexed { i, item ->
            val col = if (page == i) accent else sub
            val v = LinearLayout(this)
            v.orientation = LinearLayout.VERTICAL
            v.gravity = Gravity.CENTER_HORIZONTAL
            v.setPadding(0, dp(8), 0, dp(8))
            v.addView(text(item.first, 20f, col), LinearLayout.LayoutParams(-2, -2))
            v.addView(text(item.second, 11f, col, page == i), LinearLayout.LayoutParams(-2, -2))
            v.setOnClickListener { page = i; build(); scroll.scrollTo(0, 0) }
            r.addView(v, LinearLayout.LayoutParams(0, -2, 1f))
        }
        bottom.addView(r)
    }

    private fun startBar() {
        val go = text("BẮT ĐẦU", 17f, ink, true)
        go.gravity = Gravity.CENTER
        go.setPadding(0, dp(14), 0, dp(14))
        go.background = cardBg(accent)
        go.setOnClickListener {
            val svc = ClickerService.inst
            if (svc == null) {
                toast("Hãy bật dịch vụ Siso Auto Click trong Trợ năng trước")
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                return@setOnClickListener
            }
            var name = st.current
            if (name.isBlank()) { name = "Kịch bản ${st.scripts().size + 1}"; st.current = name }
            svc.begin(name)
            if (st.str("autoApp", "").isBlank()) moveTaskToBack(true)
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.setMargins(dp(16), dp(8), dp(16), dp(8))
        bottom.addView(go, lp)
    }

    // ---------------------------------------------------------------- hàng cài đặt

    private fun num(parent: LinearLayout, label: String, key: String, def: Int) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.addView(text(label, 13f, fg), LinearLayout.LayoutParams(0, -2, 1f))
        val et = EditText(this)
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.setText(st.int(key, def).toString())
        et.setTextColor(fg)
        et.textSize = 14f
        et.gravity = Gravity.END
        et.doAfterTextChanged { st.putInt(key, it.toString().toIntOrNull() ?: def) }
        r.addView(et, LinearLayout.LayoutParams(dp(84), -2))
        put(parent, r, 4)
    }

    private fun sw(parent: LinearLayout, label: String, desc: String?, key: String, def: Boolean, help: String? = null) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.addView(text(label, 14f, fg))
        if (help != null) {
            val q = text("  ⓘ", 14f, accent, true)
            q.setOnClickListener { AlertDialog.Builder(this).setTitle(label).setMessage(help).setPositiveButton("Đã hiểu", null).show() }
            head.addView(q)
        }
        col.addView(head)
        if (desc != null) col.addView(text(desc, 11f, sub))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val s = SwitchCompat(this)
        s.isChecked = st.bool(key, def)
        s.thumbTintList = ColorStateList.valueOf(if (s.isChecked) accent else sub)
        s.setOnCheckedChangeListener { _, v ->
            st.putBool(key, v)
            s.thumbTintList = ColorStateList.valueOf(if (v) accent else sub)
        }
        r.addView(s)
        put(parent, r, 10)
    }

    private fun seek(parent: LinearLayout, label: String, key: String, min: Int, max: Int, def: Int, unit: String) {
        val v = st.int(key, def).coerceIn(min, max)
        val t = text("$label: $v$unit", 13f, fg)
        put(parent, t, 10)
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = v - min
        sb.progressTintList = ColorStateList.valueOf(accent)
        sb.thumbTintList = ColorStateList.valueOf(accent)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                st.putInt(key, p + min)
                t.text = "$label: ${p + min}$unit"
                preview?.invalidate()
            }
            override fun onStartTrackingTouch(s: SeekBar) { }
            override fun onStopTrackingTouch(s: SeekBar) { }
        })
        put(parent, sb, 0)
    }

    private fun tile(row: LinearLayout, icon: String, label: String, subText: String?, onClick: () -> Unit) {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.gravity = Gravity.CENTER_HORIZONTAL
        c.setPadding(dp(8), dp(14), dp(8), dp(14))
        c.background = cardBg(card)
        c.addView(text(icon, 24f, accent), LinearLayout.LayoutParams(-2, -2))
        val l = text(label, 13f, fg, true)
        l.gravity = Gravity.CENTER
        c.addView(l, LinearLayout.LayoutParams(-2, -2))
        if (subText != null) {
            val s = text(subText, 11f, sub)
            s.gravity = Gravity.CENTER
            c.addView(s, LinearLayout.LayoutParams(-2, -2))
        }
        c.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(0, -2, 1f)
        lp.setMargins(dp(4), 0, dp(4), 0)
        row.addView(c, lp)
    }

    // ---------------------------------------------------------------- trang chủ

    private fun home() {
        add(text("Auto Click", 24f, fg, true), 0)
        add(text("Nhấp, vuốt, nhấn giữ tự động trên mọi ứng dụng.", 13f, sub), 2)

        val svc = ClickerService.inst
        val on = svc != null
        val b = box(14)
        b.addView(text(if (on) "Dịch vụ Trợ năng: đang bật" else "Dịch vụ Trợ năng: chưa bật", 15f, if (on) 0xFF4ADE80.toInt() else 0xFFFBBF24.toInt(), true))
        if (!on) {
            b.addView(text("Mở Cài đặt Trợ năng, vào Ứng dụng đã cài đặt, chọn Siso Auto Click rồi bật. Dịch vụ chỉ dùng để gửi thao tác nhấp, vuốt do bạn đặt.", 12f, sub))
            put(b, button("Mở cài đặt Trợ năng", true) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, 10)
        }

        val rc = box(12)
        rc.addView(text("Cài đặt chạy", 15f, fg, true))
        rc.addView(text(runSummary(), 12f, sub))
        put(rc, button("Cài đặt", true) { runDialog() }, 10)

        section("Chế độ")
        val cur = st.int("mode", 0)
        for (i in Clk.MODE_NAMES.indices) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.setPadding(dp(14), dp(12), dp(14), dp(12))
            c.background = cardBg(if (i == cur) sel else card, if (i == cur) accent else 0)
            c.addView(text((if (i == cur) "✓ " else "") + Clk.MODE_NAMES[i], 15f, fg, true))
            c.addView(text(Clk.MODE_DESC[i], 12f, sub))
            val h = text("? Cách sử dụng", 12f, accent, true)
            h.gravity = Gravity.END
            h.setPadding(0, dp(8), 0, 0)
            h.setOnClickListener {
                AlertDialog.Builder(this).setTitle(Clk.MODE_NAMES[i]).setMessage(Clk.MODE_HELP[i])
                    .setPositiveButton("Đã hiểu", null).show()
            }
            c.addView(h, LinearLayout.LayoutParams(-1, -2))
            c.setOnClickListener { st.putInt("mode", i); build() }
            add(c, 8)
        }

        section("Tính năng")
        val r1 = LinearLayout(this)
        r1.orientation = LinearLayout.HORIZONTAL
        tile(r1, "✎", "Tùy chỉnh", "Giao diện thanh & điểm") { prevPage = page; page = 3; build(); scroll.scrollTo(0, 0) }
        tile(r1, "◷", "Kiểm tra CPS", "Đo tốc độ nhấp của bạn") { cpsTest() }
        add(r1, 4)
        val r2 = LinearLayout(this)
        r2.orientation = LinearLayout.HORIZONTAL
        val at = svc?.scheduledAt ?: 0L
        tile(r2, "◴", "Bắt đầu hẹn giờ", if (at > 0) "Lúc ${fmtTime(at)}" else "Chạy vào giờ đã đặt") { scheduleDialog() }
        val an = st.str("autoAppName", "")
        tile(r2, "▤", "Khởi động tự động", if (an.isNotBlank()) an else "Mở app rồi tự chạy") { pickApp() }
        add(r2, 8)

        section("Cài đặt cao cấp")
        val adv = box(8)
        sw(adv, "Chế độ Game", "Khi chạy chỉ hiện nút Bắt đầu/Tạm dừng, ẩn các điểm nhấp", "game", false)
        sw(adv, "Hẹn giờ kịch bản", "Hiện thời gian chạy, số vòng lặp và tiến trình cử chỉ khi chạy", "stimer", false,
            "Khi bật, một đồng hồ nhỏ nổi ở đầu màn hình cho biết thời gian đã chạy, đang ở vòng lặp thứ mấy và đang thực hiện thao tác thứ mấy trên tổng số.")
        sw(adv, "Chuyển script chỉ với một cú chạm", "Thêm nút ⇄ trên thanh để đổi sang kịch bản kế tiếp", "quick", false,
            "Khi bật, thanh điều khiển có nút ⇄. Mỗi lần chạm, kịch bản hiện tại được lưu và kịch bản kế tiếp trong danh sách được nạp. Cần có ít nhất 2 kịch bản.")
        sw(adv, "Thanh điều khiển gấp lại", "Thanh tự thu gọn khi đang chạy", "collapse", true)
        sw(adv, "Thanh điều khiển theo chiều ngang", null, "barH", false)

        val ad = box(12)
        sw(ad, "Chống phát hiện", "Thay đổi nhẹ thời gian và vị trí mỗi lần nhấp cho giống thao tác tay", "rand", false)
        valueRow(ad, "Khoảng thời gian nhấp ngẫu nhiên", "±${st.int("randMs", 100)}ms")
        valueRow(ad, "Vị trí nhấp ngẫu nhiên", "±${st.int("randPx", 5)}px")
        put(ad, button("Chỉnh sửa", true) { editRand() }, 12)
    }

    private fun valueRow(parent: LinearLayout, label: String, value: String) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.addView(text(label, 13f, fg), LinearLayout.LayoutParams(0, -2, 1f))
        r.addView(text(value, 13f, accent, true))
        put(parent, r, 10)
    }

    private fun editRand() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)
        fun field(label: String, key: String, def: Int): EditText {
            col.addView(TextView(this).apply { text = label; textSize = 13f; setPadding(0, dp(10), 0, 0) })
            val et = EditText(this)
            et.inputType = InputType.TYPE_CLASS_NUMBER
            et.setText(st.int(key, def).toString())
            col.addView(et)
            return et
        }
        val a = field("Lệch thời gian tối đa (± ms)", "randMs", 100)
        val b = field("Lệch vị trí tối đa (± px)", "randPx", 5)
        AlertDialog.Builder(this).setTitle("Chống phát hiện").setView(col)
            .setPositiveButton("Lưu") { _, _ ->
                st.putInt("randMs", a.text.toString().toIntOrNull() ?: 100)
                st.putInt("randPx", b.text.toString().toIntOrNull() ?: 5)
                build()
            }.setNegativeButton("Hủy", null).show()
    }

    // ---------------------------------------------------------------- cài đặt chạy (khoảng nhấp, số lần chạy)

    private val unitMs = longArrayOf(1L, 1000L, 60000L)
    private val unitName = arrayOf("miligiây", "giây", "phút")

    private fun fmtInterval(ms: Long): String {
        val u = if (ms > 0 && ms % 60000L == 0L) 2 else if (ms > 0 && ms % 1000L == 0L) 1 else 0
        return "${ms / unitMs[u]} ${unitName[u]}"
    }

    private fun fmtHms(sec: Int) = "%02d:%02d:%02d".format(sec / 3600, sec % 3600 / 60, sec % 60)

    private fun parseHms(t: String): Int {
        val parts = t.trim().split(":").map { it.toIntOrNull() ?: 0 }
        var total = 0
        for (x in parts) total = total * 60 + x
        return total.coerceAtLeast(0)
    }

    private fun runSummary(): String {
        val every = "Nhấp mỗi " + fmtInterval(st.int("interval", 300).toLong())
        val how = when (st.runMode()) {
            1 -> "đếm ngược " + fmtHms(st.int("stopAfter", 0))
            2 -> "lặp lại ${st.int("loops", 1)} lần"
            else -> "chạy đến khi bấm dừng"
        }
        return "$every  ·  $how"
    }

    private fun runDialog() {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(20), dp(8), dp(20), 0)

        col.addView(TextView(this).apply { text = "Khoảng thời gian nhấp chuột"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD })
        val ms = st.int("interval", 300).toLong()
        val u0 = if (ms > 0 && ms % 60000L == 0L) 2 else if (ms > 0 && ms % 1000L == 0L) 1 else 0
        val valEt = EditText(this)
        valEt.inputType = InputType.TYPE_CLASS_NUMBER
        valEt.gravity = Gravity.CENTER
        valEt.setText((ms / unitMs[u0]).toString())
        val spin = Spinner(this)
        spin.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, unitName)
        spin.setSelection(u0)
        val r1 = LinearLayout(this)
        r1.orientation = LinearLayout.HORIZONTAL
        r1.gravity = Gravity.CENTER_VERTICAL
        r1.addView(valEt, LinearLayout.LayoutParams(0, -2, 1f))
        r1.addView(spin, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(r1)

        val t2 = TextView(this)
        t2.text = "Số lần chạy kịch bản"
        t2.textSize = 16f
        t2.typeface = Typeface.DEFAULT_BOLD
        t2.setPadding(0, dp(16), 0, 0)
        col.addView(t2)

        var rm = st.runMode()
        val radios = Array(3) { RadioButton(this) }
        fun pick(i: Int) { rm = i; radios.forEachIndexed { j, r -> r.isChecked = j == i } }
        val labels = arrayOf("Đến khi nút dừng được nhấn", "Đếm ngược", "Lặp lại tập lệnh")
        for (i in 0..2) { radios[i].text = labels[i]; radios[i].setOnClickListener { pick(i) } }

        val timeEt = EditText(this)
        timeEt.keyListener = DigitsKeyListener.getInstance("0123456789:")
        timeEt.gravity = Gravity.CENTER
        timeEt.setText(fmtHms(if (st.int("stopAfter", 0) > 0) st.int("stopAfter", 0) else 300))
        timeEt.setOnFocusChangeListener { _, f -> if (f) pick(1) }
        val loopEt = EditText(this)
        loopEt.inputType = InputType.TYPE_CLASS_NUMBER
        loopEt.gravity = Gravity.CENTER
        loopEt.setText((if (st.int("loops", 0) > 0) st.int("loops", 0) else 100).toString())
        loopEt.setOnFocusChangeListener { _, f -> if (f) pick(2) }

        fun line(radio: RadioButton, extra: View?, suffix: String?) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.addView(radio, LinearLayout.LayoutParams(-2, -2))
            if (extra != null) r.addView(extra, LinearLayout.LayoutParams(dp(110), -2))
            if (suffix != null) r.addView(TextView(this).apply { text = "  $suffix" })
            col.addView(r)
        }
        line(radios[0], null, null)
        line(radios[1], timeEt, null)
        line(radios[2], loopEt, "lần")
        pick(rm)

        AlertDialog.Builder(this).setTitle("Cài đặt").setView(col)
            .setPositiveButton("Lưu") { _, _ ->
                val v = valEt.text.toString().toLongOrNull() ?: 1L
                val newMs = (v * unitMs[spin.selectedItemPosition]).coerceIn(1L, 86_400_000L)
                st.putInt("interval", newMs.toInt())
                st.putInt("runMode", rm)
                st.putInt("stopAfter", parseHms(timeEt.text.toString()))
                st.putInt("loops", (loopEt.text.toString().toIntOrNull() ?: 100).coerceAtLeast(1))
                ClickerService.inst?.applyInterval(newMs)
                toast("Đã lưu")
                build()
            }
            .setNegativeButton("Hủy", null).show()
    }

    // ---------------------------------------------------------------- kiểm tra CPS

    private fun cpsTest() {
        val tv = TextView(this)
        tv.gravity = Gravity.CENTER
        tv.textSize = 18f
        tv.setTextColor(fg)
        tv.minHeight = dp(260)
        tv.background = cardBg(card)
        tv.text = "Chạm liên tục vào đây\nđể bắt đầu đo (10 giây)"
        val h = Handler(Looper.getMainLooper())
        val total = 10000L
        var count = 0
        var t0 = 0L
        var started = false
        var over = false
        val tick = object : Runnable {
            override fun run() {
                val el = SystemClock.uptimeMillis() - t0
                if (el >= total) {
                    over = true
                    tv.text = "Xong! $count nhấp\nCPS: ${"%.1f".format(count * 1000f / total)}\nChạm để thử lại"
                    return
                }
                tv.text = "Nhấp: $count\nCPS: ${"%.1f".format(count * 1000f / max(el, 1L))}\nCòn ${(total - el) / 1000 + 1}s"
                h.postDelayed(this, 100)
            }
        }
        tv.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                if (over) { over = false; started = false; count = 0 }
                if (!started) { started = true; t0 = SystemClock.uptimeMillis(); h.post(tick) }
                count++
            }
            true
        }
        val pad = LinearLayout(this)
        pad.setPadding(dp(16), dp(8), dp(16), 0)
        pad.addView(tv, LinearLayout.LayoutParams(-1, -2))
        AlertDialog.Builder(this).setTitle("Kiểm tra CPS").setView(pad)
            .setPositiveButton("Đóng", null)
            .setOnDismissListener { h.removeCallbacksAndMessages(null) }
            .show()
    }

    // ---------------------------------------------------------------- hẹn giờ & khởi động tự động

    private fun scheduleDialog() {
        val svc = ClickerService.inst
        if (svc == null) {
            toast("Hãy bật dịch vụ Siso Auto Click trong Trợ năng trước")
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        if (svc.scheduledAt > 0) {
            AlertDialog.Builder(this).setTitle("Đã hẹn giờ")
                .setMessage("Kịch bản sẽ tự chạy lúc ${fmtTime(svc.scheduledAt)}.")
                .setPositiveButton("Hủy hẹn") { _, _ -> svc.cancelSchedule(); build() }
                .setNeutralButton("Đặt lại") { _, _ -> pickTime(svc) }
                .setNegativeButton("Đóng", null).show()
            return
        }
        pickTime(svc)
    }

    private fun pickTime(svc: ClickerService) {
        val name = st.current
        if (name.isBlank() || st.scripts().none { it.name == name }) {
            toast("Hãy tạo và chọn một kịch bản đã lưu trước")
            page = 1; build()
            return
        }
        val now = Calendar.getInstance()
        TimePickerDialog(this, { _, h, m ->
            val t = Calendar.getInstance()
            t.set(Calendar.HOUR_OF_DAY, h)
            t.set(Calendar.MINUTE, m)
            t.set(Calendar.SECOND, 0)
            t.set(Calendar.MILLISECOND, 0)
            if (t.timeInMillis <= System.currentTimeMillis()) t.add(Calendar.DAY_OF_MONTH, 1)
            svc.scheduleStart(t.timeInMillis, name)
            toast("Đã hẹn \"$name\" lúc ${fmtTime(t.timeInMillis)}. Hãy để máy sáng màn hình.")
            build()
        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), true).show()
    }

    private fun pickApp() {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(q, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .sortedBy { it.first.lowercase() }
        val names = arrayOf("Không dùng") + apps.map { it.first }
        AlertDialog.Builder(this).setTitle("Mở app khi bấm BẮT ĐẦU")
            .setItems(names) { _, w ->
                if (w == 0) { st.putStr("autoApp", ""); st.putStr("autoAppName", "") }
                else { st.putStr("autoApp", apps[w - 1].second); st.putStr("autoAppName", apps[w - 1].first) }
                build()
            }.show()
    }

    // ---------------------------------------------------------------- kịch bản

    private fun scriptsPage() {
        add(text("Kịch bản", 24f, fg, true), 0)
        val list = st.scripts()
        if (list.isEmpty()) add(text("Chưa có kịch bản nào. Đặt điểm nhấp rồi bấm ▣ trên thanh để lưu.", 12f, sub), 8)
        else add(text("Chạm để chọn, nhấn giữ để xóa.", 12f, sub), 2)
        for (s in list) {
            val on = s.name == st.current
            val r = text((if (on) "✓ " else "") + s.name + "  ·  " + s.acts.size + " thao tác  ·  " + Clk.MODE_NAMES[s.mode.coerceIn(0, 5)], 13f, fg)
            r.setPadding(dp(14), dp(12), dp(14), dp(12))
            r.background = cardBg(if (on) sel else card, if (on) accent else 0)
            r.setOnClickListener { st.current = s.name; st.putInt("mode", s.mode); build() }
            r.setOnLongClickListener {
                AlertDialog.Builder(this).setTitle("Xóa kịch bản?").setMessage(s.name)
                    .setPositiveButton("Xóa") { _, _ -> st.delete(s.name); if (st.current == s.name) st.current = ""; build() }
                    .setNegativeButton("Hủy", null).show()
                true
            }
            add(r, 8)
        }
        add(button("+ Kịch bản mới", false) {
            val et = EditText(this)
            et.setText("Kịch bản ${list.size + 1}")
            AlertDialog.Builder(this).setTitle("Tên kịch bản").setView(et)
                .setPositiveButton("Tạo") { _, _ ->
                    val n = et.text.toString().trim().ifBlank { "Kịch bản ${list.size + 1}" }
                    st.save(Script(n, st.int("mode", 0)))
                    st.current = n
                    build()
                }.setNegativeButton("Hủy", null).show()
        }, 12)
    }

    // ---------------------------------------------------------------- cài đặt

    private fun settingsPage() {
        add(text("Cài đặt", 24f, fg, true), 0)
        section("Cài đặt chung")
        val c = box(8)
        c.addView(text(runSummary(), 12f, sub))
        put(c, button("Khoảng thời gian & số lần chạy", true) { runDialog() }, 10)
        num(c, "Thời gian nhấn giữ mặc định (ms)", "holdMs", 800)
        num(c, "Thời gian vuốt mặc định (ms)", "swipeMs", 300)
        num(c, "Trễ trước khi bắt đầu (giây)", "startDelay", 0)
        section("Khởi động tự động")
        val d = box(8)
        num(d, "Chờ sau khi mở app rồi mới chạy (giây)", "autoDelay", 3)
        val an = st.str("autoAppName", "")
        d.addView(text(if (an.isNotBlank()) "App đang chọn: $an" else "Chưa chọn app (chọn ở Trang chủ > Khởi động tự động)", 12f, sub))
        section("Giao diện")
        add(button("Tùy chỉnh thanh và điểm nhấp", true) { prevPage = page; page = 3; build(); scroll.scrollTo(0, 0) }, 8)
    }

    // ---------------------------------------------------------------- tùy chỉnh (có xem trước)

    private fun customize() {
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val back = text("‹", 28f, fg, true)
        back.setPadding(0, 0, dp(16), 0)
        back.setOnClickListener { page = prevPage; build() }
        head.addView(back)
        head.addView(text("Tùy chỉnh", 20f, fg, true))
        add(head, 0)

        val pv = ClickPreview()
        preview = pv
        add(pv, 12)

        val tabs = LinearLayout(this)
        tabs.orientation = LinearLayout.HORIZONTAL
        val names = arrayOf("Cài đặt chung", "Cài đặt cao cấp")
        for (i in names.indices) {
            val t = text(names[i], 14f, if (cuTab == i) ink else fg, cuTab == i)
            t.gravity = Gravity.CENTER
            t.setPadding(0, dp(10), 0, dp(10))
            t.background = cardBg(if (cuTab == i) accent else card, 0, 20)
            t.setOnClickListener { cuTab = i; build() }
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(4), 0, dp(4), 0)
            tabs.addView(t, lp)
        }
        add(tabs, 12)

        if (cuTab == 0) {
            add(text("Điểm nhấp", 15f, accent, true), 16)
            val a = box(6)
            seek(a, "Kích thước", "ptSize", 28, 72, 44, "dp")
            seek(a, "Độ trong suốt", "ptAlpha", 20, 100, 75, "%")
            add(text("Thanh điều khiển", 15f, accent, true), 16)
            val b = box(6)
            seek(b, "Kích thước", "barSize", 30, 56, 40, "dp")
            seek(b, "Độ trong suốt", "barAlpha", 20, 100, 85, "%")
        } else {
            val a = box(8)
            sw(a, "Điểm nhấp: chế độ tối", null, "ptDark", false)
            sw(a, "Thanh điều khiển: chế độ tối", null, "barDark", false)
            sw(a, "Thanh điều khiển theo chiều ngang", null, "barH", false)
            sw(a, "Thanh điều khiển gấp lại", "Tự thu gọn khi đang chạy", "collapse", true)
            sw(a, "Chế độ Game", "Ẩn các điểm nhấp khi đang chạy", "game", false)
        }
        val apply = button("Áp dụng", true) {
            val svc = ClickerService.inst
            if (svc != null) svc.refreshStyle()
            toast(if (svc != null) "Đã áp dụng lên thanh đang hiện" else "Đã lưu, sẽ áp dụng khi bấm BẮT ĐẦU")
        }
        add(apply, 20)
    }

    /** Ảnh xem trước thanh điều khiển và các điểm nhấp theo cài đặt hiện tại. */
    private inner class ClickPreview : View(this@ClickerActivity) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        override fun onMeasure(w: Int, h: Int) {
            setMeasuredDimension(MeasureSpec.getSize(w), dp(220))
        }

        private fun withAlpha(c: Int, f: Float) = ColorUtils.setAlphaComponent(c, (Color.alpha(c) * f).toInt().coerceIn(0, 255))

        private fun point(cx: Float, cy: Float, col: Int, label: String, dark: Boolean, alpha: Float, r: Float) {
            p.style = Paint.Style.FILL
            p.color = withAlpha(if (dark) 0xC8111827.toInt() else ColorUtils.setAlphaComponent(col, 90), alpha)
            canvas.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(2).toFloat()
            p.color = withAlpha(col, alpha)
            canvas.drawCircle(cx, cy, r, p)
            p.style = Paint.Style.FILL
            p.textAlign = Paint.Align.CENTER
            p.textSize = r * 0.7f
            p.typeface = Typeface.DEFAULT_BOLD
            p.color = withAlpha(if (dark) Color.WHITE else 0xFF111827.toInt(), alpha)
            canvas.drawText(label, cx, cy + r * 0.25f, p)
        }

        private lateinit var canvas: Canvas

        override fun onDraw(c: Canvas) {
            canvas = c
            val w = width.toFloat()
            val h = height.toFloat()
            p.style = Paint.Style.FILL
            p.color = 0xFFE9EEE9.toInt()
            c.drawRoundRect(RectF(0f, 0f, w, h), dp(14).toFloat(), dp(14).toFloat(), p)

            // điểm nhấp
            val r = dp(st.int("ptSize", 44)) / 2f
            val pa = st.int("ptAlpha", 75) / 100f
            val pd = st.bool("ptDark", false)
            val blue = 0xFF3B82F6.toInt(); val green = 0xFF22C55E.toInt(); val amber = 0xFFF59E0B.toInt()
            val x3 = w * 0.5f; val y3 = h * 0.28f
            val x2 = w * 0.86f; val y2 = h * 0.72f
            path.reset()
            path.moveTo(x3, y3)
            path.quadTo(x3 + (x2 - x3) * 0.1f, y2, x2, y2)
            p.style = Paint.Style.STROKE
            p.strokeWidth = dp(8).toFloat()
            p.strokeCap = Paint.Cap.ROUND
            p.color = 0x44228B4A
            c.drawPath(path, p)
            point(w * 0.36f, h * 0.7f, blue, "1", pd, pa, r)
            point(x3, y3, green, "3", pd, pa, r)
            point(x2, y2, amber, "2'", pd, pa, r)
            point(w * 0.78f, h * 0.22f, blue, "4", pd, pa, r)

            // thanh điều khiển
            val bs = dp(st.int("barSize", 40)).toFloat()
            val dark = st.bool("barDark", false)
            val glyphs = arrayOf("▶︎", "▣", "◐", "⚙︎", "✥", "⌂")
            val bw = bs + dp(8)
            val bh = glyphs.size * bs + dp(12)
            val sc = min(1f, (h - dp(20)) / bh)
            c.save()
            c.translate(dp(14).toFloat(), dp(10).toFloat())
            c.scale(sc, sc)
            val ba = st.int("barAlpha", 85) / 100f
            p.style = Paint.Style.FILL
            p.color = withAlpha(if (dark) 0xF01B2236.toInt() else 0xF0FFFFFF.toInt(), ba)
            c.drawRoundRect(RectF(0f, 0f, bw, bh), bs, bs, p)
            p.textAlign = Paint.Align.CENTER
            p.textSize = bs * 0.45f
            p.typeface = Typeface.DEFAULT
            for (i in glyphs.indices) {
                p.color = withAlpha(if (i == 0) 0xFF16A34A.toInt() else if (dark) Color.WHITE else 0xFF1B2236.toInt(), ba)
                c.drawText(glyphs[i], bw / 2, dp(6) + bs * i + bs * 0.64f, p)
            }
            c.restore()
        }
    }
}
