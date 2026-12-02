package com.vtlo.loopz.ui

import com.vtlo.loopz.Deck
import com.vtlo.loopz.Track
import com.vtlo.loopz.WaveBins
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The waveform colour of one column: the deck's colour, brighter where there is more treble, deeper where there is more bass. */
private fun waveColor(base: Int, hi: Float, lo: Float, dim: Boolean): Int {
    var c = Argb.mix(Argb.mix(base, Argb.rgb(0x101018), 0.35f * lo), Argb.rgb(0xFFFFFF), (hi * 1.8f).coerceIn(0f, 0.8f))
    if (dim) c = Argb.mix(c, Argb.rgb(0x0A0A0C), 0.55f)
    return c
}

/** The scrolling waveform of both decks, one above the other, with beat lines, cue flags and the playhead in the middle. */
class WaveStrip(private val decks: Array<Deck>, private val seconds: () -> Float) : Ctl() {
    private var dragDeck = -1
    private var lastX = 0f
    override fun paint(g: Gfx) {
        g.color(C.mixer); g.fillRect(x, y, w, h)
        val rowH = h / 2f
        for (i in 0..1) paintDeck(g, decks[i], i, y + i * rowH, rowH)
        // The playhead.
        g.color(Argb.withAlpha(C.ink, 0.9f)); g.fillRect(x + w / 2 - 0.8f, y, 1.6f, h)
        g.color(C.edge); g.fillRect(x, y + rowH - 0.5f, w, 1f)
    }

    private fun paintDeck(g: Gfx, d: Deck, i: Int, y0: Float, rowH: Float) {
        val t = d.track
        val base = C.deck(i)
        g.save(); g.clip(x, y0, w, rowH)
        g.color(Argb.mix(C.mixer, base, 0.04f)); g.fillRect(x, y0, w, rowH)
        if (t == null) { g.color(C.muted); g.text("LOAD A TRACK ON DECK ${"AB"[i]}", x + w / 2, y0 + rowH / 2 + 4f, 11f, true, 1); g.restore(); return }
        val bins = t.bins
        val rate = t.rate
        val win = seconds().toDouble()
        val framesPerPx = win * rate / w
        val pos = d.position
        val mid = y0 + rowH / 2
        val amp = rowH / 2 - 3f
        if (bins != null) {
            var cx = 0
            while (cx < w.toInt()) {
                val f0 = pos + (cx - w / 2) * framesPerPx
                val b0 = Math.floor(f0 / WaveBins.BIN).toInt(); val b1 = Math.floor((f0 + framesPerPx) / WaveBins.BIN).toInt()
                var a = 0f; var hi = 0f; var lo = 0f; var n = 0
                for (b in b0..max(b0, b1)) { a = max(a, bins.amp(b)); hi += bins.hi(b); lo += bins.lo(b); n++ }
                if (f0 + framesPerPx >= 0 && f0 < t.frames && a > 0f) {
                    val hh = max(1f, a * amp)
                    g.color(waveColor(base, hi / n, lo / n, cx < w / 2))
                    g.fillRect(x + cx, mid - hh, 1f, hh * 2)
                }
                cx++
            }
        }
        // Beat lines: a bar line (every fourth beat) is brighter.
        val bf = t.beatFrames
        if (bf > 0) {
            val first = t.firstBeat * rate
            val from = Math.floor((pos - w / 2 * framesPerPx - first) / bf).toLong()
            val to = Math.ceil((pos + w / 2 * framesPerPx - first) / bf).toLong()
            for (k in from..to) {
                val px = x + w / 2 + ((first + k * bf - pos) / framesPerPx).toFloat()
                if (px < x || px > x + w) continue
                g.color(Argb.withAlpha(C.ink, if (k % 4 == 0L) 0.5f else 0.2f)); g.fillRect(px, y0, 1f, rowH)
            }
        }
        // The loop and the cues.
        if (d.loopOn && d.loopOut > d.loopIn) {
            val a = x + w / 2 + ((d.loopIn - pos) / framesPerPx).toFloat(); val b = x + w / 2 + ((d.loopOut - pos) / framesPerPx).toFloat()
            g.color(Argb.withAlpha(C.green, 0.22f)); g.fillRect(max(a, x), y0, max(0f, min(b, x + w) - max(a, x)), rowH)
        }
        for (k in 0 until Deck.HOT_CUES) {
            val c = d.hotCues[k]; if (c < 0) continue
            val px = x + w / 2 + ((c - pos) / framesPerPx).toFloat()
            if (px < x || px > x + w) continue
            g.color(CUE_COLORS[k]); g.fillRect(px - 1f, y0, 2f, rowH); g.fillRect(px, y0, 11f, 10f)
            g.color(Argb.rgb(0x000000)); g.text("${k + 1}", px + 5.5f, y0 + 8f, 8f, true, 1)
        }
        g.restore()
    }

