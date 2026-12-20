package com.siso.browser

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.TextUtils
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Base64
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** Một đoạn chữ nước ngoài trên màn hình game + bản dịch. Toạ độ chuẩn hoá 0..1 so với cả màn hình. */
internal class TrBox(val l: Float, val t: Float, val r: Float, val b: Float, val vi: String, val lines: Int)

/** Dịch chữ hiển thị trong game (hội thoại, cốt truyện, mô tả, nút) sang tiếng Việt bằng Gemini nhìn ảnh chụp màn hình. */
internal object GameTextAi {
    private const val PROMPT =
        "This is a screenshot of a mobile game. Find every piece of readable text that is NOT in Vietnamese " +
        "(dialogue, story text, quest text, item or skill descriptions, buttons, menus). " +
        "Translate each one into natural, concise Vietnamese; keep character names, numbers and well-known game terms recognisable. " +
        "Keep each translation about as short as the original so it fits the same space. " +
        "Treat one dialogue box or one paragraph as ONE item. Skip text that is already Vietnamese and skip tiny HUD numbers. " +
        "Return ONLY a JSON array, each element {\"box_2d\":[ymin,xmin,ymax,xmax],\"lines\":N,\"vi\":\"translation\"}, " +
        "where lines is the number of text lines the ORIGINAL text occupies, " +
        "where box_2d is the bounding box of the ORIGINAL text with coordinates normalized 0..1000 over the whole image. " +
        "Return [] when there is no foreign text."

    /** Gọi đồng bộ, chạy trên luồng nền. */
    fun translate(c: Context, jpeg: ByteArray): List<TrBox> {
        val parts = JSONArray()
            .put(JSONObject().put("text", PROMPT))
            .put(JSONObject().put("inline_data", JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP))))
        var txt = VoiceAi.generate(c, parts, true).trim()
        if (txt.startsWith("```")) txt = txt.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val arr = try { JSONArray(txt) } catch (e: Exception) {
            val o = try { JSONObject(txt) } catch (e2: Exception) { return emptyList() }
            o.optJSONArray("items") ?: o.optJSONArray("texts") ?: return emptyList()
        }
        val out = ArrayList<TrBox>()
        var stack = 0   // đoạn không có toạ độ hợp lệ thì xếp dồn xuống dưới màn hình
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val vi = o.optString("vi").trim()
            if (vi.isEmpty()) continue
            val b = o.optJSONArray("box_2d")
            val lines = o.optInt("lines", 0).coerceIn(0, 12)
            val ok = b != null && b.length() == 4
            if (ok) {
                val y0 = (b!!.optDouble(0) / 1000.0).toFloat().coerceIn(0f, 1f)
                val x0 = (b.optDouble(1) / 1000.0).toFloat().coerceIn(0f, 1f)
                val y1 = (b.optDouble(2) / 1000.0).toFloat().coerceIn(0f, 1f)
                val x1 = (b.optDouble(3) / 1000.0).toFloat().coerceIn(0f, 1f)
                if (x1 - x0 > 0.02f && y1 - y0 > 0.01f) { out.add(TrBox(x0, y0, x1, y1, vi, lines)); continue }
            }
            val top = (0.55f + 0.1f * stack).coerceAtMost(0.9f); stack++
            out.add(TrBox(0.05f, top, 0.95f, top + 0.08f, vi, 0))
        }
        return out
    }

    /** Bản thu nhỏ (cạnh ngắn ~360px) giữ lại để làm nền kính mờ sau khi đã trả ảnh gốc. */
    fun thumb(src: Bitmap): Bitmap {
        val f = 360f / minOf(src.width, src.height).coerceAtLeast(1)
        return if (f < 1f) Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(8), (src.height * f).toInt().coerceAtLeast(8), true)
        else src.copy(Bitmap.Config.ARGB_8888, false)
    }

    /** Thu nhỏ rồi nén JPEG: cạnh ngắn ~900px đủ để đọc chữ game mà vẫn nhẹ. */
    fun toJpeg(src: Bitmap): ByteArray {
        val f = 900f / minOf(src.width, src.height).coerceAtLeast(1)
        val bmp = if (f < 1f) Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(64), (src.height * f).toInt().coerceAtLeast(64), true) else src
        val bos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 80, bos)
        if (bmp !== src) bmp.recycle()
        return bos.toByteArray()
    }
}

