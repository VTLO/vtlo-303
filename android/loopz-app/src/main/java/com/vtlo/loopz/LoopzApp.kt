package com.vtlo.loopz

import android.app.Activity
import android.content.Context
import com.vtlo.core.audio.InstrumentApp
import kotlin.math.roundToInt

/** Owns the DJ engine, the audio output and the track list for the whole process, so decks keep playing in the background. */
class LoopzApp : InstrumentApp() {
    override lateinit var engine: LoopzEngine
        private set
    val library = Library()

    override val mainActivity: Class<out Activity> get() = MainActivity::class.java

    override fun playbackTitle(): String = getString(R.string.notification_title)
    override fun playbackText(): String = getString(R.string.notification_text, (engine.decks.firstOrNull { it.playing }?.bpmNow ?: 0f).roundToInt())

    override fun createEngine(sampleRate: Int) {
        engine = LoopzEngine(sampleRate)
        BuiltIn.addTo(library, sampleRate) { TrackDecoder.decode(this, android.net.Uri.fromFile(it), "", "", sampleRate) }
    }

    fun prefs() = getSharedPreferences("loopz", Context.MODE_PRIVATE)
}
