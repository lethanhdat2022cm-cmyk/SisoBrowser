package com.siso.browser

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.app.NotificationCompat

/**
 * Siso Browser dạng cửa sổ nổi (popup): mở ngay trên launcher hoặc app khác, không chuyển trang.
 * Kéo thanh tiêu đề để đổi chỗ, kéo góc phải dưới để đổi cỡ, ⤢ để mở bản đầy đủ, ✕ để đóng.
 * Cần quyền "Hiển thị trên ứng dụng khác".
 */
class PopupBrowserService : Service() {
    companion object {
        const val ACTION_OPEN = "com.siso.browser.POPUP_OPEN"
        const val ACTION_STOP = "com.siso.browser.POPUP_STOP"
        const val EXTRA_URL = "url"
        const val CHAN = "siso_popup"
        const val NOTIF = 4109
    }

    /** Khung gốc: bắt phím Back để lùi trang trong cửa sổ nổi. */
    private inner class Frame(c: Context) : FrameLayout(c) {
        override fun dispatchTouchEvent(e: MotionEvent): Boolean {
            if (e.action == MotionEvent.ACTION_OUTSIDE) {
                try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0) } catch (x: Exception) { }
                urlBox?.clearFocus()
                keyMode(false)
                return true
            }
            return super.dispatchTouchEvent(e)
        }

        override fun dispatchKeyEvent(e: KeyEvent): Boolean {
            if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                if (e.action == KeyEvent.ACTION_UP) {
                    val w = web
                    if (urlBox?.hasFocus() == true) urlBox?.clearFocus()
                    else if (w != null && w.canGoBack()) w.goBack()
                }
                return true
            }
            return super.dispatchKeyEvent(e)
        }
    }

    private var wm: WindowManager? = null
    private var root: Frame? = null
    private var lp: WindowManager.LayoutParams? = null
    private var web: WebView? = null
    private var urlBox: EditText? = null
    private var titleTv: TextView? = null
    private var bar: ProgressBar? = null
    private var btnBack: TextView? = null
    private var btnFwd: TextView? = null
    private val prefs by lazy { getSharedPreferences("siso_os", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun overlayType() =
        if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        startFg()
        if (i?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            stopSelf(); return START_NOT_STICKY
        }
        val url = i?.getStringExtra(EXTRA_URL)
        if (root == null) build(url)
        else {
            front()
            if (!url.isNullOrBlank()) web?.loadUrl(fix(url))
        }
        return START_NOT_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(NotificationChannel(CHAN, "Cửa sổ nổi Siso Browser", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 2,
            Intent(this, PopupBrowserService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, CHAN)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("Siso Browser đang mở dạng cửa sổ nổi")
            .setContentText("Chạm Đóng để tắt")
            .addAction(0, "Đóng", stop)
            .setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(NOTIF, n)
    }

    // ---------- địa chỉ ----------
    private fun engineUrl(): String {
        val i = getSharedPreferences("siso", MODE_PRIVATE).getInt("engine", 0).coerceIn(0, MainActivity.ENGINES.size - 1)
        return MainActivity.ENGINES[i].second
    }

    private fun homeUrl(): String {
        val u = Uri.parse(engineUrl())
        return "${u.scheme ?: "https"}://${u.host ?: "www.google.com"}/"
    }

    private fun fix(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return homeUrl()
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("about:")) return s
        if (s.startsWith("localhost")) return "http://$s"
        if (!s.contains(' ') && s.contains('.')) return "https://$s"
        return engineUrl() + Uri.encode(s)
    }

    // ---------- dựng giao diện ----------
    private fun btn(label: String, size: Int = 38, go: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.gravity = Gravity.CENTER
        t.setTextColor(Color.WHITE)
        t.textSize = 16f
        t.layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        t.setOnClickListener { try { go() } catch (e: Throwable) { } }
        return t
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun build(startUrl: String?) {
        val w = getSystemService(WINDOW_SERVICE) as WindowManager
        wm = w
        val dm = resources.displayMetrics
        val sw = dm.widthPixels; val sh = dm.heightPixels
        val ww = prefs.getInt("pop_w", (sw * 0.94).toInt()).coerceIn(minOf(dp(240), sw), sw)
        val hh = prefs.getInt("pop_h", (sh * 0.70).toInt()).coerceIn(minOf(dp(260), sh), sh)
        val xx = prefs.getInt("pop_x", (sw - ww) / 2).coerceIn(0, maxOf(0, sw - ww))
        val yy = prefs.getInt("pop_y", (sh * 0.07).toInt()).coerceIn(0, maxOf(0, sh - hh))

        val frame = Frame(this)
        frame.background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(0xFF12151F.toInt()) }
        frame.clipToOutline = true
        frame.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(16).toFloat()) }
        }
        frame.elevation = dp(12).toFloat()

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        frame.addView(col, FrameLayout.LayoutParams(-1, -1))

        // thanh tiêu đề (kéo để di chuyển)
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setBackgroundColor(0xFF1B2030.toInt())
        val logo = TextView(this)
        logo.text = "S"
        logo.gravity = Gravity.CENTER
        logo.setTextColor(Color.WHITE)
        logo.typeface = Typeface.DEFAULT_BOLD
        logo.textSize = 12f
        logo.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF6E5BFF.toInt()) }
        head.addView(logo, LinearLayout.LayoutParams(dp(22), dp(22)).apply { leftMargin = dp(12) })
        val title = TextView(this)
        title.text = "Siso Browser"
        title.setTextColor(0xFFE8ECF5.toInt())
        title.textSize = 13f
        title.maxLines = 1
        title.ellipsize = android.text.TextUtils.TruncateAt.END
        title.setPadding(dp(10), 0, dp(6), 0)
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        titleTv = title
        head.addView(btn("⤢") { maximize() })
        head.addView(btn("✕") { stopSelf() })
        col.addView(head, LinearLayout.LayoutParams(-1, dp(40)))

        // kéo thanh tiêu đề
        val lpr = WindowManager.LayoutParams(ww, hh, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT)
        lpr.gravity = Gravity.TOP or Gravity.START
        lpr.x = xx; lpr.y = yy
        lpr.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        lp = lpr
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        head.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lpr.x; oy = lpr.y; true }
                MotionEvent.ACTION_MOVE -> {
                    lpr.x = (ox + (e.rawX - sx).toInt()).coerceIn(-lpr.width + dp(80), sw - dp(80))
                    lpr.y = (oy + (e.rawY - sy).toInt()).coerceIn(0, sh - dp(40))
                    try { w.updateViewLayout(frame, lpr) } catch (x: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> { savePos(); true }
                else -> false
            }
        }

        // thanh công cụ: lùi, tiến, tải lại, ô địa chỉ
        val tool = LinearLayout(this)
        tool.orientation = LinearLayout.HORIZONTAL
        tool.gravity = Gravity.CENTER_VERTICAL
        tool.setBackgroundColor(0xFF161B29.toInt())
        tool.setPadding(dp(4), dp(3), dp(6), dp(3))
        val b1 = btn("◀", 34) { web?.let { if (it.canGoBack()) it.goBack() } }
        val b2 = btn("▶", 34) { web?.let { if (it.canGoForward()) it.goForward() } }
        val b3 = btn("⟳", 34) { web?.reload() }
        btnBack = b1; btnFwd = b2
        tool.addView(b1); tool.addView(b2); tool.addView(b3)
        val box = EditText(this)
        box.setSingleLine(true)
        box.hint = "Tìm hoặc nhập địa chỉ"
        box.setHintTextColor(0x88FFFFFF.toInt())
        box.setTextColor(Color.WHITE)
        box.textSize = 14f
        box.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        box.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        box.setPadding(dp(12), 0, dp(12), 0)
        box.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xFF262E45.toInt()) }
        box.setSelectAllOnFocus(true)
        box.setOnEditorActionListener { v, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                web?.loadUrl(fix(v.text.toString()))
                v.clearFocus()
                try { (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0) } catch (e: Exception) { }
                true
            } else false
        }
        // cửa sổ không nhận bàn phím khi chưa chạm vào ô địa chỉ (để không chặn app bên dưới)
        box.setOnFocusChangeListener { _, f -> keyMode(f) }
        box.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_DOWN) keyMode(true); false }
        urlBox = box
        tool.addView(box, LinearLayout.LayoutParams(0, dp(36), 1f).apply { leftMargin = dp(4) })
        col.addView(tool, LinearLayout.LayoutParams(-1, dp(44)))

        // thanh tiến trình mảnh
        val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        pb.max = 100
        pb.progressTintList = ColorStateList.valueOf(0xFF6E5BFF.toInt())
        pb.progressBackgroundTintList = ColorStateList.valueOf(0x00000000)
        pb.visibility = View.INVISIBLE
        bar = pb
        col.addView(pb, LinearLayout.LayoutParams(-1, dp(2)))

        // trang web
        val wv = WebView(this)
        wv.setBackgroundColor(Color.WHITE)
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        try { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true) } catch (e: Throwable) { }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                val sc = u.scheme ?: return false
                if (sc == "http" || sc == "https" || sc == "about") return false
                try {
                    val i = if (sc == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, u)
                    i.addCategory(Intent.CATEGORY_BROWSABLE); i.component = null; i.selector = null
                    startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { }
                return true
            }
            override fun onPageStarted(v: WebView, url: String?, f: android.graphics.Bitmap?) {
                if (url != null && urlBox?.hasFocus() != true) urlBox?.setText(url)
                updNav()
            }
            override fun onPageFinished(v: WebView, url: String?) {
                updNav()
                if (url != null && url.startsWith("http")) prefs.edit().putString("pop_url", url).apply()
                try { CookieManager.getInstance().flush() } catch (e: Throwable) { }
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                bar?.progress = p
                bar?.visibility = if (p in 1..99) View.VISIBLE else View.INVISIBLE
            }
            override fun onReceivedTitle(v: WebView, t: String?) {
                if (!t.isNullOrBlank()) titleTv?.text = t
            }
        }
        // tải xuống: giao cho Siso Browser bản đầy đủ xử lý
        wv.setDownloadListener { url, _, _, _, _ ->
            try {
                startActivity(Intent(this, MainActivity::class.java).setAction(Intent.ACTION_VIEW)
                    .setData(Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) { }
        }
        wv.setOnTouchListener { _, e -> if (e.action == MotionEvent.ACTION_DOWN) keyMode(true); false }
        web = wv
        col.addView(wv, LinearLayout.LayoutParams(-1, 0, 1f))

        // tay nắm đổi cỡ ở góc phải dưới
        val grip = TextView(this)
        grip.text = "◢"
        grip.gravity = Gravity.CENTER
        grip.setTextColor(0xCCFFFFFF.toInt())
        grip.textSize = 14f
        grip.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0x66000000) }
        var gx = 0f; var gy = 0f; var gw = 0; var gh = 0
        grip.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { gx = e.rawX; gy = e.rawY; gw = lpr.width; gh = lpr.height; true }
                MotionEvent.ACTION_MOVE -> {
                    val loW = dp(200); val loH = dp(220)
                    val hiW = maxOf(loW, sw - lpr.x.coerceAtLeast(0)); val hiH = maxOf(loH, sh - lpr.y.coerceAtLeast(0))
                    lpr.width = (gw + (e.rawX - gx).toInt()).coerceIn(loW, hiW)
                    lpr.height = (gh + (e.rawY - gy).toInt()).coerceIn(loH, hiH)
                    try { w.updateViewLayout(frame, lpr) } catch (x: Exception) { }
                    true
                }
                MotionEvent.ACTION_UP -> { savePos(); true }
                else -> false
            }
        }
        frame.addView(grip, FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(6), dp(6)) })

        root = frame
        try { w.addView(frame, lpr) } catch (e: Exception) { stopSelf(); return }

        val saved = prefs.getString("pop_url", null)
        val first = when {
            !startUrl.isNullOrBlank() -> fix(startUrl)
            !saved.isNullOrBlank() -> saved
            else -> homeUrl()
        }
        wv.loadUrl(first)
        updNav()
    }

    private fun updNav() {
        btnBack?.alpha = if (web?.canGoBack() == true) 1f else 0.35f
        btnFwd?.alpha = if (web?.canGoForward() == true) 1f else 0.35f
    }

    /** Cửa sổ chỉ nhận bàn phím khi đang gõ ở ô địa chỉ; còn lại chạm xuyên xuống app bên dưới. */
    private fun keyMode(on: Boolean) {
        val l = lp ?: return
        val r = root ?: return
        l.flags = if (on) l.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else l.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try { wm?.updateViewLayout(r, l) } catch (e: Exception) { }
    }

    private fun front() {
        val r = root ?: return
        val l = lp ?: return
        try { wm?.removeView(r); wm?.addView(r, l) } catch (e: Exception) { }
    }

    private fun savePos() {
        val l = lp ?: return
        prefs.edit().putInt("pop_x", l.x).putInt("pop_y", l.y).putInt("pop_w", l.width).putInt("pop_h", l.height).apply()
    }

    /** ⤢ Mở trang hiện tại trong Siso Browser đầy đủ rồi đóng cửa sổ nổi. */
    private fun maximize() {
        val u = web?.url
        try {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!u.isNullOrBlank() && u.startsWith("http")) i.setAction(Intent.ACTION_VIEW).setData(Uri.parse(u))
            startActivity(i)
        } catch (e: Exception) { }
        stopSelf()
    }

    override fun onDestroy() {
        try {
            savePos()
            web?.stopLoading()
            root?.let { wm?.removeView(it) }
            web?.destroy()
            CookieManager.getInstance().flush()
        } catch (e: Throwable) { }
        web = null; root = null; lp = null
        super.onDestroy()
    }
}
