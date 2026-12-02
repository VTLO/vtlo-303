package com.vtlo.acid303

import android.content.Context
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.acid303.dsp.Presets
import com.vtlo.core.audio.InstrumentApp
import com.vtlo.drums.DrumStore
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.SampleBank
import com.vtlo.sampler.SamplerStore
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
        val bass = AcidEngine(sampleRate)
        if (!restoreBass(bass, "")) {
            Presets.all.forEachIndexed { i, p -> Presets.load(bass.bank, i, p) }
            bass.set(Param.TEMPO, Param.bpmToNorm(Presets.all[0].bpm.toFloat()))
        }
        drumSamples = DrumStore.loadSamples(this, sampleRate)
        val drums = DrumEngine(sampleRate, drumSamples)
        DrumStore.restore(this, drums)
        val sampler = SamplerEngine(sampleRate)
        if (!SamplerStore.restore(this, sampler)) seedSampler(sampler)
        // The second bass line and drum machine start with empty patterns, so the mix is as before until they are programmed.
        val bass2 = AcidEngine(sampleRate)
        restoreBass(bass2, PREFIX_2)
        val drums2 = DrumEngine(sampleRate, drumSamples)
        DrumStore.restore(this, drums2, number = 2)
        val wobble = AcidEngine(sampleRate, wobble = true)
        restoreBass(wobble, PREFIX_WOBBLE)
        val vox = AcidEngine(sampleRate, vox = true)
        restoreBass(vox, PREFIX_VOX)
        // The first bass line's tempo and swing win at start-up; StudioEngine keeps them in step after.
        engine = StudioEngine(bass, drums, sampler, bass2, drums2, wobble, vox)
        engine.parts.forEachIndexed { i, part -> part.on = prefs().getBoolean(PART_KEYS[i], true) }
        restoreFx()
        restoreMaster()
        engine.parts.forEachIndexed { i, part -> prefs().getString("pads_${PART_KEYS[i].removeSuffix("_on")}", null)?.let(part.loop::load) }
        engine.click = prefs().getBoolean("click", false)
    }

    /** First run: fill the pads with sounds from the bundled kits so the sampler plays at once. */
    private fun seedSampler(sampler: SamplerEngine) {
        val seeds = listOf(
            Kit.TR808 to "Kick", Kit.TR909 to "Snare", Kit.TR808 to "Clap", Kit.TR909 to "Rimshot",
            Kit.TR606 to "Low Tom", Kit.TR808 to "Closed Hat", Kit.TR909 to "Open Hat", Kit.TR606 to "Cymbal",
        )
        seeds.forEachIndexed { pad, (kit, name) ->
            val data = drumSamples.get(kit, kit.samples.indexOf(name))
            sampler.setSample(pad, data)
            sampler.padNames[pad] = "${kit.label} $name"
            SamplerStore.saveSample(this, pad, data, sampler.sampleRate)
        }
    }

    /** Drum samples at [rate]: the live bank when it matches, otherwise loaded for that rate (WAV export). */
    fun drumSamplesFor(rate: Int): SampleBank =
        if (rate == drumSamples.sampleRate) drumSamples else DrumStore.loadSamples(this, rate)

    fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save() {
        prefs().edit().apply {
            saveBass(this, bass, "")
            saveBass(this, bass2, PREFIX_2)
            saveBass(this, wobble, PREFIX_WOBBLE)
            saveBass(this, vox, PREFIX_VOX)
            engine.parts.forEachIndexed { i, part -> putBoolean(PART_KEYS[i], part.on) }
            engine.parts.forEachIndexed { i, part -> putString("pads_${PART_KEYS[i].removeSuffix("_on")}", part.loop.serialize()) }
            putBoolean("click", engine.click)
            com.vtlo.master.MasterParam.entries.forEach { putFloat("master_${it.key}", engine.master.get(it)) }
            com.vtlo.master.MasterSection.entries.forEach { putBoolean("master_${it.name.lowercase()}_on", engine.master.isOn(it)) }
            putBoolean("master_bypass", engine.master.bypass)
            fx.effects.forEach { e ->
                putBoolean("fx_${e.id.key}_on", e.on)
                putBoolean("fx_${e.id.key}_sync", e.sync)
                putFloat("fx_${e.id.key}_div", e.getDivision())
                e.params.forEachIndexed { i, p -> putFloat("fx_${e.id.key}_${p.key}", e.get(i)) }
            }
        }.apply()
        DrumStore.save(this, drums)
        DrumStore.save(this, drums2, number = 2)
        SamplerStore.save(this, sampler)
    }

    private fun restoreMaster() {
        val p = prefs()
        val m = engine.master
        com.vtlo.master.MasterParam.entries.forEach { m.set(it, p.getFloat("master_${it.key}", it.default)) }
        com.vtlo.master.MasterSection.entries.forEach { m.setOn(it, p.getBoolean("master_${it.name.lowercase()}_on", true)) }
        m.bypass = p.getBoolean("master_bypass", false)
    }

    private fun restoreFx() {
        val p = prefs()
        fx.effects.forEach { e ->
            e.params.forEachIndexed { i, param -> e.set(i, p.getFloat("fx_${e.id.key}_${param.key}", param.default)) }
            e.on = p.getBoolean("fx_${e.id.key}_on", false)
            e.sync = e.syncable && p.getBoolean("fx_${e.id.key}_sync", false)
            e.setDivision(p.getFloat("fx_${e.id.key}_div", 0.5f))
        }
    }

    /** The first bass line keeps its original preference keys; the second one's carry [prefix]. */
    private fun saveBass(e: android.content.SharedPreferences.Editor, bass: AcidEngine, prefix: String) {
        e.putString(prefix + KEY_PATTERNS, bass.bank.serialize())
        e.putInt(prefix + KEY_SELECTED, bass.selectedPattern)
        e.putInt(prefix + "chain", bass.chain)
        Param.entries.forEach { e.putFloat(prefix + it.key, bass.get(it)) }
    }

    private fun restoreBass(bass: AcidEngine, prefix: String): Boolean {
        val p = prefs()
        val data = p.getString(prefix + KEY_PATTERNS, null) ?: return false
        if (!bass.bank.deserialize(data)) return false
        Param.entries.forEach { bass.set(it, p.getFloat(prefix + it.key, bass.defaultOf(it))) }
        bass.selectedPattern = p.getInt(prefix + KEY_SELECTED, 0).coerceIn(0, PatternBank.PATTERNS - 1)
        bass.chain = p.getInt(prefix + "chain", 1).coerceIn(1, 8)
        return true
    }

    private companion object {
        const val PREFS = "acid303"
        const val KEY_PATTERNS = "patterns"
        const val KEY_SELECTED = "selected"
        const val PREFIX_2 = "b2_"
        const val PREFIX_WOBBLE = "wob_"
        const val PREFIX_VOX = "vox_"
        // In part order (bass 1, bass 2, wobble, voice synth, drums 1, drums 2, sampler); keyed by name so older saves still apply.
        val PART_KEYS = listOf("bass_on", "bass2_on", "wobble_on", "vox_on", "drums_on", "drums2_on", "sampler_on")
    }
}
