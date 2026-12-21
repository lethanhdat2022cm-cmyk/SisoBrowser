package com.siso.browser

import android.app.ActivityManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.hardware.display.DisplayManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.provider.Settings

/**
 * Các tối ưu phần cứng khi chơi game, tách riêng khỏi GameAssist cho gọn:
 * khoá Wi-Fi độ trễ thấp, chống nóng máy chủ động, khoá tần số quét + tắt animation hệ thống
 * (2 cái sau cần quyền WRITE_SECURE_SETTINGS cấp một lần qua ADB, không cần root),
 * và dọn RAM chọn lọc theo từng app (có danh sách "an toàn" không bao giờ tắt).
 * Mọi hàm đều tự bọc lỗi để không làm crash dịch vụ khi máy không hỗ trợ.
 */
object GamePerf {
    private fun p(c: Context) = GameAssist.sp(c)

    // ---------------------------------------------------------------- Khoá Wi-Fi độ trễ thấp

    private var wifiLock: WifiManager.WifiLock? = null

    fun wifiLockOn(c: Context) = p(c).getBoolean("opt_wifi_lock", false)

    /** Giữ Wi-Fi ở chế độ độ trễ thấp trong lúc Hỗ trợ game đang chạy (Android 10+); máy cũ hơn dùng chế độ hiệu năng cao. */
    fun acquireWifiLock(c: Context) {
        if (!wifiLockOn(c) || wifiLock?.isHeld == true) return
        try {
            val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            val lock = wm.createWifiLock(mode, "siso:game-low-latency")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        } catch (e: Throwable) { }
    }

    fun releaseWifiLock() {
        try { wifiLock?.let { if (it.isHeld) it.release() } } catch (e: Throwable) { }
        wifiLock = null
    }

    // ---------------------------------------------------------------- Chống nóng máy chủ động

    fun thermalGuardOn(c: Context) = p(c).getBoolean("opt_thermal", true)

