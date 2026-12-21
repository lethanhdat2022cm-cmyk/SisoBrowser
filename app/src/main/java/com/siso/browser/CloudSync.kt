package com.siso.browser

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL

/**
 * Đồng bộ dấu trang, lịch sử, danh sách đọc và lối tắt trang chủ qua WebDAV
 * (Nextcloud, ownCloud, Synology, Koofr, Box, hoặc PC/VPS tự chạy `rclone serve webdav`).
 * Cách hoạt động: tải tệp trên máy chủ về, GỘP với dữ liệu trong máy (không bao giờ ghi đè mất dữ liệu), rồi tải lên lại.
 * Lưu ý: xoá một mục ở máy này chưa được đồng bộ sang máy khác (mục đó sẽ quay lại khi gộp).
 */
object CloudSync {
    private const val FILE = "siso-sync.json"
    @Volatile private var busy = false

    fun configured(p: SharedPreferences) = !(p.getString("sync_url", "") ?: "").isBlank()

    private fun target(p: SharedPreferences): String {
        val u = (p.getString("sync_url", "") ?: "").trim()
        return if (u.endsWith("/")) u + FILE else u
    }

    private fun auth(p: SharedPreferences): String? {
        val user = p.getString("sync_user", "") ?: ""
        if (user.isEmpty()) return null
        val pass = p.getString("sync_pass", "") ?: ""
        return "Basic " + Base64.encodeToString("$user:$pass".toByteArray(), Base64.NO_WRAP)
    }

    private fun open(url: String, method: String, auth: String?, proxy: Proxy?): HttpURLConnection {
        val u = URL(url)
        val c = (if (proxy != null) u.openConnection(proxy) else u.openConnection()) as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000
        c.readTimeout = 25000
        c.setRequestProperty("User-Agent", "SisoBrowser-Sync")
        if (auth != null) c.setRequestProperty("Authorization", auth)
        return c
    }

    private fun explain(code: Int): String = when (code) {
        401, 403 -> "sai tên đăng nhập hoặc mật khẩu ($code)"
        404 -> "không tìm thấy địa chỉ (404)"
        409 -> "thư mục chứa tệp chưa tồn tại (409), hãy tạo thư mục trước"
        else -> "máy chủ trả về $code"
    }

    /** Trả về null nếu tệp chưa có trên máy chủ. */
    private fun download(url: String, auth: String?, proxy: Proxy?): JSONObject? {
        val c = open(url, "GET", auth, proxy)
        try {
            val code = c.responseCode
            if (code == 404) return null
            if (code !in 200..299) throw RuntimeException(explain(code))
            val text = c.inputStream.bufferedReader().use { it.readText() }
            if (text.isBlank()) return null
            return try { JSONObject(text) } catch (e: Exception) {
                // không ghi đè một tệp lạ trên máy chủ
                throw RuntimeException("tệp $FILE trên máy chủ không đúng định dạng")
            }
        } finally { c.disconnect() }
    }

    private fun upload(url: String, auth: String?, proxy: Proxy?, body: ByteArray) {
        val c = open(url, "PUT", auth, proxy)
        try {
            c.doOutput = true
            c.setFixedLengthStreamingMode(body.size)
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            if (code !in 200..299) throw RuntimeException(explain(code))
        } finally { c.disconnect() }
    }

    private fun mergeArr(a: JSONArray?, b: JSONArray?, cap: Int): JSONArray {
        val seen = HashSet<String>()
        val out = JSONArray()
        for (src in listOf(a, b)) {
            if (src == null) continue
            for (i in 0 until src.length()) {
                val o = src.optJSONObject(i) ?: continue
                val u = o.optString("u")
                if (u.isEmpty() || !seen.add(u)) continue
                if (out.length() < cap) out.put(JSONObject().put("t", o.optString("t")).put("u", u))
            }
        }
        return out
    }

    private fun mergeDials(a: String?, b: String?): String {
        val seen = HashSet<String>()
        val lines = ArrayList<String>()
        for (s in listOf(a, b)) {
            if (s == null) continue
            for (l in s.lines()) {
                val p = l.split("\t")
                if (p.size == 3 && seen.add(p[2])) lines.add(l)
            }
        }
        return lines.joinToString("\n")
    }

