package com.vtlo.loopz

import java.util.concurrent.CopyOnWriteArrayList

/** One line of the track list: it can be loaded on a deck (decoding it first if it is not in memory). */
class LibraryEntry(
    val id: String,
    val title: String,
    val artist: String,
    /** 0 until the tempo is known. */
    @Volatile var bpm: Float,
    @Volatile var seconds: Double,
    val builtIn: Boolean,
    /** Produces the decoded, analysed track (called on a background thread). */
    val open: () -> Track,
) {
    @Volatile var track: Track? = null

    fun load(): Track {
        track?.let { return it }
        val t = open()
        if (t.bins == null) Analyzer.prepare(t)
        bpm = t.bpm; seconds = t.seconds
        track = t
        return t
    }

    /** Frees the decoded audio (the entry can be loaded again). */
    fun unload() { track = null }
}

/** The track list the DJ picks from. */
class Library {
    val entries = CopyOnWriteArrayList<LibraryEntry>()

    fun add(e: LibraryEntry) { entries.removeAll { it.id == e.id }; entries.add(e) }

    fun filtered(query: String): List<LibraryEntry> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) entries else entries.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }
    }
}
