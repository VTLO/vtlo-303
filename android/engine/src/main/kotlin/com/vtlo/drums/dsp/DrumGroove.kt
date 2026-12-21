package com.vtlo.drums.dsp

import com.vtlo.core.seq.StepPatternBank
import kotlin.random.Random

/**
 * Groove variations for a drum pattern, with no models and nothing online. The kick and snare keep the
 * backbone; the hats, percussion and accents are shaped around them, the way a drummer fills a bar.
 *
 *  - [ghost]: adds quiet hits (unaccented) between the hits that are already there, and moves accents.
 *  - [fill]: turns the last quarter of the bar into a short fill.
 *  - [thin]: drops some of the busy hits, to open the groove up for a break.
 */
object DrumGroove {
    private const val BD = 0
    private const val SD = 1
    private const val TOM = 2
    private const val CP = 3
    private const val RS = 4
    private const val CH = 5
    private const val OH = 6
    private const val CY = 7
    private const val STEPS = StepPatternBank.STEPS

    private val STEP_MASK = 0xFFFF

    /** Adds ghost hits to the hat, rim and clap tracks and moves some accents. Returns how many hits it added. */
    fun ghost(bank: StepPatternBank, pattern: Int, random: Random = Random.Default): Int {
        var added = 0
        val kick = bank.row(pattern, BD) and STEP_MASK
        val snare = bank.row(pattern, SD) and STEP_MASK
        for (t in intArrayOf(CH, RS, CP)) {
            var r = bank.row(pattern, t)
            val hits = r and STEP_MASK
            for (i in 0 until STEPS) {
                val bit = 1 shl i
                if (hits and bit != 0) continue
                if ((kick or snare) and bit != 0 && t != CH) continue          // keep the backbone clean
                val near = hits and ((1 shl ((i + 1) % STEPS)) or (1 shl ((i + STEPS - 1) % STEPS))) != 0
                val p = when (t) { CH -> if (near) 0.22f else 0.08f; RS -> 0.07f; else -> 0.04f }
                if (random.nextFloat() < p) { r = r or bit; added++ }
            }
            // move one accent: off its step, onto another hit of the same track
            val accents = r ushr 16
            val onHits = (0 until STEPS).filter { (r and STEP_MASK) and (1 shl it) != 0 }
            if (onHits.size >= 2 && random.nextInt(100) < 60) {
                val from = onHits.filter { accents and (1 shl it) != 0 }.randomOrNull(random)
                val to = onHits.filter { accents and (1 shl it) == 0 }.randomOrNull(random)
                if (from != null && to != null) r = (r and (1 shl (from + 16)).inv()) or (1 shl (to + 16))
            }
            bank.setRow(pattern, t, r)
        }
        return added
    }

    /** Fills the last four steps: a snare and tom roll that builds, a clap on the last step. */
    fun fill(bank: StepPatternBank, pattern: Int, random: Random = Random.Default) {
        val tail = 12 until STEPS
        val tailBits = tail.fold(0) { m, i -> m or (1 shl i) or (1 shl (i + 16)) }
        for (t in intArrayOf(SD, TOM, CP, RS, CH, OH)) bank.setRow(pattern, t, bank.row(pattern, t) and tailBits.inv())
        var sd = bank.row(pattern, SD)
        var tom = bank.row(pattern, TOM)
        for (i in tail) {
            val roll = if (i == STEPS - 1 || random.nextInt(100) < 70) 1 else 0
            if (roll == 1) sd = sd or (1 shl i)
            if (i >= 14 && random.nextBoolean()) tom = tom or (1 shl i)
            if (i == STEPS - 1) sd = sd or (1 shl (i + 16))
        }
        bank.setRow(pattern, SD, sd)
        bank.setRow(pattern, TOM, tom)
        bank.setRow(pattern, CP, bank.row(pattern, CP) or (1 shl (STEPS - 1)))
        bank.setRow(pattern, CY, bank.row(pattern, CY) or 1)
    }

    /** Drops about a third of the hits on the hat, perc and tom tracks. Returns how many it dropped. */
    fun thin(bank: StepPatternBank, pattern: Int, random: Random = Random.Default): Int {
        var dropped = 0
        for (t in intArrayOf(CH, OH, RS, TOM, CP)) {
            var r = bank.row(pattern, t)
            for (i in 0 until STEPS) {
                if (r and (1 shl i) != 0 && random.nextInt(100) < 33) {
                    r = r and (1 shl i or (1 shl (i + 16))).inv()
                    dropped++
                }
            }
            bank.setRow(pattern, t, r)
        }
        return dropped
    }
}
