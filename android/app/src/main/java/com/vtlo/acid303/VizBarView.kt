package com.vtlo.acid303

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.vtlo.acid303.StudioEngine
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.textPaint
import com.vtlo.viz.SpectrumAnalyzer
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max

/**
 * The live visualiser under the pages: master level meters, spectrum (the mix filled, the page's instrument outlined),
 * an oscilloscope of that instrument and the rhythm (beat lamps, bar count, 16 steps). Redrawn every frame by the activity.
 * [part] is the instrument the page plays, or -1 for the FX page (the whole mix).
 */
class VizBarView(context: Context, private val engine: StudioEngine, private val playing: () -> Boolean) : View(context) {
    var part = -1
    private val d = resources.displayMetrics.density
    private val master = SpectrumAnalyzer(engine.bass.sampleRate, bands = 48)
    private val solo = SpectrumAnalyzer(engine.bass.sampleRate, bands = 48)
    private val buf = FloatArray(2048)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val label = textPaint(Palette.inkMuted, 8f * d).apply { textAlign = Paint.Align.LEFT }
    private val small = textPaint(Palette.inkMuted, 7f * d, false).apply { textAlign = Paint.Align.LEFT }
    private val big = textPaint(Palette.ink, 18f * d).apply { textAlign = Paint.Align.LEFT }
    private var holdL = 0f
    private var holdR = 0f
    private var holdUntil = 0L
    private val r = RectF()

    private fun frac(v: Float): Float {
        val db = if (v <= 1e-5f) -96.0 else 20 * Math.log10(v.toDouble())
        return ((db + 54) / 54).coerceIn(0.0, 1.0).toFloat()
    }

    private fun levelColor(f: Float) = if (f > 0.94f) Palette.pink else if (f > 0.78f) Palette.yellow else Palette.teal

    private fun card(c: Canvas, x: Float, w: Float, title: String) {
        r.set(x, 0f, x + w, height.toFloat())
        fill.shader = null
        fill.color = 0xFF1C1C1C.toInt(); c.drawRoundRect(r, 5 * d, 5 * d, fill)
        line.strokeWidth = d; line.color = 0xFF333333.toInt(); c.drawRoundRect(r, 5 * d, 5 * d, line)
        c.drawText(title, x + 7 * d, 11 * d, label)
    }

    override fun onDraw(c: Canvas) {
        val now = System.nanoTime()
        master.update(engine.masterTap)
        if (part in engine.parts.indices) solo.update(engine.parts[part].tap) else { solo.levels.fill(0f); solo.peaks.fill(0f) }
        val pl = engine.masterPeakL
        val pr = engine.masterPeakR
        if (pl >= holdL || pr >= holdR || now > holdUntil) {
            holdL = pl; holdR = pr; holdUntil = now + 1_200_000_000L
        }
        val g = 5 * d
        val total = width.toFloat()
        val wLevel = 62 * d
        val wRhythm = (total * 0.2f).coerceAtLeast(110 * d)
        val wScope = total * 0.22f
        val wSpec = total - wLevel - wRhythm - wScope - g * 3
        var x = 0f
        card(c, x, wLevel, "LEVEL"); level(c, x, wLevel); x += wLevel + g
        card(c, x, wSpec, "SPECTRUM"); spectrum(c, x, wSpec); x += wSpec + g
        card(c, x, wScope, "SCOPE  " + if (part >= 0) MainActivity.PART_NAMES[part] else "MIX"); scope(c, x, wScope); x += wScope + g
        card(c, x, wRhythm, "RHYTHM"); rhythm(c, x, wRhythm)
    }

    private fun level(c: Canvas, x: Float, w: Float) {
        val top = 16 * d
        val bh = height - top - 6 * d
        val bw = 11 * d
        val vals = floatArrayOf(engine.masterPeakL, engine.masterPeakR)
        val holds = floatArrayOf(holdL, holdR)
        for (i in 0..1) {
            val bx = x + 8 * d + i * (bw + 3 * d)
            fill.color = 0xFF111111.toInt(); r.set(bx, top, bx + bw, top + bh); c.drawRoundRect(r, 2 * d, 2 * d, fill)
            val segs = 14
            val sh = bh / segs
            val f = frac(vals[i])
            for (s in 0 until segs) {
                val sf = (s + 1f) / segs
                if (sf > f) break
                fill.color = levelColor(sf)
                c.drawRect(bx + d, top + bh - (s + 1) * sh + d * 0.6f, bx + bw - d, top + bh - s * sh - d * 0.6f, fill)
            }
            val hf = frac(holds[i])
            if (hf > 0.02f) { fill.color = Palette.ink; c.drawRect(bx + d, top + bh * (1 - hf) - d * 0.5f, bx + bw - d, top + bh * (1 - hf) + d, fill) }
        }
        val sx = x + 8 * d + 2 * (bw + 3 * d) + 2 * d
        for (db in intArrayOf(0, -12, -24, -48)) c.drawText(if (db == 0) "0" else "$db", sx, top + bh * (1 - (db + 54) / 54f) + 3 * d, small)
    }

