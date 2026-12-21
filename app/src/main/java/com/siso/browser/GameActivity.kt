package com.siso.browser

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.graphics.ColorUtils

/**
 * Menu Hỗ trợ chơi game: thông số (pin, nhiệt, RAM, xung, mạng, ping, FPS), tâm ảo, Auto Click, tắt thông báo,
 * độ sáng, thiết bị kết nối, macro, gán phím vật lý, giờ chơi.
 */
class GameActivity : AppCompatActivity() {

    private val p by lazy { GameAssist.sp(this) }
    private lateinit var scroll: ScrollView
    private lateinit var body: LinearLayout

    // Giao diện chế độ game: luôn nền tối, màu nhấn neon (màu nhấn xám của trình duyệt thì dùng xanh ngọc)
    private val dk = true
    private val accent by lazy {
        val a = SisoTheme.accent(this)
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(a, hsl)
        when {
            hsl[1] < 0.25f -> 0xFF19F0B4.toInt()
            hsl[2] < 0.5f -> { hsl[2] = 0.55f; ColorUtils.HSLToColor(hsl) }
            else -> a
        }
    }
    private val bg = 0xFF080B14.toInt()
    private val card = 0xFF121828.toInt()
    private val sel by lazy { ColorUtils.blendARGB(card, accent, 0.26f) }
    private val fg by lazy { if (dk) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt() }
    private val sub by lazy { if (dk) 0xFF9099B0.toInt() else 0xFF5C6378.toInt() }
    private val ink by lazy { if (ColorUtils.calculateLuminance(accent) > 0.5) 0xFF0F1117.toInt() else Color.WHITE }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SisoTheme.applyBars(this, dk)
        window.statusBarColor = bg
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.VERTICAL
        outer.setBackgroundColor(bg)
        outer.fitsSystemWindows = true
        scroll = ScrollView(this)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), dp(12), dp(16), dp(32))
        scroll.addView(body)
        outer.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        setContentView(outer)
        build()
    }

    override fun onResume() {
        super.onResume()
        if (::body.isInitialized) rebuild()   // quay lại từ màn cấp quyền: cập nhật trạng thái
        batHandler.removeCallbacks(batTick)
        batHandler.post(batTick)
    }

    override fun onPause() {
        batHandler.removeCallbacks(batTick)
        super.onPause()
    }

    // ---------------------------------------------------------------- dự đoán pin

    private val batHandler = Handler(Looper.getMainLooper())
    private val maSamples = ArrayList<Double>()
    private var batHead: TextView? = null
    private var batSub: TextView? = null
    private var batRows: TextView? = null

    private val batTick = object : Runnable {
        override fun run() {
            updateBattery()
            batHandler.postDelayed(this, 2000L)
        }
    }

    private fun updateBattery() {
        val head = batHead ?: return
        val subTv = batSub ?: return
        val rows = batRows ?: return
        val bi = GameTools.batInfo(this)
        if (bi.pct < 0) { head.text = "Không đọc được pin"; return }
        if (bi.ma > 0) { maSamples.add(bi.ma); while (maSamples.size > 8) maSamples.removeAt(0) }
        val ma = if (maSamples.isEmpty()) 0.0 else maSamples.average()
        val pctPerH = if (bi.fullMah > 0 && ma > 0) ma / bi.fullMah * 100.0 else 0.0
        if (bi.full) {
            head.text = "Pin đã đầy"
            head.setTextColor(0xFF22E58A.toInt())
            subTv.text = "${bi.pct}%" + (if (bi.plug.isNotEmpty()) "  ·  đang cắm " + bi.plug else "")
        } else if (bi.charging) {
            head.setTextColor(0xFF22E58A.toInt())
            val left = bi.fullMah - bi.nowMah
            head.text = if (ma > 0 && bi.fullMah > 0) "Sạc đầy sau ~" + GameTools.fmtHours(left / ma) else "Đang sạc, chưa ước tính được"
            subTv.text = "⚡ Đang sạc ${bi.pct}%" + (if (bi.plug.isNotEmpty()) "  ·  " + bi.plug else "") + "  ·  ước tính theo tốc độ sạc hiện tại, gần đầy sẽ chậm lại"
        } else {
            head.setTextColor(Color.WHITE)
            head.text = if (ma > 0 && bi.nowMah > 0) "Dùng được ~" + GameTools.fmtHours(bi.nowMah / ma) else "Đang đo mức tiêu thụ…"
            subTv.text = "Pin ${bi.pct}%  ·  ước tính theo mức tiêu thụ hiện tại, chơi game nặng sẽ nhanh hết hơn"
        }
        val sb = StringBuilder()
        sb.append(if (bi.charging) "Dòng sạc:  " else "Dòng xả:  ").append(if (ma > 0) "${Math.round(ma)} mA" else "máy không báo").append('\n')
        sb.append(if (bi.charging) "Tốc độ sạc:  " else "Tốc độ tụt:  ").append(if (pctPerH > 0) String.format(java.util.Locale.US, "%.1f %%/giờ", pctPerH) else "--").append('\n')
        sb.append("Điện tích:  ").append(if (bi.nowMah > 0) "${Math.round(bi.nowMah)} / ~${Math.round(bi.fullMah)} mAh" else "máy không báo")
        rows.text = sb.toString()
    }

    private fun batteryCard() {
        val c = box()
        c.addView(text("PIN  //  DỰ ĐOÁN", 11f, accent, true).also { it.letterSpacing = 0.15f })
        val head = text("Đang đo…", 22f, Color.WHITE, true)
        c.addView(head, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        val subTv = text("", 12f, sub)
        c.addView(subTv, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        val rows = text("", 13f, fg)
        rows.setLineSpacing(0f, 1.25f)
        c.addView(rows, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        batHead = head; batSub = subTv; batRows = rows
        updateBattery()
    }

    private fun rebuild() {
        val y = scroll.scrollY
        build()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ---------------------------------------------------------------- tiện ích giao diện

    private fun bgOf(color: Int, radius: Int = 14, stroke: Int = 0): Drawable {
        val cut = dp(maxOf(6, radius * 6 / 10)).toFloat()
        return when {
            stroke != 0 -> ChamferDrawable(color, stroke, dp(2).toFloat(), cut)
            color == accent -> ChamferDrawable(color, ColorUtils.blendARGB(accent, Color.WHITE, 0.45f), dp(1).toFloat(), cut)
            else -> ChamferDrawable(color, ColorUtils.setAlphaComponent(accent, 90), dp(1).toFloat(), cut)
        }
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

    private fun section(t: String) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val bar = View(this)
        bar.setBackgroundColor(accent)
        r.addView(bar, LinearLayout.LayoutParams(dp(4), dp(16)).apply { rightMargin = dp(8) })
        val tv = text(t.uppercase(), 13f, accent, true)
        tv.letterSpacing = 0.1f
        tv.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        r.addView(tv)
        put(body, r, 24)
    }

    private fun box(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(14), dp(12), dp(14), dp(14))
        c.background = ChamferDrawable(card, ColorUtils.setAlphaComponent(accent, 70), dp(1).toFloat(), dp(12).toFloat())
        put(body, c, 8)
        return c
    }

    private fun note(parent: LinearLayout, t: String, top: Int = 8) = put(parent, text(t, 12f, sub), top)

    private fun button(t: String, filled: Boolean, onClick: () -> Unit): TextView {
        val b = text(t, 14f, if (filled) ink else accent, true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(14), dp(10), dp(14), dp(10))
        b.background = bgOf(if (filled) accent else sel, 20)
        b.setOnClickListener { onClick() }
        return b
    }

    /** Hàng nhiều nút chia đều chiều rộng. */
    private fun buttons(parent: LinearLayout, vararg bs: View, top: Int = 10) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        bs.forEach {
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(3), 0, dp(3), 0)
            r.addView(it, lp)
        }
        put(parent, r, top)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun tint(s: SwitchCompat) { s.thumbTintList = ColorStateList.valueOf(if (s.isChecked) accent else sub) }

    /** Công tắc: onChange trả false nếu không áp dụng được (thiếu quyền...), công tắc tự gạt lại. */
    private fun swc(parent: LinearLayout, label: String, desc: String?, checked: Boolean, onChange: (Boolean) -> Boolean) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(text(label, 14f, fg))
        if (desc != null) col.addView(text(desc, 11f, sub))
        r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        val s = SwitchCompat(this)
        s.isChecked = checked
        tint(s)
        var guard = false
        s.setOnCheckedChangeListener { _, v ->
            if (!guard) {
                if (!onChange(v)) { guard = true; s.isChecked = !v; guard = false }
                tint(s)
            }
        }
        r.addView(s)
        put(parent, r, 10)
    }

    private fun swKey(parent: LinearLayout, label: String, desc: String?, key: String, def: Boolean, after: () -> Unit = { GameService.sync(this) }) {
        swc(parent, label, desc, p.getBoolean(key, def)) { v -> p.edit().putBoolean(key, v).apply(); after(); true }
    }

    private fun seek(parent: LinearLayout, label: String, key: String, min: Int, max: Int, def: Int,
                     fmt: (Int) -> String = { "$it" }, onChange: (Int) -> Unit = { GameService.sync(this) }) {
        val v0 = p.getInt(key, def).coerceIn(min, max)
        val t = text("$label: ${fmt(v0)}", 13f, fg)
        put(parent, t, 12)
        val sb = SeekBar(this)
        sb.max = max - min
        sb.progress = v0 - min
        sb.progressTintList = ColorStateList.valueOf(accent)
        sb.thumbTintList = ColorStateList.valueOf(accent)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, pr: Int, fromUser: Boolean) {
                t.text = "$label: ${fmt(pr + min)}"
                if (fromUser) { p.edit().putInt(key, pr + min).apply(); onChange(pr + min) }
            }
            override fun onStartTrackingTouch(s: SeekBar) { }
            override fun onStopTrackingTouch(s: SeekBar) { }
        })
        put(parent, sb, 0)
    }

    /** Lưới nút bật/tắt (mỗi nút một khoá bool). */
    private fun chipGrid(parent: LinearLayout, items: List<Triple<String, String, Boolean>>, cols: Int = 3) {
        items.chunked(cols).forEach { rowItems ->
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            rowItems.forEach { (label, key, def) ->
                val c = text(label, 12.5f, fg)
                c.gravity = Gravity.CENTER
                c.maxLines = 1
                c.setPadding(dp(4), dp(10), dp(4), dp(10))
                fun paint() {
                    val on = p.getBoolean(key, def)
                    c.background = bgOf(if (on) accent else sel, 14)
                    c.setTextColor(if (on) ink else fg)
                }
                paint()
                c.setOnClickListener { p.edit().putBoolean(key, !p.getBoolean(key, def)).apply(); paint(); GameService.sync(this) }
                val lp = LinearLayout.LayoutParams(0, -2, 1f)
                lp.setMargins(dp(3), dp(3), dp(3), dp(3))
                r.addView(c, lp)
            }
            repeat(cols - rowItems.size) { r.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            put(parent, r, 2)
        }
    }

    /** Chọn một trong nhiều. */
    private fun choice(parent: LinearLayout, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        val views = ArrayList<TextView>()
        fun paint(sel2: Int) = views.forEachIndexed { i, v ->
            v.background = bgOf(if (i == sel2) accent else sel, 14)
            v.setTextColor(if (i == sel2) ink else fg)
        }
        labels.forEachIndexed { i, l ->
            val c = text(l, 12f, fg)
            c.gravity = Gravity.CENTER
            c.maxLines = 2
            c.setPadding(dp(2), dp(9), dp(2), dp(9))
            c.setOnClickListener { paint(i); onPick(i) }
            views.add(c)
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            r.addView(c, lp)
        }
        paint(selected)
        put(parent, r, 8)
    }

    private fun fmtDur(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    // ---------------------------------------------------------------- quyền

    private fun ensureOverlay(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        toast("Cho phép “Hiển thị trên ứng dụng khác” cho Siso Browser rồi quay lại")
        try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Exception) { }
        return false
    }

    private fun openAccessibility() {
        toast("Bật “Siso Auto Click” trong Trợ năng")
        try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { }
    }

    private fun needService(): ClickerService? {
        val s = ClickerService.inst
        if (s == null) openAccessibility()
        return s
    }

    // ---------------------------------------------------------------- dựng màn hình

    /** Đầu trang kiểu gaming: tiêu đề lớn, viền neon vát góc, ba đèn trạng thái. */
    private fun hero() {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(18), dp(16), dp(18), dp(16))
        c.background = ChamferDrawable(0xFF0E1424.toInt(), accent, dp(2).toFloat(), dp(18).toFloat())
        val tag = text("SISO  //  HỖ TRỢ CHƠI GAME", 11f, accent, true)
        tag.letterSpacing = 0.25f
        c.addView(tag)
        val title = text("GAMING MODE", 30f, Color.WHITE, true)
        title.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        title.letterSpacing = 0.06f
        c.addView(title, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        c.addView(text("Công cụ nổi cho mọi game. Bật / tắt ngay trong game bằng bong bóng điều khiển.", 12f, sub),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })

        val lights = LinearLayout(this)
        lights.orientation = LinearLayout.HORIZONTAL
        fun light(label: String, on: Boolean) {
            val t = text("●  " + label + (if (on) "  ON" else "  OFF"), 10.5f, if (on) 0xFF22E58A.toInt() else 0xFFFF5C6C.toInt(), true)
            t.letterSpacing = 0.06f
            t.setPadding(dp(8), dp(5), dp(8), dp(5))
            t.background = ChamferDrawable(0xFF171F35.toInt(), 0, 0f, dp(6).toFloat())
            lights.addView(t, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        }
        light("TRỢ NĂNG", ClickerService.inst != null)
        light("OVERLAY", Settings.canDrawOverlays(this))
        light("GÁN PHÍM", KeyMapStore(this).enabled)
        c.addView(lights, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })

        val glow = View(this)
        glow.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(accent, ColorUtils.setAlphaComponent(accent, 0)))
        c.addView(glow, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(14) })
        put(body, c, 0)
    }

    /** Vòng tròn dung lượng: cung màu = phần còn trống, chữ giữa = % còn trống. */
    private inner class StorageRing(ctx: android.content.Context, private val freePct: Float, private val col: Int) : View(ctx) {
        private val track = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = dp(10).toFloat(); color = 0xFF222B44.toInt()
        }
        private val arc = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE; strokeWidth = dp(10).toFloat(); strokeCap = android.graphics.Paint.Cap.ROUND; color = col
        }
        private val tp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = android.graphics.Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        private val tp2 = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = sub; textAlign = android.graphics.Paint.Align.CENTER
        }
        private val rect = android.graphics.RectF()
        override fun onDraw(c: android.graphics.Canvas) {
            val pad = dp(10).toFloat()
            rect.set(pad, pad, width - pad, height - pad)
            c.drawArc(rect, 0f, 360f, false, track)
            c.drawArc(rect, -90f, 360f * freePct.coerceIn(0f, 1f), false, arc)
            tp.textSize = width * 0.24f
            tp2.textSize = width * 0.11f
            val cy = height / 2f
            c.drawText("${Math.round(freePct * 100)}%", width / 2f, cy + tp.textSize * 0.2f, tp)
            c.drawText("CÒN TRỐNG", width / 2f, cy + tp.textSize * 0.2f + tp2.textSize * 1.6f, tp2)
        }
    }

    private fun gb(b: Long) = String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0)

    /** Vòng tròn thể hiện dung lượng bộ nhớ trong còn lại của máy. */
    private fun storageCard() {
        val st = GameTools.storage() ?: return
        val free = st[0]; val total = st[1]
        val pct = free.toFloat() / total
        val col = when { pct < 0.10f -> 0xFFFF5C6C.toInt(); pct < 0.20f -> 0xFFFFB020.toInt(); else -> 0xFF22E58A.toInt() }
        val c = box()
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(StorageRing(this, pct, col), LinearLayout.LayoutParams(dp(120), dp(120)))
        val col2 = LinearLayout(this)
        col2.orientation = LinearLayout.VERTICAL
        col2.setPadding(dp(16), 0, 0, 0)
        col2.addView(text("BỘ NHỚ TRONG", 11f, accent, true).also { it.letterSpacing = 0.15f })
        col2.addView(text("Còn ${gb(free)}", 20f, Color.WHITE, true))
        col2.addView(text("Đã dùng ${gb(total - free)} / tổng ${gb(total)}", 12f, sub))
        if (pct < 0.10f) col2.addView(text("Sắp đầy, game có thể giật hoặc không cài thêm được", 12f, col),
            LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        row.addView(col2, LinearLayout.LayoutParams(0, -2, 1f))
        c.addView(row, LinearLayout.LayoutParams(-1, -2))
    }

    /** Tối ưu hiệu năng một chạm: dọn RAM nền, xoá cache Siso, bật Không làm phiền (mỗi bước bật / tắt được). */
    private fun optimizeSection() {
        section("Tối ưu hiệu năng")
        val b = box()
        val stat = text("", 13f, fg, true)
        fun refreshStat() { stat.text = "RAM đang dùng ${GameTools.ramPct(this)}%  ·  còn trống ${GameTools.freeMb(this)} MB" }
        refreshStat()
        b.addView(stat)
        swKey(b, "Dọn app chạy nền", "Tắt tiến trình nền của các app cài thêm để nhường RAM, game đang chơi không bị đóng", "opt_ram", true)
        swKey(b, "Xoá bộ nhớ đệm của Siso", "Giải phóng dung lượng, giảm tải bộ nhớ", "opt_cache", true)
        swKey(b, "Bật Không làm phiền", "Chặn thông báo chen vào làm giật game (cần cấp quyền Không làm phiền)", "opt_dnd", false)
        swc(b, "Khoá Wi-Fi độ trễ thấp khi chơi", "Giữ Wi-Fi ở chế độ low latency (Android 10+), giảm ping và giật mạng. Áp dụng trong lúc Hỗ trợ game đang bật",
            p.getBoolean("opt_wifi_lock", false)) { v ->
            p.edit().putBoolean("opt_wifi_lock", v).apply()
            if (v) GamePerf.acquireWifiLock(this) else GamePerf.releaseWifiLock()
            true
        }
        swKey(b, "Chống nóng máy chủ động",
            "Khi máy bắt đầu nóng, tự tắt bớt việc nặng ở nền (ghi hình, dịch giọng, bong bóng nổi) trước khi hệ thống ép giảm xung",
            "opt_thermal", true)
        swKey(b, "Siso nhẹ nhất",
            "Hạ tần suất cập nhật của overlay, dịch giọng và dự đoán, tắt hiệu ứng động, để đỡ tốn CPU/RAM lúc chơi",
            "lite_fx", false)
        val result = text("", 12f, sub)
        val go = button("⚡  TỐI ƯU NGAY", true) { }
        go.setOnClickListener {
            go.isEnabled = false
            val beforeMb = GameTools.freeMb(this)
            val parts = ArrayList<String>()
            var apps = 0
            if (p.getBoolean("opt_ram", true)) apps = GameTools.cleanRam(this)
            if (p.getBoolean("opt_cache", true)) parts.add("xoá " + GameTools.fmtBytes(GameTools.cleanStorage(this)) + " cache")
            if (p.getBoolean("opt_dnd", false)) {
                if (!GameAssist.hasDndAccess(this)) {
                    parts.add("chưa có quyền Không làm phiền")
                    try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (e: Exception) { }
                } else if (GameAssist.dndOn(this) || GameAssist.setDnd(this, true)) parts.add("đã bật Không làm phiền")
            }
            result.text = "Đang tối ưu…"
            go.postDelayed({
                if (isFinishing || isDestroyed) return@postDelayed
                val gain = GameTools.freeMb(this) - beforeMb
                val ramTxt = if (p.getBoolean("opt_ram", true))
                    (if (gain > 0) "RAM giải phóng ~$gain MB ($apps app)" else "RAM đã gọn, không dọn thêm được") else null
                result.text = "Xong: " + (listOfNotNull(ramTxt) + parts).joinToString("  ·  ").ifEmpty { "chưa bật bước nào" }
                result.setTextColor(0xFF22E58A.toInt())
                refreshStat()
                go.isEnabled = true
            }, 1200)
        }
        put(b, go, 12)
        put(b, result, 8)
        note(b, "Android không cho đóng game đang mở ở nền trước, và chỉ xoá được cache của chính Siso, không xoá cache app khác.")
    }

    /** Dọn RAM chọn lọc: hiện danh sách app đang ngốn RAM để tự chọn tắt, cộng danh sách "an toàn" không bao giờ tắt. */
    private fun ramPickerSection() {
        section("Dọn RAM chọn lọc")
        val b = box()
        note(b, "Hiện app đang chạy nền ăn nhiều RAM nhất để bạn tự chọn tắt. App trong danh sách an toàn không bao giờ bị tắt.")
        buttons(b,
            button("Chọn app để tắt", true) { ramPickDialog() },
            button("Danh sách an toàn", false) { ramSafeDialog() }
        )
    }

    private fun ramPickDialog() {
        val apps = GamePerf.ramHogs(this)
        if (apps.isEmpty()) { toast("Không có app nền nào đang ăn nhiều RAM"); return }
        val labels = apps.map { "${it.label}  ·  ${it.mb} MB" }.toTypedArray()
        val checked = BooleanArray(apps.size) { true }
        AlertDialog.Builder(this).setTitle("Chọn app để tắt")
            .setMultiChoiceItems(labels, checked) { _, i, v -> checked[i] = v }
            .setPositiveButton("Tắt đã chọn") { _, _ ->
                val pick = apps.filterIndexed { i, _ -> checked[i] }.map { it.pkg }
                val n = GamePerf.cleanPicked(this, pick)
                toast("Đã dọn $n app")
            }.setNegativeButton("Hủy", null).show()
    }

    private fun ramSafeDialog() {
        val apps = GamePerf.ramHogs(this, includeSafe = true)
        if (apps.isEmpty()) { toast("Chưa có app nền nào để thêm vào danh sách an toàn"); return }
        val labels = apps.map { it.label }.toTypedArray()
        val checked = BooleanArray(apps.size) { GamePerf.isSafe(this, apps[it].pkg) }
        AlertDialog.Builder(this).setTitle("Danh sách an toàn (không bao giờ tắt)")
            .setMultiChoiceItems(labels, checked) { _, i, v -> GamePerf.setSafe(this, apps[i].pkg, v) }
            .setPositiveButton("Xong", null).show()
    }

    /** Khoá tần số quét màn hình + tắt animation hệ thống. Cần quyền WRITE_SECURE_SETTINGS, cấp một lần qua ADB (không cần root). */
    private fun secureSection() {
        section("Khoá tần số quét & tắt animation hệ thống")
        val b = box()
        val granted = GamePerf.hasSecureSettings(this)
        if (!granted) {
            note(b, "Cần cấp quyền một lần qua máy tính (bật gỡ lỗi USB trên điện thoại), chạy lệnh:")
            val cmd = text(GamePerf.ADB_GRANT_CMD, 12f, accent, true)
            cmd.setPadding(dp(10), dp(8), dp(10), dp(8))
            cmd.background = bgOf(sel, 10)
            put(b, cmd, 8)
            buttons(b, button("Sao chép lệnh", false) {
                val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("adb", GamePerf.ADB_GRANT_CMD))
                toast("Đã sao chép lệnh ADB")
            }, button("Đã cấp quyền, tải lại", true) { build() })
        } else {
            swc(b, "Khoá tần số quét thấp nhất", "Giữ màn hình ở Hz thấp nhất máy hỗ trợ để đỡ tốn pin/GPU",
                p.getBoolean("secure_refresh_lock", false)) { v ->
                if (GamePerf.lockRefreshRate(this, v)) { p.edit().putBoolean("secure_refresh_lock", v).apply(); true } else false
            }
            swc(b, "Tắt hiệu ứng chuyển cảnh hệ thống", "Tắt animation mở/đóng app, chuyển màn hình của hệ thống (không phải của Siso)",
                p.getBoolean("secure_anim_off", false)) { v ->
                if (GamePerf.setSystemAnimations(this, v)) { p.edit().putBoolean("secure_anim_off", v).apply(); true } else false
            }
        }
    }

    private fun build() {
        body.removeAllViews()
        hero()
        storageCard()
        batteryCard()
        optimizeSection()
        ramPickerSection()
        secureSection()

        // bong bóng
        val top = box()
        swc(top, "Bong bóng điều khiển nhanh", "Chạm bong bóng để mở bảng: độ sáng, tắt thông báo, macro, tâm ảo…",
            p.getBoolean("bubble_on", false)) { v ->
            if (v && !ensureOverlay()) false else { p.edit().putBoolean("bubble_on", v).apply(); GameService.sync(this); true }
        }
        swc(top, "Mở menu bằng cách kéo từ viền màn hình", "Thay bong bóng nổi bằng một dải mỏng ở mép màn hình: kéo từ dải vào trong (hoặc chạm) để mở menu. Cần bật “Bong bóng điều khiển nhanh” ở trên",
            p.getBoolean("edge_mode", false)) { v -> p.edit().putBoolean("edge_mode", v).apply(); GameService.sync(this); true }
        swc(top, "Dải kéo nằm ở viền bên phải", "Tắt thì dải nằm ở viền bên trái",
            p.getBoolean("edge_right", true)) { v -> p.edit().putBoolean("edge_right", v).apply(); GameService.sync(this); true }
        swc(top, "Thanh công cụ trên cùng", "RAM, pin, Hz cùng nút chụp màn hình, dọn RAM, không làm phiền, mở bảng Tăng tốc",
            p.getBoolean("tb_on", false)) { v ->
            if (v && !ensureOverlay()) false else { p.edit().putBoolean("tb_on", v).apply(); GameService.sync(this); true }
        }
        swc(top, "Tự mở menu khi vào app", "Vào bất kì app / game nào (trừ màn hình chính) thì menu hỗ trợ hiện ra, tự đóng sau 8 giây nếu không chạm. Cần bật Trợ năng",
            p.getBoolean("auto_menu", false)) { v ->
            if (v && !ensureOverlay()) false
            else {
                if (v && ClickerService.inst == null) { toast("Hãy bật dịch vụ Siso Auto Click trong Trợ năng để nhận biết app đang mở"); openAccessibility() }
                p.edit().putBoolean("auto_menu", v).apply(); GameService.sync(this); true
            }
        }
        buttons(top, button("Tắt mọi overlay", false) {
            p.edit().putBoolean("hud_on", false).putBoolean("ch_on", false).putBoolean("bubble_on", false).putBoolean("tb_on", false)
                .putBoolean("dock_on", false).putBoolean("diag_on", false).putBoolean("auto_menu", false).apply()
            KeyMapStore(this).enabled = false
            ClickerService.inst?.game?.releaseAll()
            GameService.sync(this); rebuild()
        })

        hudSection()
        crosshairSection()
        autoClickSection()
        coachSection()
        dndSection()
        brightnessSection()
        devicesSection()
        playTimeSection()
        macroSection()
        keysSection()
        layoutSection()
    }

    // ---- thông số
    private fun hudSection() {
        section("Thông số trên màn hình")
        val b = box()
        swc(b, "Hiện thông số nổi", "Kéo khung để đổi vị trí", p.getBoolean("hud_on", false)) { v ->
            if (v && !ensureOverlay()) false else { p.edit().putBoolean("hud_on", v).apply(); GameService.sync(this); true }
        }
        put(b, text("Chọn mục cần hiện", 12f, sub), 12)
        chipGrid(b, listOf(
            Triple("Pin", "hud_bat", true), Triple("Nhiệt độ", "hud_temp", true), Triple("RAM", "hud_ram", true),
            Triple("Xung CPU", "hud_cpu", true), Triple("Tốc độ mạng", "hud_net", true), Triple("Ping", "hud_ping", true),
            Triple("FPS / Hz", "hud_fps", true), Triple("Giờ", "hud_clock", false), Triple("Giờ chơi", "hud_play", true),
            Triple("Dự đoán pin", "hud_batpred", true)
        ))
        put(b, text("Máy chủ đo ping", 12f, sub), 12)
        val hosts = listOf("8.8.8.8:53", "1.1.1.1:443")
        val cur = p.getString("ping_host", hosts[0]) ?: hosts[0]
        choice(b, listOf("Google", "Cloudflare", if (cur in hosts) "Khác…" else "Khác: $cur"), hosts.indexOf(cur).let { if (it < 0) 2 else it }) { i ->
            if (i < 2) { p.edit().putString("ping_host", hosts[i]).apply() }
            else {
                val et = EditText(this)
                et.setText(if (cur in hosts) "" else cur)
                et.hint = "máy-chủ:cổng, ví dụ 103.1.2.3:443"
                et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
                AlertDialog.Builder(this).setTitle("Máy chủ đo ping").setView(et)
                    .setMessage("Đo thời gian kết nối TCP tới máy chủ game của bạn (nếu biết địa chỉ và cổng).")
                    .setPositiveButton("Lưu") { _, _ ->
                        val t = et.text.toString().trim()
                        if (t.isNotEmpty()) p.edit().putString("ping_host", t).apply()
                        rebuild()
                    }.setNegativeButton("Hủy") { _, _ -> rebuild() }.show()
            }
        }
        seek(b, "Cỡ chữ", "hud_size", 9, 20, 12)
        seek(b, "Độ đậm nền", "hud_alpha", 20, 100, 80, { "$it%" })
        swKey(b, "Khoá vị trí", "Cảm ứng xuyên qua khung, không vướng khi đang chơi", "hud_lock", false)
        note(b, "• FPS: Android không cho app đọc FPS của game khác. Khung hiện tần số quét màn hình (Hz); khi chơi game web trong Siso Browser thì hiện thêm FPS thật của trang.\n" +
            "• Nhiệt CPU chỉ hiện nếu máy cho đọc, nếu không chỉ có nhiệt độ pin.")
    }

    // ---- tâm ảo
    private fun crosshairSection() {
        section("Tâm ảo")
        val b = box()
        swc(b, "Hiện tâm ảo giữa màn hình", "Không chặn cảm ứng, chạm xuyên qua", p.getBoolean("ch_on", false)) { v ->
            if (v && !ensureOverlay()) false else { p.edit().putBoolean("ch_on", v).apply(); GameService.sync(this); true }
        }
        choice(b, GameService.CH_STYLES.toList(), p.getInt("ch_style", 0).coerceIn(0, GameService.CH_STYLES.size - 1)) { i ->
            p.edit().putInt("ch_style", i).apply(); GameService.sync(this)
        }
        // màu
        val cr = LinearLayout(this)
        cr.orientation = LinearLayout.HORIZONTAL
        cr.gravity = Gravity.CENTER
        val dots = ArrayList<View>()
        fun paintDots() {
            val s = p.getInt("ch_color", 0)
            dots.forEachIndexed { i, d ->
                d.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(GameService.CH_COLORS[i])
                    setStroke(dp(if (i == s) 3 else 1), if (i == s) fg else 0x55888888)
                }
            }
        }
        GameService.CH_COLORS.forEachIndexed { i, _ ->
            val d = View(this)
            d.setOnClickListener { p.edit().putInt("ch_color", i).apply(); paintDots(); GameService.sync(this) }
            dots.add(d)
            val lp = LinearLayout.LayoutParams(dp(34), dp(34))
            lp.setMargins(dp(6), 0, dp(6), 0)
            cr.addView(d, lp)
        }
        paintDots()
        put(b, cr, 10)
        seek(b, "Kích thước", "ch_size", 16, 160, 40, { "$it dp" })
        seek(b, "Độ đậm", "ch_alpha", 10, 100, 90, { "$it%" })
        seek(b, "Độ dày nét", "ch_thick", 50, 250, 100, { "$it%" })
        seek(b, "Lệch ngang", "ch_dx", -150, 150, 0, { "$it dp" })
        seek(b, "Lệch dọc", "ch_dy", -150, 150, 0, { "$it dp" })
    }

    // ---- huấn luyện viên AI (Gemini)
    private fun coachSection() {
        section("Hỗ trợ (dự đoán)")
        val b = box()
        val on = CoachService.running
        put(b, text("Phù hợp cho game MOBA", 14f, accent, true), 0)
        put(b, text("Trạng thái: " + if (on) "ĐANG BẬT" else "tắt", 13f, if (on) 0xFF16A34A.toInt() else sub, true), 6)
        note(b, "Cứ vài giây chụp màn hình game, nhờ Gemini nhận diện rồi vẽ mũi tên: hướng địch đang hiện trên màn hình, hướng skill, " +
            "và thời gian chạy tới điểm đánh dấu. Gemini trả lời trễ vài giây nên mũi tên đã được bù trước. Chỉ đoán những gì đang hiện trên màn hình.")
        fun keyField(kind: Int, label: String): EditText {
            put(b, text(label, 13f, fg, true), 12)
            val et = EditText(this)
            et.setText(Coach.savedKey(this, kind))
            et.hint = if (Coach.hasUserKey(this)) "Để trống = dùng chung khóa bạn đã dán ở ô kia"
            else if (Coach.builtIn(this, kind).isNotBlank()) "Đang dùng khóa có sẵn. Dán khóa của bạn thì khóa có sẵn tự tắt" else "Dán khóa Gemini API"
            et.setTextColor(fg); et.setHintTextColor(sub); et.textSize = 13f
            et.setSingleLine(true)
            et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            et.background = bgOf(sel, 10)
            et.setPadding(dp(12), dp(10), dp(12), dp(10))
            put(b, et, 4)
            return et
        }
        val etMove = keyField(Coach.MOVE, "Khóa cho hướng đi của địch")
        val etSkill = keyField(Coach.SKILL, "Khóa cho hướng skill")
        fun saveKeys() { Coach.saveKey(this, Coach.MOVE, etMove.text.toString()); Coach.saveKey(this, Coach.SKILL, etSkill.text.toString()) }
        note(b, "Hai khóa nên lấy từ hai dự án khác nhau để mỗi khóa có hạn mức riêng. Chỉ dán một khóa thì dùng chung cho cả hai (skill sẽ chụp thưa hơn). " +
            "Khóa chỉ lưu trên máy này. Ảnh màn hình được gửi tới Google khi bật, nên chỉ bật lúc đang chơi và đừng để thông báo riêng tư hiện trên game.")
        buttons(b,
            button("Lưu khóa", false) { saveKeys(); toast("Đã lưu khóa") },
            button(if (on) "Tắt huấn luyện viên" else "Bật huấn luyện viên", true) {
                if (on) CoachService.stop(this)
                else { saveKeys(); startActivity(Intent(this, CoachActivity::class.java)) }
                body.postDelayed({ if (!isFinishing) rebuild() }, 900)
            })
        seek(b, "Báo trước", "coach_ahead", 1000, 6000, 3000, { "%.1f giây".format(it / 1000f) }, { })
        seek(b, "Chụp mỗi", "coach_tick", 1500, 10000, 3000, { "%.1f giây".format(it / 1000f) }, { })
        seek(b, "Vị trí chữ dự đoán (từ trên xuống)", "coach_text_y", 10, 80, 30, { "$it%" }, { })
        swKey(b, "Mũi tên địch", "Chỉ vẽ khi chắc chắn địch tự di chuyển (đã trừ chuyển động của bạn và camera), kèm tên trên đầu", "coach_enemy", true) { }
        swKey(b, "Chỉ cảnh báo chung", "Không vẽ mũi tên, chỉ nhắc \"Có thể có địch gần\"", "coach_alert_only", false) { }
        swKey(b, "Tự bắt màu địch cho Dự đoán", "Gemini tìm thanh máu địch, app tự lấy màu rồi giao cho Dự đoán hướng đi (cần bật Dự đoán). Không cần chạm lấy màu", "coach_autocolor", true) { }
        swKey(b, "Mũi tên skill", "Hướng bay skill của bạn và của địch, ghi tên người tung", "coach_skill", true) { }
        swKey(b, "Thời gian tới điểm đánh dấu", "Đếm theo tốc độ chạy hiện tại của bạn", "coach_eta", true) { }
        note(b, "Khóa miễn phí có giới hạn số lượt gọi mỗi phút và mỗi ngày (Google có thể đổi). Chụp càng thưa thì dùng được càng lâu; gặp lỗi 429 app tự giãn ra. " +
            "Hình ảnh càng nhanh và đổi hướng gấp thì mũi tên càng dễ lệch.")
    }

    // ---- auto click
    private fun autoClickSection() {
        section("Auto Click")
        val b = box()
        val on = ClickerService.inst != null
        put(b, text("Dịch vụ Siso Auto Click: " + if (on) "ĐANG BẬT" else "chưa bật (cần bật trong Trợ năng)", 13f, if (on) 0xFF16A34A.toInt() else sub, true), 0)
        note(b, "Nhấp, vuốt, nhấn giữ tự động theo kịch bản, có thanh điều khiển nổi trên game.")
        buttons(b,
            button("Mở Auto Click", false) { startActivity(Intent(this, ClickerActivity::class.java)) },
            button("Hiện thanh ngay", true) {
                val svc = needService()
                if (svc != null) {
                    val cs = ClickerStore(this)
                    var name = cs.current
                    if (name.isBlank()) { name = "Kịch bản ${cs.scripts().size + 1}"; cs.current = name }
                    svc.begin(name)
                    moveTaskToBack(true)
                }
            })
    }

    // ---- tắt thông báo
    private fun dndSection() {
        section("Tắt thông báo khi chơi")
        val b = box()
        swc(b, "Tắt thông báo, vẫn nhận cuộc gọi", "Cho qua: cuộc gọi, người gọi lặp lại trong 15 phút, báo thức, âm thanh game", GameAssist.dndOn(this)) { v ->
            if (!GameAssist.hasDndAccess(this)) {
                toast("Cấp quyền “Không làm phiền” cho Siso Browser rồi quay lại")
                try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (e: Exception) { }
                false
            } else if (!GameAssist.setDnd(this, v)) { toast("Không đổi được chế độ không làm phiền"); false } else true
        }
        if (!GameAssist.hasDndAccess(this)) {
            buttons(b, button("Cấp quyền Không làm phiền", true) {
                try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) } catch (e: Exception) { }
            })
        }
        note(b, "Gạt tắt để trả lại đúng chế độ Không làm phiền như trước khi bật.")
    }

    // ---- độ sáng
    private fun brightnessSection() {
        section("Độ sáng màn hình")
        val b = box()
        if (!GameAssist.canWriteSettings(this)) {
            note(b, "Cần quyền “Sửa đổi cài đặt hệ thống” để chỉnh độ sáng khi đang ở trong game.", 0)
            buttons(b, button("Cấp quyền chỉnh độ sáng", true) {
                try { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) } catch (e: Exception) { }
            })
            return
        }
        val cur = GameAssist.brightness(this)
        val t = text("Độ sáng: ${cur * 100 / 255}%", 13f, fg)
        put(b, t, 0)
        val sb = SeekBar(this)
        sb.max = 254
        sb.progress = cur - 1
        sb.progressTintList = ColorStateList.valueOf(accent)
        sb.thumbTintList = ColorStateList.valueOf(accent)
        fun set(v: Int) { GameAssist.setBrightness(this, v); t.text = "Độ sáng: ${v.coerceIn(1, 255) * 100 / 255}%" }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, pr: Int, fromUser: Boolean) { if (fromUser) set(pr + 1) }
            override fun onStartTrackingTouch(s: SeekBar) { }
            override fun onStopTrackingTouch(s: SeekBar) { }
        })
        put(b, sb, 0)
        buttons(b,
            button("−  Giảm", false) { val v = (GameAssist.brightness(this) - 15).coerceAtLeast(1); set(v); sb.progress = v - 1 },
            button("+  Tăng", false) { val v = (GameAssist.brightness(this) + 15).coerceAtMost(255); set(v); sb.progress = v - 1 })
    }

    // ---- thiết bị
    private fun devicesSection() {
        section("Thiết bị kết nối")
        val b = box()
        val ds = GameAssist.devices(this)
        if (ds.isEmpty()) put(b, text("Không thấy thiết bị nào.", 13f, sub), 0)
        ds.forEachIndexed { i, d ->
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.addView(text(d.glyph, 18f, accent), LinearLayout.LayoutParams(dp(30), -2))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.addView(text(d.name, 14f, fg))
            col.addView(text(d.kind, 11f, sub))
            r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            put(b, r, if (i == 0) 0 else 10)
        }
        buttons(b, button("Làm mới", false) { rebuild() })
        note(b, "Hiện tay cầm, bàn phím, chuột, tai nghe / loa (kể cả Bluetooth), USB và mạng đang dùng.")
    }

    // ---- giờ chơi
    private fun playTimeSection() {
        section("Thời gian chơi")
        val b = box()
        val st = p.getLong("play_start", 0L)
        put(b, text(if (st > 0) "Đã chơi: " + fmtDur(System.currentTimeMillis() - st) else "Chưa tính giờ (bật thông số, tâm ảo hoặc bong bóng để bắt đầu)", 14f, fg, true), 0)
        seek(b, "Nhắc nghỉ sau", "rest_min", 0, 180, 0, { if (it == 0) "tắt" else "$it phút" }) { }
        buttons(b, button("Đặt lại giờ", false) {
            if (p.getLong("play_start", 0L) > 0L) p.edit().putLong("play_start", System.currentTimeMillis()).apply()
            rebuild()
        })
        note(b, "Giờ chơi tính từ lúc bật overlay và hiện trong khung thông số (mục “Giờ chơi”).")
    }

    // ---- macro
    private fun macroSection() {
        section("Macro")
        val b = box()
        val svc = ClickerService.inst
        if (svc == null) {
            note(b, "Cần bật dịch vụ Siso Auto Click trong Trợ năng để ghi và chạy macro.", 0)
            buttons(b, button("Bật trong Trợ năng", true) { openAccessibility() })
        }
        seek(b, "Số vòng lặp", "macro_loops", 0, 99, 1, { if (it == 0) "lặp đến khi dừng" else "$it" }) { }
        val scripts = ClickerStore(this).scripts()
        val running = svc?.game?.runningMacro()
        if (scripts.isEmpty()) note(b, "Chưa có macro. Bấm “Ghi macro mới”: chạm, vuốt, giữ trên game như bình thường, app ghi lại đúng nhịp để phát lại.", 12)
        scripts.forEach { s ->
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.addView(text(s.name, 14f, fg, true))
            col.addView(text("${s.acts.size} thao tác · ${Clk.MODE_NAMES.getOrElse(s.mode) { "" }.removePrefix("Chế độ ")}", 11f, sub))
            r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            val run = button(if (running == s.name) "■ Dừng" else "▶\uFE0E Chạy", running == s.name) {
                val g = needService()?.game
                if (g != null) { g.toggleMacro(s.name); window.decorView.postDelayed({ rebuild() }, 250) }
            }
            r.addView(run)
            val key = button("Gán phím", false) {
                if (needService() != null) captureKey("Gán phím cho “${s.name}”", "Nhấn phím trên bàn phím / tay cầm…") { code ->
                    if (!addBind(KeyBind(KeyBind.MACRO, intArrayOf(code), macro = s.name))) return@captureKey
                    toast("${GameAssist.keyName(code)} → chạy / dừng “${s.name}”")
                    rebuild()
                }
            }
            val klp = LinearLayout.LayoutParams(-2, -2)
            klp.leftMargin = dp(6)
            r.addView(key, klp)
            put(b, r, 12)
        }
        buttons(b,
            button("● Ghi macro mới", true) {
                val svc2 = needService()
                if (svc2 != null) {
                    val et = EditText(this)
                    et.setText("Macro ${scripts.size + 1}")
                    AlertDialog.Builder(this).setTitle("Tên macro").setView(et)
                        .setMessage("Sau khi bấm Ghi: mở game, bấm ● trên thanh nổi, thao tác, bấm ■ để dừng rồi ▣ để lưu.")
                        .setPositiveButton("Bắt đầu") { _, _ ->
                            val name = et.text.toString().trim().ifEmpty { "Macro ${scripts.size + 1}" }
                            ClickerStore(this).current = name
                            ClickerStore(this).putInt("mode", Clk.M_RECORD)
                            svc2.startSession(name, Clk.M_RECORD)
                            moveTaskToBack(true)
                        }.setNegativeButton("Hủy", null).show()
                }
            },
            button("Sửa trong Auto Click", false) { startActivity(Intent(this, ClickerActivity::class.java)) },
            top = 14)
    }

    // ---- gán phím
    private fun keysSection() {
        section("Gán phím (bàn phím / tay cầm thật)")
        val b = box()
        val ks = KeyMapStore(this)
        val svc = ClickerService.inst
        swc(b, "Bật gán phím", "Biến phím vật lý thành chạm trên màn hình để chơi game không hỗ trợ phím", ks.enabled) { v ->
            ks.enabled = v
            if (v && ClickerService.inst == null) openAccessibility()
            true
        }
        put(b, text("Dịch vụ Siso Auto Click: " + if (svc != null) "ĐANG BẬT" else "chưa bật", 12.5f, if (svc != null) 0xFF16A34A.toInt() else sub, true), 8)
        put(b, text(if (GameAssist.hasPhysicalInput()) "Đã thấy bàn phím / tay cầm đang kết nối." else "Chưa thấy bàn phím / tay cầm nào đang kết nối.", 12f, sub), 2)

        // chỉ áp dụng cho app
        val pkgLabel = if (ks.pkg.isEmpty()) "Mọi app" else appLabel(ks.pkg)
        val ar = LinearLayout(this)
        ar.orientation = LinearLayout.HORIZONTAL
        ar.gravity = Gravity.CENTER_VERTICAL
        val ac = LinearLayout(this)
        ac.orientation = LinearLayout.VERTICAL
        ac.addView(text("Chỉ áp dụng cho", 12f, sub))
        ac.addView(text(pkgLabel, 14f, fg, true))
        ar.addView(ac, LinearLayout.LayoutParams(0, -2, 1f))
        ar.addView(button("Chọn app", false) { pickApp() })
        put(b, ar, 12)

        // danh sách phím đã gán
        val binds = ks.list()
        if (binds.isEmpty()) note(b, "Chưa gán phím nào.", 12)
        binds.forEachIndexed { i, bd ->
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.addView(text(bd.label(), 14f, fg), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(text("✕", 16f, 0xFFDC2626.toInt(), true).also {
                it.setPadding(dp(14), dp(6), dp(6), dp(6))
                it.setOnClickListener { val l = ks.list(); if (i < l.size) { l.removeAt(i); ks.save(l) }; rebuild() }
            })
            put(b, r, 10)
        }

        buttons(b,
            button("＋ Phím → chạm", false) { addTap() },
            button("＋ Cần lái", false) { addStick() }, top = 14)
        buttons(b,
            button("＋ Phím → macro", false) { addMacroBind() },
            View(this), top = 6)
        note(b, "• Phím chạm: giữ phím = giữ ngón tay, nhả phím = nhấc ngón tay (bắn, nhảy, kỹ năng…).\n" +
            "• Cần lái: 4 phím điều khiển một cần ảo, bấm 2 phím được đi chéo.\n" +
            "• Chỉ nhận phím của thiết bị thật, không nhận bàn phím ảo. Cần gạt analog của tay cầm không đọc được, dùng nút bấm hoặc D-pad.\n" +
            "• Đang ở trong Siso Browser thì tạm ngừng để bạn còn chọn phím. Đổi chỗ các nút: xem mục “Đổi vị trí nút” bên dưới.")
    }

    // ---- đổi vị trí nút (tách riêng khỏi gán phím)
    private fun layoutSection() {
        section("Đổi vị trí nút")
        val b = box()
        put(b, text("Kéo các nút ảo tới chỗ tiện tay, hoặc tạo nút ảo thay cho nút gốc của game. Không cần bàn phím hay tay cầm.", 12.5f, sub), 2)
        buttons(b,
            button("Chỉnh vị trí nút trên game", true) {
                val s = needService()
                if (s != null) { s.game.editLayout(); moveTaskToBack(true) }
            }, top = 12)
        buttons(b,
            button("＋ Nút ảo dời chỗ", false) { addMoveBind() },
            button("＋ Nút ảo → macro", false) { addMacroButton() }, top = 6)
        note(b, "• Nút ảo dời chỗ: game không cho đổi chỗ nút, nên tạo một nút ảo ở chỗ tiện tay hơn. Chạm nút ảo = chạm vào nút gốc của game. Dạng cần ảo thì ngón kéo lệch bao nhiêu, điểm chạm gốc lệch theo bấy nhiêu. Tạo nút chỉ mất 2 lần chạm, không cần kéo từng dấu.\n" +
            "• Nút ảo → macro: một nút nổi trên màn hình, chạm để chạy / dừng macro. Đừng đặt nút ảo đúng chỗ macro sẽ chạm.\n" +
            "• Bấm “Chỉnh vị trí nút trên game” rồi mở game. ＋ Nút dời / ＋ Cần dời: chỉ cần chạm 2 lần — chạm đúng nút gốc của game, rồi chạm chỗ tiện tay muốn đặt nút ảo. ＋ Chạm: nhấn phím rồi chạm nút của game. Nút lệch thì kéo lại, chạm nút để đổi phím, ✕ để xoá, bấm Lưu để áp dụng. Vị trí lưu theo tỉ lệ màn hình.")
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    private fun pickApp() {
        val pm = packageManager
        val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        val labels = arrayOf("Mọi app") + list.map { it.first }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Chỉ áp dụng cho app").setItems(labels) { _, i ->
            KeyMapStore(this).pkg = if (i == 0) "" else list[i - 1].second
            rebuild()
        }.setNegativeButton("Hủy", null).show()
    }

    // ---------------------------------------------------------------- thêm phím gán

    private fun captureKey(title: String, msg: String, onKey: (Int) -> Unit) {
        val d = AlertDialog.Builder(this).setTitle(title).setMessage(msg).setNegativeButton("Hủy", null).create()
        d.setOnKeyListener { dlg, code, ev ->
            if (code == KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (ev.action == KeyEvent.ACTION_DOWN && ev.repeatCount == 0) {
                if (GameAssist.reserved(code)) toast("Phím này không gán được")
                else { dlg.dismiss(); onKey(code) }
            }
            true
        }
        d.show()
    }

    private fun taken(code: Int) = KeyMapStore(this).list().any { b -> b.keys.contains(code) }

    private fun addBind(b: KeyBind): Boolean {
        if (b.keys.any { taken(it) }) { toast("Phím này đã được gán, hãy xóa gán cũ trước"); return false }
        val ks = KeyMapStore(this)
        val l = ks.list()
        if (b.type == KeyBind.TAP) { b.x = 0.5f + 0.06f * (l.size % 5); b.y = 0.5f + 0.06f * (l.size % 5) }
        l.add(b)
        ks.save(l)
        return true
    }

    private fun addTap() {
        captureKey("Phím → chạm", "Nhấn phím trên bàn phím / tay cầm để gán…") { code ->
            if (addBind(KeyBind(KeyBind.TAP, intArrayOf(code)))) {
                toast("Đã gán ${GameAssist.keyName(code)}. Bấm “Chỉnh vị trí nút trên game” để chọn chỗ chạm")
                rebuild()
            }
        }
    }

    private fun addStick() {
        AlertDialog.Builder(this).setTitle("Cần lái").setItems(arrayOf("W A S D", "Phím mũi tên", "Tự chọn 4 phím")) { _, i ->
            fun finish(keys: IntArray) {
                if (addBind(KeyBind(KeyBind.STICK, keys, 0.2f, 0.7f, 0.12f))) {
                    toast("Đã thêm cần lái. Bấm “Chỉnh vị trí nút trên game” để đặt vào đúng cần của game")
                    rebuild()
                }
            }
            when (i) {
                0 -> finish(intArrayOf(KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D))
                1 -> finish(intArrayOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT))
                else -> {
                    val names = arrayOf("LÊN", "XUỐNG", "TRÁI", "PHẢI")
                    val got = IntArray(4)
                    fun step(n: Int) {
                        if (n == 4) { finish(got); return }
                        captureKey("Cần lái · phím ${names[n]}", "Nhấn phím cho hướng ${names[n]} (${n + 1}/4)…") { code ->
                            if (got.take(n).contains(code)) { toast("Phím trùng, chọn phím khác"); step(n) }
                            else { got[n] = code; step(n + 1) }
                        }
                    }
                    step(0)
                }
            }
        }.setNegativeButton("Hủy", null).show()
    }

    /** Nút ảo dời chỗ: tạo nút ảo ở chỗ khác, chạm nút ảo = chạm nút gốc của game. Chỗ đặt chỉnh bằng "Chỉnh vị trí nút trên game". */
    private fun addMoveBind() {
        val items = arrayOf("Nút bấm (chạm nút ảo = chạm nút gốc)", "Cần ảo (kéo ngón, điểm chạm gốc kéo theo)")
        AlertDialog.Builder(this).setTitle("Nút ảo dời chỗ").setItems(items) { _, i ->
            val ks = KeyMapStore(this)
            val l = ks.list()
            val o = 0.05f * (l.count { it.type == KeyBind.VBTN } % 6)
            l.add(KeyBind(KeyBind.VBTN, IntArray(0), 0.82f - o, 0.35f + o, 0.10f, "", 0.5f + o, 0.5f + o, i == 1))
            ks.save(l)
            toast("Đã thêm. Bấm “Chỉnh vị trí nút trên game”, kéo nút ảo tới chỗ tiện tay và vòng GỐC vào đúng nút của game")
            rebuild()
        }.setNegativeButton("Hủy", null).show()
    }

    /** Nút ảo nổi trên màn hình, chạm để chạy / dừng một macro. */
    private fun addMacroButton() {
        val scripts = ClickerStore(this).scripts()
        if (scripts.isEmpty()) { toast("Chưa có macro nào, hãy ghi macro trước"); return }
        AlertDialog.Builder(this).setTitle("Nút ảo chạy macro").setItems(scripts.map { it.name }.toTypedArray()) { _, i ->
            val ks = KeyMapStore(this)
            val l = ks.list()
            val o = 0.07f * (l.count { it.type == KeyBind.VMACRO } % 5)
            l.add(KeyBind(KeyBind.VMACRO, IntArray(0), 0.9f, 0.2f + o, macro = scripts[i].name))
            ks.save(l)
            toast("Đã thêm nút ảo cho “${scripts[i].name}”. Bấm “Chỉnh vị trí nút trên game” để đặt chỗ")
            rebuild()
        }.setNegativeButton("Hủy", null).show()
    }

    private fun addMacroBind() {
        val scripts = ClickerStore(this).scripts()
        if (scripts.isEmpty()) { toast("Chưa có macro nào, hãy ghi macro trước"); return }
        AlertDialog.Builder(this).setTitle("Chọn macro").setItems(scripts.map { it.name }.toTypedArray()) { _, i ->
            val s = scripts[i]
            captureKey("Gán phím cho “${s.name}”", "Nhấn phím trên bàn phím / tay cầm…") { code ->
                if (addBind(KeyBind(KeyBind.MACRO, intArrayOf(code), macro = s.name))) {
                    toast("${GameAssist.keyName(code)} → chạy / dừng “${s.name}”")
                    rebuild()
                }
            }
        }.setNegativeButton("Hủy", null).show()
    }
}