    /** 0 = bình thường .. 3+ = nghiêm trọng (PowerManager.THERMAL_STATUS_*), null nếu máy không đọc được. */
    fun thermalLevel(c: Context): Int? {
        if (Build.VERSION.SDK_INT < 29) return null
        return try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus } catch (e: Throwable) { null }
    }

    /**
     * Theo dõi nhiệt độ hệ thống, báo về onChange(true) NGAY khi máy bắt đầu nóng
     * (từ mức THERMAL_STATUS_MODERATE trở lên) để chủ động tắt bớt việc nặng trước khi Android tự ép giảm xung,
     * và onChange(false) khi hạ nhiệt lại bình thường. Trả về đối tượng listener để gỡ sau (unregisterThermalGuard),
     * null nếu máy không hỗ trợ (Android dưới 10) hoặc tính năng đang tắt.
     */
    fun registerThermalGuard(c: Context, onChange: (Boolean) -> Unit): PowerManager.OnThermalStatusChangedListener? {
        if (Build.VERSION.SDK_INT < 29 || !thermalGuardOn(c)) return null
        return try {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            val l = PowerManager.OnThermalStatusChangedListener { status -> onChange(status >= PowerManager.THERMAL_STATUS_MODERATE) }
            pm.addThermalStatusListener(l)
            l
        } catch (e: Throwable) { null }
    }

    fun unregisterThermalGuard(c: Context, l: PowerManager.OnThermalStatusChangedListener?) {
        if (l == null || Build.VERSION.SDK_INT < 29) return
        try { (c.getSystemService(Context.POWER_SERVICE) as PowerManager).removeThermalStatusListener(l) } catch (e: Throwable) { }
    }

    // ---------------------------------------------------------------- Khoá tần số quét + tắt animation hệ thống

    /** Lệnh người dùng tự chạy MỘT LẦN qua ADB (máy tính, cần bật gỡ lỗi USB) để cấp quyền, không cần root. */
    const val ADB_GRANT_CMD = "adb shell pm grant com.siso.browser android.permission.WRITE_SECURE_SETTINGS"

    fun hasSecureSettings(c: Context) =
        try { c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED }
        catch (e: Throwable) { false }

    /** true = khoá ở tần số quét thấp nhất máy hỗ trợ (đỡ tốn pin/GPU cho game nhẹ); false = trả lại tự động theo hệ thống. */
    fun lockRefreshRate(c: Context, lock: Boolean): Boolean {
        if (!hasSecureSettings(c)) return false
        return try {
            if (lock) {
                val d = (c.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).getDisplay(0)
                val low = d?.supportedModes?.minOfOrNull { it.refreshRate } ?: 60f
                Settings.System.putFloat(c.contentResolver, "min_refresh_rate", low)
                Settings.System.putFloat(c.contentResolver, "peak_refresh_rate", low)
            } else {
                Settings.System.putFloat(c.contentResolver, "min_refresh_rate", 0f)
                Settings.System.putFloat(c.contentResolver, "peak_refresh_rate", 9999f)
            }
            true
        } catch (e: Throwable) { false }
    }

    /** Tắt / bật lại hiệu ứng chuyển cảnh của HỆ THỐNG (không phải của riêng Siso) để thao tác phản hồi nhanh hơn. */
    fun setSystemAnimations(c: Context, off: Boolean): Boolean {
        if (!hasSecureSettings(c)) return false
        val v = if (off) 0f else 1f
        return try {
            Settings.Global.putFloat(c.contentResolver, Settings.Global.WINDOW_ANIMATION_SCALE, v)
            Settings.Global.putFloat(c.contentResolver, Settings.Global.TRANSITION_ANIMATION_SCALE, v)
            Settings.Global.putFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, v)
            true
        } catch (e: Throwable) { false }
    }

    // ---------------------------------------------------------------- Dọn RAM chọn lọc + danh sách an toàn

    class RamApp(val pkg: String, val label: String, val icon: Drawable?, val mb: Long)

    private fun safeSet(c: Context): MutableSet<String> = HashSet(p(c).getStringSet("ram_safe", emptySet()) ?: emptySet())

    fun isSafe(c: Context, pkg: String) = safeSet(c).contains(pkg)

    fun setSafe(c: Context, pkg: String, safe: Boolean) {
        val s = safeSet(c)
        if (safe) s.add(pkg) else s.remove(pkg)
        p(c).edit().putStringSet("ram_safe", s).apply()
    }

    /**
     * App đang chạy nền đang ăn nhiều RAM nhất trước, để người dùng tự chọn app sẽ tắt (đã bỏ app hệ thống).
     * includeSafe = false (mặc định, dùng cho màn hình "chọn app để tắt"): bỏ luôn app đã đánh dấu an toàn.
     * includeSafe = true (dùng cho màn hình quản lý danh sách an toàn): vẫn liệt kê app đã đánh dấu an toàn để có thể bỏ đánh dấu.
     */
    fun ramHogs(c: Context, includeSafe: Boolean = false): List<RamApp> {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val pm = c.packageManager
        val safe = safeSet(c)
        val out = ArrayList<RamApp>()
        try {
            val procs = am.runningAppProcesses ?: emptyList()
            val pids = procs.map { it.pid }.toIntArray()
            val infos: Array<Debug.MemoryInfo> = if (pids.isNotEmpty()) am.getProcessMemoryInfo(pids) else emptyArray()
            procs.forEachIndexed { idx, proc ->
                val pkg = proc.pkgList?.firstOrNull() ?: return@forEachIndexed
                if (pkg == c.packageName) return@forEachIndexed
                if (!includeSafe && safe.contains(pkg)) return@forEachIndexed
                val ai = try { pm.getApplicationInfo(pkg, 0) } catch (e: Throwable) { return@forEachIndexed }
                if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) return@forEachIndexed
                val mb = (infos.getOrNull(idx)?.totalPss ?: 0) / 1024L
                out.add(RamApp(pkg, pm.getApplicationLabel(ai).toString(), try { MonoIcon.of(c, pm.getApplicationIcon(ai)) } catch (e: Throwable) { null }, mb))
            }
        } catch (e: Throwable) { }
        return out.distinctBy { it.pkg }.sortedByDescending { it.mb }
    }

    /** Dọn các app đã chọn (bỏ qua app đang trong danh sách an toàn dù có chọn nhầm). Trả về số app đã dọn. */
    fun cleanPicked(c: Context, pkgs: Collection<String>): Int {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val safe = safeSet(c)
        var n = 0
        for (pkg in pkgs) {
            if (safe.contains(pkg)) continue
            try { am.killBackgroundProcesses(pkg); n++ } catch (e: Throwable) { }
        }
        return n
    }
}
