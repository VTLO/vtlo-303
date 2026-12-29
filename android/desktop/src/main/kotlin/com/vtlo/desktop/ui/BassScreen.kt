package com.vtlo.desktop.ui

import com.vtlo.acid303.dsp.MotionLoop
import com.vtlo.acid303.dsp.Param
import com.vtlo.acid303.dsp.PatternBank
import com.vtlo.acid303.dsp.PatternBrain
import com.vtlo.acid303.dsp.Presets
import com.vtlo.acid303.dsp.WavExporter
import com.vtlo.acid303.dsp.WobbleVoice
import com.vtlo.desktop.Recorder
import com.vtlo.vox.VoxCapture
import com.vtlo.vox.VoxSession
import java.awt.event.KeyEvent
import javax.swing.Timer
import kotlin.math.roundToInt

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
fun noteName(midi: Int) = NOTE_NAMES[midi % 12] + (midi / 12 - 1)
fun pct(v: Float) = "${(v * 100).roundToInt()}"
fun patternLabel(p: Int) = "${if (p < 8) 'A' else 'B'}${p % 8 + 1}"

/**
 * The TB-303 pages (1 and 2) and the wobble synth page (3): the same step sequencer, keyboard and utilities,
 * with the wobble page's voice panel swapped for round oscillator shapes and a tempo-synced filter LFO.
 * Same controls and behaviour as the Android landscape layout.
 */
class BassScreen(host: Host, private val number: Int = 1) : Screen(host) {
    private val vox = number == 4
    private val wobble = number == 3 || vox
    private val engine = when (number) { 1 -> host.studio.bass; 2 -> host.studio.bass2; 3 -> host.studio.wobble; else -> host.studio.vox }

    // The voice synth: the microphone, and the session that records a phrase and turns it into the melody.
    private val recorder = if (vox) Recorder(host.studio.sampleRate) else null
    private val session: VoxSession? = if (vox) VoxSession(host.studio.engine, object : VoxCapture {
        override val sampleRate get() = recorder!!.sampleRate
        override fun start() = recorder!!.start()
        override fun stop() = recorder!!.stop()
        override val level get() = recorder!!.level
        override val frames get() = recorder!!.frames
        override fun recent(count: Int) = recorder!!.recent(count)
    }) { host.toggleTransport() } else null
    private var voxRec: Pad? = null
    private var voxBars: Pad? = null
    private var lastVoxState = VoxSession.State.IDLE
    private val bank: PatternBank get() = engine.bank
    private val pattern get() = engine.selectedPattern

    private var selectedStep = 0
    private var clipboard: IntArray? = null
    private var undo: IntArray? = null
    private var lastStep = -2
    private val held = HashSet<Int>()
    private var frameCount = 0

    private val knobs = HashMap<Param, Knob>()
    private lateinit var motionPad: Pad
    private lateinit var motionRec: Pad
    private lateinit var motionSteps: Pad
    private val steps = ArrayList<NoteStep>()
    private val patternPads = ArrayList<Pad>()
    private lateinit var bankPad: Pad
    private lateinit var run: Pad
    private lateinit var wave: Pad
    private lateinit var lfoPad: Pad
    private lateinit var gatePad: Pad
    private lateinit var accentPad: Pad
    private lateinit var slidePad: Pad
    private lateinit var keys: Keys
    private lateinit var lengthKnob: Knob
    private val previewOff = Timer(180) { if (!host.playing) engine.previewNoteOff() }.apply { isRepeats = false }

