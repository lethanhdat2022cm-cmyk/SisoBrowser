package com.siso.browser

import android.content.Context
import android.graphics.*
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Một nút ảo. type: 0 = phím, 1 = cần điều hướng WASD, 2 = cần điều hướng mũi tên. x, y là tỉ lệ (0..1) của màn hình, size là bán kính (dp).
 *  hit là hệ số vùng chạm so với bán kính hiển thị (1.0 = đúng bằng nút), chỉnh riêng từng nút, không ảnh hưởng hình vẽ. */
class PadItem(var type: Int, var key: String, var label: String, var x: Float, var y: Float, var size: Float,
              var hit: Float = defaultHit(type)) {
    companion object {
        const val HIT_MIN = 0.6f
        const val HIT_MAX = 3.0f
        fun defaultHit(type: Int) = if (type == 0) 1.15f else 1.3f
    }
    val act = HashSet<Int>()
    var kx = 0f
    var ky = 0f
    var down = false
}

object PadKeys {
    private val named: Map<String, Int> = mapOf(
        "SPACE" to KeyEvent.KEYCODE_SPACE, "SHIFT" to KeyEvent.KEYCODE_SHIFT_LEFT, "CTRL" to KeyEvent.KEYCODE_CTRL_LEFT,
        "ALT" to KeyEvent.KEYCODE_ALT_LEFT, "ENTER" to KeyEvent.KEYCODE_ENTER, "ESC" to KeyEvent.KEYCODE_ESCAPE,
        "ESCAPE" to KeyEvent.KEYCODE_ESCAPE, "TAB" to KeyEvent.KEYCODE_TAB, "BACKSPACE" to KeyEvent.KEYCODE_DEL,
        "UP" to KeyEvent.KEYCODE_DPAD_UP, "DOWN" to KeyEvent.KEYCODE_DPAD_DOWN,
        "LEFT" to KeyEvent.KEYCODE_DPAD_LEFT, "RIGHT" to KeyEvent.KEYCODE_DPAD_RIGHT
    )

    const val HELP = "A–Z, 0–9, F1–F12, Space, Shift, Ctrl, Alt, Enter, Esc, Tab, Backspace, Up, Down, Left, Right"

    fun code(raw: String): Int? {
        val s = raw.trim().uppercase()
        named[s]?.let { return it }
        if (s.length == 1) {
            val ch = s[0]
            if (ch in 'A'..'Z') return KeyEvent.KEYCODE_A + (ch - 'A')
            if (ch in '0'..'9') return KeyEvent.KEYCODE_0 + (ch - '0')
        }
        if (s.length in 2..3 && s[0] == 'F') {
            val n = s.substring(1).toIntOrNull()
            if (n != null && n in 1..12) return KeyEvent.KEYCODE_F1 + (n - 1)
        }
        return null
    }
}

object PadStore {
    fun toJson(l: List<PadItem>): String {
        val a = JSONArray()
        l.forEach {
            a.put(JSONObject().put("t", it.type).put("k", it.key).put("l", it.label)
                .put("x", it.x.toDouble()).put("y", it.y.toDouble()).put("s", it.size.toDouble()).put("h", it.hit.toDouble()))
        }
        return a.toString()
    }

    fun fromJson(s: String?): MutableList<PadItem>? {
        if (s.isNullOrEmpty()) return null
        return try {
            val a = JSONArray(s)
            val out = mutableListOf<PadItem>()
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val t = o.optInt("t")
                out.add(PadItem(t, o.optString("k"), o.optString("l"),
                    o.optDouble("x", 0.5).toFloat(), o.optDouble("y", 0.5).toFloat(), o.optDouble("s", 30.0).toFloat(),
                    o.optDouble("h", PadItem.defaultHit(t).toDouble()).toFloat().coerceIn(PadItem.HIT_MIN, PadItem.HIT_MAX)))
            }
            out
        } catch (e: Exception) { null }
    }

    fun default(): MutableList<PadItem> = mutableListOf(
        PadItem(1, "", "", 0.14f, 0.68f, 58f),
        PadItem(0, "SPACE", "Space", 0.88f, 0.72f, 34f),
        PadItem(0, "E", "E", 0.77f, 0.84f, 28f),
        PadItem(0, "SHIFT", "Shift", 0.77f, 0.58f, 28f),
        PadItem(0, "R", "R", 0.94f, 0.48f, 26f),
        PadItem(0, "ESC", "Esc", 0.06f, 0.12f, 22f)
    )
}

