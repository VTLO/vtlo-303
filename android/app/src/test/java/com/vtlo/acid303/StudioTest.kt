package com.vtlo.acid303

import android.content.pm.ActivityInfo
import com.vtlo.core.ui.PagerLayout
import com.vtlo.drums.dsp.Kit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The combined app: all five instruments load, five swipeable pages, user-selected orientation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w891dp-h411dp-land")
class StudioTest {
    private fun pager(a: MainActivity): PagerLayout {
        fun find(v: android.view.View): PagerLayout? = when (v) {
            is PagerLayout -> v
            is android.view.ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { find(v.getChildAt(it)) }
            else -> null
        }
        return find(a.window.decorView)!!
    }

    private fun coins(v: android.view.View): List<CoinView> = when (v) {
        is CoinView -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { coins(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** The emblem sits at the top right and never takes touches, focus or accessibility attention. */
    private fun checkCoin(a: MainActivity) {
        val coin = coins(a.window.decorView).single()
        val row = coin.parent as android.view.ViewGroup
        assertEquals(coin, row.getChildAt(row.childCount - 1))
        assertTrue(!coin.isClickable && !coin.isFocusable && !coin.isLongClickable)
        assertEquals(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, coin.importantForAccessibility)
        val down = android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 1f, 1f, 0)
        assertTrue(!coin.onTouchEvent(down))
        down.recycle()
    }

    @Test(timeout = 120000)
    fun allInstrumentsOnNinePages() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val a = ctl.get()
        val app = a.application as StudioApp
        // The second bass line, the wobble synth and the second drum machine are separate instruments that start empty.
        assertEquals(7, app.engine.parts.size)
        assertEquals(0, app.drums2.bank.row(0, 0))
        assertTrue((0 until 16).none { app.wobble.bank.step(0, it) and (1 shl 8) != 0 })
        assertEquals(Kit.FRC, app.drums2.kit(0)) // layer B of the DRUMS page starts on the Frenchcore kit
        assertTrue((0 until 16).none { app.bass2.bank.step(0, it) and (1 shl 8) != 0 })
        assertEquals(Kit.TR909, app.drums.kit(0))
        // The app always starts blank: no preset patterns, no sampler audio, no loops in the lanes.
        assertEquals(0, app.drums.bank.row(0, 0))
        assertTrue((0 until 16).none { app.bass.bank.step(0, it) and (1 shl 8) != 0 })
        assertTrue(app.engine.looper.lanes.all { it.clip == null })
        assertTrue(app.engine.looper.library.all.size >= 20)

        val pager = pager(a)
        assertEquals(9, pager.childCount)
        assertEquals(0, pager.currentPage)
        pager.setPage(2, animate = false)
        assertEquals(2, pager.currentPage)

        for (p in 0 until 8) assertTrue(app.sampler.sample(p) == null)

        // Landscape is the default orientation.
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, a.requestedOrientation)
        checkCoin(a)
        ctl.destroy()
    }

