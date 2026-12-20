package com.siso.browser

import android.animation.ValueAnimator
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Các hiệu ứng hình ảnh của bảng điều khiển game: sparkline, đồng hồ kim, viền nhiệt, vệt quét, khung ảnh chụp. */
internal object GameFx {

    /** Rung nhẹ (xong việc dọn RAM). Không cần quyền nào ngoài VIBRATE. */
    @Suppress("DEPRECATION")
    fun buzz(c: Context) {
        try {
            val v: Vibrator? = if (Build.VERSION.SDK_INT >= 31) {
                (c.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (v == null || !v.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 28, 50, 38), -1))
            else v.vibrate(60L)
        } catch (e: Throwable) { }
    }

    /** Vẽ khung HUD kiểu game (4 góc vuông + nhãn SISO) lên ảnh chụp. Trả về chính bitmap đã vẽ. */
    fun frame(src: Bitmap, accent: Int): Bitmap {
        val w = src.width.toFloat(); val h = src.height.toFloat()
        val m = minOf(w, h)
        val c = Canvas(src)
        val inset = m * 0.025f
        val len = m * 0.07f
        val th = (m * 0.005f).coerceAtLeast(2f)
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = th * 3.2f; color = accent; alpha = 70; strokeCap = Paint.Cap.SQUARE
        }
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = th; color = accent; strokeCap = Paint.Cap.SQUARE
        }
        val p = Path()
        fun corner(cx: Float, cy: Float, dx: Float, dy: Float) {
            p.reset()
            p.moveTo(cx + dx * len, cy); p.lineTo(cx, cy); p.lineTo(cx, cy + dy * len)
            c.drawPath(p, glow); c.drawPath(p, line)
        }
        corner(inset, inset, 1f, 1f)
        corner(w - inset, inset, -1f, 1f)
        corner(inset, h - inset, 1f, -1f)
        corner(w - inset, h - inset, -1f, -1f)

        // nhãn SISO nhỏ ở góc dưới bên phải, vát hai góc cho hợp phong cách HUD
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = m * 0.032f; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.12f
        }
        val label = "SISO"
        val tw = tp.measureText(label)
        val padX = m * 0.016f; val padY = m * 0.009f
        val bh = tp.textSize + padY * 2
        val right = w - inset - len - m * 0.012f
        val bottom = h - inset
        val bx = right - tw - padX * 2
        val by = bottom - bh
        val cut = bh * 0.35f
        val bp = Path().apply {
            moveTo(bx + cut, by); lineTo(bx + tw + padX * 2, by); lineTo(bx + tw + padX * 2, bottom - cut)
            lineTo(bx + tw + padX * 2 - cut, bottom); lineTo(bx, bottom); lineTo(bx, by + cut); close()
        }
        c.drawPath(bp, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0B1020.toInt() })
        c.drawPath(bp, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = th * 0.7f; color = accent })
        c.drawText(label, bx + padX, bottom - padY - tp.descent(), tp)
        return src
    }

    /** Lưu ảnh vào thư viện (Pictures/Siso). Chỉ dùng được từ Android 10 trở lên. */
    fun saveToGallery(c: Context, bmp: Bitmap): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val name = "Siso_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".png"
            val cv = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Siso")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = c.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv) ?: return false
            c.contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
            cv.clear(); cv.put(MediaStore.Images.Media.IS_PENDING, 0)
            c.contentResolver.update(uri, cv, null, null)
            true
        } catch (e: Throwable) { false }
    }
}

private fun View.dpf(v: Float) = v * resources.displayMetrics.density