    init {
        val t = TOP
        add(TextBox({ if (vox) "VTLO VOXSYNTH" else if (wobble) "VTLO WOBBLE" else "VTLO 3O3" }, 22f, Colors.panelText), 16f, t + 4, 300f, 28f)
        add(TextBox({ if (vox) "VOICE TO SYNTH  ·  SING A PHRASE, GET THE MELODY" else if (wobble) "ROUND WAVES  ·  WOBBLE FILTER" else "COMPUTER CONTROLLED  ·  BASS LINE" + if (number > 1) " $number" else "" }, 10f, Colors.red), 16f, t + 32, 320f, 14f)
        add(BpmDisplay { Param.normToBpm(engine.get(Param.TEMPO)).roundToInt() }, 740f, t + 8, 90f, 40f)
        run = add(Pad("RUN", led = true, hint = "Start/stop all instruments (Space)") { host.toggleTransport() }, 840f, t + 6, 150f, 46f)

        // Knob automation: record what the knobs do over a 4 or 8 step loop.
        val motion = engine.motion
        motionPad = add(Pad("MOTION", led = true, dark = false, hint = "Knob automation on or off: recorded knobs move on their own") {
            motion.on = !motion.on
            refreshMotion()
        }, 350f, t + 6, 100f, 46f)
        motionRec = add(Pad("REC", led = true, hint = "Record: hold and turn any knob while the loop goes round; press again to finish") {
            if (motion.recording) motion.recording = false
            else {
                motion.on = true
                motion.recording = true
                if (!host.playing) host.toggleTransport()
            }
            refreshMotion()
        }, 454f, t + 6, 96f, 46f)
        motionSteps = add(Pad("4 STEPS", dark = false, hint = "Length of the knob loop: 4 or 8 steps") {
            motion.steps = if (motion.steps == 4) 8 else 4
            refreshMotion()
        }, 554f, t + 6, 90f, 46f)
        add(Pad("CLEAR", dark = false, hint = "Erase the recorded knob movements") {
            motion.clear()
            refreshMotion()
        }, 648f, t + 6, 70f, 46f)

        // Voice
        val y1 = t + 60
        add(PanelBox { if (vox) "SYNTH" else "VOICE" }, 8f, y1, 480f, 150f)
        if (wobble) {
            wave = add(Pad("SINE", led = true, dark = false, hint = "Oscillator: sine, triangle, rounded square, rounded saw") {
                cycle(Param.SHAPE, WobbleVoice.SHAPES.size)
            }, 16f, y1 + 24, 60f, 56f)
            lfoPad = add(Pad("SINE", led = true, dark = false, hint = "Wobble LFO shape: sine, triangle, square, saw down, saw up") {
                cycle(Param.WOB_SHAPE, WobbleVoice.LFO_SHAPES.size)
            }, 16f, y1 + 86, 60f, 56f)
        } else {
            wave = add(Pad("SAW", led = true, dark = false, hint = "Waveform: saw or square") {
                engine.set(Param.WAVEFORM, if (engine.get(Param.WAVEFORM) < 0.5f) 1f else 0f)
                refresh()
            }, 16f, y1 + 46, 60f, 60f)
        }
        val voice = if (wobble) listOf(
            Triple(Param.CUTOFF, "CUT OFF", ::pct),
            Triple(Param.RESONANCE, "RESO", ::pct),
            Triple(Param.WOB_RATE, "RATE") { v -> WobbleVoice.RATE_LABELS[(v * (WobbleVoice.RATE_LABELS.size - 1)).roundToInt()] },
            Triple(Param.WOB_DEPTH, "DEPTH", ::pct),
            Triple(Param.SUB, "SUB", ::pct),
            Triple(Param.GLIDE, "GLIDE") { v -> "${(4 + v * 450).roundToInt()}ms" },
        ) else listOf<Triple<Param, String, (Float) -> String>>(
            Triple(Param.TUNE, "TUNING") { v -> val st = (v - 0.5f) * 24f; (if (st >= 0) "+" else "") + "%.1f".format(st) },
            Triple(Param.CUTOFF, "CUT OFF", ::pct),
            Triple(Param.RESONANCE, "RESO", ::pct),
            Triple(Param.ENV_MOD, "ENV MOD", ::pct),
            Triple(Param.DECAY, "DECAY") { v -> "${(200 * Math.pow(10.0, v.toDouble())).roundToInt()}ms" },
            Triple(Param.ACCENT, "ACCENT", ::pct),
        )
        voice.forEachIndexed { i, (p, l, f) -> add(knob(p, l, f, if (p == Param.WOB_RATE) WobbleVoice.RATE_LABELS.size else 0), 82f + i * 67f, y1 + 22, 67f, 124f) }

        add(PanelBox { "EFFECTS · MASTER · TEMPO" }, 496f, y1, 496f, 150f)
        val fx = listOf<Triple<Param, String, (Float) -> String>>(
            Triple(Param.DRIVE, "DRIVE", ::pct),
            Triple(Param.DELAY, "DELAY", ::pct),
            if (wobble) Triple(Param.DECAY, "RELEASE") { v -> "${(20 * Math.pow(60.0, v.toDouble())).roundToInt()}ms" }
            else Triple(Param.DELAY_FEEDBACK, "FEEDBACK", ::pct),
            Triple(Param.REVERB, "REVERB", ::pct),
            Triple(Param.VOLUME, "VOLUME", ::pct),
            Triple(Param.TEMPO, "TEMPO") { v -> "${Param.normToBpm(v).roundToInt()}" },
            Triple(Param.SWING, "SWING") { v -> "${50 + (v * 20).roundToInt()}%" },
        )
        fx.forEachIndexed { i, (p, l, f) -> add(knob(p, l, f), 502f + i * 60.5f, y1 + 22, 60.5f, 124f) }
        lengthKnob = add(Knob("LENGTH", 1f, { v -> "${lengthFrom(v)}" }, { v ->
            bank.setLength(pattern, lengthFrom(v)); refreshSteps()
        }, detents = PatternBank.STEPS), 502f + 7 * 60.5f, y1 + 22, 60.5f, 124f)

        // Steps
        val y2 = t + 218
        add(PanelBox { "SEQUENCER · PATTERN ${patternLabel(pattern)}" }, 8f, y2, 984f, 92f)
        for (i in 0 until PatternBank.STEPS) {
            steps.add(add(NoteStep(i, { selectStep(i) }, { selectedStep = i; editStep { PatternBank.toggleGate(it) } }),
                16f + i * 60.5f, y2 + 22, 60.5f, 66f))
        }

        // Keyboard, step edit, pattern, utility
        // The wobble page spends 126 units of the lower panels on a live view of its filter.
        val scopeH = if (wobble) 126f else 0f
        if (vox) {
            val s = session!!
            add(PanelBox { "VOICE  →  MELODY   ·   ${s.message}" }, 8f, t + 318, 984f, scopeH - 8f)
            voxRec = add(Pad("REC VOICE", led = true, hint = "Record your voice in time with the click: the melody is played back by the synth") { s.toggle() }, 16f, t + 318 + 28f, 118f, 34f)
            voxBars = add(Pad("2 BARS", dark = false, hint = "Length of the phrase: 1, 2 or 4 bars") {
                s.bars = when (s.bars) { 1 -> 2; 2 -> 4; else -> 1 }
                voxBars!!.text = "${s.bars} BAR" + if (s.bars > 1) "S" else ""
            }, 16f, t + 318 + 66f, 118f, 28f)
            add(Meter { recorder!!.level }, 16f, t + 318 + 98f, 118f, 12f)
            add(MelodyView(s, engine) { if (host.playing && engine.currentStep >= 0) engine.playingPattern * 16 + engine.currentStep else -1 },
                144f, t + 318 + 28f, 840f, scopeH - 8f - 36f)
        } else if (wobble) {
            add(PanelBox { "FILTER  ·  24 dB LOW-PASS  ·  WOBBLE" }, 8f, t + 318, 984f, scopeH - 8f)
            add(FilterScope(engine), 16f, t + 318 + 28f, 968f, scopeH - 8f - 36f)
        }
        val y3 = t + 318 + scopeH
        val h3 = 254f - scopeH
        add(PanelBox { "KEYBOARD" }, 8f, y3, 340f, h3)
        keys = add(Keys({ k -> onKey(k) }, { if (!host.playing) engine.previewNoteOff() }), 18f, y3 + 26, 320f, h3 - 36)

        add(PanelBox { "STEP ${selectedStep + 1}" }, 356f, y3, 250f, h3)
        val ch = (h3 - 36) / 3
        val edit = listOf(
            Pad("◀ STEP", hint = "Previous step") { selectStep((selectedStep + 15) % 16) },
            Pad("STEP ▶", hint = "Next step") { selectStep((selectedStep + 1) % 16) },
            Pad("GATE", led = true, hint = "Note or rest") { editStep { PatternBank.toggleGate(it) } }.also { gatePad = it },
            Pad("NOTE −") { transpose(-1) },
            Pad("NOTE +") { transpose(1) },
            Pad("ACCENT", led = true) { editStep { PatternBank.toggleAccent(it) } }.also { accentPad = it },
            Pad("OCT −") { transpose(-12) },
            Pad("OCT +") { transpose(12) },
            Pad("SLIDE", led = true, hint = "Glide into the next step") { editStep { PatternBank.toggleSlide(it) } }.also { slidePad = it },
        )
        edit.forEachIndexed { i, p -> add(p, 364f + (i % 3) * 79f, y3 + 26 + (i / 3) * ch, 79f, ch) }

        add(PanelBox { "PATTERN" }, 614f, y3, 180f, h3)
        bankPad = add(Pad("BANK A", dark = false) { selectPattern((pattern + 8) % PatternBank.PATTERNS) }, 620f, y3 + 26, 56f, ch)
        for (i in 0 until 8) {
            val c = (i + 1) % 3
            val r = (i + 1) / 3
            patternPads.add(add(Pad("${i + 1}", led = true, dark = false) { selectPattern((pattern / 8) * 8 + i) },
                620f + c * 56f, y3 + 26 + r * ch, 56f, ch))
        }

        add(PanelBox { "UTILITY" }, 802f, y3, 190f, h3)
        lateinit var presetPad: Pad
        lateinit var brainPad: Pad
        val utils = listOf(
            Pad("PRESET") { presetMenu(presetPad) }.also { presetPad = it },
            Pad("RANDOM") { modify { if (vox) Presets.randomizeLead(bank, pattern) else if (wobble) Presets.randomizeWobble(bank, pattern) else Presets.randomize(bank, pattern) } },
            Pad("CLEAR") { modify { bank.clear(pattern) } },
            Pad("UNDO") { restoreUndo() },
            Pad("COPY") { clipboard = snapshot(); host.toast("Pattern ${patternLabel(pattern)} copied") },
            Pad("PASTE") { clipboard?.let { c -> modify { restore(c) } } ?: host.toast("Nothing copied yet") },
            Pad("PANIC", hint = "Stop all sound (Esc)") { host.studio.engine.panic() },
            Pad("EXPORT", hint = "Export four loops of this pattern as WAV") { export() },
            Pad("BRAIN", hint = "Evolve this line: MORPH, MUTATE, CONTINUE") { brainMenu(brainPad) }.also { brainPad = it },
        )
        utils.forEachIndexed { i, p -> add(p, 808f + (i % 3) * 60f, y3 + 26 + (i / 3) * ch, 60f, ch) }
    }

