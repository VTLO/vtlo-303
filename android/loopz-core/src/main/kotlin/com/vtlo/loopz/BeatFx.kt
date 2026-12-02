package com.vtlo.loopz

import com.vtlo.core.dsp.FdnReverb
import com.vtlo.core.dsp.PingPongDelay
import com.vtlo.fx.BeatRepeat
import com.vtlo.fx.Flanger
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow

/**
 * The effects rack: echo, reverb, flanger and roll, locked to the tempo and editable: the time division, the level (depth),
 * the feedback (echo repeats, reverb size, flanger feedback), the tone of the effect sound only, its mix, and where it is
 * inserted: on the master, or on deck A or deck B alone.
 */
class BeatFx(private val fs: Int) {
    enum class Kind(val label: String, val feedbackName: String) {
        ECHO("ECHO", "REPEATS"), REVERB("REVERB", "SIZE"), FLANGER("FLANGER", "FEEDBACK"), ROLL("ROLL", "GATE")
    }

    @Volatile var kind = Kind.ECHO
    @Volatile var on = false
    /** Index into [DIVISIONS]. */
    @Volatile var division = 3
    /** How much effect is heard (the LEVEL/DEPTH knob), 0..1. */
    @Volatile var depth = 0.5f
    /** Echo repeats, reverb size, flanger feedback: 0..1. */
    @Volatile var feedback = 0.5f
    /** Tone of the effect sound: below 0.5 darker, above 0.5 thinner; 0.5 leaves it alone. */
    @Volatile var tone = 0.5f
    /** Dry/wet: the amount of the effect added to the signal, 0..1 (0.7 is the neutral setting). */
    @Volatile var mix = 0.7f
    /** Where the effect is inserted: 0 = master, 1 = deck A, 2 = deck B. */
    @Volatile var target = 0

    private val delay = PingPongDelay(fs.toDouble())
    private val reverb = FdnReverb(fs.toDouble())
    private val flanger = Flanger(fs).apply { sync = true }
    private val roll = BeatRepeat(fs).apply { on = true }
    private var scratch = FloatArray(0)
    private var wetBuf = FloatArray(0)
    private var wet = 0.0
    /** How much of the effect is heard right now (for the display). */
    val wetLevel: Float get() = wet.toFloat()
    private var last: Kind? = null
    private val lp = DoubleArray(2); private val hpIn = DoubleArray(2); private val hpOut = DoubleArray(2)

    fun process(buf: FloatArray, frames: Int, bpm: Float, beat: Double) {
        val goal = if (on) 1.0 else 0.0
        if (!on && wet < 0.001) { if (last != null) { delay.clear(); last = null }; return }
        if (kind != last) { last = kind; delay.clear() }
        val n = frames * 2
        if (wetBuf.size < n) { wetBuf = FloatArray(n); scratch = FloatArray(n) }
        val beats = DIVISIONS[division.coerceIn(0, DIVISIONS.size - 1)].beats
        val d = depth.toDouble(); val fb = feedback.toDouble()
        when (kind) {
            Kind.ECHO -> {
                val sec = beats * 60.0 / bpm
                var i = 0
                for (f in 0 until frames) {
                    delay.process((buf[i] + buf[i + 1]) * 0.5, sec, 0.2 + 0.7 * fb)
                    wetBuf[i] = (delay.outL * (0.4 + 0.8 * d)).toFloat(); wetBuf[i + 1] = (delay.outR * (0.4 + 0.8 * d)).toFloat()
                    i += 2
                }
            }
            Kind.REVERB -> {
                var i = 0
                for (f in 0 until frames) {
                    reverb.process((buf[i] + buf[i + 1]) * 0.5, 0.35 + 0.6 * fb)
                    wetBuf[i] = (reverb.outL * (0.5 + 1.5 * d)).toFloat(); wetBuf[i + 1] = (reverb.outR * (0.5 + 1.5 * d)).toFloat()
                    i += 2
                }
            }
            Kind.FLANGER, Kind.ROLL -> {
                System.arraycopy(buf, 0, scratch, 0, n)
                if (kind == Kind.FLANGER) { flanger.set(3, 1f); flanger.set(1, 0.4f + 0.6f * depth); flanger.set(2, feedback); flanger.setDivision(division / (DIVISIONS.size - 1f)) }
                else { roll.set(0, division / (DIVISIONS.size - 1f)); roll.set(3, 1f) }
                (if (kind == Kind.FLANGER) flanger else roll).process(scratch, frames, bpm, beat)
                val m = if (kind == Kind.ROLL) (0.35 + 0.65 * (1.0 - fb)).coerceAtMost(1.0) else 0.3 + 0.7 * d
                for (k in 0 until n) wetBuf[k] = ((scratch[k] - buf[k]) * m).toFloat()
            }
        }
        // The tone of the effect sound, then its mix into the signal.
        val t = tone.toDouble()
        val lpA = if (t < 0.5) 1 - exp(-2 * PI * (200.0 * (18000.0 / 200.0).pow(t / 0.5)) / fs) else 1.0
        val hpA = if (t > 0.5) exp(-2 * PI * (20.0 * (3000.0 / 20.0).pow((t - 0.5) / 0.5)) / fs) else 0.0
        val gain = mix.toDouble() * 1.43
        val step = (goal - wet) / frames
        var i = 0
        for (f in 0 until frames) {
            wet += step
            for (c in 0..1) {
                lp[c] += (wetBuf[i + c] - lp[c]) * lpA
                val y = hpA * (hpOut[c] + lp[c] - hpIn[c]); hpIn[c] = lp[c]; hpOut[c] = y
                buf[i + c] += (y * wet * gain).toFloat()
            }
            i += 2
        }
        wet = goal
    }

    fun reset() { delay.clear(); flanger.reset(); roll.reset(); lp.fill(0.0); hpIn.fill(0.0); hpOut.fill(0.0) }

    class Division(val label: String, val beats: Double)

    companion object {
        val DIVISIONS = listOf(Division("1/8", 0.5), Division("1/4", 1.0), Division("1/2", 2.0), Division("1", 4.0), Division("2", 8.0), Division("3/4", 3.0))
    }
}
