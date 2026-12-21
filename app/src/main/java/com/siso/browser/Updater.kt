package com.siso.browser

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Tự kiểm tra, tải và cài bản cập nhật mới từ GitHub Releases của chính repo này
 * (workflow .github/workflows/build.yml đã tự đính kèm SisoBrowser.apk khi đẩy tag "v*").
 * Không cần Google Play: app tự tải APK mới rồi gọi trình cài đặt hệ thống, cài đè lên
 * bản cũ vì mọi bản build đều ký chung một khoá (app/siso.keystore).
 */
object Updater {
    private const val REPO = "lethanhdat2022cm-cmyk/SisoBrowser"

    private val pool = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    /** silent = true: im lặng nếu đã là bản mới nhất hoặc lỗi mạng (dùng khi tự kiểm tra lúc mở app). */
    fun check(a: Activity, toast: (String) -> Unit, silent: Boolean) {
        pool.execute {
            try {
                val conn = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    ui.post { if (!silent) toast("Không kiểm tra được cập nhật (lỗi $code)") }
                    return@execute
                }
                val body = conn.inputStream.bufferedReader().readText()
                conn.disconnect()

                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").removePrefix("v").trim()
                val cur = a.packageManager.getPackageInfo(a.packageName, 0).versionName ?: ""
                if (tag.isBlank() || !isNewer(tag, cur)) {
                    ui.post { if (!silent) toast("Đang dùng bản mới nhất ($cur)") }
                    return@execute
                }

                var apkUrl: String? = null
                val assets = json.optJSONArray("assets")
                if (assets != null) for (i in 0 until assets.length()) {
                    val ass = assets.getJSONObject(i)
                    if (ass.optString("name").endsWith(".apk", true)) {
                        apkUrl = ass.optString("browser_download_url"); break
                    }
                }
                if (apkUrl == null) {
                    ui.post { if (!silent) toast("Có bản $tag nhưng không thấy tệp .apk đính kèm trong Release") }
                    return@execute
                }

                val url = apkUrl
                ui.post { remind(a, cur, tag, url, toast) }
            } catch (e: Exception) {
                ui.post { if (!silent) toast("Không kiểm tra được cập nhật: ${e.message}") }
            }
        }
    }

    private var asking = false

    /** Nhắc người dùng đang ở bản cũ; chỉ tải khi họ đồng ý. */
    private fun remind(a: Activity, cur: String, tag: String, url: String, toast: (String) -> Unit) {
        if (asking || a.isFinishing || a.isDestroyed) return
        asking = true
        android.app.AlertDialog.Builder(a)
            .setTitle("Có bản cập nhật mới")
            .setMessage("Bạn đang dùng bản $cur. Bản mới nhất là $tag.")
            .setPositiveButton("Cập nhật") { _, _ -> toast("Đang tải bản $tag…"); downloadAndInstall(a, url, tag, toast) }
            .setNegativeButton("Để sau", null)
            .setOnDismissListener { asking = false }
            .show()
    }

    /** So theo từng đoạn số (1.10.11 so với 1.9.9...), không chỉ so chuỗi. */
    private fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.trim().toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.trim().toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    private fun downloadAndInstall(a: Activity, url: String, tag: String, toast: (String) -> Unit) {
        pool.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = true
                conn.connectTimeout = 15000
                conn.readTimeout = 20000
                val dir = File(a.cacheDir, "update").apply { mkdirs() }
                val file = File(dir, "SisoBrowser-$tag.apk")
                conn.inputStream.use { input -> FileOutputStream(file).use { out -> input.copyTo(out) } }
                conn.disconnect()
                ui.post { install(a, file, toast) }
            } catch (e: Exception) {
                ui.post { toast("Tải cập nhật lỗi: ${e.message}") }
            }
        }
    }

    private fun install(a: Activity, file: File, toast: (String) -> Unit) {
        if (Build.VERSION.SDK_INT >= 26 && !a.packageManager.canRequestPackageInstalls()) {
            toast("Hãy bật \"Cho phép cài ứng dụng không rõ nguồn gốc\" cho Siso Browser rồi bấm Kiểm tra cập nhật lại")
            try {
                a.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.packageName)))
            } catch (e: Exception) { /* máy không có màn cài đặt này thì thôi */ }
            return
        }
        try {
            val uri = FileProvider.getUriForFile(a, a.packageName + ".fileprovider", file)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            a.startActivity(i)
        } catch (e: Exception) {
            toast("Không mở được trình cài đặt: ${e.message}")
        }
    }
}
