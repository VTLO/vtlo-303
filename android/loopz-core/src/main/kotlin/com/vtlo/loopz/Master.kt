package com.vtlo.loopz

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * The mastering suite on the master bus: a three-band EQ, a compressor with a soft knee, a saturator, stereo width, and a
 * look-ahead peak limiter with a ceiling. Every knob is 0..1; the `*Db`, `ratio` and similar helpers give the real values.
 * Gain reduction and output level are exposed for the meters.
 */
class MasterChain(private val fs: Int) {
    @Volatile var on = true

    // EQ: 0.5 is flat, +-9 dB.
    @Volatile var low = 0.5f
    @Volatile var mid = 0.5f
    @Volatile var high = 0.5f
    // Compressor.
    @Volatile var compOn = true
    @Volatile var threshold = 0.3f   // 0 dB .. -30 dB
    @Volatile var ratioK = 0.25f     // 1:1 .. 12:1
    @Volatile var attack = 0.15f     // 1 .. 60 ms
    @Volatile var release = 0.3f     // 30 .. 500 ms
    @Volatile var makeup = 0.25f     // 0 .. 12 dB
    // Colour.
    @Volatile var drive = 0f         // saturation amount
    @Volatile var width = 0.5f       // 0 mono, 0.5 as is, 1 double width
    // Limiter.
    @Volatile var limiterOn = true
    @Volatile var ceiling = 0.1f     // 0 dB .. -6 dB
    @Volatile var gain = 0.5f        // output trim, +-6 dB

    @Volatile var reductionDb = 0f; private set
    @Volatile var limitDb = 0f; private set

    fun thresholdDb() = -threshold * 30.0
    fun ratio() = 1.0 + ratioK * 11.0
    fun attackMs() = 1.0 + attack * 59.0
    fun releaseMs() = 30.0 + release * 470.0
    fun makeupDb() = makeup * 12.0
    fun ceilingDb() = -ceiling * 6.0
    fun gainDb() = (gain - 0.5) * 12.0
    private fun eqDb(v: Float) = (v - 0.5) * 18.0

    private val lo = arrayOf(Bq(), Bq()); private val md = arrayOf(Bq(), Bq()); private val hi = arrayOf(Bq(), Bq())
    private var cLo = Float.NaN; private var cMd = Float.NaN; private var cHi = Float.NaN
    private var env = 0.0          // compressor detector (dB)
    private var grLin = 1.0        // smoothed compressor gain
    private val look = (0.0015 * fs).toInt().coerceAtLeast(8)
    private val dl = FloatArray(look); private val dr = FloatArray(look)
    private var wp = 0
    private var limGain = 1.0
    private var started = false
    private var fade = 1.0 // 0 = bypassed, 1 = processed

