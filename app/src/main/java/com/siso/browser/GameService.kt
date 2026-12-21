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
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.net.Uri
import android.net.TrafficStats
import android.os.Bundle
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

private val CPU_DIR_RE = Regex("cpu\\d+")

/**
 * Overlay hỗ trợ chơi game, nổi trên mọi app: thông số (pin, nhiệt, RAM, xung, mạng, ping, FPS, giờ chơi),
 * tâm ảo (không chặn cảm ứng) và bong bóng mở bảng điều khiển nhanh (độ sáng, không làm phiền, macro...).
 * Cần quyền "Hiển thị trên ứng dụng khác". Cài đặt chi tiết: GameActivity.
 */
/**
 * Nền góc vát (chamfer) kiểu HUD game — thay cho bo tròn mềm mại ở panel/nút/icon trong overlay.
 * Vẽ bằng Path (không dùng được cornerRadius của GradientDrawable vì nó chỉ bo cung tròn, không cắt chéo góc).
 */
internal class ChamferDrawable(
    fill: Int, private val strokeColor: Int = 0, private val strokeW: Float = 0f, private val cut: Float = 10f
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = fill }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = strokeColor; strokeWidth = strokeW }
    private val path = Path()

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        val c = cut.coerceAtMost(minOf(b.width(), b.height()) / 2f)
        path.reset()
        path.moveTo(b.left + c, b.top.toFloat())
        path.lineTo(b.right - c, b.top.toFloat())
        path.lineTo(b.right.toFloat(), b.top + c)
        path.lineTo(b.right.toFloat(), b.bottom - c)
        path.lineTo(b.right - c, b.bottom.toFloat())
        path.lineTo(b.left + c, b.bottom.toFloat())
        path.lineTo(b.left.toFloat(), b.bottom - c)
        path.lineTo(b.left.toFloat(), b.top + c)
        path.close()
    }

    override fun draw(canvas: Canvas) {
        canvas.drawPath(path, fillPaint)
        if (strokeW > 0f) canvas.drawPath(path, strokePaint)
    }

    fun setFillColor(c: Int) { fillPaint.color = c; invalidateSelf() }
    override fun setAlpha(a: Int) { fillPaint.alpha = a }
    override fun setColorFilter(f: ColorFilter?) { fillPaint.colorFilter = f }
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

