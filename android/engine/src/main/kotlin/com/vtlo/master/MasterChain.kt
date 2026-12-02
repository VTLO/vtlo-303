package com.vtlo.master

import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/** The five blocks of the mastering chain, in signal order; each can be switched off. */
enum class MasterSection(val label: String) { EQ("EQ"), COMP("COMPRESSOR"), SAT("SATURATION"), STEREO("STEREO"), LIMIT("LIMITER") }

/** One knob of the mastering chain: normalized 0..1 with the real value and its text. */
enum class MasterParam(val key: String, val label: String, val default: Float, val section: MasterSection?, val detents: Int = 0) {
    LOW_CUT("lowcut", "LOW CUT", 0f, MasterSection.EQ),
    LOW("low", "LOW", 0.5f, MasterSection.EQ),
    MID("mid", "MID", 0.5f, MasterSection.EQ),
    MID_FREQ("midfreq", "MID FREQ", 0.46f, MasterSection.EQ),
    HIGH("high", "HIGH", 0.5f, MasterSection.EQ),

    THRESHOLD("thresh", "THRESHOLD", 0.62f, MasterSection.COMP),
    RATIO("ratio", "RATIO", 0.17f, MasterSection.COMP),
    ATTACK("attack", "ATTACK", 0.35f, MasterSection.COMP),
    RELEASE("release", "RELEASE", 0.35f, MasterSection.COMP),
    MAKEUP("makeup", "MAKEUP", 0f, MasterSection.COMP),
    MIX("mix", "MIX", 1f, MasterSection.COMP),

    DRIVE("drive", "DRIVE", 0f, MasterSection.SAT),
    TONE("tone", "TONE", 0.5f, MasterSection.SAT),

    WIDTH("width", "WIDTH", 0.5f, MasterSection.STEREO),
    BASS_MONO("bassmono", "BASS MONO", 0f, MasterSection.STEREO),

    PUSH("push", "PUSH", 0f, MasterSection.LIMIT),
    CEILING("ceiling", "CEILING", 0.92f, MasterSection.LIMIT),

    OUTPUT("output", "OUTPUT", 0.667f, null);

    /** The real value: dB, Hz, ms, percent or a ratio, by parameter. */
    fun value(n: Float): Float = when (this) {
        LOW_CUT -> 20f * 10f.pow(n)              // 20 .. 200 Hz
        LOW, MID, HIGH -> (n - 0.5f) * 24f         // -12 .. +12 dB
        MID_FREQ -> 200f * 25f.pow(n)              // 200 Hz .. 5 kHz
        THRESHOLD -> -36f + n * 36f                // -36 .. 0 dB
        RATIO -> 1f + n * 9f                        // 1 : 1 .. 10 : 1
        ATTACK -> 1f * 100f.pow(n)                  // 1 .. 100 ms
        RELEASE -> 30f * 26.67f.pow(n)              // 30 .. 800 ms
        MAKEUP -> n * 12f                           // 0 .. +12 dB
        MIX -> n * 100f                             // %
        DRIVE -> n * 100f                           // %
        TONE -> (n - 0.5f) * 200f                   // -100 (dark) .. +100 (bright)
        WIDTH -> n * 200f                           // 0 .. 200 %
        BASS_MONO -> if (n < 0.02f) 0f else 40f * 7.5f.pow(n) // off, 40 .. 300 Hz
        PUSH -> n * 12f                             // 0 .. +12 dB
        CEILING -> -6f + n * 6f                     // -6 .. 0 dB
        OUTPUT -> -12f + n * 18f                    // -12 .. +6 dB
    }

    fun text(n: Float): String {
        val v = value(n)
        return when (this) {
            LOW_CUT -> if (n < 0.02f) "OFF" else "${v.toInt()} Hz"
            LOW, MID, HIGH, MAKEUP, PUSH, CEILING, OUTPUT, THRESHOLD -> if (abs(v) < 0.05f) "0.0 dB" else String.format("%+.1f dB", v)
            MID_FREQ -> if (v >= 1000f) String.format("%.1f kHz", v / 1000f) else "${v.toInt()} Hz"
            RATIO -> String.format("%.1f:1", v)
            ATTACK, RELEASE -> "${v.toInt()} ms"
            MIX, DRIVE -> "${v.toInt()} %"
            TONE -> if (abs(v) < 4f) "0" else String.format("%+d", v.toInt())
            WIDTH -> "${v.toInt()} %"
            BASS_MONO -> if (v == 0f) "OFF" else "${v.toInt()} Hz"
        }
    }