    private fun spectrum(c: Canvas, x: Float, w: Float) {
        val px = x + 8 * d
        val pw = w - 16 * d
        val top = 16 * d
        val ph = height - top - 14 * d
        fill.shader = null
        fill.color = 0xFF111111.toInt(); r.set(px, top, px + pw, top + ph); c.drawRoundRect(r, 3 * d, 3 * d, fill)
        for ((hz, text) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val gx = px + (master.axis(hz) * pw).toFloat()
            fill.color = 0xFF2B2B2B.toInt(); c.drawRect(gx, top, gx + d, top + ph, fill)
            c.drawText(text, gx + 2 * d, height - 4 * d, small)
        }
        val n = master.bands
        val bw = pw / n
        fill.shader = LinearGradient(0f, top, 0f, top + ph, Palette.teal, 0xFF0E4B50.toInt(), Shader.TileMode.CLAMP)
        for (b in 0 until n) {
            val v = master.levels[b]
            if (v > 0.01f) c.drawRect(px + b * bw + 0.5f * d, top + ph * (1 - v), px + (b + 1) * bw - 0.5f * d, top + ph, fill)
        }
        fill.shader = null
        fill.color = 0xFFB8F3F7.toInt()
        for (b in 0 until n) {
            val v = master.peaks[b]
            if (v > 0.03f) c.drawRect(px + b * bw + 0.5f * d, top + ph * (1 - v) - d, px + (b + 1) * bw - 0.5f * d, top + ph * (1 - v) + 0.4f * d, fill)
        }
        if (part >= 0) {
            val p = Path()
            for (b in 0 until n) {
                val xx = px + (b + 0.5f) * bw
                val yy = top + ph * (1 - solo.levels[b])
                if (b == 0) p.moveTo(xx, yy) else p.lineTo(xx, yy)
            }
            line.color = Palette.accent; line.strokeWidth = 1.6f * d
            c.drawPath(p, line)
        }
    }

    private fun scope(c: Canvas, x: Float, w: Float) {
        val px = x + 8 * d
        val pw = w - 16 * d
        val top = 16 * d
        val ph = height - top - 6 * d
        fill.color = 0xFF111111.toInt(); r.set(px, top, px + pw, top + ph); c.drawRoundRect(r, 3 * d, 3 * d, fill)
        fill.color = 0xFF2B2B2B.toInt(); c.drawRect(px, top + ph / 2, px + pw, top + ph / 2 + d, fill)
        (if (part in engine.parts.indices) engine.parts[part].tap else engine.masterTap).latest(buf)
        val len = 1024
        var start = 0
        for (i in 0 until buf.size - len - 1) if (buf[i] <= 0f && buf[i + 1] > 0f) { start = i; break }
        var peak = 0.05f
        for (i in 0 until len) peak = max(peak, abs(buf[start + i]))
        val gain = (0.9f / peak).coerceAtMost(8f)
        val steps = pw.toInt().coerceAtLeast(2)
        val p = Path()
        for (i in 0 until steps) {
            val v = buf[start + i * (len - 1) / (steps - 1)] * gain
            val yy = top + ph / 2 - v * ph * 0.46f
            if (i == 0) p.moveTo(px + i, yy) else p.lineTo(px + i, yy)
        }
        line.color = Palette.audio; line.strokeWidth = 1.3f * d
        c.drawPath(p, line)
    }

    private fun rhythm(c: Canvas, x: Float, w: Float) {
        val on = playing()
        val beat = if (on) engine.beatNow() else 0.0
        val bar = floor(beat / 4).toInt()
        val inBar = beat - bar * 4
        val b = floor(inBar).toInt().coerceIn(0, 3)
        val frac = (inBar - b).toFloat()
        val lampY = 31 * d
        val lampGap = ((w - 16 * d) * 0.5f / 4).coerceAtMost(26 * d)
        for (i in 0..3) {
            val lx = x + 16 * d + i * lampGap
            val lit = on && i == b
            if (lit) {
                fill.color = Palette.accent and 0x00FFFFFF or (((1 - frac) * 110).toInt() shl 24)
                c.drawCircle(lx, lampY, (8 + 6 * frac) * d, fill)
            }
            fill.color = if (lit) (if (i == 0) Palette.pink else Palette.accent) else 0xFF333333.toInt()
            c.drawCircle(lx, lampY, 6.5f * d, fill)
        }
        val tx = x + w - 52 * d
        c.drawText("BAR", tx, 23 * d, label)
        big.color = if (on) Palette.ink else Palette.inkMuted
        c.drawText(if (on) "${bar % 100 + 1}.${b + 1}" else "-.-", tx, 42 * d, big)
        c.drawText("${engine.bpm.toInt()} BPM", tx, 55 * d, small)
        val step = if (on) (inBar * 4).toInt().coerceIn(0, 15) else -1
        val sw = (w - 16 * d) / 16f
        val sy = height - 12 * d
        for (i in 0 until 16) {
            fill.color = if (i == step) Palette.accent else if (i % 4 == 0) 0xFF555555.toInt() else 0xFF333333.toInt()
            c.drawRoundRect(x + 8 * d + i * sw + 0.5f * d, sy, x + 8 * d + (i + 1) * sw - d, sy + 6 * d, 1.5f * d, 1.5f * d, fill)
        }
    }
}
