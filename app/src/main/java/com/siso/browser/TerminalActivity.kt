package com.siso.browser

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File

/**
 * Terminal của SISO: chạy shell có sẵn của Android (sh + toybox) trong thư mục riêng của app, không cần root.
 * Tùy biến qua tệp ~/.sisorc (lời nhắc PS1, màu, cỡ chữ, alias, biến môi trường).
 * Các nút Sửa cấu hình / Khôi phục là giao diện gốc của app nên luôn dùng được dù .sisorc bị sửa hỏng.
 */
class TerminalActivity : AppCompatActivity() {

    companion object {
        const val DEFAULT_RC = """# SISO Terminal - tệp cấu hình. Sửa thoải mái; nếu hỏng cứ bấm nút Khôi phục.
# Lời nhắc: \u = tên người dùng, \h = tên máy, \w = thư mục hiện tại
PS1='\u@\h:\w$ '
# Lời nhắc khi ở chế độ Linux (Alpine)
PS1_LINUX='\u@\h:\w# '
# Màu nền, màu chữ, cỡ chữ
BG=#0C0F14
FG=#C9D1D9
FONT_SIZE=13
# Lệnh tắt
alias ll='ls -la'
alias la='ls -a'
alias ..='cd ..'
alias cls='clear'
# Biến môi trường
export EDITOR=edit
export LANG=C.UTF-8
"""
        const val README = """Chào mừng đến SISO Terminal.

- Đây là shell có sẵn của Android (sh + toybox), chạy không cần root, trong thư mục riêng của app.
- Gõ  help  để xem lệnh của SISO Terminal.
- Sửa tệp ~/.sisorc (nút bánh răng) để đổi lời nhắc, màu, cỡ chữ, alias.
- Lỡ làm hỏng? Nút Khôi phục đưa mọi thứ về như mới.
"""
    }

