package com.vtlo.desktop.ui

import com.vtlo.core.audio.WavWriter
import com.vtlo.core.seq.StepPatternBank
import com.vtlo.drums.dsp.DrumEngine
import com.vtlo.drums.dsp.DrumGroove
import com.vtlo.drums.dsp.DrumLoop
import com.vtlo.drums.dsp.DrumParam
import com.vtlo.drums.dsp.DrumPresets
import com.vtlo.drums.dsp.Kit
import com.vtlo.drums.dsp.TrackParam
import kotlin.math.roundToInt

/** The drum machine page: kits, track and master knobs, the 8×16 grid. */
class DrumScreen(host: Host) : Screen(host) {
    /** The two drum layers, A and B, share this one page; the pads in the header switch between them. */
    private val engines = listOf(host.studio.drums, host.studio.drums2)
    var layer = 0
        private set

    /** The index of the studio part the page plays now (drums 1 or drums 2). */
    val partIndex: Int get() = 4 + layer
    private val engine get() = engines[layer]
    private val kits = Kit.entries
    private val bank: StepPatternBank get() = engine.bank
    private val pattern get() = engine.selectedPattern

    private val selected = IntArray(2)
    private var selectedTrack: Int
        get() = selected[layer]
        set(v) { selected[layer] = v }
    private var clipboard: IntArray? = null
    private var undo: IntArray? = null
    private var lastStep = -2
    private var frameCount = 0
    private val seenHits = IntArray(Kit.TRACKS) { engine.hits.get(it) }
    private val layerPads = ArrayList<Pad>()
    private lateinit var kitBox: Dropdown
    private lateinit var kitAll: Dropdown
    private lateinit var soundBox: Dropdown
    private val litUntil = LongArray(Kit.TRACKS)

    private val master = HashMap<DrumParam, Knob>()
    private val trackKnobs = HashMap<TrackParam, Knob>()
    private lateinit var lengthKnob: Knob
    private lateinit var loopPad: Pad
    private lateinit var loopRec: Pad
    private lateinit var loopLength: Pad
    private val takeSteps = intArrayOf(DrumLoop.LENGTHS[1], DrumLoop.LENGTHS[1])
    private val mutes = ArrayList<Pad>()
    private val names = ArrayList<TrackPad>()
    private val cells = Array(Kit.TRACKS) { ArrayList<GridStep>() }
    private val patternPads = ArrayList<Pad>()
    private lateinit var bankPad: Pad
    private lateinit var run: Pad
    private lateinit var ruler: Ruler

