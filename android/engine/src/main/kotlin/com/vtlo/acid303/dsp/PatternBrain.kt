package com.vtlo.acid303.dsp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.random.Random

/**
 * The pattern brain: three ways to evolve a bass line while it plays, in plain Kotlin with no models to
 * download and nothing online. It works on one pattern of a [PatternBank] and never touches the audio thread
 * beyond the same atomic step writes the editor already does.
 *
 *  - [morph]: moves the pattern step by step toward another pattern.
 *  - [mutate]: changes a few notes, accents, slides and gates, staying in the line's own notes.
 *  - [continueLine]: keeps the first half and answers it with a new second half, learned from the line itself
 *    and from the built-in acid lines (an order-2 chain over note intervals and step flags).
 */
object PatternBrain {
    private const val STEPS = PatternBank.STEPS
    private const val HALF = STEPS / 2

    /** A pattern as the editors copy it: its length, then its steps. */
    fun snapshot(bank: PatternBank, pattern: Int): IntArray =
        IntArray(STEPS + 1) { if (it == 0) bank.length(pattern) else bank.step(pattern, it - 1) }

    /**
     * Moves [pattern] toward [target] by about [fraction] of the steps that still differ (at least one), taking
     * those steps whole from the target. Each press closes a third of what is left, so repeated presses land
     * on the target. Returns how many steps
     * still differ afterwards.
     */
    fun morph(bank: PatternBank, pattern: Int, target: IntArray, fraction: Float = 1f / 3f, random: Random = Random.Default): Int {
        require(target.size == STEPS + 1)
        val differing = (0 until STEPS).filter { bank.step(pattern, it) != target[it + 1] }.toMutableList()
        if (differing.isEmpty()) {
            bank.setLength(pattern, target[0])
            return 0
        }
        val take = ceil(differing.size * fraction.coerceIn(0f, 1f)).toInt().coerceIn(1, differing.size)
        repeat(take) {
            val i = differing.removeAt(random.nextInt(differing.size))
            bank.setStep(pattern, i, target[i + 1])
        }
        if (differing.isEmpty()) bank.setLength(pattern, target[0])
        return differing.size
    }

    /**
     * Changes the line a little. [wild] is 0 to 1: the share of steps that may change. Notes move to other notes
     * the line already uses (sometimes an octave away); flags and gates flip. At least one thing always changes
     * when the pattern has a gated step. Returns how many steps changed.
     */
    fun mutate(bank: PatternBank, pattern: Int, wild: Float = 0.3f, random: Random = Random.Default): Int {
        val len = bank.length(pattern).coerceIn(1, STEPS)
        val scale = scaleOf(bank, pattern, len)
        val rate = (wild.coerceIn(0f, 1f) * 0.6f).coerceAtLeast(0.04f)
        var changed = 0
        fun mutateStep(i: Int) {
            val v = bank.step(pattern, i)
            var note = PatternBank.note(v)
            var gate = PatternBank.gate(v)
            var accent = PatternBank.accent(v)
            var slide = PatternBank.slide(v)
            when (random.nextInt(100)) {
                in 0 until 45 -> note = nearby(note, scale, random)
                in 45 until 65 -> accent = !accent
                in 65 until 80 -> slide = !slide
                else -> gate = !gate
            }
            if (!gate) { accent = false; slide = false }
            val nv = PatternBank.pack(note, gate, accent, slide)
            if (nv != v) { bank.setStep(pattern, i, nv); changed++ }
        }
        for (i in 0 until len) if (random.nextFloat() < rate) mutateStep(i)
        var guard = 0
        while (changed == 0 && guard++ < 24) mutateStep(random.nextInt(len))
        return changed
    }

    /**
     * Keeps steps 1 to 8 and writes a new 9 to 16 that answers them. The answer is sampled from an order-2
     * chain over (interval, gate, accent, slide) trained on the built-in lines and, three times as strongly,
     * on the first half itself, then snapped to the notes the first half uses. Returns false when the first
     * half has nothing to continue from (no gated step).
     */
    fun continueLine(bank: PatternBank, pattern: Int, random: Random = Random.Default): Boolean {
        val first = IntArray(HALF) { bank.step(pattern, it) }
        if (first.none { PatternBank.gate(it) }) return false
        val scale = scaleOf(bank, pattern, HALF)

        val chain = Chain()
        for (preset in CORPUS) chain.train(tokens(preset.steps, 0, STEPS), 1)
        val own = tokens(first, 0, HALF)
        chain.train(own, 3)

        var prev2 = own[HALF - 2]
        var prev1 = own[HALF - 1]
        var note = PatternBank.note(first[HALF - 1])
        for (i in HALF until STEPS) {
            val t = chain.next(prev2, prev1, random)
            val gate = gateOf(t)
            if (gate || intervalOf(t) != 0) note = (note + intervalOf(t)).coerceIn(PatternBank.MIN_NOTE, PatternBank.MAX_NOTE)
            if (gate) note = snap(note, scale, random)
            bank.setStep(pattern, i, PatternBank.pack(note, gate, gate && accentOf(t), gate && slideOf(t)))
            prev2 = prev1
            prev1 = t
        }
        bank.setLength(pattern, STEPS)
        return true
    }

