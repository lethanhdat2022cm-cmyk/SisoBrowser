package com.siso.browser

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/**
 * Tự phát hiện lỗi của CHÍNH Launcher (SISO OS): nếu Launcher đang hiện trên màn hình mà bị lỗi làm sập
 * thì ghi lại và tự mở lại Launcher về màn hình chính sau chưa đầy 1 giây (tối đa 2 lần trong 60 giây để không lặp vô hạn).
 * Khi người dùng đang ở app khác thì không làm gì cả.
 */
object LauncherGuard {
    @Volatile var visible = false
    @Volatile var pe = false
    @Volatile var asHome = false
    private var installed = false

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                if (visible) {
                    val p = app.getSharedPreferences("siso_os", Context.MODE_PRIVATE)
                    val now = System.currentTimeMillis()
                    val recent = (p.getString("crash_ts", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }.filter { now - it < 60_000 }
                    p.edit().putString("crash_ts", (recent + now).joinToString(","))
                        .putString("last_crash", (e.javaClass.simpleName + ": " + (e.message ?: "")).take(160))
                        .putLong("last_crash_t", now).commit()
                    if (recent.size < 2) {
                        val i = Intent(app, OsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        if (pe) i.putExtra(OsActivity.EXTRA_MODE, "pe")
                        if (asHome) i.addCategory(Intent.CATEGORY_HOME)
                        val pi = PendingIntent.getActivity(app, 9, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                        (app.getSystemService(Context.ALARM_SERVICE) as AlarmManager).set(AlarmManager.RTC, now + 700, pi)
                    }
                }
            } catch (x: Throwable) { }
            prev?.uncaughtException(t, e)
        }
    }
}
