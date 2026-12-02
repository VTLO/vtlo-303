package com.vtlo.desktop.ui

import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.vox.VoxMelody
import com.vtlo.vox.VoxSession
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Line2D
import java.awt.geom.Path2D
import kotlin.math.max
import kotlin.math.min

private val NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
private fun midiName(m: Int) = NAMES[((m % 12) + 12) % 12] + (m / 12 - 1)

/**
 * The voice and the melody made from it, as a piano roll: the pitch curve the voice drew (periwinkle), the notes the synth
 * will play (teal, accented ones orange) on the sixteenth-note grid of the loop, the playhead, and while listening the live
 * note and where in the loop the singer is.
 */
class MelodyView(private val session: VoxSession, private val engine: AcidEngine, private val position: () -> Int /* playing step over the loop, or -1 */) : Widget() {
    override val interactive = false
    private var openPrevSlide = false

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 3f, Colors.display, Color(0x242424))
        val m: VoxMelody? = session.melody
        val bars = if (engine.chain > 1) engine.chain else (m?.bars ?: if (session.busy) session.bars else 1)
        val steps = bars * 16
        // The notes are read from the synth's patterns: whatever was sung, a preset or an edit shows the same way.
        class Block(val step: Int, val steps: Int, val midi: Int, val accent: Boolean)
        val blocks = ArrayList<Block>()
        for (p in 0 until bars) {
            var open: Block? = null
            var openSteps = 0
            for (i in 0 until 16) {
                val v = engine.bank.step(p, i)
                val on = PatternBank.gate(v)
                val tied = open != null && on && PatternBank.note(v) == open.midi && openPrevSlide
                if (on && !tied) {
                    open?.let { blocks.add(Block(it.step, openSteps, it.midi, it.accent)) }
                    open = Block(p * 16 + i, 1, PatternBank.note(v), PatternBank.accent(v)); openSteps = 1
                } else if (tied) openSteps++
                else { open?.let { blocks.add(Block(it.step, openSteps, it.midi, it.accent)) }; open = null; openSteps = 0 }
                openPrevSlide = on && PatternBank.slide(v)
            }
            open?.let { blocks.add(Block(it.step, openSteps, it.midi, it.accent)) }
        }
        val left = x + 36f
        val gw = w - 44f
        val top = y + 8f
        val gh = h - 16f
        // Pitch range: the notes (as sung, before the octave shift) or a default span.
        var lo = if (session.busy) 40 else 48
        var hi = if (session.busy) 84 else 72
        if (blocks.isNotEmpty()) {
            lo = blocks.minOf { it.midi } - 3
            hi = blocks.maxOf { it.midi } + 3
        }
        if (hi - lo < 12) { val c = (hi + lo) / 2; lo = c - 6; hi = c + 6 }
        val rows = hi - lo
        fun yOf(midi: Double) = top + gh * (1f - ((midi - lo) / rows).toFloat())

        // Grid: a line per beat (heavier per bar) and a row line per octave.
        g.stroke = BasicStroke(1f)
        for (s in 0..steps) {
            g.color = if (s % 16 == 0) Color(0x3A3A3A) else if (s % 4 == 0) Color(0x2A2A2A) else Color(0x1C1C1C)
            if (s % 4 == 0 || s % 16 == 0) g.draw(Line2D.Float(left + gw * s / steps, top, left + gw * s / steps, top + gh))
        }
        for (n in lo..hi) if (n % 12 == 0) {
            g.color = Color(0x2A2A2A)
            g.draw(Line2D.Float(left, yOf(n.toDouble()), left + gw, yOf(n.toDouble())))
            g.textLeft(midiName(n), x + 5f, yOf(n.toDouble()) + 3f, font(8.5f, false), Colors.inkMuted)
        }

        if (m != null && m.f0.isNotEmpty() && session.state == VoxSession.State.DONE) {
            val path = Path2D.Float()
            var pen = false
            val n = m.f0.size
            for (i in 0 until n) {
                val f = m.f0[i]
                if (f.isNaN()) { pen = false; continue }
                val px = left + gw * i / n
                val py = yOf(f + m.shift.toDouble())
                if (!pen) { path.moveTo(px, py); pen = true } else path.lineTo(px, py)
            }
            g.color = Color(Colors.audio.red, Colors.audio.green, Colors.audio.blue, 150)
            g.stroke = BasicStroke(1.4f)
            g.draw(path)
        }
        if (blocks.isNotEmpty() && !session.busy) {
            for (note in blocks) {
                val nx = left + gw * note.step / steps
                val nw = max(3f, gw * note.steps / steps - 1.5f)
                val ny = yOf(note.midi + 0.5)
                val nh = max(4f, gh / rows - 1.5f)
                g.roundRect(nx, ny, nw, nh, 2f, if (note.accent) Colors.accent else Colors.teal)
                if (nw > 26f) g.textLeft(midiName(note.midi), nx + 3f, ny + nh - 2.5f, font(min(9f, nh)), Colors.onAccent)
            }
        } else if (!session.busy) {
            g.textCentered("Your melody shows here", left + gw / 2, top + gh / 2 + 4f, font(11f, false), Colors.inkMuted)
        }

        // The playhead over the loop.
        val pos = position()
        if (pos in 0 until steps) {
            g.color = Colors.pink
            g.stroke = BasicStroke(1.6f)
            g.draw(Line2D.Float(left + gw * pos / steps, top, left + gw * pos / steps, top + gh))
        }
        // Recording: the singer's place in the loop and the note they are singing.
        val lb = session.loopBeat
        if (session.state == VoxSession.State.LISTENING && lb >= 0) {
            val px = left + gw * (lb / (bars * 4.0)).toFloat().coerceIn(0f, 1f)
            g.color = Colors.pink
            g.stroke = BasicStroke(2f)
            g.draw(Line2D.Float(px, top, px, top + gh))
            val lp = session.livePitch
            if (!lp.isNaN()) {
                val ly = yOf(lp.coerceIn(lo.toDouble(), hi.toDouble()))
                g.dot(px, ly, 5f, Colors.teal)
            }
        }
    }
}
