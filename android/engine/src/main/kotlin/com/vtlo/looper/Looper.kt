package com.vtlo.looper

import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import com.vtlo.viz.SignalTap
import java.io.InputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One audio loop, mono at the engine's rate. [defaultBeats] is its length in quarter notes (4 = one bar). */
class LoopClip(val id: String, val name: String, val category: String, val data: FloatArray, val defaultBeats: Float, val builtIn: Boolean) {
    /** The loop's own tempo when it is [beats] quarter notes long. */
    fun bpmFor(beats: Float, sampleRate: Int): Float = beats * 60f * sampleRate / data.size

    /** A coarse picture of the waveform (peak per column), for the displays. */
    val peaks: FloatArray by lazy {
        val n = 480
        FloatArray(n) { i ->
            val a = (i.toLong() * data.size / n).toInt(); val b = max(a + 1, ((i + 1).toLong() * data.size / n).toInt())
            var m = 0f
            for (k in a until min(b, data.size)) m = max(m, abs(data[k]))
            m
        }
    }
}

/** Every loop the studio can play: the built-in ones and the user's. */
class LoopLibrary(val sampleRate: Int) {
    private val clips = CopyOnWriteArrayList<LoopClip>()

    val all: List<LoopClip> get() = clips

    fun add(clip: LoopClip) {
        clips.removeAll { it.id == clip.id }
        clips.add(clip)
    }

    fun remove(id: String) { clips.removeAll { it.id == id && !it.builtIn } }

    fun byId(id: String?): LoopClip? = clips.firstOrNull { it.id == id }

    /** Makes an id for a user loop called [name] that no other loop has. */
    fun freshId(name: String): String {
        var id = "user:$name"
        var n = 2
        while (byId(id) != null) id = "user:$name ($n)".also { n++ }
        return id
    }

    companion object {
        /** The length in quarter notes (2, 4, 8, 16 or 32) that puts [seconds] closest to a dance tempo. */
        fun guessBeats(seconds: Double): Float {
            val options = listOf(2f, 4f, 8f, 16f, 32f)
            return options.filter { it * 60.0 / seconds in 80.0..190.0 }.minByOrNull { abs(it * 60.0 / seconds - 140.0) }
                ?: options.minBy { abs(it * 60.0 / seconds - 140.0) }
        }

        /** Loads the built-in loops: `loops/index.txt` lists them (file|name|category|beats), each file a mono WAV. */
        fun load(sampleRate: Int, open: (String) -> InputStream): LoopLibrary {
            val lib = LoopLibrary(sampleRate)
            val index = open("loops/index.txt").bufferedReader().use { it.readLines() }
            for (line in index) {
                val f = line.split("|")
                if (f.size < 4) continue
                val w = open("loops/${f[0]}.wav").use(WavReader::read)
                lib.add(LoopClip("lib:${f[1]}", f[1], f[2], Resampler.resample(w.data, w.sampleRate, sampleRate), f[3].toFloat(), true))
            }
            return lib
        }
    }
}

/** What a lane plays and how. */
class LoopLane(val index: Int) {
    @Volatile var clip: LoopClip? = null
        private set

    /** The loop's length in quarter notes as the lane reads it (bars × 4); the loop's tempo follows from it. */
    @Volatile var beats = 4f

    /** The user wants the lane to play: it starts at the next bar and stops at once. */
    @Volatile var on = false
    @Volatile var level = 0.8f
    @Volatile var pan = 0.5f
    /** DJ filter: below 0.5 a low-pass, above it a high-pass. */
    @Volatile var filter = 0.5f
    /** 0 = half speed, 1 = normal, 2 = double. */
    @Volatile var speed = 1
    /** The slice size in SLICE mode: 0 = 1/8, 1 = 1/16, 2 = 1/32. */
    @Volatile var grid = 1
    /** Starts the loop this many 16th notes late (rotates it). */
    @Volatile var shift = 0
    /** TAPE: the loop is resampled to the tempo (pitch follows). SLICE: pieces keep their pitch. */
    @Volatile var tape = false

    // For the displays
    @Volatile var audible = false
    @Volatile var position = 0f
    @Volatile var meter = 0f

    fun set(c: LoopClip?, beatsOverride: Float? = null) {
        clip = c
        beats = beatsOverride ?: c?.defaultBeats ?: 4f
    }

    val speedFactor: Float get() = when (speed) { 0 -> 0.5f; 2 -> 2f; else -> 1f }
    val sliceBeats: Float get() = when (grid) { 0 -> 0.5f; 2 -> 0.125f; else -> 0.25f }

    fun reset() { on = false; audible = false; level = 0.8f; pan = 0.5f; filter = 0.5f; speed = 1; grid = 1; shift = 0; tape = false; set(null) }

    // Audio thread only
    internal var lastBar = -1
    internal var env = 0.0
    internal var curSlice = -1
    internal val cur = Voice()
    internal val old = Voice()
    internal var lp1 = 0.0; internal var lp2 = 0.0; internal var hp1 = 0.0; internal var hp2 = 0.0

    internal class Voice {
        var data: FloatArray? = null
        var pos = 0.0
        var t = 0
        var naturalEnd = 0
        var life = 0
        fun copyFrom(o: Voice) { data = o.data; pos = o.pos; t = o.t; naturalEnd = o.naturalEnd; life = o.life }
    }
}

/**
 * The loop player: [LANES] lanes, each playing one loop locked to the studio's transport. A loop of a known length is
 * kept in time at any tempo: SLICE mode cuts it into 1/8, 1/16 or 1/32 note pieces and starts each piece on the beat
 * (the pitch never moves); TAPE mode resamples it (as a turntable does). Lanes start at the next bar.
 */
