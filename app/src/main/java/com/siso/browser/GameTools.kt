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

    /** RAM còn trống (MB). */
    fun freeMb(c: Context): Long = mem(c).availMem / (1024L * 1024L)

    /** Pin còn bao nhiêu phần trăm, -1 nếu không đọc được. */
    fun batPct(c: Context): Int {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return -1
        val lv = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val sc = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        return if (lv < 0 || sc <= 0) -1 else lv * 100 / sc
    }

    /** Nhiệt độ pin (°C), null nếu không đọc được. */
    fun batTemp(c: Context): Double? {
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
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

    class QuickApp(val pkg: String, val label: String, val icon: Drawable?)

    /** Danh sách app mở nhanh ở thanh bên: Siso Browser, Siso OS, rồi các app quen thuộc đã cài. */
    fun quickApps(c: Context): List<QuickApp> {
        val pm = c.packageManager
        val out = ArrayList<QuickApp>()
        fun add(pkg: String) {
            try {
                if (pm.getLaunchIntentForPackage(pkg) == null) return
                out.add(QuickApp(pkg, pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(), pm.getApplicationIcon(pkg)))
            } catch (e: Throwable) { }
        }
        add(c.packageName)
        COMMON.forEach { add(it) }
        return out.take(7)
    }
}
