package com.vtlo.loopz.desktop

import com.vtlo.loopz.ui.Gfx
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.Shape
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** The scene's pictures, loaded from the jar once. */
object Images {
    private val cache = HashMap<String, BufferedImage?>()

    fun get(name: String): BufferedImage? = cache.getOrPut(name) {
        runCatching { Images::class.java.getResourceAsStream("/$name")?.use { ImageIO.read(it) } }.getOrNull()
    }

    fun size(name: String): Pair<Int, Int>? = get(name)?.let { it.width to it.height }
}

/** [Gfx] on Java 2D. */
class AwtGfx(private val g: Graphics2D) : Gfx {
    private class State(val transform: java.awt.geom.AffineTransform, val clip: Shape?, val alpha: Float)
    private val stack = ArrayList<State>()
    private var alpha = 1f
    private var argb = 0xFFFFFFFF.toInt()
    private val fonts = HashMap<Long, Font>()

    private fun font(size: Float, bold: Boolean): Font = fonts.getOrPut((size * 10).toLong() * 2 + (if (bold) 1 else 0)) {
        Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size)
    }

    private fun apply() {
        val a = (((argb ushr 24) / 255f) * alpha).coerceIn(0f, 1f)
        g.color = Color((argb shr 16) and 0xff, (argb shr 8) and 0xff, argb and 0xff, (a * 255f + 0.5f).toInt())
    }

    override fun save() { stack.add(State(g.transform, g.clip, alpha)) }
    override fun restore() { val s = stack.removeAt(stack.size - 1); g.transform = s.transform; g.clip = s.clip; alpha = s.alpha }
    override fun translate(x: Float, y: Float) = g.translate(x.toDouble(), y.toDouble())
    override fun rotate(degrees: Float) = g.rotate(Math.toRadians(degrees.toDouble()))
    override fun scale(s: Float) = g.scale(s.toDouble(), s.toDouble())
    override fun clip(x: Float, y: Float, w: Float, h: Float) = g.clip(Rectangle2D.Float(x, y, w, h))
    override fun color(argb: Int) { this.argb = argb; apply() }
    override fun alpha(a: Float) { alpha *= a; apply() }

    override fun fillRect(x: Float, y: Float, w: Float, h: Float) { apply(); g.fill(Rectangle2D.Float(x, y, w, h)) }
    override fun fillRound(x: Float, y: Float, w: Float, h: Float, r: Float) { apply(); g.fill(RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2)) }
    override fun strokeRound(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float) {
        apply(); g.stroke = BasicStroke(width); g.draw(RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2))
    }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float) {
        apply(); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND); g.draw(Line2D.Float(x1, y1, x2, y2))
    }
    override fun fillCircle(cx: Float, cy: Float, r: Float) { apply(); g.fill(Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2)) }
    override fun strokeCircle(cx: Float, cy: Float, r: Float, width: Float) {
        apply(); g.stroke = BasicStroke(width); g.draw(Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2))
    }
    override fun strokeArc(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float, width: Float) {
        apply(); g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        // Java 2D measures angles counter-clockwise from east; the scene's are clockwise on screen.
        g.draw(Arc2D.Float(cx - r, cy - r, r * 2, r * 2, -startDeg, -sweepDeg, Arc2D.OPEN))
    }
    override fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int) {
        apply(); val p = Path2D.Float(); p.moveTo(xs[0], ys[0]); for (i in 1 until n) p.lineTo(xs[i], ys[i]); p.closePath(); g.fill(p)
    }
    override fun gradientRect(x: Float, y: Float, w: Float, h: Float, topArgb: Int, bottomArgb: Int) {
        g.paint = GradientPaint(x, y, Color(topArgb, true), x, y + h, Color(bottomArgb, true)); g.fill(Rectangle2D.Float(x, y, w, h)); apply()
    }

    override fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, align: Int) {
        apply(); g.font = font(size, bold)
        val w = g.fontMetrics.stringWidth(s)
        g.drawString(s, if (align == 1) x - w / 2f else if (align == 2) x - w else x, y)
    }
    override fun textWidth(s: String, size: Float, bold: Boolean): Float = g.getFontMetrics(font(size, bold)).stringWidth(s).toFloat()

    override fun image(name: String, x: Float, y: Float, w: Float, h: Float, sx: Float, sy: Float, sw: Float, sh: Float) {
        val img = Images.get(name) ?: return
        val x0 = (sx * img.width).toInt().coerceIn(0, img.width - 1); val y0 = (sy * img.height).toInt().coerceIn(0, img.height - 1)
        val x1 = ((sx + sw) * img.width).toInt().coerceIn(x0 + 1, img.width); val y1 = ((sy + sh) * img.height).toInt().coerceIn(y0 + 1, img.height)
        val sub = if (x0 == 0 && y0 == 0 && x1 == img.width && y1 == img.height) img else img.getSubimage(x0, y0, x1 - x0, y1 - y0)
        val old = g.composite
        g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha.coerceIn(0f, 1f))
        val at = java.awt.geom.AffineTransform()
        at.translate(x.toDouble(), y.toDouble()); at.scale(w.toDouble() / sub.width, h.toDouble() / sub.height)
        g.drawImage(sub, at, null)
        g.composite = old
    }
}