    private fun knob(p: Param, label: String, format: (Float) -> String, detents: Int = 0) =
        Knob(label, engine.defaultOf(p), format, { v -> engine.set(p, v) }, detents).also {
            it.onGrab = { held -> if (held) engine.touchKnob(p) else engine.releaseKnob(p) }
            knobs[p] = it
        }

    /** The automation pads, and the recorded knobs moving with their lanes. */
    private fun refreshMotion() {
        val m = engine.motion
        motionPad.active = m.on
        motionRec.active = m.recording
        motionRec.text = if (m.recording && host.playing && m.slot >= 0) "REC ${m.slot / MotionLoop.SLOTS + 1}/${m.steps}" else "REC"
        motionSteps.text = "${m.steps} STEPS"
        knobs.forEach { (p, k) ->
            k.settle()
            k.set(engine.shown(p))
            k.marked = m.has(p)
        }
    }

    /** Steps a stepped parameter (one of [count] values) to its next value. */
    private fun cycle(p: Param, count: Int) {
        val i = (engine.get(p) * (count - 1)).roundToInt()
        engine.set(p, ((i + 1) % count) / (count - 1f))
        refresh()
    }

    private fun lengthFrom(v: Float) = 1 + (v * (PatternBank.STEPS - 1)).roundToInt()

