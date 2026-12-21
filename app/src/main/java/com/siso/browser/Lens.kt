package com.siso.browser

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Ống kính AI: gửi ảnh lên (thư viện / chụp / ảnh trên trang web) để AI nhận diện, tìm thông tin,
 * chép chữ và dịch ảnh. Dùng chung khóa API với trợ lý AI (Ai.kt), ảnh chỉ được gửi tới api.anthropic.com.
 */
class Lens(private val a: Activity, private val host: Host) {

    interface Host {
        fun pickGallery()
        fun takePhoto()
        /** Mở từ khóa tìm kiếm trong tab mới của trình duyệt. */
        fun searchWeb(q: String)
    }

    private var dialog: Dialog? = null
    private var preview: ImageView? = null
    private var placeholder: View? = null
    private var list: LinearLayout? = null
    private var scroll: ScrollView? = null
    private var langChip: TextView? = null
    private var jpegB64: String? = null
    private var sentImage = false
    private val hist = JSONArray()
    private var busy = false

    private val density = a.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()
    private val dark = SisoTheme.dark(a)
    private val bg = if (dark) 0xFF141A2B.toInt() else 0xFFFFFFFF.toInt()
    private val fg = if (dark) 0xFFE8ECF5.toInt() else 0xFF1B2030.toInt()
    private val card = if (dark) 0xFF232C47.toInt() else 0xFFF0EEFB.toInt()
    private val accent = try { Color.parseColor(SisoTheme.accentHex(a)) } catch (e: Exception) { 0xFF6E5BFF.toInt() }

    val isShowing get() = dialog?.isShowing == true

    // ------------------------------------------------------------------ giao diện

    fun show() {
        if (isShowing) return
        val d = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.fitsSystemWindows = true
        root.setBackgroundColor(bg)

        // thanh tiêu đề
        val head = LinearLayout(a)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        head.setPadding(dp(16), dp(8), dp(6), dp(6))
        val ttl = TextView(a)
        ttl.text = "◎ Ống kính AI"
        ttl.textSize = 17f
        ttl.setTextColor(fg)
        ttl.setTypeface(ttl.typeface, android.graphics.Typeface.BOLD)
        head.addView(ttl, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(headBtn("Ảnh") { host.pickGallery() })
        head.addView(headBtn("Chụp") { host.takePhoto() })
        head.addView(headBtn("⚙︎") { Ai.keyDialog(a) })
        head.addView(headBtn("✕") { d.dismiss() })
        root.addView(head, LinearLayout.LayoutParams(-1, -2))

        // khung xem ảnh + màn chờ chọn ảnh
        val frame = android.widget.FrameLayout(a)
        val iv = ImageView(a)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.visibility = View.GONE
        frame.addView(iv, android.widget.FrameLayout.LayoutParams(-1, -1))
        val ph = LinearLayout(a)
        ph.orientation = LinearLayout.VERTICAL
        ph.gravity = Gravity.CENTER
        val phText = TextView(a)
        phText.text = "Chọn một ảnh để tìm thông tin hoặc dịch chữ trong ảnh"
        phText.textSize = 14f
        phText.gravity = Gravity.CENTER
        phText.setTextColor(fg)
        phText.alpha = 0.75f
        phText.setPadding(dp(24), 0, dp(24), dp(12))
        ph.addView(phText)
        val pr = LinearLayout(a)
        pr.orientation = LinearLayout.HORIZONTAL
        pr.gravity = Gravity.CENTER
        pr.addView(pill("Chụp ảnh", true) { host.takePhoto() })
        pr.addView(pill("Thư viện", true) { host.pickGallery() })
        ph.addView(pr)
        val pbg = GradientDrawable()
        pbg.cornerRadius = dp(16).toFloat()
        pbg.setColor(card)
        ph.background = pbg
        frame.addView(ph, android.widget.FrameLayout.LayoutParams(-1, -1))
        val flp = LinearLayout.LayoutParams(-1, 0, 0.9f)
        flp.setMargins(dp(12), dp(4), dp(12), dp(6))
        root.addView(frame, flp)

        // các nút hành động
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(dp(8), dp(2), dp(8), dp(4))
        row.addView(pill("Tìm thông tin", false) { info() })
        row.addView(pill("Dịch ảnh", false) { translate() })
        row.addView(pill("Chép chữ", false) { ocr() })
        row.addView(pill("Giải bài", false) { solve() })
        val lc = pill("", false) { pickLang() }
        langChip = lc
        row.addView(lc)
        refreshLang()
        val hs = HorizontalScrollView(a)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(row)
        root.addView(hs, LinearLayout.LayoutParams(-1, -2))

        // kết quả
        val l = LinearLayout(a)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(12), dp(2), dp(12), dp(10))
        val sv = ScrollView(a)
        sv.addView(l)
        root.addView(sv, LinearLayout.LayoutParams(-1, 0, 1.3f))

        // ô hỏi thêm
        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(10), dp(4), dp(10), dp(10))
        val et = EditText(a)
        et.hint = "Hỏi thêm về ảnh này…"
        et.setTextColor(fg)
        et.setHintTextColor(0x88888888.toInt())
        et.maxLines = 3
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        val eg = GradientDrawable()
        eg.cornerRadius = dp(22).toFloat()
        eg.setColor(card)
        et.background = eg
        et.setPadding(dp(16), dp(10), dp(16), dp(10))
        bar.addView(et, LinearLayout.LayoutParams(0, -2, 1f))
        val sb = TextView(a)
        sb.text = "➤"
        sb.textSize = 20f
        sb.setTextColor(Color.WHITE)
        sb.gravity = Gravity.CENTER
        val sg = GradientDrawable()
        sg.shape = GradientDrawable.OVAL
        sg.setColor(accent)
        sb.background = sg
        sb.setOnClickListener {
            val q = et.text.toString().trim()
            if (q.isNotEmpty()) { et.setText(""); ask(q, q) }
        }
        val slp = LinearLayout.LayoutParams(dp(44), dp(44))
        slp.leftMargin = dp(8)
        bar.addView(sb, slp)
        root.addView(bar, LinearLayout.LayoutParams(-1, -2))