/** Ô thông số có đường sparkline chạy phía sau: nhãn + giá trị hiện tại, vài chục mẫu gần nhất. */
internal class SparkCell(c: Context, private val label: String, private val maxV: Float, private val lineColor: Int) : View(c) {
    private val n = 36
    private val buf = FloatArray(n)
    private var cnt = 0
    private var cur = "--"
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dpf(1.4f); color = lineColor
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val lb = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB8C2E0.toInt(); textSize = dpf(8f); typeface = Typeface.MONOSPACE
    }
    private val tv = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = dpf(8.5f); typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val path = Path()
    private val fp = Path()
    private var shaderH = -1f
    var lite = false
        set(v) { if (field != v) { field = v; line.isAntiAlias = !v; lb.isAntiAlias = !v; tv.isAntiAlias = !v; invalidate() } }

    fun push(v: Float, text: String) {
        if (cnt < n) { buf[cnt++] = v } else { System.arraycopy(buf, 1, buf, 0, n - 1); buf[n - 1] = v }
        cur = text
        invalidate()
    }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(dpf(46f).toInt(), dpf(28f).toInt())
    }

    override fun onDraw(cv: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val top = dpf(13f); val bot = h - dpf(2f)
        if (cnt >= 2) {
            val step = w / (n - 1)
            val x0 = w - (cnt - 1) * step
            path.reset(); fp.reset()
            for (i in 0 until cnt) {
                val x = x0 + i * step
                val y = bot - (buf[i] / maxV).coerceIn(0f, 1f) * (bot - top)
                if (i == 0) { path.moveTo(x, y); fp.moveTo(x, bot); fp.lineTo(x, y) } else { path.lineTo(x, y); fp.lineTo(x, y) }
            }
            fp.lineTo(w, bot); fp.close()
            if (!lite && (fill.shader == null || shaderH != h)) {   // shader chỉ phụ thuộc chiều cao: không tạo lại mỗi lần vẽ
                fill.shader = LinearGradient(0f, top, 0f, bot, (lineColor and 0xFFFFFF) or 0x55000000, lineColor and 0xFFFFFF, Shader.TileMode.CLAMP)
                shaderH = h
            }
            if (!lite) cv.drawPath(fp, fill)   // chế độ nhẹ: bỏ vùng tô gradient, chỉ vẽ đường
            cv.drawPath(path, line)
        }
        val y = dpf(9f)
        cv.drawText(label, 0f, y, lb)
        cv.drawText(cur, lb.measureText(label) + dpf(2f), y, tv)
    }
}

/** Đồng hồ kim cho Ping: cung xanh → vàng → đỏ, kim chạy mượt tới giá trị mới. */
internal class PingGauge(c: Context, private val maxV: Float = 200f) : View(c) {
    private var shown = 0f
    private var target = -1
    private var anim: ValueAnimator? = null
    var lite = false
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpf(3f); strokeCap = Paint.Cap.BUTT }
    private val needle = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dpf(1.6f); strokeCap = Paint.Cap.ROUND; color = Color.WHITE }
    private val hub = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = dpf(7.5f); textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    }
    private val rect = RectF()

    /** ms = null khi chưa đo được. */
    fun set(ms: Int?) {
        val t = ms ?: -1
        if (t == target) return
        target = t
        val to = if (t < 0) 0f else t.toFloat().coerceIn(0f, maxV)
        anim?.cancel()
        if (lite) { shown = to; invalidate(); return }   // chế độ nhẹ: kim nhảy thẳng tới giá trị, không chạy hoạt ảnh
        anim = ValueAnimator.ofFloat(shown, to).apply {
            duration = 450L; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
        invalidate()
    }

    override fun onDetachedFromWindow() { anim?.cancel(); super.onDetachedFromWindow() }

    override fun onMeasure(wSpec: Int, hSpec: Int) {
        setMeasuredDimension(dpf(32f).toInt(), dpf(28f).toInt())
    }

    override fun onDraw(cv: Canvas) {
        val cx = width / 2f
        val r = dpf(12.5f)
        val cy = dpf(17f)
        rect.set(cx - r, cy - r, cx + r, cy + r)
        val segs = floatArrayOf(0f, 0.35f, 0.7f, 1f)
        val cols = intArrayOf(0xFF00E676.toInt(), 0xFFFFD60A.toInt(), 0xFFFF3B30.toInt())
        for (i in 0 until 3) {
            arc.color = cols[i]
            cv.drawArc(rect, 180f + segs[i] * 180f, (segs[i + 1] - segs[i]) * 180f - 1.5f, false, arc)
        }
        val ang = Math.toRadians((180f + (shown / maxV) * 180f).toDouble())
        val nl = r - dpf(2f)
        cv.drawLine(cx, cy, cx + (Math.cos(ang) * nl).toFloat(), cy + (Math.sin(ang) * nl).toFloat(), needle)
        cv.drawCircle(cx, cy, dpf(2f), hub)
        cv.drawText(if (target < 0) "--" else target.toString(), cx, height - dpf(1.5f), tp)
    }
}