    /** Processes interleaved stereo in place. */
    fun process(x: FloatArray, frames: Int) {
        val goal = if (on) 1.0 else 0.0
        if (!started) { started = true; fade = goal }
        if (!on && fade < 0.001) { reductionDb = 0f; limitDb = 0f; return }
        val f = fs.toDouble()
        if (low != cLo) { cLo = low; for (b in lo) b.lowShelf(100.0, eqDb(low), f) }
        if (mid != cMd) { cMd = mid; for (b in md) b.peaking(1200.0, eqDb(mid), 0.6, f) }
        if (high != cHi) { cHi = high; for (b in hi) b.highShelf(8000.0, eqDb(high), f) }
        val thr = thresholdDb(); val rat = ratio()
        val aC = exp(-1.0 / (attackMs() * 0.001 * f)); val rC = exp(-1.0 / (releaseMs() * 0.001 * f))
        val mk = 10.0.pow((makeupDb() + gainDb()) / 20.0)
        val ceil = 10.0.pow(ceilingDb() / 20.0)
        val drv = drive.toDouble(); val dGain = 1.0 + drv * 4.0
        val w = width * 2.0
        val relLim = exp(-1.0 / (0.08 * f))
        var maxGr = 0.0; var maxLim = 0.0
        var i = 0
        for (n in 0 until frames) {
            val dryL = x[i].toDouble(); val dryR = x[i + 1].toDouble()
            var l = md[0].run(hi[0].run(lo[0].run(dryL))); var r = md[1].run(hi[1].run(lo[1].run(dryR)))
            if (compOn) {
                val lv = 20.0 * log10(max(abs(l), abs(r)) + 1e-9)
                env = if (lv > env) aC * env + (1 - aC) * lv else rC * env + (1 - rC) * lv
                val over = env - thr
                val knee = 6.0
                val red = when {
                    over <= -knee / 2 -> 0.0
                    over >= knee / 2 -> over * (1 - 1 / rat)
                    else -> (1 - 1 / rat) * (over + knee / 2).pow(2) / (2 * knee)
                }
                val g = 10.0.pow(-red / 20.0)
                grLin += (g - grLin) * (if (g < grLin) 0.05 else 0.002)
                l *= grLin; r *= grLin
                if (-20 * log10(grLin) > maxGr) maxGr = -20 * log10(grLin)
            } else grLin = 1.0
            l *= mk; r *= mk
            if (drv > 0.001) { l = tanh(l * dGain) / dGain; r = tanh(r * dGain) / dGain }
            val m = (l + r) * 0.5; val s = (l - r) * 0.5 * w
            l = m + s; r = m - s
            if (limiterOn) {
                // Look-ahead: the gain needed for this sample is reached before it comes out of the delay.
                val need = min(1.0, ceil / (max(abs(l), abs(r)) + 1e-9))
                limGain = if (need < limGain) limGain + (need - limGain) * 0.35 else limGain * relLim + (1 - relLim) * 1.0
                if (limGain > need && need < 1.0) limGain = min(limGain, need + (limGain - need) * 0.5)
                val ol = dl[wp].toDouble(); val or = dr[wp].toDouble()
                dl[wp] = l.toFloat(); dr[wp] = r.toFloat(); wp = (wp + 1) % look
                l = (ol * limGain).coerceIn(-ceil, ceil); r = (or * limGain).coerceIn(-ceil, ceil)
                if (-20 * log10(limGain) > maxLim) maxLim = -20 * log10(limGain)
            } else limGain = 1.0
            fade += (goal - fade) * 0.002
            x[i] = (dryL + (l - dryL) * fade).toFloat(); x[i + 1] = (dryR + (r - dryR) * fade).toFloat()
            i += 2
        }
        reductionDb = max(maxGr.toFloat(), reductionDb * 0.9f); limitDb = max(maxLim.toFloat(), limitDb * 0.9f)
    }

    /** Names for the presets: knob values for EQ, compressor, colour and limiter at once. */
    fun preset(name: String) {
        when (name) {
            "FLAT" -> { low = 0.5f; mid = 0.5f; high = 0.5f; compOn = false; drive = 0f; width = 0.5f; ceiling = 0.05f; makeup = 0f; gain = 0.5f; limiterOn = true }
            "CLUB" -> { low = 0.62f; mid = 0.48f; high = 0.56f; compOn = true; threshold = 0.3f; ratioK = 0.3f; attack = 0.2f; release = 0.25f; makeup = 0.3f; drive = 0.12f; width = 0.55f; ceiling = 0.08f; gain = 0.5f; limiterOn = true }
            "WARM" -> { low = 0.58f; mid = 0.54f; high = 0.42f; compOn = true; threshold = 0.22f; ratioK = 0.2f; attack = 0.3f; release = 0.45f; makeup = 0.2f; drive = 0.3f; width = 0.5f; ceiling = 0.1f; gain = 0.5f; limiterOn = true }
            "LOUD" -> { low = 0.6f; mid = 0.5f; high = 0.6f; compOn = true; threshold = 0.5f; ratioK = 0.5f; attack = 0.1f; release = 0.15f; makeup = 0.5f; drive = 0.25f; width = 0.6f; ceiling = 0.04f; gain = 0.5f; limiterOn = true }
        }
    }
}
