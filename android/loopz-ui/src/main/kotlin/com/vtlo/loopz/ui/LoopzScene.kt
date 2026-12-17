package com.vtlo.loopz.ui

import com.vtlo.loopz.BeatFx
import com.vtlo.loopz.Deck
import com.vtlo.loopz.Library
import com.vtlo.loopz.LibraryEntry
import com.vtlo.loopz.LoopzEngine
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** What the scene needs from the app around it. */
interface Host {
    /** Opens the file picker; the app adds the chosen tracks to the library. */
    fun addTracks()
    /** Whether the guide is shown at every launch (kept by the app). */
    var guideAtLaunch: Boolean
    /** The pictures of the intro: their pixel sizes, or null when absent. */
    fun imageSize(name: String): Pair<Int, Int>?
}

/**
 * VTLoopz: two decks with turntables, a Pioneer-style mixer between them, scrolling waveforms above, the track list and the beat
 * effects below. Everything is drawn through [Gfx] in design units ([DW] x [DH]) and driven by pointers with ids (touch or mouse).
 */
class LoopzScene(val engine: LoopzEngine, val library: Library, private val host: Host) {
    private val ctls = ArrayList<Ctl>()        // the deck page
    private val topCtls = ArrayList<Ctl>()     // always: the top bar
    private val bottomCtls = ArrayList<Ctl>()  // always: the library and the quick effects
    private var studio = StudioPage(engine, DW)
    /** The design width: 1000 for the classic shape, wider when the screen is (the mixer, the strip and the library take the room). */
    var dw = DW
        private set
    private var page = 0                       // 0 = decks, 1 = studio
    private val captured = HashMap<Int, Ctl>()
    private val deckPanels = ArrayList<DeckPanel>()
    private var overlay: Overlay? = null
    private var toastText = ""
    private var toastUntil = 0L
    private var zoom = 1 // 0 = 4 s, 1 = 8 s, 2 = 16 s
    private val windowSeconds = { floatArrayOf(4f, 8f, 16f)[zoom] }

    // Library state
    private var query = ""
    private var searching = false
    private var selected = 0
    private var scroll = 0f
    private var lastClickMs = 0L
    private var lastClickRow = -1

    private val listX = 8f; private val listY = 518f; private var listW = 700f; private val listH = 138f
    private val bx get() = listX + listW - 262f
    private val kx get() = listW / 700f
    private val rowH = 16f

    init {
        build()
        overlay = Intro(host) { overlay = if (host.guideAtLaunch) Guide(host) { overlay = null } else null }
    }

    /** Fits the scene to a screen of this shape (width / height): wide screens get a wider design, narrow ones keep the classic one. */
    fun layout(aspect: Float) {
        val w = (DH * aspect).coerceIn(DW, MAX_DW)
        if (kotlin.math.abs(w - dw) < 0.5f) return
        dw = w
        build()
    }

    private fun build() {
        ctls.clear(); topCtls.clear(); bottomCtls.clear(); deckPanels.clear(); captured.clear()
        studio = StudioPage(engine, dw)
        listW = dw - 300f
        // The scrolling waveforms.
        ctls.add(WaveStrip(engine.decks, windowSeconds).place(8f, 34f, dw - 16f, 116f))
        ctls.add(Btn({ "ZOOM ${floatArrayOf(4f, 8f, 16f)[zoom].toInt()}s" }, onDown = { zoom = (zoom + 1) % 3 }, textSize = 8.5f).place(dw - 82f, 36f, 72f, 16f))
        for (i in 0..1) {
            val p = DeckPanel(this, engine, i)
            deckPanels.add(p)
            p.build(ctls, if (i == 0) 8f else dw - 376f, 156f)
        }
        buildMixer()
        val deckCount = ctls.size
        buildLibrary(); buildFx()
        for (c in ctls.subList(deckCount, ctls.size)) bottomCtls.add(c)
        while (ctls.size > deckCount) ctls.removeAt(ctls.size - 1)
        buildTop()
    }

    fun toast(msg: String) { toastText = msg; toastUntil = Time.now + 3200 }

