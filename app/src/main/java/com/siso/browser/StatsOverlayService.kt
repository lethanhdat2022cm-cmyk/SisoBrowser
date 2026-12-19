package com.siso.browser

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Overlay thông số THẬT của máy, nổi trên mọi ứng dụng khác (kể cả khi đang chơi game).
 * Cần quyền "Hiển thị trên ứng dụng khác"; chạy như dịch vụ nền có thông báo để Android không tắt.
 * Kéo overlay để đổi vị trí. Các mục hiển thị chỉnh trong SISO OS → Overlay thông số.
 */
class StatsOverlayService : Service() {
    companion object {
        const val ACTION_STOP = "com.siso.browser.OVERLAY_STOP"
        const val CHAN = "siso_overlay"
        const val NOTIF = 4107
    }

    private var wm: WindowManager? = null
    private var tv: TextView? = null
    private val h = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("siso_os", MODE_PRIVATE) }
    private var lastRx = 0L
    private var lastTx = 0L
    private var lastT = 0L
    private val tick = object : Runnable {
        override fun run() { try { update() } catch (e: Throwable) { }; h.postDelayed(this, 1000) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (i?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
        if (tv == null) addOverlay()
        prefs.edit().putBoolean("ov_on", true).apply()
        h.removeCallbacks(tick); h.post(tick)
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Overlay thông số", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, StatsOverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Overlay thông số đang bật")
            .setContentText("Chạm Tắt để dừng")
            .addAction(0, "Tắt", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF, n)
    }

    private fun addOverlay() {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val t = TextView(this)
        t.typeface = Typeface.MONOSPACE
        t.setTextColor(Color.WHITE)
        t.setPadding(dp(10), dp(8), dp(10), dp(8))
        t.background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat(); setColor(Color.argb(200, 12, 15, 26)); setStroke(dp(1), 0x33FFFFFF)
        }
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = prefs.getInt("ov_x", dp(12)); lp.y = prefs.getInt("ov_y", dp(90))
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        t.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; true }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt()
                    try { w.updateViewLayout(v, lp) } catch (x: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> { prefs.edit().putInt("ov_x", lp.x).putInt("ov_y", lp.y).apply(); true }
                else -> false
            }
        }
        try { w.addView(t, lp); tv = t } catch (e: Exception) { stopSelf() }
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

    private fun rate(b: Double): String = when {
        b >= 1048576 -> String.format(Locale.US, "%.1f MB/s", b / 1048576)
        b >= 1024 -> String.format(Locale.US, "%.0f KB/s", b / 1024)
        else -> String.format(Locale.US, "%.0f B/s", b)
    }

    private fun update() {
        val t = tv ?: return
        val cfg = try { JSONObject(prefs.getString("ov_cfg", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        val f = cfg.optJSONObject("f") ?: JSONObject()
        fun on(k: String, d: Int = 1) = f.optInt(k, d) != 0
        val gb = 1024.0 * 1024 * 1024
        val L = ArrayList<String>()
        if (on("bat") || on("temp")) {
            val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (b != null) {
                val lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val chg = b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                if (on("bat") && lv >= 0) {
                    L.add("Pin " + (lv * 100 / sc) + "%" + if (chg) " (sạc)" else "")
                    L.addAll(GameTools.batLines(this))
                }
                if (on("temp")) L.add("Nhiệt " + String.format(Locale.US, "%.1f", b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0) + "°C")
            }
        }
        if (on("ram")) {
            val mi = ActivityManager.MemoryInfo()
            (getSystemService(ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
            L.add(String.format(Locale.US, "RAM %.1f/%.1f GB", (mi.totalMem - mi.availMem) / gb, mi.totalMem / gb))
        }
        if (on("cpu")) cpuGhz()?.let { L.add("CPU $it") }
        if (on("net")) {
            val rx = TrafficStats.getTotalRxBytes(); val tx = TrafficStats.getTotalTxBytes(); val now = System.currentTimeMillis()
            if (lastT > 0 && rx >= 0 && now > lastT) {
                val dt = (now - lastT) / 1000.0
                L.add("↓" + rate((rx - lastRx) / dt) + " ↑" + rate((tx - lastTx) / dt))
            }
            lastRx = rx; lastTx = tx; lastT = now
        }
        if (on("hz")) {
            val d = (getSystemService(DISPLAY_SERVICE) as DisplayManager).getDisplay(0)
            if (d != null) L.add(Math.round(d.refreshRate).toString() + " Hz")
        }
        if (on("time")) L.add(SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date()))
        if (L.isEmpty()) L.add("SISO")
        t.text = L.joinToString("\n")
        t.textSize = cfg.optInt("s", 12).coerceIn(9, 20).toFloat()
        (t.background as? GradientDrawable)?.setColor(Color.argb((cfg.optInt("a", 80).coerceIn(20, 100) * 255 / 100), 12, 15, 26))
    }

    override fun onDestroy() {
        h.removeCallbacks(tick)
        try { tv?.let { wm?.removeView(it) } } catch (e: Exception) { }
        tv = null
        prefs.edit().putBoolean("ov_on", false).apply()
        super.onDestroy()
    }
}