        dialog = d
        preview = iv
        placeholder = ph
        list = l
        scroll = sv
        d.setOnDismissListener { jpegB64 = null; sentImage = false; busy = false; while (hist.length() > 0) hist.remove(0); dialog = null; preview = null; placeholder = null; list = null; scroll = null; langChip = null }
        d.setContentView(root)
        d.window?.setLayout(-1, -1)
        d.show()
    }

    private fun headBtn(t: String, f: () -> Unit): TextView {
        val b = TextView(a)
        b.text = t
        b.textSize = 18f
        b.setTextColor(fg)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(12), dp(6), dp(12), dp(6))
        b.setOnClickListener { f() }
        return b
    }

    private fun pill(t: String, filled: Boolean, f: () -> Unit): TextView {
        val v = TextView(a)
        v.text = t
        v.textSize = 13.5f
        v.setTextColor(if (filled) Color.WHITE else fg)
        val g = GradientDrawable()
        g.cornerRadius = dp(99).toFloat()
        g.setColor(if (filled) accent else card)
        v.background = g
        v.setPadding(dp(14), dp(8), dp(14), dp(8))
        v.setOnClickListener { f() }
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.setMargins(dp(4), dp(2), dp(4), dp(2))
        v.layoutParams = lp
        return v
    }

    private fun bubble(text: String, mine: Boolean): TextView {
        val tv = TextView(a)
        tv.text = text
        tv.textSize = 15f
        tv.setTextColor(if (mine) Color.WHITE else fg)
        tv.setTextIsSelectable(true)
        val g = GradientDrawable()
        g.cornerRadius = dp(16).toFloat()
        g.setColor(if (mine) accent else card)
        tv.background = g
        tv.setPadding(dp(14), dp(10), dp(14), dp(10))
        val lp = LinearLayout.LayoutParams(-2, -2)
        lp.topMargin = dp(8)
        lp.gravity = if (mine) Gravity.END else Gravity.START
        if (mine) lp.leftMargin = dp(48) else lp.rightMargin = dp(24)
        list?.addView(tv, lp)
        scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
        return tv
    }

    private fun toast(s: String) = Toast.makeText(a, s, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ ảnh

    /** Nhận ảnh mới: thay ảnh cũ, xóa hội thoại cũ. */
    fun setImage(bmp: Bitmap) {
        show()
        preview?.setImageBitmap(bmp)
        preview?.visibility = View.VISIBLE
        placeholder?.visibility = View.GONE
        jpegB64 = encode(bmp)
        sentImage = false
        while (hist.length() > 0) hist.remove(0)
        list?.removeAllViews()
        bubble("Đã nhận ảnh. Chọn Tìm thông tin, Dịch ảnh… hoặc hỏi thẳng bên dưới.", false)
    }

    fun setLoading(msg: String) {
        show()
        list?.removeAllViews()
        bubble(msg, false)
    }

    fun setError(msg: String) {
        show()
        list?.removeAllViews()
        bubble(msg, false)
    }

    // ------------------------------------------------------------------ hành động

    private fun lang(): String = a.getSharedPreferences("siso_ai", Context.MODE_PRIVATE).getString("lens_lang", "Tiếng Việt") ?: "Tiếng Việt"

    private fun refreshLang() { langChip?.text = "Dịch sang: ${lang()}" }

    private fun pickLang() {
        val langs = arrayOf("Tiếng Việt", "English", "中文 (Tiếng Trung)", "日本語 (Tiếng Nhật)", "한국어 (Tiếng Hàn)", "Français", "Español", "Deutsch", "ไทย (Tiếng Thái)", "Русский")
        AlertDialog.Builder(a).setTitle("Dịch ảnh sang")
            .setItems(langs) { _, i ->
                a.getSharedPreferences("siso_ai", Context.MODE_PRIVATE).edit().putString("lens_lang", langs[i]).apply()
                refreshLang()
            }.show()
    }

    private fun info() = ask(
        "Tìm thông tin",
        "Hãy nhận diện và cho biết thông tin về thứ chính trong ảnh (vật thể, sản phẩm, con vật, cây cối, món ăn, địa điểm, tác phẩm, logo, biển số…). " +
            "Nêu: đó là gì, đặc điểm nhận biết, thông tin hữu ích (công dụng, nguồn gốc, giá tham khảo nếu là sản phẩm, cách dùng/cách chăm sóc nếu có), và mức độ chắc chắn. " +
            "Nếu ảnh có chữ quan trọng thì tóm tắt. Không đoán danh tính người thật qua khuôn mặt; chỉ mô tả. " +
            "Dòng cuối cùng viết đúng dạng: TỪ KHÓA: <2-6 từ khóa tốt nhất để tìm trên Google>"
    )

    private fun translate() = ask(
        "Dịch ảnh → ${lang()}",
        "Đọc toàn bộ chữ trong ảnh rồi dịch sang ${lang()}. Giữ thứ tự và bố cục theo từng khối chữ (tiêu đề, đoạn, nút, menu, biển báo…). " +
            "Trình bày: dòng đầu \"Ngôn ngữ gốc: …\", sau đó mỗi khối gồm bản gốc rồi bản dịch ngay dưới. Nếu là menu/hóa đơn, giữ nguyên số và giá. " +
            "Nếu không có chữ trong ảnh, nói rõ như vậy."
    )

    private fun ocr() = ask(
        "Chép chữ",
        "Chép lại chính xác toàn bộ chữ nhìn thấy trong ảnh, giữ xuống dòng và thứ tự đọc. Chỉ trả về phần chữ, không giải thích. Nếu không có chữ, nói rõ."
    )

    private fun solve() = ask(
        "Giải bài",
        "Nếu ảnh chứa bài tập/câu hỏi (toán, lý, hóa, tiếng Anh, trắc nghiệm…), hãy chép đề ngắn gọn rồi giải từng bước và nêu đáp án cuối cùng bằng ${lang()}. Nếu ảnh không có bài tập, nói rõ."
    )

    /** label = chữ hiện ở bong bóng người dùng, prompt = yêu cầu thật gửi AI. */
    private fun ask(label: String, prompt: String) {
        val b64 = jpegB64
        if (b64 == null) { toast("Hãy chọn ảnh trước (Ảnh hoặc Chụp)"); return }
        if (busy) return
        if (!Ai.hasKey(a)) { Ai.keyDialog(a) { }; toast("Nhập khóa API rồi thử lại"); return }
        busy = true
        bubble(label, true)
        val content: Any = if (!sentImage) {
            JSONArray()
                .put(JSONObject().put("type", "image").put("source", JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", b64)))
                .put(JSONObject().put("type", "text").put("text", prompt))
        } else prompt
        hist.put(JSONObject().put("role", "user").put("content", content))
        val wait = bubble("…", false)
        val sys = Ai.SYS + " Bạn đang xem một bức ảnh do người dùng gửi (như Google Lens). Trả lời chính xác, không bịa; nếu không chắc thì nói rõ. Không dùng định dạng markdown nặng, viết dễ đọc trên điện thoại."
        Ai.chat(a, sys, hist) { ok, text ->
            busy = false
            if (!isShowing) return@chat
            if (ok) {
                sentImage = true
                hist.put(JSONObject().put("role", "assistant").put("content", text))
                showAnswer(wait, text)
            } else {
                hist.remove(hist.length() - 1)
                wait.text = text
            }
            scroll?.post { scroll?.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun showAnswer(tv: TextView, raw: String) {
        val m = Regex("(?im)^\\s*TỪ KHÓA:\\s*(.+)$").find(raw)
        val kw = m?.groupValues?.get(1)?.trim()?.trim('"', '“', '”', '<', '>')
        val shown = if (m != null) raw.replace(m.value, "").trim() else raw.trim()
        tv.text = shown
        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.addView(pill("Sao chép", false) {
            (a.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("lens", shown))
            toast("Đã chép")
        })
        if (!kw.isNullOrBlank()) {
            bar.addView(pill("Tìm “${kw.take(28)}” trên web", true) { dialog?.dismiss(); host.searchWeb(kw) })
        }
        val hs = HorizontalScrollView(a)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(bar)
        list?.addView(hs, LinearLayout.LayoutParams(-2, -2))
    }

    // ------------------------------------------------------------------ xử lý ảnh

    companion object {
        private const val MAX_EDGE = 1568
        private val ui = Handler(Looper.getMainLooper())

        /** Đọc ảnh từ Uri, thu nhỏ còn tối đa 1568px và xoay đúng chiều theo EXIF. */
        fun decode(c: Context, uri: Uri): Bitmap? = try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opt) }
            decodeSampled({ c.contentResolver.openInputStream(uri)!! }, opt.outWidth, opt.outHeight)
        } catch (e: Exception) { null }

        fun decodeBytes(b: ByteArray): Bitmap? = try {
            val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(b, 0, b.size, opt)
            decodeSampled({ b.inputStream() }, opt.outWidth, opt.outHeight)
        } catch (e: Exception) { null }

        private fun decodeSampled(open: () -> java.io.InputStream, w: Int, h: Int): Bitmap? {
            if (w <= 0 || h <= 0) return null
            var s = 1
            while (maxOf(w, h) / (s * 2) >= MAX_EDGE) s *= 2
            val o = BitmapFactory.Options().apply { inSampleSize = s }
            var bmp = open().use { BitmapFactory.decodeStream(it, null, o) } ?: return null
            val rot = try {
                open().use {
                    when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                }
            } catch (e: Exception) { 0f }
            if (rot != 0f) bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
            val big = maxOf(bmp.width, bmp.height)
            if (big > MAX_EDGE) {
                val k = MAX_EDGE.toFloat() / big
                bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * k).toInt(), (bmp.height * k).toInt(), true)
            }
            return bmp
        }

        private fun encode(b: Bitmap): String {
            val out = ByteArrayOutputStream()
            // nền trắng cho ảnh PNG trong suốt
            val flat = if (b.hasAlpha()) {
                val f = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
                val cv = android.graphics.Canvas(f)
                cv.drawColor(Color.WHITE)
                cv.drawBitmap(b, 0f, 0f, null)
                f
            } else b
            flat.compress(Bitmap.CompressFormat.JPEG, 85, out)
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }

        /** Tải ảnh từ trang web (http/https/data:). Kết quả trả về luồng giao diện, null nếu không tải được. */
        fun fetch(url: String, referer: String?, cookie: String?, done: (Bitmap?) -> Unit) {
            Thread {
                var bmp: Bitmap? = null
                try {
                    if (url.startsWith("data:")) {
                        val i = url.indexOf(",")
                        if (i > 0 && url.substring(0, i).contains("base64")) bmp = decodeBytes(Base64.decode(url.substring(i + 1), Base64.DEFAULT))
                    } else if (url.startsWith("http://") || url.startsWith("https://")) {
                        val con = URL(url).openConnection() as HttpURLConnection
                        con.connectTimeout = 15000
                        con.readTimeout = 30000
                        con.instanceFollowRedirects = true
                        con.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/124.0 Mobile Safari/537.36")
                        if (!referer.isNullOrBlank()) con.setRequestProperty("Referer", referer)
                        if (!cookie.isNullOrBlank()) con.setRequestProperty("Cookie", cookie)
                        if (con.responseCode in 200..299) {
                            val bytes = con.inputStream.use { s ->
                                val buf = ByteArrayOutputStream()
                                val chunk = ByteArray(16384)
                                var n = s.read(chunk)
                                while (n >= 0) {
                                    buf.write(chunk, 0, n)
                                    if (buf.size() > 25_000_000) throw java.io.IOException("too big")
                                    n = s.read(chunk)
                                }
                                buf.toByteArray()
                            }
                            bmp = decodeBytes(bytes)
                        }
                    }
                } catch (e: Exception) { bmp = null }
                val r = bmp
                ui.post { done(r) }
            }.start()
        }
    }
}