    /** Loads library entry [e] on deck [i] in the background; the deck takes it when it is ready. */
    fun loadOn(e: LibraryEntry, i: Int) {
        toast("Loading ${e.title}…")
        thread(name = "loopz-load", isDaemon = true) {
            try {
                val t = e.load()
                engine.load(i, t)
                toast("${"AB"[i]}: ${e.title}  ${"%.1f".format(t.bpm)} BPM")
            } catch (ex: Throwable) { toast("Could not load ${e.title}") }
        }
    }

    // ─── Top bar ───
    private fun buildTop() {
        topCtls.add(Btn({ "STUDIO" }, onDown = { page = 1 - page }, lit = { page == 1 }, litColor = C.pink, textSize = 9f).place(dw - 390f, 6f, 84f, 20f))
        topCtls.add(Btn({ "AUTO SYNC" }, onDown = { engine.autoSync = !engine.autoSync }, lit = { engine.autoSync }, litColor = C.green, textSize = 9f).place(dw - 300f, 6f, 82f, 20f))
        topCtls.add(Btn({ "MASTER: ${"AB"[engine.masterDeck.coerceIn(0, 1)]}" }, onDown = { engine.masterDeck = 1 - engine.masterDeck }, textSize = 9f).place(dw - 212f, 6f, 78f, 20f))
        topCtls.add(Btn({ "GUIDE" }, onDown = { overlay = Guide(host) { overlay = null } }, textSize = 9f).place(dw - 128f, 6f, 56f, 20f))
        topCtls.add(Btn({ "INTRO" }, onDown = { overlay = Intro(host) { overlay = null } }, textSize = 9f).place(dw - 66f, 6f, 58f, 20f))
    }

    // ─── Mixer ───
    private fun buildMixer() {
        val x0 = 382f; val y0 = 156f
        val mixW = dw - 764f
        val cxs = floatArrayOf(x0 + 50f, x0 + mixW - 50f)
        for (ch in 0..1) {
            val c = engine.channels[ch]
            val cx = cxs[ch]
            fun knob(label: String, y: Float, v: () -> Float, set: (Float) -> Unit, def: Float, ring: Int, fmt: (Float) -> String = { "" }) {
                ctls.add(Knob(label, v(), def, ring, fmt, set).place(cx - 30f, y, 60f, 46f))
            }
            knob("TRIM", y0 + 16f, { c.trim }, { c.trim = it }, 0.5f, Argb.rgb(0xDDDDDD))
            knob("HI", y0 + 62f, { c.hi }, { c.hi = it }, 0.5f, Argb.rgb(0xF7B73C))
            knob("MID", y0 + 108f, { c.mid }, { c.mid = it }, 0.5f, Argb.rgb(0x6FD66F))
            knob("LOW", y0 + 154f, { c.low }, { c.low = it }, 0.5f, Argb.rgb(0x4FB0FF))
            knob("COLOR", y0 + 200f, { c.color }, { c.color = it }, 0.5f, C.pink)
            ctls.add(Btn({ listOf("THRU", "A", "B")[c.assign] }, onDown = { c.assign = (c.assign + 1) % 3 }, textSize = 8.5f).place(cx - 28f, y0 + 250f, 56f, 18f))
            ctls.add(Meter({ c.peakL }).place(cx - 36f, y0 + 274f, 5f, 52f))
            ctls.add(Meter({ c.peakR }).place(cx - 29f, y0 + 274f, 5f, 52f))
            ctls.add(VFader(c.fader, C.deck(ch), { c.fader = it }).place(cx - 14f, y0 + 272f, 40f, 56f))
        }
        // The master column.
        val mx = x0 + mixW / 2
        ctls.add(Knob("MASTER", engine.masterLevel, 0.75f, Argb.rgb(0xDDDDDD), { "" }) { engine.masterLevel = it }.place(mx - 26f, y0 + 16f, 52f, 46f))
        ctls.add(Knob("BALANCE", engine.balance, 0.5f, Argb.rgb(0xDDDDDD), { "" }) { engine.balance = it }.place(mx - 26f, y0 + 62f, 52f, 46f))
        ctls.add(Meter({ engine.peakL }).place(mx - 10f, y0 + 116f, 8f, 124f))
        ctls.add(Meter({ engine.peakR }).place(mx + 2f, y0 + 116f, 8f, 124f))
        ctls.add(Btn({ if (engine.crossfaderCurve == 0) "SMOOTH" else "SHARP" }, onDown = { engine.crossfaderCurve = 1 - engine.crossfaderCurve }, textSize = 8f).place(mx - 24f, y0 + 250f, 48f, 18f))
        ctls.add(HFader(engine.crossfader) { engine.crossfader = it }.place(x0 + 14f, y0 + 330f, mixW - 28f, 22f))
    }

