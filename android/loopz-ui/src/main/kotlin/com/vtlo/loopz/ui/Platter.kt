package com.vtlo.loopz.ui

import com.vtlo.loopz.Deck
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The scene's clock in milliseconds (set before every paint). */
object Time { @JvmField var now = 0L }

/**
 * The turntable: a record on a platter in black and white line art (after a Technics 1210), a strobe ring that turns with
 * the speed, the tonearm that lowers onto the groove and follows it inwards, the time in the label. Put a finger on the
 * record to stop it and scratch; the outer ring bends the pitch.
 */
class Platter(private val deck: Deck, private val color: Int, private val timeText: () -> String, private val remainText: () -> String) : Ctl() {
    private var arm = 0f // 0 parked, 1 on the record
    private var lastMs = 0L
    private var touchId = -1
    private var lastAng = 0.0
    private var ring = false
    private var lastBend = 0f

    private val cx get() = x + w / 2
    private val cy get() = y + h / 2
    private val r get() = min(w, h) / 2 - 2f

    override fun paint(g: Gfx) {
        val dt = if (lastMs == 0L) 0f else ((Time.now - lastMs) / 1000f).coerceIn(0f, 0.1f)
        lastMs = Time.now
        val on = deck.track != null && (deck.playing || deck.previewing || deck.touching)
        arm += ((if (on || deck.speed > 0.15f) 1f else 0f) - arm) * min(1f, dt * 3.2f)
        val cx = cx; val cy = cy; val r = r
        // Plinth ring and the platter.
        g.color(Argb.rgb(0x0C0C0E)); g.fillCircle(cx, cy, r)
        g.color(Argb.rgb(0xEDEDED)); g.strokeCircle(cx, cy, r - 1f, 1.6f)
        g.color(Argb.rgb(0x2A2A2E)); g.fillCircle(cx, cy, r - 4f)
        // The strobe ring: dots that turn with the platter.
        val a0 = deck.angle
        g.color(Argb.rgb(0xD0D0D0))
        val dots = 90
        for (i in 0 until dots) {
            val a = Math.toRadians(a0 + i * 360.0 / dots)
            g.fillCircle(cx + cos(a).toFloat() * (r - 7f), cy + sin(a).toFloat() * (r - 7f), if (i % 5 == 0) 1.6f else 1.0f)
        }
        // The record: black, with grooves, turning.
        val rr = r * 0.88f
        g.color(Argb.rgb(0x060607)); g.fillCircle(cx, cy, rr)
        g.color(Argb.rgb(0x26262C))
        var gr = rr - 5f
        while (gr > r * 0.36f) { g.strokeCircle(cx, cy, gr, 0.6f); gr -= 3.6f }
        // Track gaps: a few wider rings.
        g.color(Argb.rgb(0x4A4A52)); for (k in 0..4) g.strokeCircle(cx, cy, rr * (0.93f - k * 0.1f), 1.0f)
        // A shine that stays put (light on the vinyl) and a marker that turns with the record.
        g.save(); g.alpha(0.07f); g.color(Argb.rgb(0xFFFFFF))
        g.fillPoly(floatArrayOf(cx, cx + rr * 0.9f, cx + rr * 0.5f), floatArrayOf(cy, cy - rr * 0.35f, cy - rr * 0.8f), 3); g.restore()
        val ma = Math.toRadians(a0)
        g.color(Argb.withAlpha(color, 0.9f)); g.line(cx + cos(ma).toFloat() * rr * 0.36f, cy + sin(ma).toFloat() * rr * 0.36f, cx + cos(ma).toFloat() * (rr - 3f), cy + sin(ma).toFloat() * (rr - 3f), 2f)
        // The label.
        val lr = r * 0.34f
        g.color(Argb.mix(color, Argb.rgb(0x000000), 0.55f)); g.fillCircle(cx, cy, lr)
        g.color(color); g.strokeCircle(cx, cy, lr, 1.6f)
        g.save(); g.translate(cx, cy); g.rotate(a0.toFloat())
        g.color(Argb.withAlpha(Argb.rgb(0xFFFFFF), 0.8f)); g.text("VTLoopz", 0f, -lr * 0.52f, 7f, true, 1); g.text("33 1/3 RPM", 0f, lr * 0.74f, 5.5f, true, 1)
        g.restore()
        // Times, upright, over the label.
        g.color(Argb.rgb(0xFFFFFF)); g.text(timeText(), cx, cy + 5f, 11f, true, 1)
        g.color(Argb.withAlpha(Argb.rgb(0xFFFFFF), 0.7f)); g.text(remainText(), cx, cy + 16f, 7.5f, false, 1)
        paintArm(g, cx, cy, r, rr)
    }

