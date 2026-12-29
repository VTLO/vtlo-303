package com.vtlo.project

import com.vtlo.acid303.StudioEngine
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.core.audio.WavWriter
import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import com.vtlo.core.seq.StepPatternBank
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.DrumLoop
import com.vtlo.drums.dsp.DrumParam
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.TrackParam
import com.vtlo.looper.LoopClip
import com.vtlo.master.MasterParam
import com.vtlo.master.MasterSection
import com.vtlo.sampler.dsp.PadParam
import com.vtlo.sampler.dsp.SamplerEngine
import com.vtlo.sampler.dsp.SamplerParam
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A project is everything the user made: patterns, sounds, settings, recorded pad loops, the sampler's audio, the
 * loops they added and the mastering chain, in one zip file (`.vtlo`). The studio always starts blank; a project is
 * saved and opened on purpose.
 */
object Project {
    const val EXTENSION = "vtlo"
    private const val PROPS = "project.properties"
    private const val VERSION = 1

    private val PART_KEYS = listOf("bass", "bass2", "wobble", "vox", "drums", "drums2", "sampler")

    // ─── Blank ───────────────────────────────────────────

    /** Puts every instrument, effect and setting back to how a fresh start finds it: empty patterns, factory knobs. */
    fun blank(e: StudioEngine) {
        e.stop()
        for (a in listOf(e.bass, e.bass2, e.wobble, e.vox)) blankBass(a)
        blankDrums(e.drums, Kit.TR909)
        blankDrums(e.drums2, Kit.FRC)
        blankSampler(e.sampler)
        e.parts.forEach { it.on = true; it.loop.clear() }
        e.click = false
        e.fx.effects.forEach { fx -> fx.resetParams(); fx.on = false; fx.sync = false; fx.setDivision(0.5f) }
        e.master.resetParams()
        e.looper.reset()
        e.panic()
    }

    private fun blankBass(a: AcidEngine) {
        for (p in 0 until PatternBank.PATTERNS) a.bank.clear(p)
        Param.entries.forEach { a.set(it, a.defaultOf(it)) }
        a.selectedPattern = 0
        a.chain = 1
        a.motion.clear()
        a.motion.on = false
        a.motion.steps = 4
    }

    private fun blankDrums(d: DrumEngine, kit: Kit) {
        for (p in 0 until StepPatternBank.PATTERNS) d.bank.clear(p)
        DrumParam.entries.forEach { d.set(it, it.default) }
        for (t in 0 until Kit.TRACKS) {
            TrackParam.entries.forEach { d.set(t, it, it.default) }
            d.setKit(t, kit)
            d.setMuted(t, false)
        }
        d.clearLoop()
        d.selectedPattern = 0
    }

    private fun blankSampler(s: SamplerEngine) {
        for (p in 0 until StepPatternBank.PATTERNS) s.bank.clear(p)
        SamplerParam.entries.forEach { s.set(it, it.default) }
        for (pad in 0 until SamplerEngine.PADS) {
            PadParam.entries.forEach { s.set(pad, it, it.default) }
            s.setMuted(pad, false)
            s.setSample(pad, null)
            s.padNames[pad] = ""
        }
        s.selectedPattern = 0
    }

    // ─── Write ───────────────────────────────────────────

