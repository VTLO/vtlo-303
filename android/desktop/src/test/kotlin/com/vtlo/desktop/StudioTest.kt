package com.vtlo.desktop

import com.vtlo.acid303.dsp.Param
import com.vtlo.drums.dsp.DrumParam
import com.vtlo.drums.dsp.Kit
import com.vtlo.sampler.dsp.PadParam
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The desktop studio without a window or sound card: start-up, kits, persistence. */
class StudioTest {
    private fun tempDir(): File = Files.createTempDirectory("vtlo-studio").toFile().apply { deleteOnExit() }

    private fun project(dir: File) = File(dir, "work.vtlo")

    @Test
    fun theStudioAlwaysStartsBlankAndRendersSilence() {
        val s = Studio(tempDir(), sampleRate = 48000)
        assertTrue((0 until 16).all { s.bass.bank.step(0, it) and (1 shl 8) == 0 })
        assertEquals(0, s.drums.bank.row(0, 0))
        assertEquals(0, s.drums2.bank.row(0, 0))
        for (p in 0 until 8) assertNull(s.sampler.sample(p))
        assertTrue(s.engine.looper.lanes.all { it.clip == null })
        // The built-in loop library is there: amen breaks, drum and bass loops and ten more.
        assertTrue(s.engine.looper.library.all.size >= 20)
        s.engine.play()
        val buf = FloatArray(512)
        repeat(200) { s.engine.render(buf, 256) }
        assertTrue(buf.all { it.isFinite() && kotlin.math.abs(it) < 0.01f })
    }

    @Test
    fun whatWasNotSavedIsGoneAtTheNextLaunchButPreferencesStay() {
        val dir = tempDir()
        val a = Studio(dir, sampleRate = 48000)
        a.bass.set(Param.CUTOFF, 0.77f)
        a.drums.bank.toggle(0, 0, 0)
        a.sampler.setSample(0, FloatArray(100) { 0.3f })
        a.props["deck.1"] = "true"
        a.savePrefs()
        val b = Studio(dir, sampleRate = 48000)
        assertTrue(b.bass.get(Param.CUTOFF) != 0.77f)
        assertEquals(0, b.drums.bank.row(0, 0))
        assertNull(b.sampler.sample(0))
        assertEquals("true", b.props.getProperty("deck.1")) // interface preferences are kept
    }

