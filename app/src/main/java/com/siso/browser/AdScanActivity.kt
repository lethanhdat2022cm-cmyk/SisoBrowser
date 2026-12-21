package com.siso.browser

import android.app.Activity
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Quét app KHÔNG phải hệ thống có dấu hiệu spam quảng cáo / chạy nền liên tục. Đây là đánh giá theo dấu hiệu, không phải diệt virus. */
class AdScanActivity : Activity() {
    private class Hit(val pkg: String, val name: String, val score: Int, val why: List<String>)
    private lateinit var list: LinearLayout

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 40, 40, 40) }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF0F1220.toInt()); fitsSystemWindows = true; addView(list) })
        title = "Quét app đáng ngờ"
    }

    // quét lại mỗi khi quay về (sau khi gỡ app hoặc cấp quyền)
    override fun onResume() {
        super.onResume()
        list.removeAllViews()
        text("Đang quét…")
        Thread {
            val hits = try { scan() } catch (e: Exception) { null }
            runOnUiThread { if (!isDestroyed) show(hits) }
        }.start()
    }

    private fun op(name: String, uid: Int, pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        (getSystemService(APP_OPS_SERVICE) as AppOpsManager).checkOpNoThrow(name, uid, pkg) == AppOpsManager.MODE_ALLOWED
    } catch (e: Exception) { false }

    private fun hasUsage() = op(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)

    /** Số giờ mỗi app giữ dịch vụ chạy nền trong 24 giờ qua (Android 10+, cần "Truy cập dữ liệu sử dụng"). */
    private fun backgroundHours(): Map<String, Double> {
        if (Build.VERSION.SDK_INT < 29 || !hasUsage()) return emptyMap()
        val now = System.currentTimeMillis()
        val ev = (getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(now - 86_400_000L, now)
        val e = UsageEvents.Event()
        val open = HashMap<String, Long>()
        val total = HashMap<String, Long>()
        while (ev.getNextEvent(e)) {
            val key = e.packageName + "/" + e.className
            if (e.eventType == UsageEvents.Event.FOREGROUND_SERVICE_START) open[key] = e.timeStamp
            else if (e.eventType == UsageEvents.Event.FOREGROUND_SERVICE_STOP) {
                val s = open.remove(key) ?: continue
                total[e.packageName] = (total[e.packageName] ?: 0L) + e.timeStamp - s
            }
        }
        open.forEach { (k, s) -> val p = k.substringBefore('/'); total[p] = (total[p] ?: 0L) + now - s }
        return total.mapValues { minOf(24.0, it.value / 3_600_000.0) }
    }

    private fun scan(): List<Hit> {
        val pm = packageManager
        val admins = (getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager).activeAdmins?.map { it.packageName }.orEmpty()
        val acc = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val notif = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty()
        val hours = backgroundHours()
        val stores = setOf("com.android.vending", "com.sec.android.app.samsungapps", "com.xiaomi.market", "com.heytap.market", "com.bbk.appstore")
        @Suppress("DEPRECATION")
        val all: List<PackageInfo> = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        return all.mapNotNull { p ->
            val a = p.applicationInfo ?: return@mapNotNull null
            val pkg = p.packageName
            if (pkg == packageName || a.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return@mapNotNull null
            val perms = p.requestedPermissions?.toSet().orEmpty()
            var score = 0
            val why = ArrayList<String>()
            fun add(n: Int, s: String) { score += n; why.add(s) }
            if (pm.getLaunchIntentForPackage(pkg) == null) add(3, "Không có biểu tượng để mở (ẩn mình)")
            if (op(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, a.uid, pkg)) add(3, "Được hiện đè lên app khác (hay dùng để bật quảng cáo)")
            if (acc.contains("$pkg/")) add(3, "Đang bật quyền Trợ năng (có thể điều khiển màn hình)")
            if (pkg in admins) add(3, "Là quản trị viên thiết bị (chặn gỡ cài đặt)")
            if (notif.contains("$pkg/")) add(1, "Đọc được thông báo")
            if ("android.permission.RECEIVE_BOOT_COMPLETED" in perms) add(1, "Tự chạy khi khởi động máy")
            @Suppress("DEPRECATION")
            val from = try { if (Build.VERSION.SDK_INT >= 30) pm.getInstallSourceInfo(pkg).installingPackageName else pm.getInstallerPackageName(pkg) } catch (e: Exception) { null }
            if (from !in stores) add(1, "Không cài từ kho ứng dụng quen thuộc")
            val h = hours[pkg] ?: 0.0
            if (h >= 3) add(2, "Chạy nền khoảng %.1f giờ trong 24 giờ qua".format(h))
            if (score >= 4 || h >= 3) Hit(pkg, a.loadLabel(pm).toString(), score, why) else null
        }.sortedByDescending { it.score }
    }

    // màu đặt rõ ràng để không phụ thuộc theme của máy (tránh chữ đen trên nền tối)
    private fun label(s: String, size: Float, color: Int) = TextView(this).apply {
        text = s; textSize = size; setTextColor(color); setPadding(0, 8, 0, 8)
    }
    private fun text(s: String, size: Float = 15f) = list.addView(label(s, size, 0xFFF2F4FA.toInt()))
    private fun button(s: String, box: LinearLayout = list, color: Int = 0xFF2F3650.toInt(), go: () -> Intent) =
        box.addView(Button(this).apply {
            text = s
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            backgroundTintList = android.content.res.ColorStateList.valueOf(color)
            setOnClickListener { try { startActivity(go()) } catch (e: Exception) { text = "Máy không mở được mục này" } }
        })

    private fun card(x: Hit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 24, 32, 24)
            background = android.graphics.drawable.GradientDrawable().apply { setColor(0xFF1C2133.toInt()); cornerRadius = 28f }
        }
        box.addView(label("${if (x.score >= 7) "🔴" else "🟡"} ${x.name}", 18f, 0xFFFFFFFF.toInt()))
        box.addView(label(x.pkg, 12f, 0xFF9AA3BD.toInt()))
        box.addView(label(x.why.joinToString("\n") { "• $it" }, 14f, 0xFFD5DAEA.toInt()))
        if (listOf("com.android.", "com.google.android.", "com.samsung.", "com.sec.").any { x.pkg.startsWith(it) })
            box.addView(label("⚠ Tên giống thành phần của máy hoặc Google, đừng gỡ nếu chưa chắc.", 13f, 0xFFFFC857.toInt()))
        button("Chi tiết / Buộc dừng", box) { Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${x.pkg}")) }
        button("Gỡ cài đặt", box, 0xFF9B2C3A.toInt()) { Intent(Intent.ACTION_DELETE, Uri.parse("package:${x.pkg}")) }
        list.addView(box, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 28 })
    }

    private fun show(hits: List<Hit>?) {
        list.removeAllViews()
        if (!hasUsage()) {
            text("Chưa đo được thời gian chạy nền. Hãy cấp quyền Truy cập dữ liệu sử dụng.")
            button("Cấp quyền") { Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        }
        if (hits == null) { text("Quét bị lỗi, hãy mở lại."); return }
        text(if (hits.isEmpty()) "Không thấy app nào đáng ngờ theo các dấu hiệu đang kiểm tra." else "${hits.size} app cần xem lại", 18f)
        text("Đây chỉ là dấu hiệu, app tốt cũng có thể bị liệt kê. Đừng gỡ app bạn biết và đang dùng.", 13f)
        hits.forEach { card(it) }
    }
}
