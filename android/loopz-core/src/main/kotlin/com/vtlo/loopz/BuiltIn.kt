package com.vtlo.loopz

import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader

/** The tracks that come with the app: two simple tekno tracks. Everything else the DJ adds to the library. */
object BuiltIn {
    private fun open(path: String) = BuiltIn::class.java.classLoader!!.getResourceAsStream(path) ?: error("Missing $path")

    fun addTo(lib: Library, rate: Int) {
        runCatching {
            open("tracks/index.txt").bufferedReader().use { it.readLines() }.forEach { line ->
                val f = line.split("|"); if (f.size < 4) return@forEach
                lib.add(LibraryEntry("song:${f[0]}", f[1], f[2], f[3].toFloat(), 0.0, true) {
                    val w = open("tracks/${f[0]}.wav").use(WavReader::read)
                    val d = Resampler.resample(w.data, w.sampleRate, rate)
                    Track.of("song:${f[0]}", f[1], f[2], rate, d, d).also { it.bpm = f[3].toFloat(); it.firstBeat = 0.0 }
                })
            }
        }
    }
}
