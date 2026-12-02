package com.vtlo.master

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class MasterChainTest {
    private val fs = 44100

    private fun sine(hz: Double, amp: Double, seconds: Double, stereoPhase: Double = 0.0): FloatArray {
        val n = (seconds * fs).toInt()
        val b = FloatArray(n * 2)
        for (i in 0 until n) {
            b[2 * i] = (amp * sin(2 * PI * hz * i / fs)).toFloat()
            b[2 * i + 1] = (amp * sin(2 * PI * hz * i / fs + stereoPhase)).toFloat()
        }
        return b
    }

    private fun run(c: MasterChain, x: FloatArray): FloatArray {
        val out = x.copyOf()
        var i = 0
        while (i < out.size) { val n = minOf(1024, (out.size - i) / 2); val blk = out.copyOfRange(i, i + n * 2); c.process(blk, n); blk.copyInto(out, i); i += n * 2 }
        return out
    }

    private fun peak(x: FloatArray, from: Int = 0): Float { var p = 0f; for (i in from until x.size) p = max(p, abs(x[i])); return p }
    private fun rms(x: FloatArray, from: Int): Double { var s = 0.0; var n = 0; for (i in from until x.size) { s += x[i] * x[i]; n++ }; return sqrt(s / n) }
    private fun db(x: Double) = 20 * log10(x)

    private fun neutral(): MasterChain = MasterChain(fs).also { c ->
        c.set(MasterParam.OUTPUT, 12f / 18f)
        c.setOn(MasterSection.COMP, false); c.setOn(MasterSection.SAT, false); c.setOn(MasterSection.LIMIT, false)
        c.set(MasterParam.LOW_CUT, 0f)
    }

    @Test fun flatChainPassesAudioUnchanged() {
        val c = neutral()
        val x = sine(1000.0, 0.5, 1.0)
        val y = run(c, x)
        assertEquals(db(rms(x, 8000)), db(rms(y, 8000)), 0.3)
    }

    @Test fun bypassIgnoresEveryKnob() {
        val c = MasterChain(fs)
        c.set(MasterParam.OUTPUT, 1f); c.set(MasterParam.DRIVE, 1f); c.bypass = true
        val x = sine(500.0, 0.4, 0.5)
        val y = run(c, x)
        assertEquals(db(rms(x, 4000)), db(rms(y, 4000)), 0.1)
    }

    @Test fun highShelfBoostsTheTopAndLeavesTheBottom() {
        val c = neutral()
        c.set(MasterParam.HIGH, 1f) // +12 dB
        val hi = run(c, sine(12000.0, 0.1, 0.5))
        val lo = run(MasterChain(fs).also { neutral(); it.set(MasterParam.HIGH, 1f); it.setOn(MasterSection.COMP, false); it.setOn(MasterSection.SAT, false); it.setOn(MasterSection.LIMIT, false); it.set(MasterParam.OUTPUT, 12f / 18f) }, sine(200.0, 0.1, 0.5))
        assertTrue("highs +", db(rms(hi, 8000)) - db(0.1 / sqrt(2.0)) > 9.0)
        assertTrue("lows unchanged", abs(db(rms(lo, 8000)) - db(0.1 / sqrt(2.0))) < 1.0)
    }

    @Test fun compressorReducesLoudPeaksAndReportsIt() {
        val c = MasterChain(fs)
        c.setOn(MasterSection.LIMIT, false); c.setOn(MasterSection.SAT, false)
        c.set(MasterParam.THRESHOLD, (-24f + 36f) / 36f); c.set(MasterParam.RATIO, 1f); c.set(MasterParam.MAKEUP, 0f)
        c.set(MasterParam.OUTPUT, 12f / 18f)
        val x = sine(1000.0, 0.8, 1.5)
        val y = run(c, x)
        assertTrue("reduced by 10 dB or more", db(rms(x, 30000)) - db(rms(y, 30000)) > 10.0)
        assertTrue(c.compReduction > 8f)
    }

    @Test fun limiterNeverExceedsTheCeiling() {
        val c = MasterChain(fs)
        c.setOn(MasterSection.COMP, false)
        c.set(MasterParam.PUSH, 1f) // +12 dB into the limiter
        c.set(MasterParam.CEILING, 0.5f) // -3 dB
        c.set(MasterParam.OUTPUT, 12f / 18f)
        val x = sine(100.0, 0.9, 1.0)
        for (i in x.indices step 3000) { x[i] = 1f }
        val y = run(c, x)
        val ceiling = Math.pow(10.0, -3.0 / 20).toFloat()
        assertTrue("peak ${peak(y, 4000)} <= ${ceiling * 1.02f}", peak(y, 4000) <= ceiling * 1.02f)
        assertTrue(c.limitReduction > 1f)
    }

    @Test fun widthZeroMakesAMonoMix() {
        val c = neutral()
        c.set(MasterParam.WIDTH, 0f)
        val y = run(c, sine(800.0, 0.5, 0.5, stereoPhase = 1.2))
        var d = 0f
        for (i in 4000 until y.size / 2) d = max(d, abs(y[2 * i] - y[2 * i + 1]))
        assertTrue("sides $d", d < 1e-4f)
    }

    @Test fun loudnessReadsAboutMinus23ForAMinus23DbfsSine() {
        val c = neutral()
        val x = sine(997.0, Math.pow(10.0, -23.0 / 20), 4.0)
        run(c, x)
        assertEquals(-23.0, c.momentaryLufs.toDouble(), 1.0)
        assertEquals(-23.0, c.integratedLufs.toDouble(), 1.0)
    }

    @Test fun presetsApplyEveryKnob() {
        val c = MasterChain(fs)
        MasterPresets.apply(c, MasterPresets.ALL.first { it.name == "CLUB" })
        assertTrue(c.value(MasterParam.LOW) > 2f)
        MasterPresets.apply(c, MasterPresets.ALL.first { it.name == "FLAT" })
        assertTrue(!c.isOn(MasterSection.COMP))
        assertEquals(0f, c.value(MasterParam.LOW), 0.01f)
    }
}
