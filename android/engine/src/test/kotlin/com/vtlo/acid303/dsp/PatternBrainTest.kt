package com.vtlo.acid303.dsp

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatternBrainTest {
    private fun bankWith(preset: Preset, pattern: Int = 0) = PatternBank().also { Presets.load(it, pattern, preset) }

    @Test
    fun morphReachesTheTargetWithRepeatedPresses() {
        val bank = bankWith(Presets.all[0])
        val target = PatternBrain.snapshot(bankWith(Presets.all[3]), 0)
        val rnd = Random(1)
        var left = 99
        var presses = 0
        while (left > 0 && presses++ < 16) {
            val now = PatternBrain.morph(bank, 0, target, random = rnd)
            assertTrue(now < left)
            left = now
        }
        assertEquals(0, left)
        assertEquals(target.toList(), PatternBrain.snapshot(bank, 0).toList())
    }

    @Test
    fun morphMovesPartWayAndNeverOverTheTarget() {
        val bank = bankWith(Presets.all[0])
        val target = PatternBrain.snapshot(bankWith(Presets.all[3]), 0)
        val before = (0 until 16).count { bank.step(0, it) != target[it + 1] }
        val left = PatternBrain.morph(bank, 0, target, random = Random(2))
        assertTrue(left in 1 until before)
        for (i in 0 until 16) assertTrue(bank.step(0, i) == target[i + 1] || bank.step(0, i) == bankWith(Presets.all[0]).step(0, i))
    }

    @Test
    fun mutateChangesSomethingAndStaysInRange() {
        for (seed in 1..40) {
            val bank = bankWith(Presets.all[seed % Presets.all.size])
            val before = PatternBrain.snapshot(bank, 0)
            val changed = PatternBrain.mutate(bank, 0, 0.3f, Random(seed))
            assertTrue(changed >= 1)
            assertFalse(before.toList() == PatternBrain.snapshot(bank, 0).toList())
            for (i in 0 until 16) {
                val v = bank.step(0, i)
                assertTrue(PatternBank.note(v) in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE)
                if (!PatternBank.gate(v)) assertFalse(PatternBank.accent(v) || PatternBank.slide(v))
            }
        }
    }

    @Test
    fun mutateKeepsToTheLinesOwnNotes() {
        val bank = bankWith(Presets.all[0])
        val scale = PatternBrain.scaleOf(bank, 0, 16)
        PatternBrain.mutate(bank, 0, 0.6f, Random(7))
        for (i in 0 until 16) {
            val v = bank.step(0, i)
            if (PatternBank.gate(v)) assertTrue((PatternBank.note(v) % 12) in scale || scale.size < 2)
        }
    }

    @Test
    fun continueKeepsTheFirstHalfAndWritesAValidSecondHalf() {
        for (seed in 1..40) {
            val bank = bankWith(Presets.all[seed % Presets.all.size])
            val first = (0 until 8).map { bank.step(0, it) }
            assertTrue(PatternBrain.continueLine(bank, 0, Random(seed)))
            assertEquals(first, (0 until 8).map { bank.step(0, it) })
            assertEquals(16, bank.length(0))
            val scale = PatternBrain.scaleOf(bank, 0, 8)
            var gated = 0
            for (i in 8 until 16) {
                val v = bank.step(0, i)
                assertTrue(PatternBank.note(v) in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE)
                if (PatternBank.gate(v)) gated++
                if (!PatternBank.gate(v)) assertFalse(PatternBank.accent(v) || PatternBank.slide(v))
            }
            assertTrue("a second half with no notes at all", gated > 0 || seed % 7 == 0)
            assertTrue(scale.isNotEmpty())
        }
    }

    @Test
    fun continueNeedsAGatedStepToContinueFrom() {
        assertFalse(PatternBrain.continueLine(PatternBank(), 0, Random(1)))
    }

    @Test
    fun continueIsDeterministicForASeed() {
        val a = bankWith(Presets.all[1]); val b = bankWith(Presets.all[1])
        PatternBrain.continueLine(a, 0, Random(5)); PatternBrain.continueLine(b, 0, Random(5))
        assertEquals(PatternBrain.snapshot(a, 0).toList(), PatternBrain.snapshot(b, 0).toList())
    }
}
