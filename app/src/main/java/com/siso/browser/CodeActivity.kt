package com.siso.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject
import android.graphics.Color
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File

/**
 * Trình code tích hợp (khung CodeQuest Playground) chạy trong WebView riêng.
 * Mở trống, hoặc nạp sẵn HTML của trang đang xem khi bấm nút ✐ ở thanh trên.
 */
class CodeActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FILE = "src_file"
        const val EXTRA_URL = "src_url"
        const val EXTRA_TITLE = "src_title"
        const val EXTRA_NAME = "src_name"
        const val RESULT_FILE = "out_file"
        const val RESULT_BASE = "out_base"
    }

    private lateinit var web: WebView
    private var curUri: Uri? = null
    private var fileName = ""

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.data?.let { u ->
            val got = readUri(u)
            if (got == null) android.widget.Toast.makeText(this, "Không đọc được tệp (cần tệp văn bản dưới 2 MB)", android.widget.Toast.LENGTH_LONG).show()
            else {
                curUri = u; fileName = got.second
                web.evaluateJavascript("CQ.openFile(${JSONObject.quote(got.second)},${JSONObject.quote(got.first)})", null)
            }
        }
    }

    /** Đọc tệp văn bản qua Uri; trả null nếu quá 2 MB hoặc là tệp nhị phân. */
    private fun readUri(u: Uri): Pair<String, String>? = try {
        var name = u.lastPathSegment?.substringAfterLast('/') ?: "tep.txt"
        contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        val bytes = contentResolver.openInputStream(u)!!.use { it.readBytes() }
        if (bytes.size > 2_000_000 || bytes.any { b -> b.toInt() == 0 }) null else Pair(String(bytes, Charsets.UTF_8), name)
    } catch (e: Exception) { null }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setBars(SisoTheme.dark(this))

        val srcFile = intent.getStringExtra(EXTRA_FILE)
        val srcUrl = intent.getStringExtra(EXTRA_URL) ?: ""
        val srcTitle = intent.getStringExtra(EXTRA_TITLE) ?: ""
        var source: String = try { if (srcFile != null) File(srcFile).readText() else "" } catch (e: Exception) { "" }
        fileName = intent.getStringExtra(EXTRA_NAME) ?: ""
        @Suppress("DEPRECATION")
        val inUri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> intent.data
            Intent.ACTION_SEND -> intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            else -> null
        }
        if (inUri != null) {
            readUri(inUri)?.let { source = it.first; fileName = it.second; curUri = inUri }
        } else if (intent.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { source = it; fileName = "ghi-chu.txt" }
        }

        web = WebView(this)
        web.setBackgroundColor(SisoTheme.bg(SisoTheme.dark(this)))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(v: WebView, url: String) {
                v.evaluateJavascript("window.CQ&&CQ.boot()", null)
            }
        }
        web.addJavascriptInterface(object {
            @JavascriptInterface fun source(): String = source
            @JavascriptInterface fun title(): String = srcTitle.ifBlank { "trang web" }
            @JavascriptInterface fun baseUrl(): String = srcUrl

            @JavascriptInterface fun copy(text: String): Boolean = try {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("code", text)); true
            } catch (e: Exception) { false }

            @JavascriptInterface fun paste(): String = try {
                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this@CodeActivity)?.toString() ?: ""
            } catch (e: Exception) { "" }

            @JavascriptInterface fun theme(dark: Boolean) { runOnUiThread { setBars(dark) } }

            @JavascriptInterface fun dark(): Boolean = SisoTheme.dark(this@CodeActivity)
            @JavascriptInterface fun accent(): String = SisoTheme.accentHex(this@CodeActivity)

            @JavascriptInterface fun fileName(): String = fileName

            @JavascriptInterface fun pickFile() {
                runOnUiThread {
                    picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
                }
            }

            /** Lưu đè tệp gốc nếu ghi được, không thì lưu mới vào Tải xuống/SisoBrowser. */
            @JavascriptInterface fun saveText(name: String, text: String): String {
                val bytes = text.toByteArray(Charsets.UTF_8)
                curUri?.let { u ->
                    try { contentResolver.openOutputStream(u, "wt")!!.use { it.write(bytes) }; return "Đã lưu vào tệp gốc" } catch (e: Exception) { }
                }
                return try {
                    val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    if (Build.VERSION.SDK_INT >= 29) {
                        val v = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, safe)
                            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                            put(MediaStore.Downloads.RELATIVE_PATH, "Download/SisoBrowser")
                        }
                        val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                        contentResolver.openOutputStream(u)!!.use { it.write(bytes) }
                    } else {
                        val d = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "SisoBrowser"); d.mkdirs()
                        File(d, safe).writeBytes(bytes)
                    }
                    "Đã lưu: Tải xuống/SisoBrowser"
                } catch (e: Exception) { "Không lưu được" }
            }

            // ---- Trợ lý AI ----
            @JavascriptInterface fun aiHasKey(): Boolean = Ai.hasKey(this@CodeActivity)
            @JavascriptInterface fun aiKeyDialog() { runOnUiThread { Ai.keyDialog(this@CodeActivity) } }
            @JavascriptInterface fun aiChat(id: Int, system: String, msgs: String) { runOnUiThread { Ai.bridgeChat(this@CodeActivity, web, id, system, msgs) } }

            @JavascriptInterface fun close() { runOnUiThread { finish() } }

            @JavascriptInterface fun openInTab(html: String, base: String) {
                runOnUiThread {
                    try {
                        val f = File(cacheDir, "code_out.html")
                        f.writeText(html)
                        setResult(RESULT_OK, Intent().putExtra(RESULT_FILE, f.absolutePath).putExtra(RESULT_BASE, base))
                        finish()
                    } catch (e: Exception) {
                        android.widget.Toast.makeText(this@CodeActivity, "Không mở được trong tab", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }, "Android")

        val box = FrameLayout(this)
        box.fitsSystemWindows = true
        box.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(box)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }   // code đã tự lưu trong localStorage
        })

        web.loadUrl("file:///android_asset/codequest.html")
    }

    private fun setBars(dark: Boolean) {
        val c = if (dark) 0xFF1D2130.toInt() else 0xFFEEF0F6.toInt()
        window.statusBarColor = c
        window.navigationBarColor = if (dark) 0xFF0F1117.toInt() else 0xFFF4F5F9.toInt()
        val ctl = WindowInsetsControllerCompat(window, window.decorView)
        ctl.isAppearanceLightStatusBars = !dark
        ctl.isAppearanceLightNavigationBars = !dark
        window.decorView.setBackgroundColor(if (dark) 0xFF0F1117.toInt() else Color.WHITE)
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