    // ─── Actions ─────────────────────────────────────────────

    private fun selectPattern(p: Int) {
        engine.selectedPattern = p
        refresh()
    }

    private fun selectStep(i: Int) {
        selectedStep = i
        val s = bank.step(pattern, i)
        if (!host.playing && PatternBank.gate(s)) {
            engine.previewNoteOn(PatternBank.note(s), PatternBank.accent(s))
            previewOff.restart()
        }
        refreshSteps()
    }

    private inline fun editStep(f: (Int) -> Int) {
        bank.setStep(pattern, selectedStep, f(bank.step(pattern, selectedStep)))
        refreshSteps()
    }

    private fun transpose(semis: Int) {
        val n = PatternBank.note(bank.step(pattern, selectedStep)) + semis
        if (n !in PatternBank.MIN_NOTE..PatternBank.MAX_NOTE) return
        editStep { PatternBank.withNote(it, n) }
        selectStep(selectedStep)
    }

    private fun keyboardBase(): Int {
        val n = PatternBank.note(bank.step(pattern, selectedStep))
        return ((n / 12) * 12).coerceIn(PatternBank.MIN_NOTE, PatternBank.MAX_NOTE - 12)
    }

    private fun onKey(k: Int) {
        val note = keyboardBase() + k
        var s = PatternBank.withNote(bank.step(pattern, selectedStep), note)
        if (!PatternBank.gate(s)) s = PatternBank.toggleGate(s)
        bank.setStep(pattern, selectedStep, s)
        if (!host.playing) engine.previewNoteOn(note, PatternBank.accent(s))
        refreshSteps()
    }

