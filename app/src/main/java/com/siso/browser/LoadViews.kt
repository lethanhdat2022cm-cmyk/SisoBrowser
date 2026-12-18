package com.siso.browser

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.LinearInterpolator
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Thanh tải mỏng dưới thanh địa chỉ. Chiếm sẵn 3dp nên trang không bị giật khi bắt đầu tải.
 * Chạy ngay khi bắt đầu điều hướng và tự trườn tới ~88% trong lúc chờ mạng, nên cảm giác nhanh hơn;
 * khi trang xong thì lao nốt tới 100% rồi mờ đi.
 */
class LoadBar(ctx: Context) : View(ctx) {
    var accent = 0xFF6E5BFF.toInt()
        set(v) { field = v; invalidate() }

    private var shown = 0f
    private var real = 0f
    private var creep = 0f
    private var fade = 0f
    private var finishing = false
    private var phase = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1100
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { tick() }
    }

    fun start() {
        if (fade <= 0f || finishing) { shown = 0f; real = 0f; creep = 0f }
        creep = max(creep, 0.12f)
        finishing = false
        fade = 1f
        if (!anim.isRunning) anim.start()
    }

    fun update(pct: Int) {
        if (pct >= 100) { finish(); return }
        if (fade <= 0f || finishing) start()
        real = max(real, pct / 100f)
    }

    fun finish() { if (fade > 0f) finishing = true }

    fun reset() {
        anim.cancel()
        shown = 0f; real = 0f; creep = 0f; fade = 0f; finishing = false
        invalidate()
    }

    private fun tick() {
        phase = anim.animatedFraction
        if (finishing) {
            shown += (1f - shown) * 0.42f
            if (shown > 0.985f) {
                shown = 1f
                fade -= 0.1f
                if (fade <= 0f) { reset(); return }
            }
        } else {
            creep += (0.88f - creep) * 0.022f
            val target = max(real * 0.96f + 0.04f, creep)
            shown += (target - shown) * 0.24f
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        if (fade <= 0f || shown <= 0.001f) return
        val w = width * shown
        val h = height.toFloat()
        val a = (fade * 255).toInt()
        val light = ColorUtils.blendARGB(accent, Color.WHITE, 0.6f)

        p.shader = LinearGradient(0f, 0f, w, 0f,
            intArrayOf(ColorUtils.setAlphaComponent(accent, 0), accent, light), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        p.alpha = a
        c.drawRect(0f, 0f, w, h, p)

        // vệt sáng chạy dọc thanh
        val bw = max(w * 0.3f, 90f)
        val bx = (phase * 1.5f - 0.25f) * w
        p.shader = LinearGradient(bx - bw, 0f, bx + bw, 0f,
            intArrayOf(0x00FFFFFF, 0x99FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        p.alpha = a
        c.save(); c.clipRect(0f, 0f, w, h); c.drawRect(0f, 0f, w, h, p); c.restore()

        // đầu thanh phát sáng
        p.shader = RadialGradient(w, h / 2f, h * 5f,
            intArrayOf(ColorUtils.setAlphaComponent(light, 235), ColorUtils.setAlphaComponent(accent, 0)), null, Shader.TileMode.CLAMP)
        p.alpha = a
        c.drawCircle(w, h / 2f, h * 5f, p)
        p.shader = null
    }
}

/**
 * Màn chờ có logo sói Siso Store: vòng sáng quay quanh logo, logo thở nhẹ và có vệt sáng lướt qua.
 * Chỉ hiện khi trang mở từ thanh địa chỉ mà sau ~0,3 giây vẫn chưa có hình, nên trang tải nhanh sẽ không thấy nó.
 */
class LoaderView(ctx: Context, private val mask: Bitmap) : View(ctx) {
    var accent = 0xFF6E5BFF.toInt()
    var dark = false

    private var t = 0f
    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 1500
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { t = it.animatedFraction; invalidate() }
    }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bmp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }
    private val shine = Paint(Paint.ANTI_ALIAS_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP) }
    private val src = Rect(0, 0, mask.width, mask.height)
    private val dst = RectF()
    private val oval = RectF()

    init { visibility = GONE; alpha = 0f }

    fun show() {
        if (visibility == VISIBLE && alpha >= 1f) return
        animate().cancel()
        visibility = VISIBLE
        if (!anim.isRunning) anim.start()
        animate().alpha(1f).setDuration(160).start()
    }

    fun hide() {
        if (visibility != VISIBLE) return
        animate().cancel()
        animate().alpha(0f).setDuration(200).withEndAction { visibility = GONE; anim.cancel() }.start()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(if (dark) 0xF20E1220.toInt() else 0xF2F2F4F8.toInt())
        val d = resources.displayMetrics.density
        val cx = w / 2f; val cy = h / 2f
        val size = 84f * d * (0.965f + 0.035f * sin(t * 2 * PI).toFloat())
        val light = ColorUtils.blendARGB(accent, Color.WHITE, 0.55f)

        // vòng sáng quay, đuôi mờ dần
        val r = 66f * d
        oval.set(cx - r, cy - r, cx + r, cy + r)
        ring.strokeWidth = 2.5f * d
        ring.shader = SweepGradient(cx, cy, intArrayOf(ColorUtils.setAlphaComponent(accent, 0), accent, light), floatArrayOf(0f, 0.7f, 0.75f))
        c.save()
        c.rotate(t * 360f, cx, cy)
        c.drawArc(oval, 0f, 270f, false, ring)
        dot.color = light
        c.drawCircle(cx, cy - r, 3.6f * d, dot)
        c.restore()

        // logo: tô gradient theo mặt nạ, rồi quét vệt sáng
        dst.set(cx - size / 2, cy - size / 2, cx + size / 2, cy + size / 2)
        val base = if (dark) 0xFFE8ECF5.toInt() else 0xFF1B2236.toInt()
        val layer = c.saveLayer(dst, null)
        c.drawBitmap(mask, src, dst, bmp)
        fill.shader = LinearGradient(dst.left, dst.top, dst.right, dst.bottom, base, accent, Shader.TileMode.CLAMP)
        c.drawRect(dst, fill)
        val sx = dst.left + (t * 1.6f - 0.3f) * size
        shine.shader = LinearGradient(sx - size * 0.25f, dst.top, sx + size * 0.25f, dst.bottom,
            intArrayOf(0x00FFFFFF, 0xB3FFFFFF.toInt(), 0x00FFFFFF), null, Shader.TileMode.CLAMP)
        c.drawRect(dst, shine)
        c.restoreToCount(layer)
    }

    override fun onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow() }
}
