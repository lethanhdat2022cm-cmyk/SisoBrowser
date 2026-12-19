package com.siso.browser

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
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
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.RequiresApi
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/**
 * Gán phím vật lý và macro, chạy bên trong dịch vụ Trợ năng ClickerService (dịch vụ này đã được phép lọc phím và gửi cử chỉ).
 *
 *  - Phím → chạm: giữ phím = giữ ngón tay trên điểm đã đặt, nhả phím = nhấc ngón tay.
 *  - 4 phím → cần lái ảo: kéo ngón tay từ tâm cần lái ra theo hướng phím (chéo khi bấm 2 phím).
 *  - Phím → macro: chạy / dừng một kịch bản đã ghi trong Auto Click.
 *
 * Chỉ nhận phím từ thiết bị thật (bàn phím, tay cầm, phím cứng), không nhận bàn phím ảo. Tạm ngừng khi đang ở trong Siso Browser
 * để còn bấm phím chọn trong màn hình cài đặt.
 */
class GameKeys(private val svc: ClickerService) {

    private companion object { const val SEG = 50L }

    private val store by lazy { KeyMapStore(svc) }
    private val ui = Handler(Looper.getMainLooper())
    private val wm by lazy { svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager }

    @Volatile var fgPkg = ""
        private set

    private fun dp(v: Int) = (v * svc.resources.displayMetrics.density).toInt()
    private fun toast(s: String) { ui.post { Toast.makeText(svc, s, Toast.LENGTH_SHORT).show() } }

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

    // ---------------------------------------------------------------- app đang mở phía trước

    private val imePkgs: Set<String> by lazy {
        try {
            (svc.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).enabledInputMethodList.map { it.packageName }.toSet()
        } catch (e: Exception) { emptySet() }
    }

    fun onWindow(pkg: String?, cls: String? = null) {
        if (pkg.isNullOrEmpty() || pkg == "android" || pkg == "com.android.systemui" || pkg in imePkgs) return
        // Cửa sổ nổi của chính Siso (nút ảo, dấu chỉnh phím, thanh chỉnh) cũng bắn sự kiện mang tên Siso. Chỉ màn hình (Activity) thật của Siso
        // mới tính là "đang ở trong Siso", nếu không bấm Lưu xong nút ảo tự ẩn vì tưởng đã rời game.
        if (pkg == svc.packageName && (cls == null || !cls.startsWith(svc.packageName + "."))) return
        if (pkg == svc.packageName && (editBar != null || SystemClock.uptimeMillis() < selfEvtUntil)) return
        // chính nút ảo của mình vừa hiện có thể bắn sự kiện cửa sổ mang tên app này: bỏ qua để khỏi tự ẩn
        if (pkg == svc.packageName && SystemClock.uptimeMillis() < selfEvtUntil) return
        val changed = pkg != fgPkg
        fgPkg = pkg
        watchOn()
        refreshVirtual()
        if (changed && pkg != svc.packageName) autoMenu(pkg)
    }

    private val homePkgs: Set<String> by lazy {
        try {
            svc.packageManager.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
        } catch (e: Exception) { emptySet() }
    }
    private val lastAuto = HashMap<String, Long>()

    /** Vào một app bất kì thì tự mở menu hỗ trợ game (nếu bật). Bỏ qua màn hình chính; cùng một app chỉ tự mở lại sau 30 giây. */
    private fun autoMenu(pkg: String) {
        if (!GameAssist.sp(svc).getBoolean("auto_menu", false)) return
        if (pkg in homePkgs) return
        val now = SystemClock.uptimeMillis()
        val last = lastAuto[pkg] ?: 0L
        if (last != 0L && now - last < 30000L) return
        lastAuto[pkg] = now
        ui.post { GameService.autoOpen() }
    }

    // ---------------------------------------------------------------- nhận phím

    private var cache: List<KeyBind> = emptyList()
    private var cacheVer = -1
    private val keyMap = HashMap<Int, Pair<KeyBind, Int>>()
    private val sticks = IdentityHashMap<KeyBind, BooleanArray>()

    private fun ensure() {
        val v = store.version
        if (v == cacheVer) return
        cacheVer = v
        releaseAll()
        sticks.clear()
        cache = store.list()
        keyMap.clear()
        cache.forEach { b -> b.keys.forEachIndexed { i, k -> keyMap[k] = Pair(b, i) } }
    }