    private fun snapshot() = IntArray(PatternBank.STEPS + 1) { if (it == 0) bank.length(pattern) else bank.step(pattern, it - 1) }

    private fun restore(d: IntArray) {
        bank.setLength(pattern, d[0])
        for (i in 0 until PatternBank.STEPS) bank.setStep(pattern, i, d[i + 1])
    }

    private inline fun modify(f: () -> Unit) {
        undo = snapshot()
        f()
        refresh()
    }

    private fun restoreUndo() {
        val u = undo ?: return host.toast("Nothing to undo")
        undo = snapshot()
        restore(u)
        refresh()
    }

    /** The pattern brain: evolves the selected line in place. UNDO brings the line back. */
    private fun brainMenu(anchor: Pad) {
        val next = (pattern / 8) * 8 + (pattern % 8 + 1) % 8
        val toward = if (clipboard != null) "the copied pattern" else "pattern ${patternLabel(next)}"
        val items = listOf("MORPH  ·  toward $toward", "MUTATE  ·  small changes", "MUTATE+  ·  wild", "CONTINUE  ·  answer steps 1 to 8")
        host.popup(items, anchor.x, anchor.y + anchor.h) { i ->
            when (i) {
                0 -> {
                    val target = clipboard ?: PatternBrain.snapshot(bank, next)
                    modify {
                        val left = PatternBrain.morph(bank, pattern, target)
                        host.toast(if (left == 0) "MORPH: arrived" else "MORPH: $left steps to go, press again")
                    }
                }
                1 -> modify { PatternBrain.mutate(bank, pattern, 0.3f) }
                2 -> modify { PatternBrain.mutate(bank, pattern, 0.8f) }
                else -> modify { if (!PatternBrain.continueLine(bank, pattern)) host.toast("Put a few notes in steps 1 to 8 first") }
            }
        }
    }

    private fun presetMenu(anchor: Pad) {
        val presets = if (vox) Presets.lead else if (wobble) Presets.wobble else Presets.all
        host.popup(presets.map { "${it.name}  ·  ${it.bpm} BPM" }, anchor.x, anchor.y + anchor.h) { i ->
            val p = presets[i]
            modify {
                Presets.load(bank, pattern, p)
                engine.set(Param.TEMPO, Param.bpmToNorm(p.bpm.toFloat()))
            }
        }
    }

    private fun export() {
        val params = Param.entries.associateWith { engine.get(it) }
        val motion = MotionLoop().apply { copyFrom(engine.motion) }
        val steps = snapshot()
        host.saveWav((if (vox) "vtlo-voxsynth" else if (wobble) "vtlo-wobble" else "vtlo-303${if (number > 1) "-$number" else ""}") + "-pattern-${patternLabel(pattern)}.wav") { out ->
            WavExporter.export(out, loops = 4, patternLength = steps[0], wobble = wobble) { e ->
                params.forEach { (p, v) -> e.set(p, v) }
                e.bank.setLength(0, steps[0])
                for (i in 0 until PatternBank.STEPS) e.bank.setStep(0, i, steps[i + 1])
                e.selectedPattern = 0
                e.motion.copyFrom(motion)
            }
        }
    }

