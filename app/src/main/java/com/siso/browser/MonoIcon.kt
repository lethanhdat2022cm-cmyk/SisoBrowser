package com.siso.browser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build

/** Biến icon gốc của app thành icon nét đen trên ô trắng (xử lý ngay trên máy). */
object MonoIcon {
    private const val S = 192
    private const val INK = 0xFF111111.toInt()

    fun of(c: Context, src: Drawable): Drawable = try {
        val glyph = monochrome(src) ?: outline(src)
        val out = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.color = Color.WHITE
        cv.drawRoundRect(RectF(0f, 0f, S.toFloat(), S.toFloat()), S * .24f, S * .24f, p)
        cv.drawBitmap(glyph, null, RectF(S * .14f, S * .14f, S * .86f, S * .86f), p)
        BitmapDrawable(c.resources, out)
    } catch (e: Throwable) { src }

    private fun render(d: Drawable, grow: Float): Bitmap {
        val bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        val e = (S * grow).toInt()
        val old = d.copyBounds()
        d.setBounds(-e, -e, S + e, S + e)
        d.draw(Canvas(bm))
        d.bounds = old
        return bm
    }

    /** Lớp đơn sắc do chính app cung cấp (Android 13 trở lên). */
    private fun monochrome(d: Drawable): Bitmap? {
        if (Build.VERSION.SDK_INT < 33 || d !is AdaptiveIconDrawable) return null
        val m = d.monochrome?.mutate() ?: return null
        m.setTint(INK)
        return render(m, .25f)
    }

    /** Không có lớp đơn sắc: dò viền hình để vẽ thành nét. */
    private fun outline(d: Drawable): Bitmap {
        if (Build.VERSION.SDK_INT >= 26 && d is AdaptiveIconDrawable) {
            val fg = d.foreground
            if (fg != null) {
                val (bm, n) = edges(render(fg, .25f))
                if (n > S * 2) return bm          // lớp trước đủ chi tiết
            }
        }
        return edges(render(d, 0f)).first
    }

    private fun edges(src: Bitmap): Pair<Bitmap, Int> {
        val px = IntArray(S * S)
        src.getPixels(px, 0, S, 0, 0, S, S)
        // kênh màu nhân alpha + alpha, để cả viền trong suốt lẫn ranh giới màu đều được bắt
        val ch = Array(4) { IntArray(S * S) }
        for (i in px.indices) {
            val a = px[i] ushr 24
            ch[0][i] = ((px[i] shr 16) and 255) * a / 255
            ch[1][i] = ((px[i] shr 8) and 255) * a / 255
            ch[2][i] = (px[i] and 255) * a / 255
            ch[3][i] = a
        }
        val mag = IntArray(S * S)
        for (y in 0 until S) for (x in 0 until S) {
            var best = 0
            for (k in ch) {
                fun v(dx: Int, dy: Int): Int {
                    val xx = x + dx; val yy = y + dy
                    return if (xx < 0 || yy < 0 || xx >= S || yy >= S) 0 else k[yy * S + xx]
                }
                val gx = v(1, -1) + 2 * v(1, 0) + v(1, 1) - v(-1, -1) - 2 * v(-1, 0) - v(-1, 1)
                val gy = v(-1, 1) + 2 * v(0, 1) + v(1, 1) - v(-1, -1) - 2 * v(0, -1) - v(1, -1)
                best = maxOf(best, Math.abs(gx) + Math.abs(gy))
            }
            mag[y * S + x] = ((best - 90) * 2).coerceIn(0, 255)
        }
        var count = 0
        val res = IntArray(S * S)
        for (y in 0 until S) for (x in 0 until S) {
            var a = 0                              // làm nét dày hơn một chút
            for (dy in -1..1) for (dx in -1..1) {
                val xx = x + dx; val yy = y + dy
                if (xx in 0 until S && yy in 0 until S) a = maxOf(a, mag[yy * S + xx])
            }
            if (a > 128) count++
            res[y * S + x] = (a shl 24) or (INK and 0xFFFFFF)
        }
        val bm = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888)
        bm.setPixels(res, 0, S, 0, 0, S, S)
        return bm to count
    }
}
