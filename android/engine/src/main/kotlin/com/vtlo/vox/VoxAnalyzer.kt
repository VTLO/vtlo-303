package com.vtlo.vox

import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.PatternBank
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One note of the melody: [steps] sixteenth-note steps from [step] (counted over the whole loop), a MIDI [midi] pitch. */
class VoxNote(val step: Int, val steps: Int, val midi: Int, val accent: Boolean)

/**
 * A voice turned into a melody for the synth: [notes] on the sixteenth-note grid of a loop of [bars] bars,
 * already moved by [shift] semitones (whole octaves) into the synth's range, plus the pitch curve it came from
 * ([f0] in MIDI notes, NaN where the voice was silent, one value per [hop] seconds) for display.
 */
class VoxMelody(val bars: Int, val notes: List<VoxNote>, val f0: FloatArray, val hop: Double, val shift: Int) {
    val steps: Int get() = bars * STEPS_PER_BAR

    /** Writes the melody into the synth's patterns A1.. (one per bar, chained) and starts it from the top. */
    fun writeTo(engine: AcidEngine) {
        for (p in 0 until PatternBank.PATTERNS) engine.bank.clear(p)
        for (n in notes) {
            for (k in 0 until n.steps) {
                val g = n.step + k
                if (g >= steps) break
                // A long note is tied: every step but the last slides into the next, so it sounds once.
                engine.bank.setStep(g / STEPS_PER_BAR, g % STEPS_PER_BAR, PatternBank.pack(n.midi, true, n.accent && k == 0, k < n.steps - 1))
            }
        }
        for (p in 0 until bars) engine.bank.setLength(p, STEPS_PER_BAR)
        engine.chain = bars
        engine.selectedPattern = 0
    }

    companion object {
        const val STEPS_PER_BAR = 16
    }
}

/**
 * Turns a recorded voice into a [VoxMelody]: pitch tracking ([PitchTracker]), segmentation into notes (a note
 * ends when the voice stops or its pitch moves by more than a semitone and stays there), quantisation to the
 * sixteenth-note grid of the studio tempo, and a shift by whole octaves into the synth's range.
 */
object VoxAnalyzer {
    const val HOP_SECONDS = 0.01
    private const val DEVIATION = 0.8 // semitones away from the running pitch of a note
    private const val MIN_NOTE_FRAMES = 5
    private const val TARGET_MIDI = 57 // the melody's median lands around A3

