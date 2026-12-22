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
    private val fsSecret = java.util.UUID.randomUUID().toString()
    private var fsKeyGiven = false
    private val fsPool = java.util.concurrent.Executors.newSingleThreadExecutor()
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
            override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) { fsKeyGiven = false }
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.scheme == "http" || u.scheme == "https") { openOutside(u.toString()); return true }
                return false
            }
            // Tiến trình vẽ của WebView bị hệ thống thu hồi hoặc sập: dựng lại Launcher về màn hình chính thay vì làm sập app
            @android.annotation.SuppressLint("NewApi")
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                val now = System.currentTimeMillis()
                val n = if (now - prefs.getLong("rpg_t", 0L) < 60_000) prefs.getInt("rpg_n", 0) + 1 else 1
                prefs.edit().putLong("rpg_t", now).putInt("rpg_n", n)
                    .putString("last_crash", "giao diện bị dừng").putLong("last_crash_t", now).apply()
                if (n <= 3) runOnUiThread { try { recreate() } catch (e: Throwable) { } }
                return true
            }
            // Không nạp được trang giao diện: thử lại vài lần
            override fun onReceivedError(v: WebView, r: WebResourceRequest, err: android.webkit.WebResourceError) {
                if (!r.isForMainFrame) return
                val n = prefs.getInt("load_n", 0)
                if (n < 3) {
                    prefs.edit().putInt("load_n", n + 1).apply()
                    v.postDelayed({ try { v.reload() } catch (e: Throwable) { } }, 800)
                }
            }
            override fun onPageFinished(v: WebView, url: String?) { prefs.edit().putInt("load_n", 0).apply() }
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
        fsKeyGiven = false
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
        LauncherGuard.install(this)
        LauncherGuard.pe = pe; LauncherGuard.asHome = asHome; LauncherGuard.visible = true
        hideSystemBars()
        if (pe) refresh()
        // quay về Launcher = chơi xong: trả lại Không làm phiền, tắt overlay / bong bóng do chế độ chơi game bật
        if (prefs.getBoolean("gm_on", false) && System.currentTimeMillis() - prefs.getLong("gm_t", 0L) > 4000) gameRestore()
    }

    override fun onPause() {
        LauncherGuard.visible = false
        super.onPause()
    }

    /** Kết thúc chế độ chơi game: trả lại Không làm phiền như trước, tắt thứ chế độ này đã tự bật. */
    /** Ghi lại thời lượng phiên chơi vừa rồi (cộng dồn vào thống kê của game, bỏ qua phiên dưới 10 giây). */
    private fun gameLog() {
        try {
            val pkg = prefs.getString("gm_pkg", "") ?: ""
            val t0 = prefs.getLong("gm_t", 0L)
            if (pkg.isEmpty() || t0 <= 0L) return
            val d = System.currentTimeMillis() - t0
            prefs.edit().putString("gm_pkg", "").apply()
            if (d < 10_000L) return
            val st = JSONObject(prefs.getString("gm_stats", "{}") ?: "{}")
            val en = st.optJSONObject(pkg) ?: JSONObject()
            en.put("ms", en.optLong("ms", 0L) + d).put("last", d)
            st.put(pkg, en)
            prefs.edit().putString("gm_stats", st.toString()).apply()
        } catch (e: Throwable) { }
    }

    private fun gameRestore() {
        if (!prefs.getBoolean("gm_on", false)) return
        gameLog()
        try {
            val nm = getSystemService(android.app.NotificationManager::class.java)
            val prev = prefs.getInt("gm_prev", -1)
            if (prev > 0 && nm.isNotificationPolicyAccessGranted) nm.setInterruptionFilter(prev)
        } catch (e: Throwable) { }
        try { if (prefs.getBoolean("gm_ovs", false)) stopService(Intent(this, StatsOverlayService::class.java)) } catch (e: Throwable) { }
        try {
            if (prefs.getBoolean("gm_bubs", false)) {
                GameAssist.sp(this).edit().putBoolean("bubble_on", false).putBoolean("tb_on", false).apply()
                GameService.sync(this)
            }
        } catch (e: Throwable) { }
        prefs.edit().putBoolean("gm_on", false).putBoolean("gm_ovs", false).putBoolean("gm_bubs", false).apply()
    }

    private fun openOutside(url: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    /** Mở Siso Browser (tab cũ vẫn giữ nguyên vì MainActivity là singleTask). */
    private fun openBrowser() {
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {}
    }

    // ---- app mở gần đây (Start chỉ hiện 10 app này, Siso Browser luôn ở đầu) ----
    private fun recentList(): MutableList<String> {
        val l = ArrayList<String>()
        try {
            val a = JSONArray(prefs.getString("recent_apps", "[]") ?: "[]")
            for (i in 0 until a.length()) l.add(a.getString(i))
        } catch (e: Exception) { }
        return l
    }

    private fun pushRecent(key: String) {
        val l = recentList()
        l.remove(key); l.add(0, key)
        prefs.edit().putString("recent_apps", JSONArray(l.take(30)).toString()).apply()
    }

    // ---- mở dạng popup: không chuyển trang, hiện thành cửa sổ nổi ngay trên launcher ----
    private fun popupOn() = prefs.getBoolean("popup_open", true)

    /** Siso Browser dạng cửa sổ nổi (overlay). Trả về false nếu chưa có quyền hoặc lỗi, khi đó mở bản đầy đủ như cũ. */
    private fun openPopupBrowser(url: String? = null): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            // chỉ nhắc xin quyền một lần, các lần sau mở bản đầy đủ để không bị làm phiền
            if (!prefs.getBoolean("pop_asked", false)) {
                prefs.edit().putBoolean("pop_asked", true).apply()
                android.widget.Toast.makeText(this, "Bật \"Hiển thị trên ứng dụng khác\" cho Siso Browser để mở dạng cửa sổ nổi.", android.widget.Toast.LENGTH_LONG).show()
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    return true
                } catch (e: Exception) { }
            }
            return false
        }
        return try {
            val i = Intent(this, PopupBrowserService::class.java).setAction(PopupBrowserService.ACTION_OPEN)
            if (!url.isNullOrBlank()) i.putExtra(PopupBrowserService.EXTRA_URL, url)
            androidx.core.content.ContextCompat.startForegroundService(this, i)
            true
        } catch (e: Throwable) { false }
    }

    /** App khác: xin Android mở thành cửa sổ tự do (freeform) kích cỡ ~92% x 68% màn hình. Máy không hỗ trợ thì tự mở bình thường. */
    private fun popupBundle(): Bundle? = try {
        val dm = resources.displayMetrics
        val w = (dm.widthPixels * 0.92).toInt(); val h = (dm.heightPixels * 0.68).toInt()
        val l = (dm.widthPixels - w) / 2; val t = (dm.heightPixels * 0.08).toInt()
        val b = android.app.ActivityOptions.makeBasic().setLaunchBounds(android.graphics.Rect(l, t, l + w, t + h)).toBundle()
        b?.putInt("android.activity.windowingMode", 5)   // WINDOWING_MODE_FREEFORM
        b
    } catch (e: Throwable) { null }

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

    /** Icon nét đen trên ô trắng (dò viền). Mặc định TẮT: dùng icon gốc của app. */
    private fun monoOn() = prefs.getBoolean("mono_icons", false)

    private fun cachedIcon(key: String, apk: String?, make: () -> String): String =
        iconCache.getOrPut(key) {
            val stamp = try { if (apk != null) java.io.File(apk).lastModified() else 0L } catch (e: Exception) { 0L }
            val f = java.io.File(iconDir, "${key.hashCode()}_m${if (monoOn()) 1 else 0}_$stamp.txt")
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
                        cachedIcon(key, a.applicationInfo?.sourceDir) { toBase64Icon(if (monoOn()) packageManager.getUserBadgedIcon(MonoIcon.of(this@OsActivity, a.getIcon(0)), a.user) else a.getBadgedIcon(0)) }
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
                        val icon = cachedIcon(key, a.applicationInfo?.sourceDir) { toBase64Icon(if (monoOn()) packageManager.getUserBadgedIcon(MonoIcon.of(this@OsActivity, a.getIcon(0)), a.user) else a.getBadgedIcon(0)) }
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
                            try { toBase64Icon(if (monoOn()) MonoIcon.of(this@OsActivity, it.loadIcon(pm)) else it.loadIcon(pm)) } catch (e: Exception) { "" } }))
                }
            return arr.toString()
        }

        /** Mở đúng activity (hỗ trợ cả app trong hồ sơ công việc). */
        @JavascriptInterface fun launchApp(pkg: String, cls: String, serial: Long): Boolean {
            if (!pe) return false
            runOnUiThread {
                pushRecent("$pkg/$cls|$serial")
                if (pkg == this@OsActivity.packageName && cls.endsWith("MainActivity")) {
                    if (!(popupOn() && openPopupBrowser())) openBrowser()
                    return@runOnUiThread
                }
                val u = try { um.getUserForSerialNumber(serial) ?: android.os.Process.myUserHandle() } catch (e: Exception) { android.os.Process.myUserHandle() }
                if (popupOn()) {
                    val ob = popupBundle()
                    if (ob != null) {
                        try { la.startMainActivity(ComponentName(pkg, cls), u, null, ob); return@runOnUiThread } catch (e: Exception) { }
                    }
                }
                try {
                    la.startMainActivity(ComponentName(pkg, cls), u, null, null)
                } catch (e: Exception) {
                    try { packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e2: Exception) {}
                }
            }
            return true
        }

        /** Danh sách khoá app mở gần đây qua launcher (mới nhất trước), dạng JSON. */
        @JavascriptInterface fun recents(): String = JSONArray(recentList()).toString()

        @JavascriptInterface fun popupMode(): Boolean = popupOn()
        @JavascriptInterface fun monoIcons(): Boolean = monoOn()
        @JavascriptInterface fun setMonoIcons(on: Boolean) {
            prefs.edit().putBoolean("mono_icons", on).apply()
            iconCache.clear()
            ui.post { refresh() }
        }
        @JavascriptInterface fun setPopupMode(on: Boolean) { prefs.edit().putBoolean("popup_open", on).apply() }
        @JavascriptInterface fun popupPerm(): Boolean = Settings.canDrawOverlays(this@OsActivity)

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
            if (pkg == this@OsActivity.packageName) { runOnUiThread { if (!(popupOn() && openPopupBrowser())) openBrowser() }; return true }
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            runOnUiThread { try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) {} }
            return true
        }

        /** Mở thẳng một tính năng của Siso Browser từ launcher (PC và PE). */
        @JavascriptInterface fun feature(key: String): Boolean {
            if (key == "update") {
                runOnUiThread {
                    val say = { m: String -> android.widget.Toast.makeText(this@OsActivity, m, android.widget.Toast.LENGTH_LONG).show() }
                    say("Đang kiểm tra cập nhật…")
                    Updater.check(this@OsActivity, say, false)
                }
                return true
            }
            val fi = when (key) {
                "studio" -> Intent(this@OsActivity, StudioActivity::class.java)
                "term" -> Intent(this@OsActivity, TerminalActivity::class.java)
                "clicker" -> Intent(this@OsActivity, ClickerActivity::class.java)
                "filemgr" -> Intent(this@OsActivity, FileManagerActivity::class.java)
                "clean" -> Intent(this@OsActivity, CleanActivity::class.java)
                "adscan" -> Intent(this@OsActivity, AdScanActivity::class.java)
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

        // ---- Tệp thật trong bộ nhớ máy ----
        /** Khóa chỉ cấp một lần mỗi lần nạp trang, để khung nhúng (game của người khác) không gọi được lệnh sửa/xóa. */
        @JavascriptInterface fun fsKey(): String {
            if (fsKeyGiven) return ""
            fsKeyGiven = true
            return fsSecret
        }
        @JavascriptInterface fun fsAct(key: String, path: String, how: String) {
            if (key != fsSecret) return
            runOnUiThread {
                try {
                    val f = java.io.File(path).canonicalFile
                    if (!inRoot(f) || !f.isFile) return@runOnUiThread
                    when (how) {
                        "with" -> FileOpen.openWith(this@OsActivity, f)
                        "activate" -> FileOpen.activate(this@OsActivity, f)
                        else -> FileOpen.view(this@OsActivity, f)
                    }
                } catch (e: Exception) { }
            }
        }
        @JavascriptInterface fun fsDo(key: String, id: String, op: String, args: String) {
            if (key != fsSecret || !id.matches(Regex("[0-9]+"))) return
            fsPool.execute {
                val r = try { FsOps.run(fsRoot(), op, JSONObject(args)).put("ok", true) }
                catch (e: Throwable) { JSONObject().put("ok", false).put("err", e.message ?: "Lỗi thao tác tệp") }
                runOnUiThread { web.evaluateJavascript("window.fsDone&&fsDone($id,$r)", null) }
            }
        }
        private fun fsRoot() = android.os.Environment.getExternalStorageDirectory().canonicalFile
        private fun inRoot(f: java.io.File): Boolean {
            val r = fsRoot().path
            return f.path == r || f.path.startsWith(r + "/")
        }
        @JavascriptInterface fun fsAccess(): Boolean =
            if (Build.VERSION.SDK_INT >= 30) android.os.Environment.isExternalStorageManager()
            else androidx.core.content.ContextCompat.checkSelfPermission(this@OsActivity, android.Manifest.permission.READ_EXTERNAL_STORAGE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        @JavascriptInterface fun fsRequest() {
            runOnUiThread {
                try {
                    if (Build.VERSION.SDK_INT >= 30)
                        startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:" + packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    else androidx.core.app.ActivityCompat.requestPermissions(this@OsActivity, arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE), 77)
                } catch (e: Exception) {
                    try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (x: Exception) { }
                }
            }
        }
        @JavascriptInterface fun fsQuick(): String {
            val a = JSONArray()
            try {
                val root = fsRoot()
                a.put(JSONObject().put("n", "Bộ nhớ trong").put("p", root.path))
                for (p in listOf("Download" to "Tải xuống", "DCIM" to "Ảnh chụp", "Pictures" to "Hình ảnh", "Documents" to "Tài liệu", "Music" to "Nhạc", "Movies" to "Video")) {
                    val d = java.io.File(root, p.first)
                    if (d.isDirectory) a.put(JSONObject().put("n", p.second).put("p", d.path))
                }
            } catch (e: Throwable) { }
            return a.toString()
        }
        @JavascriptInterface fun fsList(path: String): String {
            val o = JSONObject()
            try {
                val root = fsRoot()
                var d = if (path.isBlank()) root else java.io.File(path).canonicalFile
                if (!inRoot(d) || !d.isDirectory) d = root
                o.put("path", d.path).put("root", root.path)
                o.put("parent", if (d.path == root.path) "" else (d.parentFile?.path ?: ""))
                val arr = JSONArray()
                val kids = d.listFiles()
                if (kids == null) o.put("err", "Không đọc được thư mục này")
                else kids.sortedWith(compareBy<java.io.File>({ !it.isDirectory }, { it.name.lowercase() })).take(1500).forEach { f ->
                    arr.put(JSONObject().put("n", f.name).put("d", f.isDirectory).put("s", if (f.isFile) f.length() else 0L).put("t", f.lastModified()))
                }
                o.put("items", arr)
            } catch (e: Throwable) { o.put("err", e.message ?: "Lỗi đọc thư mục") }
            return o.toString()
        }
        /** Đọc tối đa 200 KB đầu của tệp văn bản. */
        @JavascriptInterface fun fsRead(path: String): String {
            return try {
                val f = java.io.File(path).canonicalFile
                if (!inRoot(f) || !f.isFile) return ""
                f.inputStream().use { s ->
                    val b = ByteArray(200_000)
                    val n = s.read(b)
                    if (n <= 0) "" else String(b, 0, n, Charsets.UTF_8)
                }
            } catch (e: Throwable) { "" }
        }
        @JavascriptInterface fun fsOpen(path: String): Boolean {
            return try {
                val f = java.io.File(path).canonicalFile
                if (!inRoot(f) || !f.isFile) return false
                val uri = androidx.core.content.FileProvider.getUriForFile(this@OsActivity, packageName + ".fileprovider", f)
                val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "*/*"
                runOnUiThread {
                    try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                }
                true
            } catch (e: Throwable) { false }
        }

        // ---- lỗi Launcher lần trước (để báo cho người dùng sau khi tự mở lại) ----
        @JavascriptInterface fun lastCrash(): String {
            val c = prefs.getString("last_crash", "") ?: ""
            val t = prefs.getLong("last_crash_t", 0L)
            if (c.isNotEmpty()) prefs.edit().remove("last_crash").apply()
            return if (c.isNotEmpty() && System.currentTimeMillis() - t < 600_000) c else ""
        }

        // ---- hỗ trợ chơi game ----
        private fun gmCfg(): JSONObject = try { JSONObject(prefs.getString("gm_cfg", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }
        private fun strSet(key: String): MutableSet<String> {
            val s = LinkedHashSet<String>()
            try { val a = JSONArray(prefs.getString(key, "[]") ?: "[]"); for (i in 0 until a.length()) s.add(a.getString(i)) } catch (e: Exception) { }
            return s
        }
        private fun putSet(key: String, s: Set<String>) { prefs.edit().putString(key, JSONArray(s.toList()).toString()).apply() }

        /** Gói của các game trên máy: tự nhận theo danh mục "Trò chơi" của Android, cộng game bạn tự thêm, trừ game bạn đã ẩn. */
        @JavascriptInterface fun gameList(): String {
            val set = LinkedHashSet<String>()
            try {
                val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                for (r in packageManager.queryIntentActivities(q, 0)) {
                    val ai = r.activityInfo.applicationInfo
                    if (Build.VERSION.SDK_INT >= 26 && ai.category == android.content.pm.ApplicationInfo.CATEGORY_GAME) set.add(r.activityInfo.packageName)
                }
            } catch (e: Throwable) { }
            set.addAll(strSet("gm_pins"))
            set.removeAll(strSet("gm_hide"))
            return JSONArray(set.toList()).toString()
        }
        @JavascriptInterface fun gameSet(pkg: String, on: Boolean) {
            val pins = strSet("gm_pins"); val hide = strSet("gm_hide")
            if (on) { pins.add(pkg); hide.remove(pkg) } else { pins.remove(pkg); hide.add(pkg) }
            putSet("gm_pins", pins); putSet("gm_hide", hide)
        }
        @JavascriptInterface fun gameCfg(): String {
            val c = gmCfg()
            return JSONObject().put("dnd", c.optInt("dnd", 1)).put("ov", c.optInt("ov", 1)).put("bub", c.optInt("bub", 0))
                .put("on", prefs.getBoolean("gm_on", false))
                .put("boost", c.optInt("boost", 1))
                .put("pkg", prefs.getString("gm_pkg", "") ?: "")
                .put("start", prefs.getLong("gm_t", 0L))
                .put("dndOk", try { getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted } catch (e: Throwable) { false })
                .put("ovOk", Settings.canDrawOverlays(this@OsActivity))
                .put("auto", GameAssist.sp(this@OsActivity).getBoolean("auto_menu", false))
                .put("accOk", ClickerService.inst != null).toString()
        }
        /** Bật/tắt menu game tự mở khi vào app (1 chạm). Trả về: 1 bật, 0 tắt, -1 thiếu quyền hiển thị (đã mở màn cấp quyền), 2 bật nhưng chưa bật Trợ năng. */
        @JavascriptInterface fun gameAutoToggle(): Int {
            val g = GameAssist.sp(this@OsActivity)
            val on = !g.getBoolean("auto_menu", false)
            if (on && !Settings.canDrawOverlays(this@OsActivity)) {
                runOnUiThread { try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
                return -1
            }
            g.edit().putBoolean("auto_menu", on).apply()
            GameService.sync(this@OsActivity)
            if (!on) return 0
            return if (ClickerService.inst == null) 2 else 1
        }
        @JavascriptInterface fun gameAccessibilityOpen() {
            runOnUiThread { try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
        }
        @JavascriptInterface fun gameCfgSave(json: String) {
            try { JSONObject(json); prefs.edit().putString("gm_cfg", json).apply() } catch (e: Exception) { }
        }
        @JavascriptInterface fun gameDndRequest() {
            runOnUiThread { try { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { } }
        }
        @JavascriptInterface fun gameStats(): String = prefs.getString("gm_stats", "{}") ?: "{}"
        /** Số liệu máy cho Game Center: RAM đã dùng (%), pin (%), nhiệt độ pin (°C). */
        @JavascriptInterface fun gameSys(): String {
            val o = JSONObject().put("ram", GameTools.ramPct(this@OsActivity)).put("bat", GameTools.batPct(this@OsActivity))
            GameTools.batTemp(this@OsActivity)?.let { o.put("temp", it) }
            return o.toString()
        }
        /** RAM còn trống hiện tại (MB), dùng để so sánh trước và sau khi dọn. */
        @JavascriptInterface fun gameFree(): Long = GameTools.freeMb(this@OsActivity)
        @JavascriptInterface fun gameBoost(): Int = GameTools.cleanRam(this@OsActivity)
        @JavascriptInterface fun gameClean(): String = GameTools.fmtBytes(GameTools.cleanStorage(this@OsActivity))
        /** Mở game và bật chế độ chơi: Không làm phiền (chỉ báo thức), overlay thông số, bong bóng nổi. Về lại Launcher thì tự trả lại như cũ. */
        @JavascriptInterface fun gameStart(pkg: String): Boolean {
            val li = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            val c = gmCfg()
            runOnUiThread {
                try {
                    if (prefs.getBoolean("gm_on", false)) gameLog()
                    if (c.optInt("boost", 1) != 0) { try { GameTools.cleanRam(this@OsActivity) } catch (e: Throwable) { } }
                    val canOv = Settings.canDrawOverlays(this@OsActivity)
                    if (c.optInt("dnd", 1) != 0) {
                        val nm = getSystemService(android.app.NotificationManager::class.java)
                        if (nm.isNotificationPolicyAccessGranted) {
                            if (!prefs.getBoolean("gm_on", false)) prefs.edit().putInt("gm_prev", nm.currentInterruptionFilter).apply()
                            nm.setInterruptionFilter(android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS)
                        }
                    }
                    if (c.optInt("ov", 1) != 0 && canOv && !prefs.getBoolean("ov_on", false)) {
                        androidx.core.content.ContextCompat.startForegroundService(this@OsActivity, Intent(this@OsActivity, StatsOverlayService::class.java))
                        prefs.edit().putBoolean("gm_ovs", true).apply()
                    }
                    if (c.optInt("bub", 0) != 0 && canOv) {
                        // bong bóng điều khiển + thanh công cụ trên + bảng Tăng tốc của GameService
                        val gp = GameAssist.sp(this@OsActivity)
                        if (!gp.getBoolean("bubble_on", false) && !gp.getBoolean("tb_on", false)) {
                            gp.edit().putBoolean("bubble_on", true).putBoolean("tb_on", true).apply()
                            prefs.edit().putBoolean("gm_bubs", true).apply()
                            GameService.sync(this@OsActivity)
                        }
                    }
                    prefs.edit().putBoolean("gm_on", true).putLong("gm_t", System.currentTimeMillis()).putString("gm_pkg", pkg).apply()
                    try {
                        val st = JSONObject(prefs.getString("gm_stats", "{}") ?: "{}")
                        val en = st.optJSONObject(pkg) ?: JSONObject()
                        en.put("n", en.optInt("n", 0) + 1).put("t", System.currentTimeMillis())
                        st.put(pkg, en)
                        prefs.edit().putString("gm_stats", st.toString()).apply()
                    } catch (e: Exception) { }
                    startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Throwable) { }
            }
            return true
        }
        @JavascriptInterface fun gameEnd() { runOnUiThread { gameRestore() } }

        // ---- bong bóng nổi trên app khác ----
        @JavascriptInterface fun bubbleOn(): Boolean = prefs.getBoolean("bub_on", false)
        @JavascriptInterface fun bubbleStart(): Boolean {
            if (!Settings.canDrawOverlays(this@OsActivity)) return false
            runOnUiThread {
                try { androidx.core.content.ContextCompat.startForegroundService(this@OsActivity, Intent(this@OsActivity, FloatingBubbleService::class.java)) } catch (e: Exception) { }
            }
            prefs.edit().putBoolean("bub_on", true).apply()
            return true
        }
        @JavascriptInterface fun bubbleStop() {
            runOnUiThread { try { stopService(Intent(this@OsActivity, FloatingBubbleService::class.java)) } catch (e: Exception) { } }
            prefs.edit().putBoolean("bub_on", false).apply()
        }

        // ---- thông báo của app khác (cần "Truy cập thông báo") ----
        @JavascriptInterface fun notifAccess(): Boolean =
            try { androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this@OsActivity).contains(packageName) } catch (e: Throwable) { false }
        @JavascriptInterface fun notifs(): String {
            val a = JSONArray()
            for (n in SisoMediaListener.snapshot()) {
                a.put(JSONObject().put("key", n.key).put("pkg", n.pkg).put("app", n.app)
                    .put("title", n.title).put("text", n.text).put("time", n.time))
            }
            return a.toString()
        }
        @JavascriptInterface fun notifOpen(key: String) {
            runOnUiThread {
                val n = SisoMediaListener.find(key) ?: return@runOnUiThread
                var done = false
                try { n.intent?.let { it.send(); done = true } } catch (e: Throwable) { }
                if (!done) try {
                    packageManager.getLaunchIntentForPackage(n.pkg)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                } catch (e: Throwable) { }
            }
        }
        @JavascriptInterface fun notifDismiss(key: String) { SisoMediaListener.dismiss(key) }
        @JavascriptInterface fun notifClear() { SisoMediaListener.dismissAll() }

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
                        // vị trí / thời lượng bài để thanh tiến trình chạy thật
                        val dur = md.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)
                        o.put("dur", if (dur > 0) dur else 0L)
                        o.put("pos", currentPos(c, dur))
                        val spd = c.playbackState?.playbackSpeed ?: 1f
                        o.put("spd", if (spd > 0f) spd.toDouble() else 1.0)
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
        /** Vị trí phát hiện tại (ms), đã cộng phần thời gian trôi qua từ lần app nhạc báo gần nhất. */
        private fun currentPos(c: android.media.session.MediaController, dur: Long): Long {
            val ps = c.playbackState ?: return 0L
            var pos = ps.position
            if (pos < 0) pos = 0L
            if (ps.state == android.media.session.PlaybackState.STATE_PLAYING && ps.lastPositionUpdateTime > 0) {
                val spd = if (ps.playbackSpeed > 0f) ps.playbackSpeed else 1f
                pos += ((android.os.SystemClock.elapsedRealtime() - ps.lastPositionUpdateTime) * spd).toLong()
            }
            if (dur > 0 && pos > dur) pos = dur
            return if (pos < 0) 0L else pos
        }
        private fun activeController(): android.media.session.MediaController? {
            val access = try { androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this@OsActivity).contains(packageName) } catch (e: Throwable) { false }
            if (!access) return null
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
            val list = msm.getActiveSessions(ComponentName(this@OsActivity, SisoMediaListener::class.java))
            return list.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        }
        /** Kéo thanh tiến trình: tua tới đúng mili-giây (cần app nhạc cho phép tua). */
        @JavascriptInterface fun mediaSeek(ms: Double) {
            runOnUiThread {
                try { activeController()?.transportControls?.seekTo(ms.toLong().coerceAtLeast(0L)) } catch (e: Throwable) { }
            }
        }
        /** Tua tương đối (ví dụ -10000 / +10000 ms) cho nút «« và »». */
        @JavascriptInterface fun mediaSeekBy(delta: Double) {
            runOnUiThread {
                try {
                    val c = activeController() ?: return@runOnUiThread
                    val dur = c.metadata?.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    var t = currentPos(c, dur) + delta.toLong()
                    if (dur > 0 && t > dur) t = dur
                    c.transportControls.seekTo(if (t < 0) 0L else t)
                } catch (e: Throwable) { }
            }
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
        /** Tắt nhạc thật sự: tạm dừng mọi phiên đang phát; nếu app không có phiên nhạc thì gửi phím PAUSE và giành audio focus để buộc nó dừng. */
        @JavascriptInterface fun mediaStop() {
            runOnUiThread {
                val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                try {
                    val access = androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(this@OsActivity).contains(packageName)
                    if (access) {
                        val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
                        for (c in msm.getActiveSessions(ComponentName(this@OsActivity, SisoMediaListener::class.java))) {
                            try {
                                if (c.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) c.transportControls.pause()
                            } catch (e: Throwable) { }
                        }
                    }
                } catch (e: Throwable) { }
                try {
                    am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
                    am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE))
                } catch (e: Throwable) { }
                try {
                    val l = android.media.AudioManager.OnAudioFocusChangeListener { }
                    @Suppress("DEPRECATION")
                    am.requestAudioFocus(l, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN)
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                        try { @Suppress("DEPRECATION") am.abandonAudioFocus(l) } catch (e: Throwable) { }
                    }, 1200)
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