    /** Trả true nếu phím đã được xử lý (app bên dưới sẽ không nhận phím này). */
    fun onKey(e: KeyEvent): Boolean {
        // trình chỉnh phím đang chờ một phím để gán cho nút
        val cap = capture
        if (cap != null) {
            val d0 = e.device
            if (d0 != null && d0.isVirtual) return false
            if (GameAssist.reserved(e.keyCode)) {
                if (e.keyCode == KeyEvent.KEYCODE_BACK && e.action == KeyEvent.ACTION_DOWN) { capture = null; toast("Đã hủy gán phím") }
                return false
            }
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { capture = null; cap(e.keyCode) }
            return true
        }
        if (!store.enabled) { if (held.isNotEmpty()) releaseAll(); return false }
        ensure()
        val entry = keyMap[e.keyCode] ?: return false
        val d = e.device
        if (d != null && d.isVirtual) return false
        if (fgPkg == svc.packageName) return false
        val only = store.pkg
        if (only.isNotEmpty() && fgPkg != only) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount > 0) return true
            press(entry.first, entry.second, true)
        } else if (e.action == KeyEvent.ACTION_UP) {
            press(entry.first, entry.second, false)
        }
        return true
    }

    private fun press(b: KeyBind, idx: Int, isDown: Boolean) {
        when (b.type) {
            KeyBind.TAP -> {
                val id = "t" + System.identityHashCode(b)
                if (isDown) {
                    val s = screen()
                    val x = b.x * s[0]; val y = b.y * s[1]
                    hold(id, x, y, x, y)
                } else release(id)
            }
            KeyBind.STICK -> {
                val dirs = sticks.getOrPut(b) { BooleanArray(4) }
                dirs[idx.coerceIn(0, 3)] = isDown
                updateStick(b, dirs)
            }
            KeyBind.MACRO -> if (isDown) toggleMacro(b.macro)
        }
    }

    private fun updateStick(b: KeyBind, dirs: BooleanArray) {
        // keys: 0 lên, 1 xuống, 2 trái, 3 phải
        val dx = (if (dirs[3]) 1 else 0) - (if (dirs[2]) 1 else 0)
        val dy = (if (dirs[1]) 1 else 0) - (if (dirs[0]) 1 else 0)
        val id = "s" + System.identityHashCode(b)
        if (dx == 0 && dy == 0) { release(id); return }
        if (Build.VERSION.SDK_INT < 26) { toast("Cần lái cần Android 8 trở lên"); return }
        val s = screen()
        val cx = b.x * s[0]; val cy = b.y * s[1]
        val rad = b.r * minOf(s[0], s[1])
        val len = hypot(dx.toFloat(), dy.toFloat())
        hold(id, cx + dx / len * rad, cy + dy / len * rad, cx, cy)
    }

    // ---------------------------------------------------------------- giữ nhiều ngón tay cùng lúc

    private class Held(var x: Float, var y: Float, var lx: Float, var ly: Float) {
        var stroke: GestureDescription.StrokeDescription? = null
        var ending = false
        val t0 = SystemClock.uptimeMillis()   // lúc bắt đầu đè: nút nhả nhanh (chạm) bị huỷ thì được bắn lại thành một cú chạm trọn vẹn
    }

    // ---- chẩn đoán nút ảo (bật trong bảng menu → Cài đặt → "Chẩn đoán nút ảo")
    @Volatile private var nSent = 0
    @Volatile private var nDone = 0
    @Volatile private var nCancel = 0
    @Volatile private var nRej = 0
    @Volatile private var nWd = 0
    @Volatile private var nDown = 0
    @Volatile private var nErr = 0
    @Volatile private var nRetry = 0
    @Volatile private var lastErr = ""
    fun diagReset() { nSent = 0; nDone = 0; nCancel = 0; nRej = 0; nWd = 0; nDown = 0; nErr = 0; nRetry = 0; lastErr = "" }
    fun diag(): String =
        "Nút ảo: ngón đang đè ${vDown.size}, điểm giữ ${held.size}, đã đè $nDown lần\n" +
        "Cử chỉ: gửi $nSent · xong $nDone · hệ thống huỷ $nCancel · từ chối $nRej · kẹt $nWd · lỗi $nErr · thử lại $nRetry" +
        (if (lastErr.isNotEmpty()) "\nLỗi cuối: $lastErr" else "")

    private val held = LinkedHashMap<String, Held>()
    private var inflight = false
    private var dirty = false
    private var cancelStreak = 0

    private fun hold(id: String, x: Float, y: Float, sx: Float, sy: Float, pump: Boolean = true) {
        if (Build.VERSION.SDK_INT < 26) { tapOnce(x, y); return }
        val h = held[id]
        if (h == null) held[id] = Held(x, y, sx, sy) else { h.x = x; h.y = y; h.ending = false }
        if (pump) pumpAny()
    }

    /** Nhả nút ảo: nhả điểm gốc chính và mọi điểm gốc thêm. */
    private fun releaseV(b: KeyBind, id: String) {
        vDown.remove(id)
        release(id, false)
        for (i in 0 until b.extra.size) release("$id#$i", false)
        pumpAny()   // nhả tất cả ngón của nút trong cùng một cử chỉ
    }

    private fun release(id: String, pump: Boolean = true) {
        val h = held[id] ?: return
        h.ending = true
        if (pump) pumpAny()
    }

    /** Các nút ảo đang bị ngón tay giữ (id → nút, vị trí ngón gần nhất) — để dựng lại khi hệ thống huỷ cử chỉ. */
    private class VPress(val b: KeyBind, var x: Float, var y: Float)
    private val vDown = LinkedHashMap<String, VPress>()
    private var inflightTok = 0

    private fun restoreHeld() {
        if (vDown.isEmpty()) return
        vDown.entries.toList().forEach { (id, p) -> vTouch(p.b, id, p.x, p.y) }
    }

    fun releaseAll() {
        sticks.values.forEach { java.util.Arrays.fill(it, false) }
        held.values.forEach { it.ending = true }
        pumpAny()
    }

    private fun tapOnce(x: Float, y: Float) {
        try {
            val p = Path(); p.moveTo(x, y)
            svc.dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0L, 50L)).build(), null, null)
        } catch (e: Exception) { }
    }

    private fun pumpAny() { if (Build.VERSION.SDK_INT >= 26) pump26() }

    private val cb = object : AccessibilityService.GestureResultCallback() {
        override fun onCompleted(g: GestureDescription?) {
            nDone++
            inflight = false; cancelStreak = 0
            if (dirty) { dirty = false; pumpAny() }
        }
        override fun onCancelled(g: GestureDescription?) {
            nCancel++
            inflight = false
            resetStrokes()
            // bị huỷ (thường do hệ thống huỷ khi có cảm ứng thật xen vào): thử lại nhiều lần, giãn dần, thay vì bỏ cuộc sau 3 lần
            if (held.isNotEmpty() && ++cancelStreak <= 12) { nRetry++; ui.postDelayed({ pumpAny() }, 35L) }
            else { held.clear(); cancelStreak = 0; ui.postDelayed({ restoreHeld() }, 250) }
        }
    }

    private fun resetStrokes() {
        // Cảm ứng thật (ngón trên nút ảo) luôn huỷ cử chỉ giả đang chạy. Nút đã nhả mà mới đè chưa lâu = một cú chạm bị huỷ giữa chừng:
        // giữ lại để bắn lại thành chạm trọn vẹn SAU khi cảm ứng thật đã xong, thay vì bỏ mất (game chỉ thấy đè rồi huỷ = không ăn).
        val now = SystemClock.uptimeMillis()
        held.entries.removeAll { it.value.ending && now - it.value.t0 > 400L }
        held.values.forEach { it.stroke = null; it.lx = it.x; it.ly = it.y }
    }

    /**
     * Mỗi lần có thay đổi (nhấn / nhả / đổi hướng) gửi một cử chỉ gồm mọi ngón đang giữ:
     * ngón đang giữ được "nối tiếp" (continueStroke) nên không bị nhấc lên giữa chừng, ngón mới bắt đầu mới, ngón nhả thì kết thúc.
     */
    @RequiresApi(26)
    private fun pump26() {
        if (inflight) { dirty = true; return }
        if (held.isEmpty()) return
        val b = GestureDescription.Builder()
        val gone = ArrayList<String>()
        var n = 0
        try {
            for ((id, h) in held) {
                if (n >= GestureDescription.getMaxStrokeCount()) break
                val path = Path()
                path.moveTo(h.lx, h.ly)
                if (h.x != h.lx || h.y != h.ly) path.lineTo(h.x, h.y)
                val cont = !h.ending
                val prev = h.stroke
                val st = if (prev == null) GestureDescription.StrokeDescription(path, 0L, SEG, cont)
                else prev.continueStroke(path, 0L, SEG, cont)
                h.stroke = st; h.lx = h.x; h.ly = h.y
                b.addStroke(st); n++
                if (h.ending) gone.add(id)
            }
            gone.forEach { held.remove(it) }
            if (n == 0) return
            inflight = true; dirty = false
            val tk = ++inflightTok
            // hệ thống đôi khi không gọi lại callback (cử chỉ bị bỏ): không canh thì inflight kẹt và mọi nút ảo ngừng hoạt động
            ui.postDelayed({
                if (inflight && inflightTok == tk) { nWd++; inflight = false; dirty = false; resetStrokes(); pumpAny() }
            }, 700L)
            if (svc.dispatchGesture(b.build(), cb, null)) nSent++
            else { nRej++; inflight = false; resetStrokes() }
        } catch (e: Exception) {
            nErr++; lastErr = (e.javaClass.simpleName + ": " + (e.message ?: "")).take(90)
            inflight = false
            resetStrokes()
        }
    }

    // ---------------------------------------------------------------- macro (kịch bản Auto Click chạy không cần thanh điều khiển)

    @Volatile private var macro: String? = null
    @Volatile private var macroToken = 0
    private var mt: HandlerThread? = null
    private var mh: Handler? = null

    fun runningMacro(): String? = macro

    fun toggleMacro(name: String) {
        if (macro != null) {
            macro = null; macroToken++
            toast("Đã dừng macro")
            return
        }
        val s = ClickerStore(svc).scripts().firstOrNull { it.name == name }
        if (s == null || s.acts.isEmpty()) { toast("Macro “$name” trống hoặc không còn"); return }
        val loops = GameAssist.sp(svc).getInt("macro_loops", 1)   // 0 = lặp đến khi dừng
        if (mh == null) { mt = HandlerThread("siso-macro").also { it.start() }; mh = Handler(mt!!.looper) }
        macro = name
        val token = ++macroToken
        mh?.post { playMacro(s, loops, token) }
        toast("Chạy macro “$name”" + if (loops == 0) " (lặp đến khi dừng)" else "")
    }

    private fun alive(token: Int) = macro != null && macroToken == token

    private fun sleepMs(ms: Long, token: Int): Boolean {
        var left = ms
        while (left > 0) {
            if (!alive(token)) return false
            val step = minOf(left, 40L)
            try { Thread.sleep(step) } catch (e: InterruptedException) { return false }
            left -= step
        }
        return alive(token)
    }

    private fun strokeOf(a: Act): GestureDescription.StrokeDescription {
        val p = Path()
        p.moveTo(a.x.coerceAtLeast(1f), a.y.coerceAtLeast(1f))
        if (a.type == Clk.SWIPE) p.lineTo(a.x2.coerceAtLeast(1f), a.y2.coerceAtLeast(1f))
        return GestureDescription.StrokeDescription(p, 0L, a.dur.coerceIn(1L, GestureDescription.getMaxGestureDuration()))
    }

    private fun sendBlocking(g: GestureDescription, maxMs: Long) {
        val latch = CountDownLatch(1)
        val ok = svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!ok) return
        try { latch.await(maxMs + 2000L, TimeUnit.MILLISECONDS) } catch (e: InterruptedException) { }
    }

    private fun playMacro(s: Script, loops: Int, token: Int) {
        var n = 0
        val t0 = SystemClock.uptimeMillis()
        try {
            while (alive(token)) {
                if (s.mode == Clk.M_SYNC) {
                    val b = GestureDescription.Builder()
                    s.acts.take(GestureDescription.getMaxStrokeCount()).forEach { b.addStroke(strokeOf(it)) }
                    sendBlocking(b.build(), 1000L)
                    if (!sleepMs(s.acts.first().delay.coerceAtLeast(1L), token)) break
                } else {
                    for (a in s.acts) {
                        if (!alive(token)) break
                        var r = 0
                        val times = a.repeat.coerceAtLeast(1)
                        while (r < times && alive(token)) {
                            sendBlocking(GestureDescription.Builder().addStroke(strokeOf(a)).build(), a.dur)
                            r++
                            if (!sleepMs(a.delay.coerceAtLeast(1L), token)) break
                        }
                    }
                }
                n++
                if (loops > 0 && n >= loops) break
            }
        } catch (e: Exception) {
            toast("Macro dừng do lỗi: ${e.message}")
        } finally {
            if (macroToken == token) {
                macro = null
                val sec = (SystemClock.uptimeMillis() - t0) / 1000
                toast("Macro xong: $n vòng, ${sec / 60}:${"%02d".format(sec % 60)}")
            }
        }
    }

    // ---------------------------------------------------------------- nút ảo hiện trên màn hình (dời chỗ / chạy macro)

    private val vviews = ArrayList<Pair<KeyBind, View>>()
    private var vKey = ""
    private var closed = false
    private var watching = false
    @Volatile private var selfEvtUntil = 0L

    /** Cứ 1,5 giây kiểm tra lại: bật / tắt Gán phím, lưu nút mới, đổi app hay xoay màn hình đều tự dựng lại các nút ảo. */
    private val watch = object : Runnable {
        override fun run() {
            if (closed) return
            refreshVirtual()
            ui.postDelayed(this, 1500L)
        }
    }

    private fun watchOn() {
        if (watching || closed) return
        watching = true
        ui.postDelayed(watch, 1500L)
    }

    private fun vId(b: KeyBind) = "v" + System.identityHashCode(b)

    /** Hiện các nút ảo khi Gán phím đang bật và đang ở đúng app; ẩn khi chỉnh phím hoặc đang ở trong Siso Browser. */
    private fun refreshVirtual() {
        if (closed) return
        val want = store.enabled && editBar == null && fgPkg.isNotEmpty() && fgPkg != svc.packageName &&
            (store.pkg.isEmpty() || fgPkg == store.pkg)
        val key = if (want) {
            val sc = screen()
            "${store.version}|${sc[0]}x${sc[1]}"
        } else ""
        if (key == vKey) return
        removeVirtual()
        vKey = key
        if (!want) return
        val all = store.list()
        all.filter { it.isVirtual }.forEach { addVirtual(it, all) }
    }

    private fun removeVirtual() {
        vviews.forEach { (b, v) ->
            if (b.type == KeyBind.VBTN) releaseV(b, vId(b))
            try { wm.removeView(v) } catch (e: Exception) { }
        }
        vviews.clear()
        vDown.clear()
        vKey = ""
    }

    private fun addVirtual(b: KeyBind, all: List<KeyBind>) {
        val acc = SisoTheme.accent(svc)
        val sc = screen()
        val vis = sizeFor(b, sc)
        val size = winSize(b, sc)             // cửa sổ = vùng chạm (≥ hình hiển thị)
        val root = android.widget.FrameLayout(svc)
        val v = TextView(svc)
        v.gravity = Gravity.CENTER
        v.setTextColor(Color.WHITE)
        v.textSize = 20f
        v.typeface = android.graphics.Typeface.DEFAULT_BOLD
        v.setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
        v.maxLines = 2
        v.ellipsize = android.text.TextUtils.TruncateAt.END
        v.text = markerText(b, false, all)   // số giống lúc chỉnh phím
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0x55808890)                        // xám trong
            setStroke(dp(2), 0xCCE0E4EC.toInt())
        }
        v.alpha = 0.6f   // mờ khi không chạm để còn nhìn thấy game
        // quầng sáng neon phía sau nút: sáng dần khi đang đè, viền đổi màu liên tục kiểu bàn phím RGB, nhả ra thì tắt
        val glowSize = minOf(size, (vis * 1.5f).toInt())
        val glowBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = glowSize / 2f
            setColors(intArrayOf((acc and 0xFFFFFF) or 0xAA000000.toInt(), acc and 0xFFFFFF))
        }
        val glow = View(svc)
        glow.background = glowBg
        glow.alpha = 0f
        root.addView(glow, android.widget.FrameLayout.LayoutParams(glowSize, glowSize, Gravity.CENTER))
        root.addView(v, android.widget.FrameLayout.LayoutParams(vis, vis, Gravity.CENTER))
        val vBg = v.background as GradientDrawable
        var rgb: android.animation.ValueAnimator? = null
        fun lit(on: Boolean) {
            rgb?.cancel(); rgb = null
            glow.animate().cancel()
            if (on) {
                v.alpha = 1f
                glow.animate().alpha(1f).setDuration(140L).start()
                val hsv = floatArrayOf(0f, 0.85f, 1f)
                var frame = 0
                val a = android.animation.ValueAnimator.ofFloat(0f, 360f)
                a.duration = 1400L
                a.repeatCount = android.animation.ValueAnimator.INFINITE
                a.interpolator = android.view.animation.LinearInterpolator()
                a.addUpdateListener {
                    if (frame++ % 2 != 0) return@addUpdateListener   // cập nhật nửa số khung hình cho nhẹ máy khi đang chơi game
                    hsv[0] = it.animatedValue as Float
                    val c = Color.HSVToColor(hsv)
                    vBg.setStroke(dp(3), c)
                    glowBg.setColors(intArrayOf((c and 0xFFFFFF) or 0xAA000000.toInt(), c and 0xFFFFFF))
                }
                a.start(); rgb = a
            } else {
                v.alpha = 0.6f
                glow.animate().alpha(0f).setDuration(220L).start()
                vBg.setStroke(dp(2), 0xCCE0E4EC.toInt())
            }
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(x: View) { }
            override fun onViewDetachedFromWindow(x: View) { rgb?.cancel(); rgb = null }
        })
        val lp = overlayLp(size, size)
        lp.x = (b.x * sc[0] - size / 2f).toInt()
        lp.y = (b.y * sc[1] - size / 2f).toInt()
        val id = vId(b)
        var lead = -1   // ngón đang điều khiển nút này (các ngón thêm trên cùng cửa sổ không làm mất nút)
        fun rawOf(e: MotionEvent, i: Int) = Pair(e.rawX - e.getX(0) + e.getX(i), e.rawY - e.getY(0) + e.getY(i))
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> if (lead == -1) {
                    val i = e.actionIndex
                    lead = e.getPointerId(i)
                    lit(true)
                    nDown++
                    if (b.type == KeyBind.VMACRO) toggleMacro(b.macro)
                    else { val (rx, ry) = rawOf(e, i); vDown[id] = VPress(b, rx, ry); vTouch(b, id, rx, ry) }
                }
                MotionEvent.ACTION_MOVE -> if (b.type == KeyBind.VBTN && b.follow && lead != -1) {
                    val i = e.findPointerIndex(lead)
                    if (i >= 0) { val (rx, ry) = rawOf(e, i); vDown[id]?.let { it.x = rx; it.y = ry }; vTouch(b, id, rx, ry) }
                }
                MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == lead) {
                    // ngón chính nhấc lên nhưng còn ngón khác trên nút: ngón đó giữ tiếp, không nhả nút
                    val j = (0 until e.pointerCount).firstOrNull { it != e.actionIndex }
                    if (j != null) lead = e.getPointerId(j)
                    else { lead = -1; lit(false); if (b.type == KeyBind.VBTN) releaseV(b, id) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    lead = -1
                    lit(false)
                    if (b.type == KeyBind.VBTN) releaseV(b, id)
                }
            }
            true
        }
        selfEvtUntil = SystemClock.uptimeMillis() + 800L
        try { wm.addView(root, lp); vviews.add(Pair(b, root)) } catch (e: Exception) { toast("Không hiện được nút ảo: ${e.message}") }
    }

    /**
     * Ngón tay đang ở (rx, ry) trên nút ảo → chạm vào nút gốc (tx, ty) của game.
     * Nút thường: chạm đúng nút gốc. Cần ảo: ngón lệch khỏi tâm nút ảo bao nhiêu thì điểm chạm lệch khỏi tâm cần gốc bấy nhiêu (tối đa bán kính r).
     */
    private fun vTouch(b: KeyBind, id: String, rx: Float, ry: Float) {
        val s = screen()
        val gx = b.tx * s[0]; val gy = b.ty * s[1]
        if (!b.follow) {
            // 1 nút ảo = nhiều thao tác: chạm điểm gốc chính + mọi điểm gốc thêm trong CÙNG một cử chỉ
            hold(id, gx, gy, gx, gy, b.extra.isEmpty())
            b.extra.forEachIndexed { i, p -> hold("$id#$i", p[0] * s[0], p[1] * s[1], p[0] * s[0], p[1] * s[1], i == b.extra.size - 1) }
            return
        }
        val rad = b.r * minOf(s[0], s[1])
        var dx = rx - b.x * s[0]
        var dy = ry - b.y * s[1]
        val len = hypot(dx, dy)
        if (len > rad && len > 0f) { dx = dx / len * rad; dy = dy / len * rad }
        hold(id, gx + dx, gy + dy, gx, gy)
    }

    // ---------------------------------------------------------------- trình chỉnh phím ngay trên màn hình game

    private class Marker(val bind: KeyBind, val root: android.widget.FrameLayout, val label: TextView, val lp: WindowManager.LayoutParams, var size: Int, val target: Boolean = false, var ring: View? = null, var ex: Int = -1)

    private val markers = ArrayList<Marker>()
    private var editBar: View? = null
    private var editBinds: MutableList<KeyBind>? = null

    /** Đang chờ người dùng nhấn một phím vật lý để gán (trình chỉnh phím). */
    @Volatile private var capture: ((Int) -> Unit)? = null

    fun editing() = editBar != null

    private fun overlayLp(w: Int, h: Int): WindowManager.LayoutParams {
        val p = WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                // mỗi nút ảo là một cửa sổ riêng: không có cờ này thì ngón thứ hai chạm sang cửa sổ khác bị dồn về cửa sổ của ngón thứ nhất
                // (thành ACTION_POINTER_DOWN, bị bỏ qua) nên 2 thao tác cùng lúc không nhận
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH, PixelFormat.TRANSLUCENT)
        p.gravity = Gravity.TOP or Gravity.START
        return p
    }

    private fun sizeFor(b: KeyBind, s: IntArray, target: Boolean = false): Int = when {
        b.type == KeyBind.STICK || (b.type == KeyBind.VBTN && b.follow) -> maxOf(dp(84), (2 * b.r * minOf(s[0], s[1])).toInt())
        b.type == KeyBind.VBTN -> if (target) dp(44) else dp(60)
        b.type == KeyBind.VMACRO -> dp(60)
        else -> dp(52)
    }

    /** Kích thước cửa sổ = vùng chạm. Nút ảo (không phải vòng GỐC) nhân thêm hệ số hit; còn lại bằng hình hiển thị. */
    private fun winSize(b: KeyBind, s: IntArray, target: Boolean = false): Int {
        val base = sizeFor(b, s, target)
        return if (!target && b.isVirtual) (base * b.hit.coerceIn(KeyBind.HIT_MIN, KeyBind.HIT_MAX)).toInt() else base
    }

    private fun place(m: Marker) {
        val s = screen()
        m.size = winSize(m.bind, s, m.target)
        val vis = sizeFor(m.bind, s, m.target) - dp(8)
        m.label.layoutParams = android.widget.FrameLayout.LayoutParams(vis, vis, Gravity.CENTER)
        val cx = if (m.ex >= 0) m.bind.extra[m.ex][0] else if (m.target) m.bind.tx else m.bind.x
        val cy = if (m.ex >= 0) m.bind.extra[m.ex][1] else if (m.target) m.bind.ty else m.bind.y
        m.lp.width = m.size; m.lp.height = m.size
        m.lp.x = (cx * s[0] - m.size / 2f).toInt()
        m.lp.y = (cy * s[1] - m.size / 2f).toInt()
        try { wm.updateViewLayout(m.root, m.lp) } catch (e: Exception) { }
    }

    /** Số thứ tự của nút trong danh sách (không tính phím → macro vì không hiện trên màn hình). 0 nếu không có. */
    private fun numOf(b: KeyBind, list: List<KeyBind>?): Int =
        (list?.filter { it.type != KeyBind.MACRO }?.indexOfFirst { it === b } ?: -1) + 1

    /** Chữ ở giữa nút: SỐ THỨ TỰ to ở giữa, bên dưới chữ nhỏ (tên phím / "gốc" / tên macro). Nút ảo và vòng GỐC chung một số. */
    private fun markerText(b: KeyBind, target: Boolean = false, list: List<KeyBind>? = editBinds, ex: Int = -1): CharSequence {
        val n = numOf(b, list).takeIf { it > 0 }?.toString() ?: "•"
        val sub = when {
            b.type == KeyBind.STICK -> b.keys.joinToString(" ") { GameAssist.keyName(it) }
            b.type == KeyBind.VBTN -> if (target) (if (ex >= 0) "gốc ${ex + 2}" else "gốc") else ""
            b.type == KeyBind.VMACRO -> b.macro
            b.keys.isNotEmpty() -> GameAssist.keyName(b.keys[0])
            else -> ""
        }
        if (sub.isEmpty()) return n
        val sb = android.text.SpannableStringBuilder(n + "\n" + sub)
        sb.setSpan(android.text.style.RelativeSizeSpan(0.55f), n.length + 1, sb.length, 0)
        return sb
    }

    private fun renumber() { markers.forEach { it.label.text = markerText(it.bind, it.target, ex = it.ex) } }

    /**
     * Một nút trên màn hình game: kéo để đổi chỗ, chạm để gán lại phím, ✕ để xoá.
     * Nút ảo dời chỗ có hai dấu: nút ảo (chỗ bạn bấm) và vòng GỐC nét đứt (chỗ chạm thật trong game).
     */
    private fun addMarker(b: KeyBind, target: Boolean = false, ex: Int = -1) {
        val acc = SisoTheme.accent(svc)
        val s = screen()
        val root = android.widget.FrameLayout(svc)
        val v = TextView(svc)
        v.gravity = Gravity.CENTER
        v.setTextColor(Color.WHITE)
        v.textSize = 20f
        v.typeface = android.graphics.Typeface.DEFAULT_BOLD
        v.setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())   // số luôn đọc được trên nền game
        v.maxLines = 2
        v.ellipsize = android.text.TextUtils.TruncateAt.END
        v.text = markerText(b, target, ex = ex)
        v.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (target) {   // vòng GỐC: xám trong, viền đứt
                setColor(0x33808890)
                setStroke(dp(2), 0xCCE0E4EC.toInt(), dp(6).toFloat(), dp(4).toFloat())
            } else {        // nút: xám trong
                setColor(0x66808890)
                setStroke(dp(2), 0xCCE0E4EC.toInt())
            }
        }
        val vis0 = sizeFor(b, s, target) - dp(8)
        val showHit = !target && b.isVirtual
        var ring: View? = null
        if (showHit) {   // khung nét đứt = vùng chạm thật của nút ảo
            ring = View(svc)
            root.addView(ring, android.widget.FrameLayout.LayoutParams(-1, -1))
        }
        root.addView(v, android.widget.FrameLayout.LayoutParams(vis0, vis0, Gravity.CENTER))
        val x = TextView(svc)
        x.text = "✕"; x.textSize = 11f; x.gravity = Gravity.CENTER; x.setTextColor(Color.WHITE)
        x.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFFE5484D.toInt()) }
        root.addView(x, android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP or Gravity.END))
        val size = winSize(b, s, target)
        val lp = overlayLp(size, size)
        val m = Marker(b, root, v, lp, size, target, ring, ex)
        styleRing(m, false)
        val cx = if (ex >= 0) b.extra[ex][0] else if (target) b.tx else b.x
        val cy = if (ex >= 0) b.extra[ex][1] else if (target) b.ty else b.y
        lp.x = (cx * s[0] - size / 2f).toInt(); lp.y = (cy * s[1] - size / 2f).toInt()
        x.setOnClickListener {
            if (m.ex >= 0) {   // xoá riêng một điểm gốc thêm
                val i = m.ex
                if (i < b.extra.size) b.extra.removeAt(i)
                try { wm.removeView(m.root) } catch (e: Exception) { }
                markers.remove(m)
                markers.filter { it.bind === b && it.ex > i }.forEach { it.ex-- }
                renumber()
                return@setOnClickListener
            }
            // xoá nút ảo thì xoá luôn cả cặp (nút ảo + vòng GỐC)
            editBinds?.remove(b)
            markers.filter { it.bind === b }.forEach { mk -> try { wm.removeView(mk.root) } catch (e: Exception) { } }
            markers.removeAll { it.bind === b }
            renumber()   // xoá một nút thì đánh số lại cho các nút còn lại
        }
        var ox = 0f; var oy = 0f; var sx = 0; var sy = 0; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { ox = e.rawX; oy = e.rawY; sx = lp.x; sy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot((e.rawX - ox).toDouble(), (e.rawY - oy).toDouble()) > dp(6)) moved = true
                    if (moved) {
                        lp.x = sx + (e.rawX - ox).toInt(); lp.y = sy + (e.rawY - oy).toInt()
                        try { wm.updateViewLayout(root, lp) } catch (ex: Exception) { }
                        val sc = screen()
                        val nx = ((lp.x + m.size / 2f) / sc[0]).coerceIn(0f, 1f)
                        val ny = ((lp.y + m.size / 2f) / sc[1]).coerceIn(0f, 1f)
                        if (m.ex >= 0) { b.extra[m.ex][0] = nx; b.extra[m.ex][1] = ny }
                        else if (target) { b.tx = nx; b.ty = ny } else { b.x = nx; b.y = ny }
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) {
                    if (b.type == KeyBind.TAP) rebind(m)
                    else if (showHit) selectMarker(m)
                }
            }
            true
        }
        try { wm.addView(root, lp); markers.add(m) } catch (e: Exception) { }
    }

    private var selMarker: Marker? = null

    private fun styleRing(m: Marker, selected: Boolean) {
        val r = m.ring ?: return
        val acc = SisoTheme.accent(svc)
        r.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(if (selected) (acc and 0x00FFFFFF) or 0x22000000 else 0x11FFFFFF)
            setStroke(dp(if (selected) 2 else 1), if (selected) acc else 0x99E0E4EC.toInt(), dp(5).toFloat(), dp(4).toFloat())
        }
    }

    /** Chạm một nút ảo trong lúc chỉnh: chọn nút đó để chỉnh vùng chạm (chạm lần nữa = bỏ chọn). */
    private fun selectMarker(m: Marker) {
        val was = selMarker
        selMarker?.let { styleRing(it, false) }
        if (was === m) { selMarker = null; toast("Bỏ chọn: nút Chạm − / + sẽ chỉnh tất cả nút ảo"); return }
        selMarker = m
        styleRing(m, true)
        toast("Đã chọn nút · vùng chạm ${(m.bind.hit * 100).toInt()}%")
    }

    /** Thêm một điểm gốc cho nút ảo đang chọn: 1 lần chạm nút ảo = chạm cùng lúc nhiều điểm trong game. */
    private fun addExtraTarget() {
        val m = selMarker
        val b = m?.bind
        if (m == null || b == null || b.type != KeyBind.VBTN || b.follow) {
            toast("Chạm chọn một nút ảo (nút thường, không phải cần) trước, rồi bấm ＋ Điểm gốc"); return
        }
        if (b.extra.size >= KeyBind.MAX_EXTRA) { toast("Tối đa ${KeyBind.MAX_EXTRA + 1} điểm cho một nút"); return }
        pickPoint("Chạm vào điểm thứ ${b.extra.size + 2} của game (chạm cùng lúc với nút này)") { x, y ->
            b.extra.add(floatArrayOf(x, y))
            addMarker(b, true, b.extra.size - 1)
            toast("Đã thêm điểm gốc ${b.extra.size + 1}. Kéo để chỉnh, ✕ để xoá riêng điểm đó, rồi bấm Lưu")
        }
    }

    /** Chỉnh vùng chạm của nút ảo đang chọn (hoặc tất cả nút ảo nếu chưa chọn nút nào). */
    private fun resizeHit(d: Float) {
        val targets = selMarker?.let { listOf(it) }
            ?: markers.filter { !it.target && it.bind.isVirtual }
        if (targets.isEmpty()) { toast("Chưa có nút ảo nào để chỉnh vùng chạm"); return }
        targets.forEach { it.bind.hit = (it.bind.hit + d).coerceIn(KeyBind.HIT_MIN, KeyBind.HIT_MAX); place(it) }
        val h = targets[0].bind.hit
        toast((if (selMarker != null) "Vùng chạm nút này: " else "Vùng chạm tất cả nút ảo: ") + "${Math.round(h * 100)}%" +
            if (h <= KeyBind.HIT_MIN) " (nhỏ nhất = bằng hình nút)" else "")
    }

    private fun keyTaken(code: Int, except: KeyBind?) = editBinds?.any { it !== except && it.keys.contains(code) } == true

    /** Chạm vào nút đã có: nhấn phím mới để đổi phím cho nút đó. */
    private fun rebind(m: Marker) {
        m.label.text = "…"
        toast("Nhấn phím mới cho nút này (Back để hủy)")
        capture = { code ->
            ui.post {
                if (keyTaken(code, m.bind)) toast("Phím này đã gán cho nút khác")
                else {
                    val k = m.bind.keys
                    k[0] = code
                }
                m.label.text = markerText(m.bind)
            }
        }
        ui.postDelayed({ if (capture != null && m.label.text.toString() == "…") { capture = null; m.label.text = markerText(m.bind) } }, 8000)
    }

    // ---- chọn điểm bằng cách chạm thẳng lên màn hình (thay cho kéo từng dấu bằng tay)

    private var pickLayer: View? = null

    private fun cancelPick() {
        pickLayer?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        pickLayer = null
    }

    /**
     * Phủ một lớp trong suốt lên game: chạm vào đâu thì trả về toạ độ (tỉ lệ 0..1) chỗ đó.
     * ring = chỗ đã chọn ở bước trước, hiện vòng nét đứt để biết đang ở đâu.
     */
    private fun pickPoint(msg: String, ring: FloatArray? = null, cb: (Float, Float) -> Unit) {
        cancelPick()
        val acc = SisoTheme.accent(svc)
        val sc = screen()
        val layer = android.widget.FrameLayout(svc)
        layer.setBackgroundColor(0x22000000)
        if (ring != null) {
            val d = dp(44)
            val rv = View(svc)
            rv.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x44FFB020)
                setStroke(dp(2), 0xFFFFB020.toInt(), dp(6).toFloat(), dp(4).toFloat())
            }
            layer.addView(rv, android.widget.FrameLayout.LayoutParams(d, d).apply {
                gravity = Gravity.TOP or Gravity.START
                leftMargin = (ring[0] * sc[0] - d / 2f).toInt(); topMargin = (ring[1] * sc[1] - d / 2f).toInt()
            })
        }
        val banner = LinearLayout(svc)
        banner.orientation = LinearLayout.HORIZONTAL
        banner.gravity = Gravity.CENTER_VERTICAL
        banner.setPadding(dp(14), dp(8), dp(6), dp(8))
        banner.background = ChamferDrawable(0xF00E1424.toInt(), acc, dp(1).toFloat(), dp(12).toFloat())
        banner.setOnClickListener { }   // nuốt chạm trên thanh, không tính là chọn điểm
        val t = TextView(svc)
        t.text = msg; t.textSize = 14f; t.setTextColor(Color.WHITE)
        banner.addView(t)
        val x = TextView(svc)
        x.text = "Hủy"; x.textSize = 14f; x.setTextColor(0xFFFF6B6B.toInt()); x.setPadding(dp(16), dp(6), dp(10), dp(6))
        x.setOnClickListener { cancelPick(); toast("Đã hủy") }
        banner.addView(x)
        layer.addView(banner, android.widget.FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(28) })
        layer.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val s2 = screen()
                val fx = (e.rawX / s2[0]).coerceIn(0f, 1f)
                val fy = (e.rawY / s2[1]).coerceIn(0f, 1f)
                cancelPick()
                cb(fx, fy)
            }
            true
        }
        try {
            wm.addView(layer, overlayLp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT))
            pickLayer = layer
        } catch (e: Exception) { toast("Không hiện được lớp chọn điểm") }
    }

    /** Thêm nút chạm mới: nhấn phím, rồi chạm đúng nút của game trên màn hình là xong. */
    private fun addTapFlow() {
        toast("Nhấn phím trên bàn phím / tay cầm để tạo nút (Back để hủy)")
        capture = { code ->
            ui.post {
                if (keyTaken(code, null)) toast("Phím này đã được gán")
                else pickPoint("Chạm vào nút của game cho phím “${GameAssist.keyName(code)}”") { x, y ->
                    val b = KeyBind(KeyBind.TAP, intArrayOf(code), x, y)
                    editBinds?.add(b); addMarker(b)
                    toast("Xong. Kéo để chỉnh lại nếu lệch")
                }
            }
        }
    }

    private fun addStickFlow() {
        if (editBinds?.any { it.type == KeyBind.STICK } == true) { toast("Đã có cần lái, xoá cần cũ rồi thêm lại nếu muốn đổi"); return }
        val sets = listOf(
            intArrayOf(KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_S, KeyEvent.KEYCODE_A, KeyEvent.KEYCODE_D),
            intArrayOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
        )
        val keys = sets.firstOrNull { ks -> ks.none { keyTaken(it, null) } }
        if (keys == null) { toast("W A S D và phím mũi tên đã được gán cho nút khác"); return }
        pickPoint("Chạm vào tâm cần lái của game (${keys.joinToString(" ") { GameAssist.keyName(it) }})") { x, y ->
            val b = KeyBind(KeyBind.STICK, keys, x, y, 0.12f)
            editBinds?.add(b); addMarker(b)
            toast("Xong. Chỉnh cỡ bằng Cần − / Cần +")
        }
    }

    /**
     * Thêm nút ảo dời chỗ, chỉ cần chạm 2 lần: (1) chạm đúng nút gốc của game, (2) chạm chỗ tiện tay muốn đặt nút ảo.
     * Chạm nút ảo = chạm vào nút gốc của game. follow = true: cần ảo, kéo ngón trong vòng thì điểm chạm thật kéo theo.
     */
    private fun addMoveFlow(follow: Boolean) {
        val what = if (follow) "CẦN" else "NÚT"
        pickPoint("Bước 1/2: chạm vào đúng $what của game") { gx, gy ->
            pickPoint("Bước 2/2: chạm vào chỗ muốn đặt ${what.lowercase()} ảo", floatArrayOf(gx, gy)) { vx, vy ->
                val b = KeyBind(KeyBind.VBTN, IntArray(0), vx, vy, 0.10f, "", gx, gy, follow)
                editBinds?.add(b); addMarker(b, false); addMarker(b, true)
                toast("Xong. Kéo để chỉnh lại nếu lệch, rồi bấm Lưu")
            }
        }
    }

    /** Mở trình chỉnh phím trên app đang mở (game): kéo, thêm, xoá, đổi phím cho từng nút rồi Lưu. */
    fun editLayout() {
        endEdit()
        selfEvtUntil = SystemClock.uptimeMillis() + 1500L
        val list = store.list()
        editBinds = list
        list.filter { it.type != KeyBind.MACRO }.forEach { addMarker(it, false); if (it.type == KeyBind.VBTN) { addMarker(it, true); it.extra.indices.forEach { i -> addMarker(it, true, i) } } }
        addEditBar()
        refreshVirtual()   // ẩn các nút ảo thật trong lúc chỉnh
        toast(if (list.isEmpty()) "Bấm ＋ Nút dời rồi chạm 2 lần: nút gốc của game, rồi chỗ muốn đặt. Xong bấm Lưu" else "Kéo nút để chỉnh lại. Chạm nút để đổi phím, ✕ để xoá. Xong bấm Lưu")
    }

    private fun addEditBar() {
        val acc = SisoTheme.accent(svc)
        val bar = LinearLayout(svc)
        bar.orientation = LinearLayout.VERTICAL
        bar.setPadding(dp(6), dp(4), dp(6), dp(4))
        bar.background = ChamferDrawable(0xF00E1424.toInt(), acc, dp(1).toFloat(), dp(12).toFloat())
        fun newRow(): LinearLayout {
            val r = LinearLayout(svc)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER
            bar.addView(r)
            return r
        }
        val row1 = newRow()
        val row2 = newRow()
        val row3 = newRow()
        fun btn(row: LinearLayout, t: String, col: Int, act: () -> Unit) {
            val v = TextView(svc)
            v.text = t; v.textSize = 13f; v.setTextColor(col); v.gravity = Gravity.CENTER
            v.setPadding(dp(10), dp(8), dp(10), dp(8))
            v.setOnClickListener { act() }
            row.addView(v)
        }
        btn(row1, "＋ Chạm", Color.WHITE) { addTapFlow() }
        btn(row1, "＋ Cần lái", Color.WHITE) { addStickFlow() }
        btn(row1, "＋ Nút dời", Color.WHITE) { addMoveFlow(false) }
        btn(row1, "＋ Cần dời", Color.WHITE) { addMoveFlow(true) }
        btn(row2, "Cần −", Color.WHITE) { resizeSticks(-0.02f) }
        btn(row2, "Cần +", Color.WHITE) { resizeSticks(0.02f) }
        btn(row3, "Vùng chạm −", Color.WHITE) { resizeHit(-0.1f) }
        btn(row3, "Vùng chạm +", Color.WHITE) { resizeHit(0.1f) }
        btn(row3, "＋ Điểm gốc", Color.WHITE) { addExtraTarget() }
        btn(row2, "↺ Khôi phục", 0xFFFFD60A.toInt()) { editLayout(); toast("Đã khôi phục bản đã lưu") }
        btn(row2, "Lưu", acc) {
            val l = editBinds
            if (l != null) {
                store.save(l)
                if (l.isNotEmpty() && !store.enabled) store.enabled = true
            }
            endEdit()
            toast("Đã lưu các nút")
        }
        btn(row2, "✕", 0xFFFF6B6B.toInt()) { endEdit(); toast("Đã hủy, giữ nguyên bản đã lưu") }
        val lp = overlayLp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
        lp.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        lp.y = dp(16)
        try { wm.addView(bar, lp); editBar = bar } catch (e: Exception) { toast("Không hiện được thanh chỉnh phím"); endEdit() }
    }

    private fun resizeSticks(d: Float) {
        // chỉnh cỡ cần lái và cần ảo dời chỗ (cả nút ảo lẫn vòng GỐC dùng chung bán kính)
        markers.filter { it.bind.type == KeyBind.STICK || (it.bind.type == KeyBind.VBTN && it.bind.follow) }
            .forEach { it.bind.r = (it.bind.r + d).coerceIn(0.04f, 0.3f); place(it) }
    }

    fun endEdit() {
        capture = null
        selMarker = null
        cancelPick()
        markers.forEach { try { wm.removeView(it.root) } catch (e: Exception) { } }
        markers.clear()
        editBar?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        editBar = null
        editBinds = null
        selfEvtUntil = SystemClock.uptimeMillis() + 2000L
        refreshVirtual()   // hiện lại các nút ảo theo bản vừa lưu
    }

    /** Màn hình xoay: đặt lại vị trí các nút theo tỉ lệ. */
    fun onRotate() { markers.forEach { place(it) }; refreshVirtual() }

    fun shutdown() {
        closed = true
        ui.removeCallbacks(watch)
        removeVirtual()
        releaseAll()
        endEdit()
        macro = null; macroToken++
        mt?.quitSafely(); mt = null; mh = null
    }
}