    init {
        val t = TOP
        add(TextBox({ "VTLO DRUMS" }, 22f, Colors.panelText), 16f, t + 4, 300f, 28f)
        add(TextBox({ "COMPUTER CONTROLLED  ·  RHYTHM" }, 10f, Colors.red), 16f, t + 32, 320f, 14f)
        // Two layers share the page: A and B play together, each with its own sequencer, kits and pads.
        for (i in 0..1) layerPads.add(add(Pad("LAYER ${"AB"[i]}", led = true, dark = false, hint = "Drum layer ${"AB"[i]}: its own patterns, sounds and pads (the mix strip has D1 and D2)") { setLayer(i) },
            350f + i * 62f, t + 6, 58f, 46f))
        kitAll = add(Dropdown("ALL TRACKS", { val k0 = engine.kit(0); if ((1 until Kit.TRACKS).all { engine.kit(it) == k0 }) k0.title else "Mixed kits" }, "Put one kit on all eight tracks") { openKits(it, all = true) }, 480f, t + 6, 120f, 46f)
        add(BpmDisplay { DrumParam.normToBpm(engine.get(DrumParam.TEMPO)).roundToInt() }, 744f, t + 8, 90f, 40f)
        run = add(Pad("RUN", led = true, hint = "Start/stop all instruments (Space)") { host.toggleTransport() }, 842f, t + 6, 150f, 46f)

        // The layer's loop slot: record what it plays, then keep it running under new beats.
        loopPad = add(Pad("LOOP", led = true, dark = false, hint = "Play this layer's recorded loop beside the pattern") {
            if (engine.loop == null) host.toast("Nothing recorded yet: press REC")
            else engine.loopOn = !engine.loopOn
            refreshLoop()
        }, 606f, t + 6, 65f, 22f)
        loopRec = add(Pad("REC", led = true, hint = "Record what this layer plays (pattern, pads and loop) for one loop") {
            if (engine.loopRecording > 0) engine.cancelLoopRecording()
            else {
                engine.recordLoop(takeSteps[layer])
                if (!host.playing) host.toggleTransport()
            }
            refreshLoop()
        }, 673f, t + 6, 65f, 22f)
        loopLength = add(Pad("8 STEPS", dark = false, hint = "Length of the next take: 4 or 8 steps") {
            takeSteps[layer] = if (takeSteps[layer] == 4) 8 else 4
            refreshLoop()
        }, 606f, t + 30, 65f, 22f)
        add(Pad("CLEAR", dark = false, hint = "Erase this layer's loop") {
            engine.clearLoop()
            refreshLoop()
        }, 673f, t + 30, 65f, 22f)

        val y1 = t + 60
        add(PanelBox { "TRACK · ${engine.sampleName(selectedTrack)} · ${engine.kit(selectedTrack).label}" }, 8f, y1, 396f, 140f)
        val tk = listOf<Triple<TrackParam, String, (Float) -> String>>(
            Triple(TrackParam.LEVEL, "LEVEL", ::pct),
            Triple(TrackParam.TUNE, "TUNE") { v -> val st = ((v - 0.5f) * 24f).roundToInt(); (if (st > 0) "+" else "") + st },
            Triple(TrackParam.DECAY, "DECAY") { v -> if (v >= 0.99f) "FULL" else "${(30 * Math.pow(10.0, v * 2.0)).roundToInt()}ms" },
            Triple(TrackParam.PAN, "PAN") { v -> val p = ((v - 0.5f) * 200).roundToInt(); if (p < 0) "L${-p}" else if (p > 0) "R$p" else "C" },
        )
        tk.forEachIndexed { i, (p, l, f) ->
            trackKnobs[p] = add(Knob(l, p.default, f, { v -> engine.set(selectedTrack, p, v) }), 14f + i * 66f, y1 + 22, 66f, 114f)
        }
        // The sound on the selected track: any sample of any kit, like picking a sample for a pad of a drum rack.
        kitBox = add(Dropdown("KIT", { engine.kit(selectedTrack).title }, "The kit this track takes its sound from") { openKits(it, all = false) }, 284f, y1 + 32, 112f, 46f)
        soundBox = add(Dropdown("SOUND", { engine.sampleName(selectedTrack) }, "The sound: every kit has kicks, snares, hats, toms and more") { openSounds(it) }, 284f, y1 + 84f, 112f, 46f)

        add(PanelBox { "MASTER · TEMPO" }, 412f, y1, 580f, 140f)
        val mk = listOf<Triple<DrumParam, String, (Float) -> String>>(
            Triple(DrumParam.ACCENT, "ACCENT", ::pct),
            Triple(DrumParam.DRIVE, "DRIVE", ::pct),
            Triple(DrumParam.DELAY, "DELAY", ::pct),
            Triple(DrumParam.DELAY_FEEDBACK, "FEEDBACK", ::pct),
            Triple(DrumParam.REVERB, "REVERB", ::pct),
            Triple(DrumParam.VOLUME, "VOLUME", ::pct),
            Triple(DrumParam.TEMPO, "TEMPO") { v -> "${DrumParam.normToBpm(v).roundToInt()}" },
            Triple(DrumParam.SWING, "SWING") { v -> "${50 + (v * 20).roundToInt()}%" },
        )
        mk.forEachIndexed { i, (p, l, f) ->
            master[p] = add(Knob(l, p.default, f, { v -> engine.set(p, v) }), 418f + i * 63.8f, y1 + 22, 63.8f, 114f)
        }
        lengthKnob = add(Knob("LENGTH", 1f, { v -> "${lengthFrom(v)}" }, { v ->
            bank.setLength(pattern, lengthFrom(v)); refreshSteps()
        }, detents = StepPatternBank.STEPS), 418f + 8 * 63.8f, y1 + 22, 63.8f, 114f)

        val y2 = t + 208
        add(PanelBox { "SEQUENCER · LAYER ${"AB"[layer]} · PATTERN ${patternLabel(pattern)}" }, 8f, y2, 984f, 282f)
        val gx = 152f
        val cw = (984f - gx) / 16
        ruler = add(Ruler({ if (host.playing && engine.playingPattern == pattern) engine.currentStep else -1 }, { bank.length(pattern) }),
            gx, y2 + 22, cw * 16, 14f)
        for (tr in 0 until Kit.TRACKS) {
            val ry = y2 + 40 + tr * 29.5f
            mutes.add(add(Pad("M", hint = "Mute this track") { engine.setMuted(tr, !engine.isMuted(tr)); refreshTracks() }, 16f, ry, 50f, 29.5f))
            names.add(add(TrackPad { selectedTrack = tr; engine.trigger(tr, false); refreshTracks() }, 68f, ry, 80f, 29.5f))
            for (s in 0 until StepPatternBank.STEPS) {
                cells[tr].add(add(GridStep(s, { engine.sampleName(tr) }, {
                    bank.toggle(pattern, tr, s)
                    if (!host.playing && bank.isOn(pattern, tr, s)) engine.trigger(tr, bank.isAccent(pattern, tr, s))
                    refreshSteps()
                }, {
                    bank.toggleAccent(pattern, tr, s)
                    if (!host.playing && bank.isOn(pattern, tr, s)) engine.trigger(tr, bank.isAccent(pattern, tr, s))
                    refreshSteps()
                }), gx + s * cw, ry, cw, 29.5f))
            }
        }

        val y3 = t + 498
        add(PanelBox { "PATTERN" }, 8f, y3, 470f, 78f)
        bankPad = add(Pad("BANK A", dark = false) { selectPattern((pattern + 8) % StepPatternBank.PATTERNS) }, 14f, y3 + 24, 51f, 48f)
        for (i in 0 until 8) {
            patternPads.add(add(Pad("${i + 1}", led = true, dark = false) { selectPattern((pattern / 8) * 8 + i) },
                14f + (i + 1) * 51f, y3 + 24, 51f, 48f))
        }
        add(PanelBox { "UTILITY" }, 486f, y3, 506f, 78f)
        lateinit var presetPad: Pad
        lateinit var brainPad: Pad
        val utils = listOf(
            Pad("PRESET") { presetMenu(presetPad) }.also { presetPad = it },
            Pad("RANDOM") { modify { DrumPresets.randomize(bank, pattern) } },
            Pad("CLEAR") { modify { bank.clear(pattern) } },
            Pad("UNDO") { restoreUndo() },
            Pad("COPY") { clipboard = bank.snapshot(pattern); host.toast("Pattern ${patternLabel(pattern)} copied") },
            Pad("PASTE") { clipboard?.let { c -> modify { bank.restore(pattern, c) } } ?: host.toast("Nothing copied yet") },
            Pad("PANIC", hint = "Stop all sound (Esc)") { host.studio.engine.panic() },
            Pad("EXPORT", hint = "Export four loops of this pattern as WAV") { export() },
            Pad("BRAIN", hint = "Groove variations: GHOST, FILL, THIN") { brainMenu(brainPad) }.also { brainPad = it },
        )
        utils.forEachIndexed { i, p -> add(p, 492f + i * 55f, y3 + 24, 55f, 48f) }
    }

