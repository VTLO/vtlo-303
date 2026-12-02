package com.vtlo.viz

import kotlin.math.PI
import kotlin.math.sin
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

class VizTest {
    @Test fun tapKeepsLatestSamplesInOrder() {
        val t = SignalTap(8)
        for (i in 1..12) t.push(i.toFloat())
        val out = FloatArray(4)
        t.latest(out)
        assertEquals(listOf(9f, 10f, 11f, 12f), out.toList())
    }

    @Test fun sinePeaksInItsBand() {
        val fs = 44100
        val a = SpectrumAnalyzer(fs)
        val tap = SignalTap(8192)
        repeat(8) { blk -> for (i in 0 until 1024) tap.push(0.8f * sin(2 * PI * 1000.0 * (blk * 1024 + i) / fs).toFloat()) }
        repeat(6) { a.update(tap) }
        val top = a.levels.indices.maxByOrNull { a.levels[it] }!!
        assertTrue("peak band at ${a.hzOf(top)} Hz", kotlin.math.abs(a.hzOf(top) - 1000.0) < 250)
        assertTrue(a.levels[top] > 0.7f)
        assertTrue(a.levels[2] < 0.3f)
    }
}
