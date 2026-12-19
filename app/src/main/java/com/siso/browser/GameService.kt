package com.siso.browser

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.net.Uri
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.io.File
import java.util.Locale
import kotlin.math.hypot

/**
 * Overlay hỗ trợ chơi game, nổi trên mọi app: thông số (pin, nhiệt, RAM, xung, mạng, ping, FPS, giờ chơi),
 * tâm ảo (không chặn cảm ứng) và bong bóng 🎮 mở bảng điều khiển nhanh (độ sáng, không làm phiền, macro...).
 * Cần quyền "Hiển thị trên ứng dụng khác". Cài đặt chi tiết: GameActivity.
 */
class GameService : Service() {
    companion object {
        const val ACTION_SYNC = "com.siso.browser.GAME_SYNC"
        const val ACTION_STOP = "com.siso.browser.GAME_STOP"
        const val CHAN = "siso_game"
        const val NOTIF = 4108
        val CH_COLORS = intArrayOf(0xFF00FF66.toInt(), 0xFFFF3B30.toInt(), 0xFFFFFFFF.toInt(), 0xFF00E5FF.toInt(), 0xFFFFD60A.toInt(), 0xFFFF2DFF.toInt())
        val CH_STYLES = arrayOf("Dấu cộng", "Chấm", "Vòng tròn", "Chữ thập hở")

        fun need(c: Context): Boolean {
            val p = GameAssist.sp(c)
            return p.getBoolean("hud_on", false) || p.getBoolean("ch_on", false) || p.getBoolean("bubble_on", false)
        }

        /** Gọi sau khi đổi cài đặt: bật / tắt / cập nhật các overlay theo cấu hình. */
        fun sync(c: Context) {
            if (need(c) && Settings.canDrawOverlays(c)) {
                ContextCompat.startForegroundService(c, Intent(c, GameService::class.java).setAction(ACTION_SYNC))
            } else {
                c.stopService(Intent(c, GameService::class.java))
            }
        }
    }

    private lateinit var wm: WindowManager
    private val h = Handler(Looper.getMainLooper())
    private val p by lazy { GameAssist.sp(this) }

    private var hud: TextView? = null
    private var hudLp: WindowManager.LayoutParams? = null
    private var cross: CrossView? = null
    private var bubble: TextView? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var panel: LinearLayout? = null
    private var panelTitle: TextView? = null

    private var lastRx = 0L
    private var lastTx = 0L
    private var lastT = 0L
    @Volatile private var lastPing: Int? = null
    @Volatile private var pinging = false
    private var tickN = 0
    private var restDone = 0L
    private var cpuT: Double? = null

