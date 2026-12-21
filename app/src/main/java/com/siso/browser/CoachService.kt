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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Màn trong suốt: kiểm tra khóa + quyền lớp phủ, xin quyền chụp màn hình rồi giao cho CoachService. Mở lần nữa khi đang chạy thì tắt. */
class CoachActivity : Activity() {
    private val reqCap = 7201

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (CoachService.running) { CoachService.stop(this); finish(); return }
        if (!Coach.hasKey(this)) {
            Toast.makeText(this, "Chưa có khóa Gemini. Dán khóa ở Hỗ trợ game → Huấn luyện viên AI", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, GameActivity::class.java)); finish(); return
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Cho phép hiển thị trên ứng dụng khác rồi bật lại", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Throwable) { }
            finish(); return
        }
        if (CoachService.a11yReady()) {
            // Chụp bằng Trợ năng: không cần hộp thoại xin quyền ghi màn hình, bật thẳng không rời game
            try {
                ContextCompat.startForegroundService(this, Intent(this, CoachService::class.java).setAction(CoachService.ACTION_START_A11Y))
            } catch (e: Throwable) { Toast.makeText(this, "Không bật được huấn luyện viên", Toast.LENGTH_LONG).show() }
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
                ContextCompat.startForegroundService(this, Intent(this, CoachService::class.java)
                    .setAction(CoachService.ACTION_START).putExtra("code", resultCode).putExtra("data", data))
            } else Toast.makeText(this, "Đã hủy bật huấn luyện viên", Toast.LENGTH_SHORT).show()
            GameService.refreshPanel()
            finish()
        }
    }
}

class CoachService : Service() {
    companion object {
        const val ACTION_START = "com.siso.browser.COACH_START"
        const val ACTION_STOP = "com.siso.browser.COACH_STOP"
        const val ACTION_START_A11Y = "com.siso.browser.COACH_START_A11Y"
        const val CHAN = "siso_coach"
        const val NOTIF = 4120

        @Volatile var running = false

        /** Chụp màn hình bằng dịch vụ Trợ năng (Android 11+, đã bật Siso Auto Click): không cần hộp thoại xin quyền. */
        fun a11yReady(): Boolean = Build.VERSION.SDK_INT >= 30 && ClickerService.inst != null

        fun stop(c: Context) {
            if (!running) return
            try { c.startService(Intent(c, CoachService::class.java).setAction(ACTION_STOP)) } catch (e: Throwable) { }
        }
    }

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private val p by lazy { GameAssist.sp(this) }

    private var projection: MediaProjection? = null
    private var projCb: MediaProjection.Callback? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var wh: Handler? = null
    private var net: ExecutorService? = null
    private var overlay: CoachOverlay? = null
    private var a11yMode = false
    private val capturingA11y = AtomicBoolean(false)
    private var fw = 0
    private var fh = 0

