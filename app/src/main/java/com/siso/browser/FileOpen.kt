package com.siso.browser

import android.app.Activity
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/** Cách mở tệp dùng chung cho cửa sổ Tệp và Quản lý tệp. */
object FileOpen {
    private val CODE = setOf("txt","md","json","xml","html","htm","css","js","mjs","ts","tsx","jsx","kt","kts","java","py","log","csv",
        "ini","yml","yaml","sh","gradle","properties","c","cpp","h","hpp","cs","go","rs","php","sql","toml","conf","cfg","bat","lua","rb","swift","vue","srt","vtt")

    private fun intent(a: Activity, f: File, action: String): Intent {
        val uri = FileProvider.getUriForFile(a, a.packageName + ".fileprovider", f)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase())
            ?: if (f.extension.lowercase() == "apk") "application/vnd.android.package-archive" else "*/*"
        return Intent(action).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    private fun start(a: Activity, i: Intent) {
        try { a.startActivity(i) } catch (e: Exception) { Toast.makeText(a, "Không có ứng dụng nào mở được tệp này", Toast.LENGTH_LONG).show() }
    }
    /** Mở dạng cơ bản ngay trong SISO: ảnh, video, nhạc, mã/văn bản. */
    fun view(a: Activity, f: File) {
        val ext = f.extension.lowercase()
        when {
            ViewerActivity.kind(ext) != null -> start(a, Intent(a, ViewerActivity::class.java).putExtra(ViewerActivity.EXTRA, f.path))
            ext in CODE -> start(a, intent(a, f, Intent.ACTION_EDIT).setClass(a, CodeActivity::class.java)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            else -> start(a, intent(a, f, Intent.ACTION_VIEW))
        }
    }
    fun openWith(a: Activity, f: File) = start(a, Intent.createChooser(intent(a, f, Intent.ACTION_VIEW), "Mở bằng"))
    /** Kích hoạt: cài APK, chạy trang HTML, tệp khác giao cho hệ thống. */
    fun activate(a: Activity, f: File) {
        val i = intent(a, f, Intent.ACTION_VIEW)
        if (f.extension.lowercase() in setOf("html", "htm")) {
            try { a.startActivity(Intent(i).setPackage(a.packageName)); return } catch (e: Exception) { }
        }
        start(a, i)
    }
}