    private val tick = object : Runnable {
        override fun run() {
            try { update() } catch (e: Throwable) { }
            h.postDelayed(this, 1000)
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun accent() = SisoTheme.accent(this)

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (p.getLong("play_start", 0L) == 0L) p.edit().putLong("play_start", System.currentTimeMillis()).apply()
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (i?.action == ACTION_STOP) {
            p.edit().putBoolean("hud_on", false).putBoolean("ch_on", false).putBoolean("bubble_on", false).apply()
            stopSelf(); return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this) || !need(this)) { stopSelf(); return START_NOT_STICKY }
        applyConfig()
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Hỗ trợ game", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, GameService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(this, 2, Intent(this, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Hỗ trợ game đang bật")
            .setContentText("Chạm để mở cài đặt, hoặc bấm Tắt")
            .setContentIntent(open)
            .addAction(0, "Tắt", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF, n)
    }

    // ---------------------------------------------------------------- bật / tắt từng overlay theo cấu hình

    private fun lp(w: Int, hh: Int, touch: Boolean): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        f = f or if (touch) WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val l = WindowManager.LayoutParams(w, hh, type, f, PixelFormat.TRANSLUCENT)
        l.gravity = Gravity.TOP or Gravity.START
        return l
    }

    private fun applyConfig() {
        if (!need(this)) { stopSelf(); return }
        if (p.getBoolean("hud_on", false)) { if (hud == null) addHud(); styleHud() } else removeHud()
        if (p.getBoolean("ch_on", false)) { if (cross == null) addCross(); styleCross() } else removeCross()
        if (p.getBoolean("bubble_on", false)) { if (bubble == null) addBubble() } else { closePanel(); removeBubble() }
        h.removeCallbacks(tick)
        h.post(tick)
    }

    private fun removeView(v: View?) { if (v != null) try { wm.removeView(v) } catch (e: Exception) { } }
    private fun removeHud() { removeView(hud); hud = null; hudLp = null }
    private fun removeCross() { removeView(cross); cross = null }
    private fun removeBubble() { removeView(bubble); bubble = null; bubbleLp = null }

    /** Kéo để đổi vị trí; chạm nhẹ (không kéo) thì gọi onTap. */
    private fun makeDraggable(v: View, l: WindowManager.LayoutParams, kx: String, ky: String, onTap: (() -> Unit)?) {
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = l.x; oy = l.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot((e.rawX - sx).toDouble(), (e.rawY - sy).toDouble()) > dp(6)) moved = true
                    if (moved) {
                        l.x = ox + (e.rawX - sx).toInt(); l.y = oy + (e.rawY - sy).toInt()
                        try { wm.updateViewLayout(view, l) } catch (x: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) p.edit().putInt(kx, l.x).putInt(ky, l.y).apply() else onTap?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    // ---------------------------------------------------------------- thông số

    private fun addHud() {
        val t = TextView(this)
        t.typeface = Typeface.MONOSPACE
        t.setTextColor(Color.WHITE)
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        t.background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(Color.argb(200, 12, 15, 26)); setStroke(dp(1), 0x33FFFFFF) }
        val l = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true)
        l.x = p.getInt("hud_x", dp(12)); l.y = p.getInt("hud_y", dp(90))
        makeDraggable(t, l, "hud_x", "hud_y", null)
        try { wm.addView(t, l); hud = t; hudLp = l } catch (e: Exception) { }
    }

    private fun styleHud() {
        val t = hud ?: return
        val l = hudLp ?: return
        t.textSize = p.getInt("hud_size", 12).coerceIn(9, 20).toFloat()
        (t.background as? GradientDrawable)?.setColor(Color.argb(p.getInt("hud_alpha", 80).coerceIn(20, 100) * 255 / 100, 12, 15, 26))
        // khoá vị trí = cho cảm ứng xuyên qua, không vướng khi đang chơi
        val locked = p.getBoolean("hud_lock", false)
        val f = if (locked) (l.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv()
        else (l.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()) or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (f != l.flags) { l.flags = f; try { wm.updateViewLayout(t, l) } catch (e: Exception) { } }
    }

    private fun cpuGhz(): String? {
        var mx = 0L
        try {
            val dirs = File("/sys/devices/system/cpu").listFiles { f -> f.name.matches(Regex("cpu\\d+")) } ?: return null
            for (d in dirs) {
                val v = File(d, "cpufreq/scaling_cur_freq").takeIf { it.canRead() }?.readText()?.trim()?.toLongOrNull() ?: continue
                if (v > mx) mx = v
            }
        } catch (e: Exception) { return null }
        return if (mx > 0) String.format(Locale.US, "%.2f GHz", mx / 1_000_000.0) else null
    }

    /** Nhiệt độ CPU nếu máy cho đọc (nhiều máy chặn, khi đó chỉ hiện nhiệt độ pin). */
    private fun readCpuTemp(): Double? {
        try {
            val zones = File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") } ?: return null
            var best: Double? = null
            for (z in zones) {
                val type = File(z, "type").takeIf { it.canRead() }?.readText()?.trim()?.lowercase() ?: continue
                if (!(type.contains("cpu") || type.contains("soc") || type.contains("tsens") || type.contains("big") || type.contains("little"))) continue
                val raw = File(z, "temp").takeIf { it.canRead() }?.readText()?.trim()?.toDoubleOrNull() ?: continue
                val v = if (raw > 1000) raw / 1000.0 else raw
                if (v in 10.0..120.0 && (best == null || v > best)) best = v
            }
            return best
        } catch (e: Exception) { return null }
    }

    private fun rate(b: Double): String = when {
        b >= 1048576 -> String.format(Locale.US, "%.1f MB/s", b / 1048576)
        b >= 1024 -> String.format(Locale.US, "%.0f KB/s", b / 1024)
        else -> String.format(Locale.US, "%.0f B/s", b)
    }

    private fun fmtDur(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    }

    private fun update() {
        tickN++
        val now = System.currentTimeMillis()
        val elapsed = now - p.getLong("play_start", now)
        panelTitle?.text = "Hỗ trợ game · " + fmtDur(elapsed)

        // nhắc nghỉ
        val rest = p.getInt("rest_min", 0)
        if (rest > 0) {
            val n = elapsed / 60000L / rest
            if (n > restDone) {
                restDone = n
                Toast.makeText(this, "Bạn đã chơi ${elapsed / 60000L} phút, nghỉ mắt một chút nhé", Toast.LENGTH_LONG).show()
            }
        }

        val t = hud ?: return
        fun on(k: String, d: Boolean = true) = p.getBoolean(k, d)
        val gb = 1024.0 * 1024 * 1024
        val L = ArrayList<String>()
        if (on("hud_bat") || on("hud_temp")) {
            val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (b != null) {
                val lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val chg = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                if (on("hud_bat") && lv >= 0) L.add("Pin " + (lv * 100 / sc) + "%" + if (chg) " (sạc)" else "")
                if (on("hud_temp")) {
                    L.add("Nhiệt pin " + String.format(Locale.US, "%.1f", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0) + "°C")
                    if (tickN % 3 == 1) cpuT = readCpuTemp()
                    cpuT?.let { L.add("Nhiệt CPU " + String.format(Locale.US, "%.0f", it) + "°C") }
                }
            }
        }
        if (on("hud_ram")) {
            val mi = ActivityManager.MemoryInfo()
            (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            L.add(String.format(Locale.US, "RAM %.1f/%.1f GB", (mi.totalMem - mi.availMem) / gb, mi.totalMem / gb))
        }
        if (on("hud_cpu")) cpuGhz()?.let { L.add("Xung $it") }
        if (on("hud_net")) {
            val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes()
            if (lastT > 0 && rx >= 0 && now > lastT) {
                val dt = (now - lastT) / 1000.0
                L.add("↓" + rate((rx - lastRx) / dt) + " ↑" + rate((tx - lastTx) / dt))
            }
            lastRx = rx; lastTx = tx; lastT = now
        }
        if (on("hud_ping")) {
            if (!pinging && tickN % 2 == 0) {
                pinging = true
                val host = p.getString("ping_host", "8.8.8.8:53") ?: "8.8.8.8:53"
                Thread { lastPing = GameAssist.pingMs(host); pinging = false }.start()
            }
            L.add("Ping " + (lastPing?.let { "$it ms" } ?: "--"))
        }
        if (on("hud_fps")) {
            val d = (getSystemService(DISPLAY_SERVICE) as DisplayManager).getDisplay(0)
            if (d != null) L.add("Màn hình " + Math.round(d.refreshRate) + " Hz")
            if (now - GameAssist.webFpsAt < 3000L) L.add("FPS trang web " + GameAssist.webFps)
        }
        if (on("hud_clock", false)) L.add(java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date(now)))
        if (on("hud_play")) L.add("Chơi " + fmtDur(elapsed))
        if (L.isEmpty()) L.add("SISO")
        t.text = L.joinToString("\n")
    }

    // ---------------------------------------------------------------- tâm ảo

    private class CrossView(c: Context) : View(c) {
        var style = 0
        var color = Color.GREEN
        var alphaPct = 100
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun shape(cv: Canvas, cx: Float, cy: Float, s: Float, col: Int, a: Int, extra: Float) {
            paint.color = col
            paint.alpha = a
            paint.strokeWidth = maxOf(2f, s / 14f) + extra
            paint.strokeCap = Paint.Cap.ROUND
            paint.style = Paint.Style.STROKE
            when (style) {
                0 -> { cv.drawLine(cx - s * .9f, cy, cx + s * .9f, cy, paint); cv.drawLine(cx, cy - s * .9f, cx, cy + s * .9f, paint) }
                1 -> { paint.style = Paint.Style.FILL; cv.drawCircle(cx, cy, maxOf(3f, s / 6f) + extra / 2, paint) }
                2 -> {
                    cv.drawCircle(cx, cy, s * .8f, paint)
                    paint.style = Paint.Style.FILL
                    cv.drawCircle(cx, cy, maxOf(2.5f, s / 12f) + extra / 2, paint)
                }
                else -> {
                    val g = s * .25f
                    cv.drawLine(cx - s * .9f, cy, cx - g, cy, paint); cv.drawLine(cx + g, cy, cx + s * .9f, cy, paint)
                    cv.drawLine(cx, cy - s * .9f, cx, cy - g, paint); cv.drawLine(cx, cy + g, cx, cy + s * .9f, paint)
                    paint.style = Paint.Style.FILL
                    cv.drawCircle(cx, cy, maxOf(2f, s / 16f) + extra / 2, paint)
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val s = minOf(width, height) / 2f
            val a = alphaPct.coerceIn(10, 100) * 255 / 100
            shape(canvas, cx, cy, s, Color.BLACK, a * 6 / 10, 3f)   // viền đen để thấy rõ trên nền sáng
            shape(canvas, cx, cy, s, color, a, 0f)
        }
    }

    private fun addCross() {
        val v = CrossView(this)
        val sz = dp(p.getInt("ch_size", 40).coerceIn(16, 160))
        val l = lp(sz, sz, false)
        l.gravity = Gravity.CENTER
        try { wm.addView(v, l); cross = v } catch (e: Exception) { }
    }

    private fun styleCross() {
        val v = cross ?: return
        v.style = p.getInt("ch_style", 0).coerceIn(0, CH_STYLES.size - 1)
        v.color = CH_COLORS[p.getInt("ch_color", 0).coerceIn(0, CH_COLORS.size - 1)]
        v.alphaPct = p.getInt("ch_alpha", 90)
        val sz = dp(p.getInt("ch_size", 40).coerceIn(16, 160))
        val l = (v.layoutParams as? WindowManager.LayoutParams) ?: return
        l.width = sz; l.height = sz
        l.x = dp(p.getInt("ch_dx", 0)); l.y = dp(p.getInt("ch_dy", 0))
        try { wm.updateViewLayout(v, l) } catch (e: Exception) { }
        v.invalidate()
    }

    // ---------------------------------------------------------------- bong bóng + bảng điều khiển nhanh

    private fun addBubble() {
        val t = TextView(this)
        t.text = "🎮"
        t.textSize = 20f
        t.gravity = Gravity.CENTER
        t.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xCC151A2A.toInt()); setStroke(dp(2), accent()) }
        val s = dp(46)
        val l = lp(s, s, true)
        l.x = p.getInt("bub_x", dp(6)); l.y = p.getInt("bub_y", dp(220))
        makeDraggable(t, l, "bub_x", "bub_y") { togglePanel() }
        try { wm.addView(t, l); bubble = t; bubbleLp = l } catch (e: Exception) { }
    }

    private fun togglePanel() { if (panel != null) closePanel() else openPanel() }

    private fun closePanel() { removeView(panel); panel = null; panelTitle = null }

    private fun rounded(c: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(c) }

    private fun chip(text: String, on: Boolean, click: () -> Unit): TextView {
        val v = TextView(this)
        v.text = text
        v.textSize = 12.5f
        v.gravity = Gravity.CENTER
        v.maxLines = 1
        v.ellipsize = android.text.TextUtils.TruncateAt.END
        v.setPadding(dp(8), dp(9), dp(8), dp(9))
        v.setTextColor(if (on) Color.WHITE else 0xFFE8ECF5.toInt())
        v.background = rounded(if (on) accent() else 0xFF2A3350.toInt(), 14)
        v.setOnClickListener { click() }
        return v
    }

    private fun row(vararg cs: View): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        cs.forEach {
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            r.addView(it, lp)
        }
        return r
    }

    private fun flip(k: String, def: Boolean) {
        p.edit().putBoolean(k, !p.getBoolean(k, def)).apply()
        applyConfig()
        if (panel != null) openPanel()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun openPanel() {
        closePanel()
        val bl = bubbleLp ?: return
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(10), dp(8), dp(10), dp(10))
        box.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF2151A2A.toInt()); setStroke(dp(1), 0x33FFFFFF) }

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.setTextColor(Color.WHITE); title.textSize = 13f; title.typeface = Typeface.DEFAULT_BOLD
        title.text = "Hỗ trợ game"
        panelTitle = title
        head.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val x = TextView(this)
        x.text = "✕"; x.textSize = 16f; x.setTextColor(0xFFE8ECF5.toInt()); x.setPadding(dp(10), dp(4), dp(4), dp(4))
        x.setOnClickListener { closePanel() }
        head.addView(x)
        box.addView(head)

        box.addView(row(
            chip("Thông số", p.getBoolean("hud_on", false)) { flip("hud_on", false) },
            chip("Tâm ảo", p.getBoolean("ch_on", false)) { flip("ch_on", false) }
        ))
        val dnd = GameAssist.dndOn(this)
        box.addView(row(
            chip("Tắt thông báo", dnd) {
                if (!GameAssist.hasDndAccess(this)) {
                    toast("Cấp quyền “Không làm phiền” cho Siso Browser")
                    try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                } else {
                    GameAssist.setDnd(this, !dnd)
                    openPanel()
                }
            },
            chip("Gán phím", KeyMapStore(this).enabled) {
                val ks = KeyMapStore(this)
                ks.enabled = !ks.enabled
                if (ks.enabled && ClickerService.inst == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng")
                openPanel()
            }
        ))

        // độ sáng
        if (GameAssist.canWriteSettings(this)) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val ic = TextView(this); ic.text = "☀"; ic.textSize = 16f; ic.setTextColor(Color.WHITE)
            r.addView(ic)
            val sb = SeekBar(this)
            sb.max = 254
            sb.progress = GameAssist.brightness(this) - 1
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, v: Int, fromUser: Boolean) { if (fromUser) GameAssist.setBrightness(this@GameService, v + 1) }
                override fun onStartTrackingTouch(s: SeekBar) { }
                override fun onStopTrackingTouch(s: SeekBar) { }
            })
            r.addView(sb, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            box.addView(r, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        } else {
            box.addView(row(chip("Cấp quyền chỉnh độ sáng", false) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
            }))
        }

        // macro
        val scripts = ClickerStore(this).scripts().take(4)
        if (scripts.isNotEmpty()) {
            val running = ClickerService.inst?.game?.runningMacro()
            scripts.chunked(2).forEach { two ->
                val cs = two.map { s ->
                    chip((if (running == s.name) "■ " else "▶ ") + s.name, running == s.name) {
                        val g = ClickerService.inst?.game
                        if (g == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng") else { g.toggleMacro(s.name); h.postDelayed({ if (panel != null) openPanel() }, 200) }
                    }
                }
                val views = ArrayList<View>(cs)
                if (views.size == 1) views.add(View(this))
                box.addView(row(*views.toTypedArray()))
            }
        }

        box.addView(row(
            chip("Auto Click", false) {
                val svc = ClickerService.inst
                if (svc == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng")
                else {
                    val cs = ClickerStore(this)
                    var name = cs.current
                    if (name.isBlank()) { name = "Kịch bản ${cs.scripts().size + 1}"; cs.current = name }
                    svc.begin(name); closePanel()
                }
            },
            chip("Đặt lại giờ", false) {
                p.edit().putLong("play_start", System.currentTimeMillis()).apply(); restDone = 0; toast("Đã đặt lại giờ chơi")
            }
        ))
        box.addView(row(
            chip("Mở menu game", false) {
                try { startActivity(Intent(this, GameActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                closePanel()
            },
            chip("Tắt hết", false) {
                p.edit().putBoolean("hud_on", false).putBoolean("ch_on", false).putBoolean("bubble_on", false).apply()
                applyConfig()
            }
        ))

        val dm = resources.displayMetrics
        val w = minOf(dm.widthPixels - dp(16), dp(290))
        val l = lp(w, WindowManager.LayoutParams.WRAP_CONTENT, true)
        l.x = (bl.x + dp(52)).coerceIn(dp(8), (dm.widthPixels - w - dp(8)).coerceAtLeast(dp(8)))
        l.y = bl.y.coerceIn(dp(8), (dm.heightPixels - dp(330)).coerceAtLeast(dp(8)))
        try { wm.addView(box, l); panel = box } catch (e: Exception) { }
    }

    override fun onDestroy() {
        h.removeCallbacks(tick)
        closePanel(); removeHud(); removeCross(); removeBubble()
        p.edit().putLong("play_start", 0L).apply()
        super.onDestroy()
    }
}
