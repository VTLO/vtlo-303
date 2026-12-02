package com.vtlo.loopz.desktop

import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import com.vtlo.loopz.Library
import com.vtlo.loopz.LibraryEntry
import com.vtlo.loopz.Track
import java.io.File
import java.io.InputStream
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem

/** Decoding audio files into tracks, and the built-in library. */
object Tracks {
    const val MAX_SECONDS = 14 * 60

    /** Decodes [file] (WAV, AIFF, AU, and MP3 through the bundled decoder) to stereo at [rate]. */
    fun decode(file: File, rate: Int): Track {
        val (l, r, src) = AudioSystem.getAudioInputStream(file).use { raw ->
            val f = raw.format
            val target = AudioFormat(AudioFormat.Encoding.PCM_SIGNED, f.sampleRate, 16, f.channels.coerceAtLeast(1), f.channels.coerceAtLeast(1) * 2, f.sampleRate, false)
            AudioSystem.getAudioInputStream(target, raw).use { pcm ->
                val ch = target.channels
                val maxBytes = (MAX_SECONDS * target.sampleRate * ch * 2).toLong()
                val bytes = pcm.readNBytes(maxBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                val frames = bytes.size / (2 * ch)
                val left = FloatArray(frames); val right = FloatArray(frames)
                for (i in 0 until frames) {
                    val o = i * ch * 2
                    left[i] = (((bytes[o].toInt() and 0xff) or (bytes[o + 1].toInt() shl 8)).toShort()) / 32768f
                    right[i] = if (ch > 1) (((bytes[o + 2].toInt() and 0xff) or (bytes[o + 3].toInt() shl 8)).toShort()) / 32768f else left[i]
                }
                Triple(left, right, target.sampleRate.toInt())
            }
        }
        val name = file.nameWithoutExtension
        val (title, artist) = name.split(" - ", limit = 2).let { if (it.size == 2) it[1].trim() to it[0].trim() else name to "" }
        val rl = Resampler.resample(l, src, rate)
        val rr = if (r === l) rl else Resampler.resample(r, src, rate)
        return Track.of(file.absolutePath, title, artist, rate, rl, rr)
    }

    /** The library entry for a file the user chose: its tempo is found when it is first loaded. */
    fun entryFor(file: File, rate: Int) = LibraryEntry(file.absolutePath, file.nameWithoutExtension.substringAfter(" - "), if (file.nameWithoutExtension.contains(" - ")) file.nameWithoutExtension.substringBefore(" - ") else "", 0f, 0.0, false) { decode(file, rate) }
}
