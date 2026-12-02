package com.vtlo.project

import com.vtlo.acid303.StudioEngine
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.DrumParam
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.SampleBank
import com.vtlo.looper.LoopClip
import com.vtlo.looper.LoopLibrary
import com.vtlo.master.MasterParam
import com.vtlo.master.MasterSection
import com.vtlo.sampler.dsp.SamplerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

class ProjectTest {
    companion object {
        private const val FS = 48000
        private lateinit var samples: SampleBank
        private lateinit var library: LoopLibrary

        @BeforeClass @JvmStatic fun load() {
            samples = SampleBank.load(FS) { File("../drums/src/main/assets", it).inputStream() }
            library = LoopLibrary.load(FS) { File("../drums/src/main/assets", it).inputStream() }
        }
    }

    private fun studio() = StudioEngine(
        AcidEngine(FS), DrumEngine(FS, samples), SamplerEngine(FS), AcidEngine(FS), DrumEngine(FS, samples), AcidEngine(FS, wobble = true), AcidEngine(FS, vox = true),
    ).also { it.looper.library = LoopLibrary(FS).also { l -> library.all.forEach(l::add) } }

    @Test fun blankClearsEveryPatternAndSetting() {
        val s = studio()
        s.bass.bank.setStep(0, 3, PatternBank.pack(40, true, true, false))
        s.drums.bank.toggle(0, 0, 0)
        s.drums.set(DrumParam.DRIVE, 0.9f)
        s.drums.setKit(2, Kit.TR808)
        s.sampler.setSample(1, FloatArray(100) { 0.5f })
        s.master.set(MasterParam.WIDTH, 0.9f)
        s.fx.effects[0].on = true
        s.looper.lanes[0].set(library.all[0]); s.looper.lanes[0].on = true
        Project.blank(s)
        assertEquals(0, s.drums.bank.row(0, 0))
        assertFalse(PatternBank.gate(s.bass.bank.step(0, 3)))
        assertEquals(DrumParam.DRIVE.default, s.drums.get(DrumParam.DRIVE), 0f)
        assertEquals(Kit.TR909, s.drums.kit(2))
        assertEquals(Kit.FRC, s.drums2.kit(0))
        assertTrue(s.sampler.sample(1) == null)
        assertEquals(MasterParam.WIDTH.default, s.master.get(MasterParam.WIDTH), 0f)
        assertTrue(s.fx.effects.none { it.on })
        assertTrue(s.looper.lanes.all { it.clip == null && !it.on })
    }

    @Test fun aProjectRoundTripsThroughOneFile() {
        val a = studio()
        a.bass.bank.setStep(1, 2, PatternBank.pack(45, true, false, true))
        a.bass.set(Param.CUTOFF, 0.31f)
        a.drums2.bank.toggle(3, 4, 5)
        a.drums2.setSound(4, Kit.TR808, 13)
        a.sampler.setSample(2, FloatArray(500) { it / 500f })
        a.sampler.padNames[2] = "MY SOUND"
        a.parts[1].on = false
        a.fx.effects[2].on = true
        a.master.set(MasterParam.LOW, 0.8f); a.master.setOn(MasterSection.COMP, false)
        val user = LoopClip(a.looper.library.freshId("mine"), "mine", "MY LOOPS", FloatArray(FS * 2) { (it % 100) / 100f - 0.5f }, 4f, false)
        a.looper.library.add(user)
        a.looper.lanes[1].set(user, 8f); a.looper.lanes[1].level = 0.4f; a.looper.lanes[1].tape = true; a.looper.lanes[1].on = true
        a.looper.lanes[0].set(a.looper.library.byId("lib:Amen Break")); a.looper.lanes[0].shift = 3

        val bytes = ByteArrayOutputStream().also { Project.write(a, it) }.toByteArray()
        val b = studio() // the library of b does not know "mine": it comes from the project
        assertTrue(Project.read(b, ByteArrayInputStream(bytes)))
        assertEquals(PatternBank.pack(45, true, false, true), b.bass.bank.step(1, 2))
        assertEquals(0.31f, b.bass.get(Param.CUTOFF), 0.0001f)
        assertTrue(b.drums2.bank.isOn(3, 4, 5))
        assertEquals(Kit.TR808, b.drums2.kit(4))
        assertEquals(500, b.sampler.sample(2)!!.size)
        assertEquals("MY SOUND", b.sampler.padNames[2])
        assertFalse(b.parts[1].on)
        assertTrue(b.fx.effects[2].on)
        assertEquals(0.8f, b.master.get(MasterParam.LOW), 0.0001f)
        assertFalse(b.master.isOn(MasterSection.COMP))
        val lane = b.looper.lanes[1]
        assertEquals("mine", lane.clip?.name)
        assertEquals(8f, lane.beats, 0f)
        assertEquals(0.4f, lane.level, 0.0001f)
        assertTrue(lane.tape && lane.on)
        assertEquals("Amen Break", b.looper.lanes[0].clip?.name)
        assertEquals(3, b.looper.lanes[0].shift)
    }

    @Test fun somethingThatIsNotAProjectIsRefusedAndLeavesTheStudioAlone() {
        val s = studio()
        s.drums.bank.toggle(0, 1, 1)
        assertFalse(Project.read(s, ByteArrayInputStream(byteArrayOf(1, 2, 3))))
        assertTrue(s.drums.bank.isOn(0, 1, 1))
    }
}