    // ─── Library ───
    private val visibleRows get() = ((listH - 44f) / rowH).toInt()

    private fun shown(): List<LibraryEntry> = library.filtered(query)

    private fun buildLibrary() {
        ctls.add(object : Ctl() {
            override fun paint(g: Gfx) {
                g.color(C.panel); g.fillRound(listX, listY, listW, listH, 6f)
                g.color(C.edge); g.strokeRound(listX, listY, listW, listH, 6f, 1f)
                g.color(C.muted); g.text("LIBRARY", listX + 10f, listY + 15f, 10f, true, 0)
                g.color(if (searching) C.accent else Argb.rgb(0x2A2A2E)); g.fillRound(listX + 78f, listY + 4f, listW - 350f, 18f, 4f)
                g.color(if (searching) Argb.rgb(0x101010) else C.ink)
                g.text(if (query.isEmpty() && !searching) "search (click, then type)" else query + if (searching && (Time.now / 500) % 2 == 0L) "|" else "", listX + 86f, listY + 16.5f, 10f, false, 0)
                val colTitle = listX + 12f; val colArtist = listX + 330f * kx; val colBpm = listX + 560f * kx; val colLen = listX + 640f * kx
                g.color(C.muted); g.text("title", colTitle, listY + 36f, 8.5f, true, 0); g.text("artist", colArtist, listY + 36f, 8.5f, true, 0)
                g.text("bpm", colBpm, listY + 36f, 8.5f, true, 0); g.text("time", colLen, listY + 36f, 8.5f, true, 0)
                val list = shown()
                g.save(); g.clip(listX + 2f, listY + 40f, listW - 4f, listH - 42f)
                val first = (scroll / rowH).toInt()
                for (k in first until min(list.size, first + visibleRows + 2)) {
                    val ry = listY + 40f + k * rowH - scroll
                    val e = list[k]
                    if (k == selected) { g.color(Argb.withAlpha(C.accent, 0.22f)); g.fillRect(listX + 3f, ry, listW - 6f, rowH) }
                    else if (k % 2 == 1) { g.color(Argb.rgb(0x232327)); g.fillRect(listX + 3f, ry, listW - 6f, rowH) }
                    val loadedOn = engine.decks.indexOfFirst { it.track?.id == e.id }
                    g.color(if (loadedOn == 0) C.deckA else if (loadedOn == 1) C.deckB else C.ink)
                    g.text(ellipsize(g, e.title, 300f * kx), colTitle, ry + 11.5f, 10f, loadedOn >= 0, 0)
                    g.color(C.muted); g.text(ellipsize(g, e.artist, 210f * kx), colArtist, ry + 11.5f, 10f, false, 0)
                    g.color(C.ink); g.text(if (e.bpm > 0f) "%.1f".format(e.bpm) else "...", colBpm, ry + 11.5f, 10f, false, 0)
                    g.color(C.muted); g.text(if (e.seconds > 0) "%d:%02d".format(e.seconds.toInt() / 60, e.seconds.toInt() % 60) else "", colLen, ry + 11.5f, 10f, false, 0)
                }
                g.restore()
                if (list.isEmpty()) { g.color(C.muted); g.text("no track: ADD TRACKS", listX + listW / 2, listY + 90f, 11f, true, 1) }
            }

            override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean {
                if (py < listY + 24f) { searching = px in (listX + 78f)..(bx - 10f); return false }
                searching = false
                val row = ((py - listY - 40f + scroll) / rowH).toInt()
                val list = shown()
                if (row in list.indices) {
                    val double = clicks >= 2 || (Time.now - lastClickMs < 380 && row == lastClickRow)
                    selected = row; lastClickMs = Time.now; lastClickRow = row
                    if (double) { val target = engine.decks.indexOfFirst { !it.playing }.let { if (it < 0) 0 else it }; loadOn(list[row], target) }
                }
                dragY = py; return true
            }
            private var dragY = 0f
            override fun drag(id: Int, px: Float, py: Float) { scroll = (scroll - (py - dragY)).coerceIn(0f, max(0f, shown().size * rowH - (listH - 44f))); dragY = py }
            override fun wheel(px: Float, py: Float, steps: Int) { scroll = (scroll + steps * rowH * 2).coerceIn(0f, max(0f, shown().size * rowH - (listH - 44f))) }
            override fun contains(px: Float, py: Float) = px in listX..(listX + listW) && py in listY..(listY + listH) && !(py < listY + 24f && px > bx - 8f)
        })
        ctls.add(Btn({ "LOAD A" }, onDown = { shown().getOrNull(selected)?.let { loadOn(it, 0) } }, litColor = C.deckA, textSize = 9f).place(bx, listY + 4f, 60f, 18f))
        ctls.add(Btn({ "LOAD B" }, onDown = { shown().getOrNull(selected)?.let { loadOn(it, 1) } }, litColor = C.deckB, textSize = 9f).place(bx + 64f, listY + 4f, 60f, 18f))
        ctls.add(Btn({ "ADD TRACKS" }, onDown = { host.addTracks() }, textSize = 9f).place(bx + 130f, listY + 4f, 128f, 18f))
    }