class LooperEngine(val sampleRate: Int) {
    val lanes = Array(LANES) { LoopLane(it) }
    @Volatile var library = LoopLibrary(sampleRate)
    val tap = SignalTap(8192)

    private val fs = sampleRate.toDouble()
    private val fade = max(16, (sampleRate * 0.0015).toInt())
    private val tmp = FloatArray(2)

    fun reset() { lanes.forEach { it.reset() } }

    /** Mixes the lanes into [out] (interleaved stereo). [beat] is the transport position at the first frame, in quarter notes. */
    fun render(out: FloatArray, frames: Int, beat: Double, bpm: Float, running: Boolean) {
        val db = bpm / 60.0 / fs
        var any = false
        for (lane in lanes) {
            val clip = lane.clip
            if (clip == null || clip.data.isEmpty()) { lane.audible = false; lane.meter = 0f; continue }
            if (!running) {
                lane.lastBar = -1; lane.curSlice = -1; lane.cur.data = null; lane.old.data = null; lane.env = 0.0
                lane.audible = false; lane.meter *= 0.9f
                continue
            }
            any = true
            renderLane(lane, clip, out, frames, beat, db)
        }
        // The looper's own picture of the mix for the displays.
        if (any) { var i = 0; for (f in 0 until frames) { tap.push((out[i] + out[i + 1]) * 0.5f); i += 2 } }
    }

    private fun renderLane(lane: LoopLane, clip: LoopClip, out: FloatArray, frames: Int, beat0: Double, db: Double) {
        val data = clip.data
        val beats = lane.beats.toDouble()
        val spb = data.size / beats // samples of the loop per quarter note
        val speed = lane.speedFactor.toDouble()
        val sliceBeats = lane.sliceBeats.toDouble()
        val shiftBeats = lane.shift * 0.25
        val tape = lane.tape
        val level = lane.level.toDouble()
        val gl = cos(lane.pan * PI / 2) * sqrt(2.0)
        val gr = sin(lane.pan * PI / 2) * sqrt(2.0)
        val f = lane.filter
        val lowpass = f < 0.47f
        val highpass = f > 0.53f
        val a = if (lowpass) 1 - exp(-2 * PI * 20000.0 * (100.0 / 20000.0).pow((0.47 - f) / 0.47) / fs)
        else if (highpass) 1 - exp(-2 * PI * 20.0 * (8000.0 / 20.0).pow((f - 0.53) / 0.47) / fs) else 0.0
        val envStep = 1.0 / (0.005 * fs)
        var peak = 0f
        var beat = beat0
        var i = 0
        for (n in 0 until frames) {
            val bar = floor(beat / 4).toInt()
            if (lane.on && !lane.audible && bar != lane.lastBar) { lane.audible = true; lane.env = 1.0 } // a bar line starts the loop at once, downbeat included
            if (!lane.on) lane.audible = false
            lane.lastBar = bar
            val target = if (lane.audible) 1.0 else 0.0
            lane.env += (target - lane.env).coerceIn(-envStep, envStep)
            var s = 0.0
            if (lane.env > 0.0001 || lane.audible) {
                var p = (beat * speed + shiftBeats) % beats
                if (p < 0) p += beats
                if (tape) {
                    s = interp(data, p / beats * data.size)
                    lane.curSlice = -1
                } else {
                    val idx = floor(p / sliceBeats).toInt()
                    if (idx != lane.curSlice) {
                        lane.curSlice = idx
                        if (lane.cur.data != null) { lane.old.copyFrom(lane.cur); lane.old.naturalEnd = lane.old.t.coerceAtMost(lane.old.naturalEnd) }
                        val natural = (sliceBeats * spb).toInt()
                        lane.cur.data = data; lane.cur.pos = idx * sliceBeats * spb; lane.cur.t = 0
                        lane.cur.naturalEnd = natural; lane.cur.life = natural + fade
                    }
                    s = voice(lane.cur, data.size) + voice(lane.old, data.size)
                }
                lane.position = (p / beats).toFloat()
            }
            if (lowpass) { lane.lp1 += a * (s - lane.lp1); lane.lp2 += a * (lane.lp1 - lane.lp2); s = lane.lp2 }
            else if (highpass) { lane.hp1 += a * (s - lane.hp1); lane.hp2 += a * ((s - lane.hp1) - lane.hp2); s = (s - lane.hp1) - lane.hp2 }
            val v = s * level * lane.env * MIX_GAIN
            out[i] += (v * gl).toFloat(); out[i + 1] += (v * gr).toFloat()
            val av = abs(v).toFloat(); if (av > peak) peak = av
            beat += db
            i += 2
        }
        lane.meter = max(peak, lane.meter * exp(-frames / (0.3 * fs)).toFloat())
    }

    private fun voice(v: LoopLane.Voice, size: Int): Double {
        val d = v.data ?: return 0.0
        if (v.t >= v.life) { v.data = null; return 0.0 }
        var g = if (v.t < fade) v.t.toDouble() / fade else 1.0
        if (v.t > v.naturalEnd) g *= 1.0 - (v.t - v.naturalEnd).toDouble() / fade
        val s = interp(d, v.pos) * g.coerceIn(0.0, 1.0)
        v.pos += 1.0; if (v.pos >= size) v.pos -= size
        v.t++
        return s
    }

    private fun interp(d: FloatArray, pos: Double): Double {
        val n = d.size
        var i = pos.toInt() % n
        if (i < 0) i += n
        val fr = pos - floor(pos)
        val a = d[i].toDouble()
        val b = d[if (i + 1 >= n) 0 else i + 1].toDouble()
        return a + (b - a) * fr
    }

    companion object {
        const val LANES = 4
        private const val MIX_GAIN = 0.5
    }
}