class GameService : Service() {
    companion object {
        const val ACTION_SYNC = "com.siso.browser.GAME_SYNC"
        const val ACTION_STOP = "com.siso.browser.GAME_STOP"
        const val CHAN = "siso_game"
        const val NOTIF = 4108
        val CH_COLORS = intArrayOf(0xFF00FF66.toInt(), 0xFFFF3B30.toInt(), 0xFFFFFFFF.toInt(), 0xFF00E5FF.toInt(), 0xFFFFD60A.toInt(), 0xFFFF2DFF.toInt())
        // 4 kiểu đầu giữ nguyên thứ tự để cài đặt cũ vẫn đúng; các kiểu sau là kiểu mới
        val CH_STYLES = arrayOf(
            "Dấu cộng", "Chấm", "Vòng tròn", "Chữ thập hở",
            "Chữ T", "Chữ X", "Vòng + vạch", "Góc ngắm",
            "Vòng đôi", "Hình thoi", "Mũi tên", "Bắn tỉa"
        )

        @Volatile private var inst: GameService? = null

        /** Gọi từ dịch vụ Trợ năng khi người dùng vào một app: tự mở bảng menu, tự đóng sau vài giây nếu không chạm vào. */
        fun autoOpen() { inst?.autoOpenPanel() }

        fun need(c: Context): Boolean {
            val p = GameAssist.sp(c)
            return p.getBoolean("auto_menu", false) || p.getBoolean("hud_on", false) || p.getBoolean("ch_on", false) || p.getBoolean("bubble_on", false) ||
                p.getBoolean("tb_on", false) || p.getBoolean("dock_on", false) || p.getBoolean("diag_on", false)
        }

        /** Gọi sau khi đổi cài đặt: bật / tắt / cập nhật các overlay theo cấu hình. */
        /** Dựng lại bảng menu (trang cài đặt) sau khi CoachActivity / PredictActivity xin quyền xong. */
        fun refreshPanel() {
            val s = inst ?: return
            s.h.post { if (s.panel != null && s.page == 4) s.openPanel() }
        }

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
    private var diagTv: TextView? = null
    private var edge: View? = null
    private var edgeLp: WindowManager.LayoutParams? = null
    private var edgeSig = ""
    private var panel: LinearLayout? = null
    private var panelTitle: TextView? = null
    private var tbar: LinearLayout? = null
    private var tbarTxt: TextView? = null
    private var tbarNarrow = false
    private var sRam: SparkCell? = null
    private var sBat: SparkCell? = null
    private var sFps: SparkCell? = null
    private var gPing: PingGauge? = null
    private var heat: HeatFrame? = null
    private var sweepV: SweepView? = null
    private var lastPingAt = 0L
    private var animNext = false
    private var panelPx = 0f
    private var panelPy = 0f
    private val dockViews = mutableListOf<View>()
    private var timerEnd = 0L
    private var timerNotified = true
    private var timerMin = 0L
    private var page = 0   // 0 chính, 1 thông số, 2 tâm ảo, 3 thiết bị, 4 cài đặt

    private var lastRx = 0L
    private var lastTx = 0L
    private var lastT = 0L
    @Volatile private var lastPing: Int? = null
    @Volatile private var pinging = false
    private var tickN = 0
    private var restDone = 0L
    private var cpuT: Double? = null
    private var thermalL: android.os.PowerManager.OnThermalStatusChangedListener? = null
    private var hotNow = false

    // dịch vụ hệ thống lấy một lần, không gọi getSystemService mỗi giây
    private val actMgr by lazy { getSystemService(ACTIVITY_SERVICE) as ActivityManager }
    private val dispMgr by lazy { getSystemService(DISPLAY_SERVICE) as DisplayManager }
    private val clockFmt by lazy { java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    private val bgExec by lazy { java.util.concurrent.Executors.newSingleThreadExecutor() }
    private var cpuTAt = 0L
    private var screenOn = true

    // đường dẫn sysfs chỉ dò một lần (trước đây mỗi giây liệt kê thư mục + biên dịch Regex + đọc từng zone trên luồng chính)
    private val cpuFreqFiles: List<File> by lazy {
        try {
            File("/sys/devices/system/cpu").listFiles { f -> CPU_DIR_RE.matches(f.name) }
                ?.map { File(it, "cpufreq/scaling_cur_freq") } ?: emptyList()
        } catch (e: Throwable) { emptyList() }
    }
    private val cpuTempFiles: List<File> by lazy {
        try {
            File("/sys/class/thermal").listFiles { f -> f.name.startsWith("thermal_zone") }?.mapNotNull { z ->
                val type = File(z, "type").takeIf { it.canRead() }?.readText()?.trim()?.lowercase() ?: return@mapNotNull null
                val ok = type.contains("cpu") || type.contains("soc") || type.contains("tsens") || type.contains("big") || type.contains("little")
                if (ok) File(z, "temp") else null
            } ?: emptyList()
        } catch (e: Throwable) { emptyList() }
    }

    private val screenRx = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action == Intent.ACTION_SCREEN_OFF) {
                screenOn = false; h.removeCallbacks(tick)   // tắt màn hình: không cần đọc số liệu nữa
            } else if (i?.action == Intent.ACTION_SCREEN_ON) {
                screenOn = true; h.removeCallbacks(tick); h.post(tick)
            }
        }
    }
    private var screenRxOn = false

    private val tick = object : Runnable {
        override fun run() {
            if (!screenOn) return
            try { update() } catch (e: Throwable) { }
            // có gì đang hiện thì 1 giây/lần; không thì chỉ cần kiểm tra hẹn giờ / nhắc nghỉ / viền nhiệt thưa hơn
            val busy = hud != null || tbar != null || diagTv != null || panel != null
            h.postDelayed(this, if (busy) (if (lite()) 2000L else 1000L) else 3000L)
        }
    }

    /** Chế độ nhẹ: tắt hiệu ứng động / bóng sáng / đổ màu của overlay để đỡ tốn GPU + pin khi đang chơi. */
    private fun lite() = p.getBoolean("lite_fx", false)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun accent() = SisoTheme.accent(this)

    override fun onBind(i: Intent?): IBinder? = null

    private fun autoOpenPanel() {
        if (!p.getBoolean("auto_menu", false) || !Settings.canDrawOverlays(this)) return
        page = 0
        openPanel()
        val mine = panel
        // không chạm vào bảng trong 8 giây thì tự đóng (chạm vào thì bảng được dựng lại nên không bị đóng nhầm)
        h.postDelayed({ if (panel != null && panel === mine) closePanel() }, 8000L)
    }

    override fun onCreate() {
        super.onCreate()
        inst = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        try {
            val f = IntentFilter(Intent.ACTION_SCREEN_OFF); f.addAction(Intent.ACTION_SCREEN_ON)
            registerReceiver(screenRx, f); screenRxOn = true
            screenOn = (getSystemService(POWER_SERVICE) as android.os.PowerManager).isInteractive
        } catch (e: Throwable) { }
        if (p.getLong("play_start", 0L) == 0L) p.edit().putLong("play_start", System.currentTimeMillis()).apply()
        GamePerf.acquireWifiLock(this)
        thermalL = GamePerf.registerThermalGuard(this) { hot -> h.post { onThermalChange(hot) } }
    }

    /**
     * Máy bắt đầu nóng (THERMAL_STATUS_MODERATE trở lên): chủ động tắt các việc nặng nền (ghi hình, dịch giọng,
     * bong bóng nổi) TRƯỚC khi Android tự ép giảm xung, và tự bật Chế độ nhẹ. Hạ nhiệt lại thì chỉ tắt báo, không tự bật lại
     * những gì người dùng đã tắt để tránh giật lại giữa chừng.
     */
    private fun onThermalChange(hot: Boolean) {
        if (hot == hotNow) return
        hotNow = hot
        if (!hot) return
        try { RecordService.stop(this) } catch (e: Throwable) { }
        try { VoiceTranslateService.stop(this) } catch (e: Throwable) { }
        try { if (p.getBoolean("bubble_on", false)) { p.edit().putBoolean("bubble_on", false).apply(); removeBubble() } } catch (e: Throwable) { }
        if (!p.getBoolean("lite_fx", false)) p.edit().putBoolean("lite_fx", true).apply()
        try { Toast.makeText(this, "Máy đang nóng: Siso đã tắt bớt tính năng nền để hạ nhiệt", Toast.LENGTH_SHORT).show() } catch (e: Throwable) { }
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (i?.action == ACTION_STOP) {
            p.edit().putBoolean("hud_on", false).putBoolean("ch_on", false).putBoolean("bubble_on", false).putBoolean("tb_on", false)
                .putBoolean("dock_on", false).putBoolean("diag_on", false).putBoolean("auto_menu", false).apply()
            KeyMapStore(this).enabled = false
            ClickerService.inst?.game?.releaseAll()
            PredictService.stop(this)
            CoachService.stop(this)
            VoiceTranslateService.stop(this)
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
        // Android 12+: lớp phủ không chạm được mà độ mờ > 0.8 sẽ CHẶN cảm ứng của app khác (Chrome, YouTube...).
        // Đặt alpha tối đa 0.8 để cảm ứng xuyên qua được.
        if (!touch) l.alpha = 0.8f
        return l
    }

    private fun applyConfig() {
        if (!need(this)) { stopSelf(); return }
        if (p.getBoolean("hud_on", false)) { if (hud == null) addHud(); styleHud() } else removeHud()
        if (p.getBoolean("ch_on", false)) { if (cross == null) addCross(); styleCross() } else removeCross()
        if (p.getBoolean("bubble_on", false)) {
            if (p.getBoolean("edge_mode", false)) { removeBubble(); syncEdge() }
            else { removeEdge(); if (bubble == null) addBubble() }
        } else { if (!p.getBoolean("tb_on", false)) closePanel(); removeBubble(); removeEdge() }
        if (p.getBoolean("tb_on", false)) { if (tbar == null) addTopBar() } else removeTopBar()
        if (p.getBoolean("dock_on", false)) { if (dockViews.isEmpty()) addDock() } else removeDock()
        if (p.getBoolean("diag_on", false)) addDiag() else removeDiag()
        if ((p.getBoolean("hud_on", false) || p.getBoolean("tb_on", false)) && p.getBoolean("heat_on", false)) { if (heat == null) addHeat() } else removeHeat()
        h.removeCallbacks(tick)
        h.post(tick)
    }

    private fun removeView(v: View?) { if (v != null) try { wm.removeView(v) } catch (e: Exception) { } }
    private fun removeHud() { removeView(hud); hud = null; hudLp = null }
    private fun removeCross() { removeView(cross); cross = null }
    private fun removeBubble() { removeView(bubble); bubble = null; bubbleLp = null }
    private fun removeDiag() { removeView(diagTv); diagTv = null }
    private fun removeEdge() { removeView(edge); edge = null; edgeLp = null; edgeSig = "" }
    private fun removeTopBar() { removeView(tbar); tbar = null; tbarTxt = null; sRam = null; sBat = null; sFps = null; gPing = null }
    private fun removeHeat() { removeView(heat); heat = null }

    /** Viền mảnh quanh màn hình đổi màu theo nhiệt độ máy. Không nhận cảm ứng. */
    private fun addHeat() {
        val v = HeatFrame(this)
        v.lite = lite()
        val l = lp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, false)
        l.x = 0; l.y = 0
        try { wm.addView(v, l); heat = v } catch (e: Exception) { }
    }

    /** 0 = mát, 1 = rất nóng: lấy mức cao hơn giữa nhiệt pin (33–44°C) và nhiệt CPU (45–70°C). */
    private fun sampleCpuTemp(now: Long) {
        if (now - cpuTAt >= 3000L) { cpuTAt = now; cpuT = readCpuTemp() }
    }

    private fun heatLevel(): Float {
        sampleCpuTemp(System.currentTimeMillis())
        val b = GameTools.batTemp(this)?.let { ((it - 33.0) / 11.0).toFloat() } ?: 0f
        val c = cpuT?.let { ((it - 45.0) / 25.0).toFloat() } ?: 0f
        return maxOf(b, c).coerceIn(0f, 1f)
    }

    /** Vệt sáng quét ngang màn hình khi dọn xong. */
    private fun showSweep() {
        removeView(sweepV); sweepV = null
        if (lite()) return
        val v = SweepView(this, accent())
        val l = lp(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, false)
        l.x = 0; l.y = 0
        try {
            wm.addView(v, l); sweepV = v
            v.start { removeView(v); if (sweepV === v) sweepV = null }
        } catch (e: Exception) { }
    }

    private fun kickPing(now: Long) {
        if (pinging || now - lastPingAt < 2000L) return
        pinging = true; lastPingAt = now
        val host = p.getString("ping_host", "8.8.8.8:53") ?: "8.8.8.8:53"
        try { bgExec.execute { lastPing = GameAssist.pingMs(host); pinging = false } } catch (e: Throwable) { pinging = false }
    }

    /**
     * Dock icon mở nhanh app, nổi trên game. Mỗi icon là MỘT overlay window riêng (đúng bằng kích thước icon),
     * không phải 1 view cha gộp chung — nhờ vậy khoảng trống giữa các icon nằm ngoài mọi window và cảm ứng
     * xuyên thẳng xuống game, trong khi mỗi icon vẫn kéo-thả độc lập được (vị trí lưu riêng theo app).
     */
    private fun addDock() {
        removeDock()
        val sz = dp(44)
        var yCursor = dp(90)
        GameTools.quickApps(this).forEach { a ->
            val iv = android.widget.ImageView(this)
            iv.setPadding(dp(7), dp(7), dp(7), dp(7))
            iv.setImageDrawable(a.icon)
            iv.background = ChamferDrawable(0xE4101528.toInt(), accent(), dp(2).toFloat(), dp(11).toFloat())
            val l = lp(sz, sz, true)
            l.x = p.getInt("dock_${a.pkg}_x", dp(6))
            l.y = p.getInt("dock_${a.pkg}_y", yCursor)
            yCursor += sz + dp(10)
            makeDraggable(iv, l, "dock_${a.pkg}_x", "dock_${a.pkg}_y") {
                try { packageManager.getLaunchIntentForPackage(a.pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: Exception) { }
            }
            try { wm.addView(iv, l); dockViews.add(iv) } catch (e: Exception) { }
        }
    }

    private fun removeDock() {
        dockViews.forEach { removeView(it) }
        dockViews.clear()
    }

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
        t.background = ChamferDrawable(Color.argb(200, 12, 15, 26), 0x33FFFFFF, dp(1).toFloat(), dp(10).toFloat())
        val l = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true)
        l.x = p.getInt("hud_x", dp(12)); l.y = p.getInt("hud_y", dp(90))
        makeDraggable(t, l, "hud_x", "hud_y", null)
        try { wm.addView(t, l); hud = t; hudLp = l } catch (e: Exception) { }
    }

    private fun styleHud() {
        val t = hud ?: return
        val l = hudLp ?: return
        t.textSize = p.getInt("hud_size", 12).coerceIn(9, 20).toFloat()
        (t.background as? ChamferDrawable)?.setFillColor(Color.argb(p.getInt("hud_alpha", 80).coerceIn(20, 100) * 255 / 100, 12, 15, 26))
        // khoá vị trí = cho cảm ứng xuyên qua, không vướng khi đang chơi
        val locked = p.getBoolean("hud_lock", false)
        val f = if (locked) (l.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) and WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL.inv()
        else (l.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()) or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (f != l.flags) { l.flags = f; try { wm.updateViewLayout(t, l) } catch (e: Exception) { } }
    }

    private fun cpuGhz(): String? {
        var mx = 0L
        try {
            for (f in cpuFreqFiles) {
                val v = f.takeIf { it.canRead() }?.readText()?.trim()?.toLongOrNull() ?: continue
                if (v > mx) mx = v
            }
        } catch (e: Exception) { return null }
        return if (mx > 0) String.format(Locale.US, "%.2f GHz", mx / 1_000_000.0) else null
    }

    /** Nhiệt độ CPU nếu máy cho đọc (nhiều máy chặn, khi đó chỉ hiện nhiệt độ pin). */
    private fun readCpuTemp(): Double? {
        try {
            if (cpuTempFiles.isEmpty()) return null
            var best: Double? = null
            for (tf in cpuTempFiles) {
                val raw = tf.takeIf { it.canRead() }?.readText()?.trim()?.toDoubleOrNull() ?: continue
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
        if (diagTv != null) updateDiag()
        tickN++
        val now = System.currentTimeMillis()
        val elapsed = now - p.getLong("play_start", now)
        if (page == 0) panelTitle?.text = "Hỗ trợ game · " + fmtDur(elapsed)

        // nhắc nghỉ
        val rest = p.getInt("rest_min", 0)
        if (rest > 0) {
            val n = elapsed / 60000L / rest
            if (n > restDone) {
                restDone = n
                Toast.makeText(this, "Bạn đã chơi ${elapsed / 60000L} phút, nghỉ mắt một chút nhé", Toast.LENGTH_LONG).show()
            }
        }

        updateBar(now)
        val t = hud ?: return
        fun on(k: String, d: Boolean = true) = p.getBoolean(k, d)
        val gb = 1024.0 * 1024 * 1024
        val L = ArrayList<String>()
        if (on("hud_bat") || on("hud_temp")) {
            val b = GameTools.batSticky(this)
            if (b != null) {
                val lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val chg = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                if (on("hud_bat") && lv >= 0) {
                    L.add("Pin " + (lv * 100 / sc) + "%" + if (chg) " (sạc)" else "")
                    if (on("hud_batpred")) L.addAll(GameTools.batLines(this))
                }
                if (on("hud_temp")) {
                    L.add("Nhiệt pin " + String.format(Locale.US, "%.1f", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0) + "°C")
                    sampleCpuTemp(now)
                    cpuT?.let { L.add("Nhiệt CPU " + String.format(Locale.US, "%.0f", it) + "°C") }
                }
            }
        }
        if (on("hud_ram")) {
            val mi = ActivityManager.MemoryInfo()
            actMgr.getMemoryInfo(mi)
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
            kickPing(now)
            val j = GameAssist.pingJitterMs()
            L.add("Ping " + (lastPing?.let { "$it ms" } ?: "--") + (j?.let { " (giật ${it}ms)" } ?: ""))
        }
        if (on("hud_fps")) {
            val d = dispMgr.getDisplay(0)
            if (d != null) L.add("Màn hình " + Math.round(d.refreshRate) + " Hz")
            if (now - GameAssist.webFpsAt < 3000L) L.add("FPS trang web " + GameAssist.webFps)
        }
        if (on("hud_clock", false)) L.add(clockFmt.format(java.util.Date(now)))
        if (on("hud_play")) L.add("Chơi " + fmtDur(elapsed))
        if (L.isEmpty()) L.add("SISO")
        t.text = L.joinToString("\n")
    }

    // ---------------------------------------------------------------- tâm ảo

    private class CrossView(c: Context) : View(c) {
        var style = 0
        var color = Color.GREEN
        var alphaPct = 100
        var thickPct = 100
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()

        private fun dot(cv: Canvas, cx: Float, cy: Float, s: Float, extra: Float) {
            paint.style = Paint.Style.FILL
            cv.drawCircle(cx, cy, maxOf(2f, s / 16f) + extra / 2, paint)
        }

        private fun shape(cv: Canvas, cx: Float, cy: Float, s: Float, col: Int, a: Int, extra: Float) {
            paint.color = col
            paint.alpha = a
            paint.strokeWidth = maxOf(2f, s / 14f) * thickPct / 100f + extra
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.style = Paint.Style.STROKE
            when (style) {
                0 -> { cv.drawLine(cx - s * .9f, cy, cx + s * .9f, cy, paint); cv.drawLine(cx, cy - s * .9f, cx, cy + s * .9f, paint) }
                1 -> { paint.style = Paint.Style.FILL; cv.drawCircle(cx, cy, maxOf(3f, s / 6f) + extra / 2, paint) }
                2 -> {
                    cv.drawCircle(cx, cy, s * .8f, paint)
                    paint.style = Paint.Style.FILL
                    cv.drawCircle(cx, cy, maxOf(2.5f, s / 12f) + extra / 2, paint)
                }
                3 -> {
                    val g = s * .25f
                    cv.drawLine(cx - s * .9f, cy, cx - g, cy, paint); cv.drawLine(cx + g, cy, cx + s * .9f, cy, paint)
                    cv.drawLine(cx, cy - s * .9f, cx, cy - g, paint); cv.drawLine(cx, cy + g, cx, cy + s * .9f, paint)
                    dot(cv, cx, cy, s, extra)
                }
                4 -> {   // chữ T: bỏ nhánh trên, hợp với súng kéo giật lên
                    cv.drawLine(cx - s * .9f, cy, cx + s * .9f, cy, paint)
                    cv.drawLine(cx, cy, cx, cy + s * .9f, paint)
                    dot(cv, cx, cy, s, extra)
                }
                5 -> {   // chữ X
                    val d = s * .65f
                    cv.drawLine(cx - d, cy - d, cx + d, cy + d, paint)
                    cv.drawLine(cx - d, cy + d, cx + d, cy - d, paint)
                }
                6 -> {   // vòng nhỏ + bốn vạch bên ngoài
                    cv.drawCircle(cx, cy, s * .5f, paint)
                    cv.drawLine(cx - s * .95f, cy, cx - s * .5f, cy, paint); cv.drawLine(cx + s * .5f, cy, cx + s * .95f, cy, paint)
                    cv.drawLine(cx, cy - s * .95f, cx, cy - s * .5f, paint); cv.drawLine(cx, cy + s * .5f, cx, cy + s * .95f, paint)
                    dot(cv, cx, cy, s, extra)
                }
                7 -> {   // bốn góc ngắm
                    val a2 = s * .8f; val l = s * .35f
                    cv.drawLine(cx - a2, cy - a2, cx - a2 + l, cy - a2, paint); cv.drawLine(cx - a2, cy - a2, cx - a2, cy - a2 + l, paint)
                    cv.drawLine(cx + a2, cy - a2, cx + a2 - l, cy - a2, paint); cv.drawLine(cx + a2, cy - a2, cx + a2, cy - a2 + l, paint)
                    cv.drawLine(cx - a2, cy + a2, cx - a2 + l, cy + a2, paint); cv.drawLine(cx - a2, cy + a2, cx - a2, cy + a2 - l, paint)
                    cv.drawLine(cx + a2, cy + a2, cx + a2 - l, cy + a2, paint); cv.drawLine(cx + a2, cy + a2, cx + a2, cy + a2 - l, paint)
                    dot(cv, cx, cy, s, extra)
                }
                8 -> {   // hai vòng đồng tâm
                    cv.drawCircle(cx, cy, s * .85f, paint)
                    cv.drawCircle(cx, cy, s * .45f, paint)
                    dot(cv, cx, cy, s, extra)
                }
                9 -> {   // hình thoi
                    path.reset()
                    path.moveTo(cx, cy - s * .85f); path.lineTo(cx + s * .85f, cy)
                    path.lineTo(cx, cy + s * .85f); path.lineTo(cx - s * .85f, cy)
                    path.close()
                    cv.drawPath(path, paint)
                    dot(cv, cx, cy, s, extra)
                }
                10 -> {  // mũi tên chỉ lên
                    cv.drawLine(cx - s * .6f, cy + s * .45f, cx, cy - s * .45f, paint)
                    cv.drawLine(cx + s * .6f, cy + s * .45f, cx, cy - s * .45f, paint)
                    dot(cv, cx, cy + s * .45f, s, extra)
                }
                else -> {  // ống ngắm bắn tỉa: vòng lớn, hai trục xuyên qua, hở ở giữa
                    val g = s * .15f
                    cv.drawCircle(cx, cy, s * .9f, paint)
                    cv.drawLine(cx - s * .9f, cy, cx - g, cy, paint); cv.drawLine(cx + g, cy, cx + s * .9f, cy, paint)
                    cv.drawLine(cx, cy - s * .9f, cx, cy - g, paint); cv.drawLine(cx, cy + g, cx, cy + s * .9f, paint)
                    dot(cv, cx, cy, s, extra)
                }
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f; val cy = height / 2f
            val s = minOf(width, height) / 2f * .92f   // chừa lề cho nét dày khỏi bị cắt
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
        v.thickPct = p.getInt("ch_thick", 100).coerceIn(50, 250)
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
        t.text = "GAME"
        t.textSize = 11f
        t.typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        t.setTextColor(Color.WHITE)
        t.gravity = Gravity.CENTER
        t.background = ChamferDrawable(0xCC151A2A.toInt(), accent(), dp(2).toFloat(), dp(13).toFloat())
        val s = dp(46)
        val l = lp(s, s, true)
        l.x = p.getInt("bub_x", dp(6)); l.y = p.getInt("bub_y", dp(220))
        makeDraggable(t, l, "bub_x", "bub_y") { togglePanel() }
        try { wm.addView(t, l); bubble = t; bubbleLp = l } catch (e: Exception) { }
    }

    /**
     * Kiểu "kéo từ viền": một dải mỏng sát mép màn hình (trái/phải), kéo vào trong (hoặc chạm) để mở bảng menu.
     * Dải chỉ cao vài trăm dp nên không chặn phần còn lại của mép màn hình khi đang chơi.
     */
    private fun syncEdge() {
        val right = p.getBoolean("edge_right", true)
        val yPct = p.getInt("edge_y", 40).coerceIn(5, 90)
        val hDp = p.getInt("edge_h", 240).coerceIn(120, 600)
        val sig = "$right|$yPct|$hDp|${resources.displayMetrics.heightPixels}"
        if (edge != null && sig == edgeSig) return
        removeEdge()
        val dm = resources.displayMetrics
        val w = dp(22)
        val hh = dp(hDp).coerceAtMost(dm.heightPixels - dp(16))
        val root = android.widget.FrameLayout(this)
        val bar = View(this)
        bar.background = GradientDrawable().apply { setColor(accent()); cornerRadius = dp(2).toFloat() }
        bar.alpha = 0.5f
        val bw = dp(4)
        val barH = (hh * 0.6f).toInt().coerceAtLeast(dp(40))
        root.addView(bar, android.widget.FrameLayout.LayoutParams(bw, barH, Gravity.CENTER_VERTICAL or (if (right) Gravity.END else Gravity.START)))
        val l = lp(w, hh, true)
        l.gravity = Gravity.TOP or (if (right) Gravity.END else Gravity.START)
        l.x = 0
        l.y = (dm.heightPixels * yPct / 100f - hh / 2f).toInt().coerceIn(dp(8), (dm.heightPixels - hh - dp(8)).coerceAtLeast(dp(8)))
        var downX = 0f; var downY = 0f; var opened = false; var lead = -1
        root.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; opened = false; lead = e.getPointerId(0)
                    bar.alpha = 1f
                }
                MotionEvent.ACTION_MOVE -> if (!opened) {
                    val i = e.findPointerIndex(lead)
                    if (i >= 0) {
                        val dx = (e.rawX - e.getX(0) + e.getX(i)) - downX
                        val inward = if (right) -dx else dx
                        if (inward > dp(36)) { opened = true; page = 0; openPanel() }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    bar.alpha = 0.5f
                    // chạm nhẹ (không kéo) cũng bật / tắt bảng
                    if (!opened && Math.abs(e.rawX - downX) < dp(10) && Math.abs(e.rawY - downY) < dp(10)) togglePanel()
                }
                MotionEvent.ACTION_CANCEL -> bar.alpha = 0.5f
            }
            true
        }
        try { wm.addView(root, l); edge = root; edgeLp = l; edgeSig = sig } catch (e: Exception) { }
    }

    /** Bảng chẩn đoán nút ảo: số cử chỉ đã gửi / xong / bị hệ thống huỷ / bị từ chối, để biết lỗi nằm ở bước nào. Không chặn cảm ứng. */
    private fun addDiag() {
        if (diagTv != null) return
        val t = TextView(this)
        t.textSize = 10.5f; t.setTextColor(0xFFE8ECF5.toInt()); t.typeface = Typeface.MONOSPACE
        t.setPadding(dp(8), dp(4), dp(8), dp(4))
        t.background = ChamferDrawable(0xCC0C0F1A.toInt(), accent(), dp(1).toFloat(), dp(8).toFloat())
        t.text = "Chẩn đoán nút ảo…"
        val l = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, false)
        l.x = dp(8); l.y = dp(36)
        try { wm.addView(t, l); diagTv = t } catch (e: Exception) { }
    }

    private fun updateDiag() {
        val t = diagTv ?: return
        val g = ClickerService.inst?.game
        t.text = if (g == null) "Nút ảo: chưa bật dịch vụ Trợ năng Siso Auto Click" else g.diag()
    }

    private fun togglePanel() { if (panel != null) { closePanelAnimated(); page = 0 } else { page = 0; openPanel() } }

    /** Đóng bảng bằng hiệu ứng thu nhỏ về phía bong bóng. */
    private fun closePanelAnimated() {
        val v = panel ?: return
        panel = null; panelTitle = null
        if (lite()) { removeView(v); return }   // chế độ nhẹ: đóng ngay, không hiệu ứng thu nhỏ
        v.pivotX = panelPx; v.pivotY = panelPy
        v.animate().scaleX(0.3f).scaleY(0.3f).alpha(0f).setDuration(150L)
            .withEndAction { removeView(v) }.start()
    }

    private fun closePanel() { removeView(panel); panel = null; panelTitle = null }

    private fun rounded(c: Int, r: Int): Drawable = ChamferDrawable(c, cut = dp(r).toFloat())
    private fun chamfer(fill: Int, strokeColor: Int = 0, strokeWDp: Int = 0, cutDp: Int = 10): Drawable =
        ChamferDrawable(fill, strokeColor, if (strokeWDp > 0) dp(strokeWDp).toFloat() else 0f, dp(cutDp).toFloat())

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

    /** Ô biểu tượng kiểu GameTurbo: ký hiệu ở trên, chữ ở dưới. outline = viền nhấn (cho nút nổi bật). */
    private fun tile(glyph: String, label: String, on: Boolean, outline: Boolean = false, click: () -> Unit): LinearLayout {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.gravity = Gravity.CENTER
        v.setPadding(dp(4), dp(9), dp(4), dp(8))
        val g = TextView(this)
        g.text = glyph; g.textSize = 20f; g.gravity = Gravity.CENTER
        g.setTextColor(if (on) Color.WHITE else 0xFFC9D2F0.toInt())
        val t = TextView(this)
        t.text = label; t.textSize = 11f; t.gravity = Gravity.CENTER; t.maxLines = 2
        t.ellipsize = android.text.TextUtils.TruncateAt.END
        t.setTextColor(if (on) Color.WHITE else 0xFFE8ECF5.toInt())
        v.addView(g, LinearLayout.LayoutParams(-1, -2))
        v.addView(t, LinearLayout.LayoutParams(-1, -2))
        v.background = if (on) rounded(accent(), 14) else if (outline) chamfer(0xFF2A3350.toInt(), accent(), 2, 14) else rounded(0xFF2A3350.toInt(), 14)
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

    /** Đặt lại menu: vị trí bong bóng/thông số/dock và mọi tinh chỉnh về mặc định. Các công tắc bật/tắt giữ nguyên. */
    private fun resetMenu() {
        val e = p.edit()
        p.all.keys.toList().forEach { k ->
            val keep = k == "edge_mode" || k == "edge_right" || k == "hud_on" || k == "ch_on" || k == "bubble_on" || k == "tb_on" || k == "dock_on" || k == "auto_menu" || k == "play_start"
            val reset = k.startsWith("hud_") || k.startsWith("ch_") || k.startsWith("bub_") || k.startsWith("tb_") || k.startsWith("edge_") ||
                (k.startsWith("dock_") && (k.endsWith("_x") || k.endsWith("_y"))) || k == "ping_host" || k == "rest_min" || k == "pop_hint"
            if (reset && !keep) e.remove(k)
        }
        e.apply()
        page = 0
        // dựng lại các overlay đang bật để nhận vị trí/kiểu mặc định
        removeHud(); removeCross(); removeBubble(); removeEdge(); removeTopBar(); removeDock()
        applyConfig()
        toast("Đã đặt lại menu về mặc định")
        if (panel != null) openPanel()
    }

    /** Tắt hẳn menu game: mọi overlay và tự mở menu. Chỉ gọi sau khi người dùng đã xác nhận. */
    private fun turnOffMenu() {
        p.edit().putBoolean("hud_on", false).putBoolean("ch_on", false).putBoolean("bubble_on", false)
            .putBoolean("tb_on", false).putBoolean("dock_on", false).putBoolean("diag_on", false).putBoolean("auto_menu", false).apply()
        KeyMapStore(this).enabled = false
        ClickerService.inst?.game?.releaseAll()
        PredictService.stop(this)
        CoachService.stop(this)
        VoiceTranslateService.stop(this)
        page = 0
        closePanel()
        applyConfig()
        toast("Đã tắt menu game")
        stopSelf()
    }

    /** Bật/tắt "tự mở menu khi vào app" ngay trong bảng menu, 1 chạm. */
    private fun toggleAutoMenu() {
        val on = !p.getBoolean("auto_menu", false)
        p.edit().putBoolean("auto_menu", on).apply()
        if (on && ClickerService.inst == null) toast("Đã bật, nhưng cần bật Trợ năng Siso Auto Click để nhận biết app đang mở")
        else toast(if (on) "Đã bật tự mở menu khi vào app" else "Đã tắt tự mở menu")
        if (!need(this)) { closePanel(); stopSelf(); return }
        applyConfig()
        openPanel()   // vẽ lại, không đóng bảng
    }

    private fun openPanel() {
        animNext = panel == null
        closePanel()
        val dmW = resources.displayMetrics.widthPixels
        val bx = bubbleLp?.x ?: if (edgeLp != null) (if (p.getBoolean("edge_right", true)) dmW else -dp(52)) else dp(56)
        val by = bubbleLp?.y ?: edgeLp?.y ?: dp(40)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(10), dp(8), dp(10), dp(10))
        box.background = ChamferDrawable(0xF2151A2A.toInt(), 0, 0f, dp(16).toFloat())

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val title = TextView(this)
        title.setTextColor(accent()); title.textSize = 14f; title.typeface = Typeface.MONOSPACE; title.setTypeface(title.typeface, Typeface.BOLD)
        title.text = "HỖ TRỢ GAME"
        title.letterSpacing = 0.06f
        panelTitle = title
        head.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val x = TextView(this)
        x.text = "✕"; x.textSize = 16f; x.setTextColor(0xFFE8ECF5.toInt()); x.setPadding(dp(10), dp(4), dp(4), dp(4))
        x.setOnClickListener { closePanel(); page = 0 }
        head.addView(x)
        box.addView(head)

        if (page != 0) { buildPage(box); showPanel(box, bx, by); return }

        // ---- Bố cục kiểu GameTurbo: số liệu máy, khối dọn máy + hiển thị, hàng biểu tượng, hàng nút riêng
        val stat = TextView(this)
        stat.setTextColor(0xFFB8C2E0.toInt()); stat.textSize = 12f
        stat.text = statLine()
        box.addView(stat, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6) })

        // khối trên: 2 ô lớn bên trái + thẻ "Hiển thị" bên phải
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        left.addView(tile("⇪", "Dọn RAM", false) { boost() }, LinearLayout.LayoutParams(-1, 0, 1f).apply { bottomMargin = dp(3) })
        left.addView(tile("⌫", "Giải phóng dung lượng", false) { freeStorage() }, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(3) })
        top.addView(left, LinearLayout.LayoutParams(0, -1, 1f).apply { rightMargin = dp(3) })
        val card = LinearLayout(this)
        card.orientation = LinearLayout.VERTICAL
        card.setPadding(dp(8), dp(6), dp(8), dp(8))
        card.background = chamfer(0xFF1C2238.toInt(), 0, 0, 12)
        val ct = TextView(this)
        ct.text = "Hiển thị"; ct.textSize = 13f; ct.setTextColor(Color.WHITE); ct.gravity = Gravity.END
        ct.setTypeface(ct.typeface, Typeface.BOLD)
        card.addView(ct)
        fun cardRow(label: String, key: String) {
            val on = p.getBoolean(key, false)
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(7), 0, dp(7))
            val l = TextView(this); l.text = label; l.textSize = 12f; l.setTextColor(0xFFE8ECF5.toInt())
            r.addView(l, LinearLayout.LayoutParams(0, -2, 1f))
            val st = TextView(this); st.text = if (on) "Bật" else "Tắt"; st.textSize = 12f
            st.setTextColor(if (on) accent() else 0xFF7C86A8.toInt())
            st.setTypeface(st.typeface, Typeface.BOLD)
            r.addView(st)
            r.setOnClickListener { flip(key, false) }
            card.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        cardRow("Thông số", "hud_on")
        cardRow("Tâm ảo", "ch_on")
        cardRow("Thanh công cụ trên", "tb_on")
        run {
            val on = p.getBoolean("auto_menu", false)
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(0, dp(7), 0, dp(7))
            val l = TextView(this); l.text = "Tự mở menu"; l.textSize = 12f; l.setTextColor(0xFFE8ECF5.toInt())
            r.addView(l, LinearLayout.LayoutParams(0, -2, 1f))
            val st = TextView(this); st.text = if (on) "Bật" else "Tắt"; st.textSize = 12f
            st.setTextColor(if (on) accent() else 0xFF7C86A8.toInt())
            st.setTypeface(st.typeface, Typeface.BOLD)
            r.addView(st)
            r.setOnClickListener { toggleAutoMenu() }
            card.addView(r, LinearLayout.LayoutParams(-1, -2))
        }
        card.addView(chip("Dừng mọi overlay", false) { page = 5; openPanel() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        top.addView(card, LinearLayout.LayoutParams(0, -2, 2.2f).apply { leftMargin = dp(3) })
        box.addView(top, LinearLayout.LayoutParams(-1, -2))

        // hàng biểu tượng 1: không làm phiền, chụp, quay, cài đặt
        val dnd = GameAssist.dndOn(this)
        box.addView(row(
            tile("⊘", "Không làm phiền", dnd) {
                if (!GameAssist.hasDndAccess(this)) {
                    toast("Cấp quyền “Không làm phiền” cho Siso Browser")
                    try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                } else {
                    GameAssist.setDnd(this, !dnd)
                    openPanel()
                }
            },
            tile("✂\uFE0E", "Chụp màn hình", false) { shot() },
            tile("▶\uFE0E", recLabel(), RecordService.recording) { toggleRecord() },
            tile("⚙\uFE0E", "Cài đặt", false) { page = 4; openPanel() }
        ))

        // hàng biểu tượng 2: gán phím, auto click, dock, mic
        box.addView(row(
            tile("⌨\uFE0E", "Gán phím", KeyMapStore(this).enabled) {
                val ks = KeyMapStore(this)
                ks.enabled = !ks.enabled
                if (ks.enabled && ClickerService.inst == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng")
                openPanel()
            },
            tile("◎", "Auto Click", false) {
                val svc = ClickerService.inst
                if (svc == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng")
                else {
                    val cs = ClickerStore(this)
                    var name = cs.current
                    if (name.isBlank()) { name = "Kịch bản ${cs.scripts().size + 1}"; cs.current = name }
                    svc.begin(name); closePanel()
                }
            },
            tile("▤", "Dock ứng dụng", p.getBoolean("dock_on", false)) { flip("dock_on", false) },
            tile("♪", "Mic khi quay", p.getBoolean("rec_mic", false)) { flip("rec_mic", false) }
        ))

        // hàng riêng: ĐỔI VỊ TRÍ NÚT (tách khỏi Gán phím) + hẹn giờ
        box.addView(row(
            tile("✥", "Chỉnh vị trí nút", false, true) {
                val s = ClickerService.inst
                if (s == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng")
                else { closePanel(); s.game.editLayout() }
            },
            tile("文", "Dịch chữ game", trLayer != null) { translateScreen() },
            tile("⏳\uFE0E", timerLabel(), timerEnd > System.currentTimeMillis()) { cycleTimer() }
        ))
        box.addView(row(
            tile("🔊", "Đọc dịch chữ", p.getBoolean("tr_speak", true)) { flip("tr_speak", true) }
        ))

        // độ sáng
        if (GameAssist.canWriteSettings(this)) {
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            val ic = TextView(this); ic.text = "Sáng"; ic.textSize = 12f; ic.setTextColor(Color.WHITE)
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
                    chip((if (running == s.name) "■ " else "▶\uFE0E ") + s.name, running == s.name) {
                        val g = ClickerService.inst?.game
                        if (g == null) toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng") else { g.toggleMacro(s.name); h.postDelayed({ if (panel != null) openPanel() }, 200) }
                    }
                }
                val views = ArrayList<View>(cs)
                if (views.size == 1) views.add(View(this))
                box.addView(row(*views.toTypedArray()))
            }
        }

        // hàng cuối: đặt lại menu + tắt menu (tắt phải xác nhận)
        box.addView(row(
            chip("↺ Đặt lại menu", false) { resetMenu() },
            chip("⏻ Tắt menu", false) { page = 5; openPanel() }
        ))

        showPanel(box, bx, by)
    }

    private var qaCache: List<GameTools.QuickApp>? = null
    private var qaAt = 0L

    /** Mỗi lần bấm một công tắc là bảng dựng lại; danh sách app gần đây (UsageStats + icon) giữ 20 giây thay vì truy vấn lại. */
    private fun cachedQuickApps(): List<GameTools.QuickApp> {
        val now = android.os.SystemClock.elapsedRealtime()
        val c = qaCache
        if (c != null && now - qaAt < 20000L) return c
        return GameTools.quickApps(this).also { qaCache = it; qaAt = now }
    }

    /** Đặt bảng lên màn hình: thanh app bên cạnh + nội dung cuộn được. */
    private fun showPanel(box: LinearLayout, bx: Int, by: Int) {
        val dm = resources.displayMetrics
        val apps = cachedQuickApps()
        val sideW = if (apps.isEmpty()) 0 else dp(48)
        val w = minOf(dm.widthPixels - dp(16), dp(300) + sideW)
        val outer = LinearLayout(this)
        outer.orientation = LinearLayout.HORIZONTAL
        if (apps.isNotEmpty()) {
            // 11 biểu tượng có thể cao hơn màn hình ngang: cho cuộn dọc
            val ss = android.widget.ScrollView(this)
            ss.isVerticalScrollBarEnabled = false
            ss.addView(sidebar(apps))
            outer.addView(ss, LinearLayout.LayoutParams(sideW - dp(6), LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        val sc = android.widget.ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        sc.addView(box)
        outer.addView(sc, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val l = lp(w, WindowManager.LayoutParams.WRAP_CONTENT, true)
        l.x = (bx + dp(52)).coerceIn(dp(8), (dm.widthPixels - w - dp(8)).coerceAtLeast(dp(8)))
        if (dm.widthPixels > dm.heightPixels) {
            // màn ngang (đang chơi game): bảng cao hơn màn hình thì cuộn trong khung
            l.y = dp(8); l.height = (dm.heightPixels - dp(16)).coerceAtLeast(dp(200))
        } else {
            l.y = by.coerceIn(dp(8), (dm.heightPixels - dp(330)).coerceAtLeast(dp(8)))
        }
        try { wm.addView(outer, l); panel = outer } catch (e: Exception) { animNext = false; return }
        // mở bảng: phóng to từ vị trí bong bóng ra (chỉ khi mở mới, không phải dựng lại bảng đang mở)
        panelPx = (bx + dp(23) - l.x).toFloat().coerceIn(0f, w.toFloat())
        panelPy = (by + dp(23) - l.y).toFloat().coerceIn(0f, dp(300).toFloat())
        if (animNext && lite()) animNext = false
        if (animNext) {
            animNext = false
            outer.pivotX = panelPx; outer.pivotY = panelPy
            outer.scaleX = 0.3f; outer.scaleY = 0.3f; outer.alpha = 0f
            outer.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220L)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    // ---------------------------------------------------------------- quay video

    private fun recLabel(): String {
        if (!RecordService.recording) return "Quay video"
        val sec = (System.currentTimeMillis() - RecordService.startedAt) / 1000L
        return "Dừng " + String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
    }

    private fun toggleRecord() {
        if (RecordService.recording) {
            RecordService.stop(this)
        } else {
            closePanel()
            try { startActivity(Intent(this, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { toast("Không mở được hộp thoại quay màn hình") }
        }
        h.postDelayed({ if (panel != null) openPanel() }, 1500)
    }

    // ---------------------------------------------------------------- các trang cài đặt nổi (không rời game)

    private fun back(): LinearLayout = row(chip("‹ Quay lại", false) { page = 0; openPanel() })

    private fun stepper(box: LinearLayout, label: String, key: String, min: Int, max: Int, def: Int, step: Int, unit: String = "") {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        val t = TextView(this)
        t.text = label + ": " + p.getInt(key, def) + unit
        t.setTextColor(0xFFE8ECF5.toInt()); t.textSize = 12.5f
        r.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        fun chg(d: Int) {
            p.edit().putInt(key, (p.getInt(key, def) + d).coerceIn(min, max)).apply()
            applyConfig(); openPanel()
        }
        fun lpb() = LinearLayout.LayoutParams(dp(46), LinearLayout.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(3), dp(3), dp(3), dp(3)) }
        r.addView(chip("−", false) { chg(-step) }, lpb())
        r.addView(chip("+", false) { chg(step) }, lpb())
        box.addView(r)
    }

    private fun buildPage(box: LinearLayout) {
        box.addView(back())
        when (page) {
            1 -> buildHudPage(box)
            2 -> buildCrossPage(box)
            3 -> buildDevicesPage(box)
            4 -> buildSettingsPage(box)
            5 -> buildConfirmOffPage(box)
            6 -> buildPredictPage(box)
        }
    }

    private fun togglePredict() {
        if (PredictService.running) {
            PredictService.stop(this)
        } else if (PredictService.a11yReady()) {
            // Đã bật Trợ năng Siso Auto Click: chụp bằng Trợ năng, bật thẳng, không rời game
            try { ContextCompat.startForegroundService(this, Intent(this, PredictService::class.java).setAction(PredictService.ACTION_START_A11Y)) }
            catch (e: Exception) { toast("Không bật được dự đoán") }
        } else {
            toast("Bật Trợ năng Siso Auto Click để bật thẳng, không cần rời game")
            try { startActivity(Intent(this, PredictActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { toast("Không mở được hộp thoại xin quyền") }
        }
        for (d in longArrayOf(800L, 3000L, 7000L)) h.postDelayed({ if (panel != null && page == 6) openPanel() }, d)
    }

    private fun toggleCoach() {
        if (CoachService.running) {
            CoachService.stop(this)
        } else if (!Coach.hasKey(this)) {
            toast("Chưa có khóa Gemini. Dán khóa ở Cài đặt game → Hỗ trợ (dự đoán)")
        } else if (CoachService.a11yReady()) {
            // Bật thẳng, không mở hộp thoại, không rời game, menu và viền vẫn giữ nguyên
            try {
                ContextCompat.startForegroundService(this, Intent(this, CoachService::class.java).setAction(CoachService.ACTION_START_A11Y))
            } catch (e: Exception) { toast("Không bật được huấn luyện viên") }
        } else {
            // Chưa bật Trợ năng Siso Auto Click: phải xin quyền ghi màn hình (hộp thoại của hệ thống hiện lên trên game)
            toast("Bật Trợ năng Siso Auto Click để bật thẳng, không cần hộp thoại")
            try { startActivity(Intent(this, CoachActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { toast("Không mở được hộp thoại xin quyền") }
        }
        for (d in longArrayOf(800L, 3000L, 7000L)) h.postDelayed({ if (panel != null && page == 4) openPanel() }, d)
    }

    // ---------------------------------------------------------------- dịch chữ trong game (game chỉ hiện chữ, không có giọng)

    private var trLayer: TransLayer? = null
    @Volatile private var translating = false

    private var trClose: TextView? = null
    // luồng riêng, ưu tiên thấp: chụp + nén ảnh + chờ Gemini không giành CPU của game và không làm chậm đo ping
    private val trExec by lazy {
        java.util.concurrent.Executors.newSingleThreadExecutor(java.util.concurrent.ThreadFactory { r ->
            Thread { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND); r.run() }
        })
    }

    private var trSpeakBtn: TextView? = null
    private var trTts: android.speech.tts.TextToSpeech? = null
    private var trTtsReady = false
    @Volatile private var trSpeaking = false
    private var trHide: Runnable? = null

    private fun removeTr() {
        trHide?.let { h.removeCallbacks(it) }; trHide = null
        stopTrSpeech()
        trLayer?.let { removeView(it) }; trLayer = null
        trClose?.let { removeView(it) }; trClose = null
        trSpeakBtn?.let { removeView(it) }; trSpeakBtn = null
    }

    private var trG: GeminiSpeaker? = null

    private fun stopTrSpeech() {
        trSpeaking = false
        try { trG?.stop() } catch (e: Throwable) { }
        try { trTts?.stop() } catch (e: Throwable) { }
        trSpeakBtn?.text = "🔊"
    }

    private val trTtsCbs = ArrayList<(android.speech.tts.TextToSpeech) -> Unit>()

    /** Chạy cb khi bộ đọc đã sẵn sàng (khởi tạo một lần, nhiều yêu cầu đến sớm thì xếp hàng). Phát kiểu "trợ năng": hoà cùng tiếng game, không giành quyền âm thanh. */
    private fun withTrTts(cb: (android.speech.tts.TextToSpeech) -> Unit) {
        val t = trTts
        if (t != null && trTtsReady) { cb(t); return }
        trTtsCbs.add(cb)
        if (t != null) return   // đang khởi tạo
        trTts = android.speech.tts.TextToSpeech(this) { st ->
            val tt = trTts
            fun fail(msg: String) {
                toast(msg); trTtsCbs.clear()
                try { tt?.shutdown() } catch (e: Throwable) { }
                trTts = null; trTtsReady = false
            }
            if (st != android.speech.tts.TextToSpeech.SUCCESS || tt == null) { fail("Máy không có bộ đọc giọng nói"); return@TextToSpeech }
            val r = tt.setLanguage(java.util.Locale("vi", "VN"))
            if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                fail("Máy chưa có giọng tiếng Việt: cài ở Cài đặt → Chuyển văn bản thành giọng nói"); return@TextToSpeech
            }
            trTtsReady = true
            try {
                tt.setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
            } catch (e: Throwable) { }
            tt.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                override fun onStart(id: String?) { }
                override fun onDone(id: String?) { if (id == "trLast") h.post { onTrSpeechEnd() } }
                @Deprecated("API cũ, vẫn phải khai báo")
                override fun onError(id: String?) {
                    h.post { if (trTtsRetry) { trTtsRetry = false; toast("Bộ đọc báo lỗi, đang khởi động lại") } }
                    if (id == "trLast") h.post { onTrSpeechEnd() }
                }
            })
            h.post { val cbs = ArrayList(trTtsCbs); trTtsCbs.clear(); cbs.forEach { it(tt) } }
        }
    }

    /** Đọc to bản dịch (theo thứ tự trên xuống dưới) bằng giọng tiếng Việt của máy. */
    private fun speakTr(texts: List<String>, retry: Boolean = true) {
        if (texts.isEmpty()) return
        if (retry && GeminiTts.enabled(this)) { speakTrGemini(texts); return }
        trTtsRetry = retry
        withTrTts { if (!speakTrNow(texts) && retry) {
            // bộ đọc đã hỏng (hay gặp sau khi đổi giọng hoặc máy tắt bộ đọc nền): hủy rồi tạo lại một lần
            try { trTts?.shutdown() } catch (e: Throwable) { }
            trTts = null; trTtsReady = false
            h.post { speakTr(texts, false) }
        } }
    }
    private var trTtsRetry = false

    /** Đọc bản dịch chữ bằng giọng Gemini, lần lượt từng đoạn; lỗi thì đọc lại toàn bộ bằng giọng máy. */
    private fun speakTrGemini(texts: List<String>) {
        if (trLayer == null) return
        val sp = trG ?: GeminiSpeaker(this, android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).also { trG = it }
        sp.stop()
        trSpeaking = true
        trSpeakBtn?.text = "⏹"
        var failed = false
        for ((i, s) in texts.withIndex()) {
            val last = i == texts.lastIndex
            sp.speak(s, null, false,
                onDone = if (last) ({ h.post { onTrSpeechEnd() } }) else null,
                onFail = { e ->
                    if (!failed) {
                        failed = true
                        h.post {
                            sp.stop()
                            toast(if (e is GeminiHttpException && e.code == 429) "Gemini hết lượt đọc, tạm dùng giọng máy" else "Giọng Gemini lỗi, tạm dùng giọng máy")
                            if (trLayer != null) speakTr(texts, false)
                        }
                    }
                })
        }
    }

    /** Nghe thử giọng + tốc độ đang chọn (gender = 'M' / 'F' để nghe giọng nam / nữ). */
    private fun speakSample(gender: Char? = null) {
        if (GeminiTts.enabled(this)) {
            val sp = trG ?: GeminiSpeaker(this, android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).also { trG = it }
            sp.speak("Xin chào, đây là giọng đọc bản dịch.", gender, true,
                onFail = { h.post { toast("Giọng Gemini lỗi (mạng hoặc khóa Gemini)") } })
            return
        }
        withTrTts { t ->
            TtsPrefs.apply(this, t, gender)
            t.speak("Xin chào, đây là giọng đọc bản dịch.", android.speech.tts.TextToSpeech.QUEUE_FLUSH, TtsPrefs.params(this), "trSample")
        }
    }

    // slot 0 = giọng chung, 1 = giọng nam, 2 = giọng nữ
    private fun voiceKeys(slot: Int) = TtsPrefs.voiceKeys(slot)

    private fun voiceLabel(slot: Int = 0): String {
        return TtsPrefs.voiceLabel(this, slot)
    }

    /** Bấm lần lượt: Mặc định → Giọng 1 → Giọng 2 … → Mặc định; mỗi lần đổi đều đọc thử. */
    private fun cycleTtsVoice(slot: Int = 0) {
        val (vk, ik) = voiceKeys(slot)
        withTrTts { t ->
            val list = TtsPrefs.viVoices(t)
            if (list.isEmpty()) { toast("Máy không liệt kê giọng tiếng Việt nào để chọn"); return@withTrTts }
            if (list.size < 2) toast("Máy chỉ có một giọng tiếng Việt")
            val next = p.getInt(ik, -1) + 1
            if (next >= list.size) p.edit().putString(vk, "").putInt(ik, -1).apply()
            else p.edit().putString(vk, list[next].name).putInt(ik, next).apply()
            speakSample(when (slot) { 1 -> 'M'; 2 -> 'F'; else -> null })
            if (panel != null) openPanel()
        }
    }

    private fun speakTrNow(texts: List<String>): Boolean {
        val t = trTts ?: return false
        if (trLayer == null) return true
        try { t.stop() } catch (e: Throwable) { }
        TtsPrefs.apply(this, t)
        trSpeaking = true
        trSpeakBtn?.text = "⏹"
        var ok = true
        for ((i, s) in texts.withIndex()) {
            val r = t.speak(s.take(3500), if (i == 0) android.speech.tts.TextToSpeech.QUEUE_FLUSH else android.speech.tts.TextToSpeech.QUEUE_ADD, TtsPrefs.params(this),
                if (i == texts.lastIndex) "trLast" else "tr$i")
            if (r != android.speech.tts.TextToSpeech.SUCCESS) ok = false
        }
        if (!ok) { trSpeaking = false; trSpeakBtn?.text = "🔊" }
        return ok
    }

    /** Đọc xong: để bản dịch thêm vài giây rồi tự ẩn. */
    private fun onTrSpeechEnd() {
        if (!trSpeaking) return   // do người dùng tự bấm dừng: giữ nguyên bản dịch
        trSpeaking = false
        trSpeakBtn?.text = "🔊"
        val hide = trHide ?: return
        h.removeCallbacks(hide); h.postDelayed(hide, 3000L)
    }

    /** Chụp màn hình bằng Trợ năng (không hộp thoại), nhờ Gemini dịch chữ nước ngoài, vẽ bản dịch đè lên chỗ chữ gốc. */
    private fun translateScreen() {
        if (trLayer != null) { removeTr(); return }
        if (translating) { toast("Đang dịch, đợi một chút"); return }
        val s = ClickerService.inst
        if (Build.VERSION.SDK_INT < 30) { toast("Cần Android 11 trở lên để chụp màn hình bằng Trợ năng"); return }
        if (s == null) { toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng"); return }
        if (!Coach.hasKey(this)) { toast("Chưa có khóa Gemini. Dán khóa ở Cài đặt game → Hỗ trợ (dự đoán)"); return }
        closePanel(); page = 0
        translating = true
        toast("Đang dịch chữ trên màn hình…")
        h.postDelayed({   // đợi bảng menu biến mất khỏi khung hình rồi mới chụp
            try {
                s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, java.util.concurrent.Executor { r -> trExec.execute(r) },
                    object : android.accessibilityservice.AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(r: android.accessibilityservice.AccessibilityService.ScreenshotResult) {
                            try {
                                val hb = r.hardwareBuffer
                                val hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                                val full = hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hb.close()
                                if (full == null) throw IllegalStateException("no bitmap")
                                val sw = full.width; val sh = full.height
                                val jpeg = GameTextAi.toJpeg(full)
                                val thumb = GameTextAi.thumb(full)   // bản nhỏ để làm nền kính mờ
                                full.recycle()   // ảnh gốc ~10MB: trả ngay, đừng để GC phải dọn lúc đang chơi
                                val boxes = GameTextAi.translate(this@GameService, jpeg)
                                // dàn chữ xong ngay trên luồng nền: luồng chính (và game) chỉ việc thêm một cửa sổ nhỏ
                                val prep = if (boxes.isEmpty()) null else TrLayout.prepare(this@GameService, boxes, sw, sh, thumb)
                                thumb.recycle()
                                h.post { translating = false; if (prep == null) toast("Không thấy chữ nước ngoài") else showTr(prep) }
                            } catch (e: GeminiHttpException) {
                                h.post { translating = false; toast(if (e.code == 429) "Gemini báo hết lượt, đợi một chút" else "Lỗi Gemini (${e.code})") }
                            } catch (e: Throwable) {
                                h.post { translating = false; toast("Không dịch được, thử lại") }
                            }
                        }
                        override fun onFailure(errorCode: Int) {
                            h.post { translating = false; toast(if (errorCode == 3) "Chụp quá dày, thử lại sau 1 giây" else "Chụp màn hình lỗi ($errorCode)") }
                        }
                    })
            } catch (e: Throwable) { translating = false; toast("Không chụp được màn hình") }
        }, 350L)
    }

    private fun showTr(prep: TrPrepared) {
        removeTr()
        val v = TransLayer(this, prep)
        val b = prep.bounds
        // cửa sổ chỉ rộng bằng vùng có chữ, không nhận chạm: cảm ứng xuyên xuống game
        val l = lp(b.width().coerceAtLeast(1), b.height().coerceAtLeast(1), false)
        l.x = b.left; l.y = b.top
        try { wm.addView(v, l); trLayer = v } catch (e: Exception) { return }
        // nút ✕ nhỏ ở góc: là cửa sổ riêng, chỉ phần bằng nút này mới nhận chạm
        val x = TextView(this)
        x.text = "✕"; x.textSize = 14f; x.setTextColor(Color.WHITE); x.gravity = Gravity.CENTER
        x.background = ChamferDrawable(0xCC000000.toInt(), 0, 0f, dp(8).toFloat())
        x.setOnClickListener { removeTr() }
        val cl = lp(dp(34), dp(34), true)
        cl.x = resources.displayMetrics.widthPixels - dp(34) - dp(6); cl.y = dp(6)
        try { wm.addView(x, cl); trClose = x } catch (e: Exception) { }
        // nút 🔊 / ⏹ cạnh nút ✕: đọc lại hoặc dừng đọc
        val sp = TextView(this)
        sp.text = "🔊"; sp.textSize = 14f; sp.setTextColor(Color.WHITE); sp.gravity = Gravity.CENTER
        sp.background = ChamferDrawable(0xCC000000.toInt(), 0, 0f, dp(8).toFloat())
        sp.setOnClickListener {
            if (trSpeaking) { stopTrSpeech() } else {
                trHide?.let { hd -> h.removeCallbacks(hd); h.postDelayed(hd, 60000L) }   // đang nghe thì đừng tự ẩn giữa chừng
                speakTr(prep.texts)
            }
        }
        val sl = lp(dp(34), dp(34), true)
        sl.x = cl.x - dp(34) - dp(6); sl.y = dp(6)
        try { wm.addView(sp, sl); trSpeakBtn = sp } catch (e: Exception) { }
        val auto = p.getBoolean("tr_speak", true)
        val hide = Runnable { if (trLayer === v) removeTr() }
        trHide = hide
        h.postDelayed(hide, if (auto) 60000L else 12000L)   // tự ẩn sau 12 giây; đang đọc thì đợi đọc xong (tối đa 60 giây)
        if (auto) speakTr(prep.texts)
    }

    private fun toggleVoiceTr() {
        if (VoiceTranslateService.running) {
            VoiceTranslateService.stop(this)
        } else if (Build.VERSION.SDK_INT < 29) {
            toast("Cần Android 10 trở lên")
        } else if (!Coach.hasKey(this)) {
            toast("Chưa có khóa Gemini. Dán khóa ở Cài đặt game → Hỗ trợ (dự đoán)")
        } else {
            try { startActivity(Intent(this, VoiceTranslateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
            catch (e: Exception) { toast("Không mở được hộp thoại xin quyền") }
        }
        for (d in longArrayOf(800L, 3000L)) h.postDelayed({ if (panel != null && page == 4) openPanel() }, d)
    }

    private fun buildPredictPage(box: LinearLayout) {
        panelTitle?.text = "Dự đoán địch"
        val on = PredictService.running
        box.addView(row(
            chip(if (on) "Dự đoán: Bật" else "Dự đoán: Tắt", on) { togglePredict() },
            chip("Chọn màu địch", false) {
                if (PredictService.calibrate()) closePanel() else toast("Hãy bật dự đoán trước")
            }
        ))
        stepper(box, "Nhìn trước", "pred_ms", 200, 1500, 600, 100, " ms")
        stepper(box, "Độ nhạy màu", "pred_tol", 30, 140, 70, 10)
        val arrowIdx = p.getInt("pred_arrow_idx", -1)
        box.addView(row(chip("Màu mũi tên: Tự động", arrowIdx < 0) {
            p.edit().putInt("pred_arrow_idx", -1).apply(); PredictService.refreshArrow(this); openPanel()
        }))
        val arrowDots = LinearLayout(this)
        arrowDots.orientation = LinearLayout.HORIZONTAL
        arrowDots.gravity = Gravity.CENTER
        PredictService.ARROW_COLORS.forEachIndexed { i, col ->
            val d = View(this)
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(col)
                setStroke(dp(if (i == arrowIdx) 3 else 1), if (i == arrowIdx) Color.WHITE else 0x55888888)
            }
            d.setOnClickListener { p.edit().putInt("pred_arrow_idx", i).apply(); PredictService.refreshArrow(this); openPanel() }
            arrowDots.addView(d, LinearLayout.LayoutParams(dp(30), dp(30)).apply { setMargins(dp(5), dp(6), dp(5), dp(6)) })
        }
        box.addView(arrowDots)
        val hint = TextView(this)
        hint.setTextColor(0xFFB8C2E0.toInt()); hint.textSize = 11f
        hint.text = "Chỉ đoán được địch đang hiện trên màn hình: app chỉ nhìn ảnh màn hình, không đọc dữ liệu game. " +
            "Bật xong, chạm vào địch (nên chạm thanh máu hoặc viền màu rõ) để chọn màu. Mũi tên chỉ nơi địch sẽ tới nếu giữ nguyên hướng đang đi. " +
            "Nhân vật của bạn được coi là ở giữa màn hình."
        box.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
    }

    private fun buildConfirmOffPage(box: LinearLayout) {
        panelTitle?.text = "Tắt menu game?"
        val msg = TextView(this)
        msg.setTextColor(0xFFE8ECF5.toInt()); msg.textSize = 13f
        msg.text = "Tắt toàn bộ menu game: bong bóng, thông số, tâm ảo, thanh công cụ, dock và tự mở menu. Muốn dùng lại phải bật lại trong Cài đặt Game."
        box.addView(msg, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(8) })
        box.addView(row(
            chip("Hủy", false) { page = 0; openPanel() },
            chip("Xác nhận tắt", true) { turnOffMenu() }
        ))
    }

    private fun buildSettingsPage(box: LinearLayout) {
        panelTitle?.text = "Cài đặt"
        box.addView(row(
            chip(if (lite()) "Chế độ nhẹ: Bật" else "Chế độ nhẹ: Tắt", lite()) { flip("lite_fx", false) }
        ))
        box.addView(row(
            chip("Cài đặt thông số ›", false) { page = 1; openPanel() },
            chip("Cài đặt tâm ảo ›", false) { page = 2; openPanel() }
        ))
        box.addView(row(
            chip("Dự đoán địch ›", PredictService.running) { page = 6; openPanel() }
        ))
        box.addView(row(
            chip(if (CoachService.running) "Hỗ trợ dự đoán: Bật" else "Hỗ trợ dự đoán: Tắt", CoachService.running) { toggleCoach() }
        ))
        box.addView(row(
            chip(if (VoiceTranslateService.running) "Dịch giọng: Bật" else "Dịch giọng: Tắt", VoiceTranslateService.running) { toggleVoiceTr() }
        ))
        box.addView(row(
            chip(if (p.getBoolean("vt_speak", false)) "Đọc dịch giọng: Bật" else "Đọc dịch giọng: Tắt", p.getBoolean("vt_speak", false)) {
                // Trước đây tắt công tắc này chỉ chặn CÂU MỚI, câu đang đọc dở (hoặc còn xếp hàng) vẫn đọc hết mới im,
                // nên lúc thoại ra liên tục thì tắt xong vẫn cứ nghe như chưa tắt được. Giờ tắt là im ngay.
                val wasOn = p.getBoolean("vt_speak", false)
                flip("vt_speak", false)
                if (wasOn) VoiceTranslateService.inst?.muteNow()
            }
        ))
        box.addView(row(
            chip(if (p.getBoolean("vt_filter", true)) "Lọc nhạc/tiếng ồn: Bật" else "Lọc nhạc/tiếng ồn: Tắt", p.getBoolean("vt_filter", true)) { flip("vt_filter", true) }
        ))
        stepper(box, "Tốc độ đọc", "tts_rate", 50, 200, 100, 10, "%")
        stepper(box, "Âm lượng giọng đọc", "tts_vol", 10, 100, 100, 10, "%")
        val gem = GeminiTts.enabled(this)
        box.addView(row(
            chip(if (gem) "Nguồn giọng: Gemini (AI)" else "Nguồn giọng: Máy", gem) { GeminiTts.toggleEngine(this); openPanel() }
        ))
        box.addView(row(
            chip("Giọng đọc: " + (if (gem) GeminiTts.label(this, 0) else voiceLabel()), false) { if (gem) { GeminiTts.cycle(this, 0); speakSample(); openPanel() } else cycleTtsVoice() },
            chip("Nghe thử", false) { speakSample() }
        ))
        box.addView(row(
            chip(if (p.getBoolean("vt_gender", true)) "Nhận giọng nam/nữ: Bật" else "Nhận giọng nam/nữ: Tắt", p.getBoolean("vt_gender", true)) { flip("vt_gender", true) }
        ))
        if (p.getBoolean("vt_gender", true)) {
            box.addView(row(
                chip("Giọng nam: " + (if (gem) GeminiTts.label(this, 1) else voiceLabel(1)), false) { if (gem) { GeminiTts.cycle(this, 1); speakSample('M'); openPanel() } else cycleTtsVoice(1) },
                chip("Giọng nữ: " + (if (gem) GeminiTts.label(this, 2) else voiceLabel(2)), false) { if (gem) { GeminiTts.cycle(this, 2); speakSample('F'); openPanel() } else cycleTtsVoice(2) }
            ))
        }
        box.addView(row(
            chip(if (p.getBoolean("diag_on", false)) "Chẩn đoán nút ảo: Bật" else "Chẩn đoán nút ảo: Tắt", p.getBoolean("diag_on", false)) {
                if (!p.getBoolean("diag_on", false)) ClickerService.inst?.game?.diagReset()
                flip("diag_on", false)
            }
        ))
        val edgeOn = p.getBoolean("edge_mode", false)
        box.addView(row(
            chip(if (edgeOn) "Kiểu mở: Kéo từ viền" else "Kiểu mở: Bong bóng", edgeOn) { flip("edge_mode", false) }
        ))
        if (edgeOn) {
            box.addView(row(
                chip(if (p.getBoolean("edge_right", true)) "Viền: Phải" else "Viền: Trái", false) { flip("edge_right", true) }
            ))
            stepper(box, "Vị trí dọc", "edge_y", 5, 90, 40, 5, "%")
            stepper(box, "Độ cao vùng kéo", "edge_h", 120, 600, 240, 40, "dp")
            val hint = TextView(this)
            hint.setTextColor(0xFFB8C2E0.toInt()); hint.textSize = 11f
            hint.text = "Kéo từ dải sáng ở mép màn hình vào trong (hoặc chạm vào dải) để mở menu. Cần bật “Bong bóng điều khiển nhanh” trong Cài đặt Game."
            box.addView(hint, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        }
        box.addView(row(
            chip(if (p.getBoolean("auto_menu", false)) "Tự mở menu: Bật" else "Tự mở menu: Tắt", p.getBoolean("auto_menu", false)) { toggleAutoMenu() }
        ))
        box.addView(row(
            chip("Thiết bị kết nối ›", false) { page = 3; openPanel() },
            chip("Đặt lại giờ chơi", false) {
                p.edit().putLong("play_start", System.currentTimeMillis()).apply(); restDone = 0; toast("Đã đặt lại giờ chơi")
            }
        ))
        if (!GameTools.hasUsageAccess(this)) {
            box.addView(row(chip("Cấp quyền để hiện app gần đây", false) {
                toast("Chọn Siso Browser rồi bật “Cho phép truy cập”")
                GameTools.openUsageAccess(this)
            }))
        }
    }

    private fun buildHudPage(box: LinearLayout) {
        panelTitle?.text = "Thông số"
        box.addView(row(
            chip("Hiện thông số", p.getBoolean("hud_on", false)) { flip("hud_on", false) },
            chip("Khoá vị trí", p.getBoolean("hud_lock", false)) { flip("hud_lock", false) }
        ))
        val items = listOf(
            Triple("Pin", "hud_bat", true), Triple("Nhiệt độ", "hud_temp", true), Triple("RAM", "hud_ram", true),
            Triple("Xung CPU", "hud_cpu", true), Triple("Mạng", "hud_net", true), Triple("Ping", "hud_ping", true),
            Triple("FPS / Hz", "hud_fps", true), Triple("Giờ", "hud_clock", false), Triple("Giờ chơi", "hud_play", true),
            Triple("Dự đoán pin", "hud_batpred", true)
        )
        items.chunked(3).forEach { c ->
            val cs = c.map { t -> chip(t.first, p.getBoolean(t.second, t.third)) { flip(t.second, t.third) } }
            box.addView(row(*cs.toTypedArray()))
        }
        val host = p.getString("ping_host", "8.8.8.8:53") ?: "8.8.8.8:53"
        box.addView(row(
            chip("Ping Google", host == "8.8.8.8:53") { p.edit().putString("ping_host", "8.8.8.8:53").apply(); openPanel() },
            chip("Ping Cloudflare", host == "1.1.1.1:443") { p.edit().putString("ping_host", "1.1.1.1:443").apply(); openPanel() }
        ))
        box.addView(row(chip("Viền theo nhiệt độ máy", p.getBoolean("heat_on", false)) { flip("heat_on", false) }))
        stepper(box, "Cỡ chữ", "hud_size", 9, 20, 12, 1)
        stepper(box, "Độ đậm nền", "hud_alpha", 20, 100, 80, 10, "%")
        val rest = p.getInt("rest_min", 0)
        val opts = listOf(0, 30, 45, 60)
        box.addView(row(*opts.map { m ->
            chip(if (m == 0) "Không nhắc nghỉ" else "Nghỉ ${m}p", rest == m) { p.edit().putInt("rest_min", m).apply(); restDone = 0; openPanel() }
        }.toTypedArray()))
    }

    private fun buildCrossPage(box: LinearLayout) {
        panelTitle?.text = "Tâm ảo"
        box.addView(row(chip("Hiện tâm ảo", p.getBoolean("ch_on", false)) { flip("ch_on", false) }))
        val st = p.getInt("ch_style", 0).coerceIn(0, CH_STYLES.size - 1)
        CH_STYLES.toList().chunked(2).forEachIndexed { r, two ->
            box.addView(row(*two.mapIndexed { j, n ->
                val idx = r * 2 + j
                chip(n, st == idx) { p.edit().putInt("ch_style", idx).apply(); applyConfig(); openPanel() }
            }.toTypedArray()))
        }
        val dots = LinearLayout(this)
        dots.orientation = LinearLayout.HORIZONTAL
        dots.gravity = Gravity.CENTER
        val sel = p.getInt("ch_color", 0)
        CH_COLORS.forEachIndexed { i, col ->
            val d = View(this)
            d.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL; setColor(col)
                setStroke(dp(if (i == sel) 3 else 1), if (i == sel) Color.WHITE else 0x55888888)
            }
            d.setOnClickListener { p.edit().putInt("ch_color", i).apply(); applyConfig(); openPanel() }
            dots.addView(d, LinearLayout.LayoutParams(dp(30), dp(30)).apply { setMargins(dp(5), dp(6), dp(5), dp(6)) })
        }
        box.addView(dots)
        stepper(box, "Kích thước", "ch_size", 16, 160, 40, 8, " dp")
        stepper(box, "Độ đậm", "ch_alpha", 10, 100, 90, 10, "%")
        stepper(box, "Độ dày nét", "ch_thick", 50, 250, 100, 25, "%")
        stepper(box, "Lệch ngang", "ch_dx", -150, 150, 0, 10, " dp")
        stepper(box, "Lệch dọc", "ch_dy", -150, 150, 0, 10, " dp")
    }

    private fun buildDevicesPage(box: LinearLayout) {
        panelTitle?.text = "Thiết bị kết nối"
        val ds = GameAssist.devices(this)
        if (ds.isEmpty()) {
            val t = TextView(this); t.text = "Không thấy thiết bị nào."; t.setTextColor(0xFFB8C2E0.toInt()); t.textSize = 13f
            t.setPadding(dp(6), dp(10), dp(6), dp(10)); box.addView(t)
        }
        ds.forEach { d ->
            val t = TextView(this)
            t.text = d.glyph + "  " + d.name + "\n" + d.kind
            t.setTextColor(0xFFE8ECF5.toInt()); t.textSize = 13f
            t.setPadding(dp(6), dp(6), dp(6), dp(6))
            box.addView(t)
        }
    }

    /** Thanh app mở nhanh bên cạnh bảng điều khiển. */
    /** Mở app dạng cửa sổ nổi để không đẩy game ra nền: Siso Browser dùng cửa sổ nổi riêng, app khác xin Android mở cửa sổ tự do (freeform). */
    private fun openAsPopup(pkg: String) {
        if (pkg == packageName) {
            try {
                androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, PopupBrowserService::class.java).setAction(PopupBrowserService.ACTION_OPEN))
                return
            } catch (e: Throwable) { }
            openFull(pkg); return
        }
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        val b: Bundle? = try {
            val dm = resources.displayMetrics
            val w = (dm.widthPixels * 0.6).toInt().coerceAtLeast(dp(280)).coerceAtMost(dm.widthPixels)
            val h = (dm.heightPixels * 0.78).toInt()
            val l = (dm.widthPixels - w) / 2; val t = (dm.heightPixels - h) / 2
            val o = android.app.ActivityOptions.makeBasic().setLaunchBounds(android.graphics.Rect(l, t, l + w, t + h)).toBundle()
            o?.putInt("android.activity.windowingMode", 5)   // WINDOWING_MODE_FREEFORM
            o
        } catch (e: Throwable) { null }
        try {
            if (b != null) startActivity(i, b) else startActivity(i)
        } catch (e: Throwable) { try { startActivity(i) } catch (x: Throwable) { } }
        if (!packageManager.hasSystemFeature("android.software.freeform_window_management") && !p.getBoolean("pop_hint", false)) {
            p.edit().putBoolean("pop_hint", true).apply()
            Toast.makeText(this, "Máy chưa bật cửa sổ tự do nên app có thể mở toàn màn hình. Bật “Enable freeform windows” trong Tùy chọn nhà phát triển.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openFull(pkg: String) {
        try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: Exception) { }
    }

    private fun sidebar(apps: List<GameTools.QuickApp>): LinearLayout {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(3), dp(8), dp(3), dp(8))
        col.background = ChamferDrawable(0xF2151A2A.toInt(), accent(), dp(1).toFloat(), dp(16).toFloat())
        apps.forEach { a ->
            val iv = android.widget.ImageView(this)
            iv.setImageDrawable(a.icon)
            iv.setOnClickListener { closePanel(); openAsPopup(a.pkg) }
            iv.setOnLongClickListener { closePanel(); openFull(a.pkg); true }   // giữ = mở toàn màn hình như thường
            col.addView(iv, LinearLayout.LayoutParams(dp(34), dp(34)).apply { setMargins(0, dp(4), 0, dp(4)) })
        }
        return col
    }

    // ---------------------------------------------------------------- công cụ Tăng tốc

    private fun statLine(): String {
        val bt = GameTools.batPct(this)
        val tp = GameTools.batTemp(this)
        return "RAM " + GameTools.ramPct(this) + "%  ·  Pin " + (if (bt < 0) "--" else "$bt%") +
            (if (tp != null) "  ·  " + String.format(Locale.US, "%.1f°C", tp) else "")
    }

    private fun boost() {
        val before = GameTools.freeMb(this)
        val n = GameTools.cleanRam(this)
        toast("Đang dọn $n app chạy nền…")
        h.postDelayed({
            val gain = GameTools.freeMb(this) - before
            toast(if (gain > 0) "Đã giải phóng khoảng $gain MB RAM" else "RAM đã gọn, không dọn thêm được")
            showSweep()
            GameFx.buzz(this)
            if (panel != null) openPanel()
        }, 1200)
    }

    private fun freeStorage() {
        val b = GameTools.cleanStorage(this)
        toast("Đã xóa " + GameTools.fmtBytes(b) + " bộ nhớ đệm của Siso")
    }

    private fun shot() {
        closePanel()
        tbar?.visibility = View.INVISIBLE
        heat?.visibility = View.INVISIBLE
        h.postDelayed({
            GameTools.framedShot(this, accent()) { r ->
                when (r) {
                    GameTools.SHOT_FRAMED -> toast("Đã lưu ảnh có khung vào Pictures/Siso")
                    GameTools.SHOT_FAIL -> toast("Cần bật dịch vụ Siso Auto Click trong Trợ năng (Android 9 trở lên)")
                }
            }
            h.postDelayed({ tbar?.visibility = View.VISIBLE; heat?.visibility = View.VISIBLE }, 1200)
        }, 350)
    }

    private fun toggleDnd() {
        if (!GameAssist.hasDndAccess(this)) {
            toast("Cấp quyền “Không làm phiền” cho Siso Browser")
            try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
        } else {
            GameAssist.setDnd(this, !GameAssist.dndOn(this))
            toast(if (GameAssist.dndOn(this)) "Đã bật Không làm phiền" else "Đã tắt Không làm phiền")
        }
    }

    private fun timerLabel(): String {
        val left = timerEnd - System.currentTimeMillis()
        return if (left > 0) "Hẹn giờ " + ((left + 59999L) / 60000L) + "p" else "Hẹn giờ"
    }

    /** Bấm lần lượt: 15, 30, 45, 60 phút rồi tắt. Hết giờ sẽ nhắc trên màn hình. */
    private fun cycleTimer() {
        val next = longArrayOf(15, 30, 45, 60).firstOrNull { it > timerMin } ?: 0L
        timerMin = next
        if (next == 0L) { timerEnd = 0L; toast("Đã tắt hẹn giờ") }
        else { timerEnd = System.currentTimeMillis() + next * 60000L; timerNotified = false; toast("Hẹn giờ $next phút") }
        if (panel != null) openPanel()
    }

    // ---------------------------------------------------------------- thanh công cụ trên cùng

    private fun addTopBar() {
        val narrow = resources.displayMetrics.widthPixels < dp(440)
        tbarNarrow = narrow
        val bar = LinearLayout(this)
        bar.orientation = if (narrow) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(10), dp(2), dp(6), dp(2))
        bar.background = ChamferDrawable(0xCC0B1020.toInt(), accent(), dp(1).toFloat(), dp(12).toFloat())

        // hàng số liệu: sparkline RAM / Pin / FPS + đồng hồ kim Ping (+ chữ hẹn giờ / đang quay khi có)
        val stats = LinearLayout(this)
        stats.orientation = LinearLayout.HORIZONTAL
        stats.gravity = Gravity.CENTER_VERTICAL
        val d = (getSystemService(DISPLAY_SERVICE) as DisplayManager).getDisplay(0)
        val maxFps = (d?.let { Math.round(it.refreshRate) } ?: 60).coerceAtLeast(60).toFloat()
        val ram = SparkCell(this, "RAM", 100f, accent())
        val bat = SparkCell(this, "PIN", 100f, 0xFF00E676.toInt())
        val fps = SparkCell(this, "FPS", maxFps, 0xFF00E5FF.toInt())
        val ping = PingGauge(this)
        fun gap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(5) }
        stats.addView(ram, gap()); stats.addView(bat, gap()); stats.addView(fps, gap()); stats.addView(ping, gap())
        val txt = TextView(this)
        txt.typeface = Typeface.MONOSPACE
        txt.setTextColor(Color.WHITE)
        txt.textSize = 10.5f
        txt.visibility = View.GONE
        stats.addView(txt)
        sRam = ram; sBat = bat; sFps = fps; gPing = ping
        tbarTxt = txt

        val btns = LinearLayout(this)
        btns.orientation = LinearLayout.HORIZONTAL
        btns.gravity = Gravity.CENTER_VERTICAL
        fun ib(label: String, go: () -> Unit) {
            val v = TextView(this)
            v.text = label; v.textSize = 11.5f; v.typeface = Typeface.DEFAULT_BOLD; v.setTextColor(Color.WHITE)
            v.setPadding(dp(9), dp(5), dp(9), dp(5))
            v.setOnClickListener { go() }
            btns.addView(v)
        }
        ib("CHỤP") { shot() }
        ib("QUAY") { toggleRecord() }
        ib("DỌN") { boost() }
        ib("DND") { toggleDnd() }
        ib("MENU") { togglePanel() }
        bar.addView(stats)
        bar.addView(btns, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            if (narrow) gravity = Gravity.CENTER_HORIZONTAL
        })
        val l = lp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, true)
        l.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        l.x = 0; l.y = dp(4)
        try { wm.addView(bar, l); tbar = bar } catch (e: Exception) { }
    }

    private fun updateBar(now: Long) {
        if (tbar != null && tbarNarrow != (resources.displayMetrics.widthPixels < dp(440))) {
            // xoay màn hình: dựng lại thanh cho vừa chiều rộng mới
            removeTopBar(); addTopBar()
        }
        heat?.let { it.lite = lite(); it.setHeat(heatLevel()) }
        val lt = lite()
        sRam?.lite = lt; sBat?.lite = lt; sFps?.lite = lt; gPing?.lite = lt
        if (timerEnd > 0L && now >= timerEnd && !timerNotified) {
            timerNotified = true; timerEnd = 0L; timerMin = 0L
            Toast.makeText(this, "Hết giờ hẹn. Nghỉ tay một chút nhé", Toast.LENGTH_LONG).show()
        }
        val t = tbarTxt ?: return
        if (tbar != null) kickPing(now)
        sRam?.let { val rp = GameTools.ramPct(this); it.push(rp.toFloat(), "$rp%") }
        sBat?.let { val bt = GameTools.batPct(this); if (bt >= 0) it.push(bt.toFloat(), "$bt%") }
        sFps?.let {
            val d = dispMgr.getDisplay(0)
            val fps = if (now - GameAssist.webFpsAt < 3000L) GameAssist.webFps else (d?.let { x -> Math.round(x.refreshRate) } ?: 0)
            it.push(fps.toFloat(), fps.toString())
        }
        gPing?.set(lastPing)
        val left = timerEnd - now
        val extra = (if (left > 0) "Hẹn " + ((left + 59999L) / 60000L) + "p" else "") +
            (if (RecordService.recording) (if (left > 0) "  " else "") + "● " + recLabel().removePrefix("Dừng ") else "")
        t.text = extra
        t.visibility = if (extra.isEmpty()) View.GONE else View.VISIBLE
    }

    override fun onDestroy() {
        if (inst === this) inst = null
        h.removeCallbacks(tick)
        GamePerf.unregisterThermalGuard(this, thermalL); thermalL = null
        GamePerf.releaseWifiLock()
        if (screenRxOn) { try { unregisterReceiver(screenRx) } catch (e: Throwable) { }; screenRxOn = false }
        try { bgExec.shutdown() } catch (e: Throwable) { }
        try { trExec.shutdownNow() } catch (e: Throwable) { }
        removeTr()
        try { trG?.shutdown() } catch (e: Throwable) { }; trG = null
        try { trTts?.shutdown() } catch (e: Throwable) { }; trTts = null; trTtsReady = false; trTtsCbs.clear()
        closePanel(); removeHud(); removeCross(); removeBubble(); removeEdge(); removeTopBar(); removeDock(); removeDiag(); removeHeat(); removeView(sweepV); sweepV = null
        p.edit().putLong("play_start", 0L).apply()
        super.onDestroy()
    }
}
