package com.vtlo.acid303

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.dp
import com.vtlo.core.ui.dpi
import com.vtlo.core.ui.sp
import com.vtlo.core.ui.textPaint
import com.vtlo.vox.VoxSession
import kotlin.math.max

private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private fun midiName(m: Int) = NAMES[((m % 12) + 12) % 12] + (m / 12 - 1)

/**
 * The voice and the melody made from it, as a piano roll: the pitch curve the voice drew (periwinkle), the notes the synth
 * plays (teal, accented ones orange) on the sixteenth-note grid, the playhead, and while listening the singer's place in
 * the loop and the live note. The notes are read from the synth's patterns, so presets and edits show the same way.
 */
class MelodyView(
    context: Context,
    private val session: VoxSession,
    private val engine: AcidEngine,
    /** The playing step over the whole loop, or -1. */
    private val position: () -> Int,
) : View(context) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.display }
    private val grid = Paint().apply { strokeWidth = dp(1f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val curve = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1.4f); color = Color.argb(150, Color.red(Palette.audio), Color.green(Palette.audio), Color.blue(Palette.audio))
    }
    private val head = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.pink; strokeWidth = dp(1.6f) }
    private val label = textPaint(Palette.inkMuted, sp(9f), bold = false).apply { textAlign = Paint.Align.LEFT }
    private val noteText = textPaint(Palette.onAccent, sp(9f))
    private val hint = textPaint(Palette.inkMuted, sp(11f), bold = false)
    private val rect = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(dpi(240), widthMeasureSpec), resolveSize(dpi(96), heightMeasureSpec))
    }

    private class Block(val step: Int, val steps: Int, val midi: Int, val accent: Boolean)

    private fun blocks(bars: Int): List<Block> {
        val out = ArrayList<Block>()
        var prevSlide = false
        for (p in 0 until bars) {
            var open: Block? = null
            var n = 0
            for (i in 0 until 16) {
                val v = engine.bank.step(p, i)
                val on = PatternBank.gate(v)
                val tied = open != null && on && PatternBank.note(v) == open.midi && prevSlide
                if (on && !tied) {
                    open?.let { out.add(Block(it.step, n, it.midi, it.accent)) }
                    open = Block(p * 16 + i, 1, PatternBank.note(v), PatternBank.accent(v)); n = 1
                } else if (tied) n++
                else { open?.let { out.add(Block(it.step, n, it.midi, it.accent)) }; open = null; n = 0 }
                prevSlide = on && PatternBank.slide(v)
            }
            open?.let { out.add(Block(it.step, n, it.midi, it.accent)) }
        }
        return out
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, dp(3f), dp(3f), bg)
        val m = session.melody
        val bars = if (engine.chain > 1) engine.chain else (m?.bars ?: if (session.busy) session.bars else 1)
        val steps = bars * 16
        val blocks = blocks(bars)
        val left = dp(36f)
        val gw = width - left - dp(8f)
        val top = dp(8f)
        val gh = height - dp(16f)
        var lo = if (session.busy) 40 else 48
        var hi = if (session.busy) 84 else 72
        if (blocks.isNotEmpty()) { lo = blocks.minOf { it.midi } - 3; hi = blocks.maxOf { it.midi } + 3 }
        if (hi - lo < 12) { val c = (hi + lo) / 2; lo = c - 6; hi = c + 6 }
        val rows = hi - lo
        fun yOf(midi: Double) = top + gh * (1f - ((midi - lo) / rows).toFloat())

        for (s in 0..steps step 4) {
            grid.color = if (s % 16 == 0) Color.parseColor("#3A3A3A") else Color.parseColor("#2A2A2A")
            canvas.drawLine(left + gw * s / steps, top, left + gw * s / steps, top + gh, grid)
        }
        grid.color = Color.parseColor("#2A2A2A")
        for (n in lo..hi) if (n % 12 == 0) {
            canvas.drawLine(left, yOf(n.toDouble()), left + gw, yOf(n.toDouble()), grid)
            canvas.drawText(midiName(n), dp(5f), yOf(n.toDouble()) + dp(3f), label)
        }
        if (m != null && m.f0.isNotEmpty() && session.state == VoxSession.State.DONE) {
            val path = Path()
            var pen = false
            for (i in m.f0.indices) {
                val f = m.f0[i]
                if (f.isNaN()) { pen = false; continue }
                val px = left + gw * i / m.f0.size
                val py = yOf(f + m.shift.toDouble())
                if (!pen) { path.moveTo(px, py); pen = true } else path.lineTo(px, py)
            }
            canvas.drawPath(path, curve)
        }
        if (blocks.isNotEmpty() && !session.busy) {
            for (b in blocks) {
                val nx = left + gw * b.step / steps
                val nw = max(dp(3f), gw * b.steps / steps - dp(1.5f))
                val nh = max(dp(7f), gh / rows - dp(1.5f))
                val ny = yOf(b.midi + 0.5)
                rect.set(nx, ny, nx + nw, ny + nh)
                fill.color = if (b.accent) Palette.accent else Palette.teal
                canvas.drawRoundRect(rect, dp(2f), dp(2f), fill)
                if (nw > dp(26f)) {
                    noteText.textAlign = Paint.Align.LEFT
                    canvas.drawText(midiName(b.midi), nx + dp(3f), ny + nh - dp(2f), noteText)
                }
            }
        } else if (!session.busy) {
            canvas.drawText("Your melody shows here", left + gw / 2f, top + gh / 2f, hint)
        }
        val pos = position()
        if (pos in 0 until steps) canvas.drawLine(left + gw * pos / steps, top, left + gw * pos / steps, top + gh, head)
        val lb = session.loopBeat
        if (session.state == VoxSession.State.LISTENING && lb >= 0) {
            val px = left + gw * (lb / (bars * 4.0)).toFloat().coerceIn(0f, 1f)
            canvas.drawLine(px, top, px, top + gh, head)
            val lp = session.livePitch
            if (!lp.isNaN()) {
                fill.color = Palette.teal
                canvas.drawCircle(px, yOf(lp.coerceIn(lo.toDouble(), hi.toDouble())), dp(5f), fill)
            }
        }
    }
}