    private fun merge(local: JSONObject, remote: JSONObject?): JSONObject {
        val o = JSONObject()
        o.put("bookmarks", mergeArr(local.optJSONArray("bookmarks"), remote?.optJSONArray("bookmarks"), 1000))
        o.put("history", mergeArr(local.optJSONArray("history"), remote?.optJSONArray("history"), 500))
        o.put("reading", mergeArr(local.optJSONArray("reading"), remote?.optJSONArray("reading"), 500))
        o.put("dials", mergeDials(local.optString("dials", null), remote?.optString("dials", null)))
        o.put("updated", System.currentTimeMillis())
        return o
    }

    /** Đồng bộ ở luồng nền; [done] luôn chạy trên luồng giao diện: (thành công, thông báo, dữ liệu đã gộp). */
    fun sync(p: SharedPreferences, local: JSONObject, proxy: Proxy?, done: (Boolean, String, JSONObject?) -> Unit) {
        if (busy) return
        busy = true
        val ui = Handler(Looper.getMainLooper())
        val url = target(p)
        val au = auth(p)
        Thread {
            try {
                if (!(url.startsWith("http://") || url.startsWith("https://"))) throw RuntimeException("địa chỉ phải bắt đầu bằng https://")
                val remote = download(url, au, proxy)
                val merged = merge(local, remote)
                upload(url, au, proxy, merged.toString().toByteArray())
                val msg = "Đã đồng bộ: ${merged.optJSONArray("bookmarks")?.length() ?: 0} dấu trang, ${merged.optJSONArray("history")?.length() ?: 0} lịch sử"
                ui.post { busy = false; done(true, msg, merged) }
            } catch (e: Exception) {
                ui.post { busy = false; done(false, "Đồng bộ lỗi: ${e.message ?: e.javaClass.simpleName}", null) }
            }
        }.start()
    }

    private fun dp(ctx: Context, n: Int) = (n * ctx.resources.displayMetrics.density).toInt()

    /** Hộp cấu hình: địa chỉ WebDAV, tài khoản, tự đồng bộ. [syncNow] chạy sau khi lưu. */
    fun configDialog(ctx: Context, p: SharedPreferences, syncNow: () -> Unit, toast: (String) -> Unit) {
        val hint = TextView(ctx)
        hint.text = "Nhập địa chỉ WebDAV (vd: https://cloud.example.com/remote.php/dav/files/ten/Siso/). " +
            "Dùng được Nextcloud, ownCloud, Synology, Koofr… hoặc PC/VPS của bạn chạy:\nrclone serve webdav . --addr :8080 --user ten --pass matkhau\n" +
            "Dữ liệu được GỘP, không bị ghi đè. Nên dùng https."
        hint.textSize = 12.5f
        val url = EditText(ctx)
        url.hint = "Địa chỉ WebDAV (https://...)"
        url.setSingleLine(true)
        url.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        url.setText(p.getString("sync_url", "") ?: "")
        val user = EditText(ctx)
        user.hint = "Tên đăng nhập"
        user.setSingleLine(true)
        user.setText(p.getString("sync_user", "") ?: "")
        val pass = EditText(ctx)
        pass.hint = "Mật khẩu (hoặc mật khẩu ứng dụng)"
        pass.setSingleLine(true)
        pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        pass.setText(p.getString("sync_pass", "") ?: "")
        val auto = CheckBox(ctx)
        auto.text = "Tự đồng bộ khi mở / rời app"
        auto.isChecked = p.getBoolean("sync_auto", true)
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0)
        box.addView(hint)
        box.addView(url)
        box.addView(user)
        box.addView(pass)
        box.addView(auto)
        val sv = ScrollView(ctx)
        sv.addView(box)
        AlertDialog.Builder(ctx).setTitle("Đồng bộ đám mây (WebDAV)")
            .setView(sv)
            .setPositiveButton("Lưu và đồng bộ") { _, _ ->
                val u = url.text.toString().trim()
                if (u.isEmpty()) { toast("Chưa nhập địa chỉ"); return@setPositiveButton }
                p.edit().putString("sync_url", u).putString("sync_user", user.text.toString().trim())
                    .putString("sync_pass", pass.text.toString()).putBoolean("sync_auto", auto.isChecked).apply()
                syncNow()
            }
            .setNeutralButton("Tắt đồng bộ") { _, _ ->
                p.edit().remove("sync_url").remove("sync_user").remove("sync_pass").remove("sync_last").apply()
                toast("Đã tắt đồng bộ đám mây")
            }
            .setNegativeButton("Hủy", null).show()
    }
}
