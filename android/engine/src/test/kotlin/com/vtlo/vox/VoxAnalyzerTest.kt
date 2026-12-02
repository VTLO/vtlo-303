package com.vtlo.vox

import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.PatternBank
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoxAnalyzerTest {
    private val fs = 48000

    /** (start seconds, length seconds, MIDI pitch) */
    private class N(val t: Double, val len: Double, val midi: Double)

    /** A sung-like signal: a harmonic tone with a soft attack and release and a little vibrato, over a noise floor. */
    private fun voice(notes: List<N>, seconds: Double, noise: Double = 0.0, seed: Long = 1): FloatArray {
        val x = FloatArray((seconds * fs).toInt())
        val rnd = Random(seed)
        for (n in notes) {
            var phase = 0.0
            val a = (n.t * fs).toInt()
            val b = ((n.t + n.len) * fs).toInt().coerceAtMost(x.size)
            for (i in a until b) {
                val t = (i - a).toDouble() / fs
                val vib = 0.12 * sin(2 * PI * 5.5 * t) // semitones
                val f = 440.0 * 2.0.pow((n.midi + vib - 69.0) / 12.0)
                phase += 2 * PI * f / fs
                val env = minOf(1.0, t / 0.03, (n.t + n.len - i.toDouble() / fs) / 0.03).coerceAtLeast(0.0)
                var s = 0.0
                for (h in 1..6) s += sin(h * phase) / h
                x[i] += (0.3 * env * s).toFloat()
            }
        }
        if (noise > 0) for (i in x.indices) x[i] += (noise * (rnd.nextDouble() - 0.5)).toFloat()
        return x
    }

    private val tune = listOf(N(0.0, 0.5, 57.0), N(0.5, 0.25, 60.0), N(0.75, 0.5, 64.0), N(2.0, 1.0, 55.0), N(3.0, 0.5, 57.0))

    @Test
    fun theTrackerReadsTheNoteOfAToneWithinAFewCents() {
        val t = PitchTracker(fs)
        for (midi in listOf(45.0, 57.0, 64.0, 72.0, 81.0)) {
            val x = voice(listOf(N(0.0, 1.0, midi)), 1.0)
            val r = t.detect(x, 20000)
            assertTrue("midi $midi unvoiced", r.voiced)
            assertEquals("midi $midi", midi, r.midi, 0.35) // the vibrato moves it a little
        }
        assertTrue(!t.detect(FloatArray(fs), 1000).voiced) // silence
        val rnd = Random(3)
        assertTrue(!t.detect(FloatArray(fs) { (0.2 * (rnd.nextDouble() - 0.5)).toFloat() }, 1000).let { it.voiced && it.clarity > 0.7 })
    }

    @Test
    fun aSungMelodyBecomesTheSameNotesOnTheGrid() {
        // 120 BPM: a step is 125 ms, a bar 2 s; two bars.
        val m = VoxAnalyzer.analyze(voice(tune, 4.0), fs, 120f, 2, latencySeconds = 0.0)
        val got = m.notes.map { Triple(it.step, it.steps, it.midi) }
        assertEquals(listOf(Triple(0, 4, 57), Triple(4, 2, 60), Triple(6, 4, 64), Triple(16, 8, 55), Triple(24, 4, 57)), got)
        assertEquals(0, m.shift)
    }

    @Test
    fun noiseAndLatencyAndAnOffsetDoNotChangeTheMelody() {
        // 90 ms of latency: the voice arrives late and the notes move back; the loop starts 0.3 s into the recording.
        val late = tune.map { N(it.t + 0.09 + 0.3, it.len, it.midi) }
        val m = VoxAnalyzer.analyze(voice(late, 4.6, noise = 0.02), fs, 120f, 2, latencySeconds = 0.09, offset = (0.3 * fs).toInt())
        assertEquals(listOf(57, 60, 64, 55, 57), m.notes.map { it.midi })
        assertEquals(listOf(0, 4, 6, 16, 24), m.notes.map { it.step })
    }

    @Test
    fun aHighOrLowVoiceIsMovedByWholeOctavesIntoTheSynthRange() {
        val high = tune.map { N(it.t, it.len, it.midi + 12) } // A4 up to E5
        val mh = VoxAnalyzer.analyze(voice(high, 4.0), fs, 120f, 2, latencySeconds = 0.0)
        assertEquals(-12, mh.shift)
        assertEquals(listOf(57, 60, 64, 55, 57), mh.notes.map { it.midi })
        val low = tune.map { N(it.t, it.len, it.midi - 12) } // an octave below
        val ml = VoxAnalyzer.analyze(voice(low, 4.0), fs, 120f, 2, latencySeconds = 0.0)
        assertEquals(12, ml.shift)
        assertEquals(listOf(57, 60, 64, 55, 57), ml.notes.map { it.midi })
    }

    @Test
    fun silenceAndRoomNoiseGiveNoMelody() {
        val rnd = Random(9)
        val hiss = FloatArray(4 * fs) { (0.01 * (rnd.nextDouble() - 0.5)).toFloat() }
        assertTrue(VoxAnalyzer.analyze(hiss, fs, 120f, 2).notes.isEmpty())
        assertTrue(VoxAnalyzer.analyze(FloatArray(10), fs, 120f, 2).notes.isEmpty())
    }

    @Test
    fun theMelodyIsWrittenIntoChainedPatternsWithTiedLongNotes() {
        val e = AcidEngine(fs, vox = true)
        val m = VoxAnalyzer.analyze(voice(tune, 4.0), fs, 120f, 2, latencySeconds = 0.0)
        m.writeTo(e)
        assertEquals(2, e.chain)
        // First note: A3 for four steps: tied (slide) on the first three, not on the last.
        for (i in 0..3) {
            val s = e.bank.step(0, i)
            assertTrue(PatternBank.gate(s)); assertEquals(57, PatternBank.note(s))
            assertEquals(i < 3, PatternBank.slide(s))
        }
        assertTrue(!PatternBank.gate(e.bank.step(0, 10))) // the rest in bar one
        assertEquals(55, PatternBank.note(e.bank.step(1, 0))) // bar two starts on G3
        assertEquals(16, e.bank.length(0)); assertEquals(16, e.bank.length(1))
    }

    @Test
    fun theVoiceSynthPlaysTheChainBarAfterBarAndLoops() {
        val e = AcidEngine(fs, vox = true)
        VoxAnalyzer.analyze(voice(tune, 4.0), fs, 120f, 2, latencySeconds = 0.0).writeTo(e)
        e.set(com.vtlo.acid303.dsp.Param.TEMPO, com.vtlo.acid303.dsp.Param.bpmToNorm(120f))
        e.play()
        val seen = ArrayList<Int>()
        val buf = FloatArray(512 * 2)
        var last = -1
        repeat((9.0 * fs / 512).toInt()) {
            e.render(buf, 512)
            if (e.currentStep == 0 && last != 0) seen.add(e.playingPattern)
            last = e.currentStep
        }
        // Bar one, bar two, bar one again, bar two again.
        assertTrue("pattern order $seen", seen.take(4) == listOf(0, 1, 0, 1))
    }
}