    private fun ellipsize(g: Gfx, s: String, maxW: Float): String {
        if (g.textWidth(s, 10f, false) <= maxW) return s
        var t = s
        while (t.length > 3 && g.textWidth("$t…", 10f, false) > maxW) t = t.dropLast(1)
        return "$t…"
    }

    // ─── Beat FX ───
    private fun buildFx() {
        val x0 = dw - 286f; val y0 = 518f
        ctls.add(object : Ctl() {
            override val interactive = false
            override fun paint(g: Gfx) {
                g.color(C.mixer); g.fillRound(x0, y0, 278f, 138f, 6f)
                g.color(C.edge); g.strokeRound(x0, y0, 278f, 138f, 6f, 1f)
                g.color(C.ink); g.text("BEAT FX", x0 + 10f, y0 + 15f, 10f, true, 0)
                g.color(C.muted); g.text("${BeatFx.DIVISIONS[engine.fx.division].label} beat", x0 + 268f, y0 + 15f, 9f, false, 2)
            }
        }.place(x0, y0, 278f, 138f))
        BeatFx.Kind.entries.forEachIndexed { i, k ->
            ctls.add(Btn({ k.label }, onDown = { engine.fx.kind = k }, lit = { engine.fx.kind == k }, litColor = C.accent, textSize = 8.5f).place(x0 + 8f + i * 67f, y0 + 24f, 63f, 20f))
        }
        BeatFx.DIVISIONS.forEachIndexed { i, d ->
            ctls.add(Btn({ d.label }, onDown = { engine.fx.division = i }, lit = { engine.fx.division == i }, litColor = C.deckA, textSize = 9f).place(x0 + 8f + (i % 3) * 52f, y0 + 50f + (i / 3) * 26f, 48f, 22f))
        }
        ctls.add(Knob("LEVEL/DEPTH", engine.fx.depth, 0.5f, C.accent, { "" }) { engine.fx.depth = it }.also { it.source = { engine.fx.depth } }.place(x0 + 168f, y0 + 48f, 100f, 46f))
        ctls.add(Btn({ if (engine.fx.on) "ON" else "OFF" }, onDown = { engine.fx.on = !engine.fx.on }, lit = { engine.fx.on }, litColor = Argb.rgb(0x3D8BFF), textSize = 13f).place(x0 + 8f, y0 + 106f, 260f, 26f))
    }