    @Test(timeout = 120000)
    @Config(qualifiers = "w411dp-h891dp-port")
    fun portraitBuildsAllPages() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        assertEquals(9, pager(ctl.get()).childCount)
        checkCoin(ctl.get())
        ctl.destroy()
    }

    private fun guides(v: android.view.View): List<GuideView> = when (v) {
        is GuideView -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { guides(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test(timeout = 120000)
    fun frenchGuideShowsOnFirstLaunchOnly() {
        val first = Robolectric.buildActivity(MainActivity::class.java).create()
        val guide = guides(first.get().window.decorView).single()
        assertEquals("Bienvenue dans VTLO 3O3", guide.overlay.current.title)
        // Step through to the end with the main button.
        repeat(guide.overlay.pages.size) { guide.performClick() }
        assertTrue(guides(first.get().window.decorView).isEmpty())
        first.destroy()

        val second = Robolectric.buildActivity(MainActivity::class.java).create()
        assertTrue(guides(second.get().window.decorView).isEmpty())
        second.destroy()
    }

    private fun knobs(v: android.view.View): List<com.vtlo.core.ui.KnobView> = when (v) {
        is com.vtlo.core.ui.KnobView -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { knobs(v.getChildAt(it)) }
        else -> emptyList()
    }

    @Test(timeout = 120000)
    fun pagesAreGroupedLogicallyAndEndWithTheFxSection() {
        assertEquals(listOf("BASS 1", "BASS 2", "WOBBLE", "VOXSYNTH", "DRUMS", "DLOOPER", "SAMPLER", "FX", "MASTER"), MainActivity.PAGES)
        assertEquals(listOf("B1", "B2", "WB", "VX", "D1", "D2", "SMP"), MainActivity.PART_NAMES)
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val app = ctl.get().application as StudioApp
        // The mix switches follow the same order as the pages.
        assertEquals(listOf<Any>(app.bass, app.bass2, app.wobble, app.vox, app.drums, app.drums2, app.sampler), app.engine.parts.map { it.engine })
        // The FX page holds six effects with four knobs each.
        val fxPage = pager(ctl.get()).getChildAt(7)
        assertEquals(24, knobs(fxPage).size)
        // The MASTER page has a knob for every mastering control.
        assertEquals(com.vtlo.master.MasterParam.entries.size, knobs(pager(ctl.get()).getChildAt(8)).size)
        // The DLOOPER page has seven knobs on each of its four lanes.
        assertEquals(4 * 7, knobs(pager(ctl.get()).getChildAt(5)).size)
        ctl.destroy()
    }

    private fun saved(app: StudioApp): ByteArray = java.io.ByteArrayOutputStream().also { app.saveProject(it) }.toByteArray()

    @Test(timeout = 120000)
    fun aSavedProjectBringsBackSettingsLoopsAndTheClickAndNewClearsThem() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val app = ctl.get().application as StudioApp
        val flanger = app.fx.effect(com.vtlo.fx.FxId.FLANGER)
        flanger.on = true
        flanger.set(2, 0.77f)
        flanger.sync = true
        flanger.setDivision(1f)
        app.fx.effect(com.vtlo.fx.FxId.BEAT_REPEAT).set(0, 1f) // grid 1/32
        val loop = app.engine.parts[3].loop
        loop.recording = true; loop.press(5, 2.0); loop.press(12, 6.0); loop.recording = false
        loop.bars = 16
        app.engine.click = true
        app.drums.bank.toggle(0, 1, 2)
        app.engine.master.set(com.vtlo.master.MasterParam.WIDTH, 0.8f)
        val lane = app.engine.looper.lanes[1]
        lane.set(app.engine.looper.library.byId("lib:Amen Break")); lane.on = true; lane.level = 0.4f
        val bytes = saved(app)

        app.newProject()
        assertTrue(!app.fx.effect(com.vtlo.fx.FxId.FLANGER).on)
        assertEquals(0, app.drums.bank.row(0, 1))
        assertTrue(app.engine.looper.lanes[1].clip == null)
        assertTrue(!app.engine.click)

        assertTrue(app.openProject(java.io.ByteArrayInputStream(bytes)))
        val restored = app.fx.effect(com.vtlo.fx.FxId.FLANGER)
        assertTrue(restored.on)
        assertEquals(0.77f, restored.get(2), 0f)
        assertTrue(restored.sync)
        assertEquals("1/16", restored.division().label)
        assertEquals(1f, app.fx.effect(com.vtlo.fx.FxId.BEAT_REPEAT).get(0), 0f)
        assertTrue(!app.fx.effect(com.vtlo.fx.FxId.CHORUS).on)
        val l = app.engine.parts[3].loop
        assertEquals(2, l.eventCount)
        assertEquals(16, l.bars)
        assertEquals(1, l.padCounts.get(5))
        assertTrue(app.engine.click)
        assertTrue(app.drums.bank.isOn(0, 1, 2))
        assertEquals(0.8f, app.engine.master.get(com.vtlo.master.MasterParam.WIDTH), 0.0001f)
        assertEquals("Amen Break", app.engine.looper.lanes[1].clip?.name)
        assertEquals(0.4f, app.engine.looper.lanes[1].level, 0.0001f)
        ctl.destroy()
    }

    @Test(timeout = 120000)
    fun aFreshProcessStartsBlankEvenAfterTheWorkWasLeftOn() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val app = ctl.get().application as StudioApp
        app.drums.bank.toggle(0, 0, 0)
        app.bass.set(com.vtlo.acid303.dsp.Param.CUTOFF, 0.9f)
        ctl.destroy()
        // What a restart does: the engine is built again from nothing.
        val create = StudioApp::class.java.getDeclaredMethod("createEngine", Int::class.javaPrimitiveType)
        create.isAccessible = true
        create.invoke(app, 48000)
        assertEquals(0, app.drums.bank.row(0, 0))
        assertTrue(app.bass.get(com.vtlo.acid303.dsp.Param.CUTOFF) != 0.9f)
    }

    private fun padViews(v: android.view.View): List<com.vtlo.core.ui.PadView> = when (v) {
        is com.vtlo.core.ui.PadView -> listOf(v)
        is android.view.ViewGroup -> (0 until v.childCount).flatMap { padViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun handleOf(page: android.view.View): android.widget.TextView =
        generateSequence(listOf(page)) { vs -> vs.filterIsInstance<android.view.ViewGroup>().flatMap { g -> (0 until g.childCount).map { g.getChildAt(it) } }.ifEmpty { null } }
            .flatten().filterIsInstance<android.widget.TextView>()
            .first { it.contentDescription?.contains("16 pads") == true }

    private fun touch(v: android.view.View, action: Int) {
        val e = android.view.MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), action, 5f, 5f, 0)
        v.dispatchTouchEvent(e)
        e.recycle()
    }

    @Test(timeout = 120000)
    fun everyInstrumentPageHasAHideableSixteenPadDeckAndFxHasNone() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val a = ctl.get()
        val app = a.application as StudioApp
        val pager = pager(a)
        for (page in listOf(0, 1, 2, 3, 6)) assertEquals("page $page", 16, padViews(pager.getChildAt(page)).size)
        assertEquals(32, padViews(pager.getChildAt(4)).size) // the DRUMS page holds one deck per layer
        for (page in listOf(5, 7, 8)) assertEquals("page $page has no deck", 0, padViews(pager.getChildAt(page)).size)
        val drumsA = (pager.getChildAt(4) as android.view.ViewGroup).getChildAt(0)

        // Hidden at first; the handle shows it, remembers that per page, and fills in labels that fit the instrument.
        val bassHandle = handleOf(pager.getChildAt(0))
        assertTrue(padViews(pager.getChildAt(0)).all { it.label.isEmpty() })
        bassHandle.performClick()
        assertTrue(app.prefs().getBoolean("deck_0", false))
        assertTrue(!app.prefs().getBoolean("deck_4", false))
        val bassPads = padViews(pager.getChildAt(0)).associateBy { it.index }
        assertEquals("C2", bassPads[0]!!.label)
        assertEquals("D#3", bassPads[15]!!.label)

        // The wobble pads start on a low F.
        handleOf(pager.getChildAt(2)).performClick()
        assertEquals("F1", padViews(pager.getChildAt(2)).associateBy { it.index }[0]!!.label)

        // The voice synth's pads start on a middle C.
        handleOf(pager.getChildAt(3)).performClick()
        assertEquals("C3", padViews(pager.getChildAt(3)).associateBy { it.index }[0]!!.label)

        handleOf(drumsA).performClick()
        val drumPads = padViews(drumsA).associateBy { it.index }
        assertEquals("Kick", drumPads[0]!!.label)
        assertEquals("", drumPads[0]!!.tag)
        assertEquals("Kick", drumPads[8]!!.label)
        assertEquals("ACC", drumPads[8]!!.tag) // pads 9 to 16 are the accented hits

        handleOf(pager.getChildAt(6)).performClick()
        val samplerPads = padViews(pager.getChildAt(6)).associateBy { it.index }
        assertEquals("PAD 1", samplerPads[0]!!.label) // blank pads

        // Pad 1 is at the bottom left: the grid is laid out top row first.
        val order = padViews(drumsA).map { it.index }
        assertEquals(listOf(12, 13, 14, 15, 8, 9, 10, 11, 4, 5, 6, 7, 0, 1, 2, 3), order)

        handleOf(pager.getChildAt(0)).performClick() // hide again
        assertTrue(!app.prefs().getBoolean("deck_0", true))
        ctl.destroy()
    }

    @Test(timeout = 120000)
    fun tappingARhythmInStartsTheTransportAndFillsTheLoop() {
        val ctl = Robolectric.buildActivity(MainActivity::class.java).create()
        val a = ctl.get()
        val app = a.application as StudioApp
        val pager = pager(a)
        val drumsA = (pager.getChildAt(4) as android.view.ViewGroup).getChildAt(0)
        handleOf(drumsA).performClick()
        val loop = app.engine.parts[4].loop
        val pad = padViews(drumsA).first { it.index == 6 }

        // Not recording: a tap only sounds, it does not record or start anything.
        touch(pad, android.view.MotionEvent.ACTION_DOWN); touch(pad, android.view.MotionEvent.ACTION_UP)
        assertEquals(0, loop.eventCount)
        assertTrue(!app.transport.playing)

        // Armed and stopped: the first tap starts the transport and lands on beat one.
        loop.recording = true
        touch(pad, android.view.MotionEvent.ACTION_DOWN); touch(pad, android.view.MotionEvent.ACTION_UP)
        assertTrue(app.transport.playing)
        assertEquals(1, loop.eventCount)
        assertEquals(1, loop.padCounts.get(6))
        ctl.destroy()
    }
}