    // ---- trạng thái vòng lặp: chỉ số 0 = MOVE (hướng đi địch), 1 = SKILL
    private val busy = arrayOf(AtomicBoolean(false), AtomicBoolean(false))
    private val lastReq = LongArray(2)
    private val tick = LongArray(2) { 3000L }
    @Volatile private var baseTick = 3000L
    private var lastCall = 0L
    private val reqCount = IntArray(2)
    private var prevLuma: IntArray? = null
    private var lastMotion = 0L
    private var lastShot = 0L   // chặn chụp quá dày (Android giới hạn ~1 lần/333ms → lỗi 3)
    private var lastLandscape: Boolean? = null
    private val meTracker = CoachTracker()
    private val enTracker = CoachTracker()

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        when (i?.action) {
            ACTION_START -> {
                startFg()
                val code = i.getIntExtra("code", 0)
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra("data", Intent::class.java) else i.getParcelableExtra("data")
                if (data == null || !begin(code, data)) {
                    toast("Không bật được huấn luyện viên")
                    stopForeground(true); stopSelf()
                }
            }
            ACTION_START_A11Y -> {
                startFg(false)
                if (!Coach.hasKey(this)) {
                    toast("Chưa có khóa Gemini. Dán khóa ở Hỗ trợ (dự đoán) trong Cài đặt game")
                    shutdown(quiet = true)
                } else if (!beginA11y()) {
                    toast("Không bật được huấn luyện viên")
                }
            }
            else -> shutdown()
        }
        return START_NOT_STICKY
    }

    private fun toast(s: String) { ui.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }

    private fun startFg(projectionMode: Boolean = true) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Huấn luyện viên AI", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 5, Intent(this, CoachService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Huấn luyện viên AI đang chạy")
            .setContentText("Ảnh màn hình được gửi tới Gemini. Chạm Tắt để dừng")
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

    /** Cạnh ngắn ~720 px: đủ rõ để Gemini đọc được tên trên đầu nhân vật mà ảnh vẫn nhẹ. */
    private fun frameSize(): IntArray {
        val s = realSize()
        val f = 720f / minOf(s[0], s[1]).coerceAtLeast(1)
        return intArrayOf((s[0] * f).toInt().coerceAtLeast(64), (s[1] * f).toInt().coerceAtLeast(64))
    }

    private fun begin(code: Int, data: Intent): Boolean {
        return try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            baseTick = p.getInt("coach_tick", 3000).toLong().coerceIn(1500L, 15000L)
            tick[0] = baseTick; tick[1] = skillBase()
            val fs = frameSize(); fw = fs[0]; fh = fs[1]
            val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val mp = mpm.getMediaProjection(code, data)
            projection = mp
            val cb = object : MediaProjection.Callback() { override fun onStop() { ui.post { shutdown() } } }
            projCb = cb
            mp.registerCallback(cb, ui)   // Android 14+: phải đăng ký trước khi tạo VirtualDisplay
            val ht = HandlerThread("siso-coach"); ht.start()
            worker = ht; wh = Handler(ht.looper)
            net = Executors.newFixedThreadPool(2)
            val r = newReader()
            vd = mp.createVirtualDisplay("siso-coach", fw, fh, resources.displayMetrics.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
            CoachState.clear(); CoachMotion.reset()
            CoachState.statusMove = "AI · chờ khung hình"
            addOverlay()
            running = true
            true
        } catch (e: Throwable) {
            shutdown(quiet = true)
            false
        }
    }

    private fun newReader(): ImageReader {
        val r = ImageReader.newInstance(fw, fh, PixelFormat.RGBA_8888, 2)
        r.setOnImageAvailableListener({ rd -> onFrame(rd) }, wh)
        reader = r
        return r
    }

    private fun rebuildCapture() {
        if (a11yMode) return
        val fs = frameSize()
        if (fs[0] == fw && fs[1] == fh) return
        fw = fs[0]; fh = fs[1]
        val old = reader
        wh?.post { prevLuma = null; meTracker.clear(); enTracker.clear(); CoachMotion.reset() }
        val r = newReader()
        try { vd?.resize(fw, fh, resources.displayMetrics.densityDpi); vd?.surface = r.surface } catch (e: Throwable) { }
        try { old?.setOnImageAvailableListener(null, null); old?.close() } catch (e: Throwable) { }
    }

    private fun addOverlay(secure: Boolean = true) {
        val v = CoachOverlay(this) { ui.post { rebuildCapture() } }
        syncOverlayPrefs(v)
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        // FLAG_SECURE: lớp phủ bị loại khỏi ảnh chụp, nên Gemini không nhìn thấy mũi tên của chính mình rồi nhận nhầm
        val f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (secure) WindowManager.LayoutParams.FLAG_SECURE else 0)
        val l = WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type, f, PixelFormat.TRANSLUCENT)
        l.gravity = Gravity.TOP or Gravity.START
        try { wm.addView(v, l); overlay = v } catch (e: Exception) { }
    }

    private fun syncOverlayPrefs(v: CoachOverlay) {
        v.ahead = p.getInt("coach_ahead", 3000).toLong()
        v.showEnemy = p.getBoolean("coach_enemy", true)
        v.showSkill = p.getBoolean("coach_skill", true)
        v.showEta = p.getBoolean("coach_eta", true)
        v.alertGeneral = p.getBoolean("coach_alert", true)
        v.alertOnly = p.getBoolean("coach_alert_only", false)
        v.textY = p.getInt("coach_text_y", 30)
    }

    // ---------------------------------------------------------------- khung hình (luồng nền)

    /** Hai khóa trùng nhau thì skill chạy thưa gấp đôi để không tốn lượt của cùng một khóa. */
    private fun skillBase(): Long = if (Coach.sameKey(this)) baseTick * 2 else baseTick

    private fun onFrame(rd: ImageReader) {
        val img = try { rd.acquireLatestImage() } catch (e: Throwable) { null } ?: return
        try {
            val now = SystemClock.uptimeMillis()
            val wantMove = p.getBoolean("coach_enemy", true) || p.getBoolean("coach_eta", true) ||
                p.getBoolean("coach_alert", true) || p.getBoolean("coach_alert_only", false)
            val wantSkill = p.getBoolean("coach_skill", true)
            val dueMove = wantMove && !busy[0].get() && now - lastReq[0] >= tick[0]
            val dueSkill = wantSkill && !busy[1].get() && now - lastReq[1] >= tick[1]
            val needMotion = wantMove && now - lastMotion >= 200L
            if (!dueMove && !dueSkill && !needMotion) return

            val pl = img.planes[0]
            val w = img.width; val h = img.height
            val rowPx = pl.rowStride / 4
            val full = Bitmap.createBitmap(rowPx, h, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            val bmp = if (rowPx != w) Bitmap.createBitmap(full, 0, 0, w, h) else full
            if (needMotion) { lastMotion = now; motionStep(bmp) }
            if (dueMove || dueSkill) handleBitmap(bmp, now, dueMove, dueSkill)
        } catch (e: Throwable) {
        } finally {
            try { img.close() } catch (e: Throwable) { }
        }
    }

    /** Cập nhật ước lượng chuyển động nền từ một khung hình (chạy trên luồng nền). */
    private fun motionStep(bmp: Bitmap) {
        val land = bmp.width >= bmp.height
        if (lastLandscape != null && lastLandscape != land) {   // xoay màn hình: bỏ hết dữ liệu cũ
            meTracker.clear(); enTracker.clear(); CoachMotion.reset(); prevLuma = null
        }
        lastLandscape = land
        var g = bmp
        while (g.width / 2 >= 64 && g.height / 2 >= 36) g = Bitmap.createScaledBitmap(g, g.width / 2, g.height / 2, true)
        g = Bitmap.createScaledBitmap(g, 64, 36, true)
        val px = IntArray(64 * 36); g.getPixels(px, 0, 64, 0, 0, 64, 36)
        CoachMotion.feed(IntArray(px.size) { val c = px[it]; (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10 })
    }

    /** Dùng chung cho cả hai cách chụp: bỏ qua khi màn hình đứng yên, nén JPEG rồi gửi Gemini theo từng luồng đang tới hạn. */
    private fun handleBitmap(bmp: Bitmap, now: Long, dueMove: Boolean, dueSkill: Boolean) {
        // màn hình gần như đứng yên (menu, tạm dừng) thì không gọi Gemini, đỡ tốn lượt của khóa miễn phí
        val small = Bitmap.createScaledBitmap(bmp, 24, 14, false)
        val px = IntArray(24 * 14); small.getPixels(px, 0, 24, 0, 0, 24, 14)
        val luma = IntArray(px.size) { val c = px[it]; (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10 }
        val prev = prevLuma
        prevLuma = luma
        if (prev != null && now - lastCall < 20000L) {
            var d = 0; for (i in luma.indices) d += abs(luma[i] - prev[i])
            if (d / luma.size < 2) {
                CoachState.statusMove = "AI · màn hình đứng yên"; CoachState.statusSkill = ""
                if (dueMove) lastReq[0] = now
                if (dueSkill) lastReq[1] = now
                return
            }
        }
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 75, bos)
        val jpeg = bos.toByteArray()
        val tCapture = System.currentTimeMillis()    // mốc để bù độ trễ
        val cx = CoachMotion.camX; val cy = CoachMotion.camY; val cb = CoachMotion.bad   // vị trí nền lúc chụp
        val ar = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
        lastCall = now
        if (dueMove) { busy[0].set(true); lastReq[0] = now; net?.execute { call(Coach.MOVE, jpeg, tCapture, cx, cy, cb, ar, bmp) } }
        if (dueSkill) { busy[1].set(true); lastReq[1] = now; net?.execute { call(Coach.SKILL, jpeg, tCapture, cx, cy, cb, ar) } }
    }

    // ---------------------------------------------------------------- chụp bằng Trợ năng (không hộp thoại xin quyền)

    private fun beginA11y(): Boolean {
        return try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            baseTick = p.getInt("coach_tick", 3000).toLong().coerceIn(1500L, 15000L)
            tick[0] = baseTick; tick[1] = skillBase()
            val ht = HandlerThread("siso-coach"); ht.start()
            worker = ht; wh = Handler(ht.looper)
            net = Executors.newFixedThreadPool(2)
            CoachState.clear(); CoachMotion.reset()
            CoachState.statusMove = "AI · chờ khung hình"
            a11yMode = true
            addOverlay(secure = false)   // chụp bằng Trợ năng không chấp nhận cửa sổ FLAG_SECURE nên lớp phủ được ẩn tạm lúc chụp
            running = true
            wh?.postDelayed(a11yLoop, 600)
            true
        } catch (e: Throwable) {
            shutdown(quiet = true)
            false
        }
    }

    /** "Siso nhẹ nhất" (lite_fx) đang bật: hạ tần suất cập nhật để đỡ tốn CPU/RAM lúc chơi. */
    private fun liteMul() = if (GameAssist.sp(this).getBoolean("lite_fx", false)) 2L else 1L

    private val a11yLoop = object : Runnable {
        override fun run() {
            if (!running || !a11yMode) return
            try { a11yTick() } catch (e: Throwable) { capturingA11y.set(false) }
            wh?.postDelayed(this, 300 * liteMul())
        }
    }

    private fun a11yTick() {
        if (capturingA11y.get()) return
        val s = ClickerService.inst
        if (s == null || Build.VERSION.SDK_INT < 30) { CoachState.statusMove = "AI · cần bật Trợ năng Siso Auto Click"; return }
        val now = SystemClock.uptimeMillis()
        if (now - lastShot < 700L) return
        val wantMove = p.getBoolean("coach_enemy", true) || p.getBoolean("coach_eta", true) ||
            p.getBoolean("coach_alert", true) || p.getBoolean("coach_alert_only", false)
        val wantSkill = p.getBoolean("coach_skill", true)
        val dueMove = wantMove && !busy[0].get() && now - lastReq[0] >= tick[0]
        val dueSkill = wantSkill && !busy[1].get() && now - lastReq[1] >= tick[1]
        val needMotion = wantMove && now - lastMotion >= 500L
        if (!dueMove && !dueSkill && !needMotion) return
        val due = dueMove || dueSkill
        if (due) ShotGate.coachWant = now + 800L                  // báo Dự đoán nhường lượt chụp
        if (now - ShotGate.last < ShotGate.MIN_GAP) return        // vừa có dịch vụ khác chụp: đợi vòng sau
        capturingA11y.set(true)
        if (due) ui.post { overlay?.visibility = View.INVISIBLE }   // ẩn mũi tên để Gemini không đọc nhầm nhãn của chính mình
        wh?.postDelayed({
            try {
                lastShot = SystemClock.uptimeMillis(); ShotGate.last = lastShot
                s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, Executor { r -> wh?.post(r) },
                    object : AccessibilityService.TakeScreenshotCallback {
                        override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                            ui.post { overlay?.visibility = View.VISIBLE }
                            try {
                                val hb = r.hardwareBuffer
                                val hw = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                                val full = hw?.copy(Bitmap.Config.ARGB_8888, false)
                                hb.close()
                                if (full != null) {
                                    val f = 720f / minOf(full.width, full.height).coerceAtLeast(1)
                                    val small = Bitmap.createScaledBitmap(full, (full.width * f).toInt().coerceAtLeast(64), (full.height * f).toInt().coerceAtLeast(64), true)
                                    if (needMotion || due) { lastMotion = SystemClock.uptimeMillis(); motionStep(small) }
                                    if (due) handleBitmap(small, SystemClock.uptimeMillis(), dueMove, dueSkill)
                                }
                            } catch (e: Throwable) {
                            } finally { capturingA11y.set(false) }
                        }
                        override fun onFailure(errorCode: Int) {
                            ui.post { overlay?.visibility = View.VISIBLE }
                            if (errorCode != 3) CoachState.statusMove = "AI · chụp lỗi ($errorCode)"   // 3 = chụp quá dày: im lặng thử lại
                            capturingA11y.set(false)
                        }
                    })
            } catch (e: Throwable) {
                ui.post { overlay?.visibility = View.VISIBLE }
                capturingA11y.set(false)
            }
        }, if (due) 120L else 0L)
    }

    private fun setStatus(kind: Int, s: String) { if (kind == Coach.MOVE) CoachState.statusMove = s else CoachState.statusSkill = s }

    private fun call(kind: Int, jpeg: ByteArray, tCapture: Long, cx: Float, cy: Float, cb: Int, ar: Float, bmp: Bitmap? = null) {
        val tag = if (kind == Coach.MOVE) "Đi" else "Skill"
        try {
            setStatus(kind, "$tag · đang phân tích…")
            val j = JSONObject(GeminiApi.analyze(this, jpeg, kind))
            reqCount[kind]++
            if (kind == Coach.MOVE) { applyMove(j, tCapture, cx, cy, cb, ar); try { autoColor(j, bmp) } catch (e: Throwable) { } } else applySkills(j, tCapture, ar)
            tick[kind] = if (kind == Coach.MOVE) baseTick else skillBase()
            val lag = (System.currentTimeMillis() - tCapture) / 1000.0
            setStatus(kind, "$tag · trễ %.1fs · %d lượt".format(lag, reqCount[kind]))
        } catch (e: GeminiHttpException) {
            setStatus(kind, when (e.code) {
                429 -> "$tag · hết lượt, chờ…"
                400, 401, 403 -> {
                    // chỉ 401/403 mới là khóa sai; 400 thường là yêu cầu sai. Hiện mã + lý do + lời nhắn của Google.
                    val body = e.message ?: ""
                    val why = Regex("\"(?:reason|status)\":\\s*\"([A-Z_]+)\"").findAll(body)
                        .map { it.groupValues[1] }.distinct().take(2).joinToString("/")
                    val msg = Regex("\"message\":\\s*\"([^\"]{1,70})").find(body)?.groupValues?.get(1) ?: ""
                    val head = if (e.code == 400) "yêu cầu bị từ chối" else "khóa bị từ chối"
                    "$tag · $head (${e.code}${if (why.isNotEmpty()) " $why" else ""})${if (msg.isNotEmpty()) " · $msg" else ""}"
                }
                404 -> "$tag · model Gemini không còn (404)"
                500, 503, 504 -> "$tag · Gemini đang quá tải (${e.code}), thử lại…"
                else -> "$tag · lỗi ${e.code}"
            })
            tick[kind] = if (e.code == 429) (tick[kind] * 2).coerceAtMost(30000L) else (tick[kind] + 2000L).coerceAtMost(15000L)
        } catch (e: Throwable) {
            setStatus(kind, "$tag · lỗi mạng")
        } finally {
            busy[kind].set(false)
            ui.post { overlay?.let { syncOverlayPrefs(it) } }
        }
    }

    private fun pt(o: JSONObject?): CoachPt? {
        if (o == null) return null
        val x = o.optDouble("x", Double.NaN); val y = o.optDouble("y", Double.NaN)
        if (x.isNaN() || y.isNaN()) return null
        return CoachPt(x.toFloat().coerceIn(0f, 1f), y.toFloat().coerceIn(0f, 1f), o.optString("name", "").trim().take(24))
    }

    private fun applyMove(j: JSONObject, tCapture: Long, cx: Float, cy: Float, cb: Int, ar: Float) {
        val meP = pt(j.optJSONObject("me"))
        val en = j.optJSONArray("enemies")
        val enP = (0 until (en?.length() ?: 0)).mapNotNull { pt(en!!.optJSONObject(it)) }
        CoachState.setMove(
            meTracker.update(listOfNotNull(meP), tCapture, cx, cy, cb, ar).firstOrNull(),
            enTracker.update(enP, tCapture, cx, cy, cb, ar),
            pt(j.optJSONObject("marker")), cx, cy)
    }

    // ---------------------------------------------------------------- Gemini tìm địch → tự lấy màu cho Dự đoán

    private var autoCand = 0
    private var autoCandHits = 0

    /**
     * Gemini chỉ ra thanh máu của địch; ta lấy màu THẬT từ chính ảnh vừa gửi (không tin mã màu do Gemini đoán) rồi ghi vào "pred_col".
     * Dự đoán hướng đi chạy nhanh trên máy (~20 khung/giây) bằng màu đó, nên không cần người chơi chạm lấy màu nữa.
     */
    private fun autoColor(j: JSONObject, bmp: Bitmap?) {
        if (bmp == null || !PredictService.running || !p.getBoolean("coach_autocolor", true)) return
        val en = j.optJSONArray("enemies") ?: return
        for (i in 0 until en.length()) {
            val b = pt(en.optJSONObject(i)?.optJSONObject("bar")) ?: continue
            val col = sampleBarColor(bmp, b.x, b.y) ?: continue
            applyAutoColor(col)
            return
        }
    }

    /** Màu nổi nhất (đậm, sáng) quanh vị trí thanh máu: gom theo ô màu rồi lấy ô đông nhất, vì thanh máu là mảng màu phẳng. */
    private fun sampleBarColor(bmp: Bitmap, nx: Float, ny: Float): Int? {
        val w = bmp.width; val h = bmp.height
        val r = (minOf(w, h) * 0.03f).toInt().coerceIn(4, 40)
        val cx = (nx * w).toInt().coerceIn(0, w - 1); val cy = (ny * h).toInt().coerceIn(0, h - 1)
        val x0 = (cx - r).coerceAtLeast(0); val x1 = (cx + r).coerceAtMost(w - 1)
        val y0 = (cy - r).coerceAtLeast(0); val y1 = (cy + r).coerceAtMost(h - 1)
        val ww = x1 - x0 + 1; val hh = y1 - y0 + 1
        if (ww < 2 || hh < 2) return null
        val px = IntArray(ww * hh)
        bmp.getPixels(px, 0, ww, x0, y0, ww, hh)
        val cnt = IntArray(512); val sr = IntArray(512); val sg = IntArray(512); val sb = IntArray(512)
        for (c in px) {
            val rr = Color.red(c); val gg = Color.green(c); val bb = Color.blue(c)
            val mx = maxOf(rr, gg, bb); val mn = minOf(rr, gg, bb)
            if (mx - mn < 70 || mx < 110) continue          // bỏ xám / tối / nền nhạt
            val k = ((rr shr 5) shl 6) or ((gg shr 5) shl 3) or (bb shr 5)
            cnt[k]++; sr[k] += rr; sg[k] += gg; sb[k] += bb
        }
        var best = -1; var bc = 0
        for (k in cnt.indices) if (cnt[k] > bc) { bc = cnt[k]; best = k }
        if (best < 0 || bc < 6) return null
        return Color.rgb(sr[best] / bc, sg[best] / bc, sb[best] / bc)
    }

    private fun colDist(a: Int, b: Int): Int {
        val dr = Color.red(a) - Color.red(b); val dg = Color.green(a) - Color.green(b); val db = Color.blue(a) - Color.blue(b)
        return Math.sqrt((dr * dr + dg * dg + db * db).toDouble()).toInt()
    }

    /** Lần đầu: nhận ngay. Sau đó chỉ đổi màu khi hai lần liên tiếp cùng ra màu mới, để một lần Gemini nhận nhầm đồng đội không làm nhảy màu. */
    private fun applyAutoColor(col: Int) {
        if (!p.contains("pred_col")) { setAutoColor(col); return }
        val cur = p.getInt("pred_col", 0)
        if (colDist(cur, col) <= 45) { autoCandHits = 0; return }
        if (autoCandHits > 0 && colDist(autoCand, col) <= 45) autoCandHits++ else { autoCand = col; autoCandHits = 1 }
        if (autoCandHits >= 2) { setAutoColor(autoCand); autoCandHits = 0 }
    }

    private fun setAutoColor(col: Int) {
        p.edit().putInt("pred_col", col).apply()
        PredictService.refreshArrow(this)
        PredictService.resetTracks()
    }

    private fun applySkills(j: JSONObject, tCapture: Long, ar: Float) {
        val sk = j.optJSONArray("skills")
        // người tung có thể là địch (đang bám) hoặc chính bạn: dùng để tinh chỉnh hướng bay bằng hình học
        val snap0 = CoachState.snap
        val enemyPts = snap0.enemies.map { it.at(tCapture, 0) }
        val mePts = listOfNotNull(snap0.me?.at(tCapture, 0))
        val skills = (0 until (sk?.length() ?: 0)).mapNotNull {
            val o = sk!!.optJSONObject(it) ?: return@mapNotNull null
            val p0 = pt(o) ?: return@mapNotNull null
            var dx = o.optDouble("dx", 0.0).toFloat(); var dy = o.optDouble("dy", 0.0).toFloat()
            val n = hypot(dx, dy)
            if (n < 0.05f) return@mapNotNull null
            dx /= n; dy /= n
            val enemy = o.optString("owner") == "enemy"
            val (rx, ry) = try { SkillMath.refine(p0.x, p0.y, dx, dy, if (enemy) enemyPts else mePts, p0.name, ar) } catch (e: Throwable) { Pair(dx, dy) }
            CoachSkill(p0.x, p0.y, rx, ry, enemy, p0.name)
        }
        CoachState.setSkills(skills, System.currentTimeMillis())   // cửa sổ hiển thị tính từ lúc nhận kết quả (Gemini trễ 1–3s)
    }

    // ---------------------------------------------------------------- dọn dẹp

    private fun shutdown(quiet: Boolean = false) {
        val was = running
        running = false
        a11yMode = false
        wh?.removeCallbacksAndMessages(null)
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
        try { net?.shutdownNow() } catch (e: Throwable) { }
        net = null
        try { worker?.quitSafely() } catch (e: Throwable) { }
        worker = null; wh = null
        CoachState.clear()
        if (was && !quiet) toast("Đã tắt huấn luyện viên AI")
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        if (running) shutdown(quiet = true)
        super.onDestroy()
    }
}