    // ─── Refresh ─────────────────────────────────────────────

    override fun refresh() {
        refreshMotion()
        if (wobble) {
            val shape = (engine.get(Param.SHAPE) * (WobbleVoice.SHAPES.size - 1)).roundToInt()
            wave.text = WobbleVoice.SHAPES[shape]
            wave.active = false
            val lfo = (engine.get(Param.WOB_SHAPE) * (WobbleVoice.LFO_SHAPES.size - 1)).roundToInt()
            lfoPad.text = "LFO " + WobbleVoice.LFO_SHAPES[lfo]
            lfoPad.active = false
        } else {
            val sq = engine.get(Param.WAVEFORM) >= 0.5f
            wave.text = if (sq) "SQUARE" else "SAW"
            wave.active = sq
        }
        bankPad.text = if (pattern < 8) "BANK A" else "BANK B"
        patternPads.forEachIndexed { i, b -> b.active = pattern % 8 == i }
        lengthKnob.set((bank.length(pattern) - 1f) / (PatternBank.STEPS - 1))
        run.active = host.playing
        run.text = if (host.playing) "STOP" else "RUN"
        refreshSteps()
    }

    private fun refreshSteps() {
        val len = bank.length(pattern)
        val showPlayhead = host.playing && engine.playingPattern == pattern
        for (i in steps.indices) {
            val s = bank.step(pattern, i)
            steps[i].apply {
                note = noteName(PatternBank.note(s))
                gate = PatternBank.gate(s)
                accent = PatternBank.accent(s)
                slide = PatternBank.slide(s)
                selected = i == selectedStep
                inLength = i < len
                playing = showPlayhead && i == engine.currentStep
            }
        }
        val s = bank.step(pattern, selectedStep)
        gatePad.active = PatternBank.gate(s)
        accentPad.active = PatternBank.accent(s)
        slidePad.active = PatternBank.slide(s)
        val base = keyboardBase()
        keys.octave = (base / 12 - 1).toString()
        val n = PatternBank.note(s) - base
        keys.highlighted = if (PatternBank.gate(s) && n in 0..12) n else -1
    }

    override fun onFrame(playing: Boolean) {
        refreshMotion()
        session?.let { sn ->
            sn.tick()
            voxRec?.let { it.active = sn.busy; it.text = if (sn.busy) "STOP" else "REC VOICE" }
            if (sn.state != lastVoxState) {
                lastVoxState = sn.state
                if (sn.state == VoxSession.State.DONE) { refresh(); host.toast("Melody ready: " + sn.message) }
                else if (sn.state == VoxSession.State.ERROR) host.toast(sn.message)
            }
        }
        val step = if (playing && engine.playingPattern == pattern) engine.currentStep else -1
        if (step != lastStep) {
            lastStep = step
            steps.forEachIndexed { i, c -> c.playing = i == step }
        }
        if (++frameCount % 15 == 0) {
            val queued = playing && engine.playingPattern != pattern
            val blink = (frameCount / 15) % 2 == 0
            patternPads.forEachIndexed { i, b -> b.active = pattern % 8 == i && (!queued || blink) }
        }
    }

    override fun close() {
        session?.let { if (it.busy) it.cancel() }
    }

    /** Computer keyboard as a piano: Z S X D C V G B H N J M , = C .. C. */
    override fun key(code: Int, pressed: Boolean): Boolean {
        val k = PIANO.indexOf(code)
        if (k < 0) return false
        if (!pressed) {
            held.remove(code)
            if (!host.playing) engine.previewNoteOff()
        } else if (held.add(code)) {
            onKey(k) // ignore auto-repeat while the key is held
        }
        return true
    }

    private companion object {
        val PIANO = listOf(
            KeyEvent.VK_Z, KeyEvent.VK_S, KeyEvent.VK_X, KeyEvent.VK_D, KeyEvent.VK_C, KeyEvent.VK_V, KeyEvent.VK_G,
            KeyEvent.VK_B, KeyEvent.VK_H, KeyEvent.VK_N, KeyEvent.VK_J, KeyEvent.VK_M, KeyEvent.VK_COMMA,
        )
    }
}