    companion object {
        fun forSection(s: MasterSection) = entries.filter { it.section == s }
    }
}

/**
 * The mastering chain applied to the whole mix: EQ (low cut, low shelf, mid bell, high shelf), a glue compressor,
 * saturation, stereo width with mono bass, a peak limiter and an output gain (no latency: it can sit on a live instrument). Also measures what comes out:
 * gain reduction, peak, loudness (K-weighted, momentary and integrated, in LUFS).
 *
 * Parameters are written from the UI thread and read on the audio thread (lock-free).
 */
class MasterChain(private val sampleRate: Int) {
    private val values = AtomicIntegerArray(MasterParam.entries.size).also { a ->
        MasterParam.entries.forEach { a.set(it.ordinal, it.default.toRawBits()) }
    }
    private val enabled = BooleanArray(MasterSection.entries.size) { true }

    /** Bypasses the whole chain (the output gain too). */
    @Volatile var bypass = false

    fun get(p: MasterParam): Float = Float.fromBits(values.get(p.ordinal))
    fun set(p: MasterParam, v: Float) = values.set(p.ordinal, v.coerceIn(0f, 1f).toRawBits())
    fun value(p: MasterParam): Float = p.value(get(p))
    fun isOn(s: MasterSection): Boolean = enabled[s.ordinal]
    fun setOn(s: MasterSection, on: Boolean) { enabled[s.ordinal] = on }
    fun resetParams() { MasterParam.entries.forEach { set(it, it.default) }; MasterSection.entries.forEach { setOn(it, true) }; bypass = false }

    // ─── Meters (read from the UI) ───
    @Volatile var compReduction = 0f; private set      // dB, >= 0
    @Volatile var limitReduction = 0f; private set     // dB, >= 0
    /** The level going into the chain, in dB (peak, falling), for the compressor display. */
    @Volatile var inputDb = -96f; private set
    @Volatile var peakL = 0f; private set
    @Volatile var peakR = 0f; private set
    @Volatile var momentaryLufs = -70f; private set
    @Volatile var integratedLufs = -70f; private set
    /** The stereo correlation of the output, -1..1 (1 = mono). */
    @Volatile var correlation = 1f; private set

    private val fs = sampleRate.toDouble()