    fun selectLayer(i: Int) = setLayer(i)

    private fun setLayer(i: Int) {
        if (i == layer) return
        layer = i
        for (t in 0 until Kit.TRACKS) seenHits[t] = engine.hits.get(t)
        undo = null
        lastStep = -2
        refresh()
        host.layerChanged()
    }

    private fun openKits(anchor: Widget, all: Boolean) {
        host.popup(kits.map { "${it.title}  ·  ${it.samples.size} sounds" }, anchor.x, anchor.y + anchor.h) { i ->
            if (all) for (tr in 0 until Kit.TRACKS) engine.setKit(tr, kits[i])
            else engine.setSound(selectedTrack, kits[i], kits[i].defaultSample(selectedTrack).coerceAtMost(kits[i].samples.size - 1))
            refreshTracks()
            if (!host.playing) engine.trigger(selectedTrack, false)
        }
    }

    private fun openSounds(anchor: Widget) {
        val kit = engine.kit(selectedTrack)
        host.popup(kit.samples, anchor.x, anchor.y + anchor.h) { i ->
            engine.setSound(selectedTrack, kit, i)
            refreshTracks()
            engine.trigger(selectedTrack, false)
        }
    }

    private fun lengthFrom(v: Float) = 1 + (v * (StepPatternBank.STEPS - 1)).roundToInt()

    private fun selectPattern(p: Int) {
        engine.selectedPattern = p
        refresh()
    }

    private inline fun modify(f: () -> Unit) {
        undo = bank.snapshot(pattern)
        f()
        refresh()
    }

    private fun restoreUndo() {
        val u = undo ?: return host.toast("Nothing to undo")
        undo = bank.snapshot(pattern)
        bank.restore(pattern, u)
        refresh()
    }

    /** Groove variations around the kick and snare. UNDO brings the pattern back. */
    private fun brainMenu(anchor: Pad) {
        val items = listOf("GHOST  ·  quiet hits between the hits", "FILL  ·  roll the last four steps", "THIN  ·  open the groove up")
        host.popup(items, anchor.x, anchor.y + anchor.h) { i ->
            modify {
                when (i) {
                    0 -> DrumGroove.ghost(bank, pattern)
                    1 -> DrumGroove.fill(bank, pattern)
                    else -> DrumGroove.thin(bank, pattern)
                }
            }
        }
    }

    private fun presetMenu(anchor: Pad) {
        val presets = DrumPresets.forMachine(layer + 1)
        host.popup(presets.map { "${it.name}  ·  ${it.kit.title}  ·  ${it.bpm} BPM" }, anchor.x, anchor.y - presets.size * 30f) { i ->
            val p = presets[i]
            modify {
                DrumPresets.load(bank, pattern, p)
                for (tr in 0 until Kit.TRACKS) engine.setKit(tr, p.kit)
                engine.set(DrumParam.TEMPO, DrumParam.bpmToNorm(p.bpm.toFloat()))
            }
        }
    }