    @Test
    fun aSavedProjectBringsBackEverythingAndANewProjectClearsIt() {
        val dir = tempDir()
        val a = Studio(dir, sampleRate = 48000)
        a.bass.set(Param.CUTOFF, 0.77f)
        a.bass.selectedPattern = 5
        a.bass2.set(Param.CUTOFF, 0.31f)
        a.bass2.bank.setStep(0, 3, com.vtlo.acid303.dsp.PatternBank.pack(40, true, true, false))
        a.wobble.set(Param.WOB_RATE, 0.75f)
        a.wobble.bank.setStep(0, 5, com.vtlo.acid303.dsp.PatternBank.pack(29, true, false, true))
        a.drums.setKit(3, Kit.TR606)
        a.drums.setMuted(2, true)
        a.drums.set(DrumParam.REVERB, 0.42f)
        a.drums2.setKit(1, Kit.HTK)
        a.drums2.bank.toggle(0, 2, 4)
        a.sampler.set(4, PadParam.CRUSH, 0.6f)
        a.sampler.padNames[4] = "MIC 1"
        a.sampler.setSample(4, FloatArray(300) { it / 300f })
        a.sampler.bank.toggle(0, 4, 7)
        a.engine.partOf(a.drums).on = false
        a.engine.fx.effect(com.vtlo.fx.FxId.VOWEL).apply { on = true; set(0, 0.5f) }
        a.engine.fx.effect(com.vtlo.fx.FxId.CHORUS).apply { sync = true; setDivision(0f) }
        val loop = a.engine.parts[1].loop
        loop.recording = true; loop.press(3, 4.0); loop.press(7, 9.0); loop.recording = false
        loop.bars = 16
        a.engine.click = true
        a.engine.master.set(com.vtlo.master.MasterParam.WIDTH, 0.8f)
        a.engine.master.bypass = true
        val lane = a.engine.looper.lanes[2]
        lane.set(a.engine.looper.library.byId("lib:Amen Break")); lane.tape = true; lane.on = true
        val file = project(dir)
        a.saveProject(file)

        val b = Studio(tempDir(), sampleRate = 48000)
        assertTrue(b.openProject(file))
        assertEquals(0.77f, b.bass.get(Param.CUTOFF), 0f)
        assertEquals(5, b.bass.selectedPattern)
        assertEquals(0.31f, b.bass2.get(Param.CUTOFF), 0f)
        assertEquals(40, b.bass2.bank.step(0, 3) and 0x7f)
        assertEquals(0.75f, b.wobble.get(Param.WOB_RATE), 0f)
        assertEquals(29, b.wobble.bank.step(0, 5) and 0x7f)
        assertEquals(Kit.TR606, b.drums.kit(3))
        assertTrue(b.drums.isMuted(2))
        assertEquals(0.42f, b.drums.get(DrumParam.REVERB), 0f)
        assertEquals(Kit.HTK, b.drums2.kit(1))
        assertTrue(b.drums2.bank.row(0, 2) != 0)
        assertEquals(0.6f, b.sampler.get(4, PadParam.CRUSH), 0f)
        assertEquals("MIC 1", b.sampler.padNames[4])
        assertEquals(300, b.sampler.sample(4)!!.size)
        assertTrue(b.sampler.bank.isOn(0, 4, 7))
        assertTrue(!b.engine.partOf(b.drums).on)
        assertTrue(b.engine.fx.effect(com.vtlo.fx.FxId.VOWEL).on)
        assertEquals(0.5f, b.engine.fx.effect(com.vtlo.fx.FxId.VOWEL).get(0), 0f)
        assertTrue(b.engine.fx.effect(com.vtlo.fx.FxId.CHORUS).sync)
        assertEquals("8 bars", b.engine.fx.effect(com.vtlo.fx.FxId.CHORUS).division().label)
        assertEquals(2, b.engine.parts[1].loop.eventCount)
        assertEquals(16, b.engine.parts[1].loop.bars)
        assertTrue(b.engine.click)
        assertEquals(0.8f, b.engine.master.get(com.vtlo.master.MasterParam.WIDTH), 0.0001f)
        assertTrue(b.engine.master.bypass)
        assertEquals("Amen Break", b.engine.looper.lanes[2].clip?.name)
        assertTrue(b.engine.looper.lanes[2].tape && b.engine.looper.lanes[2].on)
        // The instruments are separate: the first drums keep their own patterns.
        assertTrue(b.drums.bank.row(0, 2) != b.drums2.bank.row(0, 2))

        b.newProject()
        assertEquals(0.31f.let { b.bass2.defaultOf(Param.CUTOFF) }, b.bass2.get(Param.CUTOFF), 0f)
        assertNull(b.sampler.sample(4))
        assertTrue(b.engine.parts.all { it.on })
        assertTrue(!b.engine.master.bypass && !b.engine.click)
        assertTrue(b.engine.looper.lanes.all { it.clip == null })
        assertTrue(!b.openProject(File(dir, "studio.properties").also { it.writeText("nope") }))
    }

    @Test
    fun aLoopTheUserAddedStaysInTheLibraryAndTravelsWithTheProject() {
        val dir = tempDir()
        val a = Studio(dir, sampleRate = 48000)
        val clip = a.addLoop("My Break", FloatArray(48000 * 2) { ((it % 200) - 100) / 300f }, 4f)
        assertEquals("MY LOOPS", clip.category)
        a.engine.looper.lanes[0].set(clip)
        val file = project(dir)
        a.saveProject(file)
        // The next launch of the app has it in the library (it is not part of the edit)...
        val b = Studio(dir, sampleRate = 48000)
        assertNotNull(b.engine.looper.library.byId(clip.id))
        // ...and a project carries it to a studio that does not.
        val c = Studio(tempDir(), sampleRate = 48000)
        assertNull(c.engine.looper.library.byId(clip.id))
        assertTrue(c.openProject(file))
        assertEquals("My Break", c.engine.looper.lanes[0].clip?.name)
    }

