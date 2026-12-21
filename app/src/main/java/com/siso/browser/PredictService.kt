package com.siso.browser

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Màn trong suốt chỉ để Android hỏi quyền chụp màn hình một lần rồi giao cho PredictService. */
class PredictActivity : Activity() {
    private val reqCap = 7101

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (PredictService.running) { PredictService.stop(this); finish(); return }
        if (PredictService.a11yReady()) {
            // Chụp bằng Trợ năng: không cần hộp thoại xin quyền ghi màn hình, bật thẳng không rời game
            try {
                ContextCompat.startForegroundService(this, Intent(this, PredictService::class.java).setAction(PredictService.ACTION_START_A11Y))
            } catch (e: Throwable) { Toast.makeText(this, "Không bật được dự đoán", Toast.LENGTH_LONG).show() }
            finish(); return
        }
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), reqCap)
        } catch (e: Throwable) {
            Toast.makeText(this, "Máy này không cho chụp màn hình liên tục", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCap) {
            if (resultCode == RESULT_OK && data != null) {
                ContextCompat.startForegroundService(this, Intent(this, PredictService::class.java)
                    .setAction(PredictService.ACTION_START).putExtra("code", resultCode).putExtra("data", data))
            } else Toast.makeText(this, "Đã hủy bật dự đoán", Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}

/** Một điểm đang được bám + vị trí dự đoán, toạ độ theo khung hình thu nhỏ. */
internal class PredItem(val x: Float, val y: Float, val px: Float, val py: Float, val moving: Boolean, val label: String)

/**
 * Dự đoán hướng di chuyển của địch CHỈ từ những gì đang hiện trên màn hình (không đọc bộ nhớ game, không can thiệp game):
 * chụp khung hình thu nhỏ → tìm các mảng có màu người dùng đã chọn → bám theo từng mảng qua các khung hình →
 * ước lượng vận tốc → vẽ mũi tên tới vị trí dự đoán + một dòng chữ nhỏ. Địch không hiện trên màn hình thì không có gì để đoán.
 */
class PredictService : Service() {
    companion object {
        const val ACTION_START = "com.siso.browser.PRED_START"
        const val ACTION_START_A11Y = "com.siso.browser.PRED_START_A11Y"
        const val ACTION_STOP = "com.siso.browser.PRED_STOP"
        const val CHAN = "siso_pred"
        const val NOTIF = 4110

        /** Các màu mũi tên cho người dùng tự chọn. pref "pred_arrow_idx" = -1 nghĩa là tự động (chọn màu tương phản nhất với màu địch). */
        val ARROW_COLORS = intArrayOf(0xFFFFE600.toInt(), 0xFF00E5FF.toInt(), 0xFFFF2DFF.toInt(), 0xFF7CFF3A.toInt(), 0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt())

        @Volatile var running = false
        @Volatile private var inst: PredictService? = null

        /** Chụp màn hình bằng dịch vụ Trợ năng (Android 11+, đã bật Siso Auto Click): không cần hộp thoại xin quyền, không rời game. */
        fun a11yReady(): Boolean = Build.VERSION.SDK_INT >= 30 && ClickerService.inst != null

        /** Gọi sau khi đổi "pred_arrow_idx" từ bảng cài đặt để overlay đang chạy đổi màu ngay, không cần tắt bật lại. */
        fun refreshArrow(c: Context) {
            val s = inst ?: return
            s.ui.post {
                s.overlay?.arrowColor = s.resolvedArrowColor(s.p.getInt("pred_col", 0))
                s.overlay?.postInvalidate()
            }
        }

        /** Coach vừa đổi màu địch tự động: bỏ các điểm đang bám theo màu cũ. */
        fun resetTracks() { inst?.clearReq = true }

        fun stop(c: Context) {
            if (!running) return
            try { c.startService(Intent(c, PredictService::class.java).setAction(ACTION_STOP)) } catch (e: Throwable) { }
        }

        /** Hiện lớp "chạm vào địch để lấy màu". Trả về false nếu dự đoán chưa bật. */
        fun calibrate(): Boolean {
            val s = inst ?: return false
            s.ui.post { s.startCalib() }
            return true
        }
    }

    internal val ui = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val p by lazy { GameAssist.sp(this) }

    private var projection: MediaProjection? = null
    private var projCb: MediaProjection.Callback? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var wh: Handler? = null

    private var overlay: PredictOverlay? = null
    private var calib: View? = null
    private var fw = 0
    private var fh = 0
    private var a11yMode = false
    private val capturingA11y = AtomicBoolean(false)

    // ---- bộ đệm xử lý (chỉ dùng trên luồng nền)
    private var frame = ByteArray(0)
    private var mask = ByteArray(0)
    private var stack = IntArray(0)
    private var lastProc = 0L
    @Volatile private var pickReq: FloatArray? = null
    @Volatile private var clearReq = false

    private class Trk(var x: Float, var y: Float, var seen: Long) {
        var vx = 0f; var vy = 0f; var hits = 1
    }
    private val tracks = ArrayList<Trk>()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            ACTION_START -> {
                startFg()
                val code = i.getIntExtra("code", 0)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra("data", Intent::class.java) else i.getParcelableExtra("data")
                if (data == null || !begin(code, data)) {
                    toast("Không bật được dự đoán")
                    stopForeground(true); stopSelf()
                }
            }
            ACTION_START_A11Y -> {
                startFg(false)
                if (!beginA11y()) {
                    toast("Không bật được dự đoán")
                    stopForeground(true); stopSelf()
                }
            }
            else -> finish()
        }
        return START_NOT_STICKY
    }

    private fun toast(s: String) { ui.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun startFg(projectionMode: Boolean = true) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Dự đoán hướng địch", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 4, Intent(this, PredictService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Đang dự đoán hướng địch")
            .setContentText("Chạm Tắt để dừng")
            .addAction(0, "Tắt", stop)
            .setOngoing(true).build()
        if (projectionMode) {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            else startForeground(NOTIF, n)
        } else {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(NOTIF, n)
        }
    }

    @Suppress("DEPRECATION")
    private fun realSize(): IntArray {
        val wmgr = getSystemService(WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wmgr.currentWindowMetrics.bounds
            intArrayOf(b.width(), b.height())
        } else {
            val pt = Point(); wmgr.defaultDisplay.getRealSize(pt); intArrayOf(pt.x, pt.y)
        }
    }

    /** Khung hình thu nhỏ: cạnh ngắn ~360 px là đủ để bám màu mà vẫn nhẹ máy. */
    private fun frameSize(): IntArray {
        val s = realSize()
        val f = 360f / minOf(s[0], s[1]).coerceAtLeast(1)
        return intArrayOf((s[0] * f).toInt().coerceAtLeast(64), (s[1] * f).toInt().coerceAtLeast(64))
    }

    private fun begin(code: Int, data: Intent): Boolean {
        return try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val fs = frameSize(); fw = fs[0]; fh = fs[1]
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(code, data)
            projection = mp
            val cb = object : MediaProjection.Callback() { override fun onStop() { ui.post { finish() } } }
            projCb = cb
            mp.registerCallback(cb, ui)
            val ht = HandlerThread("siso-predict"); ht.start()
            worker = ht; wh = Handler(ht.looper)
            val r = newReader()
            vd = mp.createVirtualDisplay("siso-pred", fw, fh, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            addOverlay()
            inst = this
            running = true
            if (!p.contains("pred_col")) ui.postDelayed({ startCalib() }, 700L)
            true
        } catch (e: Throwable) {
            finish(quiet = true)
            false
        }
    }

    private fun newReader(): ImageReader {
        val r = ImageReader.newInstance(fw, fh, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ rd -> onFrame(rd) }, wh)
        reader = r
        return r
    }

    /** Xoay màn hình: tạo lại khung hình đúng kích thước mới. */
    private fun rebuildCapture() {
        if (a11yMode) return   // chế độ Trợ năng tự lấy đúng kích thước ở mỗi lần chụp, không cần dựng lại VirtualDisplay
        val fs = frameSize()
        if (fs[0] == fw && fs[1] == fh) return
        fw = fs[0]; fh = fs[1]
        val old = reader
        wh?.post { tracks.clear() }
        val r = newReader()
        try { vd?.resize(fw, fh, resources.displayMetrics.densityDpi); vd?.surface = r.surface } catch (e: Throwable) { }
        try { old?.setOnImageAvailableListener(null, null); old?.close() } catch (e: Throwable) { }
    }

    private fun overlayLp(touch: Boolean): WindowManager.LayoutParams {
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touch) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val l = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type, f, PixelFormat.TRANSLUCENT)
        l.gravity = Gravity.TOP or Gravity.START
        l.x = 0; l.y = 0
        return l
    }

    private fun addOverlay() {
        val v = PredictOverlay(this) { ui.post { rebuildCapture() } }
        v.status = if (p.contains("pred_col")) "DỰ ĐOÁN" else "Chưa chọn màu địch"
        v.arrowColor = resolvedArrowColor(p.getInt("pred_col", 0))
        try { wm.addView(v, overlayLp(false)); overlay = v } catch (e: Exception) { }
    }

    /** Màu mũi tên chọn xa màu địch nhất để mũi tên không bị nhận nhầm là địch khi chính nó lọt vào khung hình. */
    private fun arrowColorFor(target: Int): Int {
        val cands = intArrayOf(0xFFFFE600.toInt(), 0xFF00E5FF.toInt(), 0xFFFF2DFF.toInt(), 0xFF7CFF3A.toInt())
        return cands.maxByOrNull { c ->
            val dr = Color.red(c) - Color.red(target); val dg = Color.green(c) - Color.green(target); val db = Color.blue(c) - Color.blue(target)
            dr * dr + dg * dg + db * db
        } ?: cands[0]
    }

    /** Màu mũi tên người dùng tự chọn trong cài đặt; "pred_arrow_idx" vắng hoặc -1 thì tự động chọn theo màu địch. */
    private fun resolvedArrowColor(target: Int): Int {
        val idx = p.getInt("pred_arrow_idx", -1)
        return if (idx in ARROW_COLORS.indices) ARROW_COLORS[idx] else arrowColorFor(target)
    }

    // ---------------------------------------------------------------- chụp bằng Trợ năng (không hộp thoại xin quyền, không rời game)

    private fun beginA11y(): Boolean {
        return try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val fs = frameSize(); fw = fs[0]; fh = fs[1]
            val ht = HandlerThread("siso-predict"); ht.start()
            worker = ht; wh = Handler(ht.looper)
            a11yMode = true
            addOverlay()
            inst = this
            running = true
            if (!p.contains("pred_col")) ui.postDelayed({ startCalib() }, 700L)
            wh?.postDelayed(a11yLoop, 400)
            true
        } catch (e: Throwable) {
            finish(quiet = true)
            false
        }
    }

    /** "Siso nhẹ nhất" (lite_fx) đang bật: hạ tần suất cập nhật để đỡ tốn CPU/RAM lúc chơi. */
    private fun liteMul() = if (GameAssist.sp(this).getBoolean("lite_fx", false)) 2L else 1L

    private val a11yLoop = object : Runnable {
        override fun run() {
            if (!running || !a11yMode) return
            try { a11yTick() } catch (e: Throwable) { capturingA11y.set(false) }
            wh?.postDelayed(this, 120 * liteMul())
        }
    }

    private fun a11yTick() {
        if (capturingA11y.get()) return
        val s = ClickerService.inst
        if (s == null || Build.VERSION.SDK_INT < 30) return
        val now = SystemClock.uptimeMillis()
        if (now - lastProc < 45L) return
        if (now < ShotGate.coachWant) return                         // Coach đang tới lượt gọi Gemini: nhường
        if (now - ShotGate.last < ShotGate.MIN_GAP) return           // chụp dày hơn ~333ms sẽ bị Android từ chối (lỗi 3)
        capturingA11y.set(true)
        ui.post { overlay?.visibility = View.INVISIBLE }   // ẩn mũi tên của chính mình để không bị nhận nhầm là địch
        wh?.postDelayed({
            try {
                ShotGate.last = SystemClock.uptimeMillis()
                s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, Executor { r -> wh?.post(r) },
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                            ui.post { overlay?.visibility = View.VISIBLE }
                            try {
                                val hb = r.hardwareBuffer
                                val full = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                                hb.close()
                                if (full != null) onA11yBitmap(full, now)
                            } catch (e: Throwable) {
                            } finally { capturingA11y.set(false) }
                        }
                        override fun onFailure(errorCode: Int) {
                            ui.post { overlay?.visibility = View.VISIBLE }
                            capturingA11y.set(false)
                        }
                    })
            } catch (e: Throwable) { capturingA11y.set(false) }
        }, 16)
    }

    /** Thu nhỏ ảnh chụp bằng Trợ năng về đúng khổ dùng chung với process()/doPick(), rồi xử lý như một khung hình bình thường. */
    private fun onA11yBitmap(full: Bitmap, now: Long) {
        val fs = frameSize()
        if (fs[0] != fw || fs[1] != fh) { fw = fs[0]; fh = fs[1]; tracks.clear() }
        val small = if (full.width == fw && full.height == fh) full else Bitmap.createScaledBitmap(full, fw, fh, true)
        val rs = fw * 4
        val need = rs * fh
        if (frame.size < need) frame = ByteArray(need)
        val buf = ByteBuffer.wrap(frame, 0, need)
        small.copyPixelsToBuffer(buf)
        lastProc = now
        pickReq?.let { pickReq = null; doPick(it[0], it[1], fw, fh, rs) }
        if (p.contains("pred_col")) process(fw, fh, rs, now) else overlay?.let { it.items = emptyList(); it.postInvalidate() }
    }

    // ---------------------------------------------------------------- chọn màu địch

    private fun startCalib() {
        if (!running && inst == null) return
        if (calib != null) return
        val v = object : View(this) {
            private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = dp(13).toFloat(); textAlign = Paint.Align.CENTER
                setShadowLayer(dp(3).toFloat(), 0f, 0f, Color.BLACK)
            }
            override fun onDraw(c: Canvas) {
                c.drawText("Chạm vào địch (nên chạm thanh máu hoặc viền màu rõ)", width / 2f, dp(34).toFloat(), tp)
                c.drawText("Chạm sát mép màn hình để hủy", width / 2f, dp(54).toFloat(), tp)
            }
            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.actionMasked == MotionEvent.ACTION_UP) {
                    val nx = e.rawX / width.coerceAtLeast(1); val ny = e.rawY / height.coerceAtLeast(1)
                    val edge = nx < 0.02f || nx > 0.98f || ny < 0.02f || ny > 0.98f
                    endCalib()
                    if (!edge) ui.postDelayed({ pickReq = floatArrayOf(nx, ny) }, 150L)   // đợi lớp này biến mất khỏi khung hình rồi mới lấy màu
                }
                return true
            }
        }
        try { wm.addView(v, overlayLp(true)); calib = v } catch (e: Exception) { }
    }

    private fun endCalib() {
        calib?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        calib = null
    }

    /** Lấy màu rõ nhất (đậm, sáng) quanh điểm chạm trong khung hình. Chạy trên luồng nền. */
    private fun doPick(nx: Float, ny: Float, w: Int, h: Int, rs: Int) {
        val cx = (nx * w).toInt().coerceIn(0, w - 1); val cy = (ny * h).toInt().coerceIn(0, h - 1)
        var best = -1f; var bx = cx; var by = cy
        for (y in (cy - 5).coerceAtLeast(0)..(cy + 5).coerceAtMost(h - 1)) for (x in (cx - 5).coerceAtLeast(0)..(cx + 5).coerceAtMost(w - 1)) {
            val o = y * rs + x * 4
            val r = frame[o].toInt() and 255; val g = frame[o + 1].toInt() and 255; val b = frame[o + 2].toInt() and 255
            val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
            val score = if (mx == 0) 0f else (mx - mn).toFloat() / mx * mx
            if (score > best) { best = score; bx = x; by = y }
        }
        var sr = 0; var sg = 0; var sb = 0; var n = 0
        for (y in (by - 1).coerceAtLeast(0)..(by + 1).coerceAtMost(h - 1)) for (x in (bx - 1).coerceAtLeast(0)..(bx + 1).coerceAtMost(w - 1)) {
            val o = y * rs + x * 4
            sr += frame[o].toInt() and 255; sg += frame[o + 1].toInt() and 255; sb += frame[o + 2].toInt() and 255; n++
        }
        val col = Color.rgb(sr / n, sg / n, sb / n)
        p.edit().putInt("pred_col", col).apply()
        tracks.clear()
        ui.post {
            overlay?.arrowColor = resolvedArrowColor(col)
            overlay?.status = "DỰ ĐOÁN"
            overlay?.postInvalidate()
            Toast.makeText(this, "Đã lấy màu địch. Địch phải đang hiện trên màn hình thì mới bám được", Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------------- xử lý khung hình (luồng nền)

    private fun onFrame(rd: ImageReader) {
        val img = try { rd.acquireLatestImage() } catch (e: Throwable) { null } ?: return
        try {
            val now = SystemClock.uptimeMillis()
            if (now - lastProc < 45L) return   // tối đa ~22 khung/giây cho nhẹ máy
            lastProc = now
            val pl = img.planes[0]
            val buf = pl.buffer
            val rs = pl.rowStride
            val w = img.width; val h = img.height
            val need = buf.remaining()
            if (frame.size < need) frame = ByteArray(need)
            buf.get(frame, 0, need)
            if (clearReq) { clearReq = false; tracks.clear() }
            pickReq?.let { pickReq = null; doPick(it[0], it[1], w, h, rs) }
            if (p.contains("pred_col")) process(w, h, rs, now) else overlay?.let { it.items = emptyList(); it.postInvalidate() }
        } catch (e: Throwable) {
        } finally {
            try { img.close() } catch (e: Throwable) { }
        }
    }

    private fun process(w: Int, h: Int, rs: Int, now: Long) {
        val col = p.getInt("pred_col", 0)
        val tol = p.getInt("pred_tol", 70)
        val horizon = p.getInt("pred_ms", 600) / 1000f
        val tr = Color.red(col); val tg = Color.green(col); val tb = Color.blue(col)
        val tol2 = tol * tol
        val n = w * h
        if (mask.size < n) { mask = ByteArray(n); stack = IntArray(n) }
        for (y in 0 until h) {
            var o = y * rs
            val row = y * w
            for (x in 0 until w) {
                val dr = (frame[o].toInt() and 255) - tr
                val dg = (frame[o + 1].toInt() and 255) - tg
                val db = (frame[o + 2].toInt() and 255) - tb
                mask[row + x] = if (dr * dr + dg * dg + db * db <= tol2) 1 else 0
                o += 4
            }
        }
        // gom các điểm cùng màu thành mảng (4 hướng); bỏ mảng quá nhỏ (nhiễu) hoặc quá lớn (nền cùng màu)
        val maxPx = n / 8
        val blobs = ArrayList<FloatArray>()   // x, y, kích thước
        for (i in 0 until n) {
            if (mask[i] != 1.toByte()) continue
            var sp = 0
            stack[sp++] = i; mask[i] = 2
            var cnt = 0; var sx = 0L; var sy = 0L
            while (sp > 0) {
                val c = stack[--sp]
                val cx = c % w; val cy = c / w
                cnt++; sx += cx; sy += cy
                if (cx > 0 && mask[c - 1] == 1.toByte()) { mask[c - 1] = 2; stack[sp++] = c - 1 }
                if (cx < w - 1 && mask[c + 1] == 1.toByte()) { mask[c + 1] = 2; stack[sp++] = c + 1 }
                if (cy > 0 && mask[c - w] == 1.toByte()) { mask[c - w] = 2; stack[sp++] = c - w }
                if (cy < h - 1 && mask[c + w] == 1.toByte()) { mask[c + w] = 2; stack[sp++] = c + w }
            }
            if (cnt in 5..maxPx) blobs.add(floatArrayOf(sx.toFloat() / cnt, sy.toFloat() / cnt, cnt.toFloat()))
        }
        blobs.sortByDescending { it[2] }

        // ghép mảng với các điểm đang bám (gần nhất, trong bán kính), cập nhật vị trí + vận tốc
        val short = minOf(w, h).toFloat()
        val radius = short * 0.22f
        val used = BooleanArray(tracks.size)
        for (b in blobs.take(6)) {
            var bi = -1; var bd = radius
            for (k in tracks.indices) {
                if (used[k]) continue
                val t = tracks[k]
                val dt = ((now - t.seen) / 1000f).coerceIn(0.02f, 0.5f)
                val d = hypot(b[0] - (t.x + t.vx * dt), b[1] - (t.y + t.vy * dt))
                if (d < bd) { bd = d; bi = k }
            }
            if (bi >= 0) {
                val t = tracks[bi]
                val dt = ((now - t.seen) / 1000f).coerceIn(0.02f, 0.5f)
                val px = t.x + t.vx * dt; val py = t.y + t.vy * dt
                val rx = b[0] - px; val ry = b[1] - py
                t.x = px + 0.65f * rx; t.y = py + 0.65f * ry
                t.vx += 0.3f * rx / dt; t.vy += 0.3f * ry / dt
                t.seen = now; t.hits++
                used[bi] = true
            } else if (tracks.size < 5) {
                tracks.add(Trk(b[0], b[1], now))
            }
        }
        tracks.removeAll { now - it.seen > 600L }

        // dự đoán: đi tiếp theo vận tốc hiện tại trong "horizon" giây
        val items = ArrayList<PredItem>()
        val mx = w / 2f; val my = h / 2f   // coi nhân vật mình ở giữa màn hình (đa số game nhìn theo nhân vật)
        for (t in tracks) {
            if (t.hits < 3 || now - t.seen > 300L) continue
            val sp = hypot(t.vx, t.vy)
            val moving = sp > short * 0.10f
            if (!moving) { items.add(PredItem(t.x, t.y, t.x, t.y, false, "")); continue }
            val px = (t.x + t.vx * horizon).coerceIn(0f, w - 1f)
            val py = (t.y + t.vy * horizon).coerceIn(0f, h - 1f)
            val d0 = hypot(t.x - mx, t.y - my); val d1 = hypot(px - mx, py - my)
            val rel = when { d1 < d0 * 0.92f -> "lại gần"; d1 > d0 * 1.08f -> "ra xa"; else -> "đi ngang" }
            items.add(PredItem(t.x, t.y, px, py, true, dirName(t.vx, t.vy) + " · " + rel))
        }
        val tNow = System.currentTimeMillis()
        PredShare.items = items.map { PredPt(it.x / w, it.y / h, (it.px - it.x) / w, (it.py - it.y) / h, it.moving, it.label, tNow) }
        overlay?.let { it.fw = w; it.fh = h; it.items = items; it.postInvalidate() }
    }

    private fun dirName(vx: Float, vy: Float): String {
        val a = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble()))   // y hướng xuống: 90° = xuống
        val names = arrayOf("phải", "phải-xuống", "xuống", "trái-xuống", "trái", "trái-lên", "lên", "phải-lên")
        return names[(((a + 360.0 + 22.5) % 360.0) / 45.0).toInt() % 8]
    }

    // ---------------------------------------------------------------- dọn dẹp

    private fun finish(quiet: Boolean = false) {
        PredShare.items = emptyList()
        val was = running
        running = false
        a11yMode = false
        inst = null
        endCalib()
        overlay?.let { try { wm.removeView(it) } catch (e: Exception) { } }
        overlay = null
        try { reader?.setOnImageAvailableListener(null, null) } catch (e: Throwable) { }
        try { vd?.release() } catch (e: Throwable) { }
        vd = null
        try { projCb?.let { projection?.unregisterCallback(it) } } catch (e: Throwable) { }
        try { projection?.stop() } catch (e: Throwable) { }
        projection = null
        try { reader?.close() } catch (e: Throwable) { }
        reader = null
        wh?.removeCallbacksAndMessages(null)
        try { worker?.quitSafely() } catch (e: Throwable) { }
        worker = null; wh = null
        if (was && !quiet) toast("Đã tắt dự đoán")
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        if (running) finish(quiet = true)
        super.onDestroy()
    }
}

