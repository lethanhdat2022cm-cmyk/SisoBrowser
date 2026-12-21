package com.siso.browser

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/**
 * Auto Click toàn màn hình: dịch vụ Trợ năng gửi cử chỉ nhấp/vuốt/giữ,
 * thanh điều khiển và các điểm nhấp là cửa sổ nổi (TYPE_ACCESSIBILITY_OVERLAY, không cần quyền vẽ lên ứng dụng khác).
 */
class ClickerService : AccessibilityService() {

    companion object {
        @Volatile var inst: ClickerService? = null
        private const val SYSTEMUI = "com.android.systemui"
    }

    // ---------------------------------------------------------------- tự bấm "Bắt đầu ngay" ở hộp thoại thu màn hình/âm thanh của hệ thống
    @Volatile private var consentUntil = 0L

    /**
     * Gọi ngay trước khi mở hộp thoại xin quyền thu màn hình/âm thanh (Dịch giọng). Trong ~10 giây, nếu thấy nút xác nhận
     * của hộp thoại hệ thống (com.android.systemui) thì tự bấm. Chỉ đụng tới đúng hộp thoại đó, không đọc gì khác.
     */
    fun armConsent() {
        consentUntil = SystemClock.uptimeMillis() + 10000L
        ui.removeCallbacks(consentPoll)
        ui.postDelayed(consentPoll, 250L)
    }

    private val consentPoll = object : Runnable {
        override fun run() {
            if (SystemClock.uptimeMillis() >= consentUntil) return
            if (!tryConsent()) ui.postDelayed(this, 250L)
        }
    }

    private fun tryConsent(): Boolean {
        if (SystemClock.uptimeMillis() >= consentUntil) return true
        val root = try { rootInActiveWindow } catch (e: Throwable) { null } ?: return false
        try {
            if (root.packageName?.toString() != SYSTEMUI) return false
            var btn = root.findAccessibilityNodeInfosByViewId("android:id/button1")?.firstOrNull()
            if (btn == null) {
                for (t in arrayOf("Bắt đầu ngay", "Start now", "Bắt đầu")) {
                    btn = root.findAccessibilityNodeInfosByText(t)?.firstOrNull { it.isClickable || it.className?.toString()?.endsWith("Button") == true }
                    if (btn != null) break
                }
            }
            if (btn != null && btn.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) {
                consentUntil = 0L
                return true
            }
        } catch (e: Throwable) { }
        return false
    }

    private class Pt(val act: Act, val end: Boolean, val view: TextView, val lp: WindowManager.LayoutParams)

    private lateinit var wm: WindowManager
    private lateinit var store: ClickerStore
    /** Gán phím vật lý + macro (Hỗ trợ game). */
    val game = GameKeys(this)
    private val ui = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("siso-clicker").apply { start() }
    private val wh = Handler(worker.looper)
    private val rnd = java.util.Random()

    private var active = false
    private var script = Script("", Clk.M_SINGLE)
    private var bar: LinearLayout? = null
    private var barLp: WindowManager.LayoutParams? = null
    private var playBtn: TextView? = null
    private var moveBtn: TextView? = null
    private var recBtn: TextView? = null
    private val barButtons = ArrayList<View>()
    private val pts = ArrayList<Pt>()
    private var pointsShown = true
    @Volatile private var running = false
    private var recording = false
    private var recView: View? = null
    private var quickBtn: TextView? = null
    private var timerView: TextView? = null
    private var lastBarX = -1
    private var lastBarY = -1
    @Volatile private var runStart = 0L
    @Volatile private var progIdx = 0
    @Volatile private var progLoop = 0
    @Volatile private var deadline = 0L
    @Volatile var scheduledAt = 0L
    private var schedRun: Runnable? = null

    // ---------------------------------------------------------------- vòng đời dịch vụ

    override fun onServiceConnected() {
        super.onServiceConnected()
        inst = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        store = ClickerStore(this)
    }