/** Lớp vẽ mũi tên + chữ nhắc nhỏ lên trên game. Không nhận cảm ứng. Vẽ ~25 khung/giây để mũi tên trượt mượt giữa hai lần gọi Gemini. */
internal class CoachOverlay(c: Context, private val onRotate: () -> Unit) : View(c) {
    @Volatile var ahead = 3000L
    @Volatile var showEnemy = true
    @Volatile var showSkill = true
    @Volatile var showEta = true
    @Volatile var alertGeneral = true
    @Volatile var alertOnly = false
    @Volatile var textY = 30   // vị trí khối chữ dự đoán: % chiều cao màn hình, tính từ trên xuống

    private val d = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 3f * d }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 10f * d; typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private val txtBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF000000.toInt(); textSize = 10f * d; typeface = android.graphics.Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val thin = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = 1.5f * d }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0xFFFF5050.toInt() }

    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); onRotate() }
    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); if (ow != 0 || oh != 0) onRotate() }

    private fun label(cv: Canvas, s: String, x: Float, y: Float, color: Int, alpha: Int, alignRight: Boolean) {
        val tw = Ic.measure(s, txt)
        val px = if (alignRight) x - tw else x
        txt.color = color; txt.alpha = alpha; txtBg.alpha = alpha
        Ic.draw(cv, s, px, y, txtBg)
        Ic.draw(cv, s, px, y, txt)
    }

    private fun labelCenter(cv: Canvas, s: String, x: Float, y: Float, color: Int, alpha: Int) {
        val tw = Ic.measure(s, txt)
        label(cv, s, (x - tw / 2f).coerceIn(2f * d, (width - tw - 2f * d).coerceAtLeast(2f * d)), y.coerceAtLeast(14f * d), color, alpha, false)
    }

    private fun arrow(cv: Canvas, x: Float, y: Float, tx: Float, ty: Float, color: Int, alpha: Int) {
        line.color = color; line.alpha = alpha; head.color = color; head.alpha = alpha
        val ang = atan2((ty - y).toDouble(), (tx - x).toDouble())
        val hl = 9f * d
        cv.drawLine(x, y, (tx - cos(ang) * hl * 0.6).toFloat(), (ty - sin(ang) * hl * 0.6).toFloat(), line)
        path.reset()
        path.moveTo(tx, ty)
        path.lineTo((tx - hl * cos(ang - 0.45)).toFloat(), (ty - hl * sin(ang - 0.45)).toFloat())
        path.lineTo((tx - hl * cos(ang + 0.45)).toFloat(), (ty - hl * sin(ang + 0.45)).toFloat())
        path.close()
        cv.drawPath(path, head)
    }

    /** 4 hướng lên/xuống/trái/phải (y hướng xuống): chọn trục có thành phần lớn hơn. */
    private fun dirName4(vx: Float, vy: Float): String =
        if (Math.abs(vx) >= Math.abs(vy)) (if (vx >= 0f) "phải" else "trái") else (if (vy >= 0f) "xuống" else "lên")

    private fun dirArrow4(vx: Float, vy: Float): String =
        if (Math.abs(vx) >= Math.abs(vy)) (if (vx >= 0f) "→" else "←") else (if (vy >= 0f) "↓" else "↑")

    private fun dirArrow(vx: Float, vy: Float): String {
        val a = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble()))
        val g = arrayOf("→", "↘", "↓", "↙", "←", "↖", "↑", "↗")
        return g[(((a + 360.0 + 22.5) % 360.0) / 45.0).toInt() % 8]
    }

    private fun dirName(vx: Float, vy: Float): String {
        val a = Math.toDegrees(atan2(vy.toDouble(), vx.toDouble()))   // y hướng xuống: 90° = xuống
        val names = arrayOf("phải", "phải-xuống", "xuống", "trái-xuống", "trái", "trái-lên", "lên", "phải-lên")
        return names[(((a + 360.0 + 22.5) % 360.0) / 45.0).toInt() % 8]
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val now = System.currentTimeMillis()
        val s = CoachState.snap
        val ah = ahead
        val stale = 9000L   // dữ liệu cũ quá thì thôi không vẽ
        val lines = ArrayList<Pair<String, Int>>()   // chữ dự đoán gom về giữa màn hình cho dễ đọc

        labelCenter(cv, CoachState.status, w / 2f, h - 36f * d, Color.WHITE, 150)

        val me = s.me?.takeIf { now - it.t < stale }
        val m0 = me?.at(now, 0); val m1 = me?.at(now, ah)
        // chỉ tin vận tốc của mình khi chắc chắn đang di chuyển (đã trừ chuyển động camera)
        val meSpeed = if (me != null && me.state == CoachTrack.MOVING) hypot(me.vx * w, me.vy * h) / w else 0f

        if (me != null && m0 != null && m1 != null) {
            val mk = s.marker
            if (showEta && mk != null && meSpeed > 0.03f) {
                // điểm đánh dấu gắn với nền nên trượt theo nền từ lúc chụp tới giờ
                val mx = mk.x + CoachMotion.camX - s.capCamX; val my = mk.y + CoachMotion.camY - s.capCamY
                val eta = hypot((mx - m0.x) * w, (my - m0.y) * h) / (meSpeed * w)
                if (eta < 60f) lines.add(Pair("Tới nơi ~%.1fs".format(eta), 0xFFFFEB78.toInt()))
            }
        }

        // Chỉ vẽ mũi tên khi CHẮC CHẮN địch tự di chuyển (đã trừ chuyển động của camera/người chơi).
        // Chưa chắc hoặc đứng yên thì không vẽ gì lên địch, chỉ ghi một dòng ở khối chữ giữa màn hình.
        var unsure = false
        val ccx = w / 2f; val ccy = h / 2f   // tâm màn hình = chỗ nhân vật của bạn
        val ps = PredShare.items.filter { now - it.t < 700L }   // kết quả Dự đoán (đo ~20 khung/giây) nếu đang chạy
        if (showEnemy || alertOnly) for (e in s.enemies) {
            if (now - e.t > stale) continue
            if (alertOnly || !showEnemy) { unsure = true; continue }
            val who = if (e.name.isNotEmpty()) e.name else "Địch"
            val e0 = e.at(now, 0)
            val ex = e0.x * w; val ey = e0.y * h

            // hướng đi: ưu tiên Dự đoán (nhanh, chính xác hơn); không có thì dùng bám của Coach
            val pm = ps.minByOrNull { hypot(it.x - e0.x, it.y - e0.y) }?.takeIf { hypot(it.x - e0.x, it.y - e0.y) < 0.15f }
            val dirTxt: String
            val dirCol: Int
            if (pm != null && pm.moving) {
                dirTxt = dirArrow(pm.dx * w, pm.dy * h) + " " + pm.label; dirCol = 0xFFFF9696.toInt()
            } else if (pm != null) {
                dirTxt = "đứng yên"; dirCol = 0xFFBBBBBB.toInt()
            } else {
                val spd = hypot(e.vx * w, e.vy * h) / w
                if ((e.state == CoachTrack.MOVING || e.state == CoachTrack.UNSURE) && spd >= 0.03f) {
                    var rel = ""
                    if (m0 != null && m1 != null) {
                        val e1 = e.at(now, ah)
                        val d0 = hypot((e0.x - m0.x) * w, (e0.y - m0.y) * h); val d1 = hypot((e1.x - m1.x) * w, (e1.y - m1.y) * h)
                        rel = when { d1 < d0 * 0.92f -> " · lại gần"; d1 > d0 * 1.08f -> " · ra xa"; else -> " · đi ngang" }
                    }
                    dirTxt = dirArrow(e.vx * w, e.vy * h) + " " + dirName(e.vx * w, e.vy * h) + rel +
                        (if (e.state == CoachTrack.MOVING) "" else " (ước lượng)")
                    dirCol = 0xFFFF9696.toInt()
                } else {
                    dirTxt = if (e.state == CoachTrack.STILL) "đứng yên" else "chưa rõ hướng"; dirCol = 0xFFBBBBBB.toInt()
                }
            }

            // mũi tên từ TÂM màn hình tới địch; địch ngoài màn hình hoặc quá xa thì dừng sát mép
            val vdx = ex - ccx; val vdy = ey - ccy
            val dist = hypot(vdx, vdy)
            val mg = 16f * d
            val onScreen = ex >= mg && ex <= w - mg && ey >= mg && ey <= h - mg
            var tipX = ex; var tipY = ey
            if (!onScreen) {
                var k = 1f
                if (vdx > 0f) k = minOf(k, (w - mg - ccx) / vdx) else if (vdx < 0f) k = minOf(k, (mg - ccx) / vdx)
                if (vdy > 0f) k = minOf(k, (h - mg - ccy) / vdy) else if (vdy < 0f) k = minOf(k, (mg - ccy) / vdy)
                tipX = ccx + vdx * k; tipY = ccy + vdy * k
            } else if (dist > 1f) {
                val k = ((dist - 20f * d) / dist).coerceAtLeast(0f)   // dừng trước địch một đoạn, không che nhân vật
                tipX = ccx + vdx * k; tipY = ccy + vdy * k
                cv.drawCircle(ex, ey, 16f * d, ring)
            }
            if (hypot(tipX - ccx, tipY - ccy) > 30f * d) arrow(cv, ccx, ccy, tipX, tipY, 0xFFFF5050.toInt(), 255)

            // tên + hướng đi: ngay chỗ địch (hoặc sát mép màn hình nếu địch ở xa), không đè lên mũi tên
            val ax = if (onScreen) ex else tipX; val ay = if (onScreen) ey else tipY
            val ly = if (ay - 26f * d < 16f * d) ay + 30f * d else ay - 26f * d
            labelCenter(cv, who, ax, ly.coerceIn(16f * d, h - 30f * d), 0xFFFFFFFF.toInt(), 255)
            labelCenter(cv, dirTxt, ax, (ly + 13f * d).coerceIn(28f * d, h - 18f * d), dirCol, 255)

            // và gom một dòng ở khối chữ giữa màn hình
            lines.add(Pair(who + " " + dirTxt, dirCol))
        }

        if (unsure && alertOnly)
            labelCenter(cv, "Có thể có địch gần", w / 2f, 30f * d, 0xFFFFB44D.toInt(), 255)

        if (showSkill && now - s.skillsAt < 3000L) for (k in s.skills) {
            val col = if (k.enemy) 0xFFFFA028.toInt() else 0xFF50C8FF.toInt()
            val sx = k.x * w; val sy = k.y * h
            val who = if (k.enemy) "Skill " + (if (k.name.isNotEmpty()) k.name else "địch") else "Skill của bạn"

            // đường bay kéo dài tới mép màn hình (đạn bay thẳng)
            var tMax = Float.MAX_VALUE
            if (k.dx > 1e-4f) tMax = minOf(tMax, (w - sx) / k.dx) else if (k.dx < -1e-4f) tMax = minOf(tMax, -sx / k.dx)
            if (k.dy > 1e-4f) tMax = minOf(tMax, (h - sy) / k.dy) else if (k.dy < -1e-4f) tMax = minOf(tMax, -sy / k.dy)
            if (tMax == Float.MAX_VALUE) tMax = 0f

            // người chơi: vị trí đang bám, không có thì tâm màn hình
            val px = if (m0 != null) (m0.x * w).coerceIn(0f, w) else w / 2f
            val py = if (m0 != null) (m0.y * h).coerceIn(0f, h) else h / 2f
            val th = if (k.enemy) SkillMath.threat(sx, sy, k.dx, k.dy, px, py, 0.07f * minOf(w, h), 1.5f * w) else null
            val danger = th != null && th.hit

            thin.color = if (danger) 0xFFFF3030.toInt() else col
            thin.alpha = if (danger) 230 else 140
            cv.drawLine(sx, sy, sx + k.dx * tMax, sy + k.dy * tMax, thin)
            val len = 0.18f * w
            arrow(cv, sx, sy, (sx + k.dx * len).coerceIn(0f, w), (sy + k.dy * len).coerceIn(0f, h), if (danger) 0xFFFF3030.toInt() else col, 230)

            val flight = dirArrow(k.dx, k.dy) + " " + dirName(k.dx, k.dy)
            if (danger) {
                // hướng né: đi ra xa đường bay (vuông góc), nói bằng lên/xuống/trái/phải
                val nxd = th!!.nx; val nyd = th.ny
                arrow(cv, px, py, (px + nxd * 44f * d).coerceIn(0f, w), (py + nyd * 44f * d).coerceIn(0f, h), 0xFF5CFF8A.toInt(), 255)
                lines.add(0, Pair("NÉ " + dirArrow4(nxd, nyd) + " " + dirName4(nxd, nyd) + " · " + who + " bay " + flight, 0xFFFFE066.toInt()))
            } else {
                lines.add(Pair(who + " " + flight + if (k.enemy) " · không trúng bạn" else "", col))
            }
        }

        if (lines.isNotEmpty()) {
            val big = 12f * d
            txt.textSize = big; txtBg.textSize = big
            val lh = 16f * d
            val shown = lines.take(6)
            var yy = (h * textY / 100f).coerceIn(20f * d, (h - shown.size * lh).coerceAtLeast(20f * d))
            for ((t, c) in shown) { labelCenter(cv, t, w / 2f, yy, c, 255); yy += lh }
            txt.textSize = 10f * d; txtBg.textSize = 10f * d
        }

        val busyDraw = s.me != null || s.enemies.isNotEmpty() || s.skills.isNotEmpty()
        postInvalidateDelayed(if (busyDraw) 40L else 250L)
    }
}
