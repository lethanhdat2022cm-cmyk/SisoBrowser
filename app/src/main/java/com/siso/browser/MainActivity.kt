package com.siso.browser

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.text.TextUtils
import android.speech.tts.TextToSpeech
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.StyleSpan
import android.util.Patterns
import android.util.Rational
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        const val HOME = "https://siso.home/"
        /** Launcher (SISO OS) gửi kèm để mở thẳng một tính năng của trình duyệt. */
        const val EXTRA_ACTION = "siso_action"
        const val PROFILE_DEFAULT = "Sói Trắng [Studio]"
        val TAB_POS = arrayOf("Trên cùng", "Dưới cùng", "Bên trái", "Bên phải")
        val ACCENTS = intArrayOf(0, 0xFF6E5BFF.toInt(), 0xFFE8710A.toInt(), 0xFFB744B8.toInt(), 0xFF3D9DB8.toInt(),
            0xFF2F6FE0.toInt(), 0xFFD64545.toInt(), 0xFF2A8A57.toInt(), 0xFF6F7F94.toInt())
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val SIGNIN_UA = "Mozilla/5.0 (Android 14; Mobile; rv:125.0) Gecko/125.0 Firefox/125.0"
        val ENGINES = listOf(
            "Google" to "https://www.google.com/search?q=",
            "Bing" to "https://www.bing.com/search?q=",
            "DuckDuckGo" to "https://duckduckgo.com/?q=",
            "Cốc Cốc" to "https://coccoc.com/search?query="
        )

        const val SCAN_JS = """(function(){var r=[],seen={};function add(u,t){if(!u||u.indexOf('http')!==0||seen[u])return;seen[u]=1;r.push({u:u,t:t});}
document.querySelectorAll('video').forEach(function(v){add(v.currentSrc||v.src,'v');v.querySelectorAll('source').forEach(function(s){add(s.src,'v')});});
document.querySelectorAll('audio').forEach(function(v){add(v.currentSrc||v.src,'v')});
document.querySelectorAll('img').forEach(function(i){if((i.naturalWidth||0)>=200&&(i.naturalHeight||0)>=150)add(i.currentSrc||i.src,'i')});
document.querySelectorAll('meta[property="og:image"],meta[property="og:video"]').forEach(function(m){add(m.content,m.getAttribute('property')==='og:video'?'v':'i')});
return JSON.stringify(r);})()"""

        const val STORE_URL = "https://soitrangstore.netlify.app/"
        const val DEFAULT_DIALS = "S\tSISO Store\thttps://soitrangstore.netlify.app/\nY\tYouTube\thttps://www.youtube.com\nF\tFacebook\thttps://www.facebook.com\nG\tGoogle\thttps://www.google.com\nW\tWikipedia\thttps://vi.wikipedia.org\nT\tTikTok\thttps://www.tiktok.com\nH\tGitHub\thttps://github.com\nD\tDịch\thttps://translate.google.com\nB\tBản đồ\thttps://www.google.com/maps"

        const val READER_JS = """(function(){var o=document.getElementById('__sisoR');if(o){o.remove();return;}
var a=document.querySelector('article')||document.querySelector('main')||document.body;
var d=document.createElement('div');d.id='__sisoR';
d.style.cssText='position:fixed;left:0;top:0;right:0;bottom:0;z-index:2147483646;overflow:auto;background:#fbf8f1;color:#222;padding:20px 18px 60px;font:18px/1.7 Georgia,serif';
var w=document.createElement('div');w.style.cssText='max-width:680px;margin:0 auto';
var h=document.createElement('h1');h.textContent=document.title;h.style.cssText='font-size:24px;line-height:1.3;margin:0 0 16px';w.appendChild(h);
a.querySelectorAll('h2,h3,p').forEach(function(e){var t=e.textContent.trim();if(t.length<2)return;var n=document.createElement(e.tagName==='P'?'p':'h3');n.textContent=t;n.style.margin='0 0 14px';w.appendChild(n);});
d.appendChild(w);document.documentElement.appendChild(d);})();"""

        const val AD_PICK_JS = """(function(){
if(window.__sisoPick)return;window.__sisoPick=1;
var box=document.createElement('div');
box.style.cssText='position:fixed;z-index:2147483646;pointer-events:none;border:2px solid #ff3b30;background:rgba(255,59,48,.25);display:none;box-sizing:border-box';
var bar=document.createElement('div');
bar.style.cssText='position:fixed;left:8px;right:8px;top:8px;z-index:2147483647;background:rgba(0,0,0,.88);color:#fff;font:14px sans-serif;padding:10px 12px;border-radius:12px;display:flex;align-items:center;gap:10px';
var msg=document.createElement('span');msg.style.flex='1';msg.textContent='Chạm vào quảng cáo cần ẩn';
var done=document.createElement('button');done.textContent='Xong';done.style.cssText='border:0;border-radius:8px;padding:6px 14px;font:14px sans-serif;background:#fff;color:#000';
bar.appendChild(msg);bar.appendChild(done);
document.documentElement.appendChild(box);document.documentElement.appendChild(bar);
var n=0;
function ok(e){return e&&e.nodeType===1&&e!==document.body&&e!==document.documentElement&&!bar.contains(e)&&e!==box;}
function show(e){if(!ok(e)){box.style.display='none';return;}var r=e.getBoundingClientRect();box.style.display='block';box.style.left=r.left+'px';box.style.top=r.top+'px';box.style.width=r.width+'px';box.style.height=r.height+'px';}
function sel(e){var p=[];while(e&&e.nodeType===1&&e!==document.body&&e!==document.documentElement){
if(e.id&&/^[A-Za-z][A-Za-z0-9_-]*$/.test(e.id)&&document.querySelectorAll('#'+e.id).length===1){p.unshift('#'+e.id);return p.join(' > ');}
var i=1,s=e;while((s=s.previousElementSibling)){if(s.tagName===e.tagName)i++;}
p.unshift(e.tagName.toLowerCase()+':nth-of-type('+i+')');e=e.parentElement;}
p.unshift('body');return p.join(' > ');}
function click(ev){if(bar.contains(ev.target))return;ev.preventDefault();ev.stopPropagation();var e=ev.target;if(!ok(e))return;
var s=sel(e);e.style.setProperty('display','none','important');box.style.display='none';
try{Siso.hideAd(s);}catch(x){}n++;msg.textContent='Đã ẩn '+n+' mục. Chạm tiếp hoặc bấm Xong';}
function touch(ev){if(bar.contains(ev.target))return;show(ev.target);}
document.addEventListener('click',click,true);document.addEventListener('touchstart',touch,true);document.addEventListener('touchmove',touch,true);
done.onclick=function(ev){ev.stopPropagation();document.removeEventListener('click',click,true);document.removeEventListener('touchstart',touch,true);document.removeEventListener('touchmove',touch,true);box.remove();bar.remove();window.__sisoPick=0;try{Siso.pickDone();}catch(x){}};
})();"""

        /** Đếm FPS thật của trang (requestAnimationFrame) để hiện trong thông số Hỗ trợ game. */
        const val FPS_JS = """(function(){if(window.__sisoFps)return;window.__sisoFps=1;var c=0,t=performance.now();
function f(n){c++;if(n-t>=1000){try{Siso.fps(Math.round(c*1000/(n-t)))}catch(e){}c=0;t=n}requestAnimationFrame(f)}
requestAnimationFrame(f)})();"""

        const val PIP_JS = """(function(){
if(window.__sisoPip)return;window.__sisoPip=1;
var b=document.createElement('div');b.setAttribute('data-siso','1');b.textContent='\u29C9';
b.style.cssText='position:fixed;z-index:2147483647;width:38px;height:38px;border-radius:19px;background:rgba(0,0,0,.65);color:#fff;font:22px/38px sans-serif;text-align:center;display:none;box-shadow:0 0 6px rgba(0,0,0,.5)';
var cur=null;
function best(){var bv=null,ba=0;document.querySelectorAll('video').forEach(function(v){var r=v.getBoundingClientRect();var w=Math.min(r.right,innerWidth)-Math.max(r.left,0);var h=Math.min(r.bottom,innerHeight)-Math.max(r.top,0);if(w>150&&h>90&&w*h>ba){ba=w*h;bv=v;}});return bv;}
function upd(){cur=best();if(!cur){b.style.display='none';return;}var r=cur.getBoundingClientRect();b.style.display='block';b.style.left=Math.max(0,Math.min(innerWidth-46,r.right-46))+'px';b.style.top=Math.max(0,r.top+8)+'px';}
b.addEventListener('click',function(e){e.stopPropagation();e.preventDefault();if(!cur)return;try{Siso.pip();}catch(x){}var f=cur.requestFullscreen||cur.webkitRequestFullscreen||cur.webkitEnterFullscreen;if(f)f.call(cur);},true);
document.documentElement.appendChild(b);setInterval(upd,500);
})();"""
    }

    inner class Tab(val incognito: Boolean) {
        lateinit var web: WebView
        lateinit var holder: SwipeRefreshLayout
        var title = "Tab mới"
        var url = HOME
        var desktop = false
        var lastAutoTr = ""
        var opener: Tab? = null   // tab cửa sổ bật lên (đăng nhập Google, OAuth…): đóng xong quay về tab mở nó
        val media = LinkedHashMap<String, String>()
        var thumb: Bitmap? = null
        var customName: String? = null
        var pinned = false
    }

    private inner class Bridge {
        @JavascriptInterface
        fun pip() { pipPending = true }

        @JavascriptInterface
        fun fps(n: Int) { GameAssist.webFps = n.coerceIn(0, 1000); GameAssist.webFpsAt = System.currentTimeMillis() }

        // Chỉ nhận khi người dùng đang ở chế độ chọn quảng cáo, và chỉ lưu cho trang đang mở.
        @JavascriptInterface
        fun hideAd(sel: String) {
            if (!adPicking || !Regex("^[#A-Za-z0-9_:()> .\\-]{1,500}$").matches(sel)) return
            val host = Uri.parse(cur?.url ?: return).host ?: return
            saveAdRule(host, sel)
        }

        @JavascriptInterface
        fun pickDone() { adPicking = false }

        // Nhận dữ liệu blob chỉ trong 60 giây sau khi người dùng chủ động bấm tải một liên kết blob.
        @JavascriptInterface
        fun blobData(name: String, mime: String, b64: String) {
            if (System.currentTimeMillis() - blobAsk > 60000) return
            blobAsk = 0
            dl.saveBase64(name, mime, b64)
        }

        @JavascriptInterface
        fun blobFail(msg: String) { runOnUiThread { toast("Không tải được tệp blob") } }

        // Tin tức cho trang bắt đầu. Cũng chỉ trả lời khi tab hiện tại là trang bắt đầu của Siso.
        @JavascriptInterface
        fun news(i: Int, seq: Int) {
            ui.post {
                if (!prefs.getBoolean("news", true)) return@post
                val tab = cur ?: return@post
                fun onHome() = cur === tab && Uri.parse(tab.url).host == "siso.home"
                if (!onHome()) return@post
                val idx = i.coerceIn(0, News.CATS.size - 1)
                val cached = newsCache[idx]
                if (cached != null) tab.web.evaluateJavascript("window.__news&&window.__news($seq,${cached.second})", null)
                if (cached != null && System.currentTimeMillis() - cached.first < 10 * 60 * 1000) return@post
                Thread {
                    val arr = News.fetch(idx)
                    ui.post {
                        if (arr.length() > 0) newsCache[idx] = System.currentTimeMillis() to arr.toString()
                        if (onHome() && (arr.length() > 0 || cached == null))
                            tab.web.evaluateJavascript("window.__news&&window.__news($seq,$arr)", null)
                    }
                }.start()
            }
        }

        // Gợi ý cho ô tìm kiếm ở trang bắt đầu. Chỉ trả lời khi tab hiện tại đang là trang bắt đầu của Siso,
        // để trang web khác không đọc được dấu trang hay lịch sử qua cầu nối này.
        @JavascriptInterface
        fun suggest(q: String, seq: Int) {
            val query = q.trim().take(200)
            if (query.isEmpty()) return
            ui.post {
                val tab = cur ?: return@post
                fun onHome() = cur === tab && Uri.parse(tab.url).host == "siso.home"
                if (!onHome()) return@post
                val local = localSuggest(query)
                val isUrl = query.startsWith("http") || (!query.contains(" ") && query.contains("."))
                val remoteOk = prefs.getBoolean("suggest", true) && !tab.incognito && !isUrl
                val engine = ENGINES[prefs.getInt("engine", 0)].first
                val key = engine + "|" + query.lowercase()
                fun push(remote: List<String>) {
                    if (!onHome()) return
                    val seen = local.map { it.text.lowercase() }.toHashSet()
                    val arr = JSONArray()
                    for (l in local) arr.put(JSONObject().put("t", l.text).put("k", l.kind).put("u", l.url ?: ""))
                    var n = local.size
                    for (r in remote) {
                        if (n >= 7) break
                        if (seen.add(r.lowercase())) { arr.put(JSONObject().put("t", r).put("k", 0).put("u", "")); n++ }
                    }
                    tab.web.evaluateJavascript("window.__sg&&window.__sg($seq,$arr)", null)
                }
                val cached = sugCache[key]
                push(cached ?: emptyList())
                if (!remoteOk || cached != null) return@post
                Thread {
                    val r = Suggest.remote(engine, query)
                    ui.post {
                        if (r.isNotEmpty()) sugCache[key] = r
                        push(r)
                    }
                }.start()
            }
        }
    }

    private lateinit var prefs: SharedPreferences
    private var blobAsk = 0L
    private val dl by lazy { Downloader(this) { toast(it) } }
    private lateinit var bookmarks: Store
    private lateinit var history: Store
    private lateinit var offline: Store
    private lateinit var readingList: Store
    @Volatile private var adPicking = false
    private lateinit var root: LinearLayout
    private lateinit var incogBar: TextView
    private lateinit var topBar: LinearLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var tabRow: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var urlBar: EditText
    private lateinit var progress: LoadBar
    private lateinit var loader: LoaderView
    private lateinit var suggestBox: LinearLayout
    private var loaderArmed = false
    private var loaderToken = 0
    private lateinit var padLayer: FrameLayout
    private lateinit var pad: PadView
    private lateinit var padBar: LinearLayout
    private lateinit var padCorner: LinearLayout
    private var padOn = false
    private var padEdit = false
    private var padEnteredGame = false
    private val padHeld = HashSet<Int>()
    private var quiet = false
    private var suggestSeq = 0
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    private var suggestTask: Runnable? = null
    private val sugCache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<String>>) = size > 40
    }
    private class Sug(val text: String, val kind: Int, val url: String?)
    private val newsCache = HashMap<Int, Pair<Long, String>>()
    private lateinit var content: FrameLayout
    private lateinit var tabsBtn: TextView
    private lateinit var plusBtn: TextView
    private lateinit var topDock: LinearLayout
    private lateinit var bottomDock: LinearLayout
    private lateinit var leftDock: LinearLayout
    private lateinit var rightDock: LinearLayout
    private lateinit var nightOverlay: View
    private var dragOverlay: FrameLayout? = null
    private val dragZones = arrayOfNulls<View>(4)
    private var dragging = false
    private var dragTarget = 0
    private var settingsPage = 0
    @Volatile private var lastBarToggle = 0L
    private lateinit var fab: TextView
    private val iconViews = mutableListOf<TextView>()
    private val tabs = mutableListOf<Tab>()
    private val closedTabs = ArrayDeque<Pair<String, String?>>()   // (địa chỉ, tên đã đặt) của tab thường vừa đóng
    private var cur: Tab? = null
    private var mobileUa = ""
    private var customView: View? = null
    private var customCb: WebChromeClient.CustomViewCallback? = null
    private var fullscreen: FrameLayout? = null
    @Volatile private var pipPending = false
    private var fileCb: ValueCallback<Array<Uri>>? = null
    private var tts: TextToSpeech? = null
    private var speaking = false
    private var gameMode = false
    private var switcher: FrameLayout? = null
    private var settingsView: FrameLayout? = null
    private var switcherPrivate = false
    private val closedTabs = ArrayDeque<String>()
    @Volatile private var blockedCount = 0
    private val upgradedHosts = HashSet<String>()
    private val httpOk = HashSet<String>()
    private var permCb: ((Boolean) -> Unit)? = null
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val cb = permCb
        permCb = null
        cb?.invoke(res.values.all { it })
    }

    private val chooser = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        fileCb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(r.resultCode, r.data))
        fileCb = null
    }
    private val codeLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data ?: return@registerForActivityResult
        val f = d.getStringExtra(CodeActivity.RESULT_FILE) ?: return@registerForActivityResult
        val base = d.getStringExtra(CodeActivity.RESULT_BASE)?.takeIf { it.startsWith("http") } ?: "https://code.siso/"
        val html = try { File(f).readText() } catch (e: Exception) { null } ?: return@registerForActivityResult
        newTab("about:blank", false)
        cur?.let { t ->
            t.web.loadDataWithBaseURL(base, html, "text/html", "utf-8", base)
            t.url = base
            setUrlText(display(base))
        }
    }
    private val pickBg = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) saveBg(uri)
    }
    private val pickBackup = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) importBackup(uri)
    }

    // ---- Ống kính AI (tìm thông tin / dịch ảnh) ----
    private var lens: Lens? = null
    private var lensPhotoUri: Uri? = null
    private val lensHost = object : Lens.Host {
        override fun pickGallery() { pickLens.launch("image/*") }
        override fun takePhoto() { lensTakePhoto() }
        override fun searchWeb(q: String) { newTab(ENGINES[prefs.getInt("engine", 0)].second + Uri.encode(q), false) }
    }
    private val pickLens = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) lensFromUri(uri)
    }
    private val takeLens = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = lensPhotoUri
        if (ok && u != null) lensFromUri(u)
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("siso", MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(nightMode(prefs.getInt("night", 1)))
        super.onCreate(savedInstanceState)
        bookmarks = Store(this, "bookmarks")
        history = Store(this, "history")
        offline = Store(this, "offline")
        readingList = Store(this, "reading")
        buildUi()
        autoSync(30L * 60 * 1000)
        applyNightFilter()
        applyProxy()
        applyKeepOn(prefs.getBoolean("keepon", false))
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { onBack() }
        })
        if (Build.VERSION.SDK_INT <= 28) requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), 1)
        // Mở lại các tab của phiên trước (nếu có); nếu đang mở app từ một liên kết (VIEW intent)
        // thì vẫn khôi phục các tab cũ ở nền rồi mở thêm tab cho liên kết đó lên trước.
        val fromIntent = intentTarget(intent)
        val restored = restoreSession()
        if (fromIntent != null) newTab(fromIntent, false) else if (!restored) newTab(HOME, false)
        if (savedInstanceState == null) runAction(intent?.getStringExtra(EXTRA_ACTION))
    }

    /** Mở thẳng một tính năng theo yêu cầu từ launcher SISO OS. */
    private fun runAction(a: String?) {
        when (a) {
            "newtab" -> newTab(HOME, false)
            "incognito" -> newTab(HOME, true)
            "bookmarks" -> showList(bookmarks, "Dấu trang (giữ để xóa)")
            "history" -> showList(history, "Lịch sử")
            "reading" -> showList(readingList, "Danh sách đọc (giữ để xóa)")
            "downloads" -> openDownloads()
            "offline" -> showOffline()
            "store" -> newTab(STORE_URL, false)
            "code" -> openCode(false)
            "html" -> openCode(true)
            "settings" -> showSettings()
            "appearance" -> showAppearance()
            "game" -> startActivity(Intent(this, GameActivity::class.java))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intentTarget(intent)?.let { newTab(it, false) }
        runAction(intent.getStringExtra(EXTRA_ACTION))
    }

    override fun onPause() {
        super.onPause()
        saveSession()
    }

    override fun onStop() {
        super.onStop()
        saveSession()
        autoSync(10L * 60 * 1000)
    }

    /** Lưu danh sách tab đang mở (bỏ qua tab ẩn danh) để khôi phục lại lần sau mở app. */
    private var updateCheckedAt = 0L

    /** Mỗi lần vào Siso Browser đều kiểm tra bản mới (cách nhau ít nhất 5 phút để GitHub không chặn). */
    override fun onStart() {
        super.onStart()
        val now = android.os.SystemClock.elapsedRealtime()
        if (updateCheckedAt == 0L || now - updateCheckedAt > 5 * 60_000L) {
            updateCheckedAt = now
            Updater.check(this, ::toast, true)
        }
    }

    private fun saveSession() {
        try {
            val arr = JSONArray()
            var curIdx = -1
            tabs.forEach { t ->
                if (t.incognito || t.opener != null) return@forEach
                if (t.url != HOME && !t.url.startsWith("http")) return@forEach
                val o = JSONObject()
                o.put("url", t.url)
                o.put("title", t.title)
                t.customName?.let { o.put("name", it) }
                o.put("pinned", t.pinned)
                arr.put(o)
                if (t === cur) curIdx = arr.length() - 1
            }
            prefs.edit().putString("session_tabs", arr.toString()).putInt("session_cur", curIdx).apply()
        } catch (e: Exception) { }
    }

    /** Mở lại các tab đã lưu ở lần thoát trước. Trả về true nếu khôi phục được ít nhất 1 tab. */
    private fun restoreSession(): Boolean {
        val raw = prefs.getString("session_tabs", null) ?: return false
        return try {
            val arr = JSONArray(raw)
            if (arr.length() == 0) return false
            val curIdx = prefs.getInt("session_cur", 0).coerceIn(0, arr.length() - 1)
            for (i in 0 until arr.length()) {
                val url = arr.getJSONObject(i).optString("url", HOME)
                newTab(url, false, foreground = (i == curIdx))
                val o = arr.getJSONObject(i)
                tabs.last().customName = o.optString("name").ifBlank { null }
                tabs.last().pinned = o.optBoolean("pinned")
            }
            true
        } catch (e: Exception) { false }
    }

    /** Địa chỉ cần mở từ intent: liên kết, chữ bôi đen ("Tìm bằng Siso") hoặc lệnh tìm kiếm web. */
    private fun intentTarget(i: Intent?): String? {
        if (i == null) return null
        val d = i.data
        if (d != null) return d.toString()
        val q = when (i.action) {
            Intent.ACTION_PROCESS_TEXT -> i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString()
            Intent.ACTION_WEB_SEARCH -> i.getStringExtra(android.app.SearchManager.QUERY)
            Intent.ACTION_SEND -> i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Regex("https?://\\S+").find(t)?.value ?: t }
            else -> null
        }?.trim()
        if (q.isNullOrEmpty()) return null
        return if (q.startsWith("http://") || q.startsWith("https://")) q
        else ENGINES[prefs.getInt("engine", 0)].second + Uri.encode(q)
    }

    /** Phím tắt cho bàn phím rời (máy tính bảng, DeX, Chromebook). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val e = event
        if (e != null && settingsView == null && switcher == null && !padOn && !gameMode) {
            val t = cur
            if (e.isCtrlPressed) {
                when (keyCode) {
                    KeyEvent.KEYCODE_T -> { if (e.isShiftPressed) reopenTab() else newTab(HOME, false); return true }
                    KeyEvent.KEYCODE_N -> { newTab(HOME, e.isShiftPressed); return true }
                    KeyEvent.KEYCODE_W -> { if (t != null) closeTab(t); return true }
                    KeyEvent.KEYCODE_L -> { urlBar.requestFocus(); urlBar.selectAll(); return true }
                    KeyEvent.KEYCODE_R -> { t?.web?.reload(); return true }
                    KeyEvent.KEYCODE_F -> { findInPage(); return true }
                    KeyEvent.KEYCODE_D -> { if (t != null) toggleBookmark(t); return true }
                    KeyEvent.KEYCODE_TAB -> {
                        if (t != null && tabs.size > 1) {
                            val step = if (e.isShiftPressed) -1 else 1
                            switchTo(tabs[(tabs.indexOf(t) + step + tabs.size) % tabs.size])
                        }
                        return true
                    }
                }
            }
            if (keyCode == KeyEvent.KEYCODE_F5) { t?.web?.reload(); return true }
            if (e.isAltPressed && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) { if (t != null && t.web.canGoBack()) t.web.goBack(); return true }
            if (e.isAltPressed && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) { if (t != null && t.web.canGoForward()) t.web.goForward(); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------------------------------------------------------- quyền của trang web

    private fun needAndroidPerms(perms: List<String>, then: (Boolean) -> Unit) {
        val missing = perms.filter { ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) { then(true); return }
        permCb?.invoke(false)
        permCb = then
        permLauncher.launch(missing.toTypedArray())
    }

    private fun sitePermission(t: Tab, req: PermissionRequest) {
        val host = req.origin?.host ?: ""
        val res = req.resources.toList()
        val cam = res.contains(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        val mic = res.contains(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        val drm = res.contains(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
        if (!cam && !mic) {
            if (drm) req.grant(arrayOf(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)) else req.deny()
            return
        }
        val give = ArrayList<String>()
        if (cam) give.add(PermissionRequest.RESOURCE_VIDEO_CAPTURE)
        if (mic) give.add(PermissionRequest.RESOURCE_AUDIO_CAPTURE)
        if (drm) give.add(PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID)
        val kind = if (cam && mic) "camic" else if (cam) "cam" else "mic"
        val what = if (cam && mic) "camera và micro" else if (cam) "camera" else "micro"
        val need = ArrayList<String>()
        if (cam) need.add(Manifest.permission.CAMERA)
        if (mic) need.add(Manifest.permission.RECORD_AUDIO)
        fun go() { needAndroidPerms(need) { ok -> if (ok) req.grant(give.toTypedArray()) else req.deny() } }
        val saved = if (t.incognito) null else WebExtras.savedPerm(prefs, host, kind)
        if (saved == true) go()
        else if (saved == false) req.deny()
        else WebExtras.askPermission(this, host, what, !t.incognito) { allow, remember ->
            if (remember) WebExtras.savePerm(prefs, host, kind, allow)
            if (allow) go() else req.deny()
        }
    }

    private fun siteGeo(t: Tab, origin: String, cb: GeolocationPermissions.Callback) {
        val host = try { Uri.parse(origin).host ?: origin } catch (e: Exception) { origin }
        fun go() {
            needAndroidPerms(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) {
                val ok = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                    .any { p -> ContextCompat.checkSelfPermission(this, p) == android.content.pm.PackageManager.PERMISSION_GRANTED }
                cb.invoke(origin, ok, false)
            }
        }
        val saved = if (t.incognito) null else WebExtras.savedPerm(prefs, host, "geo")
        if (saved == true) go()
        else if (saved == false) cb.invoke(origin, false, false)
        else WebExtras.askPermission(this, host, "vị trí", !t.incognito) { allow, remember ->
            if (remember) WebExtras.savePerm(prefs, host, "geo", allow)
            if (allow) go() else cb.invoke(origin, false, false)
        }
    }

    private fun closeOtherTabs(keep: Tab) {
        val n = tabs.count { it !== keep }
        if (n == 0) { toast("Không có tab nào khác"); return }
        AlertDialog.Builder(this).setTitle("Đóng $n tab khác?")
            .setPositiveButton("Đóng") { _, _ -> tabs.filter { it !== keep }.forEach { closeTab(it) } }
            .setNegativeButton("Hủy", null).show()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyTheme()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (customView != null) enterPip()
    }

    override fun onDestroy() {
        if (isFinishing && prefs.getBoolean("clearonexit", false)) {
            try {
                CookieManager.getInstance().removeAllCookies(null)
                WebStorage.getInstance().deleteAllData()
                cur?.web?.clearCache(true)
                history.clear()
                prefs.edit().remove("session_tabs").apply()
            } catch (e: Exception) { }
        }
        tabs.forEach { try { it.web.destroy() } catch (e: Exception) { } }
        tts?.shutdown()
        super.onDestroy()
    }

    private fun nightMode(v: Int) = when (v) {
        1 -> AppCompatDelegate.MODE_NIGHT_NO
        2 -> AppCompatDelegate.MODE_NIGHT_YES
        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    }

    // Theo lựa chọn của người dùng (Sáng/Tối) thay vì đọc cấu hình hệ thống, để đổi qua lại luôn đúng ngay lập tức.
    private fun isDark() = when (prefs.getInt("night", 1)) {
        1 -> false
        2 -> true
        else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    // ---------------------------------------------------------------- UI

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    /** Độ dày thanh tab do người dùng chỉnh (60%–180%, mặc định 100%). */
    private fun tabScale() = prefs.getInt("tabthick", 100).coerceIn(60, 180) / 100f
    private fun th(n: Int) = (dp(n) * tabScale()).toInt()
    private fun thText(sz: Float) = sz * tabScale().coerceIn(0.85f, 1.3f)
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun iconBtn(label: String, size: Float = 20f, click: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = size
        tv.gravity = Gravity.CENTER
        val o = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, o, true)
        tv.setBackgroundResource(o.resourceId)
        tv.setOnClickListener { click() }
        iconViews.add(tv)
        return tv
    }

    private fun buildUi() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        topBar = LinearLayout(this)
        topBar.orientation = LinearLayout.HORIZONTAL
        topBar.gravity = Gravity.CENTER_VERTICAL
        topBar.setPadding(dp(8), dp(6), dp(4), dp(6))

        urlBar = EditText(this)
        urlBar.hint = "Tìm kiếm hoặc nhập địa chỉ"
        urlBar.setSingleLine(true)
        urlBar.textSize = 15f
        urlBar.imeOptions = EditorInfo.IME_ACTION_GO
        urlBar.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        urlBar.setSelectAllOnFocus(true)
        urlBar.setPadding(dp(16), 0, dp(16), 0)
        urlBar.setOnEditorActionListener { _, id, ev ->
            if (id == EditorInfo.IME_ACTION_GO || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER)) {
                hideSuggest()
                loadInput(urlBar.text.toString())
                hideKeyboard()
                urlBar.clearFocus()
                true
            } else false
        }
        urlBar.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            override fun afterTextChanged(e: Editable?) {
                if (quiet || !urlBar.hasFocus()) return
                onTyped(e?.toString()?.trim() ?: "")
            }
        })
        urlBar.setOnFocusChangeListener { _, f -> if (f) showQuickPanel() else hideSuggest() }
        topBar.addView(iconBtn("←") { cur?.web?.let { if (it.canGoBack()) it.goBack() } }, LinearLayout.LayoutParams(dp(38), dp(44)))
        topBar.addView(iconBtn("→") { cur?.web?.let { if (it.canGoForward()) it.goForward() } }, LinearLayout.LayoutParams(dp(38), dp(44)))
        topBar.addView(iconBtn("⌂") { cur?.let { loadHome(it) } }, LinearLayout.LayoutParams(dp(38), dp(44)))
        topBar.addView(urlBar, LinearLayout.LayoutParams(0, dp(42), 1f))
        val pen = iconBtn("✐", 19f) { openCode(true) }
        pen.setOnLongClickListener { openCode(false); true }
        topBar.addView(pen, LinearLayout.LayoutParams(dp(34), dp(44)))
        tabsBtn = iconBtn("1", 13f) { showTabs() }
        tabsBtn.typeface = android.graphics.Typeface.DEFAULT_BOLD
        val tlp = LinearLayout.LayoutParams(dp(26), dp(26))
        tlp.setMargins(dp(8), 0, dp(8), 0)
        topBar.addView(tabsBtn, tlp)
        topBar.addView(iconBtn("⋮", 24f) { showMenu() }, LinearLayout.LayoutParams(dp(34), dp(44)))

        progress = LoadBar(this)

        content = FrameLayout(this)
        fab = TextView(this)
        fab.text = "↓"
        fab.textSize = 22f
        fab.gravity = Gravity.CENTER
        fab.visibility = View.GONE
        fab.setOnClickListener { showMedia() }
        val flp = FrameLayout.LayoutParams(dp(50), dp(50), Gravity.END or Gravity.BOTTOM)
        flp.setMargins(0, 0, dp(16), dp(16))
        content.addView(fab, flp)

        bottomBar = LinearLayout(this)
        tabBar = TabBarLayout(this)
        tabRow = LinearLayout(this)
        plusBtn = iconBtn("＋", 20f) { newTab(HOME, false) }
        topDock = LinearLayout(this)
        topDock.orientation = LinearLayout.VERTICAL
        bottomDock = LinearLayout(this)
        bottomDock.orientation = LinearLayout.VERTICAL
        leftDock = LinearLayout(this)
        rightDock = LinearLayout(this)
        val mid = LinearLayout(this)
        mid.orientation = LinearLayout.HORIZONTAL
        mid.addView(leftDock, LinearLayout.LayoutParams(WRAP, MATCH))
        mid.addView(content, LinearLayout.LayoutParams(0, MATCH, 1f))
        mid.addView(rightDock, LinearLayout.LayoutParams(WRAP, MATCH))
        nightOverlay = View(this)
        nightOverlay.setBackgroundColor(0x33FF8A00)
        nightOverlay.visibility = View.GONE
        loader = LoaderView(this, BitmapFactory.decodeResource(resources, R.drawable.siso_mask))
        content.addView(loader, FrameLayout.LayoutParams(MATCH, MATCH))
        suggestBox = LinearLayout(this)
        suggestBox.orientation = LinearLayout.VERTICAL
        suggestBox.visibility = View.GONE
        suggestBox.elevation = dp(10).toFloat()
        val slp = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP)
        slp.setMargins(dp(8), dp(6), dp(8), dp(6))
        content.addView(suggestBox, slp)
        buildPad()
        content.addView(nightOverlay, FrameLayout.LayoutParams(MATCH, MATCH))
        layoutBars()
        root.addView(topDock, LinearLayout.LayoutParams(MATCH, WRAP))
        incogBar = TextView(this).apply {
            text = "🕶 Đang ở chế độ ẩn danh — không lưu lịch sử"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(0xFF4A2D7A.toInt())
            setPadding(0, dp(4), 0, dp(4))
            visibility = View.GONE
        }
        root.addView(incogBar, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(progress, LinearLayout.LayoutParams(MATCH, dp(3)))
        root.addView(mid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(bottomDock, LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)
        applyTheme()
    }

    private fun applyTheme() {
        val d = isDark()
        val bg = if (d) 0xFF0E1220.toInt() else 0xFFF2F4F8.toInt()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val field = if (d) 0xFF1B2236.toInt() else 0xFFFFFFFF.toInt()
        val accent = accentColor()
        val ui = uiBackground(bg)
        if (ui != null) {
            // Ảnh nền cho giao diện: nền nằm ở root, các thanh để trong suốt cho ảnh lộ ra.
            root.background = ui
            topBar.setBackgroundColor(Color.TRANSPARENT)
            tabBar.setBackgroundColor(Color.TRANSPARENT)
            bottomBar.setBackgroundColor(Color.TRANSPARENT)
        } else {
            root.setBackgroundColor(bg)
            topBar.setBackgroundColor(bg)
            tabBar.setBackgroundColor(bg)
            bottomBar.setBackgroundColor(bg)
        }
        urlBar.setTextColor(fg)
        urlBar.setHintTextColor((fg and 0x00FFFFFF) or 0x88000000.toInt())
        val pill = GradientDrawable()
        pill.cornerRadius = dp(21).toFloat()
        pill.setColor(field)
        urlBar.background = pill
        iconViews.forEach { it.setTextColor(fg) }
        val box = GradientDrawable()
        box.cornerRadius = dp(7).toFloat()
        box.setStroke(dp(2), fg)
        tabsBtn.background = box
        progress.accent = accent
        loader.accent = accent
        loader.dark = d
        val oval = GradientDrawable()
        oval.shape = GradientDrawable.OVAL
        oval.setColor(accent)
        fab.background = oval
        fab.setTextColor(if (d) 0xFF0E1220.toInt() else Color.WHITE)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.isAppearanceLightStatusBars = !d
        c.isAppearanceLightNavigationBars = !d
        tabs.forEach { applyWebDark(it) }
        refreshTabStrip()
    }

    private fun applyWebDark(t: Tab) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(t.web.settings, isDark() && prefs.getBoolean("webdark", true))
        }
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(urlBar.windowToken, 0)
    }

    private fun display(url: String) = if (url.startsWith(HOME)) "" else if (url.startsWith("file:")) "Trang ngoại tuyến" else url

    private fun updateCount() { tabsBtn.text = "${tabs.size}"; refreshTabStrip() }

    private fun refreshTabStrip() {
        if (!::tabRow.isInitialized || dragging) return
        val vertical = prefs.getInt("tabpos", 0) >= 2
        tabRow.removeAllViews()
        val fg = if (isDark()) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        tabs.forEach { tb ->
            val home = tb.url.startsWith(HOME)
            val chip = LinearLayout(this)
            chip.orientation = LinearLayout.HORIZONTAL
            chip.gravity = Gravity.CENTER_VERTICAL
            chip.setPadding(dp(10), 0, dp(2), 0)
            val bg = GradientDrawable()
            bg.cornerRadius = dp(10).toFloat()
            if (tb.incognito) bg.setColor(0xFF4A2D7A.toInt())
            if (tb === cur) bg.setStroke(dp(1), fg)
            chip.background = bg
            val label = TextView(this)
            label.text = (if (tb.pinned) "📌 " else "") + (if (tb.incognito) "🕶 " else if (home) "⌂ " else "") + (tb.customName ?: if (home) "Trang bắt đầu" else tb.title.ifBlank { tb.url })
            label.setTextColor(if (tb.incognito) Color.WHITE else fg)
            label.textSize = thText(13f)
            label.maxLines = 1
            label.ellipsize = TextUtils.TruncateAt.END
            if (!vertical) label.maxWidth = dp(120)
            chip.addView(label, LinearLayout.LayoutParams(if (vertical) 0 else WRAP, WRAP, if (vertical) 1f else 0f))
            val x = TextView(this)
            x.text = "✕"
            x.setTextColor(if (tb.incognito) Color.WHITE else fg)
            x.textSize = thText(13f)
            x.gravity = Gravity.CENTER
            x.setPadding(dp(8), 0, dp(8), 0)
            x.setOnClickListener { closeTab(tb) }
            chip.addView(x, LinearLayout.LayoutParams(WRAP, MATCH))
            chip.setOnClickListener { switchTo(tb) }
            chip.setOnLongClickListener { tabMenu(tb) { updateCount() }; true }
            val lp = LinearLayout.LayoutParams(if (vertical) MATCH else WRAP, th(34))
            if (vertical) lp.setMargins(0, 0, 0, dp(4)) else lp.setMargins(0, 0, dp(4), 0)
            tabRow.addView(chip, lp)
        }
    }
    private fun updateFab() { fab.visibility = if (cur?.media?.isNotEmpty() == true) View.VISIBLE else View.GONE }

    // ---------------------------------------------------------------- tabs

    private fun newTab(url: String, incognito: Boolean, foreground: Boolean = true) {
        val t = Tab(incognito)
        val w = WebView(this)
        if (incognito) {
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    ProfileStore.getInstance().getOrCreateProfile("incognito")
                    WebViewCompat.setProfile(w, "incognito")
                }
            } catch (e: Exception) { }
        }
        t.web = w
        setupWeb(t)
        t.holder = SwipeRefreshLayout(this)
        t.holder.addView(w, ViewGroup.LayoutParams(MATCH, MATCH))
        t.holder.setOnRefreshListener { w.reload() }
        t.holder.setOnChildScrollUpCallback { _, _ -> w.scrollY > 0 }
        content.addView(t.holder, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        tabs.add(t)
        if (foreground) switchTo(t) else { t.holder.visibility = View.GONE; updateCount() }
        if (url == HOME) loadHome(t) else { if (foreground) armLoader(); w.loadUrl(url) }
        if (incognito) toast("Tab ẩn danh: không lưu lịch sử")
    }

    private var lastPopupAt = 0L

    /** Tab cho cửa sổ bật lên do trang mở (window.open): giữ liên kết với trang gốc để đăng nhập xong gửi được kết quả về. */
    private fun newPopupTab(opener: Tab): Tab? {
        val t = Tab(opener.incognito)
        t.opener = opener
        t.desktop = opener.desktop
        val w = WebView(this)
        if (opener.incognito) {
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    ProfileStore.getInstance().getOrCreateProfile("incognito")
                    WebViewCompat.setProfile(w, "incognito")
                }
            } catch (e: Exception) { }
        }
        t.web = w
        setupWeb(t)
        t.holder = SwipeRefreshLayout(this)
        t.holder.addView(w, ViewGroup.LayoutParams(MATCH, MATCH))
        t.holder.setOnRefreshListener { w.reload() }
        t.holder.setOnChildScrollUpCallback { _, _ -> w.scrollY > 0 }
        content.addView(t.holder, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        tabs.add(t)
        switchTo(t)
        return t
    }

    private fun switchTo(t: Tab) {
        val old = cur
        if (old != null && old !== t && tabs.contains(old)) capture(old)
        cur = t
        incogBar.visibility = if (t.incognito) View.VISIBLE else View.GONE
        tabs.forEach { it.holder.visibility = if (it === t) View.VISIBLE else View.GONE }
        setUrlText(display(t.url))
        urlBar.clearFocus()
        progress.reset()
        hideLoader()
        if (padOn) { pad.releaseAll(); loadPad() }
        updateCount()
        updateFab()
    }

    private fun closeTab(t: Tab) {
        if (!t.incognito && t.url.startsWith("http")) {
            closedTabs.addLast(t.url to t.customName)
            if (closedTabs.size > 20) closedTabs.removeFirst()
        }
        val i = tabs.indexOf(t)
        if (!t.incognito && t.opener == null && t.url.startsWith("http")) closedTabs.addLast(t.url)
        tabs.remove(t)
        content.removeView(t.holder)
        t.holder.removeAllViews()
        try { t.web.stopLoading(); t.web.destroy() } catch (e: Exception) { }
        if (t.incognito && tabs.none { it.incognito }) {
            try {
                if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) ProfileStore.getInstance().deleteProfile("incognito")
            } catch (e: Exception) { }
        }
        if (tabs.isEmpty()) newTab(HOME, false)
        else if (cur === t || cur == null) switchTo(t.opener?.takeIf { tabs.contains(it) } ?: tabs[minOf(i, tabs.size - 1)])
        else updateCount()
        saveSession()
    }

    private fun capture(t: Tab) {
        try {
            val w = t.web
            if (w.width <= 0 || w.height <= 0) return
            val bmp = Bitmap.createBitmap(w.width / 4, w.height / 4, Bitmap.Config.RGB_565)
            val c = android.graphics.Canvas(bmp)
            c.scale(0.25f, 0.25f)
            w.draw(c)
            t.thumb = bmp
        } catch (e: Exception) { }
    }

    private fun dismissSwitcher() {
        switcher?.let { (root.parent as ViewGroup).removeView(it) }
        switcher = null
    }

    /** Bảng tùy chỉnh khi giữ vào một tab. */
    private fun tabMenu(t: Tab, refresh: () -> Unit) {
        val items = arrayOf("Đổi tên", "Nhân đôi", "Di chuyển lên", "Di chuyển xuống",
            if (t.pinned) "Bỏ ghim" else "Ghim", "Chia sẻ", "Mở ẩn danh", "Đóng tab", "Mở lại tab vừa đóng")
        android.app.AlertDialog.Builder(this)
            .setTitle(t.customName ?: t.title)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> renameTab(t, refresh)
                    1 -> { newTab(t.url, t.incognito, false); tabs.last().customName = t.customName; saveSession(); refresh() }
                    2 -> moveTab(t, -1, refresh)
                    3 -> moveTab(t, 1, refresh)
                    4 -> {
                        t.pinned = !t.pinned
                        tabs.remove(t)
                        tabs.add(tabs.count { it.pinned }, t)   // tab ghim luôn nằm trên cùng
                        saveSession(); refresh()
                    }
                    5 -> if (t.url.startsWith("http")) shareText(t.url) else toast("Trang này không chia sẻ được")
                    6 -> { newTab(t.url, true); dismissSwitcher() }
                    7 -> { closeTab(t); refresh() }
                    8 -> {
                        val last = closedTabs.removeLastOrNull()
                        if (last == null) toast("Chưa có tab nào vừa đóng")
                        else { newTab(last.first, false); tabs.last().customName = last.second; updateCount(); saveSession(); dismissSwitcher() }
                    }
                }
            }
            .show()
    }

    private fun renameTab(t: Tab, refresh: () -> Unit) {
        val input = android.widget.EditText(this)
        input.setSingleLine()
        input.setText(t.customName ?: t.title)
        input.selectAll()
        android.app.AlertDialog.Builder(this)
            .setTitle("Đổi tên tab")
            .setView(input)
            .setPositiveButton("Lưu") { _, _ -> t.customName = input.text.toString().trim().ifBlank { null }; saveSession(); refresh() }
            .setNegativeButton("Hủy", null)
            .show()
    }

    /** Đổi chỗ với tab liền kề trong cùng nhóm (thường/riêng tư, ghim/không ghim). */
    private fun moveTab(t: Tab, step: Int, refresh: () -> Unit) {
        val group = tabs.filter { it.incognito == t.incognito && it.pinned == t.pinned }
        val other = group.getOrNull(group.indexOf(t) + step) ?: return
        java.util.Collections.swap(tabs, tabs.indexOf(t), tabs.indexOf(other))
        saveSession(); refresh()
    }

    private fun showTabs() {
        cur?.let { capture(it) }
        dismissSwitcher()
        val d = isDark()
        val fg = if (d) 0xFFEDEBFF.toInt() else 0xFF1F1A3D.toInt()
        val rowBg = if (d) 0x33FFFFFF else 0xB3FFFFFF.toInt()
        val accent = accentColor()
        val f = FrameLayout(this)
        f.isClickable = true
        f.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (d) intArrayOf(0xFF1B1836.toInt(), 0xFF3B3080.toInt()) else intArrayOf(0xFFE8E3FF.toInt(), 0xFFB5A8FF.toInt())
        )
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(16), dp(6), dp(16), dp(16))
        val seg = LinearLayout(this)
        seg.gravity = Gravity.CENTER
        seg.setPadding(dp(8), dp(10), dp(8), dp(6))

        lateinit var fill: () -> Unit
        fun pill(label: String, priv: Boolean) {
            val tv = TextView(this)
            tv.text = label
            tv.textSize = 15f
            tv.gravity = Gravity.CENTER
            tv.setPadding(dp(22), dp(9), dp(22), dp(9))
            val on = switcherPrivate == priv
            val bg = GradientDrawable()
            bg.cornerRadius = dp(20).toFloat()
            bg.setColor(if (on) (if (d) 0x44FFFFFF else 0xFFFFFFFF.toInt()) else 0x00000000)
            tv.background = bg
            tv.setTextColor(fg)
            tv.setOnClickListener {
                switcherPrivate = priv
                seg.removeAllViews()
                pill("Hoạt động", false)
                pill("Riêng tư", true)
                fill()
            }
            seg.addView(tv)
        }
        pill("Hoạt động", false)
        pill("Riêng tư", true)

        fill = {
            list.removeAllViews()
            val shown = tabs.filter { it.incognito == switcherPrivate }
            if (shown.isEmpty()) {
                val e = TextView(this)
                e.text = if (switcherPrivate) "Chưa có tab riêng tư" else "Chưa có tab nào"
                e.setTextColor(fg)
                e.gravity = Gravity.CENTER
                e.setPadding(0, dp(40), 0, 0)
                list.addView(e)
            }
            shown.forEach { tb ->
                val home = tb.url.startsWith(HOME)
                val active = tb === cur
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(dp(4), dp(4), dp(4), dp(4))
                val bg = GradientDrawable()
                bg.cornerRadius = dp(18).toFloat()
                bg.setColor(if (active) accent else rowBg)
                row.background = bg
                val img = ImageView(this)
                img.scaleType = ImageView.ScaleType.CENTER_CROP
                val th = tb.thumb
                if (th != null) img.setImageBitmap(th) else img.setBackgroundColor(0x33808080)
                img.clipToOutline = true
                val ob = GradientDrawable()
                ob.cornerRadius = dp(14).toFloat()
                img.outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
                if (th != null) img.background = ob
                row.addView(img, LinearLayout.LayoutParams(dp(60), dp(60)))
                val txt = LinearLayout(this)
                txt.orientation = LinearLayout.VERTICAL
                txt.setPadding(dp(12), 0, dp(8), 0)
                val title = TextView(this)
                title.text = (if (tb.pinned) "📌 " else "") + (tb.customName ?: if (home) "Trang bắt đầu" else tb.title.ifBlank { tb.url })
                title.setTextColor(if (active) Color.WHITE else fg)
                title.textSize = 15f
                title.maxLines = 1
                title.ellipsize = TextUtils.TruncateAt.END
                val sub = TextView(this)
                sub.text = if (home) "Tab mới" else tb.url
                sub.setTextColor(if (active) 0xCCFFFFFF.toInt() else (fg and 0x00FFFFFF) or 0xAA000000.toInt())
                sub.textSize = 13f
                sub.maxLines = 1
                sub.ellipsize = TextUtils.TruncateAt.END
                txt.addView(title)
                txt.addView(sub)
                row.addView(txt, LinearLayout.LayoutParams(0, WRAP, 1f))
                val x = TextView(this)
                x.text = "✕"
                x.textSize = 16f
                x.gravity = Gravity.CENTER
                x.setTextColor(if (active) Color.WHITE else fg)
                x.setOnClickListener { closeTab(tb); if (switcher != null) fill() }
                row.addView(x, LinearLayout.LayoutParams(dp(44), dp(44)))
                row.setOnClickListener { switchTo(tb); dismissSwitcher() }
                row.setOnLongClickListener { tabMenu(tb) { if (switcher != null) fill() }; true }
                val lp = LinearLayout.LayoutParams(MATCH, WRAP)
                lp.setMargins(0, 0, 0, dp(8))
                list.addView(row, lp)
            }
        }
        fill()

        val sv = ScrollView(this)
        sv.addView(list)
        col.addView(seg, LinearLayout.LayoutParams(MATCH, WRAP))
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))

        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        val bb = GradientDrawable()
        bb.cornerRadius = dp(30).toFloat()
        bb.setColor(if (d) 0x33FFFFFF else 0xCCFFFFFF.toInt())
        bar.background = bb
        fun bt(label: String, size: Float, click: () -> Unit): TextView {
            val tv = TextView(this)
            tv.text = label
            tv.textSize = size
            tv.gravity = Gravity.CENTER
            tv.setTextColor(fg)
            tv.setOnClickListener { click() }
            bar.addView(tv, LinearLayout.LayoutParams(0, dp(52), 1f))
            return tv
        }
        bt("▦", 20f) { toast("Nhóm tab sẽ có ở bản sau") }
        bt("↺", 22f) { showList(history, "Lịch sử") }
        val fab = TextView(this)
        fab.text = "＋"
        fab.textSize = 26f
        fab.gravity = Gravity.CENTER
        fab.setTextColor(Color.WHITE)
        val fb = GradientDrawable()
        fb.shape = GradientDrawable.OVAL
        fb.setColor(accent)
        fab.background = fb
        fab.setOnClickListener { dismissSwitcher(); newTab(HOME, switcherPrivate) }
        bar.addView(fab, LinearLayout.LayoutParams(dp(60), dp(60)))
        val cnt = bt("${tabs.size}", 13f) { dismissSwitcher() }
        val cb = GradientDrawable()
        cb.cornerRadius = dp(7).toFloat()
        cb.setStroke(dp(2), fg)
        cnt.background = cb
        (cnt.layoutParams as LinearLayout.LayoutParams).apply { width = dp(26); height = dp(26); weight = 0f; setMargins(dp(24), 0, dp(24), 0) }
        bt("⋮", 24f) { showMenu() }
        val blp = LinearLayout.LayoutParams(MATCH, dp(60))
        blp.setMargins(dp(8), dp(4), dp(8), dp(10))
        col.addView(bar, blp)

        f.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        (root.parent as ViewGroup).addView(f, ViewGroup.LayoutParams(MATCH, MATCH))
        switcher = f
    }

    private fun onBack() {
        if (suggestBox.visibility == View.VISIBLE) { hideSuggest(); urlBar.clearFocus(); hideKeyboard(); return }
        if (settingsView != null) { dismissSettings(); return }
        if (switcher != null) { dismissSwitcher(); return }
        if (padEdit) { endPadEdit(); return }
        if (padOn) { closePad(); return }
        if (gameMode) { toggleGameMode(); return }
        if (customView != null) { hideCustom(); return }
        val t = cur
        if (t != null && t.web.canGoBack()) { t.web.goBack(); return }
        if (t != null && tabs.size > 1) { closeTab(t); return }
        finish()
    }

    // ---------------------------------------------------------------- web setup

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWeb(t: Tab) {
        val w = t.web
        val s = w.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        // Đăng nhập bằng Gmail / Facebook / Apple trên web khác dùng cửa sổ bật lên (window.open) rồi gửi kết quả về trang gốc.
        // Thiếu hai dòng này cửa sổ không bao giờ mở nên trang cứ quay mãi.
        s.setSupportMultipleWindows(true)
        s.javaScriptCanOpenWindowsAutomatically = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.textZoom = prefs.getInt("zoom", 100)
        s.blockNetworkImage = prefs.getBoolean("noimg", false)
        if (t.incognito) { s.cacheMode = WebSettings.LOAD_NO_CACHE; s.saveFormData = false }
        if (mobileUa.isEmpty()) mobileUa = s.userAgentString.replace("; wv", "").replace("Version/4.0 ", "")
        s.userAgentString = mobileUa
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, !prefs.getBoolean("block3p", false))
        w.addJavascriptInterface(Bridge(), "Siso")
        applyWebDark(t)
        w.setOnScrollChangeListener { _, _, y, _, oy ->
            if (t === cur && prefs.getBoolean("hidebars", false) && System.currentTimeMillis() - lastBarToggle > 500) {
                if (y - oy > 24) setBarsHidden(true) else if (oy - y > 24) setBarsHidden(false)
            }
        }

        w.setDownloadListener { url, _, cd, mime, _ ->
            if (url.startsWith("blob:")) downloadBlob(t, url, cd, mime) else download(url, cd, mime, t)
        }

        w.setOnLongClickListener {
            if (t.url.startsWith(HOME)) return@setOnLongClickListener true // trang chủ: chặn bôi đen / chép chữ
            val r = w.hitTestResult
            val ex = r.extra
            if (ex == null) false else when (r.type) {
                WebView.HitTestResult.IMAGE_TYPE, WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> { showLinkMenu(ex, true); true }
                WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                    var shown = false
                    val h = android.os.Handler(android.os.Looper.getMainLooper(), android.os.Handler.Callback { m ->
                        if (!shown) { shown = true; showLinkMenu(ex, false, m.data?.getString("title")) }
                        true
                    })
                    w.requestFocusNodeHref(h.obtainMessage())
                    h.postDelayed({ if (!shown) { shown = true; showLinkMenu(ex, false, null) } }, 600)
                    true
                }
                else -> false
            }
        }

        var tStart = 0L
        var tPaint = -1L
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.host == "siso.home" && u.path == "/go") { loadInput(u.getQueryParameter("q") ?: ""); return true }
                if (u.host == "siso.home" && u.path == "/lens") { openLens(); return true }
                if (u.host == "siso.home" && u.path == "/game") { toggleGameMode(); return true }
                if (u.host == "siso.home" && u.path == "/files") { startActivity(Intent(this@MainActivity, FileManagerActivity::class.java)); return true }
                if (u.host == "siso.home" && u.path == "/add") { addDial(); return true }
                if (u.host == "siso.home" && u.path == "/del") { delDial(u.getQueryParameter("i")?.toIntOrNull() ?: -1); return true }
                val sc = u.scheme ?: return false
                if (sc == "http" && r.isForMainFrame && r.method == "GET" && prefs.getBoolean("httpsonly", false) && !httpOk.contains(u.host ?: "")) {
                    val up = WebExtras.upgradeHttps(u.toString())
                    if (up != u.toString()) { upgradedHosts.add(u.host ?: ""); v.loadUrl(up); return true }
                }
                if ((sc == "http" || sc == "https") && r.isForMainFrame) {
                    val want = if (u.host == "accounts.google.com") SIGNIN_UA else if (t.desktop) desktopUa() else mobileUa
                    if (v.settings.userAgentString != want) { v.settings.userAgentString = want; applyUaMeta(v, want == desktopUa()); v.loadUrl(u.toString()); return true }
                }
                if ((sc == "http" || sc == "https") && r.isForMainFrame && r.method == "GET" && prefs.getBoolean("trackblock", true)) {
                    val clean = TrackerBlock.clean(u.toString())
                    if (clean != u.toString()) { blockedCount++; v.loadUrl(clean); return true }
                }
                if (sc == "http" || sc == "https" || sc == "about" || sc == "data" || sc == "blob" || sc == "javascript") return false
                try {
                    val i = if (sc == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME) else Intent(Intent.ACTION_VIEW, u)
                    i.component = null
                    i.selector = null
                    startActivity(i)
                } catch (e: Exception) { toast("Không mở được liên kết") }
                return true
            }

            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                val host = u.host ?: return null
                if (host == "siso.home" && u.path == "/logo") {
                    return WebResourceResponse("image/png", null, resources.openRawResource(R.raw.siso_store))
                }
                if (host == "siso.home" && u.path == "/bg") {
                    val f = File(filesDir, "bg.jpg")
                    if (f.exists()) return WebResourceResponse("image/jpeg", null, FileInputStream(f))
                }
                if (prefs.getBoolean("adblock", true) && AdBlock.blocked(host)) {
                    blockedCount++
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                if (!r.isForMainFrame && prefs.getBoolean("trackblock", true) && TrackerBlock.blocked(host)) {
                    blockedCount++
                    return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                val str = u.toString()
                val path = (u.path ?: "").lowercase()
                val isMedia = listOf(".mp4", ".webm", ".m3u8", ".mpd", ".mp3", ".m4a", ".mkv", ".mov", ".flv").any { path.endsWith(it) } ||
                    str.contains("videoplayback")
                if (isMedia) runOnUiThread { t.media[str] = "v"; if (t === cur) updateFab() }
                return null
            }

            override fun onPageStarted(v: WebView, url: String, f: Bitmap?) {
                tStart = System.currentTimeMillis(); tPaint = -1L
                v.settings.allowFileAccess = url.startsWith("file:")
                adPicking = false
                t.url = url
                t.media.clear()
                refreshTabStrip()
                if (t === cur) {
                    setUrlText(display(url))
                    progress.start()
                    updateFab()
                }
            }

            override fun onPageCommitVisible(v: WebView, url: String) {
                if (tPaint < 0 && tStart > 0) tPaint = System.currentTimeMillis() - tStart
                if (t === cur) hideLoader()
            }

            override fun onPageFinished(v: WebView, url: String) {
                t.holder.isRefreshing = false
                if (t === cur && tStart > 0 && url.startsWith("http") && prefs.getBoolean("loadtime", false)) {
                    val done = System.currentTimeMillis() - tStart
                    val paint = if (tPaint >= 0) "%.1fs".format(tPaint / 1000.0) else "chưa rõ"
                    toast("Hiện hình: $paint | Tải xong: ${"%.1f".format(done / 1000.0)}s")
                }
                if (t === cur) { progress.finish(); hideLoader() }
                if (!t.incognito && Uri.parse(url).host == "myaccount.google.com" && googleSignedIn()) toast("Đã đăng nhập Google")
                t.url = url
                t.title = v.title ?: url
                refreshTabStrip()
                if (prefs.getBoolean("adblock", true)) v.evaluateJavascript(AdBlock.CSS_JS, null)
                Uri.parse(url).host?.let { h -> adRulesJs(h)?.let { js -> v.evaluateJavascript(js, null) } }
                v.evaluateJavascript(PIP_JS, null)
                GameAssist.sp(this@MainActivity).let { g ->
                    if (g.getBoolean("hud_on", false) && g.getBoolean("hud_fps", true)) v.evaluateJavascript(FPS_JS, null)
                }
                if (url.startsWith("http") && !url.startsWith(HOME)) {
                    Uri.parse(url).host?.let { h -> WebExtras.scriptsFor(prefs, h)?.let { js -> v.evaluateJavascript(js, null) } }
                }
                if (!t.incognito && url.startsWith("http") && !url.startsWith(HOME)) history.add(Store.Item(t.title, url))
                if (t === cur && prefs.getBoolean("autotr", false) && url.startsWith("http") &&
                    !(Uri.parse(url).host ?: "").endsWith(".translate.goog") && t.lastAutoTr != url
                ) {
                    v.evaluateJavascript("(document.documentElement.lang||'').toLowerCase()") { r ->
                        val lang = r.trim('"')
                        if (lang.isNotEmpty() && !lang.startsWith("vi") && t.lastAutoTr != url) {
                            t.lastAutoTr = url
                            translatePage(t)
                        }
                    }
                }
            }

            override fun onReceivedHttpAuthRequest(v: WebView, h: HttpAuthHandler, host: String?, realm: String?) {
                WebExtras.httpAuth(this@MainActivity, h, host, realm)
            }

            override fun onReceivedSslError(v: WebView, h: SslErrorHandler, e: android.net.http.SslError) {
                WebExtras.sslError(this@MainActivity, h, e)
            }

            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) {
                    val eh = r.url.host ?: ""
                    if (r.url.scheme == "https" && upgradedHosts.contains(eh) &&
                        (e.errorCode == WebViewClient.ERROR_CONNECT || e.errorCode == WebViewClient.ERROR_TIMEOUT)
                    ) {
                        upgradedHosts.remove(eh)
                        httpOk.add(eh)
                        toast("Trang không hỗ trợ HTTPS, mở bằng HTTP")
                        v.loadUrl(r.url.buildUpon().scheme("http").build().toString())
                        return
                    }
                    if (t === cur) { progress.finish(); hideLoader() }
                    val html = "<html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
                        "<body style='font-family:sans-serif;padding:32px;text-align:center'><h2>Không mở được trang</h2>" +
                        "<p style='opacity:.7'>${e.description}</p><p style='opacity:.5;word-break:break-all'>${r.url}</p></body></html>"
                    v.loadDataWithBaseURL(r.url.toString(), html, "text/html", "utf-8", r.url.toString())
                }
            }
        }

        w.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(v: WebView, p: Int) {
                if (t === cur) {
                    progress.update(p)
                    if (p >= 75) hideLoader()
                }
            }

            override fun onReceivedTitle(v: WebView, title: String?) { if (title != null) t.title = title }

            override fun onCreateWindow(v: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean {
                val now = System.currentTimeMillis()
                if (now - lastPopupAt < 700L) return false   // chống trang spam cửa sổ
                // Quảng cáo / "chuyển trang" ép buộc hầu như luôn tự gọi window.open() mà người dùng
                // không hề bấm gì (isUserGesture=false). Đăng nhập Google/Facebook thật sự luôn do
                // người dùng bấm nút nên vẫn isUserGesture=true và không bị chặn ở đây.
                if (!isUserGesture && (prefs.getBoolean("adblock", true) || prefs.getBoolean("trackblock", true))) {
                    blockedCount++
                    return false
                }
                lastPopupAt = now
                val nt = try { newPopupTab(t) } catch (e: Exception) { null } ?: return false
                val tr = resultMsg.obj as? WebView.WebViewTransport ?: return false
                tr.webView = nt.web
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(v: WebView) {
                // trang gọi window.close() (đăng nhập xong): đóng cửa sổ bật lên, quay về trang gốc. Đợi một nhịp, không huỷ WebView ngay trong lời gọi của chính nó.
                v.post { if (tabs.contains(t) && t.opener != null) closeTab(t) }
            }

            override fun onJsAlert(v: WebView, u: String?, m: String?, r: JsResult): Boolean {
                WebExtras.jsAlert(this@MainActivity, u, m, r); return true
            }
            override fun onJsConfirm(v: WebView, u: String?, m: String?, r: JsResult): Boolean {
                WebExtras.jsConfirm(this@MainActivity, u, m, r); return true
            }
            override fun onJsPrompt(v: WebView, u: String?, m: String?, d: String?, r: JsPromptResult): Boolean {
                WebExtras.jsPrompt(this@MainActivity, u, m, d, r); return true
            }
            override fun onPermissionRequest(req: PermissionRequest) { runOnUiThread { sitePermission(t, req) } }
            override fun onGeolocationPermissionsShowPrompt(origin: String, cb: GeolocationPermissions.Callback) {
                runOnUiThread { siteGeo(t, origin, cb) }
            }
            override fun onShowCustomView(view: View, cb: CustomViewCallback) { showCustom(view, cb) }
            override fun onHideCustomView() { hideCustom() }

            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean {
                fileCb?.onReceiveValue(null)
                fileCb = cb
                return try { chooser.launch(p.createIntent()); true } catch (e: Exception) { fileCb = null; false }
            }
        }
    }

    // ---------------------------------------------------------------- fullscreen / PiP

    private fun showCustom(v: View, cb: WebChromeClient.CustomViewCallback) {
        if (customView != null) { cb.onCustomViewHidden(); return }
        customView = v
        customCb = cb
        val f = FrameLayout(this)
        f.setBackgroundColor(Color.BLACK)
        f.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
        fullscreen = f
        (window.decorView as ViewGroup).addView(f, FrameLayout.LayoutParams(MATCH, MATCH))
        val c = WindowInsetsControllerCompat(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
        if (pipPending) { pipPending = false; enterPip() }
    }

    private fun hideCustom() {
        val f = fullscreen
        if (f != null) (window.decorView as ViewGroup).removeView(f)
        fullscreen = null
        customView = null
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
        customCb?.onCustomViewHidden()
        customCb = null
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                enterPictureInPictureMode(android.app.PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (e: Exception) { toast("Máy không hỗ trợ video nổi") }
        } else toast("Cần Android 8.0 trở lên để dùng video nổi")
    }

    private fun floatVideo() {
        val t = cur
        if (t == null || !t.url.startsWith("http")) { toast("Hãy mở một trang có video rồi thử lại"); return }
        if (Build.VERSION.SDK_INT < 26) { toast("Cần Android 8.0 trở lên để dùng video nổi"); return }
        // Trước đây nút này chỉ hiện toast bảo người dùng tự bấm nút ⬙ ở góc video.
        // Giờ tự tìm video lớn nhất đang hiện trên trang, bật toàn màn hình cho nó rồi vào PiP luôn.
        val js = """(function(){
            var bv=null,ba=0;
            document.querySelectorAll('video').forEach(function(v){
                var r=v.getBoundingClientRect();
                var w=Math.min(r.right,innerWidth)-Math.max(r.left,0);
                var h=Math.min(r.bottom,innerHeight)-Math.max(r.top,0);
                if(w>60&&h>40&&w*h>ba){ba=w*h;bv=v;}
            });
            if(!bv)return 'none';
            var f=bv.requestFullscreen||bv.webkitRequestFullscreen||bv.webkitEnterFullscreen;
            if(!f)return 'none';
            f.call(bv);
            return 'ok';
        })();"""
        pipPending = true
        t.web.evaluateJavascript(js) { r ->
            if (r != "\"ok\"") { pipPending = false; toast("Không tìm thấy video đang phát trên trang này") }
        }
    }

    // ---------------------------------------------------------------- phím ảo cho game web PC

    private fun padBtn(label: String, click: () -> Unit): TextView {
        val tv = TextView(this)
        tv.text = label
        tv.textSize = 14f
        tv.gravity = Gravity.CENTER
        tv.setTextColor(Color.WHITE)
        tv.setPadding(dp(12), 0, dp(12), 0)
        val b = GradientDrawable()
        b.cornerRadius = dp(18).toFloat()
        b.setColor(0xCC000000.toInt())
        tv.background = b
        tv.setOnClickListener { click() }
        return tv
    }

    private fun buildPad() {
        padLayer = FrameLayout(this)
        padLayer.visibility = View.GONE
        pad = PadView(this, { code, down -> padKey(code, down) }, { ev -> cur?.web?.dispatchTouchEvent(ev) })
        padLayer.addView(pad, FrameLayout.LayoutParams(MATCH, MATCH))

        padBar = LinearLayout(this)
        padBar.orientation = LinearLayout.HORIZONTAL
        padBar.visibility = View.GONE
        val bl = LinearLayout.LayoutParams(WRAP, dp(36))
        bl.setMargins(dp(3), 0, dp(3), 0)
        padBar.addView(padBtn("＋ Nút") { addPadKey() }, bl)
        padBar.addView(padBtn("＋ Cần") { addPadStick() }, bl)
        padBar.addView(padBtn("◐") { padOpacityDialog() }, bl)
        padBar.addView(padBtn("↺") { padResetDialog() }, bl)
        padBar.addView(padBtn("✓ Xong") { endPadEdit() }, bl)
        padLayer.addView(padBar, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).also { it.topMargin = dp(8) })

        padCorner = LinearLayout(this)
        padCorner.orientation = LinearLayout.HORIZONTAL
        padCorner.alpha = 0.6f
        val cl = LinearLayout.LayoutParams(dp(38), dp(34))
        cl.setMargins(dp(3), 0, dp(3), 0)
        padCorner.addView(padBtn("✎") { startPadEdit() }.also { it.setPadding(0, 0, 0, 0) }, cl)
        padCorner.addView(padBtn("✕") { closePad() }.also { it.setPadding(0, 0, 0, 0) }, cl)
        padLayer.addView(padCorner, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END).also { it.setMargins(0, dp(8), dp(8), 0) })

        pad.onEdit = { item -> editPadItem(item) }
        pad.onChanged = { savePad() }
        content.addView(padLayer, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    /** Gửi phím thật vào trang. Phím Shift/Ctrl/Alt đang giữ được tính vào các phím khác. */
    private fun padKey(code: Int, down: Boolean) {
        val w = cur?.web ?: return
        if (!w.hasFocus()) w.requestFocus()
        if (down) padHeld.add(code) else padHeld.remove(code)
        var meta = 0
        if (padHeld.contains(KeyEvent.KEYCODE_SHIFT_LEFT)) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (padHeld.contains(KeyEvent.KEYCODE_CTRL_LEFT)) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (padHeld.contains(KeyEvent.KEYCODE_ALT_LEFT)) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        val now = android.os.SystemClock.uptimeMillis()
        w.dispatchKeyEvent(KeyEvent(now, now, if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun padKeyName() = "pad_" + (try { Uri.parse(cur?.url ?: "").host } catch (e: Exception) { null } ?: "default")

    private fun loadPad() {
        pad.accent = accentColor()
        pad.opacity = prefs.getInt("padalpha", 60).coerceIn(20, 100) / 100f
        pad.items = PadStore.fromJson(prefs.getString(padKeyName(), null))
            ?: PadStore.fromJson(prefs.getString("pad_default", null))
            ?: PadStore.default()
    }

    private fun savePad() {
        val json = PadStore.toJson(pad.items)
        prefs.edit().putString(padKeyName(), json).putString("pad_default", json).apply()
    }

    private fun togglePad() {
        if (padOn) { closePad(); return }
        val t = cur ?: return
        if (!t.url.startsWith("http")) { toast("Hãy mở trang web game trước"); return }
        padOn = true
        if (!gameMode) { toggleGameMode(); padEnteredGame = true }
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (!t.desktop) toggleDesktop(t)
        loadPad()
        pad.editing = false
        padBar.visibility = View.GONE
        padCorner.visibility = View.VISIBLE
        padLayer.visibility = View.VISIBLE
        cur?.web?.requestFocus()
        toast("Phím ảo: bấm ✎ để chỉnh nút, ✕ để tắt")
    }

    private fun closePad() {
        pad.releaseAll()
        padHeld.clear()
        padOn = false
        padEdit = false
        pad.editing = false
        padLayer.visibility = View.GONE
        if (padEnteredGame && gameMode) toggleGameMode()
        padEnteredGame = false
    }

    private fun startPadEdit() {
        padEdit = true
        pad.editing = true
        padBar.visibility = View.VISIBLE
        padCorner.visibility = View.GONE
        toast("Kéo nút để di chuyển, chạm nút để sửa")
    }

    private fun endPadEdit() {
        savePad()
        padEdit = false
        pad.editing = false
        padBar.visibility = View.GONE
        padCorner.visibility = View.VISIBLE
    }

    private fun addPadKey() {
        val item = PadItem(0, "E", "E", 0.5f, 0.5f, 28f)
        pad.items.add(item)
        pad.invalidate()
        editPadItem(item)
    }

    private fun addPadStick() {
        AlertDialog.Builder(this).setTitle("Loại cần điều hướng")
            .setItems(arrayOf("WASD", "Mũi tên")) { _, i ->
                pad.items.add(PadItem(i + 1, "", "", 0.25f, 0.6f, 56f))
                pad.invalidate()
                savePad()
            }.show()
    }

    private fun editPadItem(item: PadItem) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val keyEt = EditText(this)
        val lblEt = EditText(this)
        if (item.type == 0) {
            keyEt.hint = "Phím (ví dụ: E, Space, Shift)"
            keyEt.setText(item.key)
            keyEt.setSingleLine(true)
            lblEt.hint = "Nhãn hiển thị (để trống = tên phím)"
            lblEt.setText(item.label)
            lblEt.setSingleLine(true)
            box.addView(keyEt)
            box.addView(lblEt)
            val help = TextView(this)
            help.text = "Phím hỗ trợ: " + PadKeys.HELP
            help.textSize = 11f
            help.setPadding(0, dp(4), 0, dp(8))
            box.addView(help)
        }
        val tvSize = TextView(this)
        val sb = SeekBar(this)
        val lo = if (item.type == 0) 16 else 40
        val hi = if (item.type == 0) 70 else 100
        sb.max = hi - lo
        sb.progress = (item.size.toInt() - lo).coerceIn(0, hi - lo)
        tvSize.text = "Cỡ: ${sb.progress + lo}"
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, p: Int, fromUser: Boolean) {
                item.size = (p + lo).toFloat()
                tvSize.text = "Cỡ: ${p + lo}"
                pad.invalidate()
            }
            override fun onStartTrackingTouch(b: SeekBar) {}
            override fun onStopTrackingTouch(b: SeekBar) {}
        })
        box.addView(tvSize)
        box.addView(sb)
        // Vùng chạm: tỉ lệ % so với bán kính nút, chỉnh độc lập với cỡ hiển thị
        val hLo = (PadItem.HIT_MIN * 100).toInt()
        val hHi = (PadItem.HIT_MAX * 100).toInt()
        val tvHit = TextView(this)
        tvHit.setPadding(0, dp(12), 0, 0)
        val sbHit = SeekBar(this)
        sbHit.max = (hHi - hLo) / 5
        sbHit.progress = (Math.round(item.hit * 100f / 5f) - hLo / 5).coerceIn(0, sbHit.max)
        tvHit.text = "Vùng chạm: ${sbHit.progress * 5 + hLo}%  (nét chấm quanh nút)"
        sbHit.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, p: Int, fromUser: Boolean) {
                val pct = p * 5 + hLo
                item.hit = pct / 100f
                tvHit.text = "Vùng chạm: $pct%  (nét chấm quanh nút)"
                pad.invalidate()
            }
            override fun onStartTrackingTouch(b: SeekBar) {}
            override fun onStopTrackingTouch(b: SeekBar) {}
        })
        box.addView(tvHit)
        box.addView(sbHit)
        val dlg = AlertDialog.Builder(this)
            .setTitle(if (item.type == 0) "Sửa nút" else if (item.type == 1) "Cần điều hướng (WASD)" else "Cần điều hướng (mũi tên)")
            .setView(box)
            .setPositiveButton("Lưu", null)
            .setNegativeButton("Xoá") { _, _ -> pad.items.remove(item); pad.invalidate(); savePad() }
            .setNeutralButton(if (item.type == 0) "Huỷ" else "Đổi kiểu") { _, _ ->
                if (item.type != 0) { item.type = if (item.type == 1) 2 else 1; pad.invalidate() }
                savePad()
            }
            .show()
        dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            if (item.type == 0) {
                if (PadKeys.code(keyEt.text.toString()) == null) { toast("Phím không hợp lệ"); return@setOnClickListener }
                item.key = keyEt.text.toString().trim().uppercase()
                item.label = lblEt.text.toString().trim()
            }
            pad.invalidate()
            savePad()
            dlg.dismiss()
        }
    }

    private fun padOpacityDialog() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(12), dp(20), 0)
        val sb = SeekBar(this)
        sb.max = 80
        sb.progress = prefs.getInt("padalpha", 60).coerceIn(20, 100) - 20
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, p: Int, fromUser: Boolean) {
                prefs.edit().putInt("padalpha", p + 20).apply()
                pad.opacity = (p + 20) / 100f
                pad.invalidate()
            }
            override fun onStartTrackingTouch(b: SeekBar) {}
            override fun onStopTrackingTouch(b: SeekBar) {}
        })
        box.addView(sb)
        AlertDialog.Builder(this).setTitle("Độ đậm của nút ảo").setView(box).setPositiveButton("Xong", null).show()
    }

    private fun padResetDialog() {
        AlertDialog.Builder(this).setTitle("Đặt lại bố cục mặc định?")
            .setPositiveButton("Đặt lại") { _, _ ->
                prefs.edit().remove(padKeyName()).remove("pad_default").apply()
                pad.items = PadStore.default()
            }
            .setNegativeButton("Huỷ", null).show()
    }

    // ---------------------------------------------------------------- loading effect

    private fun setUrlText(text: String) {
        quiet = true
        urlBar.setText(text)
        quiet = false
        hideSuggest()
    }

    /** Chỉ hiện màn logo khi trang mở từ thanh địa chỉ và sau ~0,3 giây vẫn chưa có hình. */
    private fun armLoader() {
        loaderArmed = true
        val tk = ++loaderToken
        ui.postDelayed({ if (loaderArmed && tk == loaderToken) loader.show() }, 280)
        ui.postDelayed({ if (tk == loaderToken) hideLoader() }, 5000) // chốt an toàn, ví dụ khi liên kết chỉ để tải tệp
    }

    private fun hideLoader() {
        loaderArmed = false
        loader.hide()
    }

    // ---------------------------------------------------------------- gợi ý từ khoá

    private var lastWarm = ""

    /** Tra DNS trước trong luồng nền khi người dùng đang gõ địa chỉ, để lúc bấm Enter đã có sẵn. */
    private fun warmDns(raw: String) {
        val host = try { Uri.parse(if (raw.contains("://")) raw else "https://$raw").host } catch (e: Exception) { null } ?: return
        if (host == lastWarm || !host.contains(".")) return
        lastWarm = host
        Thread { try { java.net.InetAddress.getByName(host) } catch (e: Exception) { } }.start()
    }

    private fun onTyped(q: String) {
        suggestTask?.let { ui.removeCallbacks(it) }
        if (q.isEmpty()) { if (urlBar.hasFocus()) showQuickPanel() else hideSuggest(); return }
        val id = ++suggestSeq
        val local = localSuggest(q)
        val isUrl = q.startsWith("http") || (!q.contains(" ") && q.contains("."))
        if (isUrl) warmDns(q)
        val remoteOk = prefs.getBoolean("suggest", true) && cur?.incognito != true && !isUrl
        val engine = ENGINES[prefs.getInt("engine", 0)].first
        val key = engine + "|" + q.lowercase()
        val cached = sugCache[key]
        renderSuggest(q, local, cached ?: emptyList())
        if (!remoteOk || cached != null) return
        val task = Runnable {
            Thread {
                val r = Suggest.remote(engine, q)
                runOnUiThread {
                    if (r.isNotEmpty()) sugCache[key] = r
                    if (id == suggestSeq && urlBar.hasFocus()) renderSuggest(q, local, r)
                }
            }.start()
        }
        suggestTask = task
        ui.postDelayed(task, 120)
    }

    private fun localSuggest(q: String): List<Sug> {
        val k = q.lowercase()
        val out = ArrayList<Sug>()
        val seen = HashSet<String>()
        fun scan(l: List<Store.Item>, kind: Int) {
            for (i in l) {
                if (out.size >= 3) return
                if ((i.title.lowercase().contains(k) || i.url.lowercase().contains(k)) && seen.add(i.url))
                    out.add(Sug(i.title.ifBlank { i.url }, kind, i.url))
            }
        }
        try {
            scan(bookmarks.list(), 2)
            if (cur?.incognito != true) scan(history.list(), 1)
        } catch (e: Exception) { }
        return out
    }

    /** Search Switcher — chuyển công cụ tìm kiếm ngay trên thanh tìm kiếm, không cần vào Cài đặt.
     *  onPicked được gọi sau khi chuyển, để nơi gọi tự vẽ lại đúng danh sách của nó (giữ bàn phím/tiêu điểm). */
    private fun buildEngineSwitcher(onPicked: () -> Unit): View {
        val d = isDark()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val accent = accentColor()
        val tileBg = if (d) 0xFF2A3350.toInt() else 0xFFF1EFFB.toInt()
        val scroll = HorizontalScrollView(this)
        scroll.isHorizontalScrollBarEnabled = false
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(10), dp(6), dp(10), dp(6))
        val curIdx = prefs.getInt("engine", 0)
        ENGINES.forEachIndexed { i, e ->
            val chip = TextView(this)
            chip.text = e.first
            chip.textSize = 12.5f
            chip.gravity = Gravity.CENTER
            chip.setPadding(dp(13), dp(6), dp(13), dp(6))
            val bg = GradientDrawable()
            bg.cornerRadius = dp(999).toFloat()
            if (i == curIdx) {
                bg.setColor(accent)
                chip.setTextColor(Color.WHITE)
                chip.typeface = android.graphics.Typeface.DEFAULT_BOLD
            } else {
                bg.setColor(tileBg)
                chip.setTextColor(fg)
            }
            chip.background = bg
            chip.setOnClickListener {
                if (i != prefs.getInt("engine", 0)) {
                    prefs.edit().putInt("engine", i).apply()
                    tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
                    toast("Đã chuyển công cụ tìm kiếm sang ${e.first}")
                }
                onPicked()
            }
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.marginEnd = dp(8)
            row.addView(chip, lp)
        }
        scroll.addView(row, LinearLayout.LayoutParams(WRAP, WRAP))
        return scroll
    }

    private fun hideSuggest() {
        suggestSeq++
        suggestTask?.let { ui.removeCallbacks(it) }
        if (::suggestBox.isInitialized) suggestBox.visibility = View.GONE
    }

    /** Bảng truy cập nhanh khi bấm vào thanh địa chỉ: thẻ trang hiện tại (chia sẻ, sao chép, sửa) và lưới lối tắt. */
    private fun showQuickPanel() {
        if (!::suggestBox.isInitialized) return
        val t = cur ?: return
        suggestSeq++
        suggestTask?.let { ui.removeCallbacks(it) }
        val d = isDark()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val sub = (fg and 0x00FFFFFF) or 0x99000000.toInt()
        val accent = accentColor()
        val tileBg = if (d) 0xFF2A3350.toInt() else 0xFFF1EFFB.toInt()
        fun round(color: Int, r: Int): GradientDrawable {
            val g = GradientDrawable(); g.cornerRadius = dp(r).toFloat(); g.setColor(color); return g
        }
        val card = GradientDrawable()
        card.cornerRadius = dp(18).toFloat()
        card.setColor(if (d) 0xFF1B2236.toInt() else Color.WHITE)
        card.setStroke(dp(1), if (d) 0x33FFFFFF else 0x22000000)
        suggestBox.background = card
        suggestBox.setPadding(dp(8), dp(8), dp(8), dp(10))
        suggestBox.removeAllViews()
        val lp = suggestBox.layoutParams as FrameLayout.LayoutParams
        lp.gravity = if (prefs.getInt("addrpos", 0) == 1) Gravity.BOTTOM else Gravity.TOP
        suggestBox.layoutParams = lp
        val o = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, o, true)

        fun closePanel() { hideSuggest(); hideKeyboard(); urlBar.clearFocus() }

        // ---- Search Switcher: đổi công cụ tìm kiếm ngay tại đây, không cần vào Cài đặt
        suggestBox.addView(buildEngineSwitcher { showQuickPanel() }, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- thẻ trang hiện tại
        val onHome = t.url.startsWith(HOME) || t.url.isBlank()
        if (!onHome) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10), dp(8), dp(4), dp(8))
            row.background = round(tileBg, 14)
            val host = (Uri.parse(t.url).host ?: t.url).removePrefix("www.")
            val badge = TextView(this)
            badge.text = host.take(1).uppercase()
            badge.gravity = Gravity.CENTER
            badge.textSize = 16f
            badge.typeface = android.graphics.Typeface.DEFAULT_BOLD
            badge.setTextColor(Color.WHITE)
            badge.background = round(accent, 20)
            row.addView(badge, LinearLayout.LayoutParams(dp(36), dp(36)))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            col.setPadding(dp(10), 0, dp(6), 0)
            val ttl = TextView(this)
            ttl.text = t.title.ifBlank { host }
            ttl.textSize = 15f
            ttl.typeface = android.graphics.Typeface.DEFAULT_BOLD
            ttl.maxLines = 1
            ttl.ellipsize = TextUtils.TruncateAt.END
            ttl.setTextColor(fg)
            col.addView(ttl)
            val u = TextView(this)
            u.text = t.url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
            u.textSize = 12f
            u.maxLines = 1
            u.ellipsize = TextUtils.TruncateAt.END
            u.setTextColor(accent)
            col.addView(u)
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            fun act(glyph: String, size: Float, run: () -> Unit) {
                val b = TextView(this)
                b.text = glyph
                b.textSize = size
                b.gravity = Gravity.CENTER
                b.setTextColor(fg)
                b.setBackgroundResource(o.resourceId)
                b.setOnClickListener { run() }
                row.addView(b, LinearLayout.LayoutParams(dp(40), dp(40)))
            }
            act("↗︎", 19f) { closePanel(); shareText(t.url) }
            act("❐", 18f) { copy(t.url); toast("Đã sao chép liên kết"); closePanel() }
            act("✎", 18f) {
                hideSuggest()
                quiet = true
                urlBar.setText(t.url)
                quiet = false
                urlBar.setSelection(urlBar.text.length)
            }
            suggestBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        // ---- lưới lối tắt
        val items = dials().take(8)
        val cols = 4
        var i = 0
        while (i < items.size) {
            val line = LinearLayout(this)
            line.orientation = LinearLayout.HORIZONTAL
            for (c in 0 until cols) {
                val cell = LinearLayout(this)
                cell.orientation = LinearLayout.VERTICAL
                cell.gravity = Gravity.CENTER_HORIZONTAL
                cell.setPadding(dp(2), dp(10), dp(2), 0)
                if (i + c < items.size) {
                    val dl = items[i + c]
                    val bubble: View
                    if (dl.third.contains("soitrangstore.netlify.app")) {
                        val iv = ImageView(this)
                        iv.setImageBitmap(BitmapFactory.decodeResource(resources, R.raw.siso_store))
                        iv.scaleType = ImageView.ScaleType.CENTER_CROP
                        iv.clipToOutline = true
                        iv.outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(v: View, ol: android.graphics.Outline) { ol.setOval(0, 0, v.width, v.height) }
                        }
                        bubble = iv
                    } else {
                        val tv = TextView(this)
                        tv.text = dl.first
                        tv.gravity = Gravity.CENTER
                        tv.textSize = 20f
                        tv.setTextColor(accent)
                        tv.background = round(tileBg, 26)
                        bubble = tv
                    }
                    cell.addView(bubble, LinearLayout.LayoutParams(dp(52), dp(52)))
                    val nm = TextView(this)
                    nm.text = dl.second
                    nm.textSize = 12f
                    nm.gravity = Gravity.CENTER
                    nm.maxLines = 1
                    nm.ellipsize = TextUtils.TruncateAt.END
                    nm.setTextColor(sub)
                    val nlp = LinearLayout.LayoutParams(MATCH, WRAP)
                    nlp.topMargin = dp(5)
                    cell.addView(nm, nlp)
                    cell.setOnClickListener { closePanel(); loadInput(dl.third) }
                }
                line.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
            }
            suggestBox.addView(line, LinearLayout.LayoutParams(MATCH, WRAP))
            i += cols
        }
        suggestBox.visibility = View.VISIBLE
    }

    private fun renderSuggest(q: String, local: List<Sug>, remote: List<String>) {
        val items = ArrayList<Sug>(local)
        val lower = items.map { it.text.lowercase() }.toSet()
        for (r in remote) { if (items.size >= 7) break; if (r.lowercase() !in lower) items.add(Sug(r, 0, null)) }
        if (items.isEmpty()) { suggestBox.visibility = View.GONE; return }
        val d = isDark()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val sub = (fg and 0x00FFFFFF) or 0x99000000.toInt()
        val card = GradientDrawable()
        card.cornerRadius = dp(18).toFloat()
        card.setColor(if (d) 0xFF1B2236.toInt() else Color.WHITE)
        card.setStroke(dp(1), if (d) 0x33FFFFFF else 0x22000000)
        suggestBox.background = card
        suggestBox.setPadding(0, dp(6), 0, dp(6))
        suggestBox.removeAllViews()
        val lp = suggestBox.layoutParams as FrameLayout.LayoutParams
        lp.gravity = if (prefs.getInt("addrpos", 0) == 1) Gravity.BOTTOM else Gravity.TOP
        suggestBox.layoutParams = lp
        val o = TypedValue()
        theme.resolveAttribute(android.R.attr.selectableItemBackground, o, true)
        // ---- Search Switcher: đổi công cụ tìm kiếm ngay cả khi đang gõ, không cần vào Cài đặt
        suggestBox.addView(buildEngineSwitcher { renderSuggest(q, local, remote) }, LinearLayout.LayoutParams(MATCH, WRAP))
        for (sg in items) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setBackgroundResource(o.resourceId)
            val ic = TextView(this)
            ic.text = when (sg.kind) { 1 -> "↺"; 2 -> "★"; else -> "⌕" }
            ic.textSize = 15f
            ic.gravity = Gravity.CENTER
            ic.setTextColor(accentColor())
            row.addView(ic, LinearLayout.LayoutParams(dp(44), dp(48)))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            val tv = TextView(this)
            tv.textSize = 15f
            tv.maxLines = 1
            tv.ellipsize = TextUtils.TruncateAt.END
            tv.setTextColor(fg)
            val sp = SpannableString(sg.text)
            // phần người dùng đã gõ giữ nguyên, phần gợi ý thêm vào in đậm
            if (sg.kind == 0 && sg.text.startsWith(q, true)) sp.setSpan(StyleSpan(android.graphics.Typeface.BOLD), q.length, sg.text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            tv.text = sp
            col.addView(tv)
            if (sg.url != null) {
                val u = TextView(this)
                u.text = sg.url.removePrefix("https://").removePrefix("http://").removePrefix("www.")
                u.textSize = 11.5f
                u.maxLines = 1
                u.ellipsize = TextUtils.TruncateAt.END
                u.setTextColor(sub)
                col.addView(u)
            }
            row.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
            val fillBtn = TextView(this)
            fillBtn.text = "↖︎"
            fillBtn.textSize = 18f
            fillBtn.gravity = Gravity.CENTER
            fillBtn.setTextColor(sub)
            val fillText = sg.url ?: sg.text
            fillBtn.setOnClickListener {
                urlBar.setText(fillText)
                urlBar.setSelection(urlBar.text.length)
            }
            row.addView(fillBtn, LinearLayout.LayoutParams(dp(44), dp(48)))
            row.setOnClickListener {
                val target = sg.url ?: sg.text
                hideSuggest()
                hideKeyboard()
                urlBar.clearFocus()
                loadInput(target)
            }
            suggestBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        suggestBox.visibility = View.VISIBLE
    }

    // ---------------------------------------------------------------- loading

    private fun loadHome(t: Tab) {
        val bg = File(filesDir, "bg.jpg").exists()
        val html = HomePage.html(isDark(), bg, System.currentTimeMillis(), ENGINES[prefs.getInt("engine", 0)].first, dials(),
            prefs.getBoolean("news", true), String.format("#%06X", accentColor() and 0xFFFFFF))
        t.web.loadDataWithBaseURL(HOME, html, "text/html", "utf-8", HOME)
        t.url = HOME
        if (t === cur) setUrlText("")
    }

    /** Google chặn đăng nhập trong WebView ("Trình duyệt này có thể không an toàn"), nên trang đăng nhập dùng UA kiểu Firefox. */
    /** UA máy tính dùng đúng số phiên bản Chrome của WebView thật (YouTube lỗi phát video nếu UA và client hints lệch nhau). */
    private fun chromeVersion() = Regex("Chrome/([\\d.]+)").find(mobileUa)?.groupValues?.get(1) ?: "124.0.0.0"

    private fun desktopUa() =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${chromeVersion()} Safari/537.36"

    /** Đồng bộ client hints (Sec-CH-UA, navigator.userAgentData) với UA đang dùng: bản máy tính = Linux, không phải mobile. */
    private fun applyUaMeta(w: WebView, desktop: Boolean) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
            val b = UserAgentMetadata.Builder()
            if (desktop) {
                val full = chromeVersion()
                val major = full.substringBefore('.')
                b.setBrandVersionList(listOf(
                    UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(full).build(),
                    UserAgentMetadata.BrandVersion.Builder().setBrand("Google Chrome").setMajorVersion(major).setFullVersion(full).build(),
                    UserAgentMetadata.BrandVersion.Builder().setBrand("Not_A Brand").setMajorVersion("24").setFullVersion("24.0.0.0").build()
                ))
                b.setPlatform("Linux").setMobile(false).setModel("").setPlatformVersion("6.5.0")
                b.setArchitecture("x86").setBitness(64).setFullVersion(full)
            }
            WebSettingsCompat.setUserAgentMetadata(w.settings, b.build())
        } catch (e: Throwable) { }
    }

    private fun applyUa(t: Tab, host: String?) {
        val want = if (host == "accounts.google.com") SIGNIN_UA else if (t.desktop) desktopUa() else mobileUa
        if (t.web.settings.userAgentString != want) {
            t.web.settings.userAgentString = want
            applyUaMeta(t.web, want == desktopUa())
        }
    }

    private fun loadInput(raw: String) {
        val t = cur ?: return
        val s = raw.trim()
        if (s.isEmpty()) return
        val url = when {
            s.startsWith("http://") || s.startsWith("https://") || s.startsWith("about:") -> s
            !s.contains(" ") && Patterns.WEB_URL.matcher(s).matches() -> if (s.contains("://")) s else "https://$s"
            else -> ENGINES[prefs.getInt("engine", 0)].second + Uri.encode(s)
        }
        armLoader()
        val host = Uri.parse(url).host ?: ""
        applyUa(t, host)
        var go = url
        if (prefs.getBoolean("httpsonly", false) && !httpOk.contains(host)) {
            go = WebExtras.upgradeHttps(url)
            if (go != url) upgradedHosts.add(host)
        }
        t.web.loadUrl(go)
    }

    // ---------------------------------------------------------------- trình code tích hợp (✐)

    /** fromPage = true: nạp HTML của trang đang xem vào trình code; false: mở trình code trống. */
    private fun openCode(fromPage: Boolean) {
        val i = Intent(this, CodeActivity::class.java)
        val t = cur
        if (!fromPage || t == null) { codeLauncher.launch(i); return }
        if (!t.url.startsWith("http")) {
            toast("Trang này không có HTML web — mở trình code trống")
            codeLauncher.launch(i); return
        }
        val js = "(function(){var c=document.documentElement.cloneNode(true);" +
            "c.querySelectorAll('[data-siso],#__sisoR').forEach(function(e){e.remove()});" +
            "return '<!DOCTYPE html>\\n'+c.outerHTML;})()"
        t.web.evaluateJavascript(js) { raw ->
            val html = try { JSONTokener(raw).nextValue() as? String } catch (e: Exception) { null }
            if (html == null) { toast("Không đọc được HTML của trang"); return@evaluateJavascript }
            try {
                val f = File(cacheDir, "page_source.html")
                f.writeText(html)
                i.putExtra(CodeActivity.EXTRA_FILE, f.absolutePath)
                i.putExtra(CodeActivity.EXTRA_URL, t.url)
                i.putExtra(CodeActivity.EXTRA_TITLE, t.title)
                codeLauncher.launch(i)
            } catch (e: Exception) { toast("Không lưu được HTML để mở") }
        }
    }

    // ---------------------------------------------------------------- translate

    private fun translatePage(tab: Tab? = cur) {
        val t = tab ?: return
        val u = t.url
        if (!u.startsWith("http")) { toast("Hãy mở một trang web trước"); return }
        val uri = Uri.parse(u)
        val host = uri.host ?: return
        if (host.endsWith(".translate.goog")) { t.web.loadUrl(untranslate(uri)); return }
        val nh = host.replace("-", "--").replace(".", "-") + ".translate.goog"
        val q = uri.encodedQuery
        val sb = StringBuilder("https://").append(nh).append(uri.encodedPath ?: "/").append("?")
        if (!q.isNullOrEmpty()) sb.append(q).append("&")
        sb.append("_x_tr_sl=auto&_x_tr_tl=vi&_x_tr_hl=vi&_x_tr_pto=wapp")
        t.web.loadUrl(sb.toString())
    }

    private fun untranslate(uri: Uri): String {
        val h = (uri.host ?: "").removeSuffix(".translate.goog").replace("--", "\u0000").replace("-", ".").replace("\u0000", "-")
        val q = uri.encodedQuery?.split("&")?.filter { !it.startsWith("_x_tr_") }?.joinToString("&")
        return "https://$h${uri.encodedPath ?: "/"}" + (if (!q.isNullOrEmpty()) "?$q" else "")
    }

    // ---------------------------------------------------------------- downloads / media

    private fun cookiesFor(t: Tab?, url: String): String? = try {
        if (t != null && t.incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE))
            ProfileStore.getInstance().getProfile("incognito")?.cookieManager?.getCookie(url)
        else CookieManager.getInstance().getCookie(url)
    } catch (e: Exception) { null }

    private fun downloadProxy(): java.net.Proxy? {
        if (!prefs.getBoolean("proxyOn", false)) return null
        val p = (prefs.getString("proxy", "") ?: "").trim()
        if (p.isEmpty()) return null
        return try {
            val socks = p.startsWith("socks", true)
            val hp = p.substringAfter("://").substringBefore('/')
            java.net.Proxy(if (socks) java.net.Proxy.Type.SOCKS else java.net.Proxy.Type.HTTP,
                java.net.InetSocketAddress.createUnresolved(hp.substringBeforeLast(':'), hp.substringAfterLast(':').toInt()))
        } catch (e: Exception) { null }
    }

    private fun askNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
    }

    private fun download(url: String, cd: String? = null, mime: String? = null, tab: Tab? = cur) {
        if (!(url.startsWith("http://") || url.startsWith("https://") || url.startsWith("data:"))) {
            toast("Không tải được loại liên kết này"); return
        }
        askNotifPermission()
        val ua = tab?.web?.settings?.userAgentString ?: mobileUa
        val ref = tab?.url?.takeIf { it.startsWith("http") }
        dl.start(url, cd, mime, ua, cookiesFor(tab, url), ref, downloadProxy())
    }

    private fun downloadBlob(t: Tab, url: String, cd: String?, mime: String?) {
        askNotifPermission()
        blobAsk = System.currentTimeMillis()
        val name = android.webkit.URLUtil.guessFileName(url, cd, mime)
        val js = "(function(u,n){fetch(u).then(function(r){return r.blob()}).then(function(b){var f=new FileReader();" +
            "f.onload=function(){var d=f.result;Siso.blobData(n,b.type||'',d.substring(d.indexOf(',')+1));};f.readAsDataURL(b);})" +
            ".catch(function(e){Siso.blobFail(String(e));});})(" + JSONObject.quote(url) + "," + JSONObject.quote(name) + ")"
        t.web.evaluateJavascript(js, null)
        toast("Đang lấy dữ liệu tệp…")
    }

    private fun copy(text: String) {
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("url", text))
    }

    private fun showMedia() {
        val t = cur ?: return
        t.web.evaluateJavascript(SCAN_JS) { raw ->
            val found = LinkedHashMap<String, String>()
            t.media.keys.forEach { found[it] = "v" }
            try {
                val s = JSONTokener(raw).nextValue()
                if (s is String) {
                    val a = JSONArray(s)
                    for (i in 0 until a.length()) {
                        val o = a.getJSONObject(i)
                        if (!found.containsKey(o.getString("u"))) found[o.getString("u")] = o.getString("t")
                    }
                }
            } catch (e: Exception) { }
            if (found.isEmpty()) { toast("Không tìm thấy video/ảnh nào trong trang"); return@evaluateJavascript }
            val urls = found.keys.toList()
            fun hls(u: String) = u.contains(".m3u8") || u.contains(".mpd")
            val labels = urls.map { u ->
                (if (found[u] == "v") "Video: " else "Ảnh: ") + (if (hls(u)) "HLS " else "") + (Uri.parse(u).lastPathSegment ?: u).take(45)
            }.toTypedArray()
            val checked = BooleanArray(urls.size) { urls.size == 1 }
            AlertDialog.Builder(this).setTitle("Tải về (${urls.size})")
                .setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
                .setPositiveButton("Tải") { _, _ ->
                    urls.forEachIndexed { i, u ->
                        if (checked[i]) {
                            if (hls(u)) { copy(u); toast("Luồng HLS không tải trực tiếp được, đã chép liên kết") }
                            else if (found[u] == "v") {
                                // gợi ý loại tệp theo đuôi, mặc định mp4 để không ra đuôi .bin
                                val pe = (Uri.parse(u).lastPathSegment ?: "").substringAfterLast('.', "").lowercase()
                                val hint = MimeTypeMap.getSingleton().getMimeTypeFromExtension(pe)?.takeIf { it.startsWith("video/") || it.startsWith("audio/") } ?: "video/mp4"
                                download(u, null, hint)
                            } else download(u)
                        }
                    }
                }
                .setNegativeButton("Đóng", null).show()
        }
    }

    private fun showLinkMenu(url: String, image: Boolean, text: String? = null) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        fun add(l: String, a: () -> Unit) { items.add(l to a) }
        val web = url.startsWith("http://") || url.startsWith("https://")
        add("Mở bằng thẻ mới và chuyển đến") { newTab(url, false) }
        add("Mở bằng thẻ mới (chạy nền)") { newTab(url, false, false); toast("Đã mở tab nền") }
        add("Mở bằng thẻ ẩn danh") { newTab(url, true) }
        if (web) add("Mở bằng ứng dụng khác") { openExternal(url) }
        if (web && !image) add("Xem trước trang") { previewPage(url) }
        add("Sao chép địa chỉ liên kết") { copy(url); toast("Đã chép") }
        if (!image && !text.isNullOrBlank()) add("Sao chép văn bản liên kết") { copy(text.trim()); toast("Đã chép") }
        if (image) add("◎ Tìm bằng ảnh / Dịch ảnh") { lensFromWebImage(url) }
        add(if (image) "Tải ảnh về" else "Tải đường liên kết xuống") { download(url) }
        if (web && !image) add("Thêm vào danh sách đọc") {
            readingList.add(Store.Item(text?.trim().takeUnless { it.isNullOrEmpty() } ?: url, url))
            toast("Đã thêm vào danh sách đọc")
        }
        add("Chia sẻ đường liên kết") { shareText(url) }
        add("Ẩn quảng cáo thủ công") { startAdPicker() }
        AlertDialog.Builder(this).setTitle(url.take(60))
            .setItems(items.map { it.first }.toTypedArray()) { _, i -> items[i].second() }.show()
    }

    private fun openExternal(url: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE)
            startActivity(Intent.createChooser(i, "Mở bằng"))
        } catch (e: Exception) { toast("Không mở được liên kết") }
    }

    private fun shareText(text: String) {
        try {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_TEXT, text)
            startActivity(Intent.createChooser(i, "Chia sẻ"))
        } catch (e: Exception) { toast("Không chia sẻ được") }
    }

    /** Xem nhanh trang trong hộp thoại mà không mở tab. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun previewPage(url: String) {
        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.settings.allowFileAccess = false
        w.settings.allowContentAccess = false
        w.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        w.webViewClient = WebViewClient()
        val box = FrameLayout(this)
        box.addView(w, FrameLayout.LayoutParams(MATCH, (resources.displayMetrics.heightPixels * 0.65).toInt()))
        AlertDialog.Builder(this).setTitle(url.take(60))
            .setView(box)
            .setPositiveButton("Mở trong tab mới") { _, _ -> newTab(url, false) }
            .setNegativeButton("Đóng", null)
            .setOnDismissListener { box.removeAllViews(); w.destroy() }
            .show()
        w.loadUrl(url)
    }

    // ---------------------------------------------------------------- ẩn quảng cáo thủ công

    private fun adRules(): JSONObject = try { JSONObject(prefs.getString("adrules", "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    @Synchronized
    private fun saveAdRule(host: String, sel: String) {
        val o = adRules()
        val a = o.optJSONArray(host) ?: JSONArray()
        for (i in 0 until a.length()) if (a.optString(i) == sel) return
        a.put(sel)
        o.put(host, a)
        prefs.edit().putString("adrules", o.toString()).apply()
    }

    private fun adRuleCount(): Int {
        val o = adRules()
        var n = 0
        o.keys().forEach { n += o.optJSONArray(it)?.length() ?: 0 }
        return n
    }

    /** JS ẩn các mục người dùng đã chọn trên trang thuộc tên miền này; null nếu chưa có mục nào. */
    private fun adRulesJs(host: String): String? {
        val a = adRules().optJSONArray(host) ?: return null
        if (a.length() == 0) return null
        val css = StringBuilder()
        for (i in 0 until a.length()) css.append(a.optString(i)).append("{display:none!important}")
        return "(function(){var s=document.createElement('style');s.setAttribute('data-siso','1');s.textContent=" + JSONObject.quote(css.toString()) +
            ";(document.head||document.documentElement).appendChild(s);})();"
    }

    private fun startAdPicker() {
        val t = cur ?: return
        if (!t.url.startsWith("http") || t.url.startsWith(HOME)) { toast("Hãy mở một trang web rồi thử lại"); return }
        adPicking = true
        t.web.evaluateJavascript(AD_PICK_JS, null)
    }

    private var uiBgBmp: Bitmap? = null

    /** Ảnh nền (cắt vừa khung) phủ lớp mờ cùng màu chủ đề để chữ trên thanh vẫn đọc được; null nếu tắt hoặc chưa có ảnh. */
    private fun uiBackground(bg: Int): android.graphics.drawable.Drawable? {
        if (!prefs.getBoolean("uibg", false)) return null
        val f = File(filesDir, "bg.jpg")
        if (!f.exists()) return null
        if (uiBgBmp == null) {
            uiBgBmp = try {
                val o = BitmapFactory.Options()
                o.inJustDecodeBounds = true
                BitmapFactory.decodeFile(f.path, o)
                var ss = 1
                while (o.outWidth / ss > 1600 || o.outHeight / ss > 1600) ss *= 2
                val o2 = BitmapFactory.Options()
                o2.inSampleSize = ss
                BitmapFactory.decodeFile(f.path, o2)
            } catch (e: Throwable) { null }
        }
        val b = uiBgBmp ?: return null
        val scrim = android.graphics.drawable.ColorDrawable((bg and 0x00FFFFFF) or 0xB8000000.toInt())
        return android.graphics.drawable.LayerDrawable(arrayOf(CropDrawable(b), scrim))
    }

    private fun saveBg(uri: Uri) {
        try {
            val o = BitmapFactory.Options()
            o.inJustDecodeBounds = true
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
            var ss = 1
            while (o.outWidth / ss > 2000 || o.outHeight / ss > 2000) ss *= 2
            val o2 = BitmapFactory.Options()
            o2.inSampleSize = ss
            val bmp = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o2) }
            if (bmp == null) { toast("Không đọc được ảnh"); return }
            File(filesDir, "bg.jpg").outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
            uiBgBmp = null
            applyTheme()
            toast("Đã đổi hình nền")
        } catch (e: Exception) { toast("Không đọc được ảnh") }
    }

    // ---------------------------------------------------------------- proxy / VPN

    private fun applyProxy() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return
        val p = prefs.getString("proxy", "") ?: ""
        val ex = ContextCompat.getMainExecutor(this)
        try {
            if (prefs.getBoolean("proxyOn", false) && p.isNotBlank()) {
                ProxyController.getInstance().setProxyOverride(ProxyConfig.Builder().addProxyRule(p.trim()).build(), ex, Runnable { })
            } else {
                ProxyController.getInstance().clearProxyOverride(ex, Runnable { })
            }
        } catch (e: Exception) { toast("Proxy không hợp lệ") }
    }

    private fun showProxy() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) toast("WebView của máy chưa hỗ trợ proxy, hãy dùng VPN hệ thống")
        val et = EditText(this)
        et.setText(prefs.getString("proxy", ""))
        et.hint = "vd: 1.2.3.4:8080 hoặc socks5://1.2.3.4:1080"
        et.setSingleLine(true)
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        AlertDialog.Builder(this).setTitle("VPN / Proxy")
            .setMessage("Mọi lưu lượng của Siso Browser sẽ đi qua máy chủ proxy này. Muốn VPN cho cả máy, hãy dùng app VPN (WireGuard...) qua nút bên dưới.")
            .setView(box)
            .setPositiveButton("Bật") { _, _ ->
                prefs.edit().putString("proxy", et.text.toString()).putBoolean("proxyOn", true).apply()
                applyProxy(); cur?.web?.reload(); toast("Đã bật proxy")
            }
            .setNegativeButton("Tắt") { _, _ ->
                prefs.edit().putBoolean("proxyOn", false).apply()
                applyProxy(); cur?.web?.reload(); toast("Đã tắt proxy")
            }
            .setNeutralButton("VPN hệ thống") { _, _ ->
                try { startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } catch (e: Exception) { toast("Không mở được cài đặt VPN") }
            }.show()
    }

    // ---------------------------------------------------------------- menu

    private fun ck(on: Boolean) = if (on) "● " else "○ "
    private fun toggle(k: String, def: Boolean): Boolean {
        val v = !prefs.getBoolean(k, def)
        prefs.edit().putBoolean(k, v).apply()
        return v
    }

    private class MenuTile(val glyph: String, val label: String, val on: Boolean, val stay: Boolean = false, val state: String? = null, val act: () -> Unit)

    // ---------------------------------------------------------------- Ống kính AI

    private fun lensOpen(): Lens {
        val l = lens ?: Lens(this, lensHost).also { lens = it }
        l.show()
        return l
    }

    /** Mở Ống kính AI (chưa có ảnh: người dùng chọn Chụp / Thư viện). */
    private fun openLens() { lensOpen() }

    private fun lensFromUri(uri: Uri) {
        val l = lensOpen()
        l.setLoading("Đang đọc ảnh…")
        Thread {
            val bmp = Lens.decode(this, uri)
            runOnUiThread {
                if (bmp != null) l.setImage(bmp) else l.setError("Không đọc được ảnh này. Thử ảnh khác nhé.")
            }
        }.start()
    }

    private fun lensTakePhoto() {
        needAndroidPerms(listOf(android.Manifest.permission.CAMERA)) { ok ->
            if (!ok) { toast("Cần quyền máy ảnh để chụp"); return@needAndroidPerms }
            try {
                val dir = File(cacheDir, "lens").apply { mkdirs() }
                val f = File(dir, "photo_${System.currentTimeMillis()}.jpg")
                val u = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
                lensPhotoUri = u
                takeLens.launch(u)
            } catch (e: Exception) { toast("Không mở được máy ảnh") }
        }
    }

    /** Gửi một ảnh đang hiện trên trang web (giữ ảnh → Tìm bằng ảnh / Dịch ảnh) vào Ống kính AI. */
    private fun lensFromWebImage(url: String) {
        val l = lensOpen()
        l.setLoading("Đang tải ảnh…")
        val ref = cur?.url?.takeIf { it.startsWith("http") }
        val ck = try { CookieManager.getInstance().getCookie(url) } catch (e: Exception) { null }
        Lens.fetch(url, ref, ck) { bmp ->
            if (bmp != null) l.setImage(bmp)
            else l.setError("Không tải được ảnh này (trang chặn hoặc ảnh dạng blob). Hãy chụp màn hình rồi chọn ảnh từ Thư viện.")
        }
    }

    /** Hỏi AI về trang đang xem (lấy chữ của trang làm ngữ cảnh). */
    private fun askAi(first: String?) {
        val chips = listOf("Tóm tắt trang này", "Giải thích đơn giản", "Dịch sang tiếng Việt", "Trang này có đáng tin không?")
        val w = cur?.web
        if (w == null) { Ai.showChat(this, "Hỏi AI", null, chips, first); return }
        w.evaluateJavascript("(function(){try{return (document.title||'')+'\\n'+location.href+'\\n\\n'+document.body.innerText}catch(e){return ''}})()") { r ->
            val text = try { (org.json.JSONTokener(r).nextValue() as? String) ?: "" } catch (e: Exception) { "" }
            Ai.showChat(this, "Hỏi AI về trang này", text, chips, first)
        }
    }

    /** Dịch giọng nói trong video sang tiếng Việt (phụ đề nổi). Dùng chung dịch vụ với menu Hỗ trợ game. */
    private fun toggleVoiceTr() {
        if (VoiceTranslateService.running) { VoiceTranslateService.stop(this); toast("Đã tắt dịch giọng"); return }
        if (android.os.Build.VERSION.SDK_INT < 29) { toast("Cần Android 10 trở lên để thu âm thanh đang phát"); return }
        if (!Coach.hasKey(this)) { toast("Chưa có khóa Gemini. Dán khóa ở Hỗ trợ game → Cài đặt → Hỗ trợ (dự đoán)"); return }
        try { startActivity(Intent(this, VoiceTranslateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
        catch (e: Exception) { toast("Không mở được hộp thoại xin quyền") }
    }

    // ---- cài đặt giọng đọc bản dịch: cùng khóa lưu (tts_rate, tts_voice*, vt_gender) với bảng Hỗ trợ game
    private var vsTts: android.speech.tts.TextToSpeech? = null
    private var vsReady = false

    private fun withVsTts(cb: (android.speech.tts.TextToSpeech) -> Unit) {
        val t = vsTts
        if (t != null && vsReady) { cb(t); return }
        vsTts?.let { try { it.shutdown() } catch (e: Throwable) { } }
        vsReady = false
        vsTts = android.speech.tts.TextToSpeech(this) { st ->
            val tt = vsTts
            if (st != android.speech.tts.TextToSpeech.SUCCESS || tt == null) { toast("Máy không có bộ đọc giọng nói"); vsTts = null; return@TextToSpeech }
            val r = tt.setLanguage(java.util.Locale("vi", "VN"))
            if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                toast("Máy chưa có giọng tiếng Việt: cài ở Cài đặt → Chuyển văn bản thành giọng nói")
                try { tt.shutdown() } catch (e: Throwable) { }
                vsTts = null; return@TextToSpeech
            }
            vsReady = true
            cb(tt)
        }
    }

    private var vsG: GeminiSpeaker? = null

    private fun vsSample(gender: Char? = null) {
        if (GeminiTts.enabled(this)) {
            val sp = vsG ?: GeminiSpeaker(this, android.media.AudioAttributes.USAGE_ASSISTANT).also { vsG = it }
            sp.speak("Xin chào, đây là giọng đọc bản dịch.", gender, true,
                onFail = { runOnUiThread { toast("Giọng Gemini lỗi (mạng hoặc khóa Gemini)") } })
            return
        }
        withVsTts { t ->
            TtsPrefs.apply(this, t, gender)
            t.speak("Xin chào, đây là giọng đọc bản dịch.", android.speech.tts.TextToSpeech.QUEUE_FLUSH, TtsPrefs.params(this), "vsSample")
        }
    }

    private fun showVoiceSettings() {
        val sp = GameAssist.sp(this)
        val d = isDark()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), dp(4))
        fun render() {
            box.removeAllViews()
            fun btn(text: String, act: () -> Unit): TextView {
                val b = TextView(this)
                b.text = text; b.textSize = 14f; b.setTextColor(fg)
                b.setPadding(dp(12), dp(10), dp(12), dp(10))
                b.gravity = Gravity.CENTER
                b.background = GradientDrawable().apply { setColor(if (d) 0x22FFFFFF else 0x14000000); cornerRadius = dp(12).toFloat() }
                b.setOnClickListener { act() }
                return b
            }
            fun lp() = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) }
            fun row(vararg v: View) {
                val r = LinearLayout(this); r.orientation = LinearLayout.HORIZONTAL; r.gravity = Gravity.CENTER_VERTICAL
                v.forEach { r.addView(it, lp()) }
                box.addView(r)
            }
            val t = TextView(this)
            t.text = "Tốc độ đọc: " + sp.getInt("tts_rate", 100) + "%"
            t.setTextColor(fg); t.textSize = 14f
            val rate = LinearLayout(this); rate.orientation = LinearLayout.HORIZONTAL; rate.gravity = Gravity.CENTER_VERTICAL
            rate.addView(t, LinearLayout.LayoutParams(0, WRAP, 2f))
            rate.addView(btn("−") { sp.edit().putInt("tts_rate", (sp.getInt("tts_rate", 100) - 10).coerceIn(50, 200)).apply(); render() }, lp())
            rate.addView(btn("+") { sp.edit().putInt("tts_rate", (sp.getInt("tts_rate", 100) + 10).coerceIn(50, 200)).apply(); render() }, lp())
            box.addView(rate)
            val tv = TextView(this)
            tv.text = "Âm lượng giọng đọc: " + sp.getInt("tts_vol", 100) + "%"
            tv.setTextColor(fg); tv.textSize = 14f
            val vol = LinearLayout(this); vol.orientation = LinearLayout.HORIZONTAL; vol.gravity = Gravity.CENTER_VERTICAL
            vol.addView(tv, LinearLayout.LayoutParams(0, WRAP, 2f))
            vol.addView(btn("−") { sp.edit().putInt("tts_vol", (sp.getInt("tts_vol", 100) - 10).coerceIn(10, 100)).apply(); render(); vsSample() }, lp())
            vol.addView(btn("+") { sp.edit().putInt("tts_vol", (sp.getInt("tts_vol", 100) + 10).coerceIn(10, 100)).apply(); render(); vsSample() }, lp())
            box.addView(vol)
            val gem = GeminiTts.enabled(this)
            row(btn(if (gem) "Nguồn giọng: Gemini (AI)" else "Nguồn giọng: Máy") { GeminiTts.toggleEngine(this); render() })
            row(
                btn("Giọng đọc: " + (if (gem) GeminiTts.label(this, 0) else TtsPrefs.voiceLabel(this))) {
                    if (gem) { GeminiTts.cycle(this, 0); vsSample(); render() }
                    else withVsTts { tt ->
                        if (!TtsPrefs.cycleVoice(this, tt, 0)) toast("Máy không liệt kê giọng tiếng Việt nào để chọn")
                        else { vsSample(); render() }
                    }
                },
                btn("Nghe thử") { vsSample() }
            )
            if (sp.getBoolean("vt_gender", true)) {
                row(
                    btn("Giọng nam: " + (if (gem) GeminiTts.label(this, 1) else TtsPrefs.voiceLabel(this, 1))) {
                        if (gem) { GeminiTts.cycle(this, 1); vsSample('M'); render() }
                        else withVsTts { tt ->
                            if (!TtsPrefs.cycleVoice(this, tt, 1)) toast("Máy không liệt kê giọng tiếng Việt nào để chọn")
                            else { vsSample('M'); render() }
                        }
                    },
                    btn("Giọng nữ: " + (if (gem) GeminiTts.label(this, 2) else TtsPrefs.voiceLabel(this, 2))) {
                        if (gem) { GeminiTts.cycle(this, 2); vsSample('F'); render() }
                        else withVsTts { tt ->
                            if (!TtsPrefs.cycleVoice(this, tt, 2)) toast("Máy không liệt kê giọng tiếng Việt nào để chọn")
                            else { vsSample('F'); render() }
                        }
                    }
                )
            }
        }
        render()
        AlertDialog.Builder(this).setTitle("Giọng đọc bản dịch").setView(box)
            .setPositiveButton("Xong", null)
            .setOnDismissListener {
                try { vsTts?.stop(); vsTts?.shutdown() } catch (e: Throwable) { }
                vsTts = null; vsReady = false
                try { vsG?.shutdown() } catch (e: Throwable) { }
                vsG = null
            }.show()
    }

    private fun showMenu(animate: Boolean = true) {
        val t = cur ?: return
        val d = isDark()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val sub = (fg and 0x00FFFFFF) or 0x99000000.toInt()
        val accent = accentColor()
        val cardBg = if (d) 0xFF1E2640.toInt() else 0xFFF1EFFB.toInt()
        val dlg = object : android.app.Dialog(this) {
            var panel: View? = null
            var closing = false
            /** Đóng ngay, không có hiệu ứng. */
            fun dismissNow() { closing = true; super.dismiss() }
            /** Bảng tự trượt về mép phải rồi mới đóng, dù bấm ra ngoài, bấm Quay lại hay chọn một mục. */
            override fun dismiss() {
                if (closing) return
                val v = panel
                if (v == null || !isShowing || v.width == 0) { dismissNow(); return }
                closing = true
                v.animate().translationX(v.width.toFloat()).setDuration(170).withEndAction { super.dismiss() }.start()
            }
        }
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(18), dp(14), dp(10), dp(8))
        val r = dp(22).toFloat()
        val bg = GradientDrawable()
        bg.setColor(if (d) 0xFF151B2D.toInt() else 0xFFFFFFFF.toInt())
        bg.cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        box.background = bg
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(body)
        box.addView(scroll, LinearLayout.LayoutParams(MATCH, 0, 1f))

        fun rounded(color: Int, radius: Int): GradientDrawable {
            val g = GradientDrawable()
            g.cornerRadius = dp(radius).toFloat()
            g.setColor(color)
            return g
        }
        fun go(act: () -> Unit) { dlg.dismiss(); act() }

        // ---- hồ sơ: ảnh, tên, hai nút nhỏ xếp dưới tên (giống bản menu cũ)
        val signed = googleSignedIn()
        val tint = (accent and 0x00FFFFFF) or 0x24000000
        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(14), dp(12), dp(4), dp(12))
        head.background = rounded(cardBg, 20)
        val av = ImageView(this)
        av.setImageDrawable(DefaultAvatar(d))
        av.scaleType = ImageView.ScaleType.FIT_XY
        av.clipToOutline = true
        av.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) { o.setOval(0, 0, v.width, v.height) }
        }
        av.setOnClickListener { go { googleAccount() } }
        head.addView(av, LinearLayout.LayoutParams(dp(46), dp(46)))
        val who = LinearLayout(this)
        who.orientation = LinearLayout.VERTICAL
        who.setPadding(dp(14), 0, dp(6), 0)
        val nm = TextView(this)
        nm.text = prefs.getString("profile", PROFILE_DEFAULT) ?: PROFILE_DEFAULT
        nm.textSize = 17f
        nm.typeface = android.graphics.Typeface.DEFAULT_BOLD
        nm.setTextColor(fg)
        nm.maxLines = 1
        nm.ellipsize = TextUtils.TruncateAt.END
        nm.setOnClickListener { go { renameProfile() } }
        who.addView(nm)
        fun chip(text: String, act: () -> Unit) {
            val c = TextView(this)
            c.text = text
            c.textSize = 12f
            c.setTextColor(accent)
            c.setPadding(dp(10), dp(5), dp(10), dp(5))
            c.background = rounded(tint, 14)
            c.setOnClickListener { go { act() } }
            val lp = LinearLayout.LayoutParams(WRAP, WRAP)
            lp.topMargin = dp(6)
            who.addView(c, lp)
        }
        chip("Sao lưu dữ liệu") { showBackup() }
        chip(if (signed) "Đã đăng nhập Google" else "Đăng nhập Google") { googleAccount() }
        head.addView(who, LinearLayout.LayoutParams(0, WRAP, 1f))
        val gear = TextView(this)
        gear.text = "⋮"
        gear.textSize = 22f
        gear.gravity = Gravity.CENTER
        gear.setTextColor(fg)
        gear.setOnClickListener { go { showSettings() } }
        head.addView(gear, LinearLayout.LayoutParams(dp(44), dp(44)))
        body.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))

        // ---- bộ dựng: nhãn nhóm (màu nhấn), nút tròn, nút rộng 2 cột, hàng danh sách
        fun label(p: LinearLayout, text: String) {
            val tl = TextView(this)
            tl.text = text
            tl.textSize = 13f
            tl.setTextColor(accent)
            tl.typeface = android.graphics.Typeface.DEFAULT_BOLD
            tl.setPadding(dp(6), dp(18), 0, dp(4))
            p.addView(tl)
        }
        fun circles(p: LinearLayout, items: List<MenuTile>, cols: Int) {
            items.chunked(cols).forEach { rowTiles ->
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                rowTiles.forEach { tile ->
                    val cell = LinearLayout(this)
                    cell.orientation = LinearLayout.VERTICAL
                    cell.gravity = Gravity.CENTER_HORIZONTAL
                    cell.setPadding(dp(1), dp(8), dp(1), dp(6))
                    val g = TextView(this)
                    g.text = tile.glyph
                    g.textSize = if (tile.glyph.length > 2) 12f else 19f
                    g.gravity = Gravity.CENTER
                    g.setTextColor(if (tile.on) Color.WHITE else fg)
                    val gb = GradientDrawable()
                    gb.shape = GradientDrawable.OVAL
                    gb.setColor(if (tile.on) accent else cardBg)
                    g.background = gb
                    cell.addView(g, LinearLayout.LayoutParams(dp(46), dp(46)))
                    val l = TextView(this)
                    l.text = tile.label
                    l.textSize = 12f
                    l.gravity = Gravity.CENTER
                    l.maxLines = 2
                    l.ellipsize = TextUtils.TruncateAt.END
                    l.setTextColor(fg)
                    val llp = LinearLayout.LayoutParams(MATCH, WRAP)
                    llp.topMargin = dp(4)
                    cell.addView(l, llp)
                    if (tile.state != null) {
                        val s = TextView(this)
                        s.text = tile.state
                        s.textSize = 10.5f
                        s.gravity = Gravity.CENTER
                        s.setTextColor(sub)
                        cell.addView(s, LinearLayout.LayoutParams(MATCH, WRAP))
                    }
                    cell.setOnClickListener {
                        if (tile.stay) { dlg.dismissNow(); tile.act(); showMenu(false) } else go { tile.act() }
                    }
                    row.addView(cell, LinearLayout.LayoutParams(0, WRAP, 1f))
                }
                repeat(cols - rowTiles.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
                p.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        fun wide(p: LinearLayout, items: List<MenuTile>) {
            items.chunked(2).forEach { pair ->
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                pair.forEach { tile ->
                    val b = LinearLayout(this)
                    b.orientation = LinearLayout.HORIZONTAL
                    b.gravity = Gravity.CENTER_VERTICAL
                    b.setPadding(dp(12), dp(10), dp(10), dp(10))
                    b.background = rounded(cardBg, 14)
                    val g = TextView(this)
                    g.text = tile.glyph
                    g.textSize = 16f
                    g.gravity = Gravity.CENTER
                    g.setTextColor(accent)
                    b.addView(g, LinearLayout.LayoutParams(dp(26), WRAP))
                    val l = TextView(this)
                    l.text = tile.label
                    l.textSize = 13.5f
                    l.maxLines = 2
                    l.ellipsize = TextUtils.TruncateAt.END
                    l.setTextColor(fg)
                    l.typeface = android.graphics.Typeface.DEFAULT_BOLD
                    val tlp = LinearLayout.LayoutParams(0, WRAP, 1f)
                    tlp.leftMargin = dp(8)
                    b.addView(l, tlp)
                    b.setOnClickListener { go { tile.act() } }
                    val lp = LinearLayout.LayoutParams(0, dp(48), 1f)
                    lp.setMargins(dp(3), dp(3), dp(3), dp(3))
                    row.addView(b, lp)
                }
                if (pair.size < 2) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                p.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
            }
        }
        fun listRow(p: LinearLayout, glyph: String, title: String, subtitle: String?, act: () -> Unit) {
            val rw = LinearLayout(this)
            rw.orientation = LinearLayout.HORIZONTAL
            rw.gravity = Gravity.CENTER_VERTICAL
            rw.setPadding(dp(4), dp(9), dp(4), dp(9))
            val g = TextView(this)
            g.text = glyph
            g.textSize = 16f
            g.gravity = Gravity.CENTER
            g.setTextColor(accent)
            g.background = rounded(cardBg, 12)
            rw.addView(g, LinearLayout.LayoutParams(dp(38), dp(38)))
            val tx = LinearLayout(this)
            tx.orientation = LinearLayout.VERTICAL
            tx.setPadding(dp(14), 0, 0, 0)
            val a = TextView(this)
            a.text = title
            a.textSize = 16f
            a.setTextColor(fg)
            tx.addView(a)
            if (subtitle != null) {
                val b = TextView(this)
                b.text = subtitle
                b.textSize = 12f
                b.maxLines = 2
                b.ellipsize = TextUtils.TruncateAt.END
                b.setTextColor(sub)
                tx.addView(b)
            }
            rw.addView(tx, LinearLayout.LayoutParams(0, WRAP, 1f))
            rw.setOnClickListener { go { act() } }
            p.addView(rw, LinearLayout.LayoutParams(MATCH, WRAP))
        }

        // ---- 1) bật / tắt nhanh: 3 cột, có chữ Bật / Tắt dưới mỗi nút
        val proxyOn = prefs.getBoolean("proxyOn", false)
        val saver = prefs.getBoolean("noimg", false)
        val ads = prefs.getBoolean("adblock", true)
        val track = prefs.getBoolean("trackblock", true)
        val autoTr = prefs.getBoolean("autotr", false)
        val vtSpeak = GameAssist.sp(this).getBoolean("vt_speak", false)
        fun bt(b: Boolean) = if (b) "Bật" else "Tắt"
        body.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(8)))
        circles(body, listOf(
            MenuTile("VPN", "VPN", proxyOn, false, bt(proxyOn)) { showProxy() },
            MenuTile("⊘", "Chặn QC", ads, true, bt(ads)) { toggle("adblock", true); cur?.web?.reload() },
            MenuTile("◈", "Tiết kiệm", saver, true, bt(saver)) {
                val v = toggle("noimg", false)
                tabs.forEach { it.web.settings.blockNetworkImage = v }
                cur?.web?.reload()
            },
            MenuTile("⊗", "Theo dõi", track, true, bt(track)) { toggle("trackblock", true); cur?.web?.reload() },
            MenuTile("◐", "Chế độ tối", d, false, if (d) "Tối" else "Sáng") { setNight(if (d) 1 else 2) },
            MenuTile("⇄", "Tự chuyển", autoTr, true, bt(autoTr)) {
                val v = toggle("autotr", false)
                toast(if (v) "Đã bật tự động chuyển trang" else "Đã tắt tự động chuyển trang")
            }
        ), 4)

        // ---- 1b) dịch giọng video: cùng các tùy chọn với Hỗ trợ game (chung một bộ cài đặt)
        label(body, "Dịch giọng video")
        val vtFilter = GameAssist.sp(this).getBoolean("vt_filter", true)
        val vtGender = GameAssist.sp(this).getBoolean("vt_gender", true)
        circles(body, listOf(
            MenuTile("♬", "Dịch giọng", VoiceTranslateService.running, false, bt(VoiceTranslateService.running)) { toggleVoiceTr() },
            MenuTile("♪", "Đọc dịch giọng", vtSpeak, true, bt(vtSpeak)) {
                val sp = GameAssist.sp(this)
                val v = !sp.getBoolean("vt_speak", false)
                sp.edit().putBoolean("vt_speak", v).apply()
                toast(if (v) "Sẽ đọc to bản dịch (nên đeo tai nghe)" else "Đã tắt đọc to")
            },
            MenuTile("♫", "Lọc nhạc/ồn", vtFilter, true, bt(vtFilter)) {
                val sp = GameAssist.sp(this)
                sp.edit().putBoolean("vt_filter", !sp.getBoolean("vt_filter", true)).apply()
            },
            MenuTile("⚥", "Nam/nữ", vtGender, true, bt(vtGender)) {
                val sp = GameAssist.sp(this)
                sp.edit().putBoolean("vt_gender", !sp.getBoolean("vt_gender", true)).apply()
            }
        ), 4)
        listRow(body, "♪", "Giọng đọc và tốc độ", "Tốc độ, giọng chung, giọng nam / nữ, nghe thử") { showVoiceSettings() }

        // ---- 2) lối tắt rộng 2 cột
        body.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(8)))
        wide(body, listOf(
            MenuTile("☆", "Dấu trang", false) { showList(bookmarks, "Dấu trang (giữ để xóa)") },
            MenuTile("↓", "Tải xuống", false) { openDownloads() },
            MenuTile("▣", "Quản lý tệp", false) { startActivity(Intent(this, FileManagerActivity::class.java)) },
            MenuTile("↺", "Lịch sử", false) { showList(history, "Lịch sử") },
            MenuTile("☰", "Danh sách đọc", false) { showList(readingList, "Danh sách đọc (giữ để xóa)") },
            MenuTile("◆", "SISO Store", false) { newTab(STORE_URL, false) },
            MenuTile("⇩", "Trang ngoại tuyến", false) { showOffline() },
            MenuTile("✐", "Xem/sửa HTML trang", false) { openCode(true) },
            MenuTile("$", "Terminal", false) { startActivity(Intent(this, TerminalActivity::class.java)) },
            MenuTile("‹›", "Trình code", false) { openCode(false) },
            MenuTile("◈", "Siso Studio", false) { startActivity(Intent(this, StudioActivity::class.java)) }
        ))

        // ---- 3) hàng danh sách có mô tả
        body.addView(View(this), LinearLayout.LayoutParams(MATCH, dp(10)))
        listRow(body, "✎", "Hình thức", "Chủ đề, hình nền, cỡ chữ") { showAppearance() }
        listRow(body, "⟳", "Đồng bộ và sao lưu", if (CloudSync.configured(prefs)) "Đám mây WebDAV đang bật · sao lưu tệp" else "Đồng bộ đám mây (WebDAV), sao lưu ra tệp") { showBackup() }
        listRow(body, "⚿", "Mật khẩu", "Mở trình quản lý mật khẩu của Google") { newTab("https://passwords.google.com", false) }
        listRow(body, "▤", "Thẻ", "Phương thức thanh toán đã lưu (Google Pay)") { newTab("https://pay.google.com/gp/w/home/paymentmethods", false) }
        listRow(body, "⌖", "Địa chỉ", "Thông tin cá nhân và địa chỉ (Tài khoản Google)") { newTab("https://myaccount.google.com/personal-info", false) }
        listRow(body, "◇", "Giao diện SISO OS mặc định", OsDefault.label(OsDefault.get(this))) { OsDefault.pickDefault(this) }

        // ---- 4) công cụ (nút tròn 4 cột)
        val marked = bookmarks.has(t.url)
        label(body, "Công cụ")
        circles(body, listOf(
            MenuTile("＋", "Tab mới", false) { newTab(HOME, false) },
            MenuTile("◐", "Tab ẩn danh", false) { newTab(HOME, true) },
            MenuTile(if (marked) "★" else "☆", if (marked) "Bỏ dấu trang" else "Thêm dấu trang", marked) { toggleBookmark(t) },
            MenuTile("↗︎", "Chia sẻ", false) {
                val i = Intent(Intent.ACTION_SEND)
                i.type = "text/plain"
                i.putExtra(Intent.EXTRA_TEXT, t.url)
                startActivity(Intent.createChooser(i, null))
            },
            MenuTile("✦", "Hỏi AI", true) { askAi(null) },
            MenuTile("◎", "Ống kính AI", false) { openLens() },
            MenuTile("≡", "Tóm tắt", false) { askAi("Tóm tắt trang này thành các ý chính ngắn gọn.") },
            MenuTile("文", "Dịch trang", false) { translatePage() },
            MenuTile("Aa", "Tìm chữ", false) { findInPage() }
        ), 4)

        label(body, "Cho trang này")
        circles(body, listOf(
            MenuTile("¶", "Chế độ đọc", false) { t.web.evaluateJavascript(READER_JS, null) },
            MenuTile("♪", "Đọc to", false) { toggleSpeak(t) },
            MenuTile("⊕", "Lưu đọc sau", false) {
                if (!t.url.startsWith("http") || t.url.startsWith(HOME)) toast("Không thêm được trang này")
                else { readingList.add(Store.Item(t.title.ifBlank { t.url }, t.url)); toast("Đã thêm vào danh sách đọc") }
            },
            MenuTile("PDF", "Lưu PDF", false) { savePdf(t) },
            MenuTile("⇩", "Lưu offline", false) { savePageOffline(t) },
            MenuTile("↓", "Tải video", false) { showMedia() },
            MenuTile("▷", "Video nổi", false) { floatVideo() },
            MenuTile("⊠", "Ẩn QC tay", false) { startAdPicker() },
            MenuTile("↩︎", "Mở lại tab", false) { reopenTab() },
            MenuTile("▭", "Bản PC", t.desktop) { toggleDesktop(t) },
            MenuTile("▣", "Game", gameMode) { toggleGameMode() },
            MenuTile("⚡", "Tự mở menu game", GameAssist.sp(this).getBoolean("auto_menu", false), true) { toggleAutoGameMenu() },
            MenuTile("▦", "Phím ảo", padOn, true) { togglePad() }
        ), 4)

        val httpsOn = prefs.getBoolean("httpsonly", false)
        label(body, "Tiện ích")
        circles(body, listOf(
            MenuTile("i", "Thông tin trang", false) {
                WebExtras.pageInfo(this, t.web, t.url, t.title, blockedCount, t.desktop, ::toast, ::copy)
            },
            MenuTile("◫", "Chụp màn hình", false) { toast(WebExtras.screenshot(this, t.web)) },
            MenuTile("⧉", "Nhân đôi tab", false) { newTab(t.url, t.incognito) },
            MenuTile("✕", "Đóng tab khác", false) { closeOtherTabs(t) },
            MenuTile("JS", "Userscript", false) { WebExtras.scriptsDialog(this, prefs, try { Uri.parse(t.url).host } catch (e: Exception) { null }, ::toast) },
            MenuTile("SSL", "Chỉ HTTPS", httpsOn, true, bt(httpsOn)) { toggle("httpsonly", false) },
            MenuTile("⚑", "Quyền trang web", false) { WebExtras.permissionsDialog(this, prefs, ::toast) }
        ), 4)

        label(body, "Ứng dụng SISO")
        circles(body, listOf(
            MenuTile("◇", "SISO OS", false) { OsDefault.open(this, false) },
            MenuTile("◎", "Auto Click", false) { startActivity(Intent(this, ClickerActivity::class.java)) },
            MenuTile("◉", "Hỗ trợ game", GameService.need(this)) { startActivity(Intent(this, GameActivity::class.java)) }
        ), 4)

        // ---- chân menu
        val note = TextView(this)
        note.text = "Đã chặn $blockedCount quảng cáo / theo dõi"
        note.textSize = 12f
        note.gravity = Gravity.CENTER
        note.setTextColor(sub)
        val nlp = LinearLayout.LayoutParams(MATCH, WRAP)
        nlp.topMargin = dp(6)
        box.addView(note, nlp)
        val foot = LinearLayout(this)
        foot.orientation = LinearLayout.HORIZONTAL
        fun fb(label: String, strong: Boolean, click: () -> Unit) {
            val tv = TextView(this)
            tv.text = label
            tv.textSize = 15f
            tv.gravity = Gravity.CENTER
            tv.setTextColor(if (strong) accent else fg)
            if (strong) tv.typeface = android.graphics.Typeface.DEFAULT_BOLD
            tv.setOnClickListener { dlg.dismiss(); click() }
            foot.addView(tv, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        fb("Cài đặt", true) { showSettings() }
        fb("Thoát", false) { finishAndRemoveTask() }
        box.addView(foot, LinearLayout.LayoutParams(MATCH, WRAP))
        val dm = resources.displayMetrics
        val panelW = (dm.widthPixels * prefs.getInt("menuw", 74).coerceIn(30, 100) / 100f).toInt()
            .coerceIn(dp(220), dm.widthPixels)
        val panelH = (dm.heightPixels * prefs.getInt("menuh", 92).coerceIn(50, 100) / 100f).toInt()
        val frame = FrameLayout(this)
        frame.addView(box, FrameLayout.LayoutParams(MATCH, MATCH))
        // Tay nắm ở mép trái: kéo sang trái để rộng ra, sang phải để hẹp lại; kích thước được nhớ cho lần sau.
        val grip = FrameLayout(this)
        val gbar = View(this)
        gbar.background = rounded(sub, 3)
        grip.addView(gbar, FrameLayout.LayoutParams(dp(4), dp(44), Gravity.CENTER))
        frame.addView(grip, FrameLayout.LayoutParams(dp(20), dp(140), Gravity.START or Gravity.CENTER_VERTICAL))
        var curW = panelW
        var startX = 0f
        var startW = 0
        grip.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.rawX; startW = curW
                    v.parent.requestDisallowInterceptTouchEvent(true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    curW = (startW + (startX - ev.rawX)).toInt().coerceIn(dp(220), dm.widthPixels)
                    dlg.window?.setLayout(curW, panelH)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    prefs.edit().putInt("menuw", (curW * 100f / dm.widthPixels).toInt().coerceIn(30, 100)).apply()
                    true
                }
                else -> false
            }
        }
        dlg.setContentView(frame)
        dlg.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.END or Gravity.BOTTOM)
            setLayout(panelW, panelH)
        }
        dlg.panel = frame
        if (animate) {
            frame.translationX = panelW.toFloat()
            dlg.setOnShowListener { frame.animate().translationX(0f).setDuration(180).start() }
        }
        dlg.show()
    }

    /** Có cookie phiên của Google trong WebView nghĩa là người dùng đã tự đăng nhập. */
    private fun googleSignedIn(): Boolean {
        val c = try { CookieManager.getInstance().getCookie("https://accounts.google.com") } catch (e: Exception) { null } ?: return false
        return Regex("(^|;\\s*)(SAPISID|__Secure-1PSID)=").containsMatchIn(c)
    }

    private fun googleAccount() {
        if (!googleSignedIn()) {
            newTab("https://accounts.google.com/ServiceLogin?hl=vi&continue=https%3A%2F%2Fmyaccount.google.com%2F", false)
            toast("Hãy đăng nhập tài khoản Google của bạn")
            return
        }
        AlertDialog.Builder(this).setTitle("Tài khoản Google")
            .setMessage("Bạn đang đăng nhập Google trong Siso Browser. Gmail, YouTube, Drive… dùng chung phiên này.")
            .setPositiveButton("Mở tài khoản") { _, _ -> newTab("https://myaccount.google.com/", false) }
            .setNegativeButton("Đăng xuất") { _, _ -> newTab("https://accounts.google.com/Logout?hl=vi", false) }
            .setNeutralButton("Đóng", null).show()
    }

    private fun renameProfile() {
        val et = EditText(this)
        et.setSingleLine(true)
        et.setText(prefs.getString("profile", PROFILE_DEFAULT))
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        AlertDialog.Builder(this).setTitle("Tên hồ sơ").setView(box)
            .setPositiveButton("Lưu") { _, _ ->
                val n = et.text.toString().trim()
                if (n.isNotEmpty()) prefs.edit().putString("profile", n).apply()
                showMenu()
            }
            .setNegativeButton("Hủy", null).show()
    }

    private fun showAppearance() { showSettings(0, 1) }

    private fun openDownloads() {
        val list = dl.items
        val labels = list.map { it.name + "\n" + it.state }.toTypedArray()
        val b = AlertDialog.Builder(this).setTitle("Tải xuống (${list.size})")
        if (list.isEmpty()) b.setMessage("Chưa có tệp nào được tải trong lần mở app này.\nTệp được lưu ở Tải xuống/SisoBrowser.")
        else b.setItems(labels) { _, i ->
            val it = list[i]
            val u = it.uri
            if (u == null) { toast(if (it.state == "Hoàn tất") "Mở thư mục Tải xuống để xem tệp" else it.state); return@setItems }
            try { startActivity(dl.openIntent(u, it.mime)) } catch (e: Exception) { toast("Không có ứng dụng mở được tệp này") }
        }
        b.setNeutralButton("Mở thư mục Tải xuống") { _, _ ->
            try { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e: Exception) { toast("Không mở được mục Tải xuống") }
        }
        b.setPositiveButton("Quản lý tệp") { _, _ ->
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SisoBrowser")
            startActivity(Intent(this, FileManagerActivity::class.java).putExtra(FileManagerActivity.EXTRA_PATH, (if (dir.isDirectory) dir else dir.parentFile)?.path))
        }
        b.setNegativeButton("Đóng", null).show()
    }

    // ---------------------------------------------------------------- trang ngoại tuyến

    private fun savePageOffline(t: Tab) {
        if (!t.url.startsWith("http")) { toast("Hãy mở một trang web trước"); return }
        val dir = File(filesDir, "offline")
        dir.mkdirs()
        val f = File(dir, "p${System.currentTimeMillis()}.mht")
        try {
            t.web.saveWebArchive(f.absolutePath, false) { path ->
                if (path == null) toast("Không lưu được trang")
                else {
                    offline.add(Store.Item(t.title.ifBlank { t.url }, "file://$path"))
                    toast("Đã lưu trang để xem ngoại tuyến")
                }
            }
        } catch (e: Exception) { toast("Không lưu được trang") }
    }

    private fun openOffline(url: String) {
        val t = cur ?: return
        t.web.settings.allowFileAccess = true
        t.web.loadUrl(url)
    }

    private fun showOffline() {
        val l = offline.list()
        val b = AlertDialog.Builder(this).setTitle("Trang ngoại tuyến (giữ để xóa)")
            .setPositiveButton("Lưu trang này") { _, _ -> cur?.let { savePageOffline(it) } }
            .setNegativeButton("Đóng", null)
        if (l.isEmpty()) b.setMessage("Chưa có trang nào. Mở một trang web rồi bấm \"Lưu trang này\" để xem lại khi không có mạng.")
        else b.setItems(l.map { it.title.take(60) }.toTypedArray()) { _, i -> openOffline(l[i].url) }
        val d = b.show()
        if (l.isNotEmpty()) d.listView.setOnItemLongClickListener { _, _, pos, _ ->
            try { File(Uri.parse(l[pos].url).path ?: "").delete() } catch (e: Exception) { }
            offline.remove(l[pos].url)
            d.dismiss()
            toast("Đã xóa trang ngoại tuyến")
            true
        }
    }

    // ---------------------------------------------------------------- sao lưu / khôi phục

    private fun showBackup() {
        val last = prefs.getLong("sync_last", 0)
        val st = if (!CloudSync.configured(prefs)) "Chưa bật"
            else if (last == 0L) "Đã cấu hình, chưa đồng bộ"
            else "Lần cuối: " + android.text.format.DateFormat.format("dd/MM HH:mm", last)
        AlertDialog.Builder(this).setTitle("Đồng bộ và sao lưu")
            .setItems(arrayOf("Đồng bộ đám mây (WebDAV) — $st", "Đồng bộ ngay", "Sao lưu ra tệp", "Khôi phục từ tệp")) { _, i ->
                when (i) {
                    0 -> cloudConfig()
                    1 -> cloudSync(true)
                    2 -> exportBackup()
                    else -> pickBackup.launch("*/*")
                }
            }
            .setNegativeButton("Đóng", null).show()
    }

    private fun cloudConfig() {
        CloudSync.configDialog(this, prefs, { cloudSync(true) }, ::toast)
    }

    private fun buildSyncJson(): JSONObject {
        val o = JSONObject()
        o.put("bookmarks", storeJson(bookmarks))
        o.put("history", storeJson(history))
        o.put("reading", storeJson(readingList))
        o.put("dials", prefs.getString("dials", DEFAULT_DIALS))
        return o
    }

    private fun applySyncJson(o: JSONObject) {
        fun items(a: JSONArray?): List<Store.Item> {
            val out = mutableListOf<Store.Item>()
            if (a != null) for (i in 0 until a.length()) {
                val x = a.optJSONObject(i) ?: continue
                out.add(Store.Item(x.optString("t"), x.optString("u")))
            }
            return out
        }
        bookmarks.set(items(o.optJSONArray("bookmarks")))
        history.set(items(o.optJSONArray("history")))
        readingList.set(items(o.optJSONArray("reading")))
        val d = o.optString("dials", "")
        if (d.isNotBlank()) prefs.edit().putString("dials", d).apply()
        tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
    }

    private fun cloudSync(manual: Boolean) {
        if (!CloudSync.configured(prefs)) { if (manual) cloudConfig(); return }
        if (manual) toast("Đang đồng bộ…")
        CloudSync.sync(prefs, buildSyncJson(), downloadProxy()) { ok, msg, merged ->
            if (isFinishing || isDestroyed) return@sync
            if (ok && merged != null) {
                applySyncJson(merged)
                prefs.edit().putLong("sync_last", System.currentTimeMillis()).apply()
            }
            if (manual || !ok) toast(msg)
        }
    }

    private fun autoSync(minGapMs: Long) {
        if (!prefs.getBoolean("sync_auto", true) || !CloudSync.configured(prefs)) return
        if (System.currentTimeMillis() - prefs.getLong("sync_last", 0) < minGapMs) return
        cloudSync(false)
    }

    private fun storeJson(s: Store): JSONArray {
        val a = JSONArray()
        s.list().forEach { a.put(JSONObject().put("t", it.title).put("u", it.url)) }
        return a
    }

    private fun exportBackup() {
        try {
            val o = JSONObject()
            o.put("bookmarks", storeJson(bookmarks))
            o.put("history", storeJson(history))
            o.put("dials", prefs.getString("dials", DEFAULT_DIALS))
            o.put("profile", prefs.getString("profile", PROFILE_DEFAULT))
            val bytes = o.toString(2).toByteArray()
            val name = "siso-backup.json"
            if (Build.VERSION.SDK_INT >= 29) {
                val cv = ContentValues()
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                cv.put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/SisoBrowser")
                val u = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)
                if (u == null) { toast("Không tạo được tệp sao lưu"); return }
                contentResolver.openOutputStream(u)?.use { it.write(bytes) }
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "SisoBrowser")
                dir.mkdirs()
                File(dir, name).writeBytes(bytes)
            }
            toast("Đã lưu vào Tải xuống/SisoBrowser/$name")
        } catch (e: Exception) { toast("Lỗi sao lưu: ${e.message}") }
    }

    private fun importBackup(uri: Uri) {
        try {
            val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
            val o = JSONObject(text)
            fun items(a: JSONArray?): List<Store.Item> {
                val out = mutableListOf<Store.Item>()
                if (a != null) for (i in 0 until a.length()) {
                    val x = a.getJSONObject(i)
                    out.add(Store.Item(x.optString("t"), x.optString("u")))
                }
                return out
            }
            bookmarks.set(items(o.optJSONArray("bookmarks")))
            history.set(items(o.optJSONArray("history")))
            if (o.has("dials")) prefs.edit().putString("dials", o.getString("dials")).apply()
            if (o.has("profile")) prefs.edit().putString("profile", o.getString("profile")).apply()
            tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
            toast("Đã khôi phục dữ liệu")
        } catch (e: Exception) { toast("Tệp sao lưu không hợp lệ") }
    }

    // ---------------------------------------------------------------- bố trí thanh tab / thanh địa chỉ

    private fun accentColor(): Int {
        val i = prefs.getInt("accent", 1).coerceIn(0, ACCENTS.size - 1)
        return if (i == 0) (if (isDark()) 0xFF8FA3C7.toInt() else 0xFF2A3350.toInt()) else ACCENTS[i]
    }

    private fun applyNightFilter() {
        nightOverlay.visibility = if (prefs.getBoolean("nightfilter", false)) View.VISIBLE else View.GONE
    }

    private fun setBarsHidden(h: Boolean) {
        lastBarToggle = System.currentTimeMillis()
        val v = if (h && prefs.getBoolean("hidebars", false)) View.GONE else View.VISIBLE
        topDock.visibility = v
        bottomDock.visibility = v
    }

    /** Đặt thanh tab và thanh địa chỉ vào đúng cạnh theo cài đặt. */
    private fun layoutBars() {
        (tabBar.parent as? ViewGroup)?.removeView(tabBar)
        (topBar.parent as? ViewGroup)?.removeView(topBar)
        (tabRow.parent as? ViewGroup)?.removeView(tabRow)
        (plusBtn.parent as? ViewGroup)?.removeView(plusBtn)
        tabBar.removeAllViews()
        listOf(topDock, bottomDock, leftDock, rightDock).forEach { it.removeAllViews() }
        val pos = prefs.getInt("tabpos", 0)
        val vertical = pos >= 2
        tabBar.orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        tabBar.gravity = if (vertical) Gravity.TOP else Gravity.CENTER_VERTICAL
        tabRow.orientation = tabBar.orientation
        if (vertical) {
            val sv = ScrollView(this)
            sv.isVerticalScrollBarEnabled = false
            sv.addView(tabRow)
            tabBar.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
            tabBar.addView(plusBtn, LinearLayout.LayoutParams(MATCH, th(38)))
            tabBar.setPadding(dp(4), dp(4), dp(4), dp(4))
        } else {
            val sc = HorizontalScrollView(this)
            sc.isHorizontalScrollBarEnabled = false
            sc.addView(tabRow)
            tabBar.addView(sc, LinearLayout.LayoutParams(0, th(38), 1f))
            tabBar.addView(plusBtn, LinearLayout.LayoutParams(th(38), th(38)))
            tabBar.setPadding(dp(4), dp(4), dp(4), 0)
        }
        tabBar.visibility = if (prefs.getBoolean("showtabs", true) && !gameMode) View.VISIBLE else View.GONE
        val tabLp = if (vertical) LinearLayout.LayoutParams(th(116), MATCH) else LinearLayout.LayoutParams(MATCH, WRAP)
        when (pos) {
            0 -> topDock.addView(tabBar, tabLp)
            1 -> bottomDock.addView(tabBar, tabLp)
            2 -> leftDock.addView(tabBar, tabLp)
            else -> rightDock.addView(tabBar, tabLp)
        }
        val addr = LinearLayout.LayoutParams(MATCH, WRAP)
        if (prefs.getInt("addrpos", 0) == 1) bottomDock.addView(topBar, addr) else topDock.addView(topBar, addr)
    }

    /**
     * Thanh tab tự xử lý cử chỉ kéo ở tầng cha (onInterceptTouchEvent), nên chạy trước
     * HorizontalScrollView/ScrollView bên trong. Nhờ vậy vùng cuộn không giành được cử chỉ
     * và không còn gửi CANCEL làm đứt thao tác kéo giữa chừng.
     * - Giữ lâu: bắt đầu kéo.
     * - Vuốt vuông góc với thanh tab: bắt đầu kéo.
     * - Vuốt dọc theo thanh tab: cuộn các tab như bình thường.
     */
    private inner class TabBarLayout(ctx: android.content.Context) : LinearLayout(ctx) {
        private var sx = 0f
        private var sy = 0f
        private val slop = dp(14)
        private val moveSlop = ViewConfiguration.get(ctx).scaledTouchSlop
        private val longPress = Runnable { if (!dragging) startTabDrag() }

        private fun track(ev: MotionEvent) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sx = ev.rawX; sy = ev.rawY
                    removeCallbacks(longPress)
                    postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> if (!dragging) {
                    val vertical = prefs.getInt("tabpos", 0) >= 2
                    val dx = Math.abs(ev.rawX - sx)
                    val dy = Math.abs(ev.rawY - sy)
                    val across = if (vertical) dx else dy
                    val along = if (vertical) dy else dx
                    if (across > slop && across > along) startTabDrag()
                    else if (along > moveSlop || across > moveSlop) removeCallbacks(longPress)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
            }
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            track(ev)
            return dragging
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            track(ev)
            if (dragging) {
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> updateDrag(ev.rawX, ev.rawY)
                    MotionEvent.ACTION_UP -> finishDrag(true)
                    MotionEvent.ACTION_CANCEL -> finishDrag(false)
                }
            }
            return true
        }

        // Con (ScrollView) không được phép chặn cha, nếu không thanh tab sẽ không còn thấy cử chỉ kéo.
        override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) { }
    }

    private fun startTabDrag() {
        if (dragging) return
        dragging = true
        tabBar.parent?.requestDisallowInterceptTouchEvent(true)
        tabBar.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        tabBar.alpha = 0.55f
        dragTarget = prefs.getInt("tabpos", 0)
        val f = FrameLayout(this)
        val th = dp(48)
        fun zone(g: Int, w: Int, h: Int): View {
            val z = View(this)
            f.addView(z, FrameLayout.LayoutParams(w, h, g))
            return z
        }
        dragZones[0] = zone(Gravity.TOP, MATCH, th)
        dragZones[1] = zone(Gravity.BOTTOM, MATCH, th)
        dragZones[2] = zone(Gravity.START, th, MATCH)
        dragZones[3] = zone(Gravity.END, th, MATCH)
        val hint = TextView(this)
        hint.text = "Kéo thanh tab tới cạnh màn hình rồi thả tay"
        hint.textSize = 14f
        hint.setTextColor(Color.WHITE)
        hint.setPadding(dp(16), dp(10), dp(16), dp(10))
        val hb = GradientDrawable()
        hb.cornerRadius = dp(18).toFloat()
        hb.setColor(0xCC000000.toInt())
        hint.background = hb
        f.addView(hint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        (root.parent as ViewGroup).addView(f, ViewGroup.LayoutParams(MATCH, MATCH))
        dragOverlay = f
        paintZones()
    }

    private fun paintZones() {
        val base = accentColor() and 0x00FFFFFF
        for (i in 0..3) dragZones[i]?.setBackgroundColor(base or (if (i == dragTarget) 0xB0000000.toInt() else 0x44000000))
    }

    private fun updateDrag(rawX: Float, rawY: Float) {
        val loc = IntArray(2)
        root.getLocationOnScreen(loc)
        val x = rawX - loc[0]
        val y = rawY - loc[1]
        val dist = floatArrayOf(y, root.height - y, x, root.width - x)
        var best = 0
        for (i in 1..3) if (dist[i] < dist[best]) best = i
        if (best != dragTarget) { dragTarget = best; paintZones() }
    }

    private fun finishDrag(commit: Boolean) {
        dragging = false
        tabBar.alpha = 1f
        dragOverlay?.let { (root.parent as ViewGroup).removeView(it) }
        dragOverlay = null
        if (commit && dragTarget != prefs.getInt("tabpos", 0)) {
            prefs.edit().putInt("tabpos", dragTarget).apply()
            root.post { layoutBars(); refreshTabStrip(); refreshSettings() }
            toast("Đã chuyển thanh tab: " + TAB_POS[dragTarget])
        }
    }

    private fun pickTabPos() {
        AlertDialog.Builder(this).setTitle("Vị trí thanh tab")
            .setSingleChoiceItems(TAB_POS, prefs.getInt("tabpos", 0)) { dl, i ->
                prefs.edit().putInt("tabpos", i).apply()
                layoutBars(); refreshTabStrip(); refreshSettings()
                dl.dismiss()
            }.show()
    }

    private fun pickTabThick() {
        val min = 60
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(16), dp(24), dp(8))
        val label = TextView(this)
        label.textSize = 16f
        label.gravity = Gravity.CENTER
        val bar = SeekBar(this)
        bar.max = 180 - min
        val cur0 = prefs.getInt("tabthick", 100).coerceIn(min, 180)
        bar.progress = cur0 - min
        label.text = "$cur0%"
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, p: Int, fromUser: Boolean) {
                val v = p + min
                label.text = "$v%"
                if (fromUser) {
                    prefs.edit().putInt("tabthick", v).apply()
                    layoutBars(); refreshTabStrip()
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        })
        box.addView(label, LinearLayout.LayoutParams(MATCH, WRAP))
        box.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP))
        AlertDialog.Builder(this).setTitle("Độ dày thanh tab")
            .setView(box)
            .setPositiveButton("Xong", null)
            .setNeutralButton("Mặc định") { _, _ ->
                prefs.edit().putInt("tabthick", 100).apply()
                layoutBars(); refreshTabStrip()
            }
            .setOnDismissListener { refreshSettings() }
            .show()
    }

    private fun pickMenuSize() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(24), dp(16), dp(24), dp(8))
        fun bar(title: String, key: String, min: Int, def: Int) {
            val label = TextView(this)
            label.textSize = 15f
            val sb = SeekBar(this)
            sb.max = 100 - min
            val v0 = prefs.getInt(key, def).coerceIn(min, 100)
            sb.progress = v0 - min
            label.text = "$title: $v0%"
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: SeekBar, p: Int, fromUser: Boolean) {
                    label.text = "$title: ${p + min}%"
                    if (fromUser) prefs.edit().putInt(key, p + min).apply()
                }
                override fun onStartTrackingTouch(b: SeekBar) {}
                override fun onStopTrackingTouch(b: SeekBar) {}
            })
            val lp = LinearLayout.LayoutParams(MATCH, WRAP)
            lp.topMargin = dp(10)
            box.addView(label, lp)
            box.addView(sb, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        bar("Chiều rộng", "menuw", 50, 74)
        bar("Chiều cao", "menuh", 60, 92)
        AlertDialog.Builder(this).setTitle("Kích thước menu")
            .setView(box)
            .setPositiveButton("Xong", null)
            .setNeutralButton("Mặc định") { _, _ -> prefs.edit().remove("menuw").remove("menuh").apply() }
            .setOnDismissListener { refreshSettings() }
            .show()
    }

    private fun pickAddrPos() {
        AlertDialog.Builder(this).setTitle("Thanh địa chỉ")
            .setSingleChoiceItems(arrayOf("Trên cùng", "Dưới cùng"), prefs.getInt("addrpos", 0)) { dl, i ->
                prefs.edit().putInt("addrpos", i).apply()
                layoutBars(); refreshSettings()
                dl.dismiss()
            }.show()
    }

    private fun dismissSettings() {
        settingsView?.let { (root.parent as ViewGroup).removeView(it) }
        settingsView = null
    }

    private fun refreshSettings() {
        val v = settingsView ?: return
        showSettings(v.findViewWithTag<ScrollView>("sv")?.scrollY ?: 0, settingsPage)
    }

    private fun confirmClear() {
        AlertDialog.Builder(this).setTitle("Xóa dữ liệu duyệt web?")
            .setMessage("Cookie, bộ nhớ đệm và lịch sử sẽ bị xóa.")
            .setPositiveButton("Xóa") { _, _ -> clearData() }
            .setNegativeButton("Hủy", null).show()
    }

    private fun showSettings(scrollY: Int = 0, page: Int = 0) {
        settingsPage = page
        dismissSwitcher()
        dismissSettings()
        val d = isDark()
        val bg = if (d) 0xFF0E1220.toInt() else 0xFFF2F4F8.toInt()
        val card = if (d) 0xFF1B2236.toInt() else 0xFFFFFFFF.toInt()
        val fg = if (d) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
        val sub = (fg and 0x00FFFFFF) or 0x99000000.toInt()
        val line = (fg and 0x00FFFFFF) or 0x1F000000
        val accent = accentColor()
        val f = FrameLayout(this)
        f.isClickable = true
        f.setBackgroundColor(bg)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        val back = TextView(this)
        back.text = "←"
        back.textSize = 22f
        back.gravity = Gravity.CENTER
        back.setTextColor(fg)
        back.setOnClickListener { dismissSettings() }
        head.addView(back, LinearLayout.LayoutParams(dp(56), dp(56)))
        val ttl = TextView(this)
        ttl.text = if (page == 1) "Hình thức" else "Cài đặt"
        ttl.textSize = 20f
        ttl.setTextColor(fg)
        ttl.typeface = android.graphics.Typeface.DEFAULT_BOLD
        head.addView(ttl)
        col.addView(head, LinearLayout.LayoutParams(MATCH, WRAP))
        val body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        body.setPadding(dp(16), 0, dp(16), dp(24))
        val sv = ScrollView(this)
        sv.tag = "sv"
        sv.addView(body)
        col.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))

        var cardView: LinearLayout? = null
        fun section(title: String) {
            val h = TextView(this)
            h.text = title
            h.textSize = 13f
            h.setTextColor(accent)
            h.typeface = android.graphics.Typeface.DEFAULT_BOLD
            h.setPadding(dp(8), dp(20), 0, dp(8))
            body.addView(h)
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            val cb = GradientDrawable()
            cb.cornerRadius = dp(18).toFloat()
            cb.setColor(card)
            c.background = cb
            c.clipToOutline = true
            body.addView(c, LinearLayout.LayoutParams(MATCH, WRAP))
            cardView = c
        }
        fun row(title: String, subtitle: String?, right: View?, click: () -> Unit) {
            val c = cardView ?: return
            if (c.childCount > 0) {
                val dv = View(this)
                dv.setBackgroundColor(line)
                val dl = LinearLayout.LayoutParams(MATCH, 1)
                dl.leftMargin = dp(16)
                c.addView(dv, dl)
            }
            val r = LinearLayout(this)
            r.orientation = LinearLayout.HORIZONTAL
            r.gravity = Gravity.CENTER_VERTICAL
            r.setPadding(dp(16), dp(14), dp(16), dp(14))
            val txt = LinearLayout(this)
            txt.orientation = LinearLayout.VERTICAL
            val a = TextView(this)
            a.text = title
            a.textSize = 16f
            a.setTextColor(fg)
            txt.addView(a)
            if (subtitle != null) {
                val b = TextView(this)
                b.text = subtitle
                b.textSize = 13f
                b.setTextColor(sub)
                txt.addView(b)
            }
            r.addView(txt, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (right != null) r.addView(right)
            val o = TypedValue()
            theme.resolveAttribute(android.R.attr.selectableItemBackground, o, true)
            r.setBackgroundResource(o.resourceId)
            r.setOnClickListener { click() }
            c.addView(r, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        fun value(text: String): TextView {
            val v = TextView(this)
            v.text = "$text  ›"
            v.textSize = 14f
            v.setTextColor(sub)
            return v
        }
        fun switchRow(title: String, subtitle: String?, key: String, def: Boolean, onChange: (Boolean) -> Unit) {
            val sw = Switch(this)
            sw.isChecked = prefs.getBoolean(key, def)
            sw.setOnCheckedChangeListener { _, v -> prefs.edit().putBoolean(key, v).apply(); onChange(v) }
            row(title, subtitle, sw) { sw.toggle() }
        }

        val night = when (prefs.getInt("night", 1)) { 1 -> "Sáng"; 2 -> "Tối"; else -> "Theo hệ thống" }
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "1.0" } catch (e: Exception) { "1.0" }

        if (page == 1) {
            section("Chủ đề")
            val curNight = prefs.getInt("night", 1)
            val trow = LinearLayout(this)
            trow.orientation = LinearLayout.HORIZONTAL
            trow.setPadding(dp(10), dp(12), dp(10), dp(6))
            listOf("Theo hệ thống" to 0, "Sáng" to 1, "Tối" to 2).forEach { (nm, v) ->
                val tv = TextView(this)
                tv.text = (if (curNight == v) "✓ " else "") + nm
                tv.textSize = 13f
                tv.gravity = Gravity.CENTER
                tv.typeface = android.graphics.Typeface.DEFAULT_BOLD
                tv.setTextColor(when (v) { 2 -> Color.WHITE; 1 -> 0xFF1B2030.toInt(); else -> fg })
                val gb = GradientDrawable()
                gb.cornerRadius = dp(14).toFloat()
                gb.setColor(when (v) { 2 -> 0xFF0E1220.toInt(); 1 -> Color.WHITE; else -> bg })
                gb.setStroke(dp(2), if (curNight == v) accent else line)
                tv.background = gb
                tv.setOnClickListener { setNight(v) }
                val lp = LinearLayout.LayoutParams(0, dp(64), 1f)
                lp.setMargins(dp(4), 0, dp(4), 0)
                trow.addView(tv, lp)
            }
            cardView?.addView(trow, LinearLayout.LayoutParams(MATCH, WRAP))
            val hs = HorizontalScrollView(this)
            hs.isHorizontalScrollBarEnabled = false
            val srow = LinearLayout(this)
            srow.setPadding(dp(10), dp(6), dp(10), dp(12))
            val curAcc = prefs.getInt("accent", 1)
            ACCENTS.indices.forEach { i ->
                val dot = View(this)
                val col = if (i == 0) (if (d) 0xFF8FA3C7.toInt() else 0xFF2A3350.toInt()) else ACCENTS[i]
                val gd = GradientDrawable()
                gd.shape = GradientDrawable.OVAL
                gd.setColor(col)
                if (i == curAcc) gd.setStroke(dp(3), fg)
                dot.background = gd
                dot.setOnClickListener { prefs.edit().putInt("accent", i).apply(); applyTheme(); refreshSettings() }
                val lp = LinearLayout.LayoutParams(dp(34), dp(34))
                lp.setMargins(dp(5), 0, dp(5), 0)
                srow.addView(dot, lp)
            }
            hs.addView(srow)
            cardView?.addView(hs, LinearLayout.LayoutParams(MATCH, WRAP))
            row("Hình nền", "Chọn ảnh từ máy làm nền trang chủ", null) { pickBgMenu() }
            switchRow("Dùng ảnh nền cho thanh công cụ", "Hiện ảnh nền sau thanh tab và thanh địa chỉ (cần chọn ảnh ở mục Hình nền)", "uibg", false) {
                if (it && !File(filesDir, "bg.jpg").exists()) toast("Hãy chọn ảnh ở mục Hình nền trước")
                uiBgBmp = null
                applyTheme()
            }
            row("Cỡ chữ", null, value("${prefs.getInt("zoom", 100)}%")) { pickZoom() }
            switchRow("Chế độ ban đêm", "Lọc ánh sáng xanh, màn hình ấm hơn", "nightfilter", false) { applyNightFilter() }
            switchRow("Buộc các trang web tối", "Chỉ áp dụng cho chủ đề tối", "webdark", true) { tabs.forEach { t -> applyWebDark(t) } }
            section("Bố trí")
            switchRow("Hiển thị thanh tab", null, "showtabs", true) { layoutBars() }
            row("Vị trí thanh tab", "Hoặc giữ vào thanh tab rồi kéo tới cạnh bất kỳ", value(TAB_POS[prefs.getInt("tabpos", 0)])) { pickTabPos() }
            row("Độ dày thanh tab", "Kéo thanh trượt để tăng hoặc giảm", value("${prefs.getInt("tabthick", 100)}%")) { pickTabThick() }
            row("Kích thước menu", "Hoặc kéo tay nắm ở mép trái của menu", value("${prefs.getInt("menuw", 74)}% x ${prefs.getInt("menuh", 92)}%")) { pickMenuSize() }
            row("Thanh địa chỉ", null, value(if (prefs.getInt("addrpos", 0) == 1) "Dưới cùng" else "Trên cùng")) { pickAddrPos() }
            switchRow("Ẩn thanh công cụ khi kéo", "Cuộn xuống để ẩn thanh tab và thanh địa chỉ", "hidebars", false) { setBarsHidden(false) }
            section("Nội dung")
            switchRow("Tự động chuyển trang", "Tự dịch trang nước ngoài sang tiếng Việt (mặc định tắt)", "autotr", false) { }
            switchRow("Tin tức ở trang bắt đầu", "Hiện tin từ VnExpress (RSS) dưới các lối tắt. Mở trang bắt đầu sẽ tải tin từ vnexpress.net", "news", true) { tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) } }
        } else {
        section("Chung")
        row("SISO Store", "Mở kho ứng dụng của Siso", null) { dismissSettings(); newTab(STORE_URL, false) }
        row("Công cụ tìm kiếm", null, value(ENGINES[prefs.getInt("engine", 0)].first)) { pickEngine() }
        row("Đồng bộ đám mây", "Dấu trang, lịch sử, danh sách đọc, lối tắt qua WebDAV", value(if (CloudSync.configured(prefs)) "Bật" else "Tắt")) { cloudConfig() }
        switchRow("Gợi ý khi tìm kiếm", "Gửi chữ đang gõ tới công cụ tìm kiếm để lấy gợi ý. Tab ẩn danh không gửi", "suggest", true) { hideSuggest() }
        row("Trợ lý AI (Claude)", if (Ai.hasKey(this@MainActivity)) "Đã có khóa API · bấm để đổi" else "Chưa nhập khóa API", null) { Ai.keyDialog(this@MainActivity) }
        row("Đặt làm trình duyệt mặc định", "Mở liên kết từ ứng dụng khác bằng Siso Browser", null) {
            try { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (e: Exception) { toast("Không mở được cài đặt") }
        }
        section("Giao diện")
        row("Chủ đề", null, value(night)) { pickNight() }
        switchRow("Ép trang web sang nền tối", "Chỉ áp dụng khi chủ đề tối", "webdark", true) { tabs.forEach { t -> applyWebDark(t) } }
        switchRow("Hiện thời gian tải trang", "Báo số giây hiện hình và tải xong sau mỗi trang, để biết chậm ở đâu", "loadtime", false) { }
        row("Cỡ chữ", null, value("${prefs.getInt("zoom", 100)}%")) { pickZoom() }
        row("Hình nền", "Chọn ảnh từ máy làm nền, hoặc về nền mặc định", null) { pickBgMenu() }
        section("Quyền riêng tư và bảo mật")
        switchRow("Chặn quảng cáo", "Chặn theo danh sách tên miền và ẩn banner cookie", "adblock", true) { cur?.web?.reload() }
        switchRow("Chặn theo dõi", "Chặn trình theo dõi và phân tích, xoá tham số theo dõi (utm, fbclid…) khỏi liên kết", "trackblock", true) { cur?.web?.reload() }
        switchRow("Chặn cookie bên thứ ba", "Ngăn trang khác gắn cookie theo dõi bạn. Có thể làm hỏng một số đăng nhập nhúng", "block3p", false) {
            val allow = !prefs.getBoolean("block3p", false)
            tabs.forEach { CookieManager.getInstance().setAcceptThirdPartyCookies(it.web, allow) }
            cur?.web?.reload()
        }
        switchRow("Chỉ dùng HTTPS", "Tự nâng liên kết http:// lên https://. Trang không hỗ trợ sẽ được mở bằng HTTP", "httpsonly", false) { }
        switchRow("Xóa dữ liệu khi thoát", "Xóa cookie, bộ nhớ đệm và lịch sử khi đóng hẳn ứng dụng", "clearonexit", false) { }
        row("Quyền của trang web", "Camera, micro, vị trí đã nhớ", null) { WebExtras.permissionsDialog(this@MainActivity, prefs, ::toast) }
        row("Quảng cáo đã ẩn thủ công", "Chạm để xoá toàn bộ", value("${adRuleCount()}")) {
            AlertDialog.Builder(this).setTitle("Xoá các mục đã ẩn?")
                .setPositiveButton("Xoá") { _, _ -> prefs.edit().remove("adrules").apply(); refreshSettings() }
                .setNegativeButton("Huỷ", null).show()
        }
        row("VPN / Proxy", null, value(if (prefs.getBoolean("proxyOn", false)) "Đang bật" else "Tắt")) { showProxy() }
        row("Xóa dữ liệu duyệt web", "Cookie, bộ nhớ đệm và lịch sử", null) { confirmClear() }
        section("Nội dung")
        switchRow("Tự động chuyển trang", "Tự dịch trang nước ngoài sang tiếng Việt (mặc định tắt)", "autotr", false) { }
            switchRow("Tin tức ở trang bắt đầu", "Hiện tin từ VnExpress (RSS) dưới các lối tắt. Mở trang bắt đầu sẽ tải tin từ vnexpress.net", "news", true) { tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) } }
        switchRow("Tiết kiệm dữ liệu", "Không tải ảnh trên trang", "noimg", false) { v ->
            tabs.forEach { t -> t.web.settings.blockNetworkImage = v }
            cur?.web?.reload()
        }
        section("Nâng cao")
        switchRow("Giữ màn hình luôn sáng", null, "keepon", false) { v -> applyKeepOn(v) }
        row("Userscript", "JavaScript tự chạy theo từng trang web", null) {
            WebExtras.scriptsDialog(this@MainActivity, prefs, try { Uri.parse(cur?.url ?: "").host } catch (e: Exception) { null }, ::toast)
        }
        row("Chế độ game", "Toàn màn hình và khóa xoay", null) { dismissSettings(); toggleGameMode() }
        section("Giới thiệu")
        row("Siso Browser", "Phiên bản $version", null) { }
        row("Kiểm tra cập nhật", "Tự tải và cài bản mới từ GitHub Releases nếu có", null) { Updater.check(this@MainActivity, ::toast, false) }
        }

        f.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))
        (root.parent as ViewGroup).addView(f, ViewGroup.LayoutParams(MATCH, MATCH))
        settingsView = f
        sv.post { sv.scrollTo(0, scrollY) }
    }

    private fun toggleDesktop(t: Tab) {
        t.desktop = !t.desktop
        val s = t.web.settings
        s.userAgentString = if (t.desktop) desktopUa() else mobileUa
        applyUaMeta(t.web, t.desktop)
        s.useWideViewPort = true
        s.loadWithOverviewMode = true
        t.web.reload()
        toast(if (t.desktop) "Đã bật chế độ máy tính" else "Đã về chế độ điện thoại")
    }

    private fun setNight(i: Int) {
        prefs.edit().putInt("night", i).apply()
        AppCompatDelegate.setDefaultNightMode(nightMode(i))
        window.decorView.post { applyTheme(); refreshSettings(); tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) } }
    }

    private fun pickNight() {
        val names = arrayOf("Theo hệ thống", "Sáng", "Tối")
        AlertDialog.Builder(this).setTitle("Giao diện")
            .setSingleChoiceItems(names, prefs.getInt("night", 1)) { d, i ->
                setNight(i)
                d.dismiss()
            }.show()
    }

    private fun pickZoom() {
        val vals = intArrayOf(80, 100, 120, 150, 180)
        val names = vals.map { "$it%" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Cỡ chữ")
            .setSingleChoiceItems(names, vals.indexOf(prefs.getInt("zoom", 100))) { d, i ->
                prefs.edit().putInt("zoom", vals[i]).apply()
                tabs.forEach { it.web.settings.textZoom = vals[i] }
                d.dismiss()
                refreshSettings()
            }.show()
    }

    private fun pickEngine() {
        val names = ENGINES.map { it.first }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Công cụ tìm kiếm")
            .setSingleChoiceItems(names, prefs.getInt("engine", 0)) { d, i ->
                prefs.edit().putInt("engine", i).apply()
                tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
                d.dismiss()
                refreshSettings()
            }.show()
    }

    private fun pickBgMenu() {
        AlertDialog.Builder(this).setTitle("Hình nền")
            .setItems(arrayOf("Chọn ảnh từ máy", "Về nền mặc định")) { _, i ->
                if (i == 0) pickBg.launch("image/*") else {
                    File(filesDir, "bg.jpg").delete()
                    uiBgBmp = null
                    applyTheme()
                    tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
                }
            }.show()
    }

    private fun findInPage() {
        val t = cur ?: return
        val et = EditText(this)
        et.setSingleLine(true)
        et.hint = "Từ cần tìm"
        et.imeOptions = EditorInfo.IME_ACTION_SEARCH
        val box = FrameLayout(this)
        box.setPadding(dp(20), dp(8), dp(20), 0)
        box.addView(et)
        val dlg = AlertDialog.Builder(this).setTitle("Tìm trong trang").setView(box)
            .setPositiveButton("Tiếp ▼", null)
            .setNeutralButton("▲ Trước", null)
            .setNegativeButton("Đóng") { _, _ -> t.web.clearMatches() }
            .create()
        t.web.setFindListener { active, total, _ ->
            dlg.setTitle(if (total == 0) "Không thấy kết quả" else "Tìm trong trang (${active + 1}/$total)")
        }
        dlg.setOnDismissListener { t.web.setFindListener(null); t.web.clearMatches() }
        dlg.show()
        var last = ""
        fun step(forward: Boolean) {
            val q = et.text.toString()
            if (q.isEmpty()) return
            if (q != last) { last = q; t.web.findAllAsync(q) } else t.web.findNext(forward)
        }
        dlg.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener { step(true) }
        dlg.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener { step(false) }
        et.setOnEditorActionListener { _, _, _ -> step(true); true }
        et.requestFocus()
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun toggleBookmark(t: Tab) {
        if (t.url.startsWith(HOME)) { toast("Không thêm được trang chủ"); return }
        if (bookmarks.has(t.url)) { bookmarks.remove(t.url); toast("Đã bỏ dấu trang") }
        else { bookmarks.add(Store.Item(t.title.ifBlank { t.url }, t.url)); toast("Đã thêm dấu trang") }
    }

    private fun showList(store: Store, title: String) {
        val l = store.list()
        if (l.isEmpty()) { toast("Chưa có gì"); return }
        val names = l.map { it.title.take(60) + "\n" + it.url.take(60) }.toTypedArray()
        val b = AlertDialog.Builder(this).setTitle(title)
            .setItems(names) { _, i -> cur?.web?.loadUrl(l[i].url) }
            .setNegativeButton("Đóng", null)
        if (store === history) b.setNeutralButton("Xóa hết") { _, _ -> store.clear(); toast("Đã xóa lịch sử") }
        val d = b.show()
        if (store === bookmarks || store === readingList) d.listView.setOnItemLongClickListener { _, _, pos, _ ->
            store.remove(l[pos].url); d.dismiss(); toast("Đã xóa khỏi danh sách"); true
        }
    }

    // ---------------------------------------------------------------- tiện ích mới

    private fun applyKeepOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Bật/tắt menu game tự mở khi vào app — 1 chạm từ menu ⋮. */
    private fun toggleAutoGameMenu() {
        val g = GameAssist.sp(this)
        val on = !g.getBoolean("auto_menu", false)
        if (on && !Settings.canDrawOverlays(this)) {
            toast("Cấp quyền “Hiển thị trên ứng dụng khác” cho Siso Browser")
            try { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) } catch (e: Exception) { }
            return
        }
        g.edit().putBoolean("auto_menu", on).apply()
        GameService.sync(this)
        toast(if (on) (if (ClickerService.inst == null) "Đã bật — cần bật Trợ năng Siso Auto Click để nhận biết app" else "Đã bật tự mở menu game") else "Đã tắt tự mở menu game")
    }

    private fun toggleGameMode() {
        gameMode = !gameMode
        val c = WindowInsetsControllerCompat(window, window.decorView)
        if (gameMode) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.systemBars())
            topBar.visibility = View.GONE
            tabBar.visibility = View.GONE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
            toast("Chế độ game: bấm Quay lại để thoát")
        } else {
            c.show(WindowInsetsCompat.Type.systemBars())
            topBar.visibility = View.VISIBLE
            tabBar.visibility = if (prefs.getBoolean("showtabs", true)) View.VISIBLE else View.GONE
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun savePdf(t: Tab) {
        try {
            val pm = getSystemService(PRINT_SERVICE) as android.print.PrintManager
            val name = t.title.ifBlank { "trang" }.take(40)
            pm.print(name, t.web.createPrintDocumentAdapter(name), android.print.PrintAttributes.Builder().build())
        } catch (e: Exception) { toast("Không lưu được PDF") }
    }

    private fun reopenTab() {
        val u = closedTabs.removeLastOrNull()
        if (u == null) toast("Chưa có tab nào vừa đóng") else newTab(u, false)
    }

    private fun toggleSpeak(t: Tab) {
        if (speaking) { tts?.stop(); speaking = false; toast("Đã dừng đọc"); return }
        val js = "(function(){var a=document.querySelector('article')||document.querySelector('main')||document.body;return a.innerText.slice(0,30000)})()"
        t.web.evaluateJavascript(js) { raw ->
            val text = try { JSONTokener(raw).nextValue() as? String } catch (e: Exception) { null } ?: ""
            if (text.isBlank()) toast("Trang không có chữ để đọc") else speakText(text)
        }
    }

    private fun speakText(text: String) {
        val go = {
            tts?.language = Locale("vi", "VN")
            speaking = true
            text.chunked(3500).forEachIndexed { i, c ->
                tts?.speak(c, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "siso$i")
            }
            toast("Đang đọc trang")
        }
        if (tts == null) {
            tts = TextToSpeech(this) { st -> if (st == TextToSpeech.SUCCESS) go() else toast("Máy không có giọng đọc") }
        } else go()
    }

    // ---------------------------------------------------------------- lối tắt trang chủ

    private fun dials(): List<Triple<String, String, String>> {
        var raw = prefs.getString("dials", null) ?: DEFAULT_DIALS
        if (!prefs.getBoolean("storeDial", false)) {
            val e = prefs.edit().putBoolean("storeDial", true)
            if (!raw.contains(STORE_URL)) { raw = "S\tSISO Store\t$STORE_URL\n" + raw; e.putString("dials", raw) }
            e.apply()
        }
        return raw.lines().filter { it.isNotBlank() }.mapNotNull {
            val p = it.split("\t")
            if (p.size == 3) Triple(p[0], p[1], p[2]) else null
        }
    }

    private fun saveDials(l: List<Triple<String, String, String>>) {
        prefs.edit().putString("dials", l.joinToString("\n") { it.first + "\t" + it.second + "\t" + it.third }).apply()
        tabs.filter { it.url.startsWith(HOME) }.forEach { loadHome(it) }
    }

    private fun addDial() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(20), dp(8), dp(20), 0)
        val n = EditText(this)
        n.hint = "Tên"
        n.setSingleLine(true)
        val u = EditText(this)
        u.hint = "Địa chỉ, vd: netlify.com"
        u.setSingleLine(true)
        box.addView(n)
        box.addView(u)
        AlertDialog.Builder(this).setTitle("Thêm lối tắt").setView(box)
            .setPositiveButton("Thêm") { _, _ ->
                var url = u.text.toString().trim()
                if (url.isEmpty()) return@setPositiveButton
                if (!url.contains("://")) url = "https://" + url
                val name = n.text.toString().trim().ifBlank { url.substringAfter("://").removePrefix("www.") }
                val l = dials().toMutableList()
                l.add(Triple(name.take(1).uppercase(), name.take(20), url))
                saveDials(l)
            }
            .setNegativeButton("Hủy", null).show()
    }

    private fun delDial(i: Int) {
        val l = dials().toMutableList()
        if (i !in l.indices) return
        AlertDialog.Builder(this).setTitle("Xóa lối tắt \"" + l[i].second + "\"?")
            .setPositiveButton("Xóa") { _, _ -> l.removeAt(i); saveDials(l) }
            .setNegativeButton("Hủy", null).show()
    }

    private fun clearData() {
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
        cur?.web?.clearCache(true)
        cur?.web?.clearFormData()
        history.clear()
        toast("Đã xóa cookie, bộ nhớ đệm và lịch sử")
    }
}

