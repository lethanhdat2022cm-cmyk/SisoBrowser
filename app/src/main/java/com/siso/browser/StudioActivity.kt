package com.siso.browser

import android.annotation.SuppressLint
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import java.io.File

/**
 * Siso Studio: môi trường đồ họa tích hợp (vẽ 2D nhiều lớp, vector, thiết kế giao diện,
 * đa phương tiện, 3D). Chạy offline trong WebView, dùng chung một thư viện tài nguyên.
 */
class StudioActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var chooser: ValueCallback<Array<Uri>>? = null
    private val pick = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        chooser?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        chooser = null
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SisoTheme.applyBars(this, SisoTheme.dark(this))

        web = WebView(this)
        web.setBackgroundColor(SisoTheme.bg(SisoTheme.dark(this)))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(w: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                chooser?.onReceiveValue(null)
                chooser = cb
                try { pick.launch(p.createIntent()) } catch (e: Exception) { chooser = null; cb.onReceiveValue(null) }
                return true
            }
        }
        web.addJavascriptInterface(object {
            // ---- Trợ lý AI ----
            @JavascriptInterface fun aiHasKey(): Boolean = Ai.hasKey(this@StudioActivity)
            @JavascriptInterface fun aiKeyDialog() { runOnUiThread { Ai.keyDialog(this@StudioActivity) } }
            @JavascriptInterface fun aiChat(id: Int, system: String, msgs: String) { runOnUiThread { Ai.bridgeChat(this@StudioActivity, web, id, system, msgs) } }

            @JavascriptInterface fun dark(): Boolean = SisoTheme.dark(this@StudioActivity)
            @JavascriptInterface fun accent(): String = SisoTheme.accentHex(this@StudioActivity)

            /** Lưu tệp (data URL) vào Tải xuống/SisoBrowser (Android 10+); máy cũ hơn lưu vào thư mục riêng của app. */
            @JavascriptInterface fun save(name: String, dataUrl: String): Boolean = try {
                val bytes = Base64.decode(dataUrl.substringAfter(","), Base64.DEFAULT)
                val mime = dataUrl.substringAfter("data:").substringBefore(";")
                val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                if (Build.VERSION.SDK_INT >= 29) {
                    val v = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, safe)
                        put(MediaStore.Downloads.MIME_TYPE, mime)
                        put(MediaStore.Downloads.RELATIVE_PATH, "Download/SisoBrowser")
                    }
                    val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
                    contentResolver.openOutputStream(u)!!.use { it.write(bytes) }
                } else {
                    val d = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "SisoBrowser")
                    d.mkdirs()
                    File(d, safe).writeBytes(bytes)
                }
                true
            } catch (e: Exception) { false }

            /** Mở nội dung (SVG / HTML / OBJ) trong Trình code để sửa mã. */
            @JavascriptInterface fun editCode(name: String, text: String) {
                runOnUiThread {
                    try {
                        val f = File(cacheDir, "studio_" + name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                        f.writeText(text)
                        startActivity(android.content.Intent(this@StudioActivity, CodeActivity::class.java)
                            .putExtra(CodeActivity.EXTRA_FILE, f.absolutePath)
                            .putExtra(CodeActivity.EXTRA_NAME, name)
                            .putExtra(CodeActivity.EXTRA_TITLE, name))
                    } catch (e: Exception) { }
                }
            }

            @JavascriptInterface fun close() { runOnUiThread { finish() } }
        }, "Android")

        val box = FrameLayout(this)
        box.fitsSystemWindows = true
        box.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(box)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { finish() }
        })
        web.loadUrl("file:///android_asset/studio.html")
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
