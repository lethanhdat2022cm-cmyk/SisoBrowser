package com.siso.browser

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Tải tệp ngay trong app: hỗ trợ http(s), data: và dữ liệu blob (đã đọc sang base64). Lưu vào Tải xuống/SisoBrowser. */
class Downloader(private val ctx: Context, private val toast: (String) -> Unit) {
    class Item(var name: String, var state: String, var uri: Uri?, var mime: String)

    val items = ArrayList<Item>()
    private val pool = Executors.newFixedThreadPool(3)
    private val ui = Handler(Looper.getMainLooper())
    private var nid = 4000
    private val chan = "siso_dl"

    init {
        if (Build.VERSION.SDK_INT >= 26) {
            (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .createNotificationChannel(NotificationChannel(chan, "Tải xuống", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun safe(n: String): String {
        val s = n.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trim('.')
        return if (s.isEmpty()) "tep_tai_ve" else s.take(120)
    }

    private fun isGeneric(m: String?): Boolean {
        val x = m?.substringBefore(';')?.trim()?.lowercase() ?: return true
        return x.isEmpty() || x == "application/octet-stream" || x == "binary/octet-stream" ||
            x == "application/force-download" || x == "application/x-download" || x == "application/download"
    }

    private fun extOf(n: String) = if (n.contains('.')) n.substringAfterLast('.').lowercase() else ""

    /**
     * Sửa tên và loại tệp khi máy chủ trả loại chung chung (octet-stream) làm tệp ra đuôi .bin.
     * Thứ tự suy đoán: loại tệp thật -> tham số ?mime= trong liên kết (googlevideo...) -> đuôi trong đường dẫn.
     * Trả về (tên mới, mime mới hoặc null nếu không đổi).
     */
    private fun betterName(name: String, mime: String?, url: String): Pair<String, String?> {
        val mt = MimeTypeMap.getSingleton()
        val m = mime?.substringBefore(';')?.trim()?.lowercase()
        val ext = extOf(name)
        if (ext.isNotEmpty() && ext != "bin" && ext.length <= 5) {
            val g = mt.getMimeTypeFromExtension(ext)
            return name to (if (isGeneric(m) && g != null) g else null)
        }
        var mm: String? = if (isGeneric(m)) null else m
        if (mm == null) {
            val q = try { Uri.parse(url).getQueryParameter("mime") } catch (e: Exception) { null }
            if (q != null && q.contains('/') && !isGeneric(q)) mm = q.lowercase()
        }
        if (mm == null) {
            val pe = extOf(try { Uri.parse(url).lastPathSegment ?: "" } catch (e: Exception) { "" })
            if (pe.isNotEmpty() && pe != "bin") mm = mt.getMimeTypeFromExtension(pe)
        }
        val e2 = if (mm != null) mt.getExtensionFromMimeType(mm) else null
        if (e2 == null) return name to null
        val base = if (ext == "bin") name.substringBeforeLast('.') else name
        return "$base.$e2" to mm
    }

    fun start(url: String, cd: String?, mime: String?, ua: String, cookie: String?, referer: String?, proxy: java.net.Proxy?) {
        val id = nid++
        val fixed0 = betterName(safe(URLUtil.guessFileName(url, cd, mime)), mime, url)
        val name0 = safe(fixed0.first)
        val it = Item(name0, "Đang tải…", null, fixed0.second ?: mime ?: "application/octet-stream")
        ui.post { items.add(0, it); toast("Đang tải: $name0") }
        pool.execute {
            try {
                if (url.startsWith("data:")) {
                    val comma = url.indexOf(',')
                    val head = url.substring(5, comma)
                    val body = url.substring(comma + 1)
                    val bytes = if (head.endsWith(";base64")) Base64.decode(body, Base64.DEFAULT) else Uri.decode(body).toByteArray()
                    val m = head.substringBefore(';').ifEmpty { it.mime }
                    saveBytes(it, bytes, m)
                } else {
                    fetch(it, url, ua, cookie, referer, proxy, id)
                }
            } catch (e: Exception) {
                finish(it, id, false, "Lỗi tải ${it.name}: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Dữ liệu blob do JS đọc rồi gửi sang dạng base64 */
    fun saveBase64(name: String?, mime: String?, b64: String) {
        val id = nid++
        val fixedB = betterName(safe(name?.takeIf { it.isNotBlank() } ?: URLUtil.guessFileName("", null, mime)), mime, "")
        val n = safe(fixedB.first)
        val it = Item(n, "Đang lưu…", null, fixedB.second ?: mime ?: "application/octet-stream")
        ui.post { items.add(0, it) }
        pool.execute {
            try { saveBytes(it, Base64.decode(b64, Base64.DEFAULT), it.mime); } catch (e: Exception) {
                finish(it, id, false, "Lỗi lưu ${it.name}: ${e.message}")
            }
        }
    }

    private fun fetch(it: Item, url0: String, ua: String, cookie: String?, referer: String?, proxy: java.net.Proxy?, id: Int) {
        var url = url0
        var conn: HttpURLConnection? = null
        for (hop in 0..7) {
            val u = URL(url)
            conn = (if (proxy != null) u.openConnection(proxy) else u.openConnection()) as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 20000
            conn.readTimeout = 30000
            conn.setRequestProperty("User-Agent", ua)
            if (!cookie.isNullOrEmpty()) conn.setRequestProperty("Cookie", cookie)
            if (!referer.isNullOrEmpty()) conn.setRequestProperty("Referer", referer)
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: break
                url = URL(u, loc).toString()
                conn.disconnect()
                continue
            }
            if (code !in 200..299) throw RuntimeException("máy chủ trả về $code")
            break
        }
        val c = conn ?: throw RuntimeException("không kết nối được")
        val total = c.contentLengthLong
        val cm = c.contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() }
        var m = if (cm != null && !isGeneric(cm)) cm else it.mime
        // Nếu tên chưa có đuôi thì thêm đuôi theo loại tệp
        c.getHeaderField("Content-Disposition")?.let { d ->
            val g = URLUtil.guessFileName(url, d, m)
            val n = safe(g)
            if (n.contains('.')) it.name = n
        }
        val fixed = betterName(it.name, m, url)
        it.name = safe(fixed.first)
        if (fixed.second != null) m = fixed.second!!
        val out = openOut(it, m)
        var done = 0L
        var last = 0L
        c.inputStream.use { ins -> out.first.use { os -> copy(ins, os) { n ->
            done += n
            if (System.currentTimeMillis() - last > 700) { last = System.currentTimeMillis(); progress(it, id, done, total) }
        } } }
        c.disconnect()
        commitDone(it, out.second, m)
        finish(it, id, true, "Đã tải xong: ${it.name}")
    }

    private fun copy(i: InputStream, o: OutputStream, step: (Int) -> Unit) {
        val buf = ByteArray(64 * 1024)
        while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n); step(n) }
        o.flush()
    }

    // ---- lưu tệp: Android 10+ qua MediaStore (không cần quyền), thấp hơn ghi thẳng vào thư mục Download
    private fun openOut(it: Item, mime: String): Pair<OutputStream, () -> Uri?> {
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues()
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, it.name)
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime)
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SisoBrowser")
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val u = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: throw RuntimeException("không tạo được tệp")
            val os = ctx.contentResolver.openOutputStream(u) ?: throw RuntimeException("không mở được tệp để ghi")
            return os to {
                val v = ContentValues(); v.put(MediaStore.MediaColumns.IS_PENDING, 0)
                ctx.contentResolver.update(u, v, null, null); u
            }
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SisoBrowser")
        dir.mkdirs()
        var f = File(dir, it.name)
        var k = 1
        while (f.exists()) { f = File(dir, it.name.substringBeforeLast('.', it.name) + " ($k)" + (if (it.name.contains('.')) "." + it.name.substringAfterLast('.') else "")); k++ }
        return f.outputStream() to {
            android.media.MediaScannerConnection.scanFile(ctx, arrayOf(f.absolutePath), null) { _, u -> it.uri = u }
            null
        }
    }

    private fun saveBytes(it: Item, bytes: ByteArray, mime: String) {
        val id = nid++
        val o = openOut(it, mime)
        o.first.use { os -> os.write(bytes) }
        commitDone(it, o.second, mime)
        finish(it, id, true, "Đã lưu: ${it.name}")
    }

    private fun commitDone(it: Item, commit: () -> Uri?, mime: String) { commit()?.let { u -> it.uri = u }; it.mime = mime }

    private fun nm() = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun progress(it: Item, id: Int, done: Long, total: Long) {
        val mb = done / 1048576.0
        ui.post { it.state = if (total > 0) "Đang tải… ${(done * 100 / total)}%" else String.format("Đang tải… %.1f MB", mb) }
        try {
            val b = NotificationCompat.Builder(ctx, chan).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(it.name).setOnlyAlertOnce(true).setOngoing(true)
            if (total > 0) b.setProgress(100, (done * 100 / total).toInt(), false) else b.setProgress(0, 0, true)
            nm().notify(id, b.build())
        } catch (e: Exception) { }
    }

    private fun finish(it: Item, id: Int, ok: Boolean, msg: String) {
        ui.post { it.state = if (ok) "Hoàn tất" else "Lỗi"; toast(msg) }
        try {
            val b = NotificationCompat.Builder(ctx, chan)
                .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(it.name).setContentText(if (ok) "Đã tải xong" else msg).setAutoCancel(true)
            it.uri?.let { u -> if (ok) b.setContentIntent(android.app.PendingIntent.getActivity(ctx, id, openIntent(u, it.mime), android.app.PendingIntent.FLAG_IMMUTABLE)) }
            nm().notify(id, b.build())
        } catch (e: Exception) { }
    }

    fun openIntent(u: Uri, mime: String) = Intent(Intent.ACTION_VIEW).setDataAndType(u, mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
}
