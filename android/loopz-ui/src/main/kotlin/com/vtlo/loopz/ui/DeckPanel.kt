package com.vtlo.loopz.ui

import com.vtlo.loopz.Deck
import com.vtlo.loopz.LoopzEngine
import kotlin.math.abs

/** One deck: title and tempo, the overview, the turntable, the pitch fader, the transport, the loops and the eight cues. */
class DeckPanel(private val scene: LoopzScene, private val engine: LoopzEngine, private val i: Int) {
    private val deck: Deck = engine.decks[i]
    private val color = C.deck(i)
    private var x0 = 0f; private var y0 = 0f

    private fun clock(seconds: Double): String {
        val s = abs(seconds)
        return (if (seconds < 0) "-" else "") + "%02d:%04.1f".format(s.toInt() / 60, s % 60)
    }

    fun build(ctls: MutableList<Ctl>, left: Float, top: Float) {
        x0 = left; y0 = top
        val panelW = 368f
        ctls.add(object : Ctl() {
            override val interactive = false
            override fun paint(g: Gfx) {
                g.color(C.panel); g.fillRound(x0, y0, panelW, 356f, 6f)
                g.color(color); g.strokeRound(x0, y0, panelW, 356f, 6f, 1.6f)
                val t = deck.track
                g.color(color); g.fillRect(x0 + 1f, y0 + 6f, 3f, 30f)
                g.color(C.ink)
                g.text(ellipsize(g, t?.title ?: "no track loaded", 215f, 13f, true), x0 + 12f, y0 + 20f, 13f, true, 0)
                g.color(C.muted); g.text(ellipsize(g, t?.artist ?: "drop a file here or double-click a track", 215f, 10f, false), x0 + 12f, y0 + 35f, 10f, false, 0)
                // The tempo as it plays, large; under it the fader's percentage.
                val bpm = deck.bpmNow
                g.color(if (deck.sync) C.green else C.ink)
                g.text(if (bpm > 0f) "%.1f".format(bpm) else "---", x0 + panelW - 10f, y0 + 24f, 22f, true, 2)
                val pct = (deck.ratio - 1.0) * 100.0
                g.color(C.muted); g.text((if (pct >= 0) "+" else "") + "%.1f%%".format(pct) + (if (deck.sync) "  SYNC" else ""), x0 + panelW - 10f, y0 + 37f, 9f, false, 2)
                // The pitch scale labels.
                val fx = x0 + 346f
                g.color(C.muted)
                g.text("+${deck.range}", fx, y0 + 96f, 7.5f, true, 0); g.text("0", fx, y0 + 191f, 7.5f, true, 0); g.text("-${deck.range}", fx, y0 + 288f, 7.5f, true, 0)
            }
        }.place(x0, y0, panelW, 356f))
        // The ½ and ×2 fixes for a tempo found an octave away.
        ctls.add(Btn({ "1/2" }, onDown = { deck.track?.let { t -> t.bpm = t.bpm / 2 } }, textSize = 8f).place(x0 + 230f, y0 + 8f, 26f, 16f))
        ctls.add(Btn({ "x2" }, onDown = { deck.track?.let { t -> t.bpm = t.bpm * 2 } }, textSize = 8f).place(x0 + 258f, y0 + 8f, 26f, 16f))
        ctls.add(Overview(deck, color).place(x0 + 8f, y0 + 46f, panelW - 16f, 20f))
        ctls.add(Platter(deck, color, { clock(deck.position / (deck.track?.rate ?: 44100)) }, { deck.track?.let { t -> clock(-(t.frames - deck.position) / t.rate) } ?: "" }).place(x0 + 14f, y0 + 72f, 228f, 228f))
        // The pitch fader (up = faster) with its range.
        ctls.add(VFader(deck.pitch / 2f + 0.5f, color, { deck.pitch = (it - 0.5f) * 2f; if (abs(deck.pitch) < 0.012f) deck.pitch = 0f }).place(x0 + 304f, y0 + 80f, 40f, 216f))
        ctls.add(Btn({ "±${deck.range}%" }, onDown = { deck.range = when (deck.range) { 8 -> 16; 16 -> 50; else -> 8 } }, textSize = 9f).place(x0 + 300f, y0 + 304f, 48f, 18f))
        ctls.add(Btn({ "RESET" }, onDown = { deck.pitch = 0f }, textSize = 7.5f).place(x0 + 250f, y0 + 304f, 44f, 18f))
        // Transport.
        val ty = y0 + 304f
        ctls.add(Btn({ "CUE" }, onDown = { deck.cueDown() }, onUp = { deck.cueUp() }, litColor = C.accent, textSize = 11f).place(x0 + 8f, ty, 52f, 22f))
        ctls.add(Btn({ if (deck.playing) "PAUSE" else "PLAY" }, onDown = { engine.playPause(i) }, lit = { deck.playing }, litColor = C.green, textSize = 11f).place(x0 + 64f, ty, 62f, 22f))
        ctls.add(Btn({ "SYNC" }, onDown = { if (deck.sync) engine.syncOff(i) else engine.syncOn(i) }, lit = { deck.sync }, litColor = C.green, textSize = 10f).place(x0 + 130f, ty, 52f, 22f))
        ctls.add(Btn({ "MASTER" }, onDown = { engine.masterDeck = i }, lit = { engine.masterDeck == i }, litColor = C.accent, textSize = 8.5f).place(x0 + 186f, ty, 58f, 22f))
        // Loops: four buttons in the column between the record and the pitch fader (beats).
        ctls.add(object : Ctl() {
            override val interactive = false
            override fun paint(g: Gfx) { g.color(C.muted); g.text("LOOP", x0 + 272f, y0 + 90f, 8f, true, 1); g.text("beats", x0 + 272f, y0 + 99f, 7f, false, 1) }
        }.place(x0, y0, 1f, 1f))
        for ((k, b) in doubleArrayOf(1.0, 2.0, 4.0, 8.0).withIndex()) {
            ctls.add(Btn({ "${b.toInt()}" }, onDown = { deck.autoLoop(b) },
                lit = { deck.loopOn && deck.track?.let { t -> abs((deck.loopOut - deck.loopIn) - b * t.beatFrames) < 2.0 } == true }, litColor = C.green, textSize = 11f).place(x0 + 248f, y0 + 106f + k * 28f, 48f, 24f))
        }
        // The eight hot cues: tap to set (on the beat) or to jump, double-tap to clear.
        for (k in 0 until Deck.HOT_CUES) {
            ctls.add(object : Ctl() {
                override fun paint(g: Gfx) {
                    val set = deck.hotCues[k] >= 0
                    val c = WaveStrip.CUE_COLORS[k]
                    g.color(if (set) Argb.mix(C.panel2, c, 0.75f) else Argb.rgb(0x2A2A2E)); g.fillRound(x, y, w, h, 3f)
                    g.color(if (set) c else C.edge); g.strokeRound(x, y, w, h, 3f, 1f)
                    g.color(if (set) Argb.rgb(0x101010) else C.muted); g.text("${k + 1}", x + w / 2, y + h / 2 + 3.5f, 9f, true, 1)
                }
                override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean { if (clicks >= 2) deck.clearHotCue(k) else deck.hotCue(k); return false }
            }.place(x0 + 8f + k * 44f, y0 + 330f, 40f, 20f))
        }
    }

    fun paintOver(g: Gfx) {}

    private fun ellipsize(g: Gfx, s: String, maxW: Float, size: Float, bold: Boolean): String {
        if (g.textWidth(s, size, bold) <= maxW) return s
        var t = s
        while (t.length > 3 && g.textWidth("$t…", size, bold) > maxW) t = t.dropLast(1)
        return "$t…"
    }
}
