package com.siso.browser

import android.annotation.SuppressLint
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.UserHandle
import android.os.UserManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/**
 * SISO OS chạy trong WebView, dùng khung HTML assets/siso-os.html.
 *  - PC: bản máy tính (giao diện desktop đầy đủ), chỉ mở trong app, KHÔNG có kích hoạt launcher.
 *  - PE: bản điện thoại, là launcher thật: có ngăn ứng dụng của máy và nút kích hoạt launcher.
 * Mục HOME (alias OsHome) mặc định tắt; chỉ được bật khi người dùng bấm kích hoạt ở PE.
 */
class OsActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_MODE = "mode"          // "pc" | "pe"
        const val HOME_ALIAS = "com.siso.browser.OsHome"
    }

    private lateinit var web: WebView
    private var pe = false
    private var asHome = false
    private val iconCache: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()      // gói -> icon base64, tránh vẽ lại mỗi lần
    private val ui = Handler(Looper.getMainLooper())
    private val pkgRefresh = Runnable { refresh() }
    private var laCallback: LauncherApps.Callback? = null
    private val la by lazy { getSystemService(LauncherApps::class.java) }
    private val um by lazy { getSystemService(UserManager::class.java) }
    private val prefs by lazy { getSharedPreferences("siso_os", MODE_PRIVATE) }

    private val homeResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asHome = intent.hasCategory(Intent.CATEGORY_HOME)
        pe = asHome || intent.getStringExtra(EXTRA_MODE) == "pe"
        if (!pe) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

        window.statusBarColor = 0xFF0C0F14.toInt()
        window.navigationBarColor = 0xFF0C0F14.toInt()
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false; isAppearanceLightNavigationBars = false
        }

        web = WebView(this)
        web.setBackgroundColor(0xFF0C0F14.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.setSupportMultipleWindows(true)
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "http" || u.scheme == "https") { openOutside(u.toString()); return true }
                return false
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            // window.open(...) trong trang: mở bằng trình duyệt của máy
            override fun onCreateWindow(v: WebView, d: Boolean, g: Boolean, m: Message): Boolean {
                val tmp = WebView(this@OsActivity)
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(w: WebView, r: WebResourceRequest): Boolean {
                        openOutside(r.url.toString()); w.destroy(); return true
                    }
                }
                (m.obj as WebView.WebViewTransport).webView = tmp
                m.sendToTarget()
                return true
            }
        }
        web.addJavascriptInterface(Bridge(), "SisoNative")

        val box = FrameLayout(this)
        box.fitsSystemWindows = true
        box.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(box)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back đóng cửa sổ trên cùng trong SISO OS trước; hết cửa sổ mới tính tới thoát
                web.evaluateJavascript("window.SisoBack?SisoBack():false") { r ->
                    if (r != "true" && !asHome) finish()   // launcher thật: Back không bao giờ thoát
                }
            }
        })

        web.loadUrl("file:///android_asset/siso-os.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newHome = intent.hasCategory(Intent.CATEGORY_HOME)
        val newPe = newHome || intent.getStringExtra(EXTRA_MODE) == "pe"
        if (newPe != pe) { recreate(); return }   // đổi PC <-> PE: dựng lại để đúng hướng màn hình và giao diện
        asHome = newHome || (asHome && !intent.hasExtra(EXTRA_MODE))   // bấm Home: cập nhật cờ launcher, giữ nguyên màn hình
    }

    override fun onStart() {
        super.onStart()
        if (!pe || laCallback != null) return
        // theo dõi cài / gỡ / cập nhật app ở cả hồ sơ chính và hồ sơ công việc
        val cb = object : LauncherApps.Callback() {
            private fun changed(pkg: String?) {
                if (pkg != null) iconCache.keys.removeIf { it.startsWith("$pkg/") }
                ui.removeCallbacks(pkgRefresh); ui.postDelayed(pkgRefresh, 600)   // gom nhiều sự kiện liên tiếp
            }
            override fun onPackageRemoved(packageName: String?, user: UserHandle?) = changed(packageName)
            override fun onPackageAdded(packageName: String?, user: UserHandle?) = changed(packageName)
            override fun onPackageChanged(packageName: String?, user: UserHandle?) = changed(packageName)
            override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = changed(null)
            override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = changed(null)
        }
        try { la.registerCallback(cb, ui); laCallback = cb } catch (e: Exception) {}
    }

    override fun onStop() {
        laCallback?.let { try { la.unregisterCallback(it) } catch (e: Exception) {} }
        laCallback = null
        ui.removeCallbacks(pkgRefresh)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        if (pe) refresh()
    }

    private fun openOutside(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    private fun isHome(): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val r = packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == packageName
    }

    private fun setHomeAlias(on: Boolean) {
        packageManager.setComponentEnabledSetting(
            ComponentName(this, HOME_ALIAS),
            if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    /** Không còn là màn hình chính thì tắt mục HOME, để launcher chỉ hiện khi người dùng thật sự kích hoạt ở PE. */
    private fun refresh() {
        if (!isHome() && !asHome) setHomeAlias(false)
        if (::web.isInitialized) web.evaluateJavascript("window.SisoRefresh&&SisoRefresh()", null)
    }

    private fun toBase64Icon(d: android.graphics.drawable.Drawable): String {
        val s = 96
        val bm = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, s, s); d.draw(Canvas(bm))
        val o = ByteArrayOutputStream()
        bm.compress(Bitmap.CompressFormat.PNG, 100, o)
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP)
    }

    private inner class Bridge {
        @JavascriptInterface fun mode(): String = if (pe) "pe" else "pc"

        @JavascriptInterface fun apps(): String {
            if (!pe) return "[]"
            val arr = JSONArray()
            try {
                val mainSerial = um.getSerialNumberForUser(android.os.Process.myUserHandle())
                val rows = ArrayList<Pair<String, JSONObject>>()
                for (user in um.userProfiles) {
                    val serial = um.getSerialNumberForUser(user)
                    for (a in la.getActivityList(null, user)) {
                        val pkg = a.componentName.packageName
                        val cls = a.componentName.className
                        val key = "$pkg/$cls|$serial"
                        val icon = iconCache.getOrPut("$pkg/$cls|$serial") {
                            try { toBase64Icon(a.getBadgedIcon(0)) } catch (e: Exception) { "" }
                        }
                        val label = a.label.toString()
                        rows.add(label.lowercase() to JSONObject()
                            .put("k", key).put("p", pkg).put("c", cls).put("u", serial)
                            .put("w", serial != mainSerial).put("n", label).put("i", icon))
                    }
                }
                rows.sortedBy { it.first }.forEach { arr.put(it.second) }
                return arr.toString()
            } catch (e: Exception) { /* LauncherApps không dùng được: quay về cách cũ, chỉ hồ sơ chính */ }
            val pm = packageManager
            val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(q, 0)
                .sortedBy { it.loadLabel(pm).toString().lowercase() }
                .forEach {
                    val pkg = it.activityInfo.packageName
                    val cls = it.activityInfo.name
                    arr.put(JSONObject()
                        .put("k", "$pkg/$cls|0").put("p", pkg).put("c", cls).put("u", 0).put("w", false)
                        .put("n", it.loadLabel(pm).toString())
                        .put("i", iconCache.getOrPut("$pkg/$cls|0") {
                            try { toBase64Icon(it.loadIcon(pm)) } catch (e: Exception) { "" } }))
                }
            return arr.toString()
        }

        /** Mở đúng activity (hỗ trợ cả app trong hồ sơ công việc). */
        @JavascriptInterface fun launchApp(pkg: String, cls: String, serial: Long): Boolean {
            if (!pe) return false
            runOnUiThread {
                try {
                    val u = um.getUserForSerialNumber(serial) ?: android.os.Process.myUserHandle()
                    la.startMainActivity(ComponentName(pkg, cls), u, null, null)
                } catch (e: Exception) {
                    try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e2: Exception) {}
                }
            }
            return true
        }

        @JavascriptInterface fun info(pkg: String, cls: String, serial: Long) {
            if (!pe) return
            runOnUiThread {
                try {
                    val u = um.getUserForSerialNumber(serial) ?: android.os.Process.myUserHandle()
                    la.startAppDetailsActivity(ComponentName(pkg, cls), u, null, null)
                } catch (e: Exception) {
                    try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) {}
                }
            }
        }

        /** Gỡ cài đặt: hệ thống tự hiện hộp xác nhận; danh sách sẽ tự làm mới nhờ LauncherApps.Callback. */
        @JavascriptInterface fun uninstall(pkg: String) {
            if (!pe) return
            runOnUiThread {
                try { startActivity(Intent(Intent.ACTION_DELETE, android.net.Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
            }
        }

        /** Shortcut của app (nhấn giữ icon): chỉ có khi SISO OS đang là launcher mặc định. */
        @SuppressLint("NewApi")
        @JavascriptInterface fun shortcuts(pkg: String, serial: Long): String {
            val arr = JSONArray()
            if (!pe || Build.VERSION.SDK_INT < 25) return arr.toString()
            try {
                if (!la.hasShortcutHostPermission()) return arr.toString()
                val u = um.getUserForSerialNumber(serial) ?: return arr.toString()
                val q = LauncherApps.ShortcutQuery().setPackage(pkg).setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                    LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
                la.getShortcuts(q, u)?.filter { it.isEnabled }?.take(4)?.forEach {
                    arr.put(JSONObject().put("id", it.id).put("n", (it.shortLabel ?: it.id).toString()))
                }
            } catch (e: Exception) {}
            return arr.toString()
        }

        @SuppressLint("NewApi")
        @JavascriptInterface fun startShortcut(pkg: String, id: String, serial: Long) {
            if (!pe || Build.VERSION.SDK_INT < 25) return
            runOnUiThread {
                try {
                    val u = um.getUserForSerialNumber(serial) ?: return@runOnUiThread
                    la.startShortcut(pkg, id, null, null, u)
                } catch (e: Exception) {}
            }
        }

        /** App ghim, lưu JSON {s: Start, t: thanh tác vụ, d: màn hình nền}, mỗi mục là khoá "gói/lớp|hồ sơ". */
        @JavascriptInterface fun pins(): String = prefs.getString("pins", "[]") ?: "[]"
        @JavascriptInterface fun setPins(json: String) {
            try { org.json.JSONTokener(json).nextValue() as? JSONObject ?: JSONArray(json); prefs.edit().putString("pins", json).apply() } catch (e: Exception) {}
        }

        @JavascriptInterface fun launch(pkg: String): Boolean {
            if (!pe) return false
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            runOnUiThread { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            return true
        }

        @JavascriptInterface fun isHome(): Boolean = pe && this@OsActivity.isHome()

        @JavascriptInterface fun activate() {
            if (!pe) return                       // PC không có launcher
            runOnUiThread {
                setHomeAlias(true)
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val rm = getSystemService(RoleManager::class.java)
                        if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                            homeResult.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME)); return@runOnUiThread
                        }
                    }
                    homeResult.launch(Intent(Settings.ACTION_HOME_SETTINGS))
                } catch (e: Exception) {
                    try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e: Exception) {}
                }
            }
        }

        @JavascriptInterface fun deactivate() {
            if (!pe) return
            runOnUiThread {
                try { homeResult.launch(Intent(Settings.ACTION_HOME_SETTINGS)) }
                catch (e: Exception) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e: Exception) {} }
            }
        }
    }

    override fun onDestroy() {
        web.destroy()
        super.onDestroy()
    }
}