    // ---------------------------------------------------------------- bấm đồng thời Tăng + Giảm âm lượng -> mở Launcher
    private var volUpAt = 0L
    private var volDownAt = 0L
    private var lastCombo = 0L

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (game.onKey(event)) return true   // phím đã gán trong Hỗ trợ game
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_VOLUME_UP && code != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        val now = SystemClock.uptimeMillis()
        if (event.action == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpAt = 0L else volDownAt = 0L
            return false
        }
        if (event.repeatCount > 0) return false
        if (code == KeyEvent.KEYCODE_VOLUME_UP) volUpAt = now else volDownAt = now
        if (volUpAt != 0L && volDownAt != 0L && Math.abs(volUpAt - volDownAt) < 400 && now - lastCombo > 1200) {
            lastCombo = now
            volUpAt = 0L; volDownAt = 0L
            val mode = OsActivity.liveMode ?: (if (OsDefault.get(this) == "pe") "pe" else "pc")
            try {
                startActivity(Intent(this, OsActivity::class.java)
                    .putExtra(OsActivity.EXTRA_MODE, mode)
                    .putExtra("show_tb", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            } catch (e: Exception) { }
            return true   // nuốt phím thứ hai để máy không đổi âm lượng
        }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val e = event ?: return
        if (e.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            game.onWindow(e.packageName?.toString(), e.className?.toString())
            if (consentUntil != 0L && e.packageName?.toString() == SYSTEMUI) ui.postDelayed({ tryConsent() }, 120L)
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        game.onRotate()
    }

    override fun onInterrupt() { stopRun(); game.releaseAll() }

    override fun onUnbind(intent: Intent?): Boolean {
        game.shutdown()
        endSession()
        inst = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cancelSchedule()
        game.shutdown()
        endSession()
        inst = null
        worker.quitSafely()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- tiện ích

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) {
        ui.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }

    private fun screen(): IntArray {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            intArrayOf(b.width(), b.height())
        } else {
            val p = Point()
            @Suppress("DEPRECATION") wm.defaultDisplay.getRealSize(p)
            intArrayOf(p.x, p.y)
        }
    }

    private fun overlayLp(w: Int, h: Int, touchable: Boolean): WindowManager.LayoutParams {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val p = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, f, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        return p
    }

    private fun drag(p: WindowManager.LayoutParams, target: View, onTap: (() -> Unit)? = null, onMove: () -> Unit): View.OnTouchListener {
        var ox = 0f; var oy = 0f; var sx = 0; var sy = 0; var moved = false
        return View.OnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { ox = e.rawX; oy = e.rawY; sx = p.x; sy = p.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot((e.rawX - ox).toDouble(), (e.rawY - oy).toDouble()) > dp(6)) moved = true
                    if (moved) {
                        p.x = sx + (e.rawX - ox).toInt()
                        p.y = sy + (e.rawY - oy).toInt()
                        try { wm.updateViewLayout(target, p) } catch (ex: Exception) { }
                        onMove()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap?.invoke()
            }
            true
        }
    }

    // ---------------------------------------------------------------- phiên làm việc

    fun startSession(name: String, forceMode: Int? = null) {
        endSession()
        val mode = forceMode ?: store.int("mode", Clk.M_SINGLE)
        val saved = store.scripts().firstOrNull { it.name == name }
        script = Script(name, mode, (saved?.acts ?: mutableListOf()).map { it.copy() }.toMutableList())
        active = true
        pointsShown = true
        buildBar()
        if (script.acts.isEmpty() && mode != Clk.M_RECORD) {
            addNew(if (mode == Clk.M_HOLD) Clk.HOLD else Clk.TAP)
        } else {
            script.acts.forEach { addPoint(it) }
        }
        applyRunUi()
    }

    fun endSession() {
        running = false
        if (!active) return
        stopRecordView()
        hideTimer()
        pts.forEach { try { wm.removeView(it.view) } catch (e: Exception) { } }
        pts.clear()
        barLp?.let { lastBarX = it.x; lastBarY = it.y }
        bar?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        bar = null; barLp = null; playBtn = null; moveBtn = null; recBtn = null; quickBtn = null
        barButtons.clear()
        recording = false
        active = false
    }

