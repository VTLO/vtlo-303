package com.vtlo.desktop.ui

import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.roundToInt

/** Reads an audio file into mono samples at the engine's rate. */
object AudioFiles {
    val FILTER_DESCRIPTION = "Audio (WAV, AIFF, AU)"
    val EXTENSIONS = arrayOf("wav", "aif", "aiff", "au")

    /** WAV is read exactly; AIFF/AU (and WAV variants Java Sound knows) go through Java Sound. At most [maxSeconds] long. */
    fun decode(file: File, targetRate: Int, maxSeconds: Int): FloatArray {
        val head = file.inputStream().use { s -> ByteArray(12).also { s.read(it) } }
        val (data, rate) = if (String(head, 0, 4, Charsets.US_ASCII) == "RIFF") {
            val s = file.inputStream().use(WavReader::read)
            s.data to s.sampleRate
        } else {
            AudioSystem.getAudioInputStream(file).use { src ->
                val f = src.format
                val target = AudioFormat(f.sampleRate, 16, f.channels, true, false)
                AudioSystem.getAudioInputStream(target, src).use { pcm ->
                    val bytes = pcm.readAllBytes()
                    val ch = target.channels
                    val frames = bytes.size / (2 * ch)
                    FloatArray(frames) { i ->
                        var sum = 0f
                        for (c in 0 until ch) {
                            val o = (i * ch + c) * 2
                            sum += ((bytes[o].toInt() and 0xff) or (bytes[o + 1].toInt() shl 8)) / 32768f
                        }
                        sum / ch
                    } to f.sampleRate.roundToInt()
                }
            }
        }
        return Resampler.resample(data.copyOf(minOf(data.size, rate * maxSeconds)), rate, targetRate)
    }
}