    private fun paintArm(g: Gfx, cx: Float, cy: Float, r: Float, rr: Float) {
        val t = deck.track
        val prog = if (t != null && t.frames > 0) (deck.position / t.frames).coerceIn(0.0, 1.0).toFloat() else 0f
        // Pivot at the upper right; the stylus rides from the rim to the label as the track plays.
        val px = cx + r * 1.02f; val py = cy - r * 0.72f
        val sr = rr * 0.96f - prog * (rr * 0.96f - r * 0.40f)
        val ang = Math.toRadians(-38.0)
        val onX = cx + cos(ang).toFloat() * sr; val onY = cy + sin(ang).toFloat() * sr
        val offX = cx + r * 1.06f; val offY = cy + r * 0.10f
        val sx = offX + (onX - offX) * arm; val sy = offY + (onY - offY) * arm
        // The arm: base, tube with a bend, headshell, stylus.
        g.color(Argb.rgb(0xEDEDED)); g.strokeCircle(px, py, 11f, 1.4f); g.strokeCircle(px, py, 5f, 1.2f)
        val mx = px + (sx - px) * 0.55f + (sy - py) * 0.10f; val my = py + (sy - py) * 0.55f - (sx - px) * 0.10f
        g.line(px, py, mx, my, 3.4f); g.line(mx, my, sx, sy, 3f)
        g.color(Argb.rgb(0x101012)); g.line(px, py, mx, my, 1.4f); g.line(mx, my, sx, sy, 1.2f)
        g.color(Argb.rgb(0xEDEDED)); g.fillCircle(sx, sy, 3.4f)
        g.color(if (arm > 0.9f) color else Argb.rgb(0x606064)); g.fillCircle(sx, sy, 1.6f)
        // The counterweight.
        g.color(Argb.rgb(0xEDEDED)); g.strokeCircle(px - (sx - px) * 0.18f, py - (sy - py) * 0.18f, 5f, 1.4f)
    }

    private fun angleAt(px: Float, py: Float) = atan2((py - cy).toDouble(), (px - cx).toDouble())

    override fun contains(px: Float, py: Float) = hypot(px - cx, py - cy) <= r

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean {
        if (deck.track == null) return false
        touchId = id
        lastAng = angleAt(px, py)
        ring = hypot(px - cx, py - cy) > r * 0.86f
        if (!ring) deck.touch()
        return true
    }

    override fun drag(id: Int, px: Float, py: Float) {
        if (id != touchId) return
        val a = angleAt(px, py)
        var d = a - lastAng
        if (d > PI) d -= 2 * PI; if (d < -PI) d += 2 * PI
        lastAng = a
        val t = deck.track ?: return
        if (ring) {
            // The outer ring is the pitch bend: a nudge while the finger moves.
            deck.bend = (d / PI * 30.0).toFloat().coerceIn(-1f, 1f)
        } else {
            // One turn of the record is 1.8 s of music at 33 1/3 rpm.
            deck.scratch(d / (2 * PI) * 1.8 * t.rate)
        }
    }

    override fun release(id: Int, px: Float, py: Float) {
        if (id != touchId) return
        touchId = -1
        deck.bend = 0f
        deck.release()
    }

    override fun wheel(px: Float, py: Float, steps: Int) { deck.seek((deck.position + steps * 0.25 * (deck.track?.rate ?: 44100))) }
}
