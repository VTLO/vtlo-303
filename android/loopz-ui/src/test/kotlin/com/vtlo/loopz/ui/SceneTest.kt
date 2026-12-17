package com.vtlo.loopz.ui

import com.vtlo.loopz.Library
import com.vtlo.loopz.LibraryEntry
import com.vtlo.loopz.LoopzEngine
import com.vtlo.loopz.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A graphics sink that counts what is drawn, so a scene can be painted without a screen. */
class CountingGfx : Gfx {
    var calls = 0
    var texts = ArrayList<String>()
    override fun save() { calls++ }; override fun restore() { calls++ }
    override fun translate(x: Float, y: Float) { calls++ }; override fun rotate(degrees: Float) { calls++ }; override fun scale(s: Float) { calls++ }
    override fun clip(x: Float, y: Float, w: Float, h: Float) { calls++ }
    override fun color(argb: Int) {}; override fun alpha(a: Float) {}
    override fun fillRect(x: Float, y: Float, w: Float, h: Float) { calls++ }
    override fun fillRound(x: Float, y: Float, w: Float, h: Float, r: Float) { calls++ }
    override fun strokeRound(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float) { calls++ }
    override fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float) { calls++ }
    override fun fillCircle(cx: Float, cy: Float, r: Float) { calls++ }
    override fun strokeCircle(cx: Float, cy: Float, r: Float, width: Float) { calls++ }
    override fun strokeArc(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float, width: Float) { calls++ }
    override fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int) { calls++ }
    override fun gradientRect(x: Float, y: Float, w: Float, h: Float, topArgb: Int, bottomArgb: Int) { calls++ }
    override fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, align: Int) { calls++; texts.add(s) }
    override fun textWidth(s: String, size: Float, bold: Boolean) = s.length * size * 0.55f
    override fun image(name: String, x: Float, y: Float, w: Float, h: Float, sx: Float, sy: Float, sw: Float, sh: Float) { calls++ }
}

class SceneTest {
    private val fs = 44100
    private val host = object : Host {
        override var guideAtLaunch = true
        override fun addTracks() {}
        override fun imageSize(name: String): Pair<Int, Int>? = null
    }

    private fun track(bpm: Double, title: String): Track {
        val d = FloatArray(fs * 40) { i -> val b = fs * 60.0 / bpm; if ((i % b.toInt()) < 300) 0.7f * sin(i * 0.05f) else 0f }
        return Track.of(title, title, "test", fs, d, d).also { it.bpm = bpm.toFloat(); it.firstBeat = 0.0; com.vtlo.loopz.Analyzer.prepare(it) }
    }

    private fun scene(): LoopzScene {
        val lib = Library()
        lib.add(LibraryEntry("a", "Alpha", "Artist", 120f, 40.0, true) { track(120.0, "Alpha") })
        lib.add(LibraryEntry("b", "Bravo", "Artist", 126f, 40.0, true) { track(126.0, "Bravo") })
        val s = LoopzScene(LoopzEngine(fs), lib, host)
        // Past the intro and the guide.
        var now = 1000L
        s.paint(CountingGfx(), now)
        s.pointerDown(0, 500f, 300f) // skips the intro
        s.paint(CountingGfx(), now + 10)
        s.pointerDown(0, 150f + 20f + 40f, 90f + 440f - 30f) // SKIP on the guide
        return s
    }

    private fun tap(s: LoopzScene, x: Float, y: Float) { s.pointerDown(0, x, y); s.pointerUp(0, x, y) }

    private fun waitLoaded(s: LoopzScene, i: Int) { val t0 = System.currentTimeMillis(); while (s.engine.decks[i].track == null && System.currentTimeMillis() - t0 < 5000) Thread.sleep(20) }

    @Test fun theSceneOpensWithTheIntroThenTheGuideAndPaintsTheBooth() {
        val lib = Library()
        val s = LoopzScene(LoopzEngine(fs), lib, host)
        val g1 = CountingGfx(); s.paint(g1, 1000)
        assertTrue("the intro draws", g1.calls > 50)
        s.pointerDown(0, 400f, 300f) // skip the intro: the guide follows (it is on at launch)
        val g2 = CountingGfx(); s.paint(g2, 1100)
        assertTrue(g2.texts.any { it.contains("Two decks and a mixer") })
        s.pointerDown(0, 150f + 20f + 40f, 90f + 440f - 30f) // SKIP
        val g3 = CountingGfx(); s.paint(g3, 1200)
        assertTrue(g3.texts.any { it == "VTLoopz" } && g3.texts.any { it == "LIBRARY" })
    }

    @Test fun theGuideCanBeTurnedOffAtLaunchAndThenTheIntroGoesStraightToTheBooth() {
        host.guideAtLaunch = true
        val s = LoopzScene(LoopzEngine(fs), Library(), host)
        s.paint(CountingGfx(), 1000); s.pointerDown(0, 400f, 300f); s.paint(CountingGfx(), 1100)
        s.pointerDown(0, 150f + 118f + 10f, 90f + 440f - 40f + 10f) // the "show at launch" box
        assertFalse(host.guideAtLaunch)
        host.guideAtLaunch = false
        val s2 = LoopzScene(LoopzEngine(fs), Library(), host)
        s2.paint(CountingGfx(), 1000); s2.pointerDown(0, 400f, 300f)
        val g = CountingGfx(); s2.paint(g, 1100)
        assertFalse(g.texts.any { it.contains("Two decks and a mixer") })
        host.guideAtLaunch = true
    }

