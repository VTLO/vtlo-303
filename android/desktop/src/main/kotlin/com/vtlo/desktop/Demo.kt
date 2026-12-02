package com.vtlo.desktop

import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.Presets
import com.vtlo.drums.dsp.DrumPresets
import com.vtlo.drums.dsp.Kit

/** Content for the screenshots: the studio itself always starts blank, so a demo fills it in. */
object Demo {
    fun load(studio: Studio) {
        Presets.all.forEachIndexed { i, p -> Presets.load(studio.bass.bank, i, p) }
        studio.bass.set(Param.TEMPO, Param.bpmToNorm(Presets.all[0].bpm.toFloat()))
        DrumPresets.all.forEachIndexed { i, p -> DrumPresets.load(studio.drums.bank, i, p) }
        for (t in 0 until Kit.TRACKS) studio.drums.setKit(t, DrumPresets.all[0].kit)
        DrumPresets.hard.forEachIndexed { i, p -> DrumPresets.load(studio.drums2.bank, i, p) }
        for (t in 0 until Kit.TRACKS) studio.drums2.setKit(t, DrumPresets.hard[0].kit)
        // Sampler pads from the kits, as an example.
        val seeds = listOf(Kit.TR808 to "Kick", Kit.TR909 to "Snare", Kit.TR808 to "Clap", Kit.TR909 to "Rimshot",
            Kit.TR606 to "Low Tom", Kit.TR808 to "Closed Hat", Kit.TR909 to "Open Hat", Kit.TR606 to "Cymbal")
        val samples = studio.drumSamplesFor(studio.sampleRate)
        seeds.forEachIndexed { pad, (kit, name) ->
            studio.sampler.setSample(pad, samples.get(kit, kit.samples.indexOf(name)))
            studio.sampler.padNames[pad] = "${kit.label} $name"
        }
        val lib = studio.engine.looper.library
        val lanes = studio.engine.looper.lanes
        lanes[0].set(lib.byId("lib:Amen Break")); lanes[0].on = true
        lanes[1].set(lib.byId("lib:DnB Roller")); lanes[1].on = true; lanes[1].level = 0.6f
        lanes[2].set(lib.byId("lib:Arovane Beat C")); lanes[2].on = true; lanes[2].tape = true; lanes[2].filter = 0.3f; lanes[2].level = 0.5f
        lanes[3].set(lib.byId("lib:Percussion 1")); lanes[3].level = 0.7f
    }
}
