package com.vtlo.acid303.dsp

import kotlin.random.Random

class Preset(val name: String, val bpm: Int, val steps: IntArray)

/**
 * Built-in patterns, ported from the web version. The web sequencer treated
 * "slide" as "glide into this step"; here slide uses hardware semantics
 * (glide out of this step), so each flag is moved one step earlier.
 */
object Presets {
    const val REST = -1

    // Each entry: note, or REST. Flags: a = accent, s = slide-into (web semantics).
    fun pat(vararg cells: Any): IntArray {
        require(cells.size == 16)
        val notes = IntArray(16)
        val acc = BooleanArray(16)
        val slideInto = BooleanArray(16)
        cells.forEachIndexed { i, c ->
            when (c) {
                is Int -> notes[i] = c
                is String -> {
                    notes[i] = c.takeWhile { it.isDigit() || it == '-' }.toInt()
                    acc[i] = 'a' in c
                    slideInto[i] = 's' in c
                }
            }
        }
        return IntArray(16) { i ->
            val gate = notes[i] != REST
            val slide = slideInto[(i + 1) % 16]
            PatternBank.pack(if (gate) notes[i] else PatternBank.DEFAULT_NOTE, gate, acc[i], slide && gate)
        }
    }

    val all = listOf(
        Preset("Acid Classic", 138, pat(
            "36a", 36, REST, "48s", 39, "36a", REST, 36,
            "48as", 36, REST, 41, "36a", REST, 36, "43s")),
        Preset("Minimal Techno", 126, pat(
            "36a", REST, REST, 36, REST, 36, REST, REST,
            "36a", REST, 36, REST, REST, REST, 36, REST)),
        Preset("Accent Arp", 140, pat(
            "36a", 39, 41, "43a", 46, "48a", "46s", 43,
            "41a", 39, 36, "39a", "41s", 43, "46a", 48)),
        Preset("Deep House", 122, pat(
            "36a", REST, 36, "38s", REST, 36, REST, 43,
            "36a", REST, 36, REST, "41s", 38, REST, 36)),
        Preset("Acid House", 132, pat(
            "36a", 36, "48as", 36, REST, "39a", "36s", 36,
            "41a", 36, REST, "48a", "36s", 36, "43a", REST)),
        Preset("Slow Melodic", 108, pat(
            48, "46s", 43, "41s", 39, REST, 36, "38s",
            41, "43s", 46, "48a", REST, "46s", 43, REST)),
        Preset("Aggressive", 145, pat(
            "36a", "48a", "36a", "48a", REST, "36a", "51as", 48,
            "36a", 36, "48a", "36a", "51as", "48a", REST, "36a")),
        Preset("Experimental", 135, pat(
            38, REST, "48as", 41, "46a", REST, "36s", REST,
            "53a", "43s", REST, 39, REST, "48a", "36s", 44)),
    )

    /** Patterns for the wobble synth: low root notes, long held notes (slides tie steps together), octave jumps. */
    val wobble = listOf(
        Preset("Half-Time Wobble", 140, pat(
            "29a", "29s", "29s", "29s", "29s", "29s", "29s", "29s",
            "32a", "32s", "32s", "32s", "34a", "34s", REST, REST)),
        Preset("Growl Steps", 140, pat(
            "29a", "29s", REST, "29a", "41s", REST, "29a", "29s",
            "29s", REST, "32a", "32s", REST, "27a", REST, 29)),
        Preset("DnB Reese", 174, pat(
            "33a", REST, REST, 33, REST, REST, "36a", REST,
            "33a", REST, REST, 33, "31a", REST, 36, REST)),
        Preset("One Long Note", 140, pat(
            "29a", "29s", "29s", "29s", "29s", "29s", "29s", "29s",
            "29s", "29s", "29s", "29s", "29s", "29s", "29s", "29s")),
        Preset("Octave Jumps", 140, pat(
            "29a", "41a", 29, 41, "29a", "41a", 29, 41,
            "32a", "44a", 32, 44, "31a", "43a", 31, 43)),
        Preset("Slow Drift", 100, pat(
            "33a", "33s", "33s", "33s", "33s", "33s", "33s", "33s",
            "36s", "36s", "36s", "36s", "31a", "31s", "31s", "31s")),
    )

    fun load(bank: PatternBank, pattern: Int, preset: Preset) {
        preset.steps.forEachIndexed { i, v -> bank.setStep(pattern, i, v) }
        bank.setLength(pattern, PatternBank.STEPS)
    }

    /** Melodic patterns for the voice synth (a lead): short hooks in A minor, to play with before a voice is recorded. */
    val lead = listOf(
        Preset("Hook", 128, pat(
            "57a", REST, 60, REST, "64a", "64s", REST, 60, "62a", REST, 60, REST, "57a", "57s", "57s", REST)),
        Preset("Pentatonic Run", 135, pat(
            "57a", 60, 62, 64, "67a", 64, 62, 60, "57a", 60, 62, 64, "69a", 67, 64, 62)),
        Preset("Sad Line", 100, pat(
            "64a", "64s", "64s", "64s", "62s", "62s", "60a", "60s", "57a", "57s", "57s", "57s", REST, REST, REST, REST)),
        Preset("Stabs", 140, pat(
            REST, REST, "69a", REST, REST, "69a", REST, REST, REST, REST, "67a", REST, "64a", REST, REST, REST)),
    )

    /** A random lead line in A minor pentatonic, in the middle of the synth's range. */
    fun randomizeLead(bank: PatternBank, pattern: Int, random: Random = Random.Default) {
        val notes = intArrayOf(57, 60, 62, 64, 67, 69, 72)
        var note = 57
        for (i in 0 until PatternBank.STEPS) {
            val gate = random.nextFloat() > 0.3f
            if (random.nextFloat() > 0.45f) note = notes[random.nextInt(notes.size)]
            bank.setStep(pattern, i, PatternBank.pack(note, gate, accent = gate && random.nextFloat() > 0.75f, slide = gate && random.nextFloat() > 0.6f))
        }
        bank.setLength(pattern, PatternBank.STEPS)
    }

    /** A random wobble line: low notes, mostly held, a few octave jumps. */
    fun randomizeWobble(bank: PatternBank, pattern: Int, random: Random = Random.Default) {
        val notes = intArrayOf(29, 29, 29, 31, 32, 34, 36, 41)
        var note = 29
        for (i in 0 until PatternBank.STEPS) {
            val gate = random.nextFloat() > 0.2f
            if (random.nextFloat() > 0.55f) note = notes[random.nextInt(notes.size)]
            bank.setStep(pattern, i, PatternBank.pack(note, gate, accent = gate && random.nextFloat() > 0.75f, slide = gate && random.nextFloat() > 0.5f))
        }
        bank.setLength(pattern, PatternBank.STEPS)
    }

    /** Musically constrained random line in C minor pentatonic-ish scale. */
    fun randomize(bank: PatternBank, pattern: Int, random: Random = Random.Default) {
        val notes = intArrayOf(36, 36, 36, 38, 39, 41, 43, 46, 48, 48, 51)
        for (i in 0 until PatternBank.STEPS) {
            val gate = random.nextFloat() > 0.28f
            bank.setStep(
                pattern, i,
                PatternBank.pack(
                    notes[random.nextInt(notes.size)], gate,
                    accent = gate && random.nextFloat() > 0.7f,
                    slide = gate && random.nextFloat() > 0.78f
                )
            )
        }
    }
}
