package com.siso.browser

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.MimeTypeMap
import android.widget.ArrayAdapter
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Quản lý tệp + kho lưu trữ (kiểu RS Duyệt tập tin và ZArchiver):
 *  - Duyệt bộ nhớ trong / thẻ nhớ, đường dẫn bấm được, sắp xếp, ẩn/hiện tệp ẩn, thư mục đánh dấu, tìm kiếm đệ quy.
 *  - Chọn nhiều tệp: sao chép, cắt, dán, xóa, đổi tên, chia sẻ, thông tin (kèm mã băm MD5/SHA).
 *  - Nén ZIP / TAR.GZ / TAR; xem nội dung và giải nén ZIP, JAR, APK, TAR, TAR.GZ, GZ (không cần thư viện ngoài).
 *  - Mở tệp văn bản bằng Siso Code, tệp khác bằng ứng dụng hệ thống.
 * Giao diện dựng bằng code (không XML), theo chủ đề sáng/tối và màu nhấn của trình duyệt.
 */
class FileManagerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_PATH = "fm_path"

        private val IMG = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "svg", "ico")
        private val VID = setOf("mp4", "mkv", "webm", "avi", "mov", "3gp", "flv", "m4v", "ts")
        private val AUD = setOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "amr", "mid")
        private val ARCH = setOf("zip", "jar", "cbz", "war", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz")
        private val TEXT = setOf(
            "txt", "md", "json", "xml", "html", "htm", "css", "js", "mjs", "ts", "tsx", "jsx", "kt", "kts", "java",
            "py", "log", "csv", "ini", "yml", "yaml", "sh", "gradle", "properties", "c", "cpp", "h", "hpp", "cs",
            "go", "rs", "php", "sql", "toml", "conf", "cfg", "svg", "bat", "lua", "rb", "swift", "vue"
        )
    }

    // ---------------------------------------------------------------- mô hình dữ liệu

    private class Ent(
        val f: File, val dir: Boolean, val size: Long, val mod: Long, val count: Int,
        val title: String = f.name, val extraSub: String? = null, val badge: String? = null
    )

    private class AEnt(val name: String, val dir: Boolean, val size: Long, val mod: Long)

    private class Prog { @Volatile var cancel = false; @Volatile var text = "" }

    // ---------------------------------------------------------------- màu theo chủ đề trình duyệt

    private val dk by lazy { SisoTheme.dark(this) }
    private val accent by lazy { SisoTheme.accent(this) }
    private val bg by lazy { SisoTheme.bg(dk) }
    private val topBg by lazy { if (dk) 0xFF1D2130.toInt() else 0xFFEEF0F6.toInt() }
    private val card by lazy { if (dk) 0xFF1D2130.toInt() else 0xFFFFFFFF.toInt() }
    private val selBg by lazy { androidx.core.graphics.ColorUtils.blendARGB(bg, accent, if (dk) 0.30f else 0.16f) }
    private val fg by lazy { if (dk) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt() }
    private val sub by lazy { if (dk) 0xFF9099B0.toInt() else 0xFF5C6378.toInt() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    private val sp by lazy { getSharedPreferences("siso", MODE_PRIVATE) }

    // ---------------------------------------------------------------- trạng thái

    private val bgPool = Executors.newCachedThreadPool()
    private var cwd: File? = null
    private var mode = 0                       // 0 = màn hình chính, 1 = thư mục, 2 = kết quả tìm kiếm
    private var all: List<Ent> = emptyList()
    private val picked = LinkedHashSet<String>()
    private var clip: List<File> = emptyList()
    private var clipCut = false
    private var sortMode = 0                   // 0 tên, 1 dung lượng, 2 ngày, 3 loại
    private var sortDesc = false
    private var showHidden = false
    private var loadToken = 0
    private var searchToken = 0
    private val scrollMem = HashMap<String, Int>()

    private lateinit var crumbs: LinearLayout
    private lateinit var crumbScroll: HorizontalScrollView
    private lateinit var subtitle: TextView
    private lateinit var searchBar: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var list: ListView
    private lateinit var refresh: SwipeRefreshLayout
    private lateinit var permBox: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var barScroll: HorizontalScrollView
    private lateinit var bar: LinearLayout
    private lateinit var adapter: RowAdapter
    private lateinit var header: LinearLayout

    private val vols: List<Pair<File, String>> by lazy { volumes() }
    private lateinit var nav: LinearLayout
    private val wide get() = resources.configuration.screenWidthDp >= 600

    // ---------------------------------------------------------------- vòng đời

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SisoTheme.applyBars(this, dk)
        sortMode = sp.getInt("fm_sort", 0)
        sortDesc = sp.getBoolean("fm_desc", false)
        showHidden = sp.getBoolean("fm_hidden", false)
        buildUi()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    picked.isNotEmpty() -> { picked.clear(); render() }
                    mode == 2 -> { closeSearch(); load(cwd, true) }
                    cwd != null -> goUp()
                    else -> finish()
                }
            }
        })

        val start = intent.getStringExtra(EXTRA_PATH)?.let { File(it) }
        if (start != null && start.isDirectory && hasAccess()) load(start) else load(null)
    }

    override fun onResume() {
        super.onResume()
        if (permBox.visibility == View.VISIBLE && hasAccess()) load(cwd)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (hasAccess()) load(cwd)
    }

    override fun onDestroy() {
        super.onDestroy()
        searchToken++
        loadToken++
    }

    // ---------------------------------------------------------------- quyền truy cập tệp

    private fun hasAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
            (Build.VERSION.SDK_INT >= 29 || ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED)

    private fun requestAccess() {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
            } else {
                androidx.core.app.ActivityCompat.requestPermissions(
                    this, arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), 91
                )
            }
        } catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) } catch (x: Exception) { toast("Hãy cấp quyền truy cập tệp cho Siso Browser trong Cài đặt") }
        }
    }

    // ---------------------------------------------------------------- dựng giao diện

    private fun tv(t: String, size: Float = 14f, c: Int = fg, bold: Boolean = false): TextView = TextView(this).apply {
        text = t; textSize = size; setTextColor(c)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun shape(c: Int, r: Int): GradientDrawable = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat() }

    private fun topBtn(label: String, on: () -> Unit): TextView = tv(label, 14f, accent, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(10), dp(12), dp(10))
        setOnClickListener { on() }
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)

        // thanh trên: quay lại + đường dẫn + nút
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(topBg)
        top.setPadding(dp(4), dp(4), dp(4), dp(0))
        top.addView(topBtn("‹") { onBackPressedDispatcher.onBackPressed() }.apply { textSize = 22f })
        crumbs = LinearLayout(this)
        crumbs.orientation = LinearLayout.HORIZONTAL
        crumbs.gravity = Gravity.CENTER_VERTICAL
        crumbScroll = HorizontalScrollView(this)
        crumbScroll.isHorizontalScrollBarEnabled = false
        crumbScroll.addView(crumbs)
        top.addView(crumbScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(topBtn("Tìm") { toggleSearch() })
        top.addView(topBtn("Mới") { createMenu() })
        top.addView(topBtn("⋮") { moreMenu() }.apply { textSize = 18f })
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        subtitle = tv("", 12f, sub)
        subtitle.setBackgroundColor(topBg)
        subtitle.setPadding(dp(16), dp(2), dp(16), dp(8))
        root.addView(subtitle, LinearLayout.LayoutParams(-1, -2))

        // thanh lệnh kiểu File Explorer
        bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        barScroll = HorizontalScrollView(this)
        barScroll.isHorizontalScrollBarEnabled = false
        barScroll.setBackgroundColor(topBg)
        barScroll.addView(bar)
        root.addView(barScroll, LinearLayout.LayoutParams(-1, -2))

        // thanh tìm kiếm
        searchBar = LinearLayout(this)
        searchBar.orientation = LinearLayout.HORIZONTAL
        searchBar.gravity = Gravity.CENTER_VERTICAL
        searchBar.setPadding(dp(12), dp(6), dp(12), dp(6))
        searchBar.setBackgroundColor(topBg)
        searchInput = EditText(this)
        searchInput.hint = "Tìm theo tên trong thư mục này"
        searchInput.setHintTextColor(sub)
        searchInput.setTextColor(fg)
        searchInput.textSize = 14f
        searchInput.isSingleLine = true
        searchInput.imeOptions = EditorInfo.IME_ACTION_SEARCH
        searchInput.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEARCH) { runSearch(searchInput.text.toString().trim()); true } else false
        }
        searchBar.addView(searchInput, LinearLayout.LayoutParams(0, -2, 1f))
        searchBar.addView(topBtn("Đóng") { closeSearch(); load(cwd, true) })
        searchBar.visibility = View.GONE
        root.addView(searchBar, LinearLayout.LayoutParams(-1, -2))

        // hàng tiêu đề cột như File Explorer, bấm để sắp xếp
        header = LinearLayout(this)
        header.setPadding(dp(12), dp(4), dp(12), dp(4))
        header.setBackgroundColor(topBg)
        header.visibility = View.GONE

        // danh sách (kéo xuống để làm mới)
        list = ListView(this)
        list.divider = null
        list.setBackgroundColor(bg)
        adapter = RowAdapter()
        list.adapter = adapter
        list.setOnItemClickListener { _, _, pos, _ -> onTap(adapter.getItem(pos)) }
        list.setOnItemLongClickListener { _, _, pos, _ -> onLong(adapter.getItem(pos)); true }
        refresh = SwipeRefreshLayout(this)
        refresh.setColorSchemeColors(accent)
        refresh.setOnRefreshListener { refresh.isRefreshing = false; if (mode == 1) load(cwd, false, true) }
        refresh.addView(list, ViewGroup.LayoutParams(-1, -1))

        emptyText = tv("Thư mục trống", 14f, sub)
        emptyText.gravity = Gravity.CENTER
        emptyText.visibility = View.GONE

        permBox = LinearLayout(this)
        permBox.orientation = LinearLayout.VERTICAL
        permBox.gravity = Gravity.CENTER
        permBox.setPadding(dp(28), dp(28), dp(28), dp(28))
        permBox.addView(tv("Cần quyền truy cập tệp", 17f, fg, true).apply { gravity = Gravity.CENTER })
        permBox.addView(tv("Để duyệt, sao chép, nén và giải nén tệp trong bộ nhớ máy, hãy cấp cho Siso Browser quyền truy cập tệp.", 13.5f, sub).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(16))
        })
        permBox.addView(Button(this).apply { text = "Cấp quyền"; setOnClickListener { requestAccess() } })
        permBox.visibility = View.GONE

        val content = android.widget.FrameLayout(this)
        content.addView(refresh, android.widget.FrameLayout.LayoutParams(-1, -1))
        content.addView(emptyText, android.widget.FrameLayout.LayoutParams(-1, -1))
        content.addView(permBox, android.widget.FrameLayout.LayoutParams(-1, -1))
        nav = LinearLayout(this)
        nav.orientation = LinearLayout.VERTICAL
        val navScroll = ScrollView(this)
        navScroll.setBackgroundColor(topBg)
        navScroll.addView(nav)
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        right.addView(header, LinearLayout.LayoutParams(-1, -2))
        right.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        val body = LinearLayout(this)
        body.orientation = LinearLayout.HORIZONTAL
        body.addView(navScroll, LinearLayout.LayoutParams(dp(if (wide) 170 else 96), -1))
        body.addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        setContentView(root)
    }

    private fun chip(label: String, danger: Boolean = false, on: () -> Unit): TextView =
        tv(label, 13f, if (danger) 0xFFD64545.toInt() else fg, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            background = shape(if (dk) 0xFF2A3045.toInt() else 0xFFFFFFFF.toInt(), 18)
            setOnClickListener { on() }
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(4), dp(6), dp(4), dp(6)) }
        }

    private fun updateBar() {
        bar.removeAllViews()
        buildHeader()
        buildNav()
        val inDir = mode == 1 && cwd != null
        val files = picked.map { File(it) }
        val has = files.isNotEmpty()
        fun cmd(label: String, on: Boolean, danger: Boolean = false, act: () -> Unit) {
            val c = chip(label, danger) { if (on) act() }
            c.alpha = if (on) 1f else 0.38f
            bar.addView(c)
        }
        cmd("Mới", inDir) { createMenu() }
        cmd("Cắt", has) { cutSel(files) }
        cmd("Sao chép", has) { copySel(files) }
        cmd(if (clip.isEmpty()) "Dán" else "Dán (${clip.size})", inDir && clip.isNotEmpty()) { paste() }
        cmd("Đổi tên", files.size == 1) { renameDialog(files[0]) }
        cmd("Chia sẻ", has) { share(files) }
        cmd("Xóa", has, true) { deleteDialog(files) }
        cmd("Nén", has) { compressDialog(files) }
        cmd("Thuộc tính", has) { showInfo(files) }
        cmd("Chọn hết", mode != 0 && all.isNotEmpty()) { selectAll() }
        cmd("Bỏ chọn", has) { picked.clear(); render() }
        cmd("Sắp xếp", mode != 0) { sortDialog() }
    }

    private fun copySel(files: List<File>) { clip = files; clipCut = false; picked.clear(); render(); toast("Đã chép ${files.size} mục") }
    private fun cutSel(files: List<File>) { clip = files; clipCut = true; picked.clear(); render(); toast("Đã cắt ${files.size} mục") }
    private fun selectAll() { picked.clear(); all.forEach { picked.add(it.f.path) }; render() }

    private fun buildNav() {
        nav.removeAllViews()
        fun item(label: String, path: String?, act: () -> Unit) {
            val t = tv(label, 12.5f, fg, path == cwd?.path)
            t.setPadding(dp(10), dp(11), dp(6), dp(11))
            if (path == cwd?.path) t.setBackgroundColor(selBg)
            t.setOnClickListener { closeSearch(); act() }
            nav.addView(t, LinearLayout.LayoutParams(-1, -2))
        }
        item("PC này", null) { load(null) }
        for (e in homeEntries()) item(e.title, e.f.path) { load(e.f) }
    }

    private fun buildHeader() {
        header.removeAllViews()
        header.visibility = if (mode == 0) View.GONE else View.VISIBLE
        fun col(t: String, key: Int, w: Int, weight: Float) {
            val arrow = if (sortMode == key) (if (sortDesc) " ▾" else " ▴") else ""
            header.addView(tv(t + arrow, 12f, sub, true).apply {
                setPadding(0, dp(6), 0, dp(6))
                setOnClickListener {
                    if (sortMode == key) sortDesc = !sortDesc else { sortMode = key; sortDesc = false }
                    all = sorted(all)
                    render()
                }
            }, LinearLayout.LayoutParams(w, -2, weight))
        }
        col("Tên", 0, 0, 1f)
        col("Ngày sửa", 2, dp(if (wide) 96 else 70), 0f)
        if (wide) col("Loại", 3, dp(80), 0f)
        col(if (wide) "Kích thước" else "Cỡ", 1, dp(if (wide) 80 else 52), 0f)
    }

    override fun dispatchKeyEvent(ev: android.view.KeyEvent): Boolean {
        if (ev.action != android.view.KeyEvent.ACTION_DOWN || currentFocus is EditText) return super.dispatchKeyEvent(ev)
        val files = picked.map { File(it) }
        val k = ev.keyCode
        when {
            ev.isCtrlPressed && k == android.view.KeyEvent.KEYCODE_C && files.isNotEmpty() -> copySel(files)
            ev.isCtrlPressed && k == android.view.KeyEvent.KEYCODE_X && files.isNotEmpty() -> cutSel(files)
            ev.isCtrlPressed && k == android.view.KeyEvent.KEYCODE_V && mode == 1 && clip.isNotEmpty() -> paste()
            ev.isCtrlPressed && k == android.view.KeyEvent.KEYCODE_A && mode != 0 -> selectAll()
            k == android.view.KeyEvent.KEYCODE_FORWARD_DEL && files.isNotEmpty() -> deleteDialog(files)
            k == android.view.KeyEvent.KEYCODE_F2 && files.size == 1 -> renameDialog(files[0])
            k == android.view.KeyEvent.KEYCODE_F5 && mode == 1 -> load(cwd, false, true)
            else -> return super.dispatchKeyEvent(ev)
        }
        return true
    }

    // ---------------------------------------------------------------- nạp danh sách

    private fun load(dir: File?, restore: Boolean = false, keepPicked: Boolean = false) {
        if (!keepPicked) picked.clear()
        searchToken++
        val tok = ++loadToken
        if (dir == null) {
            cwd = null; mode = 0
            all = homeEntries()
            render()
            return
        }
        cwd = dir; mode = 1
        if (!hasAccess()) { all = emptyList(); render(); return }
        bgPool.execute {
            val arr = try { dir.listFiles() } catch (e: Exception) { null }
            val res = arr?.filter { showHidden || !it.name.startsWith(".") }?.map { toEnt(it) }
            runOnUiThread {
                if (tok != loadToken) return@runOnUiThread
                if (res == null) toast("Không đọc được thư mục này")
                all = sorted(res ?: emptyList())
                render()
                val pos = if (restore) (scrollMem.remove(dir.path) ?: 0) else 0
                list.setSelection(pos)
            }
        }
    }

    private fun toEnt(f: File, rel: String? = null): Ent {
        val d = f.isDirectory
        return Ent(f, d, if (d) 0L else f.length(), f.lastModified(), if (d) (f.list()?.size ?: -1) else 0, f.name, rel)
    }

    private fun sorted(l: List<Ent>): List<Ent> {
        val cmp: Comparator<Ent> = when (sortMode) {
            1 -> compareBy<Ent>({ it.size }, { it.title.lowercase() })
            2 -> compareBy<Ent>({ it.mod }, { it.title.lowercase() })
            3 -> compareBy<Ent>({ extOf(it.f.name) }, { it.title.lowercase() })
            else -> compareBy<Ent> { it.title.lowercase() }
        }
        val c = if (sortDesc) cmp.reversed() else cmp
        return l.sortedWith(compareBy<Ent> { !it.dir }.then(c))
    }

    private fun homeEntries(): List<Ent> {
        val r = ArrayList<Ent>()
        for ((f, name) in vols) {
            if (!f.exists()) continue
            r.add(Ent(f, true, 0, 0, -1, name, storageLine(f), "💾"))
        }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val quick = listOf(
            File(dl, "SisoBrowser") to "Tải xuống của Siso",
            dl to "Tải xuống",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM) to "Ảnh chụp (DCIM)",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES) to "Hình ảnh",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS) to "Tài liệu",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) to "Nhạc",
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES) to "Video"
        )
        for ((f, name) in quick) if (f.isDirectory) r.add(Ent(f, true, 0, 0, -1, name, f.path, "📁"))
        for (p in marks().sorted()) {
            val f = File(p)
            if (f.isDirectory) r.add(Ent(f, true, 0, 0, -1, f.name, f.path, "★"))
        }
        return r
    }

    private fun volumes(): List<Pair<File, String>> {
        val r = ArrayList<Pair<File, String>>()
        val prim = Environment.getExternalStorageDirectory()
        r.add(prim to "Bộ nhớ trong")
        try {
            for (d in getExternalFilesDirs(null)) {
                if (d == null) continue
                val i = d.path.indexOf("/Android/")
                if (i > 0) {
                    val v = File(d.path.substring(0, i))
                    if (v.path != prim.path && r.none { it.first.path == v.path })
                        r.add(v to (if (r.size == 1) "Thẻ nhớ / USB" else "Thẻ nhớ ${r.size}"))
                }
            }
        } catch (e: Exception) { }
        return r
    }

    private fun storageLine(f: File): String = try {
        val s = StatFs(f.path)
        "Còn ${fmtSize(s.availableBytes)} / ${fmtSize(s.totalBytes)}"
    } catch (e: Exception) { f.path }

    private fun marks(): Set<String> = sp.getStringSet("fm_marks", emptySet()) ?: emptySet()

    private fun toggleMark(f: File) {
        val s = HashSet(marks())
        if (!s.add(f.path)) s.remove(f.path)
        sp.edit().putStringSet("fm_marks", s).apply()
        toast(if (s.contains(f.path)) "Đã đánh dấu thư mục, xem ở màn hình chính" else "Đã bỏ đánh dấu")
    }

    // ---------------------------------------------------------------- hiển thị

    private fun render() {
        buildCrumbs()
        val granted = hasAccess()
        permBox.visibility = if (!granted) View.VISIBLE else View.GONE
        refresh.visibility = if (granted) View.VISIBLE else View.GONE
        emptyText.visibility = if (granted && all.isEmpty()) View.VISIBLE else View.GONE
        emptyText.text = if (mode == 2) "Không tìm thấy kết quả" else "Thư mục trống"
        adapter.notifyDataSetChanged()
        subtitle.setTextColor(if (picked.isNotEmpty()) accent else sub)
        subtitle.text = when {
            picked.isNotEmpty() -> "${picked.size} mục đã chọn"
            mode == 0 -> "Chạm để mở, nhấn giữ để chọn nhiều mục"
            mode == 2 -> "${all.size} kết quả"
            else -> "${all.size} mục  ·  " + (cwd?.let { storageLine(it) } ?: "")
        }
        updateBar()
    }

    private fun buildCrumbs() {
        crumbs.removeAllViews()
        val c = cwd
        if (c == null) { crumbs.addView(tv("PC này", 16f, fg, true).apply { setPadding(dp(8), 0, dp(8), 0) }); return }
        val vol = vols.firstOrNull { c.path == it.first.path || c.path.startsWith(it.first.path + "/") }
        val stop = vol?.first ?: File("/")
        val chain = ArrayList<File>()
        var x: File? = c
        while (x != null) { chain.add(0, x); if (x.path == stop.path) break; x = x.parentFile }
        chain.forEachIndexed { i, f ->
            if (i > 0) crumbs.addView(tv("›", 15f, sub).apply { setPadding(dp(2), 0, dp(2), 0) })
            val label = if (f.path == stop.path) (vol?.second ?: "/") else f.name
            val last = i == chain.size - 1
            crumbs.addView(tv(label, 14.5f, if (last) fg else accent, last).apply {
                setPadding(dp(8), dp(8), dp(8), dp(8))
                if (!last) setOnClickListener { closeSearch(); load(f) }
            })
        }
        crumbScroll.post { crumbScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private inner class RowAdapter : BaseAdapter() {
        override fun getCount() = all.size
        override fun getItem(position: Int): Ent = all[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val e = all[position]
            val row = (convertView as? LinearLayout) ?: LinearLayout(this@FileManagerActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(7), dp(12), dp(7))
                minimumHeight = dp(42)
                val icon = tv("", 9f, Color.WHITE, true).apply { gravity = Gravity.CENTER }
                addView(icon, LinearLayout.LayoutParams(dp(28), dp(28)))
                val name = tv("", 13.5f, fg).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(8), 0, dp(6), 0) }
                addView(name, LinearLayout.LayoutParams(0, -2, 1f))
                val date = tv("", 11f, sub)
                addView(date, LinearLayout.LayoutParams(dp(if (wide) 96 else 70), -2))
                val kind = tv("", 11f, sub)
                addView(kind, LinearLayout.LayoutParams(dp(80), -2))
                val size = tv("", 11f, sub)
                addView(size, LinearLayout.LayoutParams(dp(if (wide) 80 else 52), -2))
                tag = arrayOf(icon, name, date, size, kind)
            }
            @Suppress("UNCHECKED_CAST")
            val t = row.tag as Array<TextView>
            val ext = extOf(e.f.name)
            val folder = e.dir && e.badge == null
            t[0].text = e.badge ?: if (folder) "📁" else ext.uppercase().take(4).ifEmpty { "TỆP" }
            t[0].textSize = if (folder) 20f else if (e.badge != null) 16f else 8.5f
            t[0].setTextColor(if (e.badge != null) accent else Color.WHITE)
            t[0].background = if (e.dir) null else shape(catColor(ext), 4)
            val detail = e.extraSub
            t[1].text = if (detail != null) "${e.title}\n$detail" else e.title
            val columns = if (mode == 0) View.GONE else View.VISIBLE
            t[2].visibility = columns
            t[3].visibility = columns
            t[4].visibility = if (mode != 0 && wide) View.VISIBLE else View.GONE
            t[4].text = if (e.dir) "Thư mục" else "Tệp " + ext.uppercase()
            t[2].text = if (e.mod > 0) SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(e.mod)) else ""
            t[3].text = if (!e.dir) fmtSize(e.size) else if (e.count >= 0) "${e.count} mục" else ""
            row.background = if (picked.contains(e.f.path)) shape(selBg, 0) else null
            return row
        }
    }

    private fun catColor(ext: String): Int = when {
        ext in IMG -> 0xFF2E9E6B.toInt()
        ext in VID -> 0xFF7B52D6.toInt()
        ext in AUD -> 0xFFD6528F.toInt()
        ext == "apk" -> 0xFF2EA043.toInt()
        ext in ARCH -> 0xFFE08A1E.toInt()
        ext in TEXT -> 0xFF3B82D6.toInt()
        ext == "pdf" -> 0xFFD64545.toInt()
        else -> 0xFF7A8499.toInt()
    }

    // ---------------------------------------------------------------- thao tác chạm

    private fun onTap(e: Ent) {
        if (mode != 0 && picked.isNotEmpty()) { togglePick(e); return }
        if (e.dir) {
            cwd?.let { scrollMem[it.path] = list.firstVisiblePosition }
            if (mode == 2) closeSearch()
            load(e.f)
        } else openFile(e.f)
    }

    private fun onLong(e: Ent) {
        if (mode == 0) {
            if (marks().contains(e.f.path)) {
                AlertDialog.Builder(this).setTitle(e.title).setMessage("Bỏ đánh dấu thư mục này?")
                    .setPositiveButton("Bỏ đánh dấu") { _, _ -> toggleMark(e.f); load(null) }
                    .setNegativeButton("Hủy", null).show()
            }
            return
        }
        if (picked.isNotEmpty()) { togglePick(e); return }
        itemMenu(e)
    }

    private fun itemMenu(e: Ent) {
        val f = e.f
        val dir = f.parentFile ?: return
        val acts = ArrayList<Pair<String, () -> Unit>>()
        acts.add("Mở" to { onTap(e) })
        if (!e.dir) {
            acts.add("Kích hoạt" to { FileOpen.activate(this, f) })
            acts.add("Mở bằng app khác" to { FileOpen.openWith(this, f) })
        }
        acts.add("Nhân đôi" to {
            runJob("Đang nhân đôi") { p -> copyRec(f, uniqueIn(dir, f.name), p); "Đã nhân đôi" }
        })
        acts.add("Cắt" to { cutSel(listOf(f)) })
        acts.add("Sao chép" to { copySel(listOf(f)) })
        if (clip.isNotEmpty() && mode == 1) acts.add("Dán" to { paste() })
        acts.add("Đổi tên" to { renameDialog(f) })
        acts.add("Nén" to { compressDialog(listOf(f)) })
        if (!e.dir) acts.add("Chia sẻ" to { share(listOf(f)) })
        acts.add("Thuộc tính" to { showInfo(listOf(f)) })
        acts.add("Xóa" to { deleteDialog(listOf(f)) })
        acts.add("Chọn nhiều" to { togglePick(e) })
        AlertDialog.Builder(this).setTitle(f.name)
            .setItems(acts.map { it.first }.toTypedArray()) { _, i -> acts[i].second() }.show()
    }

    private fun togglePick(e: Ent) {
        if (!picked.add(e.f.path)) picked.remove(e.f.path)
        render()
    }

    private fun goUp() {
        val c = cwd ?: return
        val par = c.parentFile
        if (par == null || vols.any { it.first.path == c.path }) load(null) else load(par, true)
    }

    // ---------------------------------------------------------------- menu

    private fun moreMenu() {
        val items = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        items.add("Sắp xếp"); acts.add { sortDialog() }
        items.add(if (showHidden) "Ẩn tệp ẩn" else "Hiện tệp ẩn")
        acts.add { showHidden = !showHidden; sp.edit().putBoolean("fm_hidden", showHidden).apply(); if (mode == 1) load(cwd) else render() }
        val d = cwd
        if (d != null) {
            items.add(if (marks().contains(d.path)) "Bỏ đánh dấu thư mục này" else "Đánh dấu thư mục này")
            acts.add { toggleMark(d) }
            items.add("Làm mới"); acts.add { load(d, false, true) }
        }
        items.add("Về màn hình chính"); acts.add { closeSearch(); load(null) }
        AlertDialog.Builder(this).setItems(items.toTypedArray()) { _, i -> acts[i]() }.show()
    }

    private fun sortDialog() {
        val names = listOf("Tên", "Dung lượng", "Ngày sửa", "Loại")
        val labels = names.mapIndexed { i, n -> if (i == sortMode) n + (if (sortDesc) "  ▼" else "  ▲") else n }.map { Ic.cs(it) }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Sắp xếp (chạm lại để đảo chiều)").setItems(labels) { _, i ->
            if (i == sortMode) sortDesc = !sortDesc else { sortMode = i; sortDesc = false }
            sp.edit().putInt("fm_sort", sortMode).putBoolean("fm_desc", sortDesc).apply()
            all = sorted(all)
            render()
        }.show()
    }

    private fun createMenu() {
        val d = cwd
        if (d == null || mode == 0) { toast("Hãy mở một thư mục trước"); return }
        AlertDialog.Builder(this).setItems(arrayOf("Thư mục mới", "Tệp văn bản mới")) { _, i ->
            val isDir = i == 0
            askName(if (isDir) "Thư mục mới" else "Tệp văn bản mới", if (isDir) "Thư mục mới" else "tep_moi.txt", "Tạo") { n ->
                val f = File(d, n)
                if (!validName(n) || f.exists()) toast("Tên không hợp lệ hoặc đã tồn tại")
                else {
                    val ok = try { if (isDir) f.mkdirs() else f.createNewFile() } catch (e: IOException) { false }
                    if (!ok) toast("Không tạo được (thư mục có thể chỉ đọc)")
                    load(d, false, true)
                }
            }
        }.show()
    }

    private fun validName(n: String) = n.isNotBlank() && !n.contains('/') && n != "." && n != ".." && n.length <= 200

    private fun askName(title: String, initial: String, ok: String, done: (String) -> Unit) {
        val et = EditText(this)
        et.setText(initial)
        et.setSingleLine(true)
        et.setTextColor(fg)
        val box = LinearLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et, LinearLayout.LayoutParams(-1, -2))
        val dlg = AlertDialog.Builder(this).setTitle(title).setView(box)
            .setPositiveButton(ok) { _, _ -> done(et.text.toString().trim()) }
            .setNegativeButton("Hủy", null).create()
        dlg.show()
        et.requestFocus()
        et.setSelection(if (initial.contains('.') && !initial.startsWith(".")) initial.lastIndexOf('.') else initial.length)
        et.postDelayed({ (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(et, 0) }, 150)
    }

    // ---------------------------------------------------------------- tìm kiếm

    private fun toggleSearch() {
        if (mode == 0 || cwd == null) { toast("Hãy mở một thư mục trước để tìm"); return }
        if (searchBar.visibility == View.VISIBLE) { closeSearch(); load(cwd, true); return }
        searchBar.visibility = View.VISIBLE
        searchInput.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(searchInput, 0)
    }

    private fun closeSearch() {
        searchToken++
        searchBar.visibility = View.GONE
        searchInput.setText("")
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchInput.windowToken, 0)
        if (mode == 2) mode = 1
    }

    private fun runSearch(q: String) {
        val base = cwd ?: return
        if (q.isEmpty()) return
        val tok = ++searchToken
        picked.clear()
        subtitle.text = "Đang tìm..."
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(searchInput.windowToken, 0)
        bgPool.execute {
            val needle = q.lowercase()
            val res = ArrayList<Ent>()
            val stack = ArrayList<File>()
            stack.add(base)
            while (stack.isNotEmpty() && res.size < 1000 && tok == searchToken) {
                val d = stack.removeAt(stack.size - 1)
                val arr = (try { d.listFiles() } catch (e: Exception) { null }) ?: continue
                for (c in arr) {
                    if (!showHidden && c.name.startsWith(".")) continue
                    if (c.name.lowercase().contains(needle)) {
                        val rel = c.parentFile?.let { it.relativeTo(base).path }?.ifEmpty { "." } ?: "."
                        res.add(toEnt(c, rel))
                    }
                    if (c.isDirectory && !isLink(c)) stack.add(c)
                }
            }
            runOnUiThread {
                if (tok != searchToken) return@runOnUiThread
                all = sorted(res)
                mode = 2
                render()
                list.setSelection(0)
            }
        }
    }

    // ---------------------------------------------------------------- việc nền có hộp thoại tiến trình

    private fun busy(title: String): AlertDialog {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(dp(24), dp(16), dp(24), dp(8))
        box.addView(ProgressBar(this))
        box.addView(tv("Vui lòng chờ...", 14f, fg).apply { setPadding(dp(16), 0, 0, 0) })
        val d = AlertDialog.Builder(this).setTitle(title).setView(box).setCancelable(false).create()
        d.show()
        return d
    }

    /** Chạy [work] ở luồng nền với hộp thoại có nút Hủy; xong thì báo kết quả (hoặc gọi [done]) và nạp lại thư mục. */
    private fun runJob(title: String, reload: Boolean = true, done: ((String) -> Unit)? = null, work: (Prog) -> String) {
        val p = Prog()
        val msg = tv("Đang xử lý...", 14f, fg)
        msg.maxLines = 3
        msg.ellipsize = TextUtils.TruncateAt.MIDDLE
        val box = LinearLayout(this)
        box.orientation = LinearLayout.HORIZONTAL
        box.gravity = Gravity.CENTER_VERTICAL
        box.setPadding(dp(24), dp(16), dp(24), dp(8))
        box.addView(ProgressBar(this))
        box.addView(msg, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(16) })
        val dlg = AlertDialog.Builder(this).setTitle(title).setView(box).setCancelable(false)
            .setNegativeButton("Hủy", null).create()
        dlg.show()
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { p.cancel = true; p.text = "Đang hủy..." }
        val ui = Handler(Looper.getMainLooper())
        var finished = false
        val tick = object : Runnable {
            override fun run() { if (!finished) { if (p.text.isNotEmpty()) msg.text = p.text; ui.postDelayed(this, 200) } }
        }
        ui.post(tick)
        bgPool.execute {
            val res = try { work(p) } catch (e: Throwable) { "Lỗi: " + (e.message ?: e.javaClass.simpleName) }
            runOnUiThread {
                finished = true
                try { dlg.dismiss() } catch (e: Exception) { }
                if (done != null) done(res) else toast(if (p.cancel) "Đã hủy. $res" else res)
                if (reload && !isFinishing) { if (mode == 2) { closeSearch() }; load(cwd, false, false) }
            }
        }
    }

    // ---------------------------------------------------------------- sao chép / di chuyển / xóa / đổi tên

    private fun isLink(f: File): Boolean = try {
        val par = f.parentFile
        if (par == null) false else File(par.canonicalFile, f.name).path != f.canonicalPath
    } catch (e: IOException) { false }

    private fun pump(i: InputStream, o: OutputStream, p: Prog) {
        val b = ByteArray(65536)
        while (true) {
            val n = i.read(b)
            if (n < 0) break
            o.write(b, 0, n)
            if (p.cancel) break
        }
    }

    private fun splitExt(name: String): Pair<String, String> {
        val l = name.lowercase()
        for (e in listOf(".tar.gz", ".tar.bz2", ".tar.xz")) if (l.endsWith(e)) return name.dropLast(e.length) to name.takeLast(e.length)
        val i = name.lastIndexOf('.')
        return if (i > 0) name.substring(0, i) to name.substring(i) else name to ""
    }

    private fun uniqueIn(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val (base, ext) = if (f.isDirectory) name to "" else splitExt(name)
        var n = 1
        while (f.exists()) { f = File(dir, "$base ($n)$ext"); n++ }
        return f
    }

    private fun copyRec(src: File, dst: File, p: Prog) {
        if (p.cancel) return
        if (src.isDirectory) {
            if (isLink(src)) return
            if (!dst.exists() && !dst.mkdirs()) throw IOException("Không tạo được thư mục ${dst.name}")
            src.listFiles()?.forEach { copyRec(it, File(dst, it.name), p) }
        } else if (src.isFile) {
            p.text = src.name
            FileInputStream(src).use { i -> FileOutputStream(dst).use { o -> pump(i, o, p) } }
            dst.setLastModified(src.lastModified())
        }
    }

    private fun deleteRec(f: File, p: Prog? = null): Boolean {
        if (p?.cancel == true) return false
        if (f.isDirectory && !isLink(f)) f.listFiles()?.forEach { deleteRec(it, p) }
        p?.text = f.name
        return f.delete()
    }

    private fun paste() {
        val dir = cwd ?: return
        val items = clip
        val cut = clipCut
        runJob(if (cut) "Đang di chuyển" else "Đang sao chép", work = { p ->
            var n = 0
            val dc = dir.canonicalPath
            for (s in items) {
                if (p.cancel) break
                if (!s.exists()) continue
                val sc = s.canonicalPath
                if (s.isDirectory && (dc == sc || dc.startsWith("$sc/"))) throw IOException("Không thể dán thư mục vào chính nó")
                if (cut && s.parentFile?.canonicalPath == dc) continue
                val d = uniqueIn(dir, s.name)
                if (cut) {
                    if (!s.renameTo(d)) { copyRec(s, d, p); if (!p.cancel) deleteRec(s, p) }
                } else copyRec(s, d, p)
                n++
            }
            if (cut && !p.cancel) clip = emptyList()
            "Đã ${if (cut) "di chuyển" else "sao chép"} $n mục"
        })
    }

    private fun deleteDialog(files: List<File>) {
        val msg = if (files.size == 1) "Xóa \"${files[0].name}\"?" else "Xóa ${files.size} mục đã chọn?"
        AlertDialog.Builder(this).setTitle("Xóa vĩnh viễn").setMessage("$msg\nKhông thể hoàn tác.")
            .setPositiveButton("Xóa") { _, _ ->
                runJob("Đang xóa", work = { p ->
                    var n = 0
                    for (f in files) { if (p.cancel) break; if (deleteRec(f, p)) n++ }
                    if (n < files.size && !p.cancel) "Đã xóa $n/${files.size} mục (một số mục không xóa được)" else "Đã xóa $n mục"
                })
            }.setNegativeButton("Hủy", null).show()
    }

    private fun renameDialog(f: File) {
        askName("Đổi tên", f.name, "Đổi tên") { n ->
            val t = File(f.parentFile, n)
            when {
                n == f.name -> {}
                !validName(n) -> toast("Tên không hợp lệ")
                t.exists() -> toast("Đã có tệp trùng tên")
                f.renameTo(t) -> { picked.clear(); if (mode == 2) { closeSearch() }; load(cwd) }
                else -> toast("Không đổi tên được")
            }
        }
    }

    // ---------------------------------------------------------------- thông tin, mã băm, chia sẻ

    private fun sizeOf(f: File, counts: LongArray) {
        if (f.isDirectory) {
            counts[1]++
            if (!isLink(f)) f.listFiles()?.forEach { sizeOf(it, counts) }
        } else { counts[0]++; counts[2] += f.length() }
    }

    private fun showInfo(files: List<File>) {
        if (files.isEmpty()) return
        val head: String = if (files.size == 1) {
            val f = files[0]
            "Tên: ${f.name}\nVị trí: ${f.parent}\nLoại: ${if (f.isDirectory) "Thư mục" else mimeOf(f)}\n" +
                "Sửa lần cuối: ${fmtDate(f.lastModified())}\nQuyền: ${if (f.canRead()) "đọc " else ""}${if (f.canWrite()) "ghi" else ""}"
        } else "${files.size} mục đã chọn"
        val b = AlertDialog.Builder(this).setTitle("Thông tin").setMessage("$head\nDung lượng: đang tính...")
        if (files.size == 1 && files[0].isFile) b.setNeutralButton("Mã băm") { _, _ -> hashDialog(files[0]) }
        b.setPositiveButton("Đóng", null)
        val dlg = b.show()
        bgPool.execute {
            val c = LongArray(3)
            files.forEach { sizeOf(it, c) }
            runOnUiThread {
                try { dlg.setMessage("$head\nDung lượng: ${fmtSize(c[2])}  (${c[0]} tệp, ${c[1]} thư mục)") } catch (e: Exception) { }
            }
        }
    }

    private fun hashDialog(f: File) {
        runJob("Đang tính mã băm", reload = false, done = { res ->
            AlertDialog.Builder(this).setTitle(f.name).setMessage(res)
                .setPositiveButton("Sao chép") { _, _ ->
                    val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("hash", res))
                    toast("Đã sao chép")
                }.setNegativeButton("Đóng", null).show()
        }) { p ->
            val md5 = MessageDigest.getInstance("MD5")
            val s1 = MessageDigest.getInstance("SHA-1")
            val s256 = MessageDigest.getInstance("SHA-256")
            p.text = f.name
            FileInputStream(f).use { i ->
                val b = ByteArray(65536)
                while (true) {
                    val n = i.read(b)
                    if (n < 0) break
                    md5.update(b, 0, n); s1.update(b, 0, n); s256.update(b, 0, n)
                    if (p.cancel) return@runJob "Đã hủy"
                }
            }
            fun hex(d: ByteArray) = d.joinToString("") { String.format("%02x", it) }
            "MD5:\n${hex(md5.digest())}\n\nSHA-1:\n${hex(s1.digest())}\n\nSHA-256:\n${hex(s256.digest())}"
        }
    }

    private fun share(files: List<File>) {
        val fl = files.filter { it.isFile }
        if (fl.isEmpty()) { toast("Chỉ chia sẻ được tệp. Hãy nén thư mục thành ZIP rồi chia sẻ."); return }
        try {
            val uris = ArrayList<Uri>(fl.map { uriFor(it) })
            val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]).setType(mimeOf(fl[0]))
            else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris).setType("*/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Chia sẻ"))
        } catch (e: Exception) { toast("Không chia sẻ được: ${e.message}") }
    }

    // ---------------------------------------------------------------- mở tệp

    private fun uriFor(f: File): Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", f)

    private fun extOf(n: String) = if (n.contains('.')) n.substringAfterLast('.').lowercase() else ""

    private fun mimeOf(f: File): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extOf(f.name)) ?: "application/octet-stream"

    private fun openFile(f: File) {
        val ext = extOf(f.name)
        val kind = archKind(f)
        when {
            ext == "apk" -> AlertDialog.Builder(this).setTitle(f.name)
                .setItems(arrayOf("Cài đặt", "Xem nội dung (như tệp ZIP)", "Giải nén...")) { _, i ->
                    when (i) { 0 -> openExternal(f); 1 -> showArchive(f, "zip"); else -> extractDialog(f, "zip", "") }
                }.show()
            kind == "unsupported" -> AlertDialog.Builder(this).setTitle(f.name)
                .setMessage("Định dạng này (7z, RAR, BZ2, XZ) cần thư viện giải nén riêng nên bản này chưa hỗ trợ. Hiện app mở được ZIP, JAR, APK, TAR, TAR.GZ và GZ.")
                .setPositiveButton("Mở bằng ứng dụng khác") { _, _ -> openExternal(f) }
                .setNegativeButton("Đóng", null).show()
            kind != null -> AlertDialog.Builder(this).setTitle(f.name)
                .setItems(if (kind == "gz") arrayOf("Giải nén...") else arrayOf("Xem nội dung", "Giải nén...")) { _, i ->
                    if (kind == "gz" || i == 1) extractDialog(f, kind, "") else showArchive(f, kind)
                }.show()
            else -> FileOpen.view(this, f)
        }
    }

    private fun openText(f: File) {
        try {
            startActivity(
                Intent(this, CodeActivity::class.java).setAction(Intent.ACTION_EDIT)
                    .setDataAndType(uriFor(f), "text/plain")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            )
        } catch (e: Exception) { openExternal(f) }
    }

    private fun openExternal(f: File) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uriFor(f), mimeOf(f))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: Exception) { toast("Không có ứng dụng nào mở được tệp này") }
    }

    // ---------------------------------------------------------------- nén

    private fun compressDialog(files: List<File>) {
        val dir = cwd ?: return
        val et = EditText(this)
        et.setSingleLine(true)
        et.setTextColor(fg)
        et.setText(if (files.size == 1) splitExt(files[0].name).first else "Siso_${SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())}")
        val fmt = Spinner(this)
        fmt.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, arrayOf("ZIP", "TAR.GZ", "TAR (không nén)"))
        val lvl = Spinner(this)
        lvl.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, arrayOf("Mức nén: Thường", "Mức nén: Nhanh", "Mức nén: Tối đa", "Mức nén: Chỉ lưu"))
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        box.addView(fmt)
        box.addView(lvl)
        AlertDialog.Builder(this).setTitle("Nén ${files.size} mục").setView(box)
            .setPositiveButton("Nén") { _, _ ->
                val base = et.text.toString().trim().ifEmpty { "Siso_archive" }
                if (!validName(base)) { toast("Tên không hợp lệ"); return@setPositiveButton }
                val f = fmt.selectedItemPosition
                val level = when (lvl.selectedItemPosition) { 1 -> 1; 2 -> 9; 3 -> 0; else -> 6 }
                val ext = when (f) { 0 -> ".zip"; 1 -> ".tar.gz"; else -> ".tar" }
                val out = uniqueIn(dir, base + ext)
                picked.clear()
                runJob("Đang nén", work = { p ->
                    var ok = false
                    try {
                        when (f) {
                            0 -> ZipOutputStream(BufferedOutputStream(FileOutputStream(out), 65536)).use { z ->
                                z.setLevel(level)
                                for (s in files) addZip(z, s, s.name, out, p)
                            }
                            else -> {
                                val raw: OutputStream = BufferedOutputStream(FileOutputStream(out), 65536)
                                val os: OutputStream = if (f == 1) GZIPOutputStream(raw, 65536) else raw
                                os.use { o ->
                                    for (s in files) addTar(o, s, s.name, out, p)
                                    o.write(ByteArray(1024))
                                }
                            }
                        }
                        ok = !p.cancel
                    } finally {
                        if (!ok) out.delete()
                    }
                    if (p.cancel) "Đã hủy" else "Đã tạo ${out.name} (${fmtSize(out.length())})"
                })
            }.setNegativeButton("Hủy", null).show()
    }

    private fun addZip(z: ZipOutputStream, f: File, name: String, skip: File, p: Prog) {
        if (p.cancel || f.canonicalPath == skip.canonicalPath) return
        if (f.isDirectory) {
            val e = ZipEntry("$name/")
            e.time = f.lastModified()
            z.putNextEntry(e); z.closeEntry()
            if (!isLink(f)) f.listFiles()?.forEach { addZip(z, it, "$name/${it.name}", skip, p) }
        } else if (f.isFile) {
            p.text = f.name
            val e = ZipEntry(name)
            e.time = f.lastModified()
            z.putNextEntry(e)
            FileInputStream(f).use { pump(it, z, p) }
            z.closeEntry()
        }
    }

    private fun addTar(o: OutputStream, f: File, name: String, skip: File, p: Prog) {
        if (p.cancel || f.canonicalPath == skip.canonicalPath) return
        if (f.isDirectory) {
            tarHeader("$name/", 0, f.lastModified(), true, o)
            if (!isLink(f)) f.listFiles()?.forEach { addTar(o, it, "$name/${it.name}", skip, p) }
        } else if (f.isFile) {
            p.text = f.name
            val size = f.length()
            tarHeader(name, size, f.lastModified(), false, o)
            var left = size
            FileInputStream(f).use { i ->
                val b = ByteArray(65536)
                while (left > 0) {
                    val n = i.read(b, 0, minOf(b.size.toLong(), left).toInt())
                    if (n < 0) throw IOException("Tệp thay đổi khi đang nén: ${f.name}")
                    o.write(b, 0, n)
                    left -= n
                    if (p.cancel) return
                }
            }
            val r = (size % 512).toInt()
            if (r != 0) o.write(ByteArray(512 - r))
        }
    }

    private fun tarHeader(name: String, size: Long, mtime: Long, dir: Boolean, o: OutputStream) {
        val nb = name.toByteArray(Charsets.UTF_8)
        if (nb.size > 100) {                       // tên dài: dùng mục GNU 'L'
            val ln = ByteArray(nb.size + 1)
            System.arraycopy(nb, 0, ln, 0, nb.size)
            writeHdr("././@LongLink".toByteArray(), ln.size.toLong(), 0, 'L'.code.toByte(), o)
            o.write(ln)
            val r = ln.size % 512
            if (r != 0) o.write(ByteArray(512 - r))
        }
        writeHdr(nb, size, mtime, if (dir) '5'.code.toByte() else '0'.code.toByte(), o)
    }

    private fun putOct(h: ByteArray, off: Int, len: Int, v: Long) {
        val s = java.lang.Long.toOctalString(v).padStart(len - 1, '0')
        if (s.length > len - 1) throw IOException("Tệp quá lớn cho định dạng TAR")
        for (i in s.indices) h[off + i] = s[i].code.toByte()
        h[off + len - 1] = 0
    }

    private fun writeHdr(nameBytes: ByteArray, size: Long, mtime: Long, type: Byte, o: OutputStream) {
        val h = ByteArray(512)
        System.arraycopy(nameBytes, 0, h, 0, minOf(nameBytes.size, 100))
        putOct(h, 100, 8, if (type == '5'.code.toByte()) 493L else 420L)
        putOct(h, 108, 8, 0); putOct(h, 116, 8, 0)
        putOct(h, 124, 12, size)
        putOct(h, 136, 12, maxOf(mtime, 0L) / 1000)
        for (i in 148 until 156) h[i] = 32
        h[156] = type
        val magic = "ustar".toByteArray()
        System.arraycopy(magic, 0, h, 257, magic.size)
        h[263] = '0'.code.toByte(); h[264] = '0'.code.toByte()
        var sum = 0L
        for (b in h) sum += (b.toInt() and 0xff)
        val cs = String.format("%06o", sum)
        for (i in 0 until 6) h[148 + i] = cs[i].code.toByte()
        h[154] = 0; h[155] = 32
        o.write(h)
    }

    // ---------------------------------------------------------------- đọc kho lưu trữ

    private fun archKind(f: File): String? {
        val n = f.name.lowercase()
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> "tgz"
            n.endsWith(".tar") -> "tar"
            n.endsWith(".gz") -> "gz"
            n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".cbz") || n.endsWith(".war") -> "zip"
            n.endsWith(".7z") || n.endsWith(".rar") || n.endsWith(".bz2") || n.endsWith(".xz") -> "unsupported"
            else -> null
        }
    }

    private class Lim(val i: InputStream, var left: Long) : InputStream() {
        override fun read(): Int {
            if (left <= 0) return -1
            val r = i.read()
            if (r >= 0) left--
            return r
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = i.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
    }

    private fun readFull(i: InputStream, b: ByteArray): Boolean {
        var got = 0
        while (got < b.size) {
            val n = i.read(b, got, b.size - got)
            if (n < 0) return false
            got += n
        }
        return true
    }

    private fun skipFully(i: InputStream, count: Long) {
        var left = count
        val buf = ByteArray(8192)
        while (left > 0) {
            val s = i.skip(left)
            if (s > 0) { left -= s; continue }
            val n = i.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) return
            left -= n
        }
    }

    private fun cstr(h: ByteArray, off: Int, len: Int): String {
        var n = 0
        while (n < len && h[off + n].toInt() != 0) n++
        return String(h, off, n, Charsets.UTF_8)
    }

    private fun parseOct(h: ByteArray, off: Int, len: Int): Long {
        if ((h[off].toInt() and 0x80) != 0) {      // số nhị phân (tệp rất lớn)
            var v = (h[off].toInt() and 0x7f).toLong()
            for (k in 1 until len) v = (v shl 8) or (h[off + k].toLong() and 0xff)
            return v
        }
        val s = cstr(h, off, len).trim()
        return if (s.isEmpty()) 0L else (s.toLongOrNull(8) ?: 0L)
    }

    /** Duyệt từng mục trong tệp TAR (hoặc TAR.GZ). [cb] trả false để dừng. */
    private fun eachTar(f: File, gz: Boolean, cb: (String, Boolean, Long, Long, InputStream) -> Boolean) {
        var ins: InputStream = BufferedInputStream(FileInputStream(f), 65536)
        if (gz) ins = GZIPInputStream(ins, 65536)
        ins.use { i ->
            val h = ByteArray(512)
            var longName: String? = null
            var paxPath: String? = null
            while (true) {
                if (!readFull(i, h)) break
                if (h.all { it.toInt() == 0 }) break
                var name = cstr(h, 0, 100)
                if (cstr(h, 257, 6).startsWith("ustar")) {
                    val pre = cstr(h, 345, 155)
                    if (pre.isNotEmpty()) name = "$pre/$name"
                }
                val size = parseOct(h, 124, 12)
                val type = (h[156].toInt() and 0xff).toChar()
                val mod = parseOct(h, 136, 12) * 1000
                val lim = Lim(i, size)
                when (type) {
                    'L' -> longName = String(lim.readBytes(), Charsets.UTF_8).trimEnd('\u0000')
                    'x' -> paxPath = Regex("(?m)^\\d+ path=(.*)$").find(String(lim.readBytes(), Charsets.UTF_8))?.groupValues?.get(1)
                    'g' -> { }
                    else -> {
                        val real = longName ?: paxPath ?: name
                        longName = null; paxPath = null
                        val isDir = type == '5' || real.endsWith("/")
                        if (type == '0' || type == '\u0000' || type == '7' || isDir) {
                            if (!cb(real, isDir, size, mod, lim)) return
                        }
                    }
                }
                skipFully(i, lim.left + (512 - size % 512) % 512)
            }
        }
    }

    private fun listArchive(f: File, kind: String): List<AEnt> {
        val r = ArrayList<AEnt>()
        if (kind == "zip") {
            ZipFile(f).use { z ->
                val en = z.entries()
                while (en.hasMoreElements()) { val e = en.nextElement(); r.add(AEnt(e.name, e.isDirectory, e.size, e.time)) }
            }
        } else {
            eachTar(f, kind == "tgz") { n, d, s, m, _ -> r.add(AEnt(n, d, s, m)); r.size < 200000 }
        }
        return r
    }

    private fun safeOut(dest: File, name: String): File? {
        val clean = name.replace('\\', '/').trimStart('/')
        if (clean.isEmpty()) return null
        val out = File(dest, clean)
        val dc = dest.canonicalPath
        val oc = out.canonicalPath
        return if (oc == dc || oc.startsWith(dc + File.separator)) out else null   // chặn ../ thoát khỏi thư mục đích
    }

    /** Giải nén mục có tên bắt đầu bằng [prefix] ([exact]: chỉ đúng mục đó). Trả về số tệp. */
    private fun extractTo(arch: File, kind: String, dest: File, prefix: String, exact: Boolean, p: Prog): Int {
        var n = 0
        fun want(name: String) = if (exact) name == prefix else (prefix.isEmpty() || name.startsWith(prefix))
        dest.mkdirs()
        when (kind) {
            "zip" -> ZipFile(arch).use { z ->
                val en = z.entries()
                while (en.hasMoreElements() && !p.cancel) {
                    val e = en.nextElement()
                    if (!want(e.name)) continue
                    val out = safeOut(dest, e.name) ?: continue
                    if (e.isDirectory) { out.mkdirs(); continue }
                    out.parentFile?.mkdirs()
                    p.text = e.name
                    z.getInputStream(e).use { i -> FileOutputStream(out).use { o -> pump(i, o, p) } }
                    if (e.time > 0) out.setLastModified(e.time)
                    n++
                }
            }
            "gz" -> {
                val out = File(dest, splitExt(arch.name).first.ifEmpty { "giai_nen" })
                p.text = out.name
                GZIPInputStream(BufferedInputStream(FileInputStream(arch), 65536)).use { i -> FileOutputStream(out).use { o -> pump(i, o, p) } }
                n = 1
            }
            else -> eachTar(arch, kind == "tgz") { name, dir, _, mod, data ->
                if (p.cancel) false
                else {
                    if (want(name)) {
                        val out = safeOut(dest, name)
                        if (out != null) {
                            if (dir) out.mkdirs()
                            else {
                                out.parentFile?.mkdirs()
                                p.text = name
                                FileOutputStream(out).use { o -> pump(data, o, p) }
                                if (mod > 0) out.setLastModified(mod)
                                n++
                            }
                        }
                    }
                    true
                }
            }
        }
        return n
    }

    // ---------------------------------------------------------------- xem và giải nén kho lưu trữ

    private fun showArchive(f: File, kind: String, prefix: String = "", cache: List<AEnt>? = null) {
        if (cache == null) {
            val wait = busy("Đang đọc ${f.name}")
            bgPool.execute {
                val res = try { listArchive(f, kind) } catch (e: Throwable) { null }
                runOnUiThread {
                    try { wait.dismiss() } catch (e: Exception) { }
                    if (res == null) toast("Không đọc được tệp nén (có thể bị hỏng hoặc có mật khẩu)")
                    else showArchive(f, kind, "", res)
                }
            }
            return
        }
        val folders = java.util.TreeSet<String>()
        val files = ArrayList<AEnt>()
        for (e in cache) {
            val n = e.name.replace('\\', '/').trimStart('/')
            if (!n.startsWith(prefix) || n == prefix) continue
            val rest = n.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash >= 0) folders.add(rest.substring(0, slash)) else if (!e.dir) files.add(e)
        }
        files.sortBy { it.name.lowercase() }
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        if (prefix.isNotEmpty()) {
            labels.add(".. (lên một cấp)")
            acts.add {
                val up = prefix.trimEnd('/').substringBeforeLast('/', "")
                showArchive(f, kind, if (up.isEmpty()) "" else "$up/", cache)
            }
        }
        for (d in folders) { labels.add("$d/"); acts.add { showArchive(f, kind, "$prefix$d/", cache) } }
        for (e in files) {
            val shortName = e.name.trimStart('/').substring(prefix.length)
            labels.add("$shortName\n${fmtSize(e.size)}")
            acts.add { previewEntry(f, kind, e.name.trimStart('/')) }
        }
        val b = AlertDialog.Builder(this).setTitle(f.name + if (prefix.isEmpty()) "" else "  ›  $prefix")
        if (labels.isEmpty()) b.setMessage("Thư mục trống")
        else b.setItems(labels.toTypedArray()) { _, i -> acts[i]() }
        b.setPositiveButton("Giải nén tất cả") { _, _ -> extractDialog(f, kind, "") }
        if (prefix.isNotEmpty()) b.setNeutralButton("Giải nén thư mục này") { _, _ -> extractDialog(f, kind, prefix) }
        b.setNegativeButton("Đóng", null)
        b.show()
    }

    private fun previewEntry(arch: File, kind: String, entry: String) {
        val tmp = File(cacheDir, "fm_prev")
        runJob("Đang mở ${entry.substringAfterLast('/')}", reload = false, done = { res ->
            val out = safeOut(tmp, entry)
            if (out != null && out.isFile) {
                if (extOf(out.name) in TEXT) openText(out) else openExternal(out)
            } else toast(res)
        }) { p ->
            tmp.deleteRecursively()
            val n = extractTo(arch, kind, tmp, entry, true, p)
            if (n == 0) "Không giải nén được mục này" else "OK"
        }
    }

    private fun extractDialog(arch: File, kind: String, prefix: String) {
        val parent = arch.parentFile ?: return
        val base = splitExt(arch.name).first.ifEmpty { "giai_nen" }
        val items = if (kind == "gz") arrayOf("Tại đây (cùng thư mục)", "Chọn thư mục khác...")
        else arrayOf("Vào thư mục \"$base\"", "Tại đây (cùng thư mục, ghi đè nếu trùng)", "Chọn thư mục khác...")
        AlertDialog.Builder(this).setTitle("Giải nén").setItems(items) { _, i ->
            val choice = if (kind == "gz") i + 1 else i
            when (choice) {
                0 -> doExtract(arch, kind, uniqueIn(parent, base), prefix)
                1 -> doExtract(arch, kind, parent, prefix)
                else -> pickFolder(parent) { doExtract(arch, kind, it, prefix) }
            }
        }.setNegativeButton("Hủy", null).show()
    }

    private fun doExtract(arch: File, kind: String, dest: File, prefix: String) {
        runJob("Đang giải nén", work = { p ->
            val n = extractTo(arch, kind, dest, prefix, false, p)
            if (p.cancel) "Đã hủy sau khi giải nén $n tệp" else "Đã giải nén $n tệp vào ${dest.name}"
        })
    }

    /** Hộp chọn thư mục đơn giản (đích giải nén). */
    private fun pickFolder(start: File, onPick: (File) -> Unit) {
        var cur = start
        fun show() {
            val subs = (try { cur.listFiles() } catch (e: Exception) { null })
                ?.filter { it.isDirectory && !it.name.startsWith(".") }?.sortedBy { it.name.lowercase() } ?: emptyList()
            val atRoot = vols.any { it.first.path == cur.path } || cur.parentFile == null
            val labels = ArrayList<String>()
            if (!atRoot) labels.add(".. (lên một cấp)")
            subs.forEach { labels.add(it.name + "/") }
            val b = AlertDialog.Builder(this).setTitle(cur.path)
            if (labels.isEmpty()) b.setMessage("Không có thư mục con")
            else b.setItems(labels.toTypedArray()) { _, i ->
                if (!atRoot && i == 0) cur = cur.parentFile ?: cur else cur = subs[i - (if (atRoot) 0 else 1)]
                show()
            }
            b.setPositiveButton("Chọn thư mục này") { _, _ -> onPick(cur) }
            b.setNegativeButton("Hủy", null)
            b.show()
        }
        show()
    }

    // ---------------------------------------------------------------- định dạng

    private fun fmtSize(b: Long): String {
        if (b < 1024) return "$b B"
        val u = arrayOf("KB", "MB", "GB", "TB")
        var v = b.toDouble() / 1024
        var i = 0
        while (v >= 1024 && i < u.size - 1) { v /= 1024; i++ }
        return String.format(Locale("vi", "VN"), "%.1f %s", v, u[i])
    }

    private fun fmtDate(t: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(t))
}