/**
 * Lớp phím ảo phủ lên trang web. Chế độ chơi: nút gửi phím thật vào WebView (cần điều hướng = 4 phím),
 * chạm vào chỗ trống được chuyển nguyên cho trang (làm chuột / kéo xoay camera).
 * Chế độ sửa: kéo để di chuyển, chạm để đổi phím / cỡ / xoá.
 */
class PadView(
    ctx: Context,
    private val send: (Int, Boolean) -> Unit,
    private val forward: (MotionEvent) -> Unit
) : View(ctx) {
    var items: MutableList<PadItem> = mutableListOf()
        set(v) { releaseAll(); field = v; invalidate() }
    var editing = false
        set(v) { releaseAll(); field = v; selected = null; invalidate() }
    var accent = 0xFF6E5BFF.toInt()
    var opacity = 0.6f
    var onEdit: ((PadItem) -> Unit)? = null
    var onChanged: (() -> Unit)? = null

    private val held = HashMap<Int, PadItem>()
    private var fwdId = -1
    private var fwdDown = 0L
    private var selected: PadItem? = null
    private var dragItem: PadItem? = null
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val tri = Path()

    private fun d() = resources.displayMetrics.density

    private fun hit(x: Float, y: Float): PadItem? {
        for (i in items.indices.reversed()) {
            val p = items[i]
            val r = p.size * d() * p.hit
            if (hypot(x - p.x * width, y - p.y * height) <= r) return p
        }
        return null
    }

    // ------------------------------------------------------------ chế độ chơi

    private fun press(p: PadItem, x: Float, y: Float) {
        if (p.type == 0) {
            if (!p.down) { p.down = true; PadKeys.code(p.key)?.let { send(it, true) } }
        } else stick(p, x, y)
    }

    private fun stick(p: PadItem, x: Float, y: Float) {
        val r = p.size * d()
        val dx = x - p.x * width
        val dy = y - p.y * height
        val dist = hypot(dx, dy)
        val k = if (dist > r * 0.55f) r * 0.55f / dist else 1f
        p.kx = dx * k; p.ky = dy * k
        val th = r * 0.3f
        val want = HashSet<Int>()
        if (p.type == 1) {
            if (dy < -th) want.add(KeyEvent.KEYCODE_W)
            if (dy > th) want.add(KeyEvent.KEYCODE_S)
            if (dx < -th) want.add(KeyEvent.KEYCODE_A)
            if (dx > th) want.add(KeyEvent.KEYCODE_D)
        } else {
            if (dy < -th) want.add(KeyEvent.KEYCODE_DPAD_UP)
            if (dy > th) want.add(KeyEvent.KEYCODE_DPAD_DOWN)
            if (dx < -th) want.add(KeyEvent.KEYCODE_DPAD_LEFT)
            if (dx > th) want.add(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        for (c in p.act.toList()) if (c !in want) { p.act.remove(c); send(c, false) }
        for (c in want) if (p.act.add(c)) send(c, true)
        invalidate()
    }

    private fun release(p: PadItem) {
        if (p.type == 0) {
            if (p.down) { p.down = false; PadKeys.code(p.key)?.let { send(it, false) } }
        } else {
            for (c in p.act.toList()) send(c, false)
            p.act.clear(); p.kx = 0f; p.ky = 0f
        }
        invalidate()
    }

    fun releaseAll() {
        items.forEach { release(it) }
        held.clear()
        if (fwdId != -1) {
            val ev = MotionEvent.obtain(fwdDown, android.os.SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            forward(ev); ev.recycle()
            fwdId = -1
        }
    }

    private fun fwd(e: MotionEvent, idx: Int, action: Int) {
        val ev = MotionEvent.obtain(fwdDown, e.eventTime, action, e.getX(idx), e.getY(idx), 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        forward(ev); ev.recycle()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (editing) return editTouch(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val p = hit(e.getX(i), e.getY(i))
                if (p != null) { held[id] = p; press(p, e.getX(i), e.getY(i)) }
                else if (fwdId == -1) { fwdId = id; fwdDown = e.eventTime; fwd(e, i, MotionEvent.ACTION_DOWN) }
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) {
                val id = e.getPointerId(i)
                val p = held[id]
                if (p != null) { if (p.type != 0) stick(p, e.getX(i), e.getY(i)) }
                else if (id == fwdId) fwd(e, i, MotionEvent.ACTION_MOVE)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                val p = held.remove(id)
                if (p != null) release(p)
                else if (id == fwdId) { fwd(e, i, MotionEvent.ACTION_UP); fwdId = -1 }
            }
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
        return true
    }

    // ------------------------------------------------------------ chế độ sửa

    private fun editTouch(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragItem = hit(e.x, e.y)
                selected = dragItem
                moved = false
                downX = e.x; downY = e.y
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> dragItem?.let { p ->
                if (!moved && hypot(e.x - downX, e.y - downY) > slop) moved = true
                if (moved) {
                    p.x = (e.x / width).coerceIn(0.03f, 0.97f)
                    p.y = (e.y / height).coerceIn(0.05f, 0.95f)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val p = dragItem
                if (p != null) { if (moved) onChanged?.invoke() else onEdit?.invoke(p) }
                dragItem = null
            }
            MotionEvent.ACTION_CANCEL -> dragItem = null
        }
        return true
    }

    // ------------------------------------------------------------ vẽ

    private fun triangle(c: Canvas, cx: Float, cy: Float, dx: Int, dy: Int, s: Float) {
        tri.reset()
        if (dy != 0) {
            tri.moveTo(cx, cy + dy * s); tri.lineTo(cx - s, cy - dy * s * 0.3f); tri.lineTo(cx + s, cy - dy * s * 0.3f)
        } else {
            tri.moveTo(cx + dx * s, cy); tri.lineTo(cx - dx * s * 0.3f, cy - s); tri.lineTo(cx - dx * s * 0.3f, cy + s)
        }
        tri.close()
        c.drawPath(tri, fill)
    }

    override fun onDraw(c: Canvas) {
        val d = d()
        val a = if (editing) max(opacity, 0.85f) else opacity
        for (p in items) {
            val cx = p.x * width
            val cy = p.y * height
            val r = p.size * d
            line.strokeWidth = 2f * d
            line.pathEffect = null
            if (p.type == 0) {
                fill.color = if (p.down) accent else 0xFF000000.toInt()
                fill.alpha = ((if (p.down) 0.85f else 0.45f) * a * 255).toInt()
                c.drawCircle(cx, cy, r, fill)
                line.color = Color.WHITE
                line.alpha = (a * 255).toInt()
                c.drawCircle(cx, cy, r, line)
                val label = p.label.ifBlank { p.key }
                if (label.isNotEmpty()) {
                    txt.color = Color.WHITE
                    txt.alpha = (min(1f, a + 0.2f) * 255).toInt()
                    txt.textSize = min(r * 0.9f, r * 2.6f / label.length)
                    val fm = txt.fontMetrics
                    c.drawText(label, cx, cy - (fm.ascent + fm.descent) / 2f, txt)
                }
            } else {
                fill.color = 0xFF000000.toInt(); fill.alpha = (0.3f * a * 255).toInt()
                c.drawCircle(cx, cy, r, fill)
                line.color = Color.WHITE; line.alpha = (a * 255).toInt()
                c.drawCircle(cx, cy, r, line)
                fill.color = Color.WHITE; fill.alpha = (0.7f * a * 255).toInt()
                val s = r * 0.1f
                triangle(c, cx, cy - r * 0.8f, 0, -1, s); triangle(c, cx, cy + r * 0.8f, 0, 1, s)
                triangle(c, cx - r * 0.8f, cy, -1, 0, s); triangle(c, cx + r * 0.8f, cy, 1, 0, s)
                fill.color = accent; fill.alpha = ((if (p.act.isEmpty()) 0.55f else 0.9f) * a * 255).toInt()
                c.drawCircle(cx + p.kx, cy + p.ky, r * 0.42f, fill)
            }
            if (editing) {
                // vùng chạm thực tế (chấm nhỏ, mờ)
                line.pathEffect = DashPathEffect(floatArrayOf(2f * d, 5f * d), 0f)
                line.color = Color.WHITE
                line.alpha = if (p === selected) 200 else 90
                line.strokeWidth = 1.5f * d
                c.drawCircle(cx, cy, r * p.hit, line)
                line.pathEffect = DashPathEffect(floatArrayOf(8f * d, 6f * d), 0f)
                line.color = if (p === selected) Color.WHITE else accent
                line.alpha = 255
                line.strokeWidth = (if (p === selected) 3f else 2f) * d
                c.drawCircle(cx, cy, r + 6f * d, line)
            }
        }
    }

    override fun onDetachedFromWindow() { releaseAll(); super.onDetachedFromWindow() }
}
