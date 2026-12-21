package com.siso.browser

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.graphics.drawable.Drawable
import android.os.BatteryManager
import android.os.Build
import java.io.File

/**
 * Công cụ cho bảng điều khiển trong game (GameService) và trang Game Center của Siso OS:
 * số liệu máy, dọn RAM, dọn cache, chụp màn hình, danh sách app mở nhanh.
 * Mọi hàm đều chỉ dùng API công khai của Android, không cần root.
 */
object GameTools {
    /** App hay dùng khi chơi game, chỉ hiện nếu đã cài trên máy. */
    private val COMMON = listOf(
        "com.facebook.katana", "com.facebook.orca", "com.zing.zalo", "org.telegram.messenger",
        "com.google.android.youtube", "com.android.chrome", "com.microsoft.emmx", "com.whatsapp"
    )

    private fun am(c: Context) = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    // registerReceiver(null, ...) là một lệnh binder; HUD, thanh trên và bảng gọi nó nhiều lần mỗi giây, nên giữ kết quả ~900ms
    private var batIntent: Intent? = null
    private var batIntentAt = 0L

    /** Intent pin (sticky) dùng chung, làm mới tối đa mỗi ~900ms. */
    fun batSticky(c: Context): Intent? {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - batIntentAt > 900L || batIntent == null) {
            batIntent = c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            batIntentAt = now
        }
        return batIntent
    }

    private fun mem(c: Context): ActivityManager.MemoryInfo {
        val mi = ActivityManager.MemoryInfo()
        am(c).getMemoryInfo(mi)
        return mi
    }

    /** RAM đã dùng, tính theo phần trăm. */
    fun ramPct(c: Context): Int {
        val mi = mem(c)
        return if (mi.totalMem > 0) (((mi.totalMem - mi.availMem) * 100L) / mi.totalMem).toInt() else 0
    }

    /** Bộ nhớ trong của máy: [còn trống, tổng] tính bằng byte, null nếu không đọc được. */
    fun storage(): LongArray? = try {
        val st = android.os.StatFs(android.os.Environment.getDataDirectory().path)
        val total = st.totalBytes
        if (total <= 0L) null else longArrayOf(st.availableBytes, total)
    } catch (e: Throwable) { null }

    /** RAM còn trống (MB). */
    fun freeMb(c: Context): Long = mem(c).availMem / (1024L * 1024L)

    /** Pin còn bao nhiêu phần trăm, -1 nếu không đọc được. */
    fun batPct(c: Context): Int {
        val b = batSticky(c) ?: return -1
        val lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (lv < 0 || sc <= 0) -1 else lv * 100 / sc
    }

    /**
     * Thông tin pin để dự đoán thời gian. ma = dòng điện tức thời (mA, luôn dương; dùng trung bình nhiều lần đo cho ổn định),
     * nowMah = điện tích còn lại, fullMah = dung lượng đầy ước tính (nowMah / %). Giá trị không đọc được = 0 / -1.
     */
    class BatInfo(val pct: Int, val charging: Boolean, val full: Boolean, val plug: String, val ma: Double, val nowMah: Double, val fullMah: Double)

    fun batInfo(c: Context): BatInfo {
        val b = batSticky(c)
        val pct = batPct(c)
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val plugged = b?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || (plugged != 0 && status != BatteryManager.BATTERY_STATUS_FULL && pct in 0..99)
        val full = status == BatteryManager.BATTERY_STATUS_FULL || (plugged != 0 && pct >= 100)
        val plug = when {
            plugged and BatteryManager.BATTERY_PLUGGED_AC != 0 -> "sạc cắm tường"
            plugged and BatteryManager.BATTERY_PLUGGED_USB != 0 -> "cổng USB"
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "sạc không dây"
            else -> ""
        }
        var ma = 0.0
        var now = 0.0
        try {
            val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
            val cur = Math.abs(bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).toDouble())
            ma = if (cur >= 10000.0) cur / 1000.0 else cur   // đa số máy báo µA; vài máy báo thẳng mA
            val cc = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER).toDouble()
            if (cc > 0) now = if (cc >= 100000.0) cc / 1000.0 else cc   // µAh → mAh
        } catch (e: Throwable) { }
        val fullMah = if (now > 0 && pct in 1..100) now * 100.0 / pct else 0.0
        return BatInfo(pct, charging, full, plug, ma, now, fullMah)
    }

    private val maHist = ArrayList<Double>()

    private fun fmtShort(h: Double): String {
        val m = Math.round(h * 60.0).toInt()
        return if (m >= 60) "${m / 60}g${"%02d".format(m % 60)}p" else "${m}p"
    }

    /** Các dòng dự đoán pin ngắn gọn cho khung thông số nổi: thời gian còn lại / sạc đầy, mA và %/giờ, mAh. Gọi mỗi giây một lần. */
    fun batLines(c: Context): List<String> {
        val bi = batInfo(c)
        if (bi.pct < 0) return emptyList()
        if (bi.ma > 0) { maHist.add(bi.ma); while (maHist.size > 10) maHist.removeAt(0) }
        val ma = if (maHist.isEmpty()) 0.0 else maHist.average()
        val out = ArrayList<String>()
        if (bi.full) out.add("Pin đầy")
        else if (ma > 0 && bi.nowMah > 0) {
            if (bi.charging) out.add("Đầy sau ~" + fmtShort((bi.fullMah - bi.nowMah) / ma))
            else out.add("Còn ~" + fmtShort(bi.nowMah / ma))
        } else out.add("Pin: đang đo…")
        if (ma > 0) {
            val pph = if (bi.fullMah > 0) String.format(java.util.Locale.US, " · %.1f%%/h", ma / bi.fullMah * 100.0) else ""
            out.add((if (bi.charging) "Sạc " else "Xả ") + Math.round(ma) + " mA" + pph)
        }
        if (bi.nowMah > 0) out.add(Math.round(bi.nowMah).toString() + "/" + Math.round(bi.fullMah) + " mAh")
        return out
    }

    /** "2 giờ 05 phút" / "35 phút" từ số giờ. */
    fun fmtHours(h: Double): String {
        if (h.isNaN() || h.isInfinite() || h < 0) return "--"
        val m = Math.round(h * 60.0).toInt()
        return if (m >= 60) "${m / 60} giờ ${"%02d".format(m % 60)} phút" else "$m phút"
    }

    /** Nhiệt độ pin (°C), null nếu không đọc được. */
    fun batTemp(c: Context): Double? {
        val b = batSticky(c) ?: return null
        val t = b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
        return if (t == Int.MIN_VALUE) null else t / 10.0
    }

    /**
     * Dọn RAM: tắt tiến trình nền của các app cài thêm (trừ Siso và app hệ thống).
     * Android không cho giết app đang chạy ở nền trước, nên game đang chơi không bị đóng.
     * Trả về số app đã gửi lệnh dọn. RAM giải phóng được đo lại sau đó bằng freeMb().
     */
    fun cleanRam(c: Context): Int {
        var n = 0
        val a = am(c)
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        try {
            for (r in c.packageManager.queryIntentActivities(q, 0)) {
                val ai: ApplicationInfo = r.activityInfo.applicationInfo
                val pkg = ai.packageName
                if (pkg == c.packageName || !seen.add(pkg)) continue
                if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) continue
                try { a.killBackgroundProcesses(pkg); n++ } catch (e: Throwable) { }
            }
        } catch (e: Throwable) { }
        return n
    }

    /**
     * Giải phóng dung lượng: xoá bộ nhớ đệm (cache) của chính Siso Browser.
     * Android không cho app này xoá cache của app khác, nên chỉ dọn phần của Siso. Trả về số byte đã xoá.
     */
    fun cleanStorage(c: Context): Long {
        var freed = 0L
        fun wipe(f: File?) {
            if (f == null || !f.exists()) return
            if (f.isDirectory) f.listFiles()?.forEach { wipe(it) }
            val len = if (f.isFile) f.length() else 0L
            if (f.isFile && f.delete()) freed += len
        }
        try { c.cacheDir.listFiles()?.forEach { wipe(it) } } catch (e: Throwable) { }
        try { c.externalCacheDir?.listFiles()?.forEach { wipe(it) } } catch (e: Throwable) { }
        return freed
    }

    fun fmtBytes(b: Long): String = when {
        b >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f MB", b / 1048576.0)
        b >= 1024L -> String.format(java.util.Locale.US, "%.0f KB", b / 1024.0)
        else -> "$b B"
    }

    /** Chụp màn hình qua dịch vụ Trợ năng (Android 9 trở lên). Trả về false nếu chưa bật dịch vụ Siso Auto Click. */
    fun screenshot(): Boolean {
        val s = ClickerService.inst ?: return false
        if (Build.VERSION.SDK_INT < 28) return false
        return try { s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) } catch (e: Throwable) { false }
    }

    const val SHOT_FAIL = 0
    const val SHOT_FRAMED = 1
    const val SHOT_PLAIN = 2

    /**
     * Chụp màn hình rồi thêm khung HUD + nhãn SISO, lưu vào Pictures/Siso (Android 11 trở lên).
     * Nếu máy cũ hoặc dịch vụ Trợ năng chưa cấp quyền chụp thì quay về cách chụp của hệ thống (ảnh trơn).
     * done(SHOT_FRAMED / SHOT_PLAIN / SHOT_FAIL) luôn được gọi trên luồng chính.
     */
    fun framedShot(c: Context, accent: Int, done: (Int) -> Unit) {
        val s = ClickerService.inst
        if (s == null) { done(SHOT_FAIL); return }
        fun plain() = done(if (screenshot()) SHOT_PLAIN else SHOT_FAIL)
        if (Build.VERSION.SDK_INT < 30) { plain(); return }
        try {
            s.takeScreenshot(android.view.Display.DEFAULT_DISPLAY, c.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                    Thread {
                        var ok = false
                        try {
                            val hb = r.hardwareBuffer
                            val hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                            val bmp = hw?.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
                            hb.close()
                            if (bmp != null) ok = GameFx.saveToGallery(c, GameFx.frame(bmp, accent))
                        } catch (e: Throwable) { }
                        android.os.Handler(android.os.Looper.getMainLooper()).post { if (ok) done(SHOT_FRAMED) else plain() }
                    }.start()
                }
                override fun onFailure(errorCode: Int) { plain() }
            })
        } catch (e: Throwable) { plain() }
    }

    class QuickApp(val pkg: String, val label: String, val icon: Drawable?)

    /** Số app dùng gần đây hiện ở thanh bên (Siso Browser luôn nằm đầu, không tính vào số này). */
    const val RECENT_MAX = 10

    /** Đã cấp quyền "Truy cập dữ liệu sử dụng" cho Siso Browser chưa. */
    fun hasUsageAccess(c: Context): Boolean = try {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
        ops.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName) ==
            android.app.AppOpsManager.MODE_ALLOWED
    } catch (e: Throwable) { false }

    /** Mở màn cấp quyền "Truy cập dữ liệu sử dụng". */
    fun openUsageAccess(c: Context) {
        try { c.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Throwable) { }
    }

    /** Package các app vừa dùng, mới nhất trước (rỗng nếu chưa cấp quyền). Bỏ launcher, SystemUI và chính Siso. */
    private fun recentPackages(c: Context): List<String> {
        if (!hasUsageAccess(c)) return emptyList()
        return try {
            val pm = c.packageManager
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
            val now = System.currentTimeMillis()
            val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                .map { it.activityInfo.packageName }.toSet()
            usm.queryUsageStats(android.app.usage.UsageStatsManager.INTERVAL_DAILY, now - 7L * 24 * 3600 * 1000, now)
                .filter { it.lastTimeUsed > 0 && it.packageName != c.packageName && it.packageName !in homes && it.packageName != "com.android.systemui" }
                .groupBy { it.packageName }
                .map { (k, v) -> k to v.maxOf { it.lastTimeUsed } }
                .sortedByDescending { it.second }
                .map { it.first }
        } catch (e: Throwable) { emptyList() }
    }

    /**
     * Danh sách app mở nhanh ở thanh bên: Siso Browser luôn đầu tiên, sau đó là 10 app dùng gần đây nhất
     * (cần quyền "Truy cập dữ liệu sử dụng"). Chưa cấp quyền thì dùng tạm các app quen thuộc đã cài.
     */
    fun quickApps(c: Context): List<QuickApp> {
        val pm = c.packageManager
        val out = ArrayList<QuickApp>()
        val seen = HashSet<String>()
        fun add(pkg: String) {
            if (!seen.add(pkg)) return
            try {
                if (pm.getLaunchIntentForPackage(pkg) == null) return
                out.add(QuickApp(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(), MonoIcon.of(c, pm.getApplicationIcon(pkg))))
            } catch (e: Throwable) { }
        }
        add(c.packageName)
        val recent = recentPackages(c)
        val source = if (recent.isNotEmpty()) recent else COMMON
        for (pkg in source) {
            if (out.size >= RECENT_MAX + 1) break
            add(pkg)
        }
        return out
    }
}
