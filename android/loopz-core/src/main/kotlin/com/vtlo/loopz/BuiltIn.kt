package com.vtlo.loopz

import java.io.File

/**
 * The tracks that come with the app: the Cyclone tracks (parts 1, 3, 4 and 5) by VTLO (PACTK), CC BY-NC-SA, MP3 files kept
 * in the resources. Each is decoded by the platform's decoder when it is first loaded on a deck; its tempo is found then.
 */
object BuiltIn {
    /** Decodes an audio file to a track at the engine rate (the desktop and the Android app each bring their own decoder). */
    fun interface Decoder { fun decode(file: File): Track }

    fun addTo(lib: Library, rate: Int, decoder: Decoder) {
        val index = BuiltIn::class.java.classLoader!!.getResourceAsStream("tracks/index.txt") ?: return
        index.bufferedReader().use { it.readLines() }.forEach { line ->
            val f = line.split("|"); if (f.size < 4) return@forEach
            val id = "song:${f[0]}"
            lib.add(LibraryEntry(id, f[1], f[2], f[3].toFloat(), 0.0, true) {
                val tmp = File.createTempFile("vtloopz-", ".mp3")
                try {
                    BuiltIn::class.java.classLoader!!.getResourceAsStream("tracks/${f[0]}.mp3")!!.use { s -> tmp.outputStream().use { s.copyTo(it) } }
                    Track(id, f[1], f[2], rate, decoder.decode(tmp).pcm)
                } finally { tmp.delete() }
            })
        }
    }
}
