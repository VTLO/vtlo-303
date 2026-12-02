package com.vtlo.vox

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Monophonic pitch detection for a singing or humming voice: the YIN algorithm (de Cheveigné and Kawahara)
 * on a signal decimated to about 16 kHz, which keeps it fast enough to follow the voice live.
 */
class PitchTracker(private val sampleRate: Int) {
    /** Samples of the source per sample of the analysis signal. */
    private val decimation = max(1, Math.round(sampleRate / 16000f))
    private val rate = sampleRate.toDouble() / decimation
    private val minTau = (rate / MAX_HZ).toInt().coerceAtLeast(2)
    private val maxTau = (rate / MIN_HZ).toInt()
    private val window = maxTau * 2
    private val diff = DoubleArray(maxTau + 2)
    private val cmnd = DoubleArray(maxTau + 2)

    /** The size of a frame [detect] looks at, in samples of the source. */
    val frameSize: Int get() = (window + maxTau) * decimation

    class Result(val hz: Double, val clarity: Double, val rms: Double) {
        val voiced: Boolean get() = hz > 0.0
        /** The pitch as a MIDI note with fractions (A4 = 69), or NaN when unvoiced. */
        val midi: Double get() = if (hz > 0.0) 69.0 + 12.0 * ln(hz / 440.0) / ln(2.0) else Double.NaN
    }

    private fun decimated(x: FloatArray, start: Int, n: Int): DoubleArray {
        val out = DoubleArray(n)
        for (i in 0 until n) {
            var s = 0.0
            val base = start + i * decimation
            var c = 0
            for (k in 0 until decimation) {
                val j = base + k
                if (j in x.indices) { s += x[j]; c++ }
            }
            out[i] = if (c > 0) s / c else 0.0
        }
        return out
    }

    /** Pitch of the frame starting at [start] in [x] (zero padded at the end). Silence and noise give an unvoiced result. */
    fun detect(x: FloatArray, start: Int, clarityThreshold: Double = 0.2): Result {
        val n = window + maxTau
        val s = decimated(x, start, n)
        var energy = 0.0
        for (i in 0 until window) energy += s[i] * s[i]
        val rms = sqrt(energy / window)
        if (rms < 1e-4) return Result(0.0, 0.0, rms)

        // Difference function and its cumulative-mean normalisation.
        for (tau in 1..maxTau) {
            var d = 0.0
            for (i in 0 until window) {
                val e = s[i] - s[i + tau]
                d += e * e
            }
            diff[tau] = d
        }
        cmnd[0] = 1.0
        var running = 0.0
        for (tau in 1..maxTau) {
            running += diff[tau]
            cmnd[tau] = if (running > 0.0) diff[tau] * tau / running else 1.0
        }
        // The first dip under the threshold, followed down to its minimum; else the global minimum if it is clear enough.
        var best = -1
        var tau = minTau
        while (tau < maxTau) {
            if (cmnd[tau] < clarityThreshold) {
                while (tau + 1 < maxTau && cmnd[tau + 1] < cmnd[tau]) tau++
                best = tau
                break
            }
            tau++
        }
        if (best < 0) return Result(0.0, 1.0 - min(1.0, cmnd.slice(minTau until maxTau).min()), rms)
        // Parabolic interpolation around the minimum.
        val a = cmnd[best - 1]
        val b = cmnd[best]
        val c = cmnd[min(best + 1, maxTau)]
        val denom = a - 2 * b + c
        val shift = if (abs(denom) > 1e-12) 0.5 * (a - c) / denom else 0.0
        val period = best + shift.coerceIn(-1.0, 1.0)
        return Result(rate / period, 1.0 - b, rms)
    }

    companion object {
        const val MIN_HZ = 70.0
        const val MAX_HZ = 1100.0
    }
}