    @Test
    fun coinPaintsBothFacesWithoutTakingClicks() {
        val coin = com.vtlo.desktop.ui.Coin().place(0f, 0f, 64f, 64f)
        assertTrue(!coin.interactive)
        val img = java.awt.image.BufferedImage(64, 64, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        coin.paint(g)
        g.dispose()
        // The face images are bundled, so the centre of the coin is painted.
        assertTrue((img.getRGB(32, 32) ushr 24) != 0)
    }

    @Test
    fun fxPageHasSixEffectsAndTheirSwitchesWork() {
        val studio = Studio(tempDir(), sampleRate = 48000)
        val host = object : com.vtlo.desktop.ui.Host {
            override val studio = studio
            override val playing = false
            override fun toggleTransport() {}
            override fun toast(message: String) {}
            override fun saveWav(name: String, render: (java.io.OutputStream) -> Unit) {}
            override fun openAudio(onFile: (File) -> Unit) {}
            override fun popup(items: List<String>, x: Float, y: Float, onPick: (Int) -> Unit) {}
            override fun layerChanged() {}
        }
        val page = com.vtlo.desktop.ui.FxScreen(host)
        assertEquals(24, page.widgets.count { it is com.vtlo.desktop.ui.Knob })
        val switches = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Pad>().filter { it.text == "OFF" }
        assertEquals(6, switches.size)
        val flanger = studio.engine.fx.effect(com.vtlo.fx.FxId.FLANGER)
        val pad = switches[3] // chain order: repeat, warble, vowel, flanger, chorus, ghost
        pad.press(com.vtlo.desktop.ui.Press(pad.x + 2, pad.y + 2, false, 1, false))
        pad.release(pad.x + 2, pad.y + 2)
        assertTrue(flanger.on)
        assertEquals("ON", pad.text)
    }

    private class FakeHost(override val studio: Studio) : com.vtlo.desktop.ui.Host {
        var toggles = 0
        var layerChanges = 0
        var onPopup: ((List<String>, (Int) -> Unit) -> Unit)? = null
        override var playing = false
        override fun toggleTransport() { toggles++; playing = !playing }
        override fun toast(message: String) {}
        override fun saveWav(name: String, render: (java.io.OutputStream) -> Unit) {}
        override fun openAudio(onFile: (File) -> Unit) {}
        override fun popup(items: List<String>, x: Float, y: Float, onPick: (Int) -> Unit) { onPopup?.invoke(items, onPick) }
        override fun layerChanged() { layerChanges++ }
    }

    @Test
    fun padDeckKeysPlayPadsAndTappingARhythmInStartsTheTransport() {
        val studio = Studio(tempDir(), sampleRate = 48000)
        val host = FakeHost(studio)
        var opened = false
        val deck = com.vtlo.desktop.ui.PadDeck(host, 4, expanded = false) { opened = it } // page 5 = DRUMS 1 (after the wobble and voice synths)
        val part = studio.engine.parts[4]
        assertEquals(1, deck.widgets().size) // only the handle while hidden
        assertEquals(com.vtlo.desktop.ui.PadDeck.HANDLE_HEIGHT, deck.height, 0f)
        deck.setExpanded(true, notify = true)
        assertTrue(opened)
        assertEquals(com.vtlo.desktop.ui.PadDeck.HEIGHT, deck.height, 0f)
        assertEquals(16, deck.widgets().count { it is com.vtlo.desktop.ui.MpcPad })
        val pads = deck.widgets().filterIsInstance<com.vtlo.desktop.ui.MpcPad>().associateBy { it.index }
        assertEquals("Kick", pads[0]!!.label)
        assertEquals("ACC", pads[8]!!.tag)
        // Pad 1 is at the bottom left of the grid.
        assertTrue(pads[0]!!.y > pads[12]!!.y && pads[0]!!.x == pads[12]!!.x)

        // Not recording: keys sound the pad but record nothing and start nothing.
        assertTrue(deck.key(java.awt.event.KeyEvent.VK_Z, true))
        assertTrue(deck.key(java.awt.event.KeyEvent.VK_Z, false))
        assertEquals(0, part.loop.eventCount)
        assertEquals(0, host.toggles)
        assertTrue(!deck.key(java.awt.event.KeyEvent.VK_SPACE, true)) // not a pad key

        // Armed and stopped: the first tap starts the transport; a held key does not repeat.
        part.loop.recording = true
        assertTrue(deck.key(java.awt.event.KeyEvent.VK_S, true)) // pad 6
        assertTrue(deck.key(java.awt.event.KeyEvent.VK_S, true)) // auto-repeat
        assertTrue(deck.key(java.awt.event.KeyEvent.VK_S, false))
        assertEquals(1, host.toggles)
        assertEquals(1, part.loop.eventCount)
        assertEquals(1, part.loop.padCounts.get(5))
        // Mouse works as well.
        val pad = pads[9]!!
        pad.press(com.vtlo.desktop.ui.Press(pad.x + 1, pad.y + 1, false, 1, false))
        pad.release(pad.x + 1, pad.y + 1)
        assertEquals(2, part.loop.eventCount)
        assertEquals(1, host.toggles) // already running
    }

    @Test
    fun theDrumsPageSwitchesBetweenItsTwoLayersAndAnySoundCanBePicked() {
        val studio = Studio(tempDir(), sampleRate = 48000)
        val host = FakeHost(studio)
        val page = com.vtlo.desktop.ui.DrumScreen(host)
        assertEquals(4, page.partIndex)
        val layerB = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Pad>().first { it.text == "LAYER B" }
        layerB.press(com.vtlo.desktop.ui.Press(layerB.x + 2, layerB.y + 2, false, 1, false))
        layerB.release(layerB.x + 2, layerB.y + 2)
        assertEquals(5, page.partIndex)
        assertEquals(1, host.layerChanges)
        // Picking a sound from the SOUND drop-down puts it on the selected track of the active layer.
        var picked: List<String> = emptyList()
        host.onPopup = { items, pick -> picked = items; pick(items.indexOf("Cowbell").coerceAtLeast(0)) }
        val sound = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Dropdown>().first { it.tooltip!!.startsWith("The sound") }
        val kit = studio.drums2.kit(0)
        sound.press(com.vtlo.desktop.ui.Press(sound.x + 2, sound.y + 2, false, 1, false))
        sound.release(sound.x + 2, sound.y + 2)
        assertEquals(kit.samples, picked)
        assertEquals(kit, studio.drums2.kit(0))
    }

    @Test
    fun theMasterPageHasAKnobForEveryMasteringControlAndPresetsMoveThem() {
        val studio = Studio(tempDir(), sampleRate = 48000)
        val page = com.vtlo.desktop.ui.MasterScreen(FakeHost(studio))
        assertEquals(com.vtlo.master.MasterParam.entries.size, page.widgets.count { it is com.vtlo.desktop.ui.Knob })
        val club = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Pad>().first { it.text == "CLUB" }
        club.press(com.vtlo.desktop.ui.Press(club.x + 2, club.y + 2, false, 1, false))
        club.release(club.x + 2, club.y + 2)
        assertTrue(studio.engine.master.value(com.vtlo.master.MasterParam.LOW) > 2f)
    }

    @Test
    fun theLooperPageLoadsALoopIntoALaneAndPlaysItOnTheNextBar() {
        val studio = Studio(tempDir(), sampleRate = 48000)
        val host = FakeHost(studio)
        val page = com.vtlo.desktop.ui.LooperScreen(host)
        assertEquals(4, page.widgets.count { it is com.vtlo.desktop.ui.LoopWave })
        assertEquals(4 * 7, page.widgets.count { it is com.vtlo.desktop.ui.Knob })
        host.onPopup = { items, pick -> pick(items.indexOfFirst { it.contains("Amen Break") }) }
        val drop = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Dropdown>().first()
        drop.press(com.vtlo.desktop.ui.Press(drop.x + 2, drop.y + 2, false, 1, false)); drop.release(drop.x + 2, drop.y + 2)
        val lane = studio.engine.looper.lanes[0]
        assertEquals("Amen Break", lane.clip?.name)
        val play = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Pad>().first { it.text == "PLAY" }
        play.press(com.vtlo.desktop.ui.Press(play.x + 2, play.y + 2, false, 1, false)); play.release(play.x + 2, play.y + 2)
        assertTrue(lane.on)
        // The transport starts: the lane begins at the bar line and the mix is audible.
        studio.engine.play()
        val buf = FloatArray(1024)
        var peak = 0f
        repeat(120) { studio.engine.render(buf, 512); peak = maxOf(peak, buf.maxOf { kotlin.math.abs(it) }) }
        assertTrue("the amen break is heard (peak $peak)", peak > 0.05f)
        // TEMPO sets the studio to the loop's own tempo.
        val tempo = page.widgets.filterIsInstance<com.vtlo.desktop.ui.Pad>().first { it.text == "TEMPO" }
        tempo.press(com.vtlo.desktop.ui.Press(tempo.x + 2, tempo.y + 2, false, 1, false)); tempo.release(tempo.x + 2, tempo.y + 2)
        assertEquals(137f, com.vtlo.acid303.dsp.Param.normToBpm(studio.bass.get(Param.TEMPO)), 1f)
    }
}