/** Kết quả dàn chữ đã tính sẵn (làm trên luồng nền): vùng cửa sổ phủ + từng khung chữ. Toạ độ khung tính theo cả màn hình. */
internal class TrPrepared(val bounds: Rect, val rects: List<RectF>, val layouts: List<StaticLayout>, val glass: List<Bitmap?>, val texts: List<String>)

/**
 * Dàn chữ Việt vào đúng chỗ chữ gốc:
 *  - cỡ chữ bắt đầu bằng cỡ chữ của game (suy từ chiều cao khung / số dòng của chữ gốc);
 *  - chữ Việt dài hơn thì thu nhỏ dần cho vừa khung, chỉ được nới ra phía dưới / bên phải khi chỗ đó còn trống;
 *  - không bao giờ lấn sang khung dịch khác, và luôn phủ kín chữ gốc.
 */
internal object TrLayout {
    fun prepare(c: Context, boxes: List<TrBox>, w: Int, h: Int, thumb: Bitmap? = null): TrPrepared {
        val d = c.resources.displayMetrics.density
        val pad = 3f * d
        val gap = 2f * d
        val cur = ArrayList<RectF>(boxes.size)
        val base = FloatArray(boxes.size)
        for ((i, b) in boxes.withIndex()) {
            cur.add(RectF(
                (b.l * w - pad).coerceAtLeast(0f), (b.t * h - pad).coerceAtLeast(0f),
                (b.r * w + pad).coerceAtMost(w.toFloat()), (b.b * h + pad).coerceAtMost(h.toFloat())))
            val boxH = (b.b - b.t) * h
            val lines = if (b.lines > 0) b.lines else Math.round(boxH / (20f * d * 1.25f)).coerceAtLeast(1)
            // một dòng chữ cao ~1.25 lần cỡ chữ
            base[i] = (boxH / lines / 1.25f).coerceIn(8f * d, 40f * d)
        }
        val layouts = arrayOfNulls<StaticLayout>(boxes.size)
        for (i in boxes.indices.sortedBy { boxes[it].t }) {
            val b = boxes[i]
            val r = cur[i]
            val orig = RectF(r)
            // phía dưới còn trống tới đâu (khung khác nằm bên dưới và chồng ngang với khung này)
            var maxBottom = h.toFloat()
            var maxRight = minOf(w.toFloat(), r.right + r.width() * 0.5f)   // nới ngang tối đa +50%
            for (j in cur.indices) {
                if (j == i) continue
                val o = cur[j]
                val hOverlap = o.left < r.right && o.right > r.left
                val vOverlap = o.top < r.bottom && o.bottom > r.top
                if (hOverlap && o.top >= r.top && o.top >= r.bottom - 1f) maxBottom = minOf(maxBottom, o.top - gap)
                if (vOverlap && o.left >= r.right - 1f) maxRight = minOf(maxRight, o.left - gap)
            }
            maxBottom = maxOf(maxBottom, r.bottom)
            maxRight = maxOf(maxRight, r.right)
            val availH = maxBottom - r.top - 2 * pad
            val widths = intArrayOf(
                (r.width() - 2 * pad).toInt().coerceAtLeast((24 * d).toInt()),
                (maxRight - r.left - 2 * pad).toInt().coerceAtLeast((24 * d).toInt()))
            val minSize = maxOf(7f * d, base[i] * 0.6f)
            var size = base[i]
            var best: StaticLayout? = null
            var bestW = widths[0]
            search@ while (true) {
                for (wi in widths) {
                    val sl = build(b.vi, size, wi, Int.MAX_VALUE)
                    if (sl.height <= availH) { best = sl; bestW = wi; break@search }
                }
                if (size <= minSize) break
                size = maxOf(minSize, size - 0.5f * d)
            }
            if (best == null) {
                // vẫn không vừa ở cỡ nhỏ nhất: cắt bớt dòng thừa thay vì đè lên chữ khác
                val wi = widths.last()
                val one = build(b.vi, minSize, wi, Int.MAX_VALUE)
                val lineH = (one.height / one.lineCount.coerceAtLeast(1)).coerceAtLeast(1)
                val maxLines = (availH / lineH).toInt().coerceAtLeast(1)
                best = build(b.vi, minSize, wi, maxLines); bestW = wi
            }
            r.right = maxOf(r.right, r.left + bestW + 2 * pad)
            r.bottom = maxOf(r.bottom, r.top + best.height + 2 * pad)
            if (r.bottom > orig.bottom && r.bottom > maxBottom) r.bottom = maxBottom.coerceAtLeast(orig.bottom)
            layouts[i] = best
        }
        val bounds = Rect(w, h, 0, 0)
        for (r in cur) {
            bounds.left = minOf(bounds.left, Math.floor(r.left.toDouble()).toInt())
            bounds.top = minOf(bounds.top, Math.floor(r.top.toDouble()).toInt())
            bounds.right = maxOf(bounds.right, Math.ceil(r.right.toDouble()).toInt())
            bounds.bottom = maxOf(bounds.bottom, Math.ceil(r.bottom.toDouble()).toInt())
        }
        if (cur.isEmpty()) bounds.set(0, 0, 1, 1)
        val glass = cur.map { blurRegion(thumb, it, w, h, d) }
        // thứ tự đọc: từ trên xuống dưới (các khung cùng hàng thì trái sang phải)
        val order = boxes.indices.sortedWith(compareBy({ Math.round(boxes[it].t * 20f) }, { boxes[it].l }))
        return TrPrepared(bounds, cur, layouts.map { it!! }, glass, order.map { boxes[it].vi })
    }

