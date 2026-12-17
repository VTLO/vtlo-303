package com.vtlo.loopz.ui

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** The guide shown at launch: six short pages, each with a little animated picture. */
class Guide(private val host: Host, private val done: () -> Unit) : Overlay() {
    private class Page(val title: String, val text: String, val art: Int)

    private val pages = listOf(
        Page("Two decks and a mixer", "VTLoopz is a virtual DJ booth. The waveforms on top scroll under a fixed playhead, deck A is on the left (cyan), deck B on the right (orange) and the mixer sits between them. The track list and the beat effects are at the bottom.", 0),
        Page("Load tracks", "Double-click a track in the list to load it on the free deck, or select it and press LOAD A or LOAD B. ADD TRACKS opens your own files (WAV, AIFF, AU and MP3 on desktop; any audio file on Android). Their tempo and beat grid are found for you. Amen breaks and drum and bass loops are built in.", 1),
        Page("Play it like vinyl", "Put a finger on the record to stop it, then move it to scratch: back and forth, as fast as you like. Let go and the motor spins it back up. PAUSE brakes the record down. The ring of the platter bends the pitch. CUE returns to the cue point, the eight pads set and recall hot cues, LOOP 1 2 4 8 repeats that many beats.", 2),
        Page("BPM auto sync", "The tempo of every track is detected on loading (1/2 and x2 fix an octave mistake). With AUTO SYNC on, a deck that starts next to a playing one takes over its tempo and lines up its beats. SYNC does it by hand, MASTER chooses which deck leads. The pitch fader stays free when SYNC is off.", 3),
        Page("The mixer", "Each channel has TRIM, a three-band EQ whose left end kills the band, a COLOR filter (low-pass to the left, high-pass to the right), a fader and a crossfader side (A, B or THRU). The crossfader curve is SMOOTH or SHARP. Beat FX adds echo, reverb, flanger or a roll on the master, locked to the tempo.", 4),
        Page("Keys and go", "Q W E: CUE, PLAY, SYNC of deck A. I O P: the same on deck B. Z and X move the crossfader. Up, down and Enter use the list (Shift+Enter loads deck B). The INTRO and GUIDE buttons in the top bar show these screens again.", 5),
    )
    private var page = 0
    private var start = -1L
    private var pageStart = 0L

    private val cardX = 150f; private val cardY = 90f; private val cardW = 700f; private val cardH = 440f

    override fun paint(g: Gfx, nowMs: Long) {
        if (start < 0) { start = nowMs; pageStart = nowMs }
        val t = (nowMs - pageStart) / 1000f
        g.color(Argb.withAlpha(Argb.rgb(0x000000), 0.78f)); g.fillRect(-200f, 0f, LoopzScene.DW + 400f, LoopzScene.DH)
        g.color(C.panel); g.fillRound(cardX, cardY, cardW, cardH, 12f)
        g.color(C.accent); g.strokeRound(cardX, cardY, cardW, cardH, 12f, 1.6f)
        val p = pages[page]
        // The picture.
        g.save(); g.clip(cardX + 20f, cardY + 20f, cardW - 40f, 150f)
        g.color(Argb.rgb(0x101012)); g.fillRect(cardX + 20f, cardY + 20f, cardW - 40f, 150f)
        art(g, p.art, cardX + cardW / 2, cardY + 95f, t)
        g.restore()
        g.color(C.ink); g.text(p.title, cardX + 28f, cardY + 208f, 22f, true, 0)
        // The text, wrapped.
        var y = cardY + 238f
        var line = ""
        for (word in p.text.split(" ")) {
            val trial = if (line.isEmpty()) word else "$line $word"
            if (g.textWidth(trial, 13f, false) > cardW - 56f) { g.color(Argb.rgb(0xC8C8C8)); g.text(line, cardX + 28f, y, 13f, false, 0); y += 20f; line = word } else line = trial
        }
        if (line.isNotEmpty()) { g.color(Argb.rgb(0xC8C8C8)); g.text(line, cardX + 28f, y, 13f, false, 0) }
        // Dots and buttons.
        for (i in pages.indices) { g.color(if (i == page) C.accent else Argb.rgb(0x4A4A4E)); g.fillCircle(cardX + cardW / 2 - (pages.size - 1) * 8f + i * 16f, cardY + cardH - 30f, 3.5f) }
        button(g, "SKIP", cardX + 20f, cardY + cardH - 46f, 80f, false)
        button(g, if (page == pages.size - 1) "START" else "NEXT", cardX + cardW - 120f, cardY + cardH - 46f, 100f, true)
        if (page > 0) button(g, "BACK", cardX + cardW - 210f, cardY + cardH - 46f, 80f, false)
        // The launch switch.
        val on = host.guideAtLaunch
        g.color(if (on) C.green else Argb.rgb(0x3A3A3E)); g.fillRound(cardX + 120f, cardY + cardH - 40f, 18f, 18f, 3f)
        if (on) { g.color(Argb.rgb(0x101010)); g.line(cardX + 124f, cardY + cardH - 31f, cardX + 128f, cardY + cardH - 26f, 2.2f); g.line(cardX + 128f, cardY + cardH - 26f, cardX + 135f, cardY + cardH - 37f, 2.2f) }
        g.color(C.muted); g.text("show at launch", cardX + 144f, cardY + cardH - 27f, 10f, false, 0)
    }

