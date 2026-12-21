package com.siso.browser

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.InputType
import android.view.Gravity
import android.webkit.CookieManager
import android.webkit.HttpAuthHandler
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Các tính năng bổ sung cho trình duyệt: hộp thoại JS (alert / confirm / prompt), xác thực HTTP,
 * cảnh báo chứng chỉ SSL, quyền của trang web (nhớ lựa chọn), userscript, thông tin trang, chụp màn hình.
 * Tách riêng khỏi MainActivity để dễ bảo trì.
 */
object WebExtras {

    private fun dp(ctx: Context, n: Int) = (n * ctx.resources.displayMetrics.density).toInt()

    private fun hostOf(url: String?): String =
        try { android.net.Uri.parse(url ?: "").host ?: "" } catch (e: Exception) { "" }

    // ------------------------------------------------------------------ hộp thoại JavaScript

    fun jsAlert(ctx: Context, url: String?, msg: String?, r: JsResult) {
        try {
            AlertDialog.Builder(ctx).setTitle(hostOf(url).ifBlank { "Thông báo" })
                .setMessage(msg ?: "")
                .setPositiveButton("OK") { _, _ -> r.confirm() }
                .setOnCancelListener { r.cancel() }
                .show()
        } catch (e: Exception) { r.cancel() }
    }

    fun jsConfirm(ctx: Context, url: String?, msg: String?, r: JsResult) {
        try {
            AlertDialog.Builder(ctx).setTitle(hostOf(url).ifBlank { "Xác nhận" })
                .setMessage(msg ?: "")
                .setPositiveButton("OK") { _, _ -> r.confirm() }
                .setNegativeButton("Hủy") { _, _ -> r.cancel() }
                .setOnCancelListener { r.cancel() }
                .show()
        } catch (e: Exception) { r.cancel() }
    }

    fun jsPrompt(ctx: Context, url: String?, msg: String?, def: String?, r: JsPromptResult) {
        try {
            val et = EditText(ctx)
            et.setText(def ?: "")
            et.setSingleLine(true)
            val box = LinearLayout(ctx)
            box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0)
            box.addView(et, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            AlertDialog.Builder(ctx).setTitle(hostOf(url).ifBlank { "Nhập" })
                .setMessage(msg ?: "")
                .setView(box)
                .setPositiveButton("OK") { _, _ -> r.confirm(et.text.toString()) }
                .setNegativeButton("Hủy") { _, _ -> r.cancel() }
                .setOnCancelListener { r.cancel() }
                .show()
        } catch (e: Exception) { r.cancel() }
    }

    // ------------------------------------------------------------------ xác thực HTTP / SSL