    /**
     * @param samples the recording, mono at [sampleRate]; the loop starts at [offset] and lasts [bars] bars at [bpm].
     * @param latencySeconds how late the voice reached the recording (input and output latency): notes move earlier by it.
     */
    fun analyze(samples: FloatArray, sampleRate: Int, bpm: Float, bars: Int, latencySeconds: Double = 0.09, offset: Int = 0): VoxMelody {
        val spb = 60.0 / bpm
        val total = (bars * 4 * spb * sampleRate).roundToInt()
        val x = FloatArray(total)
        for (i in 0 until total) { val j = offset + i; if (j in samples.indices) x[i] = samples[j] }

        val tracker = PitchTracker(sampleRate)
        val hop = (sampleRate * HOP_SECONDS).roundToInt().coerceAtLeast(1)
        val hopSeconds = hop.toDouble() / sampleRate
        val frames = total / hop
        val midi = DoubleArray(frames) { Double.NaN }
        val rms = DoubleArray(frames)
        val half = tracker.frameSize / 2
        var maxRms = 1e-9
        val results = arrayOfNulls<PitchTracker.Result>(frames)
        for (i in 0 until frames) {
            val r = tracker.detect(x, i * hop - half)
            results[i] = r
            rms[i] = r.rms
            maxRms = max(maxRms, r.rms)
        }
        for (i in 0 until frames) {
            val r = results[i]!!
            // Voiced: a clear pitch, and loud enough not to be breath or room noise.
            if (r.voiced && r.clarity > 0.7 && r.rms > 0.06 * maxRms) midi[i] = r.midi
        }
        // A short median filter takes out single-frame octave slips.
        val smooth = midi.copyOf()
        for (i in 2 until frames - 2) {
            if (midi[i].isNaN()) continue
            val w = (i - 2..i + 2).map { midi[it] }.filter { !it.isNaN() }.sorted()
            if (w.size >= 3) smooth[i] = w[w.size / 2]
        }

        val raw = segment(smooth, rms, hopSeconds)
        val total16 = bars * VoxMelody.STEPS_PER_BAR
        val stepSeconds = spb / 4.0
        // Quantise: each note starts on the nearest step and lasts at least one.
        class Q(var s0: Int, var s1: Int, val midi: Int, val energy: Double)
        val q = ArrayList<Q>()
        for (n in raw) {
            var s0 = ((n.start - latencySeconds) / stepSeconds).roundToInt().coerceAtLeast(0)
            var s1 = ((n.end - latencySeconds) / stepSeconds).roundToInt()
            if (s0 >= total16) continue
            s1 = min(max(s1, s0 + 1), total16)
            val prev = q.lastOrNull()
            if (prev != null && s0 < prev.s1) {
                // Two notes landed on the same steps: the earlier one gives way, but keeps one step.
                s0 = max(s0, prev.s0 + 1)
                prev.s1 = min(prev.s1, s0)
                if (s0 >= total16) continue
                s1 = min(max(s1, s0 + 1), total16)
            }
            q.add(Q(s0, s1, n.midi, n.energy))
        }
        if (q.isEmpty()) return VoxMelody(bars, emptyList(), FloatArray(frames) { midi[it].toFloat() }, hopSeconds, 0)

        // Whole octaves, so the melody keeps its shape but fits the synth (A3 around the middle, within C1 to C5).
        val sorted = q.map { it.midi }.sorted()
        val median = sorted[sorted.size / 2]
        var shift = 12 * ((TARGET_MIDI - median) / 12.0).roundToInt()
        while (sorted.last() + shift > 72) shift -= 12
        while (sorted.first() + shift < 24) shift += 12
        val loud = q.map { it.energy }.sorted().let { it[(it.size * 0.7).toInt().coerceAtMost(it.size - 1)] }
        val notes = q.map { VoxNote(it.s0, it.s1 - it.s0, it.midi + shift, it.energy >= loud && q.size > 2) }
        return VoxMelody(bars, notes, FloatArray(frames) { midi[it].toFloat() }, hopSeconds, shift)
    }

    private class Raw(val start: Double, val end: Double, val midi: Int, val energy: Double)

    private fun segment(m: DoubleArray, rms: DoubleArray, hop: Double): List<Raw> {
        val out = ArrayList<Raw>()
        var cur = ArrayList<Int>() // frame indices of the running note
        var gap = 0
        var pending = ArrayList<Int>() // frames that moved away from the running pitch

        fun median(idx: List<Int>): Double {
            val s = idx.map { m[it] }.sorted()
            return s[s.size / 2]
        }

        fun finish(frames: List<Int>) {
            if (frames.size < MIN_NOTE_FRAMES) return
            // The pitch is judged away from the edges, where the voice glides in and out.
            val core = if (frames.size > 8) frames.subList(2, frames.size - 2) else frames
            val pitch = median(core).roundToInt()
            val onset = frames.take(6).map { rms[it] }.average()
            out.add(Raw(frames.first() * hop, (frames.last() + 1) * hop, pitch, onset))
        }

        for (i in m.indices) {
            if (m[i].isNaN()) {
                gap++
                if (gap >= 4 && cur.isNotEmpty()) {
                    finish(cur); cur = ArrayList(); pending = ArrayList()
                }
                continue
            }
            gap = 0
            if (cur.isEmpty()) { cur.add(i); continue }
            val ref = median(cur)
            if (abs(m[i] - ref) <= DEVIATION) {
                cur.addAll(pending); pending = ArrayList(); cur.add(i)
            } else {
                // Away from the running pitch: a new note only if the voice stays there for a few frames.
                if (pending.isNotEmpty() && abs(m[i] - m[pending.first()]) > DEVIATION) pending = ArrayList()
                pending.add(i)
                if (pending.size >= 4) {
                    finish(cur)
                    cur = ArrayList(pending); pending = ArrayList()
                }
            }
        }
        if (cur.isNotEmpty()) finish(cur)
        return out
    }
}