    /** Cắt đúng vùng sau khung từ ảnh chụp rồi làm nhoè mạnh (thu nhỏ liên tiếp, phóng lên có lọc): mỗi điểm ảnh bé phủ ~14dp nên chữ gốc không còn đọc được. */
    private fun blurRegion(thumb: Bitmap?, r: RectF, w: Int, h: Int, d: Float): Bitmap? {
        if (thumb == null) return null
        return try {
            val sx = thumb.width / w.toFloat(); val sy = thumb.height / h.toFloat()
            val x0 = (r.left * sx).toInt().coerceIn(0, thumb.width - 1)
            val y0 = (r.top * sy).toInt().coerceIn(0, thumb.height - 1)
            val cw = ((r.right - r.left) * sx).toInt().coerceIn(1, thumb.width - x0)
            val ch = ((r.bottom - r.top) * sy).toInt().coerceIn(1, thumb.height - y0)
            var cur = Bitmap.createBitmap(thumb, x0, y0, cw, ch)
            if (cur === thumb) cur = thumb.copy(Bitmap.Config.ARGB_8888, false)   // tránh recycle nhầm ảnh gốc
            val tw = ((r.width() / (14f * d)).toInt()).coerceAtLeast(2)
            val th = ((r.height() / (14f * d)).toInt()).coerceAtLeast(2)
            while (cur.width > tw * 2 || cur.height > th * 2) {
                val nw = maxOf(tw, cur.width / 2); val nh = maxOf(th, cur.height / 2)
                val n = Bitmap.createScaledBitmap(cur, nw, nh, true)
                if (n !== cur) cur.recycle()
                cur = n
            }
            val fin = Bitmap.createScaledBitmap(cur, tw, th, true)
            if (fin !== cur) cur.recycle()
            fin
        } catch (e: Throwable) { null }
    }

    private fun build(text: String, size: Float, width: Int, maxLines: Int): StaticLayout {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = size; setShadowLayer(1.5f * Resources.getSystem().displayMetrics.density, 0f, 1f, 0x99000000.toInt()) }   // mỗi đoạn một paint riêng, StaticLayout giữ tham chiếu
        val bld = StaticLayout.Builder.obtain(text, 0, text.length, tp, width).setAlignment(Layout.Alignment.ALIGN_NORMAL)
        if (maxLines != Int.MAX_VALUE) bld.setMaxLines(maxLines).setEllipsize(TextUtils.TruncateAt.END)
        return bld.build()
    }
}

/**
 * Lớp phủ bản dịch. Cửa sổ chỉ rộng bằng vùng có chữ (không phủ cả màn hình) và mọi thứ đã tính sẵn,
 * nên lúc vẽ gần như không tốn gì. Không nhận cảm ứng: chạm xuyên thẳng xuống game.
 */
internal class TransLayer(c: Context, private val prep: TrPrepared) : View(c) {
    private val d = resources.displayMetrics.density
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99141C30.toInt() }          // lớp tối trong suốt phủ lên nền nhoè
    private val plain = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE141C30.toInt() }         // dự phòng khi không có ảnh nhoè
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = 0x44FFFFFF }
    private val bmp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val radius = 8f * d
    private val paths = prep.rects.map { Path().apply { addRoundRect(it, radius, radius, Path.Direction.CW) } }

    override fun onDraw(cv: Canvas) {
        cv.translate(-prep.bounds.left.toFloat(), -prep.bounds.top.toFloat())
        val pad = 3f * d
        for (i in prep.rects.indices) {
            val r = prep.rects[i]
            val g = prep.glass[i]
            if (g != null) {
                cv.save(); cv.clipPath(paths[i]); cv.drawBitmap(g, null, r, bmp); cv.restore()
                cv.drawRoundRect(r, radius, radius, tint)
            } else cv.drawRoundRect(r, radius, radius, plain)
            cv.drawRoundRect(r, radius, radius, edge)
            cv.save()
            cv.translate(r.left + pad, r.top + pad)
            prep.layouts[i].draw(cv)
            cv.restore()
        }
    }
}

