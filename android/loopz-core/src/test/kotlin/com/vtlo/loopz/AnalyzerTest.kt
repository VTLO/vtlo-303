package com.vtlo.loopz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

class AnalyzerTest {
    private val fs = 44100

    /** Four on the floor with off-beat hats and a clap on 2 and 4, [bpm] BPM, the first kick at [offset] seconds. */
    fun house(bpm: Double, seconds: Int, offset: Double): Track {
        val n = seconds * fs
        val d = FloatArray(n)
        val rnd = Random(7)
        val beat = fs * 60.0 / bpm
        var b = 0
        while (true) {
            val at = (offset * fs + b * beat).toInt()
            if (at >= n) break
            for (i in 0 until 9000) { if (at + i >= n) break
                val t = i.toDouble() / fs
                d[at + i] += (sin(2 * PI * (50 * t + 90 * (1 - exp(-t * 30)) / 30)) * exp(-t * 14) * 0.9).toFloat() }
            val h = (at + beat / 2).toInt()
            for (i in 0 until 2500) { if (h + i >= n) break; d[h + i] += ((rnd.nextFloat() - 0.5f) * exp(-i / 500.0).toFloat() * 0.4f) }
            if (b % 2 == 1) for (i in 0 until 5000) { if (at + i >= n) break; d[at + i] += ((rnd.nextFloat() - 0.5f) * exp(-i / 1200.0).toFloat() * 0.5f) }
            b++
        }
        return Track.of("t", "house", "test", fs, d, d)
    }

    private fun check(bpm: Double, offset: Double) {
        val t = house(bpm, 70, offset)
        val r = Analyzer.analyze(t)
        assertEquals("tempo of a $bpm BPM track", bpm, r.bpm.toDouble(), 0.3)
        // The grid must fall on the kicks: within 25 ms of a kick.
        val period = 60.0 / bpm
        var d = (r.firstBeat - offset) % period
        if (d > period / 2) d -= period
        if (d < -period / 2) d += period
        assertTrue("first beat off by ${d * 1000} ms", abs(d) < 0.025)
    }

    @Test fun findsHouseAt128() = check(128.0, 0.2)
    @Test fun findsDrumAndBassAt174() = check(174.0, 0.05)
    @Test fun findsSlowHipHopAt92() = check(92.0, 0.31)
    @Test fun findsTekno155() = check(155.0, 0.0)

    @Test fun findsTheTempoOfTheBuiltInAmenLoopTiledIntoATrack() {
        val lib = com.vtlo.looper.LoopLibrary.load(fs) { File("../drums/src/main/assets", it).inputStream() }
        for ((name, bpm) in listOf("lib:Amen Full 4 bars" to 140.0, "lib:DnB Roller" to 174.0)) {
            val c = lib.byId(name)!!
            val real = c.bpmFor(c.defaultBeats, fs).toDouble()
            val t = Track.tiled("x", name, "t", fs, c.data, 0f, 70.0)
            val r = Analyzer.analyze(t)
            assertEquals("$name", real, r.bpm.toDouble(), 0.6)
            assertEquals(bpm, real, 1.0)
        }
    }

    @Test fun waveformBinsFollowTheLoudness() {
        val d = FloatArray(fs) { if (it < fs / 2) 0.8f * sin(it * 0.1f) else 0.02f * sin(it * 0.1f) }
        val bins = WaveBins.of(Track.of("w", "w", "t", fs, d, d))
        assertTrue(bins.amp(10) > bins.amp(bins.size - 10) * 5)
    }
}
