package com.vtlo.loopz

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.vtlo.loopz.ui.Gfx

/** The scene's pictures, decoded once from the app's resources. */
object Pictures {
    private val cache = HashMap<String, Bitmap?>()

    fun get(name: String): Bitmap? = cache.getOrPut(name) {
        runCatching { Pictures::class.java.classLoader!!.getResourceAsStream(name)?.use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    fun size(name: String): Pair<Int, Int>? = get(name)?.let { it.width to it.height }
}

/** [Gfx] on an Android Canvas. */
class AndroidGfx(private val c: Canvas) : Gfx {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val img = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val saves = ArrayList<Float>()
    private var argb = -1
    private var alpha = 1f
    private val src = Rect()
    private val m = Matrix()

    private fun col(): Int { val a = (((argb ushr 24) / 255f) * alpha).coerceIn(0f, 1f); return ((a * 255f + 0.5f).toInt() shl 24) or (argb and 0xFFFFFF) }

    override fun save() { saves.add(alpha); c.save() }
    override fun restore() { alpha = saves.removeAt(saves.size - 1); c.restore() }
    override fun translate(x: Float, y: Float) = c.translate(x, y)
    override fun rotate(degrees: Float) = c.rotate(degrees)
    override fun scale(s: Float) = c.scale(s, s)
    override fun clip(x: Float, y: Float, w: Float, h: Float) { c.clipRect(x, y, x + w, y + h) }
    override fun color(argb: Int) { this.argb = argb }
    override fun alpha(a: Float) { alpha *= a }

    override fun fillRect(x: Float, y: Float, w: Float, h: Float) { fill.shader = null; fill.color = col(); c.drawRect(x, y, x + w, y + h, fill) }
    override fun fillRound(x: Float, y: Float, w: Float, h: Float, r: Float) { fill.shader = null; fill.color = col(); rect.set(x, y, x + w, y + h); c.drawRoundRect(rect, r, r, fill) }
    override fun strokeRound(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float) { stroke.color = col(); stroke.strokeWidth = width; rect.set(x, y, x + w, y + h); c.drawRoundRect(rect, r, r, stroke) }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float) { stroke.color = col(); stroke.strokeWidth = width; c.drawLine(x1, y1, x2, y2, stroke) }
    override fun fillCircle(cx: Float, cy: Float, r: Float) { fill.shader = null; fill.color = col(); c.drawCircle(cx, cy, r, fill) }
    override fun strokeCircle(cx: Float, cy: Float, r: Float, width: Float) { stroke.color = col(); stroke.strokeWidth = width; c.drawCircle(cx, cy, r, stroke) }
    override fun strokeArc(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float, width: Float) {
        stroke.color = col(); stroke.strokeWidth = width; rect.set(cx - r, cy - r, cx + r, cy + r); c.drawArc(rect, startDeg, sweepDeg, false, stroke)
    }
    override fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int) {
        path.reset(); path.moveTo(xs[0], ys[0]); for (i in 1 until n) path.lineTo(xs[i], ys[i]); path.close()
        fill.shader = null; fill.color = col(); c.drawPath(path, fill)
    }
    override fun gradientRect(x: Float, y: Float, w: Float, h: Float, topArgb: Int, bottomArgb: Int) {
        fill.shader = LinearGradient(x, y, x, y + h, topArgb, bottomArgb, Shader.TileMode.CLAMP); c.drawRect(x, y, x + w, y + h, fill); fill.shader = null
    }

    override fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, align: Int) {
        text.color = col(); text.textSize = size; text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textAlign = when (align) { 1 -> Paint.Align.CENTER; 2 -> Paint.Align.RIGHT; else -> Paint.Align.LEFT }
        c.drawText(s, x, y, text)
    }
    override fun textWidth(s: String, size: Float, bold: Boolean): Float { text.textSize = size; text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; return text.measureText(s) }

    override fun image(name: String, x: Float, y: Float, w: Float, h: Float, sx: Float, sy: Float, sw: Float, sh: Float) {
        val b = Pictures.get(name) ?: return
        val x0 = (sx * b.width).toInt().coerceIn(0, b.width - 1); val y0 = (sy * b.height).toInt().coerceIn(0, b.height - 1)
        val x1 = ((sx + sw) * b.width).toInt().coerceIn(x0 + 1, b.width); val y1 = ((sy + sh) * b.height).toInt().coerceIn(y0 + 1, b.height)
        src.set(x0, y0, x1, y1)
        img.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
        rect.set(x, y, x + w, y + h)
        c.drawBitmap(b, src, rect, img)
    }
}