    fun write(e: StudioEngine, out: OutputStream) {
        val p = Properties()
        p["version"] = VERSION.toString()
        for ((i, a) in listOf(e.bass, e.bass2, e.wobble, e.vox).withIndex()) writeBass(p, a, PART_KEYS[i])
        writeDrums(p, e.drums, "drums")
        writeDrums(p, e.drums2, "drums2")
        val sampler = e.sampler
        p["sampler.patterns"] = sampler.bank.serialize()
        p["sampler.selected"] = sampler.selectedPattern.toString()
        SamplerParam.entries.forEach { p["sampler.${it.key}"] = sampler.get(it).toString() }
        for (pad in 0 until SamplerEngine.PADS) {
            PadParam.entries.forEach { p["sampler.p$pad.${it.key}"] = sampler.get(pad, it).toString() }
            p["sampler.p$pad.mute"] = sampler.isMuted(pad).toString()
            p["sampler.p$pad.name"] = sampler.padNames[pad]
        }
        e.parts.forEachIndexed { i, part -> p["part.${PART_KEYS[i]}"] = part.on.toString(); p["pads.${PART_KEYS[i]}"] = part.loop.serialize() }
        p["click"] = e.click.toString()
        e.fx.effects.forEach { fx ->
            p["fx.${fx.id.key}.on"] = fx.on.toString()
            p["fx.${fx.id.key}.sync"] = fx.sync.toString()
            p["fx.${fx.id.key}.div"] = fx.getDivision().toString()
            fx.params.forEachIndexed { i, param -> p["fx.${fx.id.key}.${param.key}"] = fx.get(i).toString() }
        }
        MasterParam.entries.forEach { p["master.${it.key}"] = e.master.get(it).toString() }
        MasterSection.entries.forEach { p["master.${it.name.lowercase()}.on"] = e.master.isOn(it).toString() }
        p["master.bypass"] = e.master.bypass.toString()

        val files = LinkedHashMap<String, ByteArray>()
        for (pad in 0 until SamplerEngine.PADS) sampler.sample(pad)?.let { d ->
            files["sampler/pad$pad.wav"] = ByteArrayOutputStream().also { WavWriter.writeMonoFloat(it, d, sampler.sampleRate) }.toByteArray()
        }
        val userClips = ArrayList<LoopClip>()
        for (lane in e.looper.lanes) {
            val k = "looper.l${lane.index}"
            val c = lane.clip
            p["$k.clip"] = c?.id ?: ""
            p["$k.beats"] = lane.beats.toString()
            p["$k.on"] = lane.on.toString()
            p["$k.level"] = lane.level.toString(); p["$k.pan"] = lane.pan.toString(); p["$k.filter"] = lane.filter.toString()
            p["$k.speed"] = lane.speed.toString(); p["$k.grid"] = lane.grid.toString(); p["$k.shift"] = lane.shift.toString()
            p["$k.tape"] = lane.tape.toString()
            if (c != null && !c.builtIn && userClips.none { it.id == c.id }) userClips.add(c)
        }
        userClips.forEachIndexed { n, c ->
            p["loop.$n.id"] = c.id; p["loop.$n.name"] = c.name; p["loop.$n.beats"] = c.defaultBeats.toString()
            files["loops/$n.wav"] = ByteArrayOutputStream().also { WavWriter.writeMonoFloat(it, c.data, e.looper.sampleRate) }.toByteArray()
        }
        p["loop.count"] = userClips.size.toString()

        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry(PROPS))
            ByteArrayOutputStream().also { p.store(it, "VTLO 3O3 project") }.toByteArray().let(z::write)
            z.closeEntry()
            for ((name, bytes) in files) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() }
        }
    }

    private fun writeBass(p: Properties, a: AcidEngine, k: String) {
        p["$k.patterns"] = a.bank.serialize()
        p["$k.selected"] = a.selectedPattern.toString()
        p["$k.chain"] = a.chain.toString()
        p["$k.motion"] = a.motion.serialize()
        p["$k.motion.on"] = a.motion.on.toString()
        Param.entries.forEach { p["$k.${it.key}"] = a.get(it).toString() }
    }

    private fun writeDrums(p: Properties, d: DrumEngine, k: String) {
        p["$k.patterns"] = d.bank.serialize()
        p["$k.selected"] = d.selectedPattern.toString()
        DrumParam.entries.forEach { p["$k.${it.key}"] = d.get(it).toString() }
        d.loop?.let { p["$k.loop"] = it.serialize(); p["$k.loop.on"] = d.loopOn.toString() }
        for (t in 0 until Kit.TRACKS) {
            TrackParam.entries.forEach { p["$k.t$t.${it.key}"] = d.get(t, it).toString() }
            p["$k.t$t.kit"] = d.kit(t).name
            p["$k.t$t.sample"] = d.sampleName(t)
            p["$k.t$t.mute"] = d.isMuted(t).toString()
        }
    }

    // ─── Read ────────────────────────────────────────────

    /** Opens a project: the studio is blanked, then everything in the file is applied. False if it is not a project. */
    fun read(e: StudioEngine, input: InputStream): Boolean {
        val files = HashMap<String, ByteArray>()
        ZipInputStream(input).use { z ->
            while (true) {
                val entry = z.nextEntry ?: break
                files[entry.name] = z.readBytes()
            }
        }
        val raw = files[PROPS] ?: return false
        val p = Properties().also { it.load(raw.inputStream()) }
        blank(e)
        for ((i, a) in listOf(e.bass, e.bass2, e.wobble, e.vox).withIndex()) readBass(p, a, PART_KEYS[i])
        readDrums(p, e.drums, "drums")
        readDrums(p, e.drums2, "drums2")
        val s = e.sampler
        p.getProperty("sampler.patterns")?.let { s.bank.deserialize(it) }
        SamplerParam.entries.forEach { s.set(it, f(p, "sampler.${it.key}", it.default)) }
        for (pad in 0 until SamplerEngine.PADS) {
            PadParam.entries.forEach { s.set(pad, it, f(p, "sampler.p$pad.${it.key}", it.default)) }
            s.setMuted(pad, p.getProperty("sampler.p$pad.mute").toBoolean())
            s.padNames[pad] = p.getProperty("sampler.p$pad.name", "")
            files["sampler/pad$pad.wav"]?.let { b -> runCatching {
                val w = WavReader.read(b.inputStream())
                s.setSample(pad, Resampler.resample(w.data, w.sampleRate, s.sampleRate))
            } }
        }
        s.selectedPattern = (p.getProperty("sampler.selected")?.toIntOrNull() ?: 0).coerceIn(0, StepPatternBank.PATTERNS - 1)
        e.parts.forEachIndexed { i, part ->
            part.on = (p.getProperty("part.${PART_KEYS[i]}") ?: "true").toBoolean()
            p.getProperty("pads.${PART_KEYS[i]}")?.let(part.loop::load)
        }
        e.click = p.getProperty("click").toBoolean()
        e.fx.effects.forEach { fx ->
            fx.params.forEachIndexed { i, param -> fx.set(i, f(p, "fx.${fx.id.key}.${param.key}", param.default)) }
            fx.on = p.getProperty("fx.${fx.id.key}.on").toBoolean()
            fx.sync = fx.syncable && p.getProperty("fx.${fx.id.key}.sync").toBoolean()
            fx.setDivision(f(p, "fx.${fx.id.key}.div", 0.5f))
        }
        MasterParam.entries.forEach { e.master.set(it, f(p, "master.${it.key}", it.default)) }
        MasterSection.entries.forEach { e.master.setOn(it, p.getProperty("master.${it.name.lowercase()}.on")?.toBoolean() ?: true) }
        e.master.bypass = p.getProperty("master.bypass").toBoolean()

        val lib = e.looper.library
        for (n in 0 until (p.getProperty("loop.count")?.toIntOrNull() ?: 0)) {
            val id = p.getProperty("loop.$n.id") ?: continue
            val bytes = files["loops/$n.wav"] ?: continue
            if (lib.byId(id) != null) continue
            runCatching {
                val w = WavReader.read(bytes.inputStream())
                lib.add(LoopClip(id, p.getProperty("loop.$n.name", "Loop"), "MY LOOPS", Resampler.resample(w.data, w.sampleRate, lib.sampleRate), f(p, "loop.$n.beats", 4f), false))
            }
        }
        for (lane in e.looper.lanes) {
            val k = "looper.l${lane.index}"
            lane.set(lib.byId(p.getProperty("$k.clip")), f(p, "$k.beats", 4f))
            lane.level = f(p, "$k.level", 0.8f); lane.pan = f(p, "$k.pan", 0.5f); lane.filter = f(p, "$k.filter", 0.5f)
            lane.speed = (p.getProperty("$k.speed")?.toIntOrNull() ?: 1).coerceIn(0, 2)
            lane.grid = (p.getProperty("$k.grid")?.toIntOrNull() ?: 1).coerceIn(0, 2)
            lane.shift = (p.getProperty("$k.shift")?.toIntOrNull() ?: 0).coerceIn(0, 127)
            lane.tape = p.getProperty("$k.tape").toBoolean()
            lane.on = p.getProperty("$k.on").toBoolean() && lane.clip != null
        }
        return true
    }

    private fun f(p: Properties, key: String, default: Float) = p.getProperty(key)?.toFloatOrNull() ?: default

    private fun readBass(p: Properties, a: AcidEngine, k: String) {
        val data = p.getProperty("$k.patterns") ?: return
        if (!a.bank.deserialize(data)) return
        Param.entries.forEach { a.set(it, f(p, "$k.${it.key}", a.defaultOf(it))) }
        a.selectedPattern = (p.getProperty("$k.selected")?.toIntOrNull() ?: 0).coerceIn(0, PatternBank.PATTERNS - 1)
        a.chain = (p.getProperty("$k.chain")?.toIntOrNull() ?: 1).coerceIn(1, 8)
        p.getProperty("$k.motion")?.let(a.motion::deserialize)
        a.motion.on = p.getProperty("$k.motion.on").toBoolean()
    }

    private fun readDrums(p: Properties, d: DrumEngine, k: String) {
        val data = p.getProperty("$k.patterns") ?: return
        if (!d.bank.deserialize(data)) return
        DrumParam.entries.forEach { d.set(it, f(p, "$k.${it.key}", it.default)) }
        for (t in 0 until Kit.TRACKS) {
            TrackParam.entries.forEach { d.set(t, it, f(p, "$k.t$t.${it.key}", it.default)) }
            val kit = Kit.named(p.getProperty("$k.t$t.kit")) ?: d.kit(t)
            val sample = kit.samples.indexOf(p.getProperty("$k.t$t.sample"))
            if (sample >= 0) d.setSound(t, kit, sample) else d.setKit(t, kit)
            d.setMuted(t, p.getProperty("$k.t$t.mute").toBoolean())
        }
        d.selectedPattern = (p.getProperty("$k.selected")?.toIntOrNull() ?: 0).coerceIn(0, StepPatternBank.PATTERNS - 1)
        d.loop = p.getProperty("$k.loop")?.let(DrumLoop::parse)
        d.loopOn = d.loop != null && p.getProperty("$k.loop.on").toBoolean()
    }
}