    // ─── EQ ───
    private class Bq {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        var z1 = 0.0; var z2 = 0.0
        fun run(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
        fun set(nb0: Double, nb1: Double, nb2: Double, na0: Double, na1: Double, na2: Double) {
            b0 = nb0 / na0; b1 = nb1 / na0; b2 = nb2 / na0; a1 = na1 / na0; a2 = na2 / na0
        }
        fun highpass(f: Double, q: Double, fs: Double) {
            val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + al, -2 * c, 1 - al)
        }
        fun lowShelf(f: Double, gainDb: Double, fs: Double) {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * f / fs; val c = cos(w); val s = sin(w)
            val al = s / 2 * sqrt(2.0); val t = 2 * sqrt(a) * al
            set(a * ((a + 1) - (a - 1) * c + t), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - t),
                (a + 1) + (a - 1) * c + t, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - t)
        }
        fun highShelf(f: Double, gainDb: Double, q: Double, fs: Double) {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * f / fs; val c = cos(w); val s = sin(w)
            val al = s / (2 * q); val t = 2 * sqrt(a) * al
            set(a * ((a + 1) + (a - 1) * c + t), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - t),
                (a + 1) - (a - 1) * c + t, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - t)
        }
        fun peaking(f: Double, gainDb: Double, q: Double, fs: Double) {
            val a = 10.0.pow(gainDb / 40); val w = 2 * PI * f / fs; val c = cos(w); val al = sin(w) / (2 * q)
            set(1 + al * a, -2 * c, 1 - al * a, 1 + al / a, -2 * c, 1 - al / a)
        }
    }

    private val hpL = Bq(); private val hpR = Bq()
    private val loL = Bq(); private val loR = Bq()
    private val miL = Bq(); private val miR = Bq()
    private val hiL = Bq(); private val hiR = Bq()
    private val satToneL = Bq(); private val satToneR = Bq()

    // K-weighting for the loudness meter
    private val kShelf = Bq().also { it.highShelf(1681.97, 3.9998, 0.7072, fs) }
    private val kHigh = Bq().also { it.highpass(38.1355, 0.5003, fs) }
    private val kShelfR = Bq().also { it.highShelf(1681.97, 3.9998, 0.7072, fs) }
    private val kHighR = Bq().also { it.highpass(38.1355, 0.5003, fs) }

    // Bass-mono crossover: a one-pole low-pass of the sides
    private var sideLp = 0.0

    // Compressor state
    private var env = 0.0

    // Limiter state: instant attack (no look-ahead, so the chain adds no latency), smooth release
    private var limGain = 1.0

    // Loudness measurement: 100 ms blocks of K-weighted power, momentary = last 4, integrated from a histogram
    private val blockLen = max(1, sampleRate / 10)
    private var blockAcc = 0.0
    private var blockCount = 0
    private val last4 = DoubleArray(4)
    private var last4Idx = 0
    private var blocksSeen = 0
    private val histCount = LongArray(HIST_BINS)
    private val histPower = DoubleArray(HIST_BINS)
    @Volatile private var resetLoudness = false

    @Volatile private var resetRequested = false

    /** Clears filter, detector and limiter state (stop / panic); runs on the next audio block. */
    fun reset() { resetRequested = true }

    /** Restarts the integrated loudness measurement. */
    fun resetMeters() { resetLoudness = true }

    // Smoothed parameters (recomputed each block)
    private var lastEq = FloatArray(5) { Float.NaN }

    private fun updateEq() {
        val cur = floatArrayOf(get(MasterParam.LOW_CUT), get(MasterParam.LOW), get(MasterParam.MID), get(MasterParam.MID_FREQ), get(MasterParam.HIGH))
        if (cur.contentEquals(lastEq)) return
        lastEq = cur
        val cut = MasterParam.LOW_CUT.value(cur[0]).toDouble()
        for (b in arrayOf(hpL, hpR)) b.highpass(cut, 0.707, fs)
        for (b in arrayOf(loL, loR)) b.lowShelf(100.0, MasterParam.LOW.value(cur[1]).toDouble(), fs)
        for (b in arrayOf(miL, miR)) b.peaking(MasterParam.MID_FREQ.value(cur[3]).toDouble(), MasterParam.MID.value(cur[2]).toDouble(), 0.9, fs)
        for (b in arrayOf(hiL, hiR)) b.highShelf(8000.0, MasterParam.HIGH.value(cur[4]).toDouble(), 0.707, fs)
    }

    // ─── For the displays (UI thread) ───
    private val curve = arrayOf(Bq(), Bq(), Bq(), Bq())

    /** The EQ's response in dB at [points] log-spaced frequencies from 20 Hz to 20 kHz (flat when the EQ is off). */
    fun eqCurve(out: FloatArray) {
        val on = isOn(MasterSection.EQ) && !bypass
        val cutOn = get(MasterParam.LOW_CUT) >= 0.02f
        curve[0].highpass(value(MasterParam.LOW_CUT).toDouble(), 0.707, fs)
        curve[1].lowShelf(100.0, value(MasterParam.LOW).toDouble(), fs)
        curve[2].peaking(value(MasterParam.MID_FREQ).toDouble(), value(MasterParam.MID).toDouble(), 0.9, fs)
        curve[3].highShelf(8000.0, value(MasterParam.HIGH).toDouble(), 0.707, fs)
        for (i in out.indices) {
            if (!on) { out[i] = 0f; continue }
            val hz = 20.0 * 1000.0.pow(i.toDouble() / (out.size - 1))
            val w = 2 * PI * hz / fs
            var total = 0.0
            for ((k, b) in curve.withIndex()) {
                if (k == 0 && !cutOn) continue
                val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
                val nr = b.b0 + b.b1 * c1 + b.b2 * c2; val ni = -(b.b1 * s1 + b.b2 * s2)
                val dr = 1 + b.a1 * c1 + b.a2 * c2; val di = -(b.a1 * s1 + b.a2 * s2)
                total += 10 * log10(max((nr * nr + ni * ni) / (dr * dr + di * di), 1e-12))
            }
            out[i] = total.toFloat()
        }
    }

    /** The compressor's output level in dB for an input of [inDb] (static curve, before the mix control). */
    fun compOut(inDb: Float): Float {
        if (!isOn(MasterSection.COMP) || bypass) return inDb
        val thresh = value(MasterParam.THRESHOLD)
        val ratio = value(MasterParam.RATIO)
        val over = inDb - thresh
        val knee = 6f
        val gr = if (over > knee / 2) over * (1 - 1 / ratio) else if (over > -knee / 2) { val x = over + knee / 2; (1 - 1 / ratio) * x * x / (2 * knee) } else 0f
        return inDb - gr + value(MasterParam.MAKEUP)
    }

    private fun db(x: Double) = 20 * log10(max(x, 1e-9))
    private fun lin(db: Double) = 10.0.pow(db / 20)

    /** Processes [frames] interleaved stereo frames in place. */
    fun process(buf: FloatArray, frames: Int) {
        if (resetLoudness) { resetLoudness = false; histCount.fill(0); histPower.fill(0.0); blocksSeen = 0; last4.fill(0.0); integratedLufs = -70f }
        if (resetRequested) {
            resetRequested = false
            for (b in arrayOf(hpL, hpR, loL, loR, miL, miR, hiL, hiR, satToneL, satToneR)) { b.z1 = 0.0; b.z2 = 0.0 }
            env = -120.0; sideLp = 0.0; limGain = 1.0
        }
        val bp = bypass
        val eqOn = !bp && isOn(MasterSection.EQ)
        val compOn = !bp && isOn(MasterSection.COMP)
        val satOn = !bp && isOn(MasterSection.SAT)
        val stOn = !bp && isOn(MasterSection.STEREO)
        val limOn = !bp && isOn(MasterSection.LIMIT)
        if (eqOn) updateEq()
        val cutOn = get(MasterParam.LOW_CUT) >= 0.02f

        val thresh = value(MasterParam.THRESHOLD).toDouble()
        val ratio = value(MasterParam.RATIO).toDouble()
        val atk = exp(-1.0 / (value(MasterParam.ATTACK) / 1000.0 * fs))
        val rel = exp(-1.0 / (value(MasterParam.RELEASE) / 1000.0 * fs))
        val makeup = lin(value(MasterParam.MAKEUP).toDouble())
        val mix = get(MasterParam.MIX).toDouble()
        val drive = get(MasterParam.DRIVE).toDouble()
        val tone = get(MasterParam.TONE)
        val width = get(MasterParam.WIDTH).toDouble() * 2.0
        val monoHz = value(MasterParam.BASS_MONO).toDouble()
        val lpA = if (monoHz > 0) 1.0 - exp(-2 * PI * monoHz / fs) else 0.0
        val push = lin(value(MasterParam.PUSH).toDouble())
        val ceil = lin(value(MasterParam.CEILING).toDouble())
        val outG = if (bp) 1.0 else lin(value(MasterParam.OUTPUT).toDouble())
        val limRel = 1.0 - exp(-1.0 / (0.06 * fs))
        if (satOn) {
            val f = 700.0 * 12.0.pow((tone + 1f) / 2.0) // tone tilt corner, 700 Hz .. 8 kHz
            // The tone is a gentle tilt around the saturation: a high shelf cut or boost after it.
            satToneL.highShelf(min(f, fs * 0.45), (tone * 4.0), 0.707, fs); satToneR.highShelf(min(f, fs * 0.45), (tone * 4.0), 0.707, fs)
        }

        var grMax = 0.0
        var lgMax = 0.0
        var pkL = 0f; var pkR = 0f
        var inPk = 0f
        var sumLR = 0.0; var sumLL = 0.0; var sumRR = 0.0
        var i = 0
        for (f in 0 until frames) {
            var l = buf[i].toDouble()
            var r = buf[i + 1].toDouble()
            val ia = max(abs(buf[i]), abs(buf[i + 1]))
            if (ia > inPk) inPk = ia
            if (eqOn) {
                if (cutOn) { l = hpL.run(l); r = hpR.run(r) }
                l = hiL.run(miL.run(loL.run(l)))
                r = hiR.run(miR.run(loR.run(r)))
            }
            if (compOn) {
                val peak = max(abs(l), abs(r))
                val lvl = db(peak)
                // Stereo-linked peak detector with separate attack and release
                val c = if (lvl > env) atk else rel
                env = lvl + c * (env - lvl)
                val over = env - thresh
                var gr = 0.0
                val knee = 6.0
                if (over > knee / 2) gr = over * (1 - 1 / ratio)
                else if (over > -knee / 2) { val x = over + knee / 2; gr = (1 - 1 / ratio) * x * x / (2 * knee) }
                if (gr > grMax) grMax = gr
                val g = lin(-gr) * makeup
                l = l * (1 - mix) + l * g * mix
                r = r * (1 - mix) + r * g * mix
            }
            if (satOn && drive > 0.001) {
                val k = 1.0 + drive * 5.0
                val ns = tanh(l * k) / tanh(k)
                val nr = tanh(r * k) / tanh(k)
                l = l * (1 - drive * 0.8) + ns * drive * 0.8
                r = r * (1 - drive * 0.8) + nr * drive * 0.8
                if (abs(tone) > 0.02f) { l = satToneL.run(l); r = satToneR.run(r) }
            }
            if (stOn) {
                var mid = (l + r) * 0.5
                var side = (l - r) * 0.5
                if (lpA > 0) {
                    sideLp += lpA * (side - sideLp)
                    side -= sideLp // below the corner the side signal is removed: mono bass
                }
                side *= width
                l = mid + side
                r = mid - side
            }
            if (limOn) {
                l *= push; r *= push
                val a = max(abs(l), abs(r))
                val need = if (a > ceil) ceil / a else 1.0
                limGain = if (need < limGain) need else limGain + (1.0 - limGain) * limRel
                l *= limGain; r *= limGain
                val lg = -db(limGain)
                if (lg > lgMax) lgMax = lg
            }
            l *= outG; r *= outG
            buf[i] = l.toFloat(); buf[i + 1] = r.toFloat()
            val al = abs(buf[i]); val ar = abs(buf[i + 1])
            if (al > pkL) pkL = al
            if (ar > pkR) pkR = ar
            sumLR += l * r; sumLL += l * l; sumRR += r * r
            // Loudness: K-weighted power of both channels
            val kl = kHigh.run(kShelf.run(l)); val kr = kHighR.run(kShelfR.run(r))
            blockAcc += kl * kl + kr * kr
            if (++blockCount >= blockLen) { endBlock(); }
            i += 2
        }
        val fall = exp(-frames / (0.25 * fs))
        val inDb = (20 * log10(max(inPk.toDouble(), 1e-5))).toFloat()
        inputDb = max(inDb, inputDb - 40f * frames / fs.toFloat())
        compReduction = max(grMax.toFloat(), compReduction * fall.toFloat())
        limitReduction = max(lgMax.toFloat(), limitReduction * fall.toFloat())
        peakL = max(pkL, peakL * fall.toFloat())
        peakR = max(pkR, peakR * fall.toFloat())
        val den = sqrt(sumLL * sumRR)
        if (den > 1e-9) correlation += ((sumLR / den).toFloat() - correlation) * 0.3f
    }

    private fun endBlock() {
        val power = blockAcc / blockCount
        blockAcc = 0.0
        blockCount = 0
        last4[last4Idx] = power
        last4Idx = (last4Idx + 1) % 4
        blocksSeen++
        if (blocksSeen >= 4) {
            val p = last4.average()
            val lufs = -0.691 + 10 * log10(max(p, 1e-12))
            momentaryLufs = lufs.toFloat()
            if (lufs > -70) {
                val bin = ((lufs + 70) * 10).toInt().coerceIn(0, HIST_BINS - 1)
                histCount[bin]++; histPower[bin] += p
                integratedLufs = integrated().toFloat()
            }
        } else momentaryLufs = -70f
    }

    /** Integrated loudness with the absolute (-70) and relative (-10 LU) gates of BS.1770. */
    private fun integrated(): Double {
        var n = 0L; var sum = 0.0
        for (b in 0 until HIST_BINS) { n += histCount[b]; sum += histPower[b] }
        if (n == 0L) return -70.0
        val rel = -0.691 + 10 * log10(max(sum / n, 1e-12)) - 10
        var n2 = 0L; var s2 = 0.0
        for (b in 0 until HIST_BINS) if (histCount[b] > 0 && b / 10.0 - 70 + 0.05 >= rel) { n2 += histCount[b]; s2 += histPower[b] }
        return if (n2 == 0L) -70.0 else -0.691 + 10 * log10(max(s2 / n2, 1e-12))
    }

    private companion object {
        const val HIST_BINS = 800
    }
}