    // ─── Frame ───
    fun paint(g: Gfx, nowMs: Long) {
        Time.now = nowMs
        g.color(C.bg); g.fillRect(0f, 0f, dw, DH)
        // Top bar.
        g.color(Argb.rgb(0x0B0B0D)); g.fillRect(0f, 0f, dw, 30f)
        g.image("intro/coin.png", 8f, 3f, 24f, 24f)
        g.color(C.ink); g.text("VTLoopz", 40f, 21f, 15f, true, 0)
        g.color(C.muted); g.text("two decks · vinyl · auto sync", 128f, 20f, 9f, false, 0)
        for (c in pageCtls()) if (c.visible) c.paint(g)
        if (page == 0) {
            for (p in deckPanels) p.paintOver(g)
            g.color(C.muted); g.text("MIXER", dw / 2, 156f + 11f, 8.5f, true, 1)
        }
        if (nowMs < toastUntil) {
            val w = g.textWidth(toastText, 11f, true) + 28f
            g.color(Argb.rgb(0x000000)); g.save(); g.alpha(0.86f); g.fillRound(dw / 2 - w / 2, 500f - 30f, w, 24f, 12f); g.restore()
            g.color(C.accent); g.strokeRound(dw / 2 - w / 2, 500f - 30f, w, 24f, 12f, 1.2f)
            g.color(C.ink); g.text(toastText, dw / 2, 500f - 14f, 11f, true, 1)
        }
        overlay?.let { g.save(); g.translate((dw - DW) / 2f, 0f); it.paint(g, nowMs); g.restore() }
    }

    // ─── Input ───
    private fun pageCtls(): List<Ctl> = if (page == 0) ctls + bottomCtls + topCtls else studio.ctls + bottomCtls + topCtls
    private fun hit(x: Float, y: Float): Ctl? = pageCtls().lastOrNull { it.visible && it.interactive && it.contains(x, y) }

    fun pointerDown(id: Int, x: Float, y: Float, clicks: Int = 1) {
        overlay?.let { it.tap(x - (dw - DW) / 2f, y); return }
        searching = false
        val c = hit(x, y) ?: return
        if (c.press(id, x, y, clicks)) captured[id] = c
    }

    fun pointerMove(id: Int, x: Float, y: Float) { captured[id]?.drag(id, x, y) }

    fun pointerUp(id: Int, x: Float, y: Float) { captured.remove(id)?.release(id, x, y) }

    fun wheel(x: Float, y: Float, steps: Int) { (hit(x, y))?.wheel(x, y, steps) }

    /** A typed character (search box). */
    fun keyTyped(ch: Char) {
        if (overlay != null) return
        if (searching) {
            when {
                ch == '\b' -> query = query.dropLast(1)
                ch == '\n' || ch == '\r' -> searching = false
                ch.code >= 32 -> query += ch
            }
            selected = 0; scroll = 0f
        }
    }

    /** Shortcuts: Q/W/E and I/O/P are CUE, PLAY and SYNC of deck A and B; Z and X move the crossfader; arrows and Enter use the list. */
    fun keyDown(key: Char, shift: Boolean) {
        overlay?.let { it.tap(DW / 2, DH / 2); return }
        if (searching) return
        when (key.lowercaseChar()) {
            'q' -> engine.decks[0].cueDown()
            'w' -> engine.playPause(0)
            'e' -> if (engine.decks[0].sync) engine.syncOff(0) else engine.syncOn(0)
            'i' -> engine.decks[1].cueDown()
            'o' -> engine.playPause(1)
            'p' -> if (engine.decks[1].sync) engine.syncOff(1) else engine.syncOn(1)
            'z' -> engine.crossfader = max(0f, engine.crossfader - 0.1f)
            'x' -> engine.crossfader = min(1f, engine.crossfader + 0.1f)
            '\n', '\r' -> shown().getOrNull(selected)?.let { loadOn(it, if (shift) 1 else 0) }
            '↑' -> selected = max(0, selected - 1)
            '↓' -> selected = min(shown().size - 1, selected + 1)
        }
    }

    fun keyUp(key: Char) { when (key.lowercaseChar()) { 'q' -> engine.decks[0].cueUp(); 'i' -> engine.decks[1].cueUp() } }

    companion object { const val DW = 1000f; const val DH = 660f; const val MAX_DW = 1320f }
}

/** A full-scene layer (the intro, the guide) that takes every tap until it ends. */
abstract class Overlay {
    abstract fun paint(g: Gfx, nowMs: Long)
    abstract fun tap(x: Float, y: Float)
}