/** Tốc độ và giọng đọc do người dùng chọn trong menu game; dùng chung cho đọc bản dịch chữ và đọc bản dịch giọng nói. */
internal object TtsPrefs {
    // slot 0 = giọng chung, 1 = giọng nam, 2 = giọng nữ (dùng chung cho menu game và menu trình duyệt)
    fun voiceKeys(slot: Int) = when (slot) {
        1 -> "tts_voice_m" to "tts_voice_mi"
        2 -> "tts_voice_f" to "tts_voice_fi"
        else -> "tts_voice" to "tts_voice_i"
    }

    fun voiceLabel(c: Context, slot: Int = 0): String {
        val p = GameAssist.sp(c)
        val (vk, ik) = voiceKeys(slot)
        val i = p.getInt(ik, -1)
        return if (p.getString(vk, "").isNullOrEmpty() || i < 0) (if (slot == 0) "Mặc định" else "Tự chỉnh cao độ") else "Giọng ${i + 1}"
    }

    /** Chuyển lần lượt Mặc định → Giọng 1 → Giọng 2 … → Mặc định. Trả về false nếu máy không có giọng tiếng Việt nào để chọn. */
    fun cycleVoice(c: Context, t: android.speech.tts.TextToSpeech, slot: Int): Boolean {
        val p = GameAssist.sp(c)
        val (vk, ik) = voiceKeys(slot)
        val list = viVoices(t)
        if (list.isEmpty()) return false
        val next = p.getInt(ik, -1) + 1
        if (next >= list.size) p.edit().putString(vk, "").putInt(ik, -1).apply()
        else p.edit().putString(vk, list[next].name).putInt(ik, next).apply()
        return true
    }

    /** Âm lượng giọng đọc 10..100% (so với âm lượng máy); dùng chung cho mọi nơi đọc bản dịch. */
    fun volume(c: Context): Float = (GameAssist.sp(c).getInt("tts_vol", 100) / 100f).coerceIn(0.1f, 1f)

    fun params(c: Context): android.os.Bundle = android.os.Bundle().apply {
        putFloat(android.speech.tts.TextToSpeech.Engine.KEY_PARAM_VOLUME, volume(c))
    }

    fun rate(c: Context): Float = (GameAssist.sp(c).getInt("tts_rate", 100) / 100f).coerceIn(0.5f, 2f)

    /**
     * Gọi trước mỗi lần đọc để đổi cài đặt có hiệu lực ngay. g = 'M' / 'F' khi biết người nói là nam / nữ:
     * dùng giọng riêng đã chọn cho giới tính đó; chưa chọn thì dùng giọng chung nhưng hạ (nam) hoặc nâng (nữ) cao độ.
     */
    fun apply(c: Context, t: android.speech.tts.TextToSpeech, g: Char? = null) {
        val sp = GameAssist.sp(c)
        try { t.setSpeechRate(rate(c)) } catch (e: Throwable) { }
        val byGender = g != null && sp.getBoolean("vt_gender", true)
        val own = if (byGender) (sp.getString(if (g == 'M') "tts_voice_m" else "tts_voice_f", "") ?: "") else ""
        val name = if (own.isNotEmpty()) own else (sp.getString("tts_voice", "") ?: "")
        try {
            if (name.isNotEmpty()) t.voices?.firstOrNull { it.name == name }?.let { t.voice = it }
            else t.setLanguage(java.util.Locale("vi", "VN"))   // về giọng mặc định (lần trước có thể đã đặt giọng khác)
        } catch (e: Throwable) { }
        try { t.setPitch(if (byGender && own.isEmpty()) (if (g == 'M') 0.8f else 1.15f) else 1.0f) } catch (e: Throwable) { }
    }

    /** Các giọng tiếng Việt máy có, xếp theo tên để thứ tự ổn định. */
    fun viVoices(t: android.speech.tts.TextToSpeech): List<android.speech.tts.Voice> =
        try { (t.voices ?: emptySet()).filter { it.locale.language == "vi" }.sortedBy { it.name } } catch (e: Throwable) { emptyList() }
}
