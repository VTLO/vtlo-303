package com.vtlo.loopz

import com.vtlo.core.dsp.FdnReverb
import com.vtlo.core.dsp.PingPongDelay
import com.vtlo.fx.BeatRepeat
import com.vtlo.fx.Flanger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A small biquad (RBJ) for the channel EQs and the colour filter. */
internal class Bq {
    private var b0 = 1.0; private var b1 = 0.0; private var b2 = 0.0; private var a1 = 0.0; private var a2 = 0.0
    private var z1 = 0.0; private var z2 = 0.0
    fun run(x: Double): Double { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; return y }
    private fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
        b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0
    }
    fun flat() = set(1.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    fun lowShelf(f: Double, db: Double, fs: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val s = sin(w); val al = s / 2 * sqrt(2.0); val t = 2 * sqrt(a) * al
        set(a * ((a + 1) - (a - 1) * c + t), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - t), (a + 1) + (a - 1) * c + t, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - t)
    }
    fun highShelf(f: Double, db: Double, fs: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val s = sin(w); val al = s / 2 * sqrt(2.0); val t = 2 * sqrt(a) * al
        set(a * ((a + 1) + (a - 1) * c + t), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - t), (a + 1) - (a - 1) * c + t, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - t)
    }
    fun peaking(f: Double, db: Double, q: Double, fs: Double) {
        val a = 10.0.pow(db / 40); val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
        set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
    }
    fun lowpass(f: Double, q: Double, fs: Double) {
        val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
        set((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + al, -2 * c, 1 - al)
    }
    fun highpass(f: Double, q: Double, fs: Double) {
        val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
        set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
    }
}

/** One mixer channel: trim, a three-band EQ with kills, the colour filter, the channel fader and its crossfader side. */
class Channel(private val fs: Int) {
    @Volatile var trim = 0.5f
    @Volatile var hi = 0.5f
    @Volatile var mid = 0.5f
    @Volatile var low = 0.5f
    @Volatile var color = 0.5f
    @Volatile var fader = 1f
    /** 0 = THRU (ignores the crossfader), 1 = A side, 2 = B side. */
    @Volatile var assign = 0
    @Volatile var cue = false
    @Volatile var peakL = 0f; private set
    @Volatile var peakR = 0f; private set

    private val lo = arrayOf(Bq(), Bq()); private val md = arrayOf(Bq(), Bq()); private val hh = arrayOf(Bq(), Bq()); private val cf = arrayOf(Bq(), Bq())
    private var cLo = Float.NaN; private var cMd = Float.NaN; private var cHi = Float.NaN; private var cCo = Float.NaN
    private var gain = 0.0
    private var fadeGain = 0.0

    /** The EQ knob law: centre is flat, the left end kills the band, the right end gives 6 dB. */
    private fun eqDb(v: Float): Double = if (v < 0.5f) -60.0 * (1.0 - v / 0.5f).pow(1.6) else (v - 0.5) / 0.5 * 6.0

    /** Processes [frames] frames in place; [xf] is the crossfader's gain for this channel. */
    fun process(buf: FloatArray, frames: Int, xf: Double) {
        if (lo.isEmpty()) return
        if (low != cLo) { cLo = low; for (b in lo) b.lowShelf(110.0, eqDb(low), fs.toDouble()) }
        if (mid != cMd) { cMd = mid; for (b in md) b.peaking(1000.0, eqDb(mid), 0.7, fs.toDouble()) }
        if (hi != cHi) { cHi = hi; for (b in hh) b.highShelf(6000.0, eqDb(hi), fs.toDouble()) }
        if (color != cCo) {
            cCo = color
            for (b in cf) when {
                color < 0.47f -> b.lowpass(18000.0 * (160.0 / 18000.0).pow((0.47 - color) / 0.47), 1.6, fs.toDouble())
                color > 0.53f -> b.highpass(20.0 * (7000.0 / 20.0).pow((color - 0.53) / 0.47), 1.6, fs.toDouble())
                else -> b.flat()
            }
        }
        val trimDb = (trim - 0.5) * 24.0
        val target = 10.0.pow(trimDb / 20.0) * fader.toDouble().pow(1.6) * xf
        val step = (target - gain) / frames
        var pl = 0f; var pr = 0f
        var i = 0
        for (f in 0 until frames) {
            gain += step
            var l = buf[i].toDouble() * gain; var r = buf[i + 1].toDouble() * gain
            l = cf[0].run(hh[0].run(md[0].run(lo[0].run(l)))); r = cf[1].run(hh[1].run(md[1].run(lo[1].run(r))))
            buf[i] = l.toFloat(); buf[i + 1] = r.toFloat()
            val al = abs(buf[i]); val ar = abs(buf[i + 1])
            if (al > pl) pl = al; if (ar > pr) pr = ar
            i += 2
        }
        gain = target
        peakL = max(pl, peakL * 0.92f); peakR = max(pr, peakR * 0.92f)
    }
}
