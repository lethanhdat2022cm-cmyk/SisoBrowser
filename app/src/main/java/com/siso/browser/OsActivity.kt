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
        @Volatile var liveMode: String? = null   // chế độ đang mở, để mở lại đúng khi bấm tổ hợp phím âm lượng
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

    // true khi người dùng vừa bấm "Kích hoạt launcher": sau khi quay lại mà vẫn chưa là màn hình chính thì hiện hướng dẫn thủ công
    private var wantHome = false
    private val homeResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        refresh()
        if (wantHome) {
            wantHome = false
            ui.postDelayed({ if (!isFinishing && !isHome()) showHomeHelp() }, 500)
        }
    }

    // Chọn ảnh / video làm hình nền: <input type="file"> trong trang cần hộp chọn tệp của hệ thống
    private var fileCb: android.webkit.ValueCallback<Array<android.net.Uri>>? = null
    private val fileResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val data = r.data
        val uris: Array<android.net.Uri>? = if (r.resultCode == RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip != null) Array(clip.itemCount) { clip.getItemAt(it).uri }
            else data.data?.let { arrayOf(it) }
        } else null
        fileCb?.onReceiveValue(uris); fileCb = null
    }

    /** Bật/tắt dùng hình nền hệ thống làm nền launcher (cửa sổ trong suốt, hình nền máy hiện phía sau). */
    private fun applySysWallpaper(on: Boolean) {
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if (on) android.graphics.Color.TRANSPARENT else 0xFFEEF2FF.toInt()))
        web.setBackgroundColor(if (on) android.graphics.Color.TRANSPARENT else 0xFFEEF2FF.toInt())
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        asHome = intent.hasCategory(Intent.CATEGORY_HOME)
        pe = asHome || intent.getStringExtra(EXTRA_MODE) == "pe"
        liveMode = if (pe) "pe" else "pc"
        applyOrientation()
        if (prefs.getBoolean("keepon", false)) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        // Toàn màn hình thật sự: vẽ tràn qua tai thỏ / viền, ẩn thanh trạng thái và thanh điều hướng (Back, Home, Recent)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30)
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        hideSystemBars()

        web = WebView(this)
        web.setBackgroundColor(0xFFEEF2FF.toInt())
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
            override fun onShowFileChooser(v: WebView, cb: android.webkit.ValueCallback<Array<android.net.Uri>>, p: WebChromeClient.FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { fileResult.launch(p.createIntent()); true } catch (e: Exception) { fileCb = null; cb.onReceiveValue(null); false }
            }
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
        box.addView(web, FrameLayout.LayoutParams(-1, -1))
        // Toàn màn hình: không chừa lề. Tắt toàn màn hình: chừa chỗ cho thanh hệ thống và tai thỏ.
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(box) { v, ins ->
            if (fullscreen()) v.setPadding(0, 0, 0, 0)
            else {
                val b = ins.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            }
            ins
        }
        setContentView(box)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back đóng cửa sổ trên cùng trong SISO OS trước; hết cửa sổ mới tính tới thoát
                web.evaluateJavascript("window.SisoBack?SisoBack():false") { r ->
                    if (r != "true" && !asHome) finish()   // launcher thật: Back không bao giờ thoát
                }
            }
        })

        if (prefs.getBoolean("syswp", false)) applySysWallpaper(true)
        if (pe) prewarmIcons()
        web.loadUrl("file:///android_asset/siso-os.html")
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newHome = intent.hasCategory(Intent.CATEGORY_HOME)
        val newPe = newHome || intent.getStringExtra(EXTRA_MODE) == "pe"
        if (newPe != pe) { recreate(); return }   // đổi PC <-> PE: dựng lại để đúng hướng màn hình và giao diện
        asHome = newHome || (asHome && !intent.hasExtra(EXTRA_MODE))   // bấm Home: cập nhật cờ launcher, giữ nguyên màn hình
        if (intent.getBooleanExtra("show_tb", false)) {
            // bấm Tăng + Giảm âm lượng: đảm bảo thanh tác vụ hiện rõ và trượt lên
            web.evaluateJavascript("(function(){var t=document.getElementById('tb');if(!t)return;t.style.display='';t.style.visibility='visible';t.style.animation='none';void t.offsetWidth;t.style.animation='tbup .7s cubic-bezier(.2,.8,.2,1)'})()", null)
        }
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

    private fun fullscreen() = prefs.getBoolean("fs", true)

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (fullscreen()) hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            else show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        if (::web.isInitialized) (web.parent as? View)?.requestApplyInsets()
    }

    /** Hướng màn hình theo cài đặt Launcher: "" = mặc định (PC ngang, PE theo máy), "auto", "land", "port". */
    private fun applyOrientation() {
        val o = prefs.getString("ori", "") ?: ""
        requestedOrientation = when (o) {
            "land" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            "port" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            "auto" -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            else -> if (!pe) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (pe) refresh()
    }

    private fun openOutside(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    /** Mở Siso Browser (tab cũ vẫn giữ nguyên vì MainActivity là singleTask). */
    private fun openBrowser() {
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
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

    /** Làm mới giao diện. Mục HOME luôn bật nên SISO OS PE luôn có trong danh sách "Ứng dụng màn hình chính" của hệ thống;
     *  trước đây mục này bị tắt đúng lúc hộp thoại chọn launcher đang mở nên không đặt được. */
    private fun refresh() {
        if (::web.isInitialized) web.evaluateJavascript("window.SisoRefresh&&SisoRefresh()", null)
    }

    /** Mở hộp thoại / màn hình chọn ứng dụng màn hình chính, thử lần lượt nhiều cách vì mỗi hãng máy chặn một kiểu. */
    private fun startHomePicker() {
        setHomeAlias(true)
        if (isHome()) { refresh(); return }
        wantHome = true
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    homeResult.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME)); return
                }
            }
        } catch (e: Exception) { }
        openHomeSettings()
    }

    private fun openHomeSettings() {
        val tries = listOf(
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (i in tries) {
            try { homeResult.launch(i); return } catch (e: Exception) { }
        }
        wantHome = false
    }

    /** Máy không cho tự đặt: hướng dẫn tay + cách "làm mới" lựa chọn mặc định để lần bấm Home kế tiếp hiện bảng chọn. */
    private fun showHomeHelp() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Chưa đặt được SISO OS làm màn hình chính")
            .setMessage("Một số máy chặn hộp thoại tự động. Làm thủ công:\n\n" +
                "Cài đặt → Ứng dụng → Ứng dụng mặc định → Ứng dụng màn hình chính → chọn \"SISO OS PE\".\n\n" +
                "Hoặc bấm \"Chọn lại mặc định\", rồi nhấn nút Home và chọn SISO OS ở bảng hiện ra (chọn \"Luôn luôn\").")
            .setPositiveButton("Mở cài đặt") { _, _ -> wantHome = true; openHomeSettings() }
            .setNeutralButton("Chọn lại mặc định") { _, _ -> resetDefaultHome() }
            .setNegativeButton("Đóng", null)
            .show()
    }

    /** Thêm tạm một mục HOME để hệ thống bỏ lựa chọn mặc định cũ, rồi gọi Home để hiện bảng chọn launcher. */
    private fun resetDefaultHome() {
        val c = ComponentName(this, FakeHomeActivity::class.java)
        try {
            packageManager.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
        ui.postDelayed({
            try { packageManager.setComponentEnabledSetting(c, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP) } catch (e: Exception) { }
        }, 10000)
    }

    /** Icon ứng dụng: nhớ trong RAM, rồi trên đĩa (theo thời điểm cập nhật app) để lần mở sau không phải vẽ lại. */
    private val iconDir by lazy { java.io.File(cacheDir, "siso_icons").apply { mkdirs() } }

    private fun cachedIcon(key: String, apk: String?, make: () -> String): String =
        iconCache.getOrPut(key) {
            val stamp = try { if (apk != null) java.io.File(apk).lastModified() else 0L } catch (e: Exception) { 0L }
            val f = java.io.File(iconDir, "${key.hashCode()}_$stamp.txt")
            try { if (f.exists()) return@getOrPut f.readText() } catch (e: Exception) { }
            val v = try { make() } catch (e: Exception) { "" }
            if (v.isNotEmpty()) try {
                iconDir.listFiles { x -> x.name.startsWith("${key.hashCode()}_") }?.forEach { it.delete() }
                f.writeText(v)
            } catch (e: Exception) { }
            v
        }

    /** Làm nóng bộ nhớ icon ở luồng nền ngay khi mở app, để lúc giao diện hỏi danh sách thì đã có sẵn. */
    private fun prewarmIcons() {
        Thread {
            try {
                for (user in um.userProfiles) {
                    val serial = um.getSerialNumberForUser(user)
                    for (a in la.getActivityList(null, user)) {
                        val key = "${a.componentName.packageName}/${a.componentName.className}|$serial"
                        cachedIcon(key, a.applicationInfo?.sourceDir) { toBase64Icon(a.getBadgedIcon(0)) }
                    }
                }
            } catch (e: Throwable) { }
        }.apply { priority = Thread.MIN_PRIORITY; start() }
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

        /** Thông số THẬT của máy (RAM, bộ nhớ, pin, màn hình, CPU...) để giao diện không hiện số mẫu. */
        /** Thông số THẬT của máy. Mỗi mục đọc riêng: một mục lỗi không làm mất cả bảng (trước đây lỗi là rơi về số mẫu). */
        @JavascriptInterface fun device(): String {
            val o = JSONObject()
            val gb = 1024.0 * 1024 * 1024
            try {
                val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                val mi = android.app.ActivityManager.MemoryInfo(); am.getMemoryInfo(mi)
                o.put("ramTotal", Math.round(mi.totalMem / gb * 10) / 10.0)
                o.put("ramUsed", Math.round((mi.totalMem - mi.availMem) / gb * 10) / 10.0)
            } catch (e: Throwable) { }
            try {
                val sf = android.os.StatFs(android.os.Environment.getDataDirectory().path)
                val tot = sf.blockCountLong * sf.blockSizeLong / gb
                val free = sf.availableBlocksLong * sf.blockSizeLong / gb
                o.put("sTotal", Math.round(tot * 10) / 10.0)
                o.put("sUsed", Math.round((tot - free) * 10) / 10.0)
            } catch (e: Throwable) { }
            try {
                val b = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (b != null) {
                    val lv = b.getIntExtra("level", -1); val sc = b.getIntExtra("scale", 100)
                    o.put("bat", if (lv >= 0 && sc > 0) lv * 100 / sc else -1)
                    o.put("chg", b.getIntExtra("plugged", 0) != 0)
                    o.put("temp", b.getIntExtra("temperature", 0) / 10.0)
                }
            } catch (e: Throwable) { }
            try {
                // kích thước màn hình THẬT (gồm cả vùng thanh trạng thái / điều hướng), không phải vùng cửa sổ
                val dm = android.util.DisplayMetrics()
                @Suppress("DEPRECATION")
                val disp = this@OsActivity.windowManager.defaultDisplay
                @Suppress("DEPRECATION")
                disp.getRealMetrics(dm)
                o.put("w", dm.widthPixels); o.put("h", dm.heightPixels)
                o.put("dpi", dm.densityDpi)
                // tần số quét tối đa mà màn hình hỗ trợ (refreshRate chỉ là mức đang chạy, hay là 60)
                var hz = disp.refreshRate.toDouble()
                try { for (m in disp.supportedModes) if (m.refreshRate > hz) hz = m.refreshRate.toDouble() } catch (e: Throwable) { }
                o.put("hz", Math.round(hz))
            } catch (e: Throwable) { }
            try {
                val man = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
                val model = Build.MODEL
                o.put("model", if (model.startsWith(man, true)) model else "$man $model")
            } catch (e: Throwable) { o.put("model", "Android") }
            try {
                o.put("android", Build.VERSION.RELEASE); o.put("sdk", Build.VERSION.SDK_INT)
                o.put("cores", Runtime.getRuntime().availableProcessors())
                o.put("abi", Build.SUPPORTED_ABIS.firstOrNull() ?: "")
                var soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else ""
                if (soc.isNullOrBlank() || soc.equals("unknown", true)) soc = Build.HARDWARE
                if (Build.VERSION.SDK_INT >= 31 && !Build.SOC_MANUFACTURER.isNullOrBlank() && !Build.SOC_MANUFACTURER.equals("unknown", true))
                    soc = Build.SOC_MANUFACTURER + " " + soc
                o.put("soc", soc)
                o.put("up", android.os.SystemClock.elapsedRealtime() / 1000)
            } catch (e: Throwable) { }
            return o.toString()
        }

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
                        val icon = cachedIcon(key, a.applicationInfo?.sourceDir) { toBase64Icon(a.getBadgedIcon(0)) }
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
                if (pkg == this@OsActivity.packageName && cls.endsWith("MainActivity")) {
                    openBrowser(); return@runOnUiThread
                }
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
            if (pkg == this@OsActivity.packageName) { runOnUiThread { openBrowser() }; return true }
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            runOnUiThread { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            return true
        }

        /** Mở thẳng một tính năng của Siso Browser từ launcher (PC và PE). */
        @JavascriptInterface fun feature(key: String): Boolean {
            val fi = when (key) {
                "studio" -> Intent(this@OsActivity, StudioActivity::class.java)
                "term" -> Intent(this@OsActivity, TerminalActivity::class.java)
                "clicker" -> Intent(this@OsActivity, ClickerActivity::class.java)
                "browser" -> Intent(this@OsActivity, MainActivity::class.java)
                "newtab", "incognito", "bookmarks", "history", "reading", "downloads", "offline",
                "store", "code", "html", "settings", "appearance" ->
                    Intent(this@OsActivity, MainActivity::class.java).putExtra(MainActivity.EXTRA_ACTION, key)
                else -> return false
            }
            runOnUiThread { try { startActivity(fi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            return true
        }

        // ---- hình nền hệ thống ----
        @JavascriptInterface fun sysWallpaper(on: Boolean) {
            prefs.edit().putBoolean("syswp", on).apply()
            runOnUiThread { applySysWallpaper(on) }
        }
        @JavascriptInterface fun sysWallpaperOn(): Boolean = prefs.getBoolean("syswp", false)

        // ---- overlay thông số nổi trên app khác ----
        @JavascriptInterface fun overlayPerm(): Boolean = Settings.canDrawOverlays(this@OsActivity)
        @JavascriptInterface fun overlayRequest() {
            runOnUiThread {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
            }
        }
        @JavascriptInterface fun overlayOn(): Boolean = prefs.getBoolean("ov_on", false)
        @JavascriptInterface fun overlayCfg(): String = prefs.getString("ov_cfg", "{}") ?: "{}"
        @JavascriptInterface fun overlaySave(json: String) {
            try { JSONObject(json); prefs.edit().putString("ov_cfg", json).apply() } catch (e: Exception) { }
        }
        @JavascriptInterface fun overlayStart(): Boolean {
            if (!Settings.canDrawOverlays(this@OsActivity)) return false
            runOnUiThread {
                try { androidx.core.content.ContextCompat.startForegroundService(this@OsActivity, Intent(this@OsActivity, StatsOverlayService::class.java)) } catch (e: Exception) { }
            }
            prefs.edit().putBoolean("ov_on", true).apply()
            return true
        }
        @JavascriptInterface fun overlayStop() {
            runOnUiThread { try { startService(Intent(this@OsActivity, StatsOverlayService::class.java).setAction(StatsOverlayService.ACTION_STOP)) } catch (e: Exception) { } }
            prefs.edit().putBoolean("ov_on", false).apply()
        }

        // ---- khu "hoạt động trực tiếp" của Launcher: nhạc, sạc pin, overlay ----
        private var liveKey = ""
        @JavascriptInterface fun live(): String {
            val o = JSONObject()
            try {
                val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                o.put("music", am.isMusicActive)
            } catch (e: Throwable) { }
            val access = try { androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this@OsActivity).contains(packageName) } catch (e: Throwable) { false }
            o.put("mediaAccess", access)
            if (access) try {
                val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
                val list = msm.getActiveSessions(ComponentName(this@OsActivity, SisoMediaListener::class.java))
                val c = list.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
                val md = c?.metadata
                if (c != null && md != null) {
                    val title = md.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: ""
                    val artist = md.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)
                        ?: md.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
                    if (title.isNotEmpty()) {
                        o.put("title", title); o.put("artist", artist)
                        o.put("playing", c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING)
                        val key = title + "|" + artist
                        o.put("key", key)
                        if (key != liveKey) {
                            liveKey = key
                            val bm = md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
                                ?: md.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
                            if (bm != null) {
                                val s = Bitmap.createScaledBitmap(bm, 96, 96, true)
                                val bo = ByteArrayOutputStream()
                                s.compress(Bitmap.CompressFormat.JPEG, 80, bo)
                                o.put("art", Base64.encodeToString(bo.toByteArray(), Base64.NO_WRAP))
                            }
                        }
                    }
                }
            } catch (e: Throwable) { }
            try {
                val b = registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                if (b != null) {
                    val lv = b.getIntExtra("level", -1); val sc = b.getIntExtra("scale", 100)
                    o.put("bat", if (lv >= 0 && sc > 0) lv * 100 / sc else -1)
                    o.put("chg", b.getIntExtra("plugged", 0) != 0)
                }
            } catch (e: Throwable) { }
            o.put("ov", prefs.getBoolean("ov_on", false))
            return o.toString()
        }
        /** 85 = phát/tạm dừng, 87 = bài sau, 88 = bài trước (điều khiển bất kỳ trình phát nào). */
        @JavascriptInterface fun mediaKey(code: Int) {
            runOnUiThread {
                try {
                    val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                    am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
                    am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
                } catch (e: Throwable) { }
            }
        }
        @JavascriptInterface fun mediaAccessRequest() {
            runOnUiThread { try { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
        }

        // ---- Trợ lý AI ----
        @JavascriptInterface fun aiHasKey(): Boolean = Ai.hasKey(this@OsActivity)
        @JavascriptInterface fun aiKeyDialog() { runOnUiThread { Ai.keyDialog(this@OsActivity) } }
        @JavascriptInterface fun aiChat(id: Int, system: String, msgs: String) { runOnUiThread { Ai.bridgeChat(this@OsActivity, web, id, system, msgs) } }

        @JavascriptInterface fun isHome(): Boolean = pe && this@OsActivity.isHome()

        // ---- cài đặt Launcher ----
        @JavascriptInterface fun launcherCfg(): String = JSONObject()
            .put("fs", prefs.getBoolean("fs", true))
            .put("keepon", prefs.getBoolean("keepon", false))
            .put("ori", prefs.getString("ori", "") ?: "")
            .put("pe", pe).toString()

        @JavascriptInterface fun setFullscreen(on: Boolean) {
            prefs.edit().putBoolean("fs", on).apply()
            runOnUiThread { hideSystemBars() }
        }

        @JavascriptInterface fun setKeepOn(on: Boolean) {
            prefs.edit().putBoolean("keepon", on).apply()
            runOnUiThread {
                if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        @JavascriptInterface fun setOrientation(o: String) {
            prefs.edit().putString("ori", if (o == "auto" || o == "land" || o == "port") o else "").apply()
            runOnUiThread { applyOrientation() }
        }

        @JavascriptInterface fun homeSettings() { runOnUiThread { openHomeSettings() } }

        @JavascriptInterface fun activate() {
            if (!pe) return                       // PC không có launcher
            runOnUiThread { startHomePicker() }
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