    private fun button(g: Gfx, s: String, x: Float, y: Float, w: Float, primary: Boolean) {
        g.color(if (primary) C.accent else Argb.rgb(0x2E2E32)); g.fillRound(x, y, w, 32f, 5f)
        g.color(if (primary) Argb.rgb(0x101010) else C.ink); g.text(s, x + w / 2, y + 21f, 12f, true, 1)
    }

    private fun art(g: Gfx, kind: Int, cx: Float, cy: Float, t: Float) {
        when (kind) {
            0 -> { // two decks and a mixer
                for (s in -1..1 step 2) {
                    val x = cx + s * 150f
                    val col = if (s < 0) C.deckA else C.deckB
                    g.color(col); g.strokeCircle(x, cy, 52f, 2f)
                    for (k in 0 until 12) { val a = Math.toRadians((t * 200.0 * -s + k * 30.0)); g.fillCircle(x + cos(a).toFloat() * 46f, cy + sin(a).toFloat() * 46f, 1.8f) }
                    g.color(Argb.rgb(0x0A0A0C)); g.fillCircle(x, cy, 40f); g.color(col); g.fillCircle(x, cy, 14f)
                }
                g.color(Argb.rgb(0x0A0A0C)); g.fillRound(cx - 50f, cy - 60f, 100f, 120f, 6f); g.color(C.edge); g.strokeRound(cx - 50f, cy - 60f, 100f, 120f, 6f, 1.2f)
                for (k in 0..3) { g.color(C.chrome); g.fillCircle(cx - 24f + (k % 2) * 48f, cy - 36f + (k / 2) * 30f, 8f) }
                g.color(C.accent); g.fillRect(cx - 12f + (sin(t * 2f) * 24f).toFloat(), cy + 38f, 24f, 10f)
            }
            1 -> { // a track list
                for (k in 0..4) {
                    val y = cy - 56f + k * 24f
                    g.color(if (k == 1) Argb.withAlpha(C.accent, 0.3f) else Argb.rgb(0x1C1C20)); g.fillRect(cx - 220f, y, 440f, 22f)
                    g.color(C.ink); g.fillRect(cx - 210f, y + 8f, 120f + (k * 37 % 80), 5f); g.color(C.muted); g.fillRect(cx + 40f, y + 8f, 60f, 5f); g.fillRect(cx + 150f, y + 8f, 40f, 5f)
                }
                val m = ((t * 0.7f) % 1f)
                g.color(C.deckA); g.fillRound(cx - 40f + 250f * m - 125f, cy - 28f + 24f * (m * 0.6f), 60f, 18f, 4f)
            }
            2 -> { // a finger on a record
                g.color(C.deckA); g.strokeCircle(cx, cy, 58f, 2f)
                g.color(Argb.rgb(0x0A0A0C)); g.fillCircle(cx, cy, 52f); g.color(Argb.rgb(0x2A2A2E)); for (k in 1..5) g.strokeCircle(cx, cy, 52f - k * 7f, 0.8f)
                val sw = (sin(t * 3.0) * 40.0).toFloat()
                g.color(C.accent); g.line(cx - 6f, cy + 40f, cx - 6f, cy + 40f, 1f)
                val a = Math.toRadians(sw.toDouble() - 90.0)
                g.color(C.ink); g.line(cx, cy, cx + cos(a).toFloat() * 50f, cy + sin(a).toFloat() * 50f, 2.4f)
                g.color(Argb.withAlpha(C.accent, 0.85f)); g.fillCircle(cx + cos(a).toFloat() * 34f, cy + sin(a).toFloat() * 34f, 9f)
            }
            3 -> { // two beat grids sliding into line
                val off = (1f - (t * 0.5f).coerceIn(0f, 1f)) * 36f * sin(t * 3f)
                for (k in 0..10) { g.color(Argb.withAlpha(C.deckA, 0.9f)); g.fillRect(cx - 220f + k * 44f, cy - 46f, 2f, 40f); g.color(Argb.withAlpha(C.deckB, 0.9f)); g.fillRect(cx - 220f + k * 44f + off, cy + 6f, 2f, 40f) }
                g.color(C.green); g.text("BEATS LOCKED", cx, cy + 4f, 11f, true, 1)
            }
            4 -> { // knobs and faders
                for (k in 0..5) { val x = cx - 125f + k * 50f; g.color(C.chrome); g.fillCircle(x, cy - 20f, 15f); val a = Math.toRadians((135 + 270 * (0.5 + 0.5 * sin(t + k))).toDouble()); g.color(Argb.rgb(0x101010)); g.line(x, cy - 20f, x + cos(a).toFloat() * 12f, cy - 20f + sin(a).toFloat() * 12f, 2.4f) }
                g.color(Argb.rgb(0x050506)); g.fillRound(cx - 130f, cy + 34f, 260f, 6f, 3f); g.color(C.chrome); g.fillRound(cx - 12f + (sin(t * 1.5f) * 100f).toFloat(), cy + 26f, 24f, 22f, 3f)
            }
            else -> { // keys
                val keys = "QWE   IOP"
                for ((k, ch) in keys.withIndex()) { if (ch == ' ') continue; val x = cx - 160f + k * 36f; g.color(Argb.rgb(0x2E2E32)); g.fillRound(x, cy - 16f, 30f, 30f, 5f); g.color(if (((t * 2f).toInt() % 6) == k % 3) C.accent else C.edge); g.strokeRound(x, cy - 16f, 30f, 30f, 5f, 1.4f); g.color(C.ink); g.text(ch.toString(), x + 15f, cy + 5f, 14f, true, 1) }
            }
        }
    }

    override fun tap(x: Float, y: Float) {
        val by = cardY + cardH - 46f
        if (y in by..(by + 32f)) {
            when {
                x in (cardX + 20f)..(cardX + 100f) -> { done(); return }
                x in (cardX + cardW - 120f)..(cardX + cardW - 20f) -> { if (page == pages.size - 1) done() else { page++; pageStart = Time.now }; return }
                page > 0 && x in (cardX + cardW - 210f)..(cardX + cardW - 130f) -> { page--; pageStart = Time.now; return }
            }
        }
        if (x in (cardX + 118f)..(cardX + 260f) && y in (by + 4f)..(by + 34f)) { host.guideAtLaunch = !host.guideAtLaunch; return }
    }
}
