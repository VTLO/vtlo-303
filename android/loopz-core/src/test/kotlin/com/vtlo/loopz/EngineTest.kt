package com.vtlo.loopz

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class EngineTest {
    private val fs = 44100

    private fun sine(hz: Double, seconds: Int, amp: Float = 0.5f): Track {
        val d = FloatArray(seconds * fs) { (amp * sin(2 * PI * hz * it / fs)).toFloat() }
        return Track.of("s$hz", "sine", "t", fs, d, d).also { it.bpm = 120f }
    }

    /** A click on every beat of a [bpm] BPM track, so a beat has an exact place. */
    private fun clicks(bpm: Double, seconds: Int, first: Double = 0.0): Track {
        val d = FloatArray(seconds * fs)
        val beat = fs * 60.0 / bpm
        var b = 0
        while (true) { val at = (first * fs + b * beat).toInt(); if (at + 200 >= d.size) break; for (i in 0 until 200) d[at + i] = 0.8f * (1 - i / 200f); b++ }
        return Track.of("c$bpm", "clicks", "t", fs, d, d).also { it.bpm = bpm.toFloat(); it.firstBeat = first }
    }

    private fun run(e: LoopzEngine, seconds: Double, block: Int = 256): FloatArray {
        val frames = (seconds * fs).toInt()
        val out = FloatArray(frames * 2)
        var done = 0
        while (done < frames) {
            val n = minOf(block, frames - done)
            val b = FloatArray(n * 2)
            e.render(b, n)
            System.arraycopy(b, 0, out, done * 2, n * 2)
            done += n
        }
        return out
    }

    private fun rms(x: FloatArray, from: Int = 0): Double { var s = 0.0; for (i in from until x.size) s += x[i] * x[i]; return Math.sqrt(s / (x.size - from)) }

    @Test fun aDeckPlaysATrackAtTheSpeedOfThePitchFader() {
        val e = LoopzEngine(fs)
        e.decks[0].load(sine(440.0, 20))
        e.decks[0].pitch = 1f // +8 %
        e.decks[0].playing = true
        run(e, 4.0)
        // After the spin-up the track advances 1.08 frames per frame: about 4.3 s of track in 4 s.
        assertEquals(4.0 * 1.08, e.decks[0].position / fs, 0.2)
        assertTrue(e.decks[0].bpmNow in 129f..130f)
    }

    @Test fun theMotorBrakesLikeARecordAndSlowsBeforeItStops() {
        val e = LoopzEngine(fs)
        e.decks[0].load(sine(440.0, 30))
        e.decks[0].playing = true
        run(e, 2.0)
        val p0 = e.decks[0].position
        e.decks[0].playing = false
        run(e, 0.1)
        val s1 = e.decks[0].speed
        run(e, 0.3)
        val s2 = e.decks[0].speed
        assertTrue("slowing: $s1 -> $s2", s1 in 0.2f..0.95f && s2 < s1)
        run(e, 2.0)
        assertTrue(e.decks[0].speed < 0.02f)
        assertTrue("the brake carried it on a little", e.decks[0].position - p0 > fs * 0.02)
    }

    @Test fun aFingerOnThePlatterStopsItAndScratchingMovesTheRecordBackAndForth() {
        val e = LoopzEngine(fs)
        e.decks[0].load(sine(440.0, 30))
        e.decks[0].playing = true
        run(e, 1.0)
        e.decks[0].touch()
        val held = e.decks[0].position
        val silent = run(e, 0.3)
        assertTrue("held platter: silence", rms(silent, silent.size / 2) < 0.01)
        assertEquals(held, e.decks[0].position, fs * 0.05)
        e.decks[0].scratch(fs * 0.5) // half a second forward
        val fwd = run(e, 0.2)
        assertTrue("moving the record makes sound", rms(fwd) > 0.05)
        assertEquals(held + fs * 0.5, e.decks[0].position, fs * 0.06)
        e.decks[0].scratch(-fs * 0.8)
        run(e, 0.3)
        assertTrue("back past where it started", e.decks[0].position < held)
        e.decks[0].release()
        run(e, 1.0)
        assertTrue("the motor takes over again", e.decks[0].speed > 0.9f)
    }

    @Test fun cueReturnsToThePointAndPreviewsWhileHeld() {
        val e = LoopzEngine(fs)
        val d = e.decks[0]
        d.load(clicks(120.0, 30))
        d.seek(fs * 2.0); run(e, 0.05)
        d.cueDown(); d.cueUp() // sets the cue at 2 s (snapped to a beat)
        assertEquals(2.0, d.cue / fs, 0.1)
        d.playing = true
        run(e, 1.5)
        d.cueDown() // playing: back to the cue and stop
        run(e, 0.05)
        assertTrue(!d.playing)
        assertEquals(d.cue, d.position, fs * 0.02)
        d.cueDown() // on the cue point: preview
        run(e, 0.5)
        assertTrue(d.previewing && d.position > d.cue)
        d.cueUp(); run(e, 0.05)
        assertEquals(d.cue, d.position, fs * 0.02)
    }

    @Test fun syncBringsAnotherTempoAndTheBeatsInLine() {
        val e = LoopzEngine(fs)
        e.decks[0].load(clicks(120.0, 60, 0.0))
        e.decks[1].load(clicks(126.0, 60, 0.13)) // off by a beat grid offset too
        e.decks[0].playing = true
        run(e, 1.3)
        e.playPause(1) // auto sync: joins deck A's tempo and beats
        assertTrue(e.decks[1].sync)
        run(e, 6.0)
        assertEquals(120f, e.decks[1].bpmNow, 0.3f)
        val a = e.decks[0]; val b = e.decks[1]
        var diff = a.beatPhase() - b.beatPhase(); if (diff > 0.5) diff -= 1.0; if (diff < -0.5) diff += 1.0
        assertTrue("beat phase off by $diff", abs(diff) < 0.03)
    }

    @Test fun manualSyncAlsoWorksAndAutoSyncCanBeSwitchedOff() {
        val e = LoopzEngine(fs)
        e.autoSync = false
        e.decks[0].load(clicks(128.0, 40)); e.decks[1].load(clicks(100.0, 40))
        e.decks[0].playing = true; e.playPause(1)
        assertTrue(!e.decks[1].sync)
        run(e, 1.0)
        assertEquals(100f, e.decks[1].bpmNow, 0.1f)
        e.syncOn(1)
        run(e, 3.0)
        assertEquals(128f, e.decks[1].bpmNow, 0.3f)
    }

    @Test fun theMixerKillsBandsAndTheCrossfaderCutsADeck() {
        val e = LoopzEngine(fs)
        e.decks[0].load(sine(80.0, 30, 0.6f)); e.decks[0].playing = true
        val flat = rms(run(e, 1.5), fs)
        e.channels[0].low = 0f // kill the bass
        run(e, 0.5)
        val killed = rms(run(e, 1.0))
        assertTrue("low kill $flat -> $killed", killed < flat * 0.05)
        e.channels[0].low = 0.5f
        e.crossfader = 1f // all deck B
        run(e, 0.3)
        val cut = rms(run(e, 0.5))
        assertTrue("crossfader to B silences A ($cut)", cut < 0.005)
        e.crossfader = 0.5f; e.crossfaderCurve = 1
        run(e, 0.3)
        assertTrue(rms(run(e, 0.5)) > flat * 0.5)
    }

    @Test fun anAutoLoopRepeatsOneBarAndTheOutputNeverClips() {
        val e = LoopzEngine(fs)
        val d = e.decks[0]
        d.load(clicks(120.0, 30))
        d.seek(fs * 4.1); d.playing = true
        run(e, 0.3)
        d.autoLoop(4.0)
        assertTrue(d.loopOn)
        run(e, 6.0)
        assertTrue("the playhead stays inside the loop (${d.position / fs} s)", d.position / fs in 4.0..6.1)
        e.masterLevel = 1f
        e.channels[0].trim = 1f
        val loud = run(e, 1.0)
        assertTrue(loud.all { abs(it) <= 1.0f })
    }
}

