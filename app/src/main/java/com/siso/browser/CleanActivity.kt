package com.siso.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import java.security.MessageDigest

/** Dọn rác: tìm APK cũ, tệp lớn, tệp trùng. Chỉ xóa những tệp người dùng tự tích và xác nhận. */
class CleanActivity : Activity() {
    private lateinit var list: LinearLayout
    private val picked = LinkedHashSet<File>()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(36, 36, 36, 36) }
        setContentView(ScrollView(this).apply { setBackgroundColor(0xFF0F1220.toInt()); fitsSystemWindows = true; addView(list) })
    }

    override fun onResume() {
        super.onResume()
        scan()
    }

    private fun allowed() = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun text(s: String, size: Float = 14f) = list.addView(TextView(this).apply {
        text = s; textSize = size; setTextColor(0xFFF2F4FA.toInt()); setPadding(0, 16, 0, 8)
    })

    private fun button(s: String, on: () -> Unit) = list.addView(Button(this).apply { text = s; isAllCaps = false; setOnClickListener { on() } })

    private fun scan() {
        list.removeAllViews()
        picked.clear()
        if (!allowed()) {
            text("Cần quyền truy cập tệp để tìm tệp thừa.")
            button("Cấp quyền") {
                if (Build.VERSION.SDK_INT >= 30) startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
                else requestPermissions(arrayOf(android.Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
            }
            return
        }
        text("Đang quét…")
        Thread {
            val root = Environment.getExternalStorageDirectory()
            val files = root.walkTopDown()
                .onEnter { it.path != File(root, "Android").path && !it.name.startsWith(".") }
                .filter { it.isFile }
                .toList()
            val apk = files.filter { it.extension.equals("apk", true) }
            val big = files.filter { it.length() >= 50L * 1024 * 1024 }.sortedByDescending { it.length() }.take(30)
            // trùng = cùng kích thước VÀ cùng mã băm toàn bộ nội dung; giữ lại bản cũ nhất
            val dup = files.filter { it.length() >= 1024 * 1024 }
                .groupBy { it.length() }.values.filter { it.size > 1 }
                .flatMap { g -> g.groupBy { hash(it) }.filterKeys { it != null }.values }
                .filter { it.size > 1 }
                .flatMap { g -> g.sortedBy { it.lastModified() }.drop(1) }
            runOnUiThread { if (!isDestroyed) show(listOf("Tệp APK cài đặt" to apk, "Bản trùng (đã chừa lại bản cũ nhất)" to dup, "Tệp lớn trên 50 MB" to big)) }
        }.start()
    }

    private fun hash(f: File): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(65536)
            while (true) { val n = i.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (e: Exception) { null }

    private fun mb(n: Long) = "%.1f MB".format(n / 1048576.0)

    private fun show(groups: List<Pair<String, List<File>>>) {
        list.removeAllViews()
        val shown = HashSet<File>()
        for ((title, files) in groups) {
            val fresh = files.filter { shown.add(it) }
            text("$title: ${fresh.size} tệp, ${mb(fresh.sumOf { it.length() })}", 17f)
            for (f in fresh) list.addView(CheckBox(this).apply {
                text = "${f.name}  (${mb(f.length())})\n${f.parent}"
                textSize = 13f
                setTextColor(0xFFD5DAEA.toInt())
                setOnCheckedChangeListener { _, on -> if (on) picked.add(f) else picked.remove(f) }
            })
        }
        button("Xóa các tệp đã chọn") { confirm() }
    }

    private fun confirm() {
        if (picked.isEmpty()) return
        AlertDialog.Builder(this)
            .setTitle("Xóa ${picked.size} tệp (${mb(picked.sumOf { it.length() })})?")
            .setMessage("Xóa hẳn, không lấy lại được.")
            .setPositiveButton("Xóa") { _, _ -> picked.forEach { it.delete() }; scan() }
            .setNegativeButton("Hủy", null)
            .show()
    }
}
