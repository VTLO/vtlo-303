package com.vtlo.looper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LooperTest {
    private val fs = 44100

    /** A click on every quarter note of a one-bar loop recorded at 120 BPM (an impulse is a clean thing to time). */
    private fun clickLoop(): LoopClip {
        val spb = fs / 2 // 120 BPM
        val d = FloatArray(spb * 4)
        for (b in 0 until 4) for (k in 0 until 40) d[b * spb + k] = if (b == 0) 1f else 0.6f
        return LoopClip("t", "click", "TEST", d, 4f, false)
    }

    private fun run(lane: (LoopLane) -> Unit, bpm: Float, bars: Int = 3): FloatArray {
        val e = LooperEngine(fs)
        e.lanes[0].set(clickLoop()); e.lanes[0].on = true
        lane(e.lanes[0])
        val frames = (bars * 4 * 60.0 / bpm * fs).toInt()
        val out = FloatArray(frames * 2)
        var beat = 0.0
        var done = 0
        while (done < frames) {
            val n = minOf(512, frames - done)
            val blk = FloatArray(n * 2)
            e.render(blk, n, beat, bpm, true)
            System.arraycopy(blk, 0, out, done * 2, n * 2)
            beat += n * bpm / 60.0 / fs
            done += n
        }
        return out
    }

    private fun onsets(x: FloatArray): List<Int> {
        val r = ArrayList<Int>()
        var last = -10000
        for (f in 0 until x.size / 2) if (abs(x[f * 2]) > 0.05f && f - last > fs / 20) { r.add(f); last = f }
        return r
    }

    @Test fun sliceModeKeepsTheClicksOnTheBeatsOfAnotherTempo() {
        val bpm = 150f
        val spb = fs * 60.0 / bpm
        val o = onsets(run({ }, bpm, 2))
        assertTrue("found ${o.size} clicks", o.size >= 7)
        for ((k, f) in o.take(8).withIndex()) assertEquals("click $k", k * spb, f.toDouble(), 80.0)
    }

    @Test fun tapeModeAlsoLocksToTheTempoAndOnlyStartsOnABar() {
        val bpm = 90f
        val spb = fs * 60.0 / bpm
        val o = onsets(run({ it.tape = true }, bpm, 2))
        assertTrue(o.size >= 7)
        for ((k, f) in o.take(8).withIndex()) assertEquals("click $k", k * spb, f.toDouble(), 80.0)
    }

    @Test fun aLaneSwitchedOnMidBarWaitsForTheNextBar() {
        val e = LooperEngine(fs)
        e.lanes[0].set(clickLoop()); e.lanes[0].on = true
        val out = FloatArray(2048 * 2)
        // The transport is at beat 1.5 of the bar: nothing may sound until beat 4.
        e.render(out, 2048, 0.0, 120f, true) // first block: bar 0 starts at once
        assertTrue(e.lanes[0].audible)
        val e2 = LooperEngine(fs)
        e2.lanes[0].set(clickLoop())
        e2.render(FloatArray(1024 * 2), 1024, 0.0, 120f, true) // running with the lane off: bar 0 passes
        e2.lanes[0].on = true
        val blk = FloatArray(1024 * 2)
        e2.render(blk, 1024, 1.5, 120f, true)
        assertTrue("silent until the next bar", blk.all { abs(it) < 1e-6f })
        assertTrue(!e2.lanes[0].audible)
    }

    @Test fun guessBeatsFindsTheBarCount() {
        assertEquals(4f, LoopLibrary.guessBeats(1.7533), 0f)
        assertEquals(16f, LoopLibrary.guessBeats(6.857), 0f)
        assertEquals(8f, LoopLibrary.guessBeats(2.76), 0f)
    }

    @Test fun theBuiltInLibraryLoadsWithAmenDnbAndTenOtherLoops() {
        val lib = LoopLibrary.load(fs) { java.io.File("../drums/src/main/assets", it).inputStream() }
        val cats = lib.all.groupBy { it.category }
        assertTrue("amen breaks: ${cats["AMEN"]?.size}", (cats["AMEN"]?.size ?: 0) >= 2)
        assertTrue("dnb loops", (cats["DNB"]?.size ?: 0) >= 3)
        assertEquals(10, cats["BREAKS"]?.size)
        for (c in lib.all) {
            val bpm = c.bpmFor(c.defaultBeats, fs)
            assertTrue("${c.name} runs at $bpm BPM", bpm in 80f..190f)
            assertTrue("${c.name} is silent", c.data.any { abs(it) > 0.05f })
        }
    }
}
