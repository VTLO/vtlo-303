package com.vtlo.loopz.ui

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The launch animation, a puzzle: the turntable's line drawing is cut into 48 pieces that fly in from all over the screen
 * and snap together, a scan sweeps it into a blueprint, the platter spins up and the VTLO coin lands on the label.
 * A tap skips it.
 */
class Intro(private val host: Host, private val done: () -> Unit) : Overlay() {
    private var start = -1L
    private var finished = false

    private val cols = 8
    private val rows = 6
    private val seed = LongArray(cols * rows * 6)

    init {
        var s = 0x5DEECE66DL xor 303L
        for (i in seed.indices) { s = (s * 6364136223846793005L + 1442695040888963407L); seed[i] = s }
    }

    private fun rnd(i: Int): Float = ((seed[i] ushr 33) % 10000L).toFloat() / 10000f

    private fun ease(t: Float): Float { val u = t.coerceIn(0f, 1f); return 1f - (1f - u).pow(3) }
    private fun back(t: Float): Float { val u = t.coerceIn(0f, 1f); val c1 = 1.4f; val c3 = c1 + 1f; return 1f + c3 * (u - 1f).pow(3) + c1 * (u - 1f).pow(2) }

    override fun paint(g: Gfx, nowMs: Long) {
        if (start < 0) start = nowMs
        val t = (nowMs - start) / 1000f
        if (t > TOTAL && !finished) { finished = true; done(); return }
        val fade = if (t > TOTAL - 0.6f) ((TOTAL - t) / 0.6f).coerceIn(0f, 1f) else 1f
        g.save(); g.alpha(fade)
        g.color(Argb.rgb(0x0A0A0C)); g.fillRect(-200f, 0f, LoopzScene.DW + 400f, LoopzScene.DH)

        // The art is shown at 4:3, centred a little to the left of the middle.
        val aw = 640f; val ah = 480f; val ax = (LoopzScene.DW - aw) / 2f; val ay = 90f
        // 1. The parts, a ghost behind everything: the machine taken apart.
        run {
            val a = (min(t / 0.8f, 1f)) * (1f - ease((t - 3.2f) / 1.0f)) * 0.30f
            if (a > 0.01f) { g.save(); g.alpha(a); g.image("intro/turntable-parts.jpg", ax - 40f, ay - 20f, aw + 80f, ah + 40f); g.restore() }
        }
        // 2. The puzzle: pieces fly in, rotating, and settle.
        val tw = aw / cols; val th = ah / rows
        val assemble = 3.0f
        for (r in 0 until rows) for (c in 0 until cols) {
            val k = (r * cols + c)
            val delay = 0.15f + rnd(k * 6) * 1.5f
            val dur = 1.1f + rnd(k * 6 + 1) * 0.5f
            val p = ((t - delay) / dur).coerceIn(0f, 1f)
            if (t < delay) continue
            val e = back(p)
            val dx = ax + c * tw; val dy = ay + r * th
            val sx0 = rnd(k * 6 + 2) * LoopzScene.DW; val sy0 = if (rnd(k * 6 + 3) > 0.5f) -80f - rnd(k * 6 + 4) * 120f else LoopzScene.DH + 80f + rnd(k * 6 + 4) * 120f
            val px = sx0 + (dx - sx0) * e; val py = sy0 + (dy - sy0) * e
            val rot = (rnd(k * 6 + 5) - 0.5f) * 540f * (1f - ease(p))
            val sc = 1f + (1f - e) * 0.6f
            g.save()
            g.alpha(min(1f, p * 4f))
            g.translate(px + tw / 2, py + th / 2); g.rotate(rot); g.scale(sc)
            g.image("intro/turntable-art.jpg", -tw / 2 - 0.4f, -th / 2 - 0.4f, tw + 0.8f, th + 0.8f, c / cols.toFloat(), r / rows.toFloat(), 1f / cols, 1f / rows)
            // A thin edge on loose pieces, like jigsaw cuts.
            if (p < 1f) { g.color(Argb.withAlpha(C.accent, 0.5f * (1f - p))); g.strokeRound(-tw / 2, -th / 2, tw, th, 2f, 1f) }
            g.restore()
        }
        // 3. A flash as the last piece clicks in, then the scan: the drawing becomes the blueprint.
        run {
            val flash = (1f - abs((t - assemble) / 0.25f)).coerceIn(0f, 1f)
            if (flash > 0f) { g.save(); g.alpha(flash * 0.5f); g.color(Argb.rgb(0xFFFFFF)); g.fillRect(ax, ay, aw, ah); g.restore() }
            val scan = ((t - 3.3f) / 1.0f).coerceIn(0f, 1f)
            if (scan > 0f) {
                val edge = ay + ah * scan
                g.save(); g.clip(ax, ay, aw, edge - ay)
                g.color(Argb.rgb(0x06182A)); g.fillRect(ax, ay, aw, ah)
                g.alpha(0.95f); g.image("intro/turntable-blueprint.jpg", ax, ay, aw, ah)
                g.restore()
                g.color(Argb.withAlpha(C.deckA, 0.9f)); g.fillRect(ax - 10f, edge - 1f, aw + 20f, 2f)
                g.color(Argb.withAlpha(C.deckA, 0.18f)); g.fillRect(ax - 10f, edge - 14f, aw + 20f, 14f)
            }
        }
        // 4. The platter spins up under the coin.
        run {
            val s = ((t - 4.3f) / 1.2f).coerceIn(0f, 1f)
            if (s > 0f) {
                // The platter of the drawing: centre 32.2 % across and 49 % down, radius 26 % of the width.
                val cx = ax + aw * 0.322f; val cy = ay + ah * 0.490f; val r = aw * 0.262f
                val turns = (ease(s) * 3.2f + max(0f, t - 5.5f) * 1.5f) * 360f
                g.save(); g.alpha(min(1f, s * 2f))
                g.color(Argb.rgb(0x000000)); g.fillCircle(cx, cy, r * 0.97f)
                g.color(Argb.rgb(0xFFFFFF))
                g.strokeCircle(cx, cy, r * 0.97f, 2.4f)
                for (i in 0 until 48) {
                    val a = Math.toRadians((turns + i * 7.5).toDouble())
                    val r0 = r * 0.88f; val r1 = r * (if (i % 4 == 0) 0.97f else 0.93f)
                    g.line(cx + cos(a).toFloat() * r0, cy + sin(a).toFloat() * r0, cx + cos(a).toFloat() * r1, cy + sin(a).toFloat() * r1, if (i % 4 == 0) 1.6f else 1f)
                }
                g.color(Argb.withAlpha(Argb.rgb(0xFFFFFF), 0.35f))
                var gr = r * 0.8f; while (gr > r * 0.38f) { g.strokeCircle(cx, cy, gr, 0.7f); gr -= r * 0.05f }
                g.color(Argb.withAlpha(C.deckA, 0.9f)); g.fillCircle(cx, cy, r * 0.30f)
                val m = Math.toRadians(turns.toDouble())
                g.color(Argb.rgb(0xFFFFFF)); g.line(cx, cy, cx + cos(m).toFloat() * r * 0.3f, cy + sin(m).toFloat() * r * 0.3f, 2f)
                g.restore()
                // The coin lands on the label with a bounce.
                val cs = back(((t - 4.7f) / 0.8f)).coerceIn(0f, 1.25f)
                if (t > 4.7f) { g.save(); g.alpha(min(1f, (t - 4.7f) * 4f)); val cr = r * 0.30f * cs; g.image("intro/coin.png", cx - cr, cy - cr, cr * 2, cr * 2); g.restore() }
            }
        }
        // 5. The title.
        run {
            val a = ease((t - 4.9f) / 0.8f)
            if (a > 0f) {
                g.save(); g.alpha(a)
                g.color(C.ink); g.text("VTLoopz", 500f, 60f, 44f, true, 1)
                g.color(C.accent); g.text("TWO DECKS  ·  VINYL  ·  AUTO SYNC", 500f, 84f, 12f, true, 1)
                g.restore()
            }
        }
        g.color(Argb.withAlpha(C.muted, 0.8f)); g.text("tap to skip", LoopzScene.DW - 12f, LoopzScene.DH - 10f, 9f, false, 2)
        g.restore()
    }

    private fun abs(x: Float) = if (x < 0) -x else x

    override fun tap(x: Float, y: Float) { if (!finished) { finished = true; done() } }

    private companion object { const val TOTAL = 7.2f }
}