    private lateinit var home: File
    private lateinit var cwd: File
    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var input: EditText
    private lateinit var promptView: TextView
    private val ui = Handler(Looper.getMainLooper())
    private val cfg = HashMap<String, String>()
    private val aliases = LinkedHashMap<String, String>()
    private val envx = LinkedHashMap<String, String>()
    private val hist = ArrayList<String>()
    private var hpos = 0
    private lateinit var linux: LinuxEnv
    private lateinit var modeBtn: TextView
    private var linuxMode = false
    private var linuxCwd = "/root"
    @Volatile private var proc: Process? = null
    @Volatile private var killed = false
    private var fg = 0xFFC9D1D9.toInt()
    private var bg = 0xFF0C0F14.toInt()
    private val ansi = Regex("\u001B\\[[0-9;?]*[A-Za-z]")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        home = File(filesDir, "terminal/home")
        linux = LinuxEnv(this)
        ensureHome(false)
        cwd = home
        buildUi()
        loadRc()
        applyTheme()
        banner()
        updatePrompt()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { proc?.destroy(); finish() }
        })
    }

    override fun onDestroy() { proc?.destroy(); super.onDestroy() }

    // ------------------------------------------------------------ giao diện

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun btn(label: String, onClick: () -> Unit): TextView {
        val t = TextView(this)
        t.text = label
        t.setTextColor(0xFFE6EDF3.toInt())
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(12), dp(8), dp(12), dp(8))
        t.setBackgroundColor(0xFF21262D.toInt())
        t.setOnClickListener { onClick() }
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.setMargins(dp(3), dp(3), dp(3), dp(3))
        t.layoutParams = lp
        return t
    }

    /** Hỏi AI về phần đầu ra gần nhất của terminal (giải thích lỗi, gợi ý lệnh). */
    private fun askAi() {
        val tail = out.text.toString().takeLast(6000)
        Ai.showChat(this, "Hỏi AI về terminal", "Đầu ra gần nhất của terminal (Linux/Android shell):\n" + tail,
            listOf("Giải thích lỗi vừa rồi", "Gợi ý lệnh tiếp theo", "Tóm tắt kết quả"), null)
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true
        root.setBackgroundColor(0xFF010409.toInt())

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(0xFF161B22.toInt())
        val title = TextView(this)
        title.text = "  Terminal"
        title.setTextColor(0xFFE6EDF3.toInt())
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        title.typeface = Typeface.DEFAULT_BOLD
        top.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        modeBtn = btn("Android") { toggleMode() }
        top.addView(modeBtn)
        top.addView(btn("Tùy biến") { editFile(File(home, ".sisorc")) })
        top.addView(btn("✦ AI") { askAi() })
        top.addView(btn("Khôi phục") { restoreDialog() })
        top.addView(btn("✕") { proc?.destroy(); finish() })
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        out = TextView(this)
        out.typeface = Typeface.MONOSPACE
        out.setTextIsSelectable(true)
        out.setPadding(dp(10), dp(8), dp(10), dp(8))
        scroll = ScrollView(this)
        scroll.addView(out, ViewGroupLP.match())
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val keys = LinearLayout(this)
        keys.orientation = LinearLayout.HORIZONTAL
        keys.setBackgroundColor(0xFF161B22.toInt())
        keys.addView(btn("Ctrl+C") { stopProc() })
        keys.addView(btn("↑") { histMove(-1) })
        keys.addView(btn("↓") { histMove(1) })
        keys.addView(btn("Tab") { input.text.insert(input.selectionStart.coerceAtLeast(0), "\t") })
        keys.addView(btn("/") { input.text.insert(input.selectionStart.coerceAtLeast(0), "/") })
        keys.addView(btn("~") { input.text.insert(input.selectionStart.coerceAtLeast(0), "~") })
        keys.addView(btn("-") { input.text.insert(input.selectionStart.coerceAtLeast(0), "-") })
        val hs = android.widget.HorizontalScrollView(this)
        hs.addView(keys)
        root.addView(hs, LinearLayout.LayoutParams(-1, -2))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setBackgroundColor(0xFF0D1117.toInt())
        promptView = TextView(this)
        promptView.typeface = Typeface.MONOSPACE
        promptView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        promptView.setPadding(dp(8), 0, dp(4), 0)
        promptView.maxLines = 2
        row.addView(promptView, LinearLayout.LayoutParams(-2, -2))
        input = EditText(this)
        input.typeface = Typeface.MONOSPACE
        input.setSingleLine(true)
        input.background = null
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        input.imeOptions = EditorInfo.IME_ACTION_SEND
        input.setOnEditorActionListener { _, _, _ ->
            val s = input.text.toString(); input.setText(""); submit(s); true
        }
        row.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(row, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
    }

    private object ViewGroupLP { fun match() = android.view.ViewGroup.LayoutParams(-1, -2) }

    private fun applyTheme() {
        out.setBackgroundColor(bg)
        out.setTextColor(fg)
        val fs = (cfg["FONT_SIZE"]?.toFloatOrNull() ?: 13f).coerceIn(8f, 28f)
        out.setTextSize(TypedValue.COMPLEX_UNIT_SP, fs)
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, fs)
        input.setTextColor(fg)
        promptView.setTextColor(0xFF7EE787.toInt())
    }

    private fun append(s: String) {
        out.append(ansi.replace(s, ""))
        if (out.length() > 150000) out.text = out.text.subSequence(out.length() - 100000, out.length())
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun banner() {
        append("SISO Terminal - shell Android (sh/toybox), không cần root.\nGõ help để xem lệnh. Nút Khôi phục đưa mọi thứ về mặc định.\n\n")
    }

    // ------------------------------------------------------------ thư mục home & cấu hình

    private fun ensureHome(forceRc: Boolean) {
        home.mkdirs()
        File(home, "projects").mkdirs()
        val rc = File(home, ".sisorc")
        if (forceRc || !rc.exists()) rc.writeText(DEFAULT_RC)
        val rd = File(home, "README.txt")
        if (!rd.exists()) rd.writeText(README)
    }

    private fun unq(v: String): String {
        val s = v.trim()
        return if (s.length >= 2 && ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))) s.substring(1, s.length - 1) else s
    }

    private fun loadRc() {
        cfg.clear(); aliases.clear(); envx.clear()
        val lines = try { File(home, ".sisorc").readText().lines() } catch (e: Exception) { DEFAULT_RC.lines() }
        for (raw in lines) {
            try {
                val l = raw.trim()
                if (l.isEmpty() || l.startsWith("#")) continue
                if (l.startsWith("alias ")) {
                    val r = l.substring(6); val i = r.indexOf('=')
                    if (i > 0) aliases[r.substring(0, i).trim()] = unq(r.substring(i + 1))
                } else if (l.startsWith("export ")) {
                    val r = l.substring(7); val i = r.indexOf('=')
                    if (i > 0) envx[r.substring(0, i).trim()] = unq(r.substring(i + 1))
                } else {
                    val i = l.indexOf('=')
                    if (i > 0) cfg[l.substring(0, i).trim()] = unq(l.substring(i + 1))
                }
            } catch (e: Exception) { }
        }
        fun col(k: String, d: Int) = try { Color.parseColor(cfg[k] ?: "") } catch (e: Exception) { d }
        bg = col("BG", 0xFF0C0F14.toInt()); fg = col("FG", 0xFFC9D1D9.toInt())
        if (bg == fg) { bg = 0xFF0C0F14.toInt(); fg = 0xFFC9D1D9.toInt() }   // tránh chữ trùng màu nền
    }

    private fun reloadAll() { loadRc(); applyTheme(); updatePrompt() }

    private fun shortPath(): String {
        val p = cwd.absolutePath; val h = home.absolutePath
        return if (p == h) "~" else if (p.startsWith("$h/")) "~" + p.substring(h.length) else p
    }

    private fun updatePrompt() {
        if (linuxMode) {
            val lp = cfg["PS1_LINUX"] ?: "\\u@\\h:\\w# "
            val w = if (linuxCwd == "/root") "~" else if (linuxCwd.startsWith("/root/")) "~" + linuxCwd.substring(5) else linuxCwd
            promptView.text = lp.replace("\\u", "root").replace("\\h", "alpine").replace("\\w", w)
            return
        }
        val ps = cfg["PS1"] ?: "\\u@\\h:\\w$ "
        promptView.text = ps.replace("\\u", "siso").replace("\\h", "browser").replace("\\w", shortPath())
    }

    // ------------------------------------------------------------ chạy lệnh

    private fun histMove(d: Int) {
        if (hist.isEmpty()) return
        hpos = (hpos + d).coerceIn(0, hist.size)
        input.setText(if (hpos >= hist.size) "" else hist[hpos])
        input.setSelection(input.text.length)
    }

    private fun stopProc() {
        val p = proc
        if (p != null) { killed = true; p.destroy(); append("^C\n") } else toast("Không có lệnh nào đang chạy")
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun submit(line0: String) {
        append(promptView.text.toString() + line0 + "\n")
        var line = line0.trim()
        if (line.isEmpty()) return
        if (proc != null) { append("Đang có lệnh chạy, bấm Ctrl+C để dừng.\n"); return }
        hist.add(line); hpos = hist.size

        // mở rộng alias (tối đa 5 lần, không lặp)
        val seen = HashSet<String>()
        while (seen.size < 5) {
            val w = line.substringBefore(' ')
            val rest = if (line.contains(' ')) line.substring(line.indexOf(' ')) else ""
            val a = aliases[w] ?: break
            if (!seen.add(w)) break
            line = a + rest
        }

        val w = line.substringBefore(' ')
        val arg = line.substring(w.length).trim()
        when (w) {
            "clear" -> out.text = ""
            "exit" -> finish()
            "help" -> append(
                "Lệnh của SISO Terminal:\n" +
                "  cd [thư mục]    đổi thư mục\n" +
                "  edit <tệp>      sửa tệp văn bản ngay trong app\n" +
                "  config          sửa ~/.sisorc (lời nhắc, màu, alias)\n" +
                "  reset           khôi phục (cấu hình hoặc toàn bộ)\n" +
                "  history         xem lệnh đã gõ\n" +
                "  os [pc|pe]      mở SISO OS: chọn bản PC (máy tính) hoặc PE (điện thoại, launcher thật); đặt giao diện mặc định trong bảng chọn\n" +
                "  studio          mở Siso Studio: vẽ 2D, vector, giao diện, đa phương tiện, 3D\n" +
                "Nút Android/Linux trên thanh trên đổi giữa shell Android và Alpine Linux (apk add python3 git nano ...).\n" +
                "  clear, exit\n" +
                "Các lệnh khác (ls, cat, cp, mv, rm, mkdir, grep, ping, ...) chạy bằng shell của Android.\n" +
                "Giới hạn: không có root, không có apt/vim; các chương trình cần nhập liệu tương tác sẽ không chạy.\n")
            "os" -> when (arg.lowercase()) { "pc", "pe" -> OsDefault.start(this, arg.lowercase()); else -> OsDefault.open(this, true) }
            "studio" -> startActivity(android.content.Intent(this, StudioActivity::class.java))
            "history" -> append(hist.mapIndexed { i, s -> "  ${i + 1}  $s" }.joinToString("\n") + "\n")
            "config" -> editFile(File(home, ".sisorc"))
            "reset", "restore" -> restoreDialog()
            "edit" -> if (arg.isEmpty()) append("Dùng: edit <tệp>\n") else {
                if (linuxMode) { val f = linux.hostFile(arg, linuxCwd); if (f == null) append("edit: đường dẫn không hợp lệ\n") else editFile(f) }
                else editFile(resolve(arg))
            }
            "cd" -> if (linuxMode) runLinux(line) else {
                val t = if (arg.isEmpty() || arg == "~") home else resolve(arg)
                if (t.isDirectory) { cwd = t.canonicalFile; updatePrompt() } else append("cd: $arg: không có thư mục này\n")
            }
            else -> if (linuxMode) runLinux(line) else runShell(line)
        }
    }

    private fun osMenu() {
        AlertDialog.Builder(this)
            .setTitle("SISO OS")
            .setItems(arrayOf(
                "PC  -  bản máy tính (giao diện desktop)",
                "PE  -  bản điện thoại (launcher thật, có kích hoạt)"
            )) { _, which ->
                val mode = if (which == 0) "pc" else "pe"
                startActivity(android.content.Intent(this, OsActivity::class.java).putExtra(OsActivity.EXTRA_MODE, mode))
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private fun resolve(p: String): File {
        val q = if (p == "~") home.absolutePath else if (p.startsWith("~/")) home.absolutePath + p.substring(1) else p
        val f = File(q)
        return try { (if (f.isAbsolute) f else File(cwd, q)).canonicalFile } catch (e: Exception) { File(cwd, q) }
    }

    private fun runShell(cmd: String) {
        val pb = ProcessBuilder("/system/bin/sh", "-c", cmd)
        pb.directory(cwd)
        pb.redirectErrorStream(true)
        val env = pb.environment()
        env["HOME"] = home.absolutePath
        env["USER"] = "siso"
        env["TERM"] = "dumb"
        env["TMPDIR"] = cacheDir.absolutePath
        env["PWD"] = cwd.absolutePath
        env["PATH"] = (System.getenv("PATH") ?: "") + ":/system/bin:/system/xbin"
        envx.forEach { (k, v) -> if (Regex("[A-Za-z_][A-Za-z0-9_]*").matches(k)) env[k] = v }
        startProc(pb) { }
    }

    private fun runLinux(cmd: String) {
        if (!linux.installed()) { append("Linux chưa được cài. Bấm nút chế độ để tải Alpine.\n"); return }
        val pb = ProcessBuilder(linux.command(cmd, linuxCwd))
        pb.directory(filesDir)
        pb.redirectErrorStream(true)
        val env = pb.environment()
        env.putAll(linux.env())
        // cho phép người dùng chỉnh proot qua export PROOT_xxx=... trong .sisorc
        envx.forEach { (k, v) -> if (k.startsWith("PROOT_") && Regex("[A-Za-z_][A-Za-z0-9_]*").matches(k)) env[k] = v }
        startProc(pb) { linux.readCwd()?.let { linuxCwd = it } }
    }

    private fun startProc(pb: ProcessBuilder, after: () -> Unit) {
        killed = false
        Thread {
            try {
                val p = pb.start()
                proc = p
                try { p.outputStream.close() } catch (e: Exception) { }
                ui.postDelayed({ if (proc === p) { killed = true; p.destroy(); append("[quá 5 phút, đã dừng]\n") } }, 300000)
                val r = p.inputStream.bufferedReader()
                val buf = CharArray(4096)
                while (true) {
                    val n = r.read(buf)
                    if (n < 0) break
                    val s = String(buf, 0, n)
                    ui.post { append(s) }
                }
                val code = p.waitFor()
                ui.post {
                    if (code != 0 && !killed) append("[mã thoát $code]\n")
                    proc = null
                    after()
                    updatePrompt()
                }
            } catch (e: Exception) {
                ui.post { append("Lỗi chạy lệnh: ${e.message}\n"); proc = null }
            }
        }.start()
    }

    // ------------------------------------------------------------ chế độ Linux

    private fun setMode(l: Boolean) {
        linuxMode = l
        modeBtn.text = if (l) "Linux" else "Android"
        if (l) { linuxCwd = "/root"; append("[Chế độ Linux: Alpine chạy bằng proot, bạn là root giả trong thư mục riêng của app]\n") }
        else append("[Chế độ Android shell]\n")
        updatePrompt()
    }

    private fun toggleMode() {
        if (proc != null) { toast("Đang có lệnh chạy, bấm Ctrl+C trước"); return }
        if (linuxMode) { setMode(false); return }
        if (!linux.supported()) {
            append("Máy hoặc bản build này chưa hỗ trợ Linux (cần CPU ARM và libproot.so do workflow tải về lúc build).\n"); return
        }
        if (linux.installed()) { setMode(true); return }
        AlertDialog.Builder(this).setTitle("Cài Linux (Alpine)?")
            .setMessage("Tải Alpine Linux khoảng 4 MB từ alpinelinux.org rồi giải nén vào bộ nhớ riêng của app. Cần có mạng, chỉ làm một lần.")
            .setPositiveButton("Tải và cài") { _, _ -> installLinux(true) }
            .setNegativeButton("Hủy", null).show()
    }

    private fun installLinux(thenEnter: Boolean) {
        append("\n== Cài Alpine Linux ==\n")
        Thread {
            val err = linux.install { m -> ui.post { append(m) } }
            ui.post {
                if (err != null) append("Cài thất bại: $err\n")
                else if (thenEnter) setMode(true)
            }
        }.start()
    }

    // ------------------------------------------------------------ sửa tệp & khôi phục

    private fun editFile(f: File) {
        if (f.isDirectory) { append("edit: ${f.name} là thư mục\n"); return }
        if (f.exists() && f.length() > 200 * 1024) { append("edit: tệp quá lớn (>200 KB)\n"); return }
        val et = EditText(this)
        et.typeface = Typeface.MONOSPACE
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        et.gravity = Gravity.TOP or Gravity.START
        et.minLines = 12
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        et.setText(try { if (f.exists()) f.readText() else "" } catch (e: Exception) { "" })
        val sv = ScrollView(this); sv.addView(et)
        AlertDialog.Builder(this).setTitle(f.name).setView(sv)
            .setPositiveButton("Lưu") { _, _ ->
                try {
                    f.parentFile?.mkdirs()
                    f.writeText(et.text.toString())
                    if (f.name == ".sisorc" && f.parentFile?.canonicalPath == home.canonicalPath) reloadAll()
                    toast("Đã lưu")
                } catch (e: Exception) { toast("Không lưu được: ${e.message}") }
            }
            .setNeutralButton("Mặc định") { _, _ ->
                if (f.name == ".sisorc") { restoreRc() }
            }
            .setNegativeButton("Hủy", null).show()
    }

    private fun restoreRc() {
        try { File(home, ".sisorc").writeText(DEFAULT_RC); reloadAll(); toast("Đã khôi phục cấu hình mặc định") }
        catch (e: Exception) { toast("Lỗi: ${e.message}") }
    }

    private fun restoreDialog() {
        val list = arrayListOf(
            "Khôi phục cấu hình (~/.sisorc về mặc định, giữ nguyên tệp của bạn)",
            "Khôi phục toàn bộ shell Android (xóa sạch thư mục home, về như mới cài)")
        if (linux.supported()) list.add("Khôi phục Linux (xóa Alpine cùng mọi gói đã cài, tải lại bản mới)")
        val items = list.toTypedArray()
        AlertDialog.Builder(this).setTitle("Khôi phục Terminal")
            .setItems(items) { _, i ->
                if (i == 0) restoreRc()
                else if (i == 2) AlertDialog.Builder(this).setTitle("Xóa Linux?")
                    .setMessage("Toàn bộ tệp và gói trong Alpine sẽ bị xóa, sau đó tải lại bản mới. Cần có mạng. Tệp của shell Android không bị ảnh hưởng.")
                    .setPositiveButton("Xóa và cài lại") { _, _ ->
                        proc?.destroy()
                        linuxMode = false; modeBtn.text = "Android"; updatePrompt()
                        Thread { linux.wipe(); ui.post { installLinux(true) } }.start()
                    }
                    .setNegativeButton("Hủy", null).show()
                else AlertDialog.Builder(this).setTitle("Xóa toàn bộ?")
                    .setMessage("Mọi tệp trong thư mục home của Terminal sẽ bị xóa và không lấy lại được.")
                    .setPositiveButton("Xóa và khôi phục") { _, _ ->
                        proc?.destroy()
                        try {
                            home.deleteRecursively()
                            ensureHome(true)
                            cwd = home
                            hist.clear(); hpos = 0
                            out.text = ""
                            reloadAll()
                            banner()
                            toast("Đã khôi phục toàn bộ")
                        } catch (e: Exception) { toast("Lỗi khôi phục: ${e.message}") }
                    }
                    .setNegativeButton("Hủy", null).show()
            }
            .setNegativeButton("Đóng", null).show()
    }
}
