package com.vtlo.acid303

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.dpi
import com.vtlo.core.ui.textPaint
import com.vtlo.master.MasterChain
import com.vtlo.viz.SignalTap
import com.vtlo.viz.SpectrumAnalyzer
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

private const val BG = 0xFF161616.toInt()
private const val EDGE = 0xFF363636.toInt()
private const val GRID = 0xFF2C2C2C.toInt()

/** Shared drawing state of the dark mastering displays. */
abstract class MasterDisplay(context: Context, private val heightDp: Int) : View(context) {
    protected val d = resources.displayMetrics.density
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    protected val label = textPaint(Palette.inkMuted, 8f * d, false).apply { textAlign = Paint.Align.LEFT }
    private val r = RectF()

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(resolveSize(context.dpi(200), widthMeasureSpec), context.dpi(heightDp))

    protected fun box(c: Canvas) {
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        fill.shader = null
        fill.color = BG; c.drawRoundRect(r, 4 * d, 4 * d, fill)
        line.strokeWidth = d; line.color = EDGE; c.drawRoundRect(r, 4 * d, 4 * d, line)
    }

    protected fun gridLine(c: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) { fill.shader = null; fill.color = GRID; c.drawRect(x1, y1, max(x2, x1 + d), max(y2, y1 + d), fill) }
}

/** The EQ response (yellow) over the live spectrum of the mix (teal), on a log frequency axis. */
class EqView(context: Context, private val chain: MasterChain, private val tap: SignalTap, rate: Int) : MasterDisplay(context, 100) {
    private val spec = SpectrumAnalyzer(rate, bands = 56)
    private val curve = FloatArray(120)

    override fun onDraw(c: Canvas) {
        box(c)
        spec.update(tap)
        val px = 6 * d; val pw = width - 12 * d; val py = 6 * d; val ph = height - 20 * d
        for (db in intArrayOf(-12, -6, 0, 6, 12)) gridLine(c, px, py + ph / 2 - db / 12f * ph / 2, px + pw, py + ph / 2 - db / 12f * ph / 2 + d)
        for ((hz, t) in listOf(50.0 to "50", 100.0 to "100", 500.0 to "500", 1000.0 to "1k", 5000.0 to "5k", 10000.0 to "10k")) {
            val gx = px + (log10(hz / 20.0) / 3.0).toFloat() * pw
            gridLine(c, gx, py, gx + d, py + ph)
            c.drawText(t, gx + 2 * d, height - 4 * d, label)
        }
        fill.shader = LinearGradient(0f, py, 0f, py + ph, 0x7822C7D2, 0x1422C7D2, Shader.TileMode.CLAMP)
        val n = spec.bands
        for (b in 0 until n) {
            val bx = px + (log10(spec.hzOf(b) / 20.0) / 3.0).toFloat() * pw
            val v = spec.levels[b]
            if (v > 0.01f) c.drawRect(bx - pw / n / 2, py + ph * (1 - v), bx + pw / n / 2, py + ph, fill)
        }
        fill.shader = null
        chain.eqCurve(curve)
        val p = Path()
        for (i in curve.indices) {
            val x = px + i / (curve.size - 1f) * pw
            val y = py + ph / 2 - curve[i].coerceIn(-12f, 12f) / 12f * ph / 2
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        line.color = Palette.accent; line.strokeWidth = 2 * d
        c.drawPath(p, line)
    }
}

/** The compressor: transfer curve with the live input riding on it, and the gain reduction history. */
class CompView(context: Context, private val chain: MasterChain) : MasterDisplay(context, 100) {
    private val history = FloatArray(160)
    private var pos = 0