    // Dragging the strip scrubs the record under the hand.
    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean {
        val i = if (py < y + h / 2) 0 else 1
        if (decks[i].track == null) return false
        dragDeck = i; lastX = px; decks[i].touch(); return true
    }
    override fun drag(id: Int, px: Float, py: Float) {
        if (dragDeck < 0) return
        val d = decks[dragDeck]
        val t = d.track ?: return
        d.scratch(-(px - lastX) * seconds() * t.rate / w.toDouble()); lastX = px
    }
    override fun release(id: Int, px: Float, py: Float) { if (dragDeck >= 0) { decks[dragDeck].release(); dragDeck = -1 } }

    companion object {
        val CUE_COLORS = intArrayOf(0xFF3B30, 0xFF9F0A, 0xFFE620, 0x34C759, 0x30D5C8, 0x0A84FF, 0xBF5AF2, 0xFF2D95).map { Argb.rgb(it) }.toIntArray()
    }
}

/** The whole track in one strip with the playhead; a tap or a drag moves the playhead. */
class Overview(private val deck: Deck, private val color: Int) : Ctl() {
    private var cacheTrack: Track? = null
    private var cache = FloatArray(0)
    private var cacheHi = FloatArray(0)
    private var cols = 0

    private fun build(t: Track) {
        val n = w.toInt().coerceAtLeast(10)
        val bins = t.bins ?: return
        cache = FloatArray(n); cacheHi = FloatArray(n); cols = n
        for (c in 0 until n) {
            val a = (c.toLong() * bins.size / n).toInt(); val b = max(a + 1, ((c + 1).toLong() * bins.size / n).toInt())
            var m = 0f; var hi = 0f
            for (k in a until min(b, bins.size)) { m = max(m, bins.amp(k)); hi += bins.hi(k) }
            cache[c] = m; cacheHi[c] = hi / (b - a)
        }
        cacheTrack = t
    }

    override fun paint(g: Gfx) {
        g.color(Argb.rgb(0x0A0A0C)); g.fillRect(x, y, w, h)
        val t = deck.track ?: return
        if (cacheTrack !== t || cols != w.toInt().coerceAtLeast(10)) build(t)
        val frac = (deck.position / t.frames).coerceIn(0.0, 1.0).toFloat()
        val mid = y + h / 2
        for (c in 0 until cols) {
            val hh = max(0.5f, cache[c] * (h / 2 - 1f))
            g.color(waveColor(color, cacheHi[c], 0f, c.toFloat() / cols < frac))
            g.fillRect(x + c * (w / cols), mid - hh, w / cols + 0.3f, hh * 2)
        }
        for (k in 0 until Deck.HOT_CUES) { val c = deck.hotCues[k]; if (c >= 0) { g.color(WaveStrip.CUE_COLORS[k]); g.fillRect(x + (c / t.frames).toFloat() * w - 0.5f, y, 1.5f, h) } }
        g.color(C.ink); g.fillRect(x + frac * w - 1f, y - 1f, 2f, h + 2f)
    }

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean { seekTo(px); return true }
    override fun drag(id: Int, px: Float, py: Float) = seekTo(px)
    private fun seekTo(px: Float) { val t = deck.track ?: return; deck.seek(((px - x) / w).coerceIn(0f, 1f) * t.frames.toDouble()) }
}