    // ---------------------------------------------------------------- thanh điều khiển

    private fun buildBar() {
        val dark = store.bool("barDark", false)
        val bs = dp(store.int("barSize", 40))
        val horizontal = store.bool("barH", false)
        val mode = script.mode
        val col = LinearLayout(this)
        col.orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.cornerRadius = bs.toFloat()
        bg.setColor(if (dark) 0xF01B2236.toInt() else 0xF0FFFFFF.toInt())
        col.background = bg
        col.setPadding(dp(4), dp(6), dp(4), dp(6))
        col.alpha = store.int("barAlpha", 85) / 100f
        val ink = if (dark) Color.WHITE else 0xFF1B2236.toInt()

        fun btn(t: String, color: Int = ink, act: () -> Unit): TextView {
            val v = TextView(this)
            v.text = t
            v.gravity = Gravity.CENTER
            v.textSize = 17f
            v.setTextColor(color)
            v.setOnClickListener { act() }
            col.addView(v, LinearLayout.LayoutParams(bs, bs))
            barButtons.add(v)
            return v
        }

        playBtn = btn("▶︎", 0xFF16A34A.toInt()) { togglePlay() }
        if (mode == Clk.M_RECORD) recBtn = btn("●", 0xFFDC2626.toInt()) { toggleRecord() }
        if (mode != Clk.M_RECORD) {
            btn("+") { addNew(if (mode == Clk.M_HOLD) Clk.HOLD else Clk.TAP) }
            if (mode == Clk.M_MULTI || mode == Clk.M_ALL) btn("↗︎") { addNew(Clk.SWIPE) }
            if (mode == Clk.M_ALL) btn("◉") { addNew(Clk.HOLD) }
            btn("−") { removeLast() }
        }
        btn("▣") { saveScript(true) }
        btn("◐") { togglePoints() }
        btn("⚙︎") { openApp(true) }
        if (store.bool("quick", false)) quickBtn = btn("⇄") { switchScript() }
        moveBtn = btn("✥") { }
        btn("⌂") { openApp(false) }
        btn("✕", 0xFFDC2626.toInt()) { endSession() }

        val s = screen()
        val lp = overlayLp(ViewGroupWrap, ViewGroupWrap, true)
        lp.x = if (lastBarX >= 0) lastBarX else s[0] - dp(70)
        lp.y = if (lastBarY >= 0) lastBarY else dp(160)
        barLp = lp
        bar = col
        moveBtn?.setOnTouchListener(drag(lp, col) { })
        try { wm.addView(col, lp) } catch (e: Exception) { toast("Không hiện được thanh điều khiển"); active = false }
    }

    private val ViewGroupWrap = WindowManager.LayoutParams.WRAP_CONTENT

    private fun bringBarToFront() {
        val b = bar ?: return
        val lp = barLp ?: return
        try { wm.removeView(b); wm.addView(b, lp) } catch (e: Exception) { }
    }

