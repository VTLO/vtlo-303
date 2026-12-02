package com.vtlo.drums.dsp

import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * The drum kits: the classic machines (TR-606, 808, 909, 707, 505, LinnDrum, DMX) and the sample-pack kits
 * (Frenchcore, Hardtek, drum and bass, a kick bank, bass hits). A kit is a named list of samples; a track plays
 * any sample of any kit. [defaults] are the kit's sounds for the eight track roles, so a pattern keeps its meaning
 * when the kit changes: kick, snare, tom, clap, rim, closed hat, open hat, cymbal (the kick bank and the bass kit
 * use each track for another hit).
 *
 * The table is generated from tools/build-kits.py, with the samples it builds into the kits folder.
 */
enum class Kit(val label: String, val title: String, val samples: List<String>, val defaults: List<Int>) {
    // <generated kits> (tools/build-kits.py)
    TR606("606", "Roland TR-606", listOf("Kick", "Snare", "Low Tom", "High Tom", "Rimshot", "Closed Hat", "Open Hat", "Cymbal"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    TR808("808", "Roland TR-808", listOf("Kick", "Snare", "Mid Tom", "Clap", "Rimshot", "Closed Hat", "Open Hat", "Cymbal", "Kick Short", "Kick Long", "Snare Long", "Low Tom", "High Tom", "Cowbell", "Clave", "Maracas"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    TR909("909", "Roland TR-909", listOf("Kick", "Snare", "Mid Tom", "Clap", "Rimshot", "Closed Hat", "Open Hat", "Ride", "Kick Short", "Kick Long", "Snare 2", "Low Tom", "High Tom", "Open Hat Short", "Crash"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    TR707("707", "Roland TR-707", listOf("Kick", "Snare", "Mid Tom", "Clap", "Rimshot", "Closed Hat", "Open Hat", "Crash", "Kick 2", "Snare 2", "Low Tom", "High Tom", "Cowbell", "Tambourine"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    TR505("505", "Roland TR-505", listOf("Kick", "Snare", "Mid Tom", "Clap", "Rimshot", "Closed Hat", "Open Hat", "Crash", "Low Tom", "High Tom", "Ride", "Cowbell High", "Cowbell Low", "Conga High", "Conga Low", "Timbale"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    LINN("LINN", "LinnDrum", listOf("Kick", "Snare", "Mid Tom", "Clap", "Sidestick", "Closed Hat", "Open Hat", "Ride", "Snare 2", "Low Tom", "High Tom", "Crash", "Cowbell", "Conga High", "Conga Low", "Cabasa", "Tambourine"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    DMX("DMX", "Oberheim DMX", listOf("Kick", "Snare", "Mid Tom", "Clap", "Rimshot", "Closed Hat", "Open Hat", "Ride", "Kick 2", "Snare 2", "Low Tom", "High Tom", "Crash", "Cabasa", "Tambourine", "Timbale"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    FRC("FRNC", "Frenchcore", listOf("Kick F1", "Snare", "Kick E1", "Perc 1", "Perc 2", "Closed Hat", "Open Hat", "Shaker"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    HTK("HTK", "Hardtek", listOf("Kick 36", "Snare", "Kick 48", "Perc 1", "Perc 2", "Closed Hat", "Open Hat", "Sub Kick"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    DNB("DNB", "Drum and Bass", listOf("Kick Damn", "Snare", "Kick Break", "Kick Crime", "Kick Rack", "Closed Hat", "Open Hat", "Shaker"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    KICK("KICK", "Kick Bank", listOf("Kick F1 A", "Kick F1 B", "Kick G1 A", "Kick G1 B", "Kick E1", "Kick E2", "Kick D2", "Kick Hard", "Kick Soft", "Kick 49", "Kick 50", "Kick Acoustic", "Kick Rack"), listOf(0, 1, 2, 3, 4, 5, 6, 7)),
    BASS("BASS", "Bass Hits", listOf("Bass Reese", "Bass Dark", "Bass Cerbera", "Bass Crystal", "Bass Dro", "Bass Vanished", "Bass Saw", "Bass Spinz", "Bass Bubble", "Bass Live", "Bass Acoustic"), listOf(0, 1, 2, 3, 4, 5, 6, 7));
    // </generated kits>

    /** The default sample of [track]. */
    fun defaultSample(track: Int): Int = defaults[track.coerceIn(0, defaults.size - 1)]

    fun assetPath(sample: Int) = "kits/$name/${samples[sample]}.wav"

    companion object {
        const val TRACKS = 8
        const val CLOSED_HAT = 5
        const val OPEN_HAT = 6

        /** The kit called [name] (its enum name), or null. */
        fun named(name: String?): Kit? = entries.firstOrNull { it.name == name }

        /** Every sound of every kit, in order: the index used by [SampleBank]. */
        val total: Int by lazy { entries.sumOf { it.samples.size } }

        /** The position of the first sample of [kit] in the flat list of every sound. */
        fun offset(kit: Kit): Int = entries.take(kit.ordinal).sumOf { it.samples.size }
    }
}

/** Every kit's samples, converted to one output rate. Immutable once built. */
class SampleBank private constructor(val sampleRate: Int, private val samples: Array<Array<FloatArray>>) {
    fun get(kit: Kit, sample: Int): FloatArray = samples[kit.ordinal][sample.coerceIn(0, samples[kit.ordinal].size - 1)]

    /** Writes the converted samples so later launches can skip resampling. */
    fun writeTo(out: OutputStream) {
        val d = DataOutputStream(out.buffered())
        d.writeInt(CACHE_VERSION)
        d.writeInt(sampleRate)
        d.writeInt(Kit.total)
        for (kit in samples) for (data in kit) {
            d.writeInt(data.size)
            for (v in data) d.writeFloat(v)
        }
        d.flush()
    }

    companion object {
        private const val CACHE_VERSION = 3

        /** Reads a bank written by [writeTo]; null if it is for another rate, version or kit library. */
        fun readFrom(input: InputStream, sampleRate: Int): SampleBank? {
            val d = DataInputStream(input.buffered())
            if (d.readInt() != CACHE_VERSION || d.readInt() != sampleRate || d.readInt() != Kit.total) return null
            return SampleBank(sampleRate, Array(Kit.entries.size) { k ->
                Array(Kit.entries[k].samples.size) { FloatArray(d.readInt()).also { a -> for (i in a.indices) a[i] = d.readFloat() } }
            })
        }

        /** @param open opens an asset path such as `kits/TR909/Kick.wav`. */
        fun load(sampleRate: Int, open: (String) -> InputStream): SampleBank = SampleBank(
            sampleRate,
            Array(Kit.entries.size) { k ->
                val kit = Kit.entries[k]
                Array(kit.samples.size) { s ->
                    val w = open(kit.assetPath(s)).use(WavReader::read)
                    Resampler.resample(w.data, w.sampleRate, sampleRate)
                }
            }
        )
    }
}
