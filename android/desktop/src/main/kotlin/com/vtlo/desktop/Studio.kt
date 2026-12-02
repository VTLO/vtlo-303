package com.vtlo.desktop

import com.vtlo.acid303.StudioEngine
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.core.audio.WavWriter
import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.SampleBank
import com.vtlo.looper.LoopClip
import com.vtlo.looper.LoopLibrary
import com.vtlo.project.Project
import com.vtlo.sampler.dsp.SamplerEngine
import java.io.File
import java.util.Properties

/**
 * The desktop studio: two bass lines, a wobble synth, a voice synth, two drum layers, a sampler and a loop player on
 * one transport and one audio output.
 *
 * The studio always starts blank. What the user makes is kept only in a project file ([saveProject], [openProject]);
 * the data folder holds just the interface preferences ([props]), the converted drum kits and the loops the user added.
 */
class Studio(private val dataDir: File, val sampleRate: Int = pickOutputRate()) {
    private val stateFile = File(dataDir, "studio.properties")
    private val loopDir = File(dataDir, "loops")

    /** Interface preferences only (the first-run guide, the open pad decks, the drum layer): never music. */
    val props = Properties()

    private val drumSamples: SampleBank = loadKits(sampleRate)
    val bass = AcidEngine(sampleRate)
    val drums = DrumEngine(sampleRate, drumSamples)
    val sampler = SamplerEngine(sampleRate)
    val bass2 = AcidEngine(sampleRate)
    val drums2 = DrumEngine(sampleRate, drumSamples)
    val wobble = AcidEngine(sampleRate, wobble = true)
    val vox = AcidEngine(sampleRate, vox = true)
    val engine: StudioEngine
    val output: AudioOutput

    init {
        if (stateFile.exists()) runCatching { stateFile.inputStream().use(props::load) }
        engine = StudioEngine(bass, drums, sampler, bass2, drums2, wobble, vox)
        // A fresh studio: the second layer of the drums starts on its own kit, everything else on factory settings.
        Project.blank(engine)
        engine.looper.library = loadLoops(sampleRate)
        output = AudioOutput(engine, sampleRate)
    }

    // ─── Projects ────────────────────────────────────────────

    /** Writes the whole project (patterns, sounds, settings, pad loops, sampler audio, added loops) to [file]. */
    fun saveProject(file: File) {
        val tmp = File(file.path + ".tmp")
        tmp.outputStream().use { Project.write(engine, it) }
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    /** Opens a project file: the studio is cleared and replaced by it. False if the file is not a project. */
    fun openProject(file: File): Boolean = file.inputStream().use { Project.read(engine, it) }

    /** Clears everything, as at launch. */
    fun newProject() = Project.blank(engine)

    /** Stores the interface preferences. */
    fun savePrefs() {
        dataDir.mkdirs()
        val tmp = File(dataDir, "studio.properties.tmp")
        tmp.outputStream().use { props.store(it, "VTLO 3O3 interface preferences") }
        if (!tmp.renameTo(stateFile)) { stateFile.delete(); tmp.renameTo(stateFile) }
    }

    // ─── Loops ───────────────────────────────────────────────

    /** The built-in loops, then the loops the user added in earlier sessions. */
    private fun loadLoops(rate: Int): LoopLibrary {
        val lib = LoopLibrary.load(rate) { path -> Studio::class.java.getResourceAsStream("/$path") ?: error("Missing loop $path") }
        val index = Properties().also { p -> File(loopDir, "index.properties").takeIf { it.exists() }?.inputStream()?.use(p::load) }
        for (name in index.stringPropertyNames().sorted()) {
            val f = File(loopDir, "$name.wav")
            if (!f.exists()) continue
            runCatching {
                val w = f.inputStream().use(WavReader::read)
                lib.add(LoopClip("user:$name", name, "MY LOOPS", Resampler.resample(w.data, w.sampleRate, rate), index.getProperty(name).toFloat(), false))
            }
        }
        return lib
    }

    /** Adds a loop of [beats] quarter notes to the library and remembers it for the next launch. */
    fun addLoop(name: String, data: FloatArray, beats: Float): LoopClip {
        val lib = engine.looper.library
        val clean = name.replace(Regex("[^A-Za-z0-9 _()-]"), "").trim().take(28).ifEmpty { "Loop" }
        val id = lib.freshId(clean)
        val clip = LoopClip(id, id.removePrefix("user:"), "MY LOOPS", data, beats, false)
        lib.add(clip)
        runCatching {
            loopDir.mkdirs()
            File(loopDir, "${clip.name}.wav").outputStream().use { WavWriter.writeMonoFloat(it, data, sampleRate) }
            val index = Properties().also { p -> File(loopDir, "index.properties").takeIf { it.exists() }?.inputStream()?.use(p::load) }
            index[clip.name] = beats.toString()
            File(loopDir, "index.properties").outputStream().use { index.store(it, "user loops: name = length in quarter notes") }
        }
        return clip
    }

    /** The kits at [rate], converted once and cached next to the preferences. */
    private fun loadKits(rate: Int): SampleBank {
        val cache = File(dataDir, "kits-$rate-$CACHE_KEY.bin")
        runCatching { cache.inputStream().use { SampleBank.readFrom(it, rate) } }.getOrNull()?.let { return it }
        val bank = SampleBank.load(rate) { path ->
            Studio::class.java.getResourceAsStream("/$path") ?: error("Missing kit sample $path")
        }
        runCatching {
            dataDir.mkdirs()
            dataDir.listFiles { f -> f.name.startsWith("kits-") }?.forEach { it.delete() }
            cache.outputStream().use(bank::writeTo)
        }
        return bank
    }

    fun drumSamplesFor(rate: Int): SampleBank = if (rate == sampleRate) drumSamples else loadKits(rate)

    companion object {
        /** Bump when the bundled kits change so the converted cache is rebuilt. */
        private const val CACHE_KEY = "v3"

        /** %APPDATA%\VTLO 3O3 on Windows, ~/.vtlo-3o3 elsewhere. */
        fun defaultDataDir(): File {
            val appData = System.getenv("APPDATA")
            return if (appData != null) File(appData, "VTLO 3O3") else File(System.getProperty("user.home"), ".vtlo-3o3")
        }
    }
}