    override fun onDraw(c: Canvas) {
        box(c)
        history[pos % history.size] = chain.compReduction; pos++
        val s = height - 14 * d; val px = 8 * d; val py = 7 * d
        for (i in 0..4) { gridLine(c, px + i * s / 4, py, px + i * s / 4 + d, py + s); gridLine(c, px, py + i * s / 4, px + s, py + i * s / 4 + d) }
        val p = Path()
        for (i in 0..48) {
            val inDb = -48f + i
            val out = chain.compOut(inDb).coerceIn(-48f, 12f)
            val x = px + (inDb + 48f) / 48f * s
            val y = py + s - (out + 48f) / 48f * s
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        line.color = Palette.accent; line.strokeWidth = 2 * d
        c.drawPath(p, line)
        val inDb = chain.inputDb.coerceIn(-48f, 0f)
        val out = chain.compOut(inDb).coerceIn(-48f, 0f)
        fill.shader = null; fill.color = Palette.teal
        c.drawCircle(px + (inDb + 48f) / 48f * s, py + s - (out + 48f) / 48f * s, 3.6f * d, fill)
        val gx = px + s + 14 * d; val gw = width - 8 * d - gx
        c.drawText("GAIN REDUCTION", gx, py + 8 * d, label)
        val base = py + 14 * d; val gh = s - 14 * d
        fill.shader = LinearGradient(0f, base, 0f, base + gh, 0x9622C7D2.toInt(), 0x1E22C7D2, Shader.TileMode.CLAMP)
        val f = Path()
        f.moveTo(gx, base)
        for (i in history.indices) f.lineTo(gx + i / (history.size - 1f) * gw, base + min(history[(pos + i) % history.size], 12f) / 12f * gh)
        f.lineTo(gx + gw, base); f.close()
        c.drawPath(f, fill)
        fill.shader = null
    }
}

/** Two vertical peak meters with hold, and the loudness and peak numbers. */
class MetersView(context: Context, private val chain: MasterChain) : MasterDisplay(context, 190) {
    private var holdL = 0f; private var holdR = 0f
    private var holdUntil = 0L
    private val big = textPaint(Palette.accent, 17f * d)
    private val small = textPaint(Palette.accent, 12f * d)

    private fun frac(v: Float): Float {
        val db = if (v <= 1e-5f) -96.0 else 20 * log10(v.toDouble())
        return ((db + 54) / 54).coerceIn(0.0, 1.0).toFloat()
    }

    override fun onDraw(c: Canvas) {
        box(c)
        val now = System.currentTimeMillis()
        val vl = chain.peakL; val vr = chain.peakR
        if (vl >= holdL || vr >= holdR || now > holdUntil) { if (vl >= holdL) holdL = vl; if (vr >= holdR) holdR = vr; holdUntil = now + 1200 }
        if (now > holdUntil) { holdL = vl; holdR = vr }
        val top = 8 * d; val bh = height - 16 * d; val bw = 16 * d
        val vals = floatArrayOf(vl, vr); val holds = floatArrayOf(holdL, holdR)
        for (i in 0..1) {
            val bx = 8 * d + i * (bw + 4 * d)
            val segs = 24; val sh = bh / segs; val f = frac(vals[i])
            for (s in 0 until segs) {
                val sf = (s + 1f) / segs
                if (sf > f) break
                fill.color = if (sf > 0.94f) Palette.pink else if (sf > 0.78f) Palette.yellow else Palette.teal
                c.drawRect(bx + d, top + bh - (s + 1) * sh + 0.8f * d, bx + bw - d, top + bh - s * sh - 0.6f * d, fill)
            }
            val hf = frac(holds[i])
            if (hf > 0.02f) { fill.color = Palette.ink; c.drawRect(bx + d, top + bh * (1 - hf) - 0.5f * d, bx + bw - d, top + bh * (1 - hf) + d, fill) }
        }
        val sx = 8 * d + 2 * (bw + 4 * d) + 2 * d
        for (db in intArrayOf(0, -6, -12, -24, -48)) c.drawText(if (db == 0) "0" else "$db", sx, top + bh * (1 - (db + 54) / 54f) + 3 * d, label)
        val tx = sx + 28 * d
        val pk = max(vl, vr)
        c.drawText("PEAK", tx, 20 * d, label)
        small.textAlign = Paint.Align.LEFT; big.textAlign = Paint.Align.LEFT
        c.drawText(if (pk < 1e-4f) "-inf" else String.format("%.1f dB", 20 * log10(pk.toDouble())), tx, 38 * d, small)
        c.drawText("LUFS", tx, 70 * d, label)
        c.drawText(if (chain.momentaryLufs <= -69f) "-inf" else String.format("%.1f", chain.momentaryLufs), tx, 94 * d, big)
        c.drawText("INTEGRATED", tx, 120 * d, label)
        c.drawText(if (chain.integratedLufs <= -69f) "-inf" else String.format("%.1f", chain.integratedLufs), tx, 142 * d, small)
    }
}

/** Gain reduction of the compressor and the limiter as two bars, and the stereo correlation. */
class ReductionView(context: Context, private val chain: MasterChain) : MasterDisplay(context, 120) {
    private val text = textPaint(Palette.buttonText, 10f * d)

