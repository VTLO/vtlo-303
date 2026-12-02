package com.vtlo.viz

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The most recent samples of a signal, written by the audio thread and read by the UI for live displays
 * (spectrum, oscilloscope). One writer, any reader: a reader may catch a block half written, which a display never notices.
 */
class SignalTap(size: Int = 8192) {
    private val mask: Int
    private val buf: FloatArray

    init {
        var n = 1
        while (n < size) n = n shl 1
        buf = FloatArray(n)
        mask = n - 1
    }

    @Volatile private var pos = 0

    val size: Int get() = buf.size

    /** Appends [count] frames of an interleaved stereo block as mono ((L+R)/2), scaled by [gain]. */
    fun pushStereo(block: FloatArray, count: Int, gain: Float = 1f) {
        var p = pos
        var i = 0
        for (f in 0 until count) {
            buf[p and mask] = (block[i] + block[i + 1]) * 0.5f * gain
            p++
            i += 2
        }
        pos = p
    }

    fun push(v: Float) {
        val p = pos
        buf[p and mask] = v
        pos = p + 1
    }

    /** Copies the latest [out].size samples, oldest first. */
    fun latest(out: FloatArray) {
        val end = pos
        val n = min(out.size, buf.size)
        val start = end - n
        for (i in 0 until n) out[out.size - n + i] = buf[(start + i) and mask]
        for (i in 0 until out.size - n) out[i] = 0f
    }
}

/**
 * A spectrum analyser for display: Hann window, FFT, then [bands] bands spaced logarithmically from [minHz] to
 * [maxHz], in 0..1 (dB scaled over [floorDb]..0), with a fast attack, a slow fall and a peak-hold marker.
 */
class SpectrumAnalyzer(
    private val sampleRate: Int,
    val bands: Int = 64,
    private val fftSize: Int = 2048,
    private val minHz: Double = 30.0,
    private val maxHz: Double = 18000.0,
    private val floorDb: Double = -72.0,
) {
    /** The smoothed level of each band, 0..1. */
    val levels = FloatArray(bands)

    /** The held peak of each band, 0..1, falling slowly. */
    val peaks = FloatArray(bands)

    private val window = DoubleArray(fftSize) { 0.5 - 0.5 * cos(2 * PI * it / (fftSize - 1)) }
    private val re = DoubleArray(fftSize)
    private val im = DoubleArray(fftSize)
    private val cosT = DoubleArray(fftSize / 2) { cos(2 * PI * it / fftSize) }
    private val sinT = DoubleArray(fftSize / 2) { -kotlin.math.sin(2 * PI * it / fftSize) }
    private val frame = FloatArray(fftSize)
    private val edges = IntArray(bands + 1) // FFT bin edges of the bands
    private val hold = IntArray(bands)

    init {
        val binHz = sampleRate.toDouble() / fftSize
        for (b in 0..bands) {
            val hz = minHz * Math.pow(maxHz / minHz, b.toDouble() / bands)
            edges[b] = (hz / binHz).toInt().coerceIn(1, fftSize / 2 - 1)
        }
        for (b in 1..bands) if (edges[b] <= edges[b - 1]) edges[b] = min(edges[b - 1] + 1, fftSize / 2 - 1)
    }

    /** Frequency at the centre of band [b], for labels. */
    fun hzOf(b: Int): Double = minHz * Math.pow(maxHz / minHz, (b + 0.5) / bands)

    /** The position of [hz] along the band axis, 0..1. */
    fun axis(hz: Double): Double = ln(hz / minHz) / ln(maxHz / minHz)

    /** Analyses the latest samples of [tap] and updates [levels] and [peaks]. */
    fun update(tap: SignalTap) {
        tap.latest(frame)
        analyze(frame)
    }

    fun analyze(x: FloatArray) {
        for (i in 0 until fftSize) {
            re[i] = x[i] * window[i]
            im[i] = 0.0
        }
        fft()
        val norm = 4.0 / fftSize // a full-scale sine reads 0 dB
        for (b in 0 until bands) {
            var peak = 0.0
            for (k in edges[b]..max(edges[b], edges[b + 1] - 1)) {
                val m = sqrt(re[k] * re[k] + im[k] * im[k]) * norm
                if (m > peak) peak = m
            }
            val db = if (peak < 1e-6) floorDb else (20 * Math.log10(peak)).coerceIn(floorDb, 0.0)
            var v = ((db - floorDb) / -floorDb).toFloat()
            // Pink-ish tilt: higher bands are quieter in music, so the display leans them up a little.
            v = (v * (0.9f + 0.25f * b / bands)).coerceIn(0f, 1f)
            levels[b] = if (v > levels[b]) levels[b] + (v - levels[b]) * 0.65f else levels[b] * 0.88f + v * 0.12f
            if (levels[b] >= peaks[b]) { peaks[b] = levels[b]; hold[b] = 18 }
            else if (hold[b] > 0) hold[b]--
            else peaks[b] = max(levels[b], peaks[b] - 0.012f)
        }
    }

    private fun fft() {
        val n = fftSize
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) { val tr = re[i]; re[i] = re[j]; re[j] = tr; val ti = im[i]; im[i] = im[j]; im[j] = ti }
        }
        var len = 2
        while (len <= n) {
            val step = n / len
            for (i in 0 until n step len) {
                for (k in 0 until len / 2) {
                    val wr = cosT[k * step]
                    val wi = sinT[k * step]
                    val a = i + k
                    val b = a + len / 2
                    val tr = re[b] * wr - im[b] * wi
                    val ti = re[b] * wi + im[b] * wr
                    re[b] = re[a] - tr; im[b] = im[a] - ti
                    re[a] += tr; im[a] += ti
                }
            }
            len = len shl 1
        }
    }
}
