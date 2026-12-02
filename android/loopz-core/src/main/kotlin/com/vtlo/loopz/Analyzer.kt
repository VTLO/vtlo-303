package com.vtlo.loopz

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Finds a track's tempo and where its beats fall. The signal is cut into 512-frame hops; the onset strength of each hop
 * is how much louder its bass and its treble got than the hop before. The tempo is the spacing at which that curve repeats
 * best (autocorrelation, then a fine comb search), pulled towards a dance range (78-180 BPM), and the first beat is the phase
 * of the best comb. Electronic music holds one tempo, so the grid is a fixed spacing.
 */
object Analyzer {
    private const val HOP = 512

    class Result(val bpm: Float, val firstBeat: Double, val confidence: Float)

    /** The onset strength per hop; [low] (if given) receives the bass-only strength, which is where the kicks are. */
    fun onsets(t: Track, fromFrame: Int = 0, toFrame: Int = t.frames, low: FloatArray? = null): FloatArray {
        val n = (toFrame - fromFrame) / HOP
        val env = FloatArray(n)
        val aLo = 1.0 - exp(-2.0 * Math.PI * 160.0 / t.rate)
        val aHi = 1.0 - exp(-2.0 * Math.PI * 2500.0 / t.rate)
        var lp = 0.0; var lp2 = 0.0
        var prevLo = 0.0; var prevHi = 0.0; var prevAll = 0.0
        for (h in 0 until n) {
            var eLo = 0.0; var eHi = 0.0; var eAll = 0.0
            val s = fromFrame + h * HOP
            for (i in s until s + HOP) {
                val x = (t.pcm[2 * i] + t.pcm[2 * i + 1]) / 65536.0
                lp += aLo * (x - lp); lp2 += aHi * (x - lp2)
                val hf = x - lp2
                eLo += lp * lp; eHi += hf * hf; eAll += x * x
            }
            val lo = ln(1.0 + 1000.0 * eLo / HOP); val hi = ln(1.0 + 1000.0 * eHi / HOP); val all = ln(1.0 + 1000.0 * eAll / HOP)
            low?.set(h, max(0.0, lo - prevLo).toFloat())
            env[h] = (max(0.0, lo - prevLo) * 1.4 + max(0.0, hi - prevHi) + max(0.0, all - prevAll) * 0.6).toFloat()
            prevLo = lo; prevHi = hi; prevAll = all
        }
        // Remove the slow trend so the pulses stand out.
        val out = FloatArray(n)
        var mean = 0f
        for (h in 0 until n) { mean += (env[h] - mean) * 0.02f; out[h] = max(0f, env[h] - mean * 1.1f) }
        return out
    }

    fun analyze(t: Track): Result {
        // The middle of the track (up to 100 s) is the most representative.
        val maxFrames = 100 * t.rate
        val from = if (t.frames > maxFrames) ((t.frames - maxFrames) / 2) / HOP * HOP else 0
        val to = min(t.frames, from + maxFrames)
        val lowRaw = FloatArray((to - from) / HOP)
        val o = onsets(t, from, to, lowRaw)
        if (o.size < 200) return Result(0f, 0.0, 0f)
        val hopSec = HOP.toDouble() / t.rate

        // Coarse tempo: autocorrelation over the lags of 60..200 BPM, weighted by a prior around 126 BPM.
        val minLag = (60.0 / 200.0 / hopSec).toInt()
        val maxLag = (60.0 / 60.0 / hopSec).toInt() + 1
        var bestBpm = 0.0; var bestScore = -1.0
        val acf = DoubleArray(maxLag + 2)
        for (lag in minLag..maxLag) {
            var s = 0.0
            for (i in 0 until o.size - lag) s += o[i] * o[i + lag].toDouble()
            acf[lag] = s / (o.size - lag)
        }
        for (lag in minLag + 1 until maxLag) {
            if (acf[lag] < acf[lag - 1] || acf[lag] < acf[lag + 1]) continue
            val bpm = 60.0 / (lag * hopSec)
            // A beat period also repeats at two, three and four beats: add those echoes, they tell it from its half.
            var score = acf[lag]
            for (m in 2..4) { val l2 = lag * m; if (l2 <= maxLag) score += acf[l2] * 0.5 / m }
            score *= exp(-0.5 * (ln(bpm / 126.0) / 0.45).pow(2))
            if (score > bestScore) { bestScore = score; bestBpm = bpm }
        }
        if (bestBpm <= 0) return Result(0f, 0.0, 0f)

        // Fine tempo: a comb of beats over the whole curve, searched in 0.02 BPM steps around the coarse value.
        var fineBpm = bestBpm; var fineScore = -1.0; var finePhase = 0.0
        var cand = bestBpm - 1.5
        while (cand <= bestBpm + 1.5) {
            val period = 60.0 / cand / hopSec
            // Best phase of this comb (in hops).
            val phases = 24
            for (p in 0 until phases) {
                val ph = period * p / phases
                var s = 0.0; var k = 0
                var x = ph
                while (x < o.size - 1) { val i = x.toInt(); val fr = x - i; s += o[i] * (1 - fr) + o[i + 1] * fr; x += period; k++ }
                s /= max(k, 1)
                if (s > fineScore) { fineScore = s; fineBpm = cand; finePhase = ph }
            }
            cand += 0.02
        }
        // Prefer the whole-number tempo when it is as good (many tracks are produced at one).
        val rounded = Math.round(fineBpm).toDouble()
        if (abs(rounded - fineBpm) < 0.12) fineBpm = rounded

        // First beat: the phase at which the comb of beats catches the most bass onsets (the kicks), in fine steps.
        val periodHops = 60.0 / fineBpm / hopSec
        val src = if (lowRaw.sum() > 1e-3f) lowRaw else o
        var bestPh = 0.0; var bestS = -1.0
        val steps = 192
        for (p in 0 until steps) {
            val ph = periodHops * p / steps
            var sum = 0.0; var x = ph
            while (x < src.size - 1) { val i = x.toInt(); val fr = x - i; sum += src[i] * (1 - fr) + src[i + 1] * fr; x += periodHops }
            if (sum > bestS) { bestS = sum; bestPh = ph }
        }
        val periodSec = 60.0 / fineBpm
        var first = (from.toDouble() / t.rate + bestPh * hopSec + hopSec * 0.5) % periodSec
        if (first < 0) first += periodSec
        val conf = (fineScore / (o.average() + 1e-9)).toFloat()
        return Result(fineBpm.toFloat(), first, conf)
    }

    /** Fills in a track's waveform, tempo and beat grid. */
    fun prepare(t: Track) {
        t.bins = WaveBins.of(t)
        if (t.bpm <= 0f) {
            val r = analyze(t)
            t.bpm = r.bpm
            t.firstBeat = r.firstBeat
        }
    }
}
