package com.vtlo.loopz

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * A track in memory: 16-bit interleaved stereo at the engine's rate (a five minute song is 50 MB, so two decks fit
 * everywhere), its tempo and the position of its first beat, and a picture of the waveform.
 */
class Track(
    val id: String,
    val title: String,
    val artist: String,
    val rate: Int,
    val pcm: ShortArray,
) {
    val frames: Int get() = pcm.size / 2
    val seconds: Double get() = frames.toDouble() / rate

    /** Beats per minute at the speed the track was recorded (0 until it is known). */
    @Volatile var bpm = 0f

    /** Where beat one is, in seconds from the start (the beat grid is bpm and this). */
    @Volatile var firstBeat = 0.0

    /** The waveform in bins of [WaveBins.BIN] frames. */
    @Volatile var bins: WaveBins? = null

    val beatFrames: Double get() = if (bpm > 0f) rate * 60.0 / bpm else 0.0

    fun left(i: Int): Float = pcm[2 * i] / 32768f
    fun right(i: Int): Float = pcm[2 * i + 1] / 32768f

    /** The sample at a fractional frame, 4-point Hermite, written to [out] (left, right). Outside the track it is silence. */
    fun read(pos: Double, out: FloatArray) {
        val i = Math.floor(pos).toInt()
        if (i < 0 || i >= frames - 1) { out[0] = 0f; out[1] = 0f; return }
        val f = (pos - i).toFloat()
        val i0 = max(i - 1, 0); val i2 = min(i + 1, frames - 1); val i3 = min(i + 2, frames - 1)
        for (c in 0..1) {
            val y0 = pcm[2 * i0 + c] / 32768f; val y1 = pcm[2 * i + c] / 32768f
            val y2 = pcm[2 * i2 + c] / 32768f; val y3 = pcm[2 * i3 + c] / 32768f
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            out[c] = ((c3 * f + c2) * f + c1) * f + y1
        }
    }

    companion object {
        /** Builds a track from float channels (the right one may be the same array as the left). */
        fun of(id: String, title: String, artist: String, rate: Int, l: FloatArray, r: FloatArray): Track {
            val n = min(l.size, r.size)
            val pcm = ShortArray(n * 2)
            for (i in 0 until n) {
                pcm[2 * i] = (l[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                pcm[2 * i + 1] = (r[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            }
            return Track(id, title, artist, rate, pcm)
        }

        /** A loop repeated until it is at least [seconds] long (whole repetitions), as a track at the loop's own tempo. */
        fun tiled(id: String, title: String, artist: String, rate: Int, loop: FloatArray, bpm: Float, seconds: Double): Track {
            val reps = max(1, Math.ceil(seconds * rate / loop.size).toInt())
            val d = FloatArray(loop.size * reps) { loop[it % loop.size] }
            return of(id, title, artist, rate, d, d).also { it.bpm = bpm; it.firstBeat = 0.0 }
        }
    }
}

/**
 * The waveform as columns of [BIN] frames: how loud each is (0..255), how bright (the share of treble, 0..255) and how
 * heavy (the share of bass), for the scrolling waveforms and the overview.
 */
class WaveBins(val amp: ByteArray, val hi: ByteArray, val lo: ByteArray) {
    val size: Int get() = amp.size

    fun amp(i: Int): Float = if (i in 0 until amp.size) (amp[i].toInt() and 0xff) / 255f else 0f
    fun hi(i: Int): Float = if (i in 0 until hi.size) (hi[i].toInt() and 0xff) / 255f else 0f
    fun lo(i: Int): Float = if (i in 0 until lo.size) (lo[i].toInt() and 0xff) / 255f else 0f

    companion object {
        const val BIN = 128

        fun of(t: Track): WaveBins {
            val n = t.frames / BIN + 1
            val amp = ByteArray(n); val hi = ByteArray(n); val lo = ByteArray(n)
            // One-pole filters split the signal: below ~200 Hz, above ~3 kHz.
            val aLo = 1.0 - Math.exp(-2.0 * Math.PI * 200.0 / t.rate)
            val aHi = 1.0 - Math.exp(-2.0 * Math.PI * 3000.0 / t.rate)
            var lp = 0.0; var lp2 = 0.0
            for (b in 0 until n) {
                var peak = 0f; var eLo = 0.0; var eHi = 0.0; var eAll = 1e-9
                val from = b * BIN; val to = min(t.frames, from + BIN)
                for (i in from until to) {
                    val x = (t.pcm[2 * i] + t.pcm[2 * i + 1]) / 65536.0
                    lp += aLo * (x - lp); lp2 += aHi * (x - lp2)
                    val h = x - lp2
                    peak = max(peak, abs(x).toFloat())
                    eLo += lp * lp; eHi += h * h; eAll += x * x
                }
                amp[b] = (peak.coerceIn(0f, 1f) * 255f).toInt().toByte()
                hi[b] = (Math.sqrt(eHi / eAll).coerceIn(0.0, 1.0) * 255.0).toInt().toByte()
                lo[b] = (Math.sqrt(eLo / eAll).coerceIn(0.0, 1.0) * 255.0).toInt().toByte()
            }
            return WaveBins(amp, hi, lo)
        }
    }
}