/** Lớp vẽ mũi tên dự đoán + dòng chữ nhỏ lên trên game. Không nhận cảm ứng. */
internal class PredictOverlay(c: Context, private val onRotate: () -> Unit) : View(c) {
    @Volatile var items: List<PredItem> = emptyList()
    @Volatile var fw = 1
    @Volatile var fh = 1
    @Volatile var status = ""
    @Volatile var arrowColor = 0xFFFFE600.toInt()

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 3f * d }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 10f * d; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val txtBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt(); textSize = 10f * d; typeface = android.graphics.Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); onRotate() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); if (ow != 0 || oh != 0) onRotate() }

    private fun label(cv: Canvas, s: String, x: Float, y: Float, alignRight: Boolean) {
        val tw = txt.measureText(s)
        val px = if (alignRight) x - tw else x
        cv.drawText(s, px, y, txtBg)
        cv.drawText(s, px, y, txt)
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val sx = w / fw.coerceAtLeast(1); val sy = h / fh.coerceAtLeast(1)
        val col = arrowColor
        line.color = col; head.color = col; ring.color = col; ring.alpha = 170
        // dòng trạng thái rất nhỏ, canh giữa, gần mép dưới màn hình
        txt.alpha = 150; txtBg.alpha = 90
        val stw = txt.measureText(status)
        val stx = (w - stw) / 2f
        val sty = h - 36f * d
        cv.drawText(status, stx, sty, txtBg)
        cv.drawText(status, stx, sty, txt)
        txt.alpha = 255; txtBg.alpha = 255
        for (it in items) {
            val x = it.x * sx; val y = it.y * sy
            cv.drawCircle(x, y, 10f * d, ring)
            if (!it.moving) continue
            val tx = it.px * sx; val ty = it.py * sy
            val ang = atan2((ty - y).toDouble(), (tx - x).toDouble())
            val hl = 9f * d
            // thân mũi tên dừng ngay chân đầu mũi tên cho gọn
            cv.drawLine(x, y, (tx - cos(ang) * hl * 0.6).toFloat(), (ty - sin(ang) * hl * 0.6).toFloat(), line)
            path.reset()
            path.moveTo(tx, ty)
            path.lineTo((tx - hl * cos(ang - 0.45)).toFloat(), (ty - hl * sin(ang - 0.45)).toFloat())
            path.lineTo((tx - hl * cos(ang + 0.45)).toFloat(), (ty - hl * sin(ang + 0.45)).toFloat())
            path.close()
            cv.drawPath(path, head)
            if (it.label.isNotEmpty()) {
                val right = tx > w * 0.7f
                label(cv, it.label, if (right) tx - 8f * d else tx + 8f * d, (ty - 4f * d).coerceIn(14f * d, h - 4f * d), right)
            }
        }
    }
}