    // ---- scale and notes -------------------------------------------------------------------------------

    /** The pitch classes (0..11) of the gated steps; falls back to the minor pentatonic on the first note. */
    internal fun scaleOf(bank: PatternBank, pattern: Int, upTo: Int): Set<Int> {
        val pcs = (0 until upTo).map { bank.step(pattern, it) }.filter { PatternBank.gate(it) }.map { PatternBank.note(it) % 12 }.toSet()
        if (pcs.size >= 2) return pcs
        val root = (if (pcs.isEmpty()) PatternBank.DEFAULT_NOTE else pcs.first()) % 12
        return listOf(0, 3, 5, 7, 10).map { (root + it) % 12 }.toSet()
    }

    private fun nearby(note: Int, scale: Set<Int>, random: Random): Int {
        if (random.nextInt(100) < 15) {
            val up = if (random.nextBoolean()) 12 else -12
            if (note + up in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE) return snap(note + up, scale, random)
        }
        val choices = (-7..7).map { note + it }.filter { it in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE && it % 12 in scale && it != note }
        return if (choices.isEmpty()) note else choices[random.nextInt(choices.size)]
    }

    /** The closest note in [scale]; it keeps the note itself most of the time when it is already in it. */
    private fun snap(note: Int, scale: Set<Int>, random: Random): Int {
        if (note % 12 in scale && random.nextInt(100) < 92) return note
        var best = note
        var bestDist = Int.MAX_VALUE
        for (d in -6..6) {
            val n = note + d
            if (n !in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE || n % 12 !in scale) continue
            if (abs(d) < bestDist) { best = n; bestDist = abs(d) }
        }
        return best
    }

    // ---- the chain ---------------------------------------------------------------------------------------

    // token: interval + 12 (0..24) in bits 0-4, gate bit 5, accent bit 6, slide bit 7
    private fun token(interval: Int, gate: Boolean, accent: Boolean, slide: Boolean) =
        (interval.coerceIn(-12, 12) + 12) or (if (gate) 32 else 0) or (if (accent) 64 else 0) or (if (slide) 128 else 0)

    private fun intervalOf(t: Int) = (t and 31) - 12
    private fun gateOf(t: Int) = t and 32 != 0
    private fun accentOf(t: Int) = t and 64 != 0
    private fun slideOf(t: Int) = t and 128 != 0

    private fun tokens(steps: IntArray, from: Int, to: Int): IntArray {
        val out = IntArray(to - from)
        var prevNote = PatternBank.note(steps[from])
        for (i in from until to) {
            val v = steps[i]
            val gate = PatternBank.gate(v)
            val note = if (gate) PatternBank.note(v) else prevNote
            out[i - from] = token(note - prevNote, gate, PatternBank.accent(v), PatternBank.slide(v))
            prevNote = note
        }
        return out
    }

    private class Chain {
        private val second = HashMap<Long, MutableList<Int>>()
        private val first = HashMap<Int, MutableList<Int>>()
        private val all = ArrayList<Int>()

        fun train(seq: IntArray, weight: Int) {
            repeat(weight) {
                for (i in seq.indices) {
                    all.add(seq[i])
                    if (i >= 1) first.getOrPut(seq[i - 1]) { ArrayList() }.add(seq[i])
                    if (i >= 2) second.getOrPut(key(seq[i - 2], seq[i - 1])) { ArrayList() }.add(seq[i])
                }
            }
        }

        fun next(a: Int, b: Int, random: Random): Int {
            val c2 = second[key(a, b)]
            if (c2 != null && c2.size >= 2 && random.nextInt(100) < 85) return c2[random.nextInt(c2.size)]
            val c1 = first[b]
            if (c1 != null && c1.isNotEmpty() && random.nextInt(100) < 90) return c1[random.nextInt(c1.size)]
            return all[random.nextInt(all.size)]
        }

        private fun key(a: Int, b: Int) = (a.toLong() shl 8) or b.toLong()
    }

    private val CORPUS: List<Preset> by lazy { Presets.all + Presets.wobble + Presets.lead }
}