class MasterTest {
    private fun loud(frames: Int, amp: Float) = FloatArray(frames * 2) { (amp * sin(2 * PI * 110.0 * (it / 2) / 44100.0)).toFloat() }

    @Test fun theLimiterHoldsTheOutputUnderTheCeiling() {
        val m = MasterChain(44100); m.preset("LOUD")
        val x = loud(44100, 2.5f); m.process(x, 44100)
        val ceil = Math.pow(10.0, m.ceilingDb() / 20.0)
        assertTrue("peak ${x.maxOf { abs(it) }}", x.drop(4000).all { abs(it) <= ceil + 1e-4 })
    }

    @Test fun theCompressorReducesLoudSignalsAndBypassIsTransparent() {
        val m = MasterChain(44100); m.limiterOn = false; m.compOn = true; m.threshold = 0.6f; m.ratioK = 0.6f; m.makeup = 0f
        val x = loud(44100, 0.8f); m.process(x, 44100)
        assertTrue("reduction ${m.reductionDb}", m.reductionDb > 3f)
        val y = loud(44100, 0.5f); val ref = y.copyOf()
        val b = MasterChain(44100); b.on = false; b.process(y, 44100)
        assertEquals(ref.toList(), y.toList())
    }

    @Test fun widthZeroMakesMono() {
        val m = MasterChain(44100); m.compOn = false; m.limiterOn = false; m.width = 0f
        val x = FloatArray(2000) { if (it % 2 == 0) 0.5f else -0.3f }; m.process(x, 1000)
        assertTrue((500 until 1000).all { abs(x[2 * it] - x[2 * it + 1]) < 1e-3 })
    }
}
