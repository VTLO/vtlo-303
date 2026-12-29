package com.vtlo.drums.dsp

/**
 * One hit of a recorded drum loop, with the sound it had when it was recorded: changing the track's kit, sample or
 * knobs afterwards leaves the loop as it was. All values are normalized like the track knobs, except [velocity].
 */
data class DrumHit(
    val step: Int,
    val track: Int,
    val kit: Kit,
    val sample: Int,
    val tune: Float,
    val decay: Float,
    val velocity: Float,
    val level: Float,
    val pan: Float,
) {
    fun at(newStep: Int) = if (newStep == step) this else copy(step = newStep)
}

/** A loop of [steps] sequencer steps made of the hits one drum machine played. Immutable. */
class DrumLoop(val steps: Int, hits: List<DrumHit>) {
    private val byStep: Array<Array<DrumHit>> = Array(steps) { s -> hits.filter { it.step == s }.toTypedArray() }

    val hits: List<DrumHit> get() = byStep.flatMap { it.asList() }

    internal fun hitsAt(step: Int): Array<DrumHit> = byStep[step]

    /** "steps;step,track,KIT,sample name,tune,decay,velocity,level,pan;..." for the project file. */
    fun serialize(): String = (listOf(steps.toString()) + hits.map { h ->
        listOf(h.step, h.track, h.kit.name, h.kit.samples[h.sample], h.tune, h.decay, h.velocity, h.level, h.pan).joinToString(",")
    }).joinToString(";")

    companion object {
        const val MAX_STEPS = 8
        val LENGTHS = intArrayOf(4, 8)

        fun parse(data: String): DrumLoop? {
            val parts = data.split(';')
            val steps = parts[0].toIntOrNull()?.takeIf { it in 1..MAX_STEPS } ?: return null
            val hits = parts.drop(1).mapNotNull { part ->
                val f = part.split(',')
                if (f.size != 9) return@mapNotNull null
                val kit = Kit.named(f[2]) ?: return@mapNotNull null
                val sample = kit.samples.indexOf(f[3]).takeIf { it >= 0 } ?: return@mapNotNull null
                val step = f[0].toIntOrNull()?.takeIf { it in 0 until steps } ?: return@mapNotNull null
                val track = f[1].toIntOrNull()?.takeIf { it in 0 until Kit.TRACKS } ?: return@mapNotNull null
                val v = f.drop(4).map { it.toFloatOrNull() ?: return@mapNotNull null }
                DrumHit(step, track, kit, sample, v[0], v[1], v[2], v[3], v[4])
            }
            return if (hits.isEmpty()) null else DrumLoop(steps, hits)
        }
    }
}
