package com.vtlo.vox

import com.vtlo.acid303.StudioEngine
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.SampleBank
import com.vtlo.sampler.dsp.SamplerEngine
import java.io.File
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/** The whole path: REC, the click and count-in, a sung phrase, the analysis, and the synth playing it in the mix. */
class VoxSessionTest {
    companion object {
        private const val FS = 48000
        private lateinit var samples: SampleBank

        @BeforeClass
        @JvmStatic
        fun load() {
            samples = SampleBank.load(FS) { File("../drums/src/main/assets", it).inputStream() }
        }
    }

    private fun studio() = StudioEngine(
        AcidEngine(FS), DrumEngine(FS, samples), SamplerEngine(FS), AcidEngine(FS), DrumEngine(FS, samples),
        AcidEngine(FS, wobble = true), AcidEngine(FS, vox = true),
    )

    /** A microphone that "hears" a phrase sung in time with the loop that starts at the next bar line. */
    private class Singer(val studio: StudioEngine, val bars: Int) : VoxCapture {
        override val sampleRate = FS
        var startBeat = 0.0
        var running = false
        override val level = 0f
        override val frames: Int get() = 0
        override fun recent(count: Int) = FloatArray(count)
        override fun start(): String? { running = true; startBeat = studio.beatNow(); return null }

        // A tune in A minor: (beat in the loop, length in beats, MIDI).
        private val tune = listOf(Triple(0.0, 1.0, 57), Triple(1.0, 0.5, 60), Triple(1.5, 1.0, 64), Triple(4.0, 2.0, 55), Triple(6.0, 1.0, 57))

        override fun stop(): FloatArray {
            running = false
            val spb = 60.0 / studio.bpm
            val barStart = ceil((startBeat + 1.0) / 4.0) * 4.0
            val out = FloatArray(((barStart - startBeat + bars * 4 + 1) * spb * FS).toInt())
            for ((b, len, midi) in tune) {
                val t0 = (barStart - startBeat + b) * spb + 0.09 // the voice reaches the recording 90 ms late (input and output latency)
                var phase = 0.0
                for (i in (t0 * FS).toInt() until ((t0 + len * spb) * FS).toInt()) {
                    val t = i.toDouble() / FS - t0
                    val f = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
                    phase += 2 * PI * f / FS
                    val env = minOf(1.0, t / 0.03, (len * spb - t) / 0.03).coerceAtLeast(0.0)
                    var s = 0.0
                    for (h in 1..5) s += sin(h * phase) / h
                    out[i] += (0.3 * env * s).toFloat()
                }
            }
            return out
        }
    }

    @Test
    fun aSungPhraseBecomesALoopingMelodyOnTheVoiceSynth() {
        val s = studio()
        val singer = Singer(s, 2)
        var transport = 0
        val session = VoxSession(s, singer) { transport++; s.play() }
        s.bass.set(com.vtlo.acid303.dsp.Param.TEMPO, com.vtlo.acid303.dsp.Param.bpmToNorm(120f))
        s.partOf(s.vox).on = false
        session.bars = 2
        session.toggle()
        assertEquals(1, transport) // REC started the transport
        val buf = FloatArray(512 * 2)
        var guard = 0
        val states = LinkedHashSet<VoxSession.State>()
        while (session.state != VoxSession.State.DONE && session.state != VoxSession.State.ERROR && guard++ < 4000) {
            s.render(buf, 512)
            session.tick()
            states.add(session.state)
            if (session.state == VoxSession.State.ANALYSING) Thread.sleep(5) // the analysis runs on its own thread
        }
        assertEquals("message: ${session.message}", VoxSession.State.DONE, session.state)
        assertTrue("went through the count-in and the listening: $states", VoxSession.State.COUNT_IN in states && VoxSession.State.LISTENING in states)
        assertTrue(!s.click) // the click is put back as it was
        assertTrue(s.partOf(s.vox).on)

        val m = session.melody!!
        assertEquals(listOf(57, 60, 64, 55, 57), m.notes.map { it.midi })
        assertEquals(listOf(0, 4, 6, 16, 24), m.notes.map { it.step })
        assertEquals(2, s.vox.chain)
        assertEquals(57, PatternBank.note(s.vox.bank.step(0, 0)))
        assertEquals(55, PatternBank.note(s.vox.bank.step(1, 0)))

        // And the synth plays it: audible, and its second bar follows the first.
        s.stop(); s.render(buf, 512)
        s.partOf(s.bass).on = false; s.partOf(s.drums).on = false; s.partOf(s.sampler).on = false
        s.play()
        var peak = 0f
        val seen = ArrayList<Int>()
        var last = -1
        repeat((9.0 * FS / 512).toInt()) {
            s.render(buf, 512)
            peak = maxOf(peak, buf.maxOf { kotlin.math.abs(it) })
            if (s.vox.currentStep == 0 && last != 0) seen.add(s.vox.playingPattern)
            last = s.vox.currentStep
        }
        assertTrue("the voice synth is audible", peak > 0.05f)
        assertEquals(listOf(0, 1, 0, 1), seen.take(4))
    }

    @Test
    fun aMicrophoneProblemIsReportedAndSilenceMakesNoMelody() {
        val s = studio()
        val broken = object : VoxCapture {
            override val sampleRate = FS
            override fun start() = "No microphone available"
            override fun stop() = FloatArray(0)
            override val level = 0f
            override val frames = 0
            override fun recent(count: Int) = FloatArray(count)
        }
        val session = VoxSession(s, broken) { s.play() }
        session.toggle()
        val buf = FloatArray(1024)
        repeat(50) { s.render(buf, 512); session.tick() }
        assertEquals(VoxSession.State.ERROR, session.state)
        assertEquals("No microphone available", session.message)

        val deaf = object : VoxCapture {
            override val sampleRate = FS
            override fun start(): String? = null
            override fun stop() = FloatArray(10 * FS)
            override val level = 0f
            override val frames = 0
            override fun recent(count: Int) = FloatArray(count)
        }
        val s2 = studio()
        val sn = VoxSession(s2, deaf) { s2.play() }
        sn.bars = 1
        sn.toggle()
        var guard = 0
        while (sn.state != VoxSession.State.ERROR && sn.state != VoxSession.State.DONE && guard++ < 3000) {
            s2.render(buf, 512); sn.tick(); if (sn.state == VoxSession.State.ANALYSING) Thread.sleep(5)
        }
        assertEquals(VoxSession.State.ERROR, sn.state)
        assertTrue(sn.message.startsWith("No melody"))
    }
}
