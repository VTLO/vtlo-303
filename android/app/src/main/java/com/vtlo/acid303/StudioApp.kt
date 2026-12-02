package com.vtlo.acid303

import android.content.Context
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import com.vtlo.core.audio.InstrumentApp
import com.vtlo.drums.DrumStore
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.SampleBank
import com.vtlo.project.Project
import com.vtlo.sampler.dsp.SamplerEngine
import kotlin.math.roundToInt

/**
 * The studio: two TB-303 bass lines, two drum machines and a sampler sharing one transport
 * and one audio output. Owns engine creation, persistence and the notification text.
 */
class StudioApp : InstrumentApp() {
    override lateinit var engine: StudioEngine
        private set
    val bass: AcidEngine get() = engine.bass
    val drums: DrumEngine get() = engine.drums
    val sampler: SamplerEngine get() = engine.sampler
    val bass2: AcidEngine get() = engine.bass2
    val drums2: DrumEngine get() = engine.drums2
    val wobble: AcidEngine get() = engine.wobble
    val vox: AcidEngine get() = engine.vox
    val fx get() = engine.fx
    private lateinit var drumSamples: SampleBank

    override val mainActivity get() = MainActivity::class.java

    override fun playbackTitle(): String =
        getString(
            R.string.notification_title,
            patternLabel(bass.selectedPattern), patternLabel(drums.selectedPattern), patternLabel(sampler.selectedPattern),
            patternLabel(bass2.selectedPattern), patternLabel(drums2.selectedPattern),
        )

    override fun playbackText(): String =
        getString(R.string.notification_text, Param.normToBpm(bass.get(Param.TEMPO)).roundToInt())

    private fun patternLabel(p: Int) = "${if (p < 8) 'A' else 'B'}${p % 8 + 1}"

    override fun createEngine(sampleRate: Int) {
        drumSamples = DrumStore.loadSamples(this, sampleRate)
        // Every launch starts blank: patterns empty, knobs at factory settings, no sampler audio, no loops in the lanes.
        // The user's work lives in project files (see saveProject / openProject).
        engine = StudioEngine(
            AcidEngine(sampleRate), DrumEngine(sampleRate, drumSamples), SamplerEngine(sampleRate), AcidEngine(sampleRate),
            DrumEngine(sampleRate, drumSamples), AcidEngine(sampleRate, wobble = true), AcidEngine(sampleRate, vox = true),
        )
        Project.blank(engine)
        engine.looper.library = LoopStore.load(this, sampleRate)
    }

    /** Writes the whole project (patterns, sounds, settings, pad loops, sampler audio, added loops) to [out]. */
    fun saveProject(out: java.io.OutputStream) = Project.write(engine, out)

    /** Opens a project: the studio is cleared and replaced by it. False if the stream is not a project. */
    fun openProject(input: java.io.InputStream): Boolean {
        transport.stop()
        return Project.read(engine, input)
    }

    /** Clears everything, as at launch. */
    fun newProject() {
        transport.stop()
        Project.blank(engine)
    }

    /** Adds a loop of [beats] quarter notes to the library and remembers it for the next launch. */
    fun addLoop(name: String, data: FloatArray, beats: Float) = LoopStore.add(this, engine.looper.library, name, data, beats)

    /** Drum samples at [rate]: the live bank when it matches, otherwise loaded for that rate (WAV export). */
    fun drumSamplesFor(rate: Int): SampleBank =
        if (rate == drumSamples.sampleRate) drumSamples else DrumStore.loadSamples(this, rate)

    /** Interface preferences only (orientation, the first-run guide, open pad decks): never music. */
    fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private companion object {
        const val PREFS = "acid303"
    }
}