    fun httpAuth(ctx: Context, h: HttpAuthHandler, host: String?, realm: String?) {
        try {
            val user = EditText(ctx)
            user.hint = "Tên đăng nhập"
            user.setSingleLine(true)
            val pass = EditText(ctx)
            pass.hint = "Mật khẩu"
            pass.setSingleLine(true)
            pass.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            val box = LinearLayout(ctx)
            box.orientation = LinearLayout.VERTICAL
            box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0)
            box.addView(user)
            box.addView(pass)
            AlertDialog.Builder(ctx).setTitle("Đăng nhập ${host ?: ""}")
                .setMessage(realm ?: "")
                .setView(box)
                .setPositiveButton("Đăng nhập") { _, _ -> h.proceed(user.text.toString(), pass.text.toString()) }
                .setNegativeButton("Hủy") { _, _ -> h.cancel() }
                .setOnCancelListener { h.cancel() }
                .show()
        } catch (e: Exception) { h.cancel() }
    }

    fun sslError(ctx: Context, h: SslErrorHandler, e: SslError) {
        val why = when (e.primaryError) {
            SslError.SSL_EXPIRED -> "Chứng chỉ đã hết hạn."
            SslError.SSL_IDMISMATCH -> "Chứng chỉ không khớp với tên trang web."
            SslError.SSL_UNTRUSTED -> "Chứng chỉ do tổ chức không đáng tin cấp."
            SslError.SSL_NOTYETVALID -> "Chứng chỉ chưa có hiệu lực (kiểm tra giờ trên máy)."
            else -> "Chứng chỉ bảo mật không hợp lệ."
        }
        try {
            AlertDialog.Builder(ctx).setTitle("Kết nối không an toàn")
                .setMessage("${hostOf(e.url)}\n\n$why\n\nKẻ xấu có thể đọc hoặc sửa dữ liệu bạn gửi tới trang này. Không nên nhập mật khẩu hay thông tin thanh toán.")
                .setPositiveButton("Quay lại (an toàn)") { _, _ -> h.cancel() }
                .setNegativeButton("Vẫn tiếp tục") { _, _ -> h.proceed() }
                .setOnCancelListener { h.cancel() }
                .show()
        } catch (x: Exception) { h.cancel() }
    }

    // ------------------------------------------------------------------ quyền của trang web (nhớ lựa chọn)

    private const val PERM_KEY = "siteperms"

    private fun perms(p: SharedPreferences): JSONObject =
        try { JSONObject(p.getString(PERM_KEY, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    /** null = chưa có lựa chọn đã nhớ; true = luôn cho phép; false = luôn chặn. */
    fun savedPerm(p: SharedPreferences, host: String, kind: String): Boolean? {
        val o = perms(p)
        val k = "$host|$kind"
        return if (o.has(k)) o.optBoolean(k) else null
    }

    fun savePerm(p: SharedPreferences, host: String, kind: String, allow: Boolean) {
        val o = perms(p)
        o.put("$host|$kind", allow)
        p.edit().putString(PERM_KEY, o.toString()).apply()
    }

    /** Hỏi người dùng có cho trang [host] dùng [what] (vd "camera và micro") không. */
    fun askPermission(ctx: Context, host: String, what: String, canRemember: Boolean, result: (allow: Boolean, remember: Boolean) -> Unit) {
        try {
            val cb = CheckBox(ctx)
            cb.text = "Nhớ lựa chọn cho trang này"
            cb.isChecked = false
            val box = LinearLayout(ctx)
            box.setPadding(dp(ctx, 20), dp(ctx, 4), dp(ctx, 20), 0)
            if (canRemember) box.addView(cb)
            var done = false
            val d = AlertDialog.Builder(ctx).setTitle("Cho phép truy cập?")
                .setMessage("$host muốn dùng $what của bạn.")
                .setView(box)
                .setPositiveButton("Cho phép") { _, _ -> done = true; result(true, canRemember && cb.isChecked) }
                .setNegativeButton("Chặn") { _, _ -> done = true; result(false, canRemember && cb.isChecked) }
                .setOnCancelListener { if (!done) { done = true; result(false, false) } }
                .create()
            d.show()
        } catch (e: Exception) { result(false, false) }
    }

    /** Màn quản lý các quyền đã nhớ: chạm để xoá từng mục, hoặc xoá tất cả. */
    fun permissionsDialog(ctx: Context, p: SharedPreferences, toast: (String) -> Unit) {
        val o = perms(p)
        val keys = mutableListOf<String>()
        val iter = o.keys()
        while (iter.hasNext()) keys.add(iter.next())
        keys.sort()
        val b = AlertDialog.Builder(ctx).setTitle("Quyền của trang web")
        if (keys.isEmpty()) {
            b.setMessage("Chưa có lựa chọn nào được nhớ. Khi trang xin dùng camera, micro hoặc vị trí, bạn có thể tick \"Nhớ lựa chọn\".")
        } else {
            val labels = keys.map { k ->
                val host = k.substringBefore("|")
                val kind = when (k.substringAfter("|")) { "cam" -> "Camera"; "mic" -> "Micro"; "camic" -> "Camera + micro"; "geo" -> "Vị trí"; else -> k.substringAfter("|") }
                "$host\n$kind · ${if (o.optBoolean(k)) "Luôn cho phép" else "Luôn chặn"}"
            }.toTypedArray()
            b.setItems(labels) { _, i ->
                o.remove(keys[i])
                p.edit().putString(PERM_KEY, o.toString()).apply()
                toast("Đã xoá lựa chọn đã nhớ")
            }
            b.setNeutralButton("Xoá tất cả") { _, _ ->
                p.edit().remove(PERM_KEY).apply()
                toast("Đã xoá tất cả quyền đã nhớ")
            }
        }
        b.setNegativeButton("Đóng", null).show()
    }

    // ------------------------------------------------------------------ userscript (JS tự chạy theo trang)

    private const val SCRIPT_KEY = "userscripts"

    private fun scripts(p: SharedPreferences): JSONArray =
        try { JSONArray(p.getString(SCRIPT_KEY, "[]") ?: "[]") } catch (e: Exception) { JSONArray() }

    /** Trả về mã JS gộp của các userscript đang bật và khớp với [host]; null nếu không có. */
    fun scriptsFor(p: SharedPreferences, host: String): String? {
        val a = scripts(p)
        val sb = StringBuilder()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            if (!o.optBoolean("e", true)) continue
            val m = o.optString("m", "*").trim()
            val ok = m == "*" || m.isEmpty() || (host.isNotEmpty() && host.contains(m, ignoreCase = true))
            if (!ok) continue
            sb.append("try{").append(o.optString("j")).append("\n}catch(e){}\n")
        }
        return if (sb.isEmpty()) null else "(function(){$sb})();"
    }

    fun scriptsDialog(ctx: Context, p: SharedPreferences, currentHost: String?, toast: (String) -> Unit) {
        val a = scripts(p)
        val labels = ArrayList<String>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            labels.add("${if (o.optBoolean("e", true)) "● " else "○ "}${o.optString("n", "Script")}\nÁp dụng cho: ${o.optString("m", "*").ifBlank { "*" }}")
        }
        val b = AlertDialog.Builder(ctx).setTitle("Userscript (${a.length()})")
        if (labels.isEmpty()) b.setMessage("Userscript là đoạn JavaScript tự chạy sau khi trang tải xong, ví dụ để ẩn phần tử, đổi giao diện hoặc thêm nút. Bấm \"Thêm mới\" để tạo.")
        else b.setItems(labels.toTypedArray()) { _, i -> scriptMenu(ctx, p, i, currentHost, toast) }
        b.setPositiveButton("Thêm mới") { _, _ -> editScript(ctx, p, -1, currentHost, toast) }
        b.setNegativeButton("Đóng", null).show()
    }

    private fun scriptMenu(ctx: Context, p: SharedPreferences, idx: Int, host: String?, toast: (String) -> Unit) {
        val a = scripts(p)
        val o = a.optJSONObject(idx) ?: return
        val on = o.optBoolean("e", true)
        AlertDialog.Builder(ctx).setTitle(o.optString("n", "Script"))
            .setItems(arrayOf(if (on) "Tắt" else "Bật", "Sửa", "Xoá")) { _, w ->
                when (w) {
                    0 -> { o.put("e", !on); p.edit().putString(SCRIPT_KEY, a.toString()).apply(); toast(if (on) "Đã tắt" else "Đã bật (áp dụng khi tải lại trang)") }
                    1 -> editScript(ctx, p, idx, host, toast)
                    2 -> {
                        val n = JSONArray()
                        for (i in 0 until a.length()) if (i != idx) n.put(a.get(i))
                        p.edit().putString(SCRIPT_KEY, n.toString()).apply()
                        toast("Đã xoá userscript")
                    }
                    else -> { }
                }
            }.setNegativeButton("Đóng", null).show()
    }

    private fun editScript(ctx: Context, p: SharedPreferences, idx: Int, host: String?, toast: (String) -> Unit) {
        val a = scripts(p)
        val old = if (idx >= 0) a.optJSONObject(idx) else null
        val name = EditText(ctx)
        name.hint = "Tên"
        name.setSingleLine(true)
        name.setText(old?.optString("n") ?: "")
        val match = EditText(ctx)
        match.hint = "Tên miền chứa (vd youtube.com), * = mọi trang"
        match.setSingleLine(true)
        match.setText(old?.optString("m") ?: (host ?: "*"))
        val code = EditText(ctx)
        code.hint = "// mã JavaScript\ndocument.body.style.background = '#111';"
        code.minLines = 6
        code.gravity = Gravity.TOP
        code.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        code.typeface = android.graphics.Typeface.MONOSPACE
        code.setText(old?.optString("j") ?: "")
        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(ctx, 20), dp(ctx, 8), dp(ctx, 20), 0)
        box.addView(name)
        box.addView(match)
        box.addView(code)
        val sv = ScrollView(ctx)
        sv.addView(box)
        AlertDialog.Builder(ctx).setTitle(if (idx >= 0) "Sửa userscript" else "Userscript mới")
            .setView(sv)
            .setPositiveButton("Lưu") { _, _ ->
                val o = JSONObject()
                o.put("n", name.text.toString().ifBlank { "Script" })
                o.put("m", match.text.toString().ifBlank { "*" })
                o.put("j", code.text.toString())
                o.put("e", old?.optBoolean("e", true) ?: true)
                if (idx >= 0) a.put(idx, o) else a.put(o)
                p.edit().putString(SCRIPT_KEY, a.toString()).apply()
                toast("Đã lưu (áp dụng khi tải lại trang)")
            }
            .setNegativeButton("Hủy", null).show()
    }

    // ------------------------------------------------------------------ thông tin trang

    fun pageInfo(ctx: Context, web: WebView, url: String, title: String, blocked: Int, desktop: Boolean, toast: (String) -> Unit, copy: (String) -> Unit) {
        val host = hostOf(url)
        val sb = StringBuilder()
        sb.append(title.ifBlank { url }).append("\n\n").append(url).append("\n\n")
        val secure = url.startsWith("https://")
        sb.append("Kết nối: ").append(if (secure) "Mã hoá (HTTPS)" else if (url.startsWith("http://")) "KHÔNG mã hoá (HTTP)" else "Trang nội bộ").append('\n')
        if (secure) {
            try {
                val c: SslCertificate? = web.certificate
                if (c != null) {
                    sb.append("Cấp cho: ").append(c.issuedTo?.cName ?: "?").append('\n')
                    sb.append("Cấp bởi: ").append(c.issuedBy?.cName ?: c.issuedBy?.oName ?: "?").append('\n')
                    sb.append("Hết hạn: ").append(c.validNotAfter ?: "?").append('\n')
                }
            } catch (e: Exception) { }
        }
        val cookies = try { CookieManager.getInstance().getCookie(url) } catch (e: Exception) { null }
        val n = if (cookies.isNullOrBlank()) 0 else cookies.split(";").size
        sb.append("Cookie của trang: ").append(n).append('\n')
        sb.append("Chế độ: ").append(if (desktop) "Bản máy tính" else "Bản điện thoại").append('\n')
        sb.append("Đã chặn trong phiên: ").append(blocked).append(" quảng cáo / theo dõi")
        AlertDialog.Builder(ctx).setTitle("Thông tin trang")
            .setMessage(sb.toString())
            .setPositiveButton("Sao chép địa chỉ") { _, _ -> copy(url) }
            .setNeutralButton("Xoá dữ liệu trang này") { _, _ -> clearSite(url, toast) }
            .setNegativeButton("Đóng", null).show()
    }

    /** Xoá cookie và bộ nhớ cục bộ của một trang web. */
    fun clearSite(url: String, toast: (String) -> Unit) {
        try {
            val cm = CookieManager.getInstance()
            val raw = cm.getCookie(url)
            if (!raw.isNullOrBlank()) {
                raw.split(";").forEach { part ->
                    val name = part.substringBefore("=").trim()
                    if (name.isNotEmpty()) cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                }
                cm.flush()
            }
            val u = android.net.Uri.parse(url)
            val origin = "${u.scheme}://${u.host}" + (if (u.port != -1) ":${u.port}" else "")
            WebStorage.getInstance().deleteOrigin(origin)
            toast("Đã xoá dữ liệu của ${u.host}")
        } catch (e: Exception) { toast("Không xoá được dữ liệu trang") }
    }

    // ------------------------------------------------------------------ chụp màn hình

    /** Chụp vùng trang đang hiển thị, lưu vào Ảnh/SisoBrowser. Trả về thông báo kết quả. */
    fun screenshot(ctx: Context, web: WebView): String {
        return try {
            val w = web.width
            val h = web.height
            if (w <= 0 || h <= 0) return "Chưa chụp được: trang chưa hiển thị"
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            web.draw(Canvas(bmp))
            val name = "Siso_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.Images.Media.DISPLAY_NAME, name)
                cv.put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                cv.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SisoBrowser")
                val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv)
                    ?: return "Không lưu được ảnh chụp"
                ctx.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                "Đã lưu ảnh chụp vào Ảnh/SisoBrowser"
            } else {
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "SisoBrowser")
                dir.mkdirs()
                File(dir, name).outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                "Đã lưu ảnh chụp: ${dir.absolutePath}"
            }
        } catch (e: Exception) { "Không chụp được màn hình" }
    }

    // ------------------------------------------------------------------ HTTPS-only

    private val IPV4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /** Nâng http:// lên https:// cho tên miền công cộng (bỏ qua localhost, IP, cổng riêng). */
    fun upgradeHttps(url: String): String {
        if (!url.startsWith("http://")) return url
        return try {
            val u = android.net.Uri.parse(url)
            val h = u.host ?: return url
            if (u.port != -1 || h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || IPV4.matches(h) || !h.contains('.')) url
            else u.buildUpon().scheme("https").build().toString()
        } catch (e: Exception) { url }
    }
}
