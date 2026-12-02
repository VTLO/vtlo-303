package com.vtlo.desktop.ui

import com.vtlo.acid303.StudioEngine
import com.vtlo.viz.SpectrumAnalyzer
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.geom.Path2D
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * The live visualiser along the bottom of every page: master level meters, a spectrum (the whole mix filled,
 * the page's own instrument outlined), an oscilloscope of that instrument and the rhythm (beats, bar, 16 steps).
 * [part] is the index of the instrument the page plays, or -1 for the FX page (the whole mix).
 */
class VizBar(private val engine: StudioEngine, sampleRate: Int, private val part: () -> Int, private val playing: () -> Boolean) : Widget() {
    override val interactive = false

    private val master = SpectrumAnalyzer(sampleRate, bands = 56)
    private val solo = SpectrumAnalyzer(sampleRate, bands = 56)
    private val wave = FloatArray(1024)
    private var lastUpdate = 0L
    private var holdL = 0f
    private var holdR = 0f
    private var holdUntil = 0L

    private fun update() {
        val now = System.nanoTime()
        if (now - lastUpdate < 12_000_000L) return
        lastUpdate = now
        master.update(engine.masterTap)
        val p = part()
        if (p in engine.parts.indices) solo.update(engine.parts[p].tap) else solo.levels.fill(0f).also { solo.peaks.fill(0f) }
        val l = engine.masterPeakL
        val r = engine.masterPeakR
        if (l >= holdL || r >= holdR || now > holdUntil) {
            if (l >= holdL) holdL = l
            if (r >= holdR) holdR = r
            if (l >= holdL || r >= holdR) holdUntil = now + 1_200_000_000L
        }
        if (now > holdUntil) { holdL = l; holdR = r }
    }

    private fun frac(v: Float): Float {
        val db = if (v <= 1e-5f) -96.0 else 20 * Math.log10(v.toDouble())
        return ((db + 54) / 54).coerceIn(0.0, 1.0).toFloat()
    }

    private fun level(f: Float) = if (f > 0.94f) Colors.pink else if (f > 0.78f) Colors.yellow else Colors.teal

    override fun paint(g: Graphics2D) {
        update()
        val oldStroke = g.stroke
        // Four cards: LEVEL, SPECTRUM, SCOPE, RHYTHM.
        val gap = 6f
        val wLevel = 84f
        val wSpec = 396f
        val wScope = 232f
        val wRhythm = w - wLevel - wSpec - wScope - gap * 3
        var cx = x
        card(g, cx, wLevel, "LEVEL"); levelCard(g, cx, wLevel); cx += wLevel + gap
        card(g, cx, wSpec, "SPECTRUM"); spectrumCard(g, cx, wSpec); cx += wSpec + gap
        card(g, cx, wScope, if (part() >= 0) "SCOPE  " + StudioWindow.PART_NAMES[part()] else "SCOPE  MIX"); scopeCard(g, cx, wScope); cx += wScope + gap
        card(g, cx, wRhythm, "RHYTHM"); rhythmCard(g, cx, wRhythm)
        g.stroke = oldStroke
    }

    private fun card(g: Graphics2D, cx: Float, cw: Float, title: String) {
        g.roundRect(cx, y, cw, h, 5f, Color(0x1C1C1C), Color(0x333333))
        g.textLeft(title, cx + 7f, y + 11f, font(8f), Colors.inkMuted)
    }

    // ── Level: two vertical stereo meters with peak hold and a dB scale ──
    private fun levelCard(g: Graphics2D, cx: Float, cw: Float) {
        val top = y + 16f
        val bh = h - 22f
        val bw = 14f
        val xs = floatArrayOf(cx + 10f, cx + 10f + bw + 4f)
        val values = floatArrayOf(engine.masterPeakL, engine.masterPeakR)
        val holds = floatArrayOf(holdL, holdR)
        for (i in 0..1) {
            g.roundRect(xs[i], top, bw, bh, 2f, Color(0x111111))
            val f = frac(values[i])
            val segs = 18
            val sh = bh / segs
            for (s in 0 until segs) {
                if ((s + 1f) / segs > f) break
                val sf = (s + 1f) / segs
                g.color = level(sf)
                g.fill(java.awt.geom.Rectangle2D.Float(xs[i] + 1.5f, top + bh - (s + 1) * sh + 0.8f, bw - 3f, sh - 1.4f))
            }
            val hf = frac(holds[i])
            if (hf > 0.02f) {
                g.color = Colors.ink
                g.fill(java.awt.geom.Rectangle2D.Float(xs[i] + 1.5f, top + bh * (1f - hf) - 0.5f, bw - 3f, 1.6f))
            }
        }
        // Scale: 0, -6, -12, -24, -48 dB.
        val sx = xs[1] + bw + 5f
        for (db in intArrayOf(0, -12, -24, -48)) {
            val f = ((db + 54) / 54f)
            g.textLeft(if (db == 0) "0" else "$db", sx, top + bh * (1f - f) + 3f, font(7f, false), Colors.inkMuted)
        }
    }

    // ── Spectrum: filled mix in teal, the page's instrument outlined in orange, peak caps ──
    private fun spectrumCard(g: Graphics2D, cx: Float, cw: Float) {
        val px = cx + 8f
        val pw = cw - 16f
        val top = y + 16f
        val ph = h - 30f
        g.roundRect(px, top, pw, ph, 3f, Color(0x111111))
        // Frequency grid and labels.
        for ((hz, label) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val gx = px + (master.axis(hz) * pw).toFloat()
            g.color = Color(0x2B2B2B)
            g.fill(java.awt.geom.Rectangle2D.Float(gx, top, 1f, ph))
            g.textLeft(label, gx + 2f, y + h - 4f, font(7f, false), Colors.inkMuted)
        }
        val n = master.bands
        val bw = pw / n
        g.paint = GradientPaint(0f, top, Colors.teal, 0f, top + ph, Color(0x0E4B50))
        for (b in 0 until n) {
            val v = master.levels[b]
            if (v > 0.01f) g.fill(java.awt.geom.Rectangle2D.Float(px + b * bw + 0.5f, top + ph * (1f - v), bw - 1f, ph * v))
        }
        g.paint = null
        g.color = Color(0xB8F3F7)
        for (b in 0 until n) {
            val v = master.peaks[b]
            if (v > 0.03f) g.fill(java.awt.geom.Rectangle2D.Float(px + b * bw + 0.5f, top + ph * (1f - v) - 1f, bw - 1f, 1.4f))
        }
        if (part() >= 0) {
            val path = Path2D.Float()
            for (b in 0 until n) {
                val xx = px + (b + 0.5f) * bw
                val yy = top + ph * (1f - solo.levels[b])
                if (b == 0) path.moveTo(xx, yy) else path.lineTo(xx, yy)
            }
            g.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.color = Colors.accent
            g.draw(path)
        }
    }

    // ── Scope: the last ~23 ms of the page's instrument (or the mix), triggered on a rising zero crossing ──
    private fun scopeCard(g: Graphics2D, cx: Float, cw: Float) {
        val px = cx + 8f
        val pw = cw - 16f
        val top = y + 16f
        val ph = h - 22f
        g.roundRect(px, top, pw, ph, 3f, Color(0x111111))
        g.color = Color(0x2B2B2B)
        g.fill(java.awt.geom.Rectangle2D.Float(px, top + ph / 2, pw, 1f))
        val tap = if (part() in engine.parts.indices) engine.parts[part()].tap else engine.masterTap
        val buf = FloatArray(wave.size * 2)
        tap.latest(buf)
        var start = 0
        for (i in 0 until buf.size - wave.size) { if (buf[i] <= 0f && buf[i + 1] > 0f) { start = i; break } }
        var peak = 0.05f
        for (i in wave.indices) { wave[i] = buf[start + i]; peak = max(peak, abs(wave[i])) }
        val gain = (0.9f / peak).coerceAtMost(8f)
        val path = Path2D.Float()
        val steps = pw.toInt()
        for (i in 0 until steps) {
            val v = wave[(i * (wave.size - 1) / (steps - 1).coerceAtLeast(1))] * gain
            val xx = px + i
            val yy = top + ph / 2 - v * ph * 0.46f
            if (i == 0) path.moveTo(xx, yy) else path.lineTo(xx, yy)
        }
        g.stroke = BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Colors.audio
        g.draw(path)
    }

    // ── Rhythm: four beat lamps with a pulse, bar and beat count, the 16 steps of the bar ──
    private fun rhythmCard(g: Graphics2D, cx: Float, cw: Float) {
        val on = playing()
        val beat = if (on) engine.beatNow() else 0.0
        val bar = floor(beat / 4).toInt()
        val inBar = beat - bar * 4
        val b = floor(inBar).toInt().coerceIn(0, 3)
        val frac = (inBar - b).toFloat()
        val lampY = y + 31f
        for (i in 0..3) {
            val lx = cx + 20f + i * 28f
            val lit = on && i == b
            if (lit) {
                val r = 9f + 7f * frac
                g.color = Color(Colors.accent.red, Colors.accent.green, Colors.accent.blue, ((1f - frac) * 110).toInt())
                g.fill(java.awt.geom.Ellipse2D.Float(lx - r, lampY - r, r * 2, r * 2))
            }
            g.dot(lx, lampY, 7f, if (lit) (if (i == 0) Colors.pink else Colors.accent) else Color(0x333333))
            g.textCentered("${i + 1}", lx, lampY + 3f, font(8f), if (lit) Color(0x161616) else Colors.inkMuted)
        }
        g.textLeft("BAR", cx + cw - 78f, y + 23f, font(8f), Colors.inkMuted)
        g.textLeft(if (on) "${bar % 100 + 1}.${b + 1}" else "-.-", cx + cw - 78f, y + 42f, font(20f), if (on) Colors.ink else Colors.inkMuted)
        g.textLeft("${engine.bpm.toInt()} BPM", cx + cw - 78f, y + 56f, font(9f), Colors.inkMuted)
        // 16 steps of the bar.
        val step = if (on) (inBar * 4).toInt().coerceIn(0, 15) else -1
        val sw = (cw - 98f - 8f) / 16f
        val sy = y + h - 12f
        for (i in 0 until 16) {
            val sx = cx + 8f + i * sw
            val c = if (i == step) Colors.accent else if (i % 4 == 0) Color(0x555555) else Color(0x333333)
            g.roundRect(sx + 0.5f, sy, sw - 1.5f, 6f, 1.5f, c)
        }
    }
}