    @Test fun doubleClickingATrackLoadsItAndThePlayButtonPlaysIt() {
        val s = scene()
        // The first row of the list: a double click loads the first free deck (A).
        s.pointerDown(0, 100f, 518f + 40f + 4f, 2); s.pointerUp(0, 100f, 558f)
        waitLoaded(s, 0)
        assertEquals("Alpha", s.engine.decks[0].track?.title)
        tap(s, 8f + 64f + 30f, 156f + 304f + 10f) // PLAY of deck A
        assertTrue(s.engine.decks[0].playing)
        tap(s, 8f + 8f + 20f, 156f + 304f + 10f)  // CUE while playing: back to the cue and stop
        assertFalse(s.engine.decks[0].playing)
    }

    @Test fun theMixerKnobsFadersAndTheCrossfaderDriveTheEngine() {
        val s = scene()
        // The LOW knob of channel A: drag down to turn it to the kill.
        val x = 382f + 50f; val y = 156f + 154f + 23f
        s.pointerDown(0, x, y); s.pointerMove(0, x, y + 120f); s.pointerUp(0, x, y + 120f)
        assertTrue("LOW turned down: ${s.engine.channels[0].low}", s.engine.channels[0].low < 0.1f)
        // The crossfader: dragged to the right end.
        s.pointerDown(0, 382f + 118f, 156f + 341f); s.pointerMove(0, 382f + 230f, 156f + 341f); s.pointerUp(0, 382f + 230f, 156f + 341f)
        assertTrue(s.engine.crossfader > 0.95f)
        // Two fingers at once: the channel fader of A and the channel fader of B.
        s.pointerDown(1, 382f + 50f, 156f + 300f); s.pointerDown(2, 382f + 186f, 156f + 300f)
        s.pointerMove(1, 382f + 50f, 156f + 330f); s.pointerMove(2, 382f + 186f, 156f + 280f)
        s.pointerUp(1, 0f, 0f); s.pointerUp(2, 0f, 0f)
        assertTrue(s.engine.channels[0].fader < s.engine.channels[1].fader)
    }

    @Test fun aFingerOnTheRecordScratchesAndTheStripScrubs() {
        val s = scene()
        s.engine.load(0, track(120.0, "Alpha"))
        s.engine.decks[0].seek(fs * 10.0)
        // Run the engine a little so the seek is taken.
        val buf = FloatArray(512); s.engine.render(buf, 256)
        val cx = 8f + 14f + 114f; val cy = 156f + 72f + 114f
        val r = 70f
        s.pointerDown(0, cx + r, cy)
        assertTrue(s.engine.decks[0].touching)
        // A quarter turn clockwise is a quarter of 1.8 s of music forward.
        s.pointerMove(0, cx, cy + r)
        s.engine.render(buf, 256)
        s.pointerMove(0, cx - r, cy)
        for (i in 0 until 40) s.engine.render(buf, 256)
        s.pointerUp(0, cx - r, cy)
        assertFalse(s.engine.decks[0].touching)
        assertEquals(10.0 + 0.9, s.engine.decks[0].position / fs, 0.15)
    }

    @Test fun syncAndTheKeyboardShortcutsWork() {
        val s = scene()
        s.engine.load(0, track(120.0, "Alpha")); s.engine.load(1, track(126.0, "Bravo"))
        s.keyDown('w', false)
        assertTrue(s.engine.decks[0].playing)
        s.keyDown('o', false)
        assertTrue("auto sync starts deck B on the beat of A", s.engine.decks[1].sync)
        s.keyDown('p', false)
        assertFalse(s.engine.decks[1].sync)
        s.keyDown('x', false); s.keyDown('x', false)
        assertEquals(0.7f, s.engine.crossfader, 0.01f)
    }

    @Test fun theLibrarySearchFiltersTheList() {
        val s = scene()
        tap(s, 8f + 100f, 518f + 12f) // the search box
        for (ch in "brav") s.keyTyped(ch)
        val g = CountingGfx(); s.paint(g, 5000)
        assertTrue(g.texts.contains("Bravo") && !g.texts.contains("Alpha"))
    }

    @Test fun theSceneFitsWideScreensAndStaysClassicOnNarrowOnes() {
        val s = scene()
        s.layout(2.2f); assertEquals(LoopzScene.MAX_DW, s.dw, 0.01f)
        val g = CountingGfx(); s.paint(g, 5000)
        s.layout(16f / 9f); assertEquals(660f * 16f / 9f, s.dw, 0.5f)
        s.layout(1.0f); assertEquals(LoopzScene.DW, s.dw, 0.01f)
    }
}