    private fun bar(c: Canvas, y: Float, name: String, v: Float) {
        c.drawText("$name REDUCTION", 8 * d, y, label)
        val by = y + 4 * d; val bh = 22 * d; val bw = width - 16 * d
        fill.shader = null; fill.color = 0xFF0F0F0F.toInt(); c.drawRoundRect(8 * d, by, 8 * d + bw, by + bh, 3 * d, 3 * d, fill)
        val f = (v / 12f).coerceIn(0f, 1f)
        if (f > 0.002f) { fill.color = Palette.teal; c.drawRoundRect(8 * d + bw - 3 * d - (bw - 6 * d) * f, by + 3 * d, 8 * d + bw - 3 * d, by + bh - 3 * d, 2 * d, 2 * d, fill) }
        text.textAlign = Paint.Align.LEFT
        c.drawText(String.format("%.1f dB", v), 14 * d, by + bh / 2 + 4 * d, text)
    }

    override fun onDraw(c: Canvas) {
        box(c)
        bar(c, 14 * d, "COMPRESSOR", chain.compReduction)
        bar(c, 52 * d, "LIMITER", chain.limitReduction)
        val v = chain.correlation.coerceIn(-1f, 1f)
        c.drawText("PHASE  " + (if (v > 0.5f) "MONO-SAFE" else if (v < 0f) "PROBLEM" else "WIDE"), 8 * d, 98 * d, label)
        val bw = width - 16 * d; val mid = 8 * d + bw / 2; val x = mid + v * (bw / 2 - 4 * d)
        fill.shader = null; fill.color = if (v < 0f) Palette.pink else Palette.teal
        c.drawRect(min(x, mid), 104 * d, max(x, mid + d), 112 * d, fill)
        fill.color = Palette.ink; c.drawCircle(x, 108 * d, 4 * d, fill)
    }
}

/** The momentary loudness over the last minute with the usual targets. */
class LoudnessView(context: Context, private val chain: MasterChain) : MasterDisplay(context, 96) {
    private val history = FloatArray(600) { -70f }
    private var pos = 0
    private var last = 0L

    override fun onDraw(c: Canvas) {
        box(c)
        val now = System.currentTimeMillis()
        if (now - last >= 100) { last = now; history[pos % history.size] = chain.momentaryLufs; pos++ }
        val px = 30 * d; val pw = width - 36 * d; val py = 6 * d; val ph = height - 12 * d
        fun yOf(l: Float) = py + ph * (1f - (l + 40f) / 40f).coerceIn(0f, 1f)
        for (l in intArrayOf(-40, -30, -20, -14, -9, 0)) {
            fill.shader = null; fill.color = if (l == -14 || l == -9) 0xFF5B4A22.toInt() else GRID
            c.drawRect(px, yOf(l.toFloat()), px + pw, yOf(l.toFloat()) + d, fill)
            label.color = if (l == -14 || l == -9) Palette.accent else Palette.inkMuted
            c.drawText("$l", 4 * d, yOf(l.toFloat()) + 3 * d, label)
        }
        label.color = Palette.inkMuted
        val p = Path(); val f = Path()
        for (i in history.indices) {
            val x = px + i / (history.size - 1f) * pw
            val y = yOf(history[(pos + i) % history.size].coerceAtLeast(-40f))
            if (i == 0) { p.moveTo(x, y); f.moveTo(x, py + ph); f.lineTo(x, y) } else { p.lineTo(x, y); f.lineTo(x, y) }
        }
        f.lineTo(px + pw, py + ph); f.close()
        fill.shader = LinearGradient(0f, py, 0f, py + ph, 0x7822C7D2, 0x0A22C7D2, Shader.TileMode.CLAMP)
        c.drawPath(f, fill); fill.shader = null
        line.color = Palette.teal; line.strokeWidth = 1.6f * d
        c.drawPath(p, line)
    }
}
