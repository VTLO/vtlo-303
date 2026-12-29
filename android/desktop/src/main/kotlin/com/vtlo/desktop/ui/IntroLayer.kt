package com.vtlo.desktop.ui

import com.vtlo.intro.Intro
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import javax.imageio.ImageIO

/** Draws the opening animation ([Intro]) over the whole window. */
class IntroLayer {
    private val picture = Intro.picture().use { ImageIO.read(it) }
    private val texels = picture.getRGB(0, 0, picture.width, picture.height, null, 0, picture.width)
    private var start = 0L
    private var offset = 0f

    /** Seconds since the first frame. */
    var time: Float
        get() = if (start == 0L) 0f else (System.nanoTime() - start) / 1e9f + offset
        set(v) { start = System.nanoTime(); offset = v }

    val done get() = time >= Intro.DURATION

    fun skip() { if (time < Intro.SKIP_TO) time = Intro.SKIP_TO }

    fun paint(g0: Graphics2D, width: Int, height: Int) {
        if (start == 0L) start = System.nanoTime()
        val t = time
        val w = width.toFloat(); val h = height.toFloat()
        val g = g0.create() as Graphics2D
        val fade = Intro.overlayAlpha(t)
        fun composite(a: Float) { g.composite = AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (a * fade).coerceIn(0f, 1f)) }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        composite(1f)
        g.color = Color(0x070707)
        g.fillRect(0, 0, width, height)
        Intro.diagrams(t, w, h, object : Intro.Pen {
            override fun line(points: FloatArray, color: Int, width: Float) {
                g.color = Color(color, true)
                g.stroke = BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.draw(path(points))
            }

            override fun dot(x: Float, y: Float, radius: Float, color: Int) {
                g.color = Color(color, true)
                g.fill(Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2))
            }

            override fun text(s: String, x: Float, y: Float, size: Float, color: Int) {
                g.color = Color(color, true)
                g.font = Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size)
                g.drawString(s, x, y)
            }
        })
        // The pieces are rasterised here: thousands of textured triangles are too slow through Java2D.
        val layer = canvasFor(width, height)
        val pixels = (layer.raster.dataBuffer as DataBufferInt).data
        pixels.fill(0)
        val lg = layer.createGraphics()
        lg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        lg.stroke = BasicStroke(min(w, h) / 600f)
        for (piece in Intro.pieces(t, w, h)) {
            val a = (piece.alpha * 255).toInt()
            for (tri in piece.triangles) fill(pixels, width, height, tri, a)
            lg.color = Color(255, 161, 46, (130 * piece.alpha).toInt())
            piece.outline.forEach { lg.draw(path(it)) }
        }
        lg.dispose()
        composite(1f)
        g.drawImage(layer, 0, 0, null)
        g.dispose()
    }

    private var layer: BufferedImage? = null

    private fun canvasFor(width: Int, height: Int) = layer?.takeIf { it.width == width && it.height == height }
        ?: BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).also { layer = it }

    /** One textured, shaded triangle, sampled at pixel centres. */
    private fun fill(out: IntArray, width: Int, height: Int, tri: Intro.Triangle, alpha: Int) {
        val p = tri.xy
        val area = (p[2] - p[0]) * (p[5] - p[1]) - (p[4] - p[0]) * (p[3] - p[1])
        if (kotlin.math.abs(area) < 0.5f) return
        val x0 = kotlin.math.floor(minOf(p[0], p[2], p[4])).toInt().coerceAtLeast(0)
        val x1 = kotlin.math.ceil(maxOf(p[0], p[2], p[4])).toInt().coerceAtMost(width - 1)
        val y0 = kotlin.math.floor(minOf(p[1], p[3], p[5])).toInt().coerceAtLeast(0)
        val y1 = kotlin.math.ceil(maxOf(p[1], p[3], p[5])).toInt().coerceAtMost(height - 1)
        val size = picture.width
        val sheen = tri.light * tri.light * 0.13f
        val gain = ((1 - (1 - tri.light) * 0.85f) * (1 - sheen) * 256).toInt()
        val lift = (sheen * 255).toInt()
        val inv = 1f / area
        for (y in y0..y1) {
            val py = y + 0.5f
            for (x in x0..x1) {
                val px = x + 0.5f
                val b = ((px - p[0]) * (p[5] - p[1]) - (p[4] - p[0]) * (py - p[1])) * inv
                val c = ((p[2] - p[0]) * (py - p[1]) - (px - p[0]) * (p[3] - p[1])) * inv
                // A hair of slack on every edge closes the joins between triangles.
                if (b < -0.01f || c < -0.01f || b + c > 1.01f) continue
                val u = tri.uv[0] + b * (tri.uv[2] - tri.uv[0]) + c * (tri.uv[4] - tri.uv[0])
                val v = tri.uv[1] + b * (tri.uv[3] - tri.uv[1]) + c * (tri.uv[5] - tri.uv[1])
                val rgb = texels[(v * (size - 1)).toInt().coerceIn(0, size - 1) * size + (u * (size - 1)).toInt().coerceIn(0, size - 1)]
                val r = ((((rgb shr 16) and 255) * gain) shr 8) + lift
                val gr = ((((rgb shr 8) and 255) * gain) shr 8) + lift
                val bl = (((rgb and 255) * gain) shr 8) + lift
                out[y * width + x] = (alpha shl 24) or (r.coerceAtMost(255) shl 16) or (gr.coerceAtMost(255) shl 8) or bl.coerceAtMost(255)
            }
        }
    }

    private fun min(a: Float, b: Float) = kotlin.math.min(a, b)

    private fun path(p: FloatArray, closed: Boolean = false) = Path2D.Float().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        if (closed) closePath()
    }
}