/** Viền mảnh quanh mép màn hình, đổi màu theo độ nóng của máy (0 = mát, 1 = rất nóng). Không nhận cảm ứng. */
internal class HeatFrame(c: Context) : View(c) {
    private var shown = 0f
    private var goal = 0f
    private var pulse = 1f
    private var move: ValueAnimator? = null
    private var beat: ValueAnimator? = null
    private var qPulse = -1
    private var qShown = -1
    var lite = false
    private val thick = dpf(2.5f)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = thick }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = thick * 3f }
    private val hsv = floatArrayOf(140f, 0.9f, 1f)

    fun setHeat(level: Float) {
        val g = level.coerceIn(0f, 1f)
        if (Math.abs(g - goal) < 0.01f) return
        goal = g
        move?.cancel()
        if (lite) {   // chế độ nhẹ: đổi màu ngay, không nhấp nháy, không vòng sáng
            shown = g; beat?.cancel(); beat = null; pulse = 1f; invalidate(); return
        }
        move = ValueAnimator.ofFloat(shown, goal).apply {
            duration = 900L
            addUpdateListener {
                shown = it.animatedValue as Float
                val q = (shown * 60f).toInt()   // viền toàn màn hình: chỉ vẽ lại khi màu đổi đủ để thấy
                if (q != qShown) { qShown = q; invalidate() }
            }
            start()
        }
        // quá nóng thì viền nhấp nháy
        if (goal > 0.85f) {
            if (beat == null) beat = ValueAnimator.ofFloat(0.45f, 1f).apply {
                duration = 650L; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    pulse = it.animatedValue as Float
                    val q = (pulse * 10f).toInt()   // ~12 lần/giây thay vì 60, đủ mượt cho nhấp nháy mà không đốt GPU lúc đang chơi
                    if (q != qPulse) { qPulse = q; invalidate() }
                }
                start()
            }
        } else { beat?.cancel(); beat = null; pulse = 1f }
    }

    override fun onDetachedFromWindow() { move?.cancel(); beat?.cancel(); beat = null; super.onDetachedFromWindow() }

    override fun onDraw(cv: Canvas) {
        hsv[0] = 140f * (1f - shown)   // xanh mát → vàng → đỏ
        val col = Color.HSVToColor(hsv)
        val a = (if (shown > 0.85f) 230 * pulse else 190f).toInt()
        line.color = col; line.alpha = a
        glow.color = col; glow.alpha = a / 4
        val half = thick * 1.6f
        if (!lite) cv.drawRect(half, half, width - half, height - half, glow)
        cv.drawRect(thick / 2f, thick / 2f, width - thick / 2f, height - thick / 2f, line)
    }
}

/** Vệt sáng quét ngang màn hình một lần rồi tự báo kết thúc. Không nhận cảm ứng. */
internal class SweepView(c: Context, private val accent: Int) : View(c) {
    private var pos = 0f
    private var anim: ValueAnimator? = null
    private val paint = Paint()
    private var band = 0f

    fun start(onEnd: () -> Unit) {
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 800L; interpolator = DecelerateInterpolator(1.2f)
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) { onEnd() }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() { anim?.removeAllListeners(); anim?.cancel(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        band = w * 0.32f
        val rgb = accent and 0xFFFFFF
        paint.shader = LinearGradient(
            0f, 0f, band, 0f,
            intArrayOf(rgb, rgb or 0x66000000, 0xCCFFFFFF.toInt(), rgb or 0x66000000, rgb),
            floatArrayOf(0f, 0.3f, 0.55f, 0.8f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(cv: Canvas) {
        val x = -band + pos * (width + band)
        cv.save(); cv.translate(x, 0f)
        cv.drawRect(0f, 0f, band, height.toFloat(), paint)
        cv.restore()
    }
}
