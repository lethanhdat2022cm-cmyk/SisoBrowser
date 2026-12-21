package com.siso.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

/**
 * Bong bóng nổi trên mọi ứng dụng khác: chạm để mở menu nhanh (Siso Browser, Siso OS, Terminal, Auto Click),
 * kéo để đổi vị trí, hiện số thông báo đang chờ. Cần quyền "Hiển thị trên ứng dụng khác".
 */
class FloatingBubbleService : Service() {
    companion object {
        const val ACTION_STOP = "com.siso.browser.BUBBLE_STOP"
        const val CHAN = "siso_bubble"
        const val NOTIF = 4108
    }

    private var wm: WindowManager? = null
    private var bubble: TextView? = null
    private var bubbleLp: WindowManager.LayoutParams? = null
    private var panel: LinearLayout? = null
    private val h = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("siso_os", MODE_PRIVATE) }
    private val tick = object : Runnable {
        override fun run() { try { refresh() } catch (e: Throwable) { }; h.postDelayed(this, 2000) }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (i?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            prefs.edit().putBoolean("bub_on", false).apply()
            stopSelf(); return START_NOT_STICKY
        }
        if (bubble == null) addBubble()
        prefs.edit().putBoolean("bub_on", true).apply()
        h.removeCallbacks(tick); h.post(tick)
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Bong bóng nổi", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1,
            Intent(this, FloatingBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Bong bóng Siso đang bật")
            .setContentText("Chạm Tắt để dừng")
            .addAction(0, "Tắt", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF, n)
    }

    private fun addBubble() {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val t = TextView(this)
        t.text = "S"
        t.gravity = Gravity.CENTER
        t.setTextColor(Color.WHITE)
        t.textSize = 17f
        t.typeface = Typeface.DEFAULT_BOLD
        t.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(Color.argb(235, 110, 91, 255)); setStroke(dp(2), 0x66FFFFFF)
        }
        val size = dp(48)
        val lp = WindowManager.LayoutParams(size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = prefs.getInt("bub_x", dp(8)); lp.y = prefs.getInt("bub_y", dp(260))
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        t.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true
                    if (moved) {
                        hidePanel()
                        lp.x = ox + dx.toInt(); lp.y = oy + dy.toInt()
                        try { w.updateViewLayout(v, lp) } catch (x: Exception) { }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) prefs.edit().putInt("bub_x", lp.x).putInt("bub_y", lp.y).apply()
                    else togglePanel()
                    true
                }
                else -> false
            }
        }
        try { w.addView(t, lp); bubble = t; bubbleLp = lp } catch (e: Exception) { stopSelf() }
    }

    private fun togglePanel() { if (panel != null) hidePanel() else showPanel() }

    private fun hidePanel() {
        try { panel?.let { wm?.removeView(it) } } catch (e: Exception) { }
        panel = null
    }

    private fun open(c: Class<*>) {
        startActivity(Intent(this, c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun showPanel() {
        val w = wm ?: return
        val b = bubbleLp ?: return
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(6), dp(6), dp(6), dp(6))
        col.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat(); setColor(Color.argb(238, 12, 15, 26)); setStroke(dp(1), 0x33FFFFFF)
        }
        fun item(label: String, go: () -> Unit) {
            val t = TextView(this)
            t.text = label
            t.setTextColor(Color.WHITE)
            t.textSize = 15f
            t.setPadding(dp(14), dp(10), dp(14), dp(10))
            t.setOnClickListener { hidePanel(); try { go() } catch (e: Throwable) { } }
            col.addView(t)
        }
        val n = SisoMediaListener.count()
        item("Siso Browser") { open(MainActivity::class.java) }
        item(if (n > 0) "Siso OS ($n thông báo)" else "Siso OS") { open(OsActivity::class.java) }
        item("Terminal") { open(TerminalActivity::class.java) }
        item("Auto Click") { open(ClickerActivity::class.java) }
        item("Tắt bong bóng") { stopSelf() }
        col.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_OUTSIDE) hidePanel(); false }
        val pw = dp(190)
        val lp = WindowManager.LayoutParams(pw, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        val onRight = b.x > resources.displayMetrics.widthPixels / 2
        lp.x = if (onRight) (b.x - pw - dp(8)).coerceAtLeast(0) else b.x + dp(56)
        lp.y = b.y
        try { w.addView(col, lp); panel = col } catch (e: Exception) { }
    }

    private fun refresh() {
        val n = SisoMediaListener.count()
        bubble?.text = if (n > 99) "99+" else if (n > 0) n.toString() else "S"
    }

    override fun onDestroy() {
        h.removeCallbacks(tick)
        hidePanel()
        try { bubble?.let { wm?.removeView(it) } } catch (e: Exception) { }
        bubble = null
        prefs.edit().putBoolean("bub_on", false).apply()
        super.onDestroy()
    }
}
