package com.vtlo.acid303.dsp

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Knob automation for one synth: a loop of 4 or 8 sequencer steps with one lane per recorded knob.
 *
 * While [recording], the knob being held is written into its lane as the loop goes round; the other lanes keep
 * playing, so knobs can be layered one after another. A knob that is held without recording simply overrides its
 * lane. TEMPO and SWING are shared by the whole studio and are never automated.
 *
 * Thread model: the UI calls [touch], [release] and the switches; the audio thread calls [value].
 */
class MotionLoop {
    /** The MOTION switch: recorded lanes move the sound only while it is on. */
    @Volatile var on = false
        set(v) {
            field = v
            if (!v) recording = false
        }

    @Volatile var recording = false

    /** Loop length in sequencer steps, one of [LENGTHS]. Going from 4 to 8 repeats what was recorded. */
    var steps: Int
        get() = length
        set(v) {
            val n = if (v > LENGTHS[0]) LENGTHS[1] else LENGTHS[0]
            if (n > length) for (i in 0 until lanes.length()) lanes.get(i)?.let { it.copyInto(it, LENGTHS[0] * SLOTS, 0, LENGTHS[0] * SLOTS) }
            length = n
        }

    @Volatile private var length = LENGTHS[0]

    /** The slot under the playhead, or -1 when the transport is stopped. Written by the audio thread. */
    @Volatile var slot = -1
        internal set

    private val lanes = AtomicReferenceArray<FloatArray>(Param.entries.size)
    private val held = AtomicInteger(0)
    private val tapped = AtomicInteger(0)

    fun has(p: Param) = lanes.get(p.ordinal) != null
    fun isEmpty() = Param.entries.none { has(it) }
    fun isHeld(p: Param) = held.get() and (1 shl p.ordinal) != 0

    /** The value [p]'s lane has under the playhead, or null when the lane is not driving the knob right now. */
    fun current(p: Param): Float? {
        val s = slot
        if (!on || s < 0 || isHeld(p)) return null
        return lanes.get(p.ordinal)?.get(s % (length * SLOTS))
    }

    /** A finger (or the mouse) takes [p]; [value] is where the knob stands before it moves. */
    fun touch(p: Param, value: Float) {
        if (p !in AUTOMATABLE) return
        if (recording && lanes.get(p.ordinal) == null) lanes.set(p.ordinal, FloatArray(MAX_SLOTS) { value })
        held.getAndUpdate { it or (1 shl p.ordinal) }
    }

    fun release(p: Param) {
        if (!isHeld(p)) return
        tapped.getAndUpdate { it or (1 shl p.ordinal) } // a flick shorter than one audio block is still written
        held.getAndUpdate { it and (1 shl p.ordinal).inv() }
    }

    fun clear() {
        for (i in 0 until lanes.length()) lanes.set(i, null)
        held.set(0)
        tapped.set(0)
        recording = false
    }

    /** What knob [index] should be at [at] (in slots, fractional) when the knob itself says [knob]. Audio thread. */
    internal fun value(index: Int, at: Double, knob: Float): Float {
        val lane = lanes.get(index) ?: return knob
        val total = length * SLOTS
        val i = at.toInt() % total
        val bit = 1 shl index
        val isHeld = held.get() and bit != 0
        if (isHeld || tapped.get() and bit != 0) {
            if (recording) lane[i] = knob
            if (!isHeld) tapped.getAndUpdate { it and bit.inv() }
            return knob
        }
        val next = lane[(i + 1) % total]
        return lane[i] + (next - lane[i]) * (at - at.toInt()).toFloat()
    }

    /** "steps|key:v,v,v;key:v,v" for the project file. */
    fun serialize(): String = "$length|" + Param.entries.filter(::has).joinToString(";") { p ->
        val lane = lanes.get(p.ordinal)!!
        p.key + ":" + (0 until length * SLOTS).joinToString(",") { lane[it].toString() }
    }

    fun deserialize(data: String): Boolean {
        clear()
        val n = data.substringBefore('|').toIntOrNull() ?: return false
        if (n !in LENGTHS) return false
        length = n
        for (part in data.substringAfter('|', "").split(';')) {
            val p = AUTOMATABLE.firstOrNull { it.key == part.substringBefore(':') } ?: continue
            val values = part.substringAfter(':').split(',').mapNotNull(String::toFloatOrNull)
            if (values.size != n * SLOTS) continue
            lanes.set(p.ordinal, FloatArray(MAX_SLOTS) { values[it % values.size].coerceIn(0f, 1f) })
        }
        return true
    }

    /** Takes over another loop, for offline rendering. */
    fun copyFrom(o: MotionLoop) {
        deserialize(o.serialize())
        on = o.on
    }

    companion object {
        val LENGTHS = intArrayOf(4, 8)
        /** Recorded points per step. */
        const val SLOTS = 24
        private const val MAX_SLOTS = 8 * SLOTS
        val AUTOMATABLE: List<Param> = Param.entries.filter { it != Param.TEMPO && it != Param.SWING }
    }
}