/** Vẽ ảnh phủ kín khung theo kiểu center-crop (không méo). */
private class CropDrawable(private val bmp: Bitmap) : android.graphics.drawable.Drawable() {
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    override fun draw(c: android.graphics.Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return
        val sc = Math.max(w / bmp.width, h / bmp.height)
        val sw = w / sc
        val sh = h / sc
        val l = (bmp.width - sw) / 2f
        val t = (bmp.height - sh) / 2f
        c.drawBitmap(bmp, android.graphics.Rect(l.toInt(), t.toInt(), (l + sw).toInt(), (t + sh).toInt()), bounds, paint)
    }
    override fun setAlpha(a: Int) { paint.alpha = a }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}

/** Avatar mặc định kiểu Facebook: nền xám nhạt, một hình tròn làm đầu, một hình cầu lớn phía dưới làm thân. */
private class DefaultAvatar(dark: Boolean) : android.graphics.drawable.Drawable() {
    private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) 0xFF3A4260.toInt() else 0xFFCDD1DC.toInt()
    }
    private val fgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = if (dark) 0xFF8F99BC.toInt() else 0xFFFFFFFF.toInt()
    }

    override fun draw(c: android.graphics.Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val l = bounds.left.toFloat()
        val t = bounds.top.toFloat()
        c.drawRect(l, t, l + w, t + h, bgPaint)
        // đầu: hình tròn
        c.drawCircle(l + w * 0.5f, t + h * 0.36f, w * 0.18f, fgPaint)
        // thân: hình cầu lớn, phần dưới bị cắt bởi khung tròn của avatar
        c.drawCircle(l + w * 0.5f, t + h * 1.02f, w * 0.40f, fgPaint)
    }

    override fun setAlpha(alpha: Int) { bgPaint.alpha = alpha; fgPaint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { bgPaint.colorFilter = cf; fgPaint.colorFilter = cf }
    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
