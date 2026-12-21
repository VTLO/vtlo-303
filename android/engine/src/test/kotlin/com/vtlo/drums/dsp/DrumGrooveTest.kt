package com.vtlo.drums.dsp

import com.vtlo.core.seq.StepPatternBank
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DrumGrooveTest {
    private fun groove(seed: Int): StepPatternBank {
        val bank = StepPatternBank()
        DrumPresets.randomize(bank, 0, Random(seed))
        return bank
    }

    @Test
    fun ghostNeverTouchesKickOrSnare() {
        for (seed in 1..30) {
            val bank = groove(seed)
            val kick = bank.row(0, 0); val snare = bank.row(0, 1)
            DrumGroove.ghost(bank, 0, Random(seed))
            assertEquals(kick, bank.row(0, 0))
            assertEquals(snare, bank.row(0, 1))
        }
    }

    @Test
    fun ghostOnlyAddsHitsAndKeepsTheirCount() {
        val bank = groove(3)
        val before = (2..7).sumOf { Integer.bitCount(bank.row(0, it) and 0xFFFF) }
        val added = DrumGroove.ghost(bank, 0, Random(3))
        val after = (2..7).sumOf { Integer.bitCount(bank.row(0, it) and 0xFFFF) }
        assertEquals(before + added, after)
    }

    @Test
    fun fillRollsTheLastQuarterAndKeepsTheKick() {
        val bank = groove(4)
        val kickFirst = bank.row(0, 0) and 0x0FFF
        DrumGroove.fill(bank, 0, Random(4))
        assertTrue(bank.row(0, 1) and (1 shl 15) != 0)
        assertTrue(bank.row(0, 3) and (1 shl 15) != 0)
        assertEquals(kickFirst, bank.row(0, 0) and 0x0FFF)
    }

    @Test
    fun thinDropsHitsAndTheirAccents() {
        val bank = groove(5)
        val before = intArrayOf(5, 6, 4, 2, 3).sumOf { Integer.bitCount(bank.row(0, it) and 0xFFFF) }
        val dropped = DrumGroove.thin(bank, 0, Random(5))
        val after = intArrayOf(5, 6, 4, 2, 3).sumOf { Integer.bitCount(bank.row(0, it) and 0xFFFF) }
        assertEquals(before - dropped, after)
        for (t in intArrayOf(5, 6, 4, 2, 3)) assertEquals(0, (bank.row(0, t) ushr 16) and (bank.row(0, t) and 0xFFFF).inv())
    }
}