    private fun openApp(keepSession: Boolean) {
        if (keepSession) saveScript(false) else endSession()
        startActivity(Intent(this, ClickerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun applyRunUi() {
        val collapse = running && (store.bool("collapse", true) || store.bool("game", false))
        barButtons.forEach { b ->
            if (b !== playBtn && b !== moveBtn && b !== quickBtn) b.visibility = if (collapse) View.GONE else View.VISIBLE
        }
        playBtn?.text = if (running) "II" else "▶︎"
        if (!running) hideTimer()
        val hidePts = running && store.bool("game", false)
        val touchable = !running && pointsShown
        pts.forEach { p ->
            p.view.visibility = if (hidePts || !pointsShown) View.GONE else View.VISIBLE
            val f = if (touchable) p.lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                    else p.lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (f != p.lp.flags) {
                p.lp.flags = f
                try { wm.updateViewLayout(p.view, p.lp) } catch (e: Exception) { }
            }
        }
    }

    private fun togglePoints() {
        pointsShown = !pointsShown
        applyRunUi()
    }

    // ---------------------------------------------------------------- điểm nhấp

    private fun durFor(type: Int): Long = when (type) {
        Clk.SWIPE -> store.int("swipeMs", 300).toLong()
        Clk.HOLD -> store.int("holdMs", 800).toLong()
        else -> 50L
    }

    private fun addNew(type: Int) {
        if (running || recording || !active) return
        val s = screen()
        val off = (script.acts.size % 6) * dp(18)
        val a = Act(type, s[0] / 2f + off, s[1] / 2f + off, 0f, 0f, durFor(type), store.int("interval", 300).toLong())
        if (type == Clk.SWIPE) {
            a.x2 = (a.x - dp(120)).coerceAtLeast(10f)
            a.y2 = a.y
        }
        script.acts.add(a)
        addPoint(a)
    }

    private fun removeLast() {
        if (running || recording || script.acts.isEmpty()) return
        val a = script.acts.removeAt(script.acts.size - 1)
        val gone = pts.filter { it.act === a }
        gone.forEach { try { wm.removeView(it.view) } catch (e: Exception) { } }
        pts.removeAll(gone.toSet())
    }

    private fun addPoint(a: Act) {
        addPt(a, false)
        if (a.type == Clk.SWIPE) addPt(a, true)
        renumber()
        applyRunUi()
    }

    private fun addPt(a: Act, end: Boolean) {
        val size = dp(store.int("ptSize", 44))
        val dark = store.bool("ptDark", false)
        val col = when {
            a.type == Clk.SWIPE -> if (end) 0xFFF59E0B.toInt() else 0xFF22C55E.toInt()
            a.type == Clk.HOLD -> 0xFFA855F7.toInt()
            else -> 0xFF3B82F6.toInt()
        }
        val tv = TextView(this)
        tv.gravity = Gravity.CENTER
        tv.textSize = 13f
        tv.typeface = Typeface.DEFAULT_BOLD
        tv.setTextColor(if (dark) Color.WHITE else 0xFF111827.toInt())
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(ColorUtils.setAlphaComponent(if (dark) 0xFF111827.toInt() else col, if (dark) 200 else 90))
        g.setStroke(dp(2), col)
        tv.background = g
        tv.alpha = store.int("ptAlpha", 75) / 100f
        val p = overlayLp(size, size, true)
        val cx = if (end) a.x2 else a.x
        val cy = if (end) a.y2 else a.y
        p.x = (cx - size / 2f).toInt()
        p.y = (cy - size / 2f).toInt()
        tv.setOnTouchListener(drag(p, tv, { editPoint(a) }) {
            val c = size / 2f
            if (end) { a.x2 = p.x + c; a.y2 = p.y + c } else { a.x = p.x + c; a.y = p.y + c }
        })
        try { wm.addView(tv, p); pts.add(Pt(a, end, tv, p)) } catch (e: Exception) { }
    }

    private fun renumber() {
        pts.forEach { p ->
            val i = script.acts.indexOfFirst { it === p.act } + 1
            p.view.text = if (p.end) "$i'" else "$i"
        }
    }

    private fun saveScript(show: Boolean) {
        val name = script.name.ifBlank { "Kịch bản ${store.scripts().size + 1}" }
        script.name = name
        store.save(Script(name, script.mode, script.acts.map { it.copy() }.toMutableList()))
        store.current = name
        if (show) toast("Đã lưu: $name")
    }

    // ---------------------------------------------------------------- ghi lại

    private fun toggleRecord() {
        if (recording) { stopRecord(); return }
        if (running) stopRun()
        pts.forEach { try { wm.removeView(it.view) } catch (e: Exception) { } }
        pts.clear()
        script.acts.clear()
        recording = true
        recBtn?.text = "■"

        val box = FrameLayout(this)
        box.setBackgroundColor(0x22000000)
        val hint = TextView(this)
        hint.text = "Đang ghi: chạm, vuốt hoặc giữ như bình thường.\nBấm ■ trên thanh để dừng."
        hint.gravity = Gravity.CENTER
        hint.setTextColor(Color.WHITE)
        hint.setShadowLayer(6f, 0f, 0f, Color.BLACK)
        box.addView(hint, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))

        var downT = 0L; var lastUp = 0L
        var sx = 0f; var sy = 0f; var lx = 0f; var ly = 0f
        box.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downT = e.eventTime; sx = e.rawX; sy = e.rawY; lx = sx; ly = sy
                    if (lastUp > 0 && script.acts.isNotEmpty()) {
                        script.acts.last().delay = (downT - lastUp).coerceIn(20L, 60000L)
                    }
                }
                MotionEvent.ACTION_MOVE -> { lx = e.rawX; ly = e.rawY }
                MotionEvent.ACTION_UP -> {
                    lx = e.rawX; ly = e.rawY; lastUp = e.eventTime
                    val dur = (e.eventTime - downT).coerceAtLeast(1L)
                    val dist = hypot((lx - sx).toDouble(), (ly - sy).toDouble())
                    val a = when {
                        dist > dp(24) -> Act(Clk.SWIPE, sx, sy, lx, ly, dur.coerceAtLeast(80L), 300L)
                        dur > 450L -> Act(Clk.HOLD, sx, sy, 0f, 0f, dur, 300L)
                        else -> Act(Clk.TAP, sx, sy, 0f, 0f, dur.coerceIn(20L, 120L), 300L)
                    }
                    script.acts.add(a)
                    hint.text = "Đã ghi ${script.acts.size} thao tác.\nBấm ■ trên thanh để dừng."
                }
            }
            true
        }
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        try { wm.addView(box, p); recView = box } catch (e: Exception) { recording = false; recBtn?.text = "●"; return }
        bringBarToFront()
    }

    private fun stopRecordView() {
        recView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        recView = null
    }

    private fun stopRecord() {
        stopRecordView()
        recording = false
        recBtn?.text = "●"
        script.acts.forEach { addPoint(it) }
        toast("Đã ghi ${script.acts.size} thao tác")
    }

    // ---------------------------------------------------------------- chạy

    private fun togglePlay() { if (running) stopRun() else startRun() }

    private fun startRun() {
        if (recording) stopRecord()
        if (script.acts.isEmpty()) { toast("Chưa có điểm nhấp nào"); return }
        running = true
        runStart = SystemClock.uptimeMillis()
        progIdx = 0; progLoop = 0
        applyRunUi()
        showTimer()
        val snap = script.acts.map { it.copy() }
        val mode = script.mode
        val startDelay = store.int("startDelay", 0) * 1000L
        wh.post { loop(snap, mode, startDelay) }
    }

    private fun stopRun() {
        running = false
        ui.post { applyRunUi() }
    }

    private fun expired() = deadline > 0L && SystemClock.uptimeMillis() >= deadline

    private fun waitMs(ms: Long): Boolean {
        var left = ms
        while (left > 0) {
            if (!running || expired()) return false
            val step = minOf(left, 40L)
            try { Thread.sleep(step) } catch (e: InterruptedException) { return false }
            left -= step
        }
        return running
    }

    private fun gap(base: Long, jit: Int): Long {
        val j = if (jit > 0) rnd.nextInt(2 * jit + 1) - jit else 0
        return maxOf(1L, base + j)
    }

    private fun stroke(a: Act, px: Int, humanTap: Boolean): GestureDescription.StrokeDescription {
        val jx = if (px > 0) (rnd.nextInt(2 * px + 1) - px).toFloat() else 0f
        val jy = if (px > 0) (rnd.nextInt(2 * px + 1) - px).toFloat() else 0f
        val p = Path()
        p.moveTo((a.x + jx).coerceAtLeast(1f), (a.y + jy).coerceAtLeast(1f))
        if (a.type == Clk.SWIPE) p.lineTo((a.x2 + jx).coerceAtLeast(1f), (a.y2 + jy).coerceAtLeast(1f))
        var d = a.dur
        if (humanTap && a.type == Clk.TAP) d = 40L + rnd.nextInt(50)
        d = d.coerceIn(1L, GestureDescription.getMaxGestureDuration())
        return GestureDescription.StrokeDescription(p, 0L, d)
    }

    private fun send(g: GestureDescription, maxMs: Long): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val accepted = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!accepted) return false
        try { latch.await(maxMs + 2000L, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { }
        return ok
    }

    private fun loop(acts: List<Act>, mode: Int, startDelay: Long) {
        var n = 0
        val t0 = SystemClock.uptimeMillis()
        try {
            if (!waitMs(startDelay)) return
            val rm = store.runMode()
            val maxLoops = if (rm == 2) store.int("loops", 1).coerceAtLeast(1) else 0
            val limit = if (rm == 1) store.int("stopAfter", 0) * 1000L else 0L
            deadline = if (limit > 0L) SystemClock.uptimeMillis() + limit else 0L
            val rand = store.bool("rand", false)
            val jitMs = if (rand) store.int("randMs", 100) else 0
            val jitPx = if (rand) store.int("randPx", 5) else 0
            val interval = store.int("interval", 300).toLong()
            while (running && !expired()) {
                progLoop = n
                if (mode == Clk.M_SYNC) {
                    progIdx = acts.size
                    val b = GestureDescription.Builder()
                    acts.take(10).forEach { b.addStroke(stroke(it, jitPx, rand)) }
                    send(b.build(), 1000L)
                    if (!waitMs(gap(interval, jitMs))) break
                } else {
                    for ((idx, a) in acts.withIndex()) {
                        if (!running || expired()) break
                        progIdx = idx + 1
                        val times = a.repeat.coerceAtLeast(1)
                        var r = 0
                        while (r < times && running && !expired()) {
                            val g = GestureDescription.Builder().addStroke(stroke(a, jitPx, rand)).build()
                            send(g, a.dur)
                            r++
                            if (!waitMs(gap(a.delay, jitMs))) break
                        }
                        if (!running || expired()) break
                    }
                }
                if (!running || expired()) break
                n++
                if (maxLoops > 0 && n >= maxLoops) break
            }
        } catch (e: Exception) {
            toast("Auto Click dừng do lỗi: ${e.message}")
        } finally {
            deadline = 0L
            val loops = n
            val sec = (SystemClock.uptimeMillis() - t0) / 1000
            ui.post {
                val was = running
                running = false
                applyRunUi()
                if (loops > 0 || was) toast("Đã chạy $loops vòng trong ${sec / 60}:${"%02d".format(sec % 60)}")
            }
        }
    }

    // ---------------------------------------------------------------- hẹn giờ kịch bản (đồng hồ nổi)

    private val tick = object : Runnable {
        override fun run() {
            val t = timerView ?: return
            val sec = (SystemClock.uptimeMillis() - runStart) / 1000
            t.text = "%02d:%02d  ·  vòng %d  ·  %d/%d".format(sec / 60, sec % 60, progLoop + 1, progIdx, script.acts.size)
            ui.postDelayed(this, 500)
        }
    }

    private fun showTimer() {
        if (!store.bool("stimer", false)) return
        hideTimer()
        val tv = TextView(this)
        tv.textSize = 12f
        tv.setTextColor(Color.WHITE)
        tv.setPadding(dp(12), dp(6), dp(12), dp(6))
        val g = GradientDrawable()
        g.cornerRadius = dp(16).toFloat()
        g.setColor(0xB0000000.toInt())
        tv.background = g
        val p = overlayLp(ViewGroupWrap, ViewGroupWrap, false)
        p.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        p.y = dp(36)
        try { wm.addView(tv, p); timerView = tv; ui.post(tick) } catch (e: Exception) { }
    }

    private fun hideTimer() {
        ui.removeCallbacks(tick)
        timerView?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        timerView = null
    }

    // ---------------------------------------------------------------- chỉnh điểm, đổi kịch bản, áp dụng giao diện

    private fun editPoint(a: Act) {
        if (running || recording) return
        val i = script.acts.indexOfFirst { it === a }
        if (i < 0) return
        startActivity(Intent(this, PointEditActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("i", i))
    }

    fun actAt(i: Int): Act? = script.acts.getOrNull(i)

    fun actType(i: Int): Int = script.acts.getOrNull(i)?.type ?: Clk.TAP

    fun updateAct(i: Int, delay: Long, dur: Long, repeat: Int) {
        val a = script.acts.getOrNull(i) ?: return
        a.delay = delay.coerceIn(0L, 600000L)
        a.dur = dur.coerceIn(1L, 60000L)
        a.repeat = repeat.coerceIn(1, 9999)
        saveScript(false)
    }

    /** Áp khoảng nghỉ mới cho mọi điểm của kịch bản đang mở (trừ kịch bản Ghi lại, giữ nguyên nhịp đã ghi). */
    fun applyInterval(ms: Long) {
        if (!active || script.mode == Clk.M_RECORD) return
        script.acts.forEach { it.delay = ms }
        saveScript(false)
    }

    fun removeAt(i: Int) {
        if (running || recording) return
        val a = script.acts.getOrNull(i) ?: return
        script.acts.removeAt(i)
        val gone = pts.filter { it.act === a }
        gone.forEach { try { wm.removeView(it.view) } catch (e: Exception) { } }
        pts.removeAll(gone.toSet())
        renumber()
        saveScript(false)
    }

    private fun switchScript() {
        if (!active || recording) return
        saveScript(false)
        val l = store.scripts()
        if (l.size < 2) { toast("Cần ít nhất 2 kịch bản để đổi"); return }
        val i = l.indexOfFirst { it.name == script.name }
        val n = l[(i + 1) % l.size]
        running = false
        store.putInt("mode", n.mode)
        store.current = n.name
        startSession(n.name, n.mode)
        toast("Kịch bản: ${n.name}")
    }

    /** Áp dụng ngay kích thước, độ trong suốt, chế độ tối... lên thanh và điểm đang hiện. */
    fun refreshStyle() {
        if (!active || running || recording) return
        saveScript(false)
        startSession(script.name, script.mode)
    }

    // ---------------------------------------------------------------- khởi động tự động, hẹn giờ bắt đầu

    private fun launchApp(pkg: String): Boolean {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { startActivity(i); true } catch (e: Exception) { false }
    }

    /** Bấm BẮT ĐẦU: hiện thanh, và nếu đã chọn app khởi động tự động thì mở app đó rồi tự chạy sau N giây. */
    fun begin(name: String) {
        startSession(name)
        val pkg = store.str("autoApp", "")
        if (pkg.isNotBlank() && launchApp(pkg)) {
            val d = store.int("autoDelay", 3)
            toast("Tự chạy sau $d giây")
            ui.postDelayed({ if (active && !running) startRun() }, d * 1000L)
        }
    }

    fun scheduleStart(at: Long, name: String) {
        cancelSchedule()
        scheduledAt = at
        val r = Runnable {
            scheduledAt = 0L
            schedRun = null
            if (!active) startSession(name)
            val pkg = store.str("autoApp", "")
            if (pkg.isNotBlank() && launchApp(pkg)) {
                ui.postDelayed({ if (active && !running) startRun() }, store.int("autoDelay", 3) * 1000L)
            } else {
                startRun()
            }
        }
        schedRun = r
        ui.postDelayed(r, (at - System.currentTimeMillis()).coerceAtLeast(0L))
    }

    fun cancelSchedule() {
        schedRun?.let { ui.removeCallbacks(it) }
        schedRun = null
        scheduledAt = 0L
    }
}