    private fun export() {
        val params = DrumParam.entries.associateWith { engine.get(it) }
        val trackParams = Array(Kit.TRACKS) { tr -> TrackParam.entries.associateWith { engine.get(tr, it) } }
        val sounds = Array(Kit.TRACKS) { engine.kit(it) to engine.sample(it) }
        val muted = BooleanArray(Kit.TRACKS) { engine.isMuted(it) }
        val rows = bank.snapshot(pattern)
        val loop = engine.loop
        val loopOn = engine.loopOn
        val studio = host.studio
        host.saveWav("vtlo-drums-${"ab"[layer]}-pattern-${patternLabel(pattern)}.wav") { out ->
            val rate = 48000
            val e = DrumEngine(rate, studio.drumSamplesFor(rate))
            params.forEach { (p, v) -> e.set(p, v) }
            for (tr in 0 until Kit.TRACKS) {
                trackParams[tr].forEach { (p, v) -> e.set(tr, p, v) }
                e.setSound(tr, sounds[tr].first, sounds[tr].second); e.setMuted(tr, muted[tr])
            }
            e.bank.restore(0, rows)
            e.loop = loop
            e.loopOn = loopOn
            val step = 60.0 / DrumParam.normToBpm(e.get(DrumParam.TEMPO)) / 4.0
            WavWriter.render(out, e, rate, (4 * rows[0] * step * rate).toInt(), rate * 2)
        }
    }

    override fun refresh() {
        DrumParam.entries.forEach { p -> master[p]?.set(engine.get(p)) }
        layerPads.forEachIndexed { i, b -> b.active = i == layer }
        bankPad.text = if (pattern < 8) "BANK A" else "BANK B"
        patternPads.forEachIndexed { i, b -> b.active = pattern % 8 == i }
        lengthKnob.set((bank.length(pattern) - 1f) / (StepPatternBank.STEPS - 1))
        run.active = host.playing
        run.text = if (host.playing) "STOP" else "RUN"
        refreshTracks()
        refreshLoop()
    }

    private fun refreshLoop() {
        val at = engine.loopStep
        val l = engine.loop
        loopPad.active = engine.loopOn
        loopPad.text = if (engine.loopOn && l != null && host.playing && at >= 0) "LOOP ${at + 1}/${l.steps}" else "LOOP"
        val wanted = engine.loopRecording
        val step = engine.loopRecordStep
        loopRec.active = wanted > 0
        loopRec.text = if (wanted == 0) "REC" else if (step < 0) "WAIT" else "REC ${step + 1}/$wanted"
        loopLength.text = "${takeSteps[layer]} STEPS"
    }

    private fun refreshTracks() {
        for (tr in 0 until Kit.TRACKS) {
            val kit = engine.kit(tr)
            names[tr].apply { name = engine.sampleName(tr); tag = kit.label; selected = tr == selectedTrack }
            mutes[tr].apply { active = engine.isMuted(tr); text = if (active) "MUTE" else "M" }
        }
        TrackParam.entries.forEach { p -> trackKnobs[p]?.set(engine.get(selectedTrack, p)) }
        layerPads.forEachIndexed { i, b -> b.active = i == layer }
        refreshSteps()
    }

    private fun refreshSteps() {
        val len = bank.length(pattern)
        val cur = if (host.playing && engine.playingPattern == pattern) engine.currentStep else -1
        for (tr in 0 until Kit.TRACKS) for (s in cells[tr].indices) cells[tr][s].apply {
            on = bank.isOn(pattern, tr, s)
            accent = bank.isAccent(pattern, tr, s)
            inLength = s < len
            playing = s == cur
        }
    }

    override fun onFrame(playing: Boolean) {
        refreshLoop()
        val step = if (playing && engine.playingPattern == pattern) engine.currentStep else -1
        if (step != lastStep) {
            lastStep = step
            for (tr in 0 until Kit.TRACKS) cells[tr].forEachIndexed { s, c -> c.playing = s == step }
        }
        val now = System.currentTimeMillis()
        for (tr in 0 until Kit.TRACKS) {
            val h = engine.hits.get(tr)
            if (h != seenHits[tr]) {
                seenHits[tr] = h; litUntil[tr] = now + 90
            }
            names[tr].lit = now < litUntil[tr]
        }
        if (++frameCount % 15 == 0) {
            val queued = playing && engine.playingPattern != pattern
            val blink = (frameCount / 15) % 2 == 0
            patternPads.forEachIndexed { i, b -> b.active = pattern % 8 == i && (!queued || blink) }
        }
    }
}
