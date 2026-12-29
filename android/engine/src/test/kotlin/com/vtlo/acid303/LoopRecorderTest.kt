package com.vtlo.acid303

import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.MotionLoop
import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.DrumLoop
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.SampleBank
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/** Knob automation on the synths and recorded drum loops. */
class LoopRecorderTest {
    private val rate = 48000
    /** One sixteenth at the default 130 BPM, in frames. */
    private val step = (rate * 60.0 / 130.0 / 4.0).toInt()
    private val samples = SampleBank.load(rate) { path -> File("../drums/src/main/assets/$path").inputStream() }

    private fun drums() = DrumEngine(rate, samples)

    private fun run(e: com.vtlo.core.audio.SequencerEngine, frames: Int): FloatArray {
        val out = FloatArray(frames * 2)
        val buf = FloatArray(512)
        var done = 0
        while (done < frames) {
            val n = minOf(256, frames - done)
            e.render(buf, n)
            buf.copyInto(out, done * 2, 0, n * 2)
            done += n
        }
        return out
    }

    private fun peak(a: FloatArray) = a.maxOf { abs(it) }

    @Test
    fun aDrumTakeCapturesThePatternAndThenPlaysWithoutIt() {
        val d = drums()
        d.bank.toggle(0, 0, 0)
        d.bank.toggle(0, 1, 2)
        d.recordLoop(4)
        d.play()
        run(d, step * 5)
        val loop = d.loop
        assertNotNull(loop)
        assertEquals(4, loop!!.steps)
        assertEquals(listOf(0 to 0, 2 to 1), loop.hits.map { it.step to it.track })
        assertTrue(d.loopOn)
        assertEquals(0, d.loopRecording)

        d.bank.clear(0)
        d.setKit(0, Kit.TR606) // the loop keeps the sound it was recorded with
        assertTrue(peak(run(d, step * 8)) > 0.05f)
        d.loopOn = false
        run(d, rate)
        assertTrue(peak(run(d, step * 4)) < 0.001f)
    }

    @Test
    fun aDrumLoopDoesNotDoubleThePatternItWasRecordedFrom() {
        val plain = drums().apply { bank.toggle(0, 0, 0); bank.setLength(0, 4); play() }
        val looped = drums().apply { bank.toggle(0, 0, 0); bank.setLength(0, 4); recordLoop(4); play() }
        val a = run(plain, step * 12)
        val b = run(looped, step * 12)
        assertNotNull(looped.loop)
        assertArrayEquals(a, b, 1e-6f)
    }

    @Test
    fun aTapIsRecordedOnTheNearestStep() {
        val d = drums()
        d.recordLoop(8)
        d.play()
        run(d, step + step / 10) // just after step 1
        d.trigger(3, false)
        run(d, step * 2 - step / 5) // just before step 3
        d.trigger(4, false)
        run(d, step * 8)
        assertEquals(listOf(1 to 3, 3 to 4), d.loop!!.hits.map { it.step to it.track })
    }

    @Test
    fun stoppingDuringATakeKeepsTheOldLoop() {
        val d = drums()
        d.bank.toggle(0, 0, 0)
        d.recordLoop(8)
        d.play()
        run(d, step * 3)
        d.stop()
        run(d, 256)
        assertEquals(0, d.loopRecording)
        assertNull(d.loop)
    }

    @Test
    fun aDrumLoopSurvivesTheProjectText() {
        val d = drums()
        for (s in 0 until 8 step 2) d.bank.toggleAccent(0, 5, s)
        d.recordLoop(8)
        d.play()
        run(d, step * 10)
        val text = d.loop!!.serialize()
        assertEquals(d.loop!!.hits, DrumLoop.parse(text)!!.hits)
    }

    private fun synth() = AcidEngine(rate).apply {
        for (s in 0 until 16) bank.setStep(0, s, PatternBank.pack(36, true, false, false))
    }

    @Test
    fun aHeldKnobIsRecordedAndPlaysBackEveryLoop() {
        val e = synth()
        e.set(Param.CUTOFF, 0.2f)
        e.motion.on = true
        e.motion.recording = true
        e.play()
        run(e, step) // step 0 keeps the value the knob had
        e.touchKnob(Param.CUTOFF)
        e.set(Param.CUTOFF, 0.9f)
        run(e, step * 2) // steps 1 and 2 are written
        e.releaseKnob(Param.CUTOFF)
        e.motion.recording = false
        e.set(Param.CUTOFF, 0.5f) // the knob itself no longer matters while the lane plays
        run(e, step) // to the end of the first loop

        fun at(stepInLoop: Int): Float {
            run(e, step / 2)
            val v = e.shown(Param.CUTOFF)
            run(e, step - step / 2)
            assertTrue("step $stepInLoop", e.motion.slot >= 0)
            return v
        }
        for (loop in 0 until 2) {
            assertEquals(0.2f, at(0), 0.01f)
            assertEquals(0.9f, at(1), 0.01f)
            assertEquals(0.9f, at(2), 0.01f)
            assertEquals(0.2f, at(3), 0.01f)
        }
        e.motion.on = false
        assertEquals(0.5f, e.shown(Param.CUTOFF), 0f)
    }

    @Test
    fun automationChangesTheSoundAndTempoIsNeverRecorded() {
        fun render(motion: Boolean): FloatArray {
            val e = synth()
            e.motion.on = true
            e.motion.recording = true
            e.play()
            run(e, step)
            if (motion) {
                e.touchKnob(Param.CUTOFF); e.set(Param.CUTOFF, 1f)
                run(e, step)
                e.releaseKnob(Param.CUTOFF)
            } else run(e, step)
            e.touchKnob(Param.TEMPO); e.releaseKnob(Param.TEMPO)
            assertFalse(e.motion.has(Param.TEMPO))
            e.set(Param.CUTOFF, Param.CUTOFF.default)
            e.motion.recording = false
            run(e, step * 2)
            return run(e, step * 4)
        }
        val a = render(false)
        val b = render(true)
        assertTrue(a.indices.any { abs(a[it] - b[it]) > 0.01f })
    }

    @Test
    fun goingFromFourToEightStepsRepeatsTheTakeAndItSurvivesTheProjectText() {
        val m = MotionLoop()
        m.on = true
        m.recording = true
        m.touch(Param.RESONANCE, 0.3f)
        m.steps = 8
        val again = MotionLoop()
        assertTrue(again.deserialize(m.serialize()))
        assertEquals(8, again.steps)
        assertTrue(again.has(Param.RESONANCE))
        assertFalse(again.has(Param.CUTOFF))
        assertEquals(m.serialize(), again.serialize())
    }
}
