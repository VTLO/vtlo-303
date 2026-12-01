package com.vtlo.desktop.ui

import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The wobble filter, drawn like a rack device's response: the 24 dB low-pass over a logarithmic frequency
 * axis. Three curves: where the LFO closes the filter (orange), where it opens it (pink), and the live one
 * (teal, filled) sweeping between them with the wobble, with its cutoff marked.
 */
class FilterScope(private val engine: AcidEngine) : Widget() {
    override val interactive = false

    private fun baseHz(): Double = 80.0 * (14000.0 / 80.0).pow(engine.get(Param.CUTOFF).toDouble())

    /** Magnitude of the two cascaded 2-pole stages at [f] for cutoff [fc], in dB. */
    private fun db(f: Double, fc: Double, reso: Double): Double {
        val r = f / fc
        val k1 = 1.5 - 1.42 * reso
        val k2 = 1.2
        val a = sqrt((1 - r * r) * (1 - r * r) + (k1 * r) * (k1 * r))
        val b = sqrt((1 - r * r) * (1 - r * r) + (k2 * r) * (k2 * r))
        return -20 * log10(a * b)
    }

    private fun path(fc: Double, reso: Double, px: Float, py: Float, pw: Float, ph: Float, close: Boolean): Path2D.Float {
        val p = Path2D.Float()
        val n = 160
        for (i in 0..n) {
            val f = 20.0 * 1000.0.pow(i / n.toDouble())
            val d = db(f, fc, reso).coerceIn(-48.0, 18.0)
            val xx = px + pw * i / n
            val yy = py + ph * ((18.0 - d) / 66.0).toFloat()
            if (i == 0) p.moveTo(xx, yy) else p.lineTo(xx, yy)
        }
        if (close) {
            p.lineTo(px + pw, py + ph)
            p.lineTo(px, py + ph)
            p.closePath()
        }
        return p
    }

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 3f, Colors.display, Color(0x242424))
        // Grid: 100 Hz, 1 kHz, 10 kHz and 0 dB.
        g.stroke = BasicStroke(1f)
        for ((f, label) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val gx = x + w * (log10(f / 20.0) / 3.0).toFloat()
            g.color = Color(0x242424)
            g.draw(Line2D.Float(gx, y + 2f, gx, y + h - 2f))
            g.textLeft(label, gx + 3f, y + h - 5f, font(8.5f, false), Colors.inkMuted)
        }
        val zero = y + h * (18f / 66f)
        g.color = Color(0x2A2A2A)
        g.draw(Line2D.Float(x + 2f, zero, x + w - 2f, zero))

        val reso = engine.get(Param.RESONANCE).toDouble()
        val depth = engine.get(Param.WOB_DEPTH).toDouble()
        val open = baseHz()
        val closed = (open * 2.0.pow(-depth * 6.0)).coerceAtLeast(12.0)
        val live = open * 2.0.pow(-depth * 6.0 * (1.0 - engine.wobbleOpen))

        val old = g.clip
        g.clip(java.awt.geom.Rectangle2D.Float(x + 1f, y + 1f, w - 2f, h - 2f))
        // Closed (orange) and open (pink): faint fills with a clear edge.
        for ((fc, c) in listOf(closed to Colors.accent, open to Colors.pink)) {
            g.color = Color(c.red, c.green, c.blue, 34)
            g.fill(path(fc, reso, x, y, w, h, true))
            g.color = Color(c.red, c.green, c.blue, 200)
            g.stroke = BasicStroke(1.6f)
            g.draw(path(fc, reso, x, y, w, h, false))
        }
        // Live (teal).
        g.color = Color(Colors.teal.red, Colors.teal.green, Colors.teal.blue, 70)
        g.fill(path(live, reso, x, y, w, h, true))
        g.color = Colors.teal
        g.stroke = BasicStroke(2.2f)
        g.draw(path(live, reso, x, y, w, h, false))
        g.clip = old

        // The cutoff markers: a labelled ring on each curve, like the band handles of a crossover.
        fun marker(fc: Double, c: Color, label: String) {
            val mx = x + w * (log10(fc.coerceIn(20.0, 20000.0) / 20.0) / 3.0).toFloat()
            val my = y + h * ((18.0 - db(fc, fc, reso).coerceIn(-48.0, 18.0)) / 66.0).toFloat()
            g.dot(mx, my, 7.5f, Colors.display)
            g.stroke = BasicStroke(2f)
            g.color = c
            g.draw(Ellipse2D.Float(mx - 7.5f, my - 7.5f, 15f, 15f))
            g.textCentered(label, mx, my + 3.2f, font(8.5f), c)
        }
        marker(closed, Colors.accent, "C")
        marker(open, Colors.pink, "O")
        marker(live, Colors.teal, "~")
        g.textLeft("%d Hz".format(live.toInt().coerceAtLeast(1)), x + 8f, y + 14f, font(10f, false), Colors.teal)
    }
}