/** Starting points: each sets every knob and switch. */
object MasterPresets {
    class Preset(val name: String, val blurb: String, val values: Map<MasterParam, Float>, val off: Set<MasterSection> = emptySet())

    private fun v(p: MasterParam, real: Float): Float = when (p) { // real value -> normalized, for readable presets
        MasterParam.LOW, MasterParam.MID, MasterParam.HIGH -> real / 24f + 0.5f
        MasterParam.THRESHOLD -> (real + 36f) / 36f
        MasterParam.RATIO -> (real - 1f) / 9f
        MasterParam.MAKEUP, MasterParam.PUSH -> real / 12f
        MasterParam.WIDTH -> real / 200f
        MasterParam.CEILING -> (real + 6f) / 6f
        MasterParam.OUTPUT -> (real + 12f) / 18f
        else -> real
    }

    val ALL: List<Preset> = listOf(
        Preset("GLUE", "Gentle bus compression, transparent limiter", mapOf(
            MasterParam.THRESHOLD to v(MasterParam.THRESHOLD, -14f), MasterParam.RATIO to v(MasterParam.RATIO, 2f), MasterParam.MAKEUP to v(MasterParam.MAKEUP, 1.2f))),
        Preset("CLUB", "Punchy lows, bright top, wide, loud", mapOf(
            MasterParam.LOW to v(MasterParam.LOW, 2.5f), MasterParam.HIGH to v(MasterParam.HIGH, 2f), MasterParam.THRESHOLD to v(MasterParam.THRESHOLD, -18f),
            MasterParam.RATIO to v(MasterParam.RATIO, 3f), MasterParam.MAKEUP to v(MasterParam.MAKEUP, 3f), MasterParam.DRIVE to 0.2f,
            MasterParam.WIDTH to v(MasterParam.WIDTH, 120f), MasterParam.BASS_MONO to 0.35f, MasterParam.PUSH to v(MasterParam.PUSH, 3f))),
        Preset("WARM", "Rounder highs, tape-like saturation", mapOf(
            MasterParam.LOW to v(MasterParam.LOW, 1.5f), MasterParam.HIGH to v(MasterParam.HIGH, -2f), MasterParam.DRIVE to 0.35f, MasterParam.TONE to 0.4f,
            MasterParam.THRESHOLD to v(MasterParam.THRESHOLD, -16f), MasterParam.RATIO to v(MasterParam.RATIO, 2.5f), MasterParam.MAKEUP to v(MasterParam.MAKEUP, 2f))),
        Preset("LOUD", "Maximum level for streaming and the dancefloor", mapOf(
            MasterParam.LOW_CUT to 0.15f, MasterParam.THRESHOLD to v(MasterParam.THRESHOLD, -22f), MasterParam.RATIO to v(MasterParam.RATIO, 4f),
            MasterParam.ATTACK to 0.25f, MasterParam.MAKEUP to v(MasterParam.MAKEUP, 5f), MasterParam.DRIVE to 0.25f, MasterParam.PUSH to v(MasterParam.PUSH, 6f),
            MasterParam.CEILING to v(MasterParam.CEILING, -0.3f))),
        Preset("FLAT", "Everything neutral: the mix as it is", emptyMap(), setOf(MasterSection.COMP, MasterSection.SAT)),
    )

    fun apply(chain: MasterChain, preset: Preset) {
        chain.resetParams()
        preset.values.forEach { (p, x) -> chain.set(p, x) }
        preset.off.forEach { chain.setOn(it, false) }
    }
}
