package com.vtlo.acid303.dsp

import com.vtlo.core.audio.SequencerEngine
import com.vtlo.core.dsp.FdnReverb
import com.vtlo.core.dsp.OnePoleHighpass
import com.vtlo.core.dsp.Overdrive
import com.vtlo.core.dsp.PingPongDelay
import com.vtlo.core.dsp.SoftLimiter
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray
import kotlin.math.exp

/** All user-facing parameters, stored normalized to 0..1. */
enum class Param(val key: String, val default: Float) {
    TUNE("tune", 0.5f),
    CUTOFF("cutoff", 0.25f),
    RESONANCE("resonance", 0.8f),
    ENV_MOD("envmod", 0.55f),
    DECAY("decay", 0.35f),
    ACCENT("accent", 0.7f),
    WAVEFORM("waveform", 0f),
    TEMPO("tempo", 0.5f), // 130 BPM
    SWING("swing", 0f),
    DRIVE("drive", 0.2f),
    DELAY("delay", 0.15f),
    DELAY_FEEDBACK("delayfb", 0.45f),
    REVERB("reverb", 0.1f),
    VOLUME("volume", 0.7f),

    // The wobble synth's own knobs (the TB-303 ignores them); appended so saved settings keep their keys.
    SHAPE("shape", 0.6667f), // oscillator: sine, triangle, rounded square, rounded saw
    SUB("sub", 0.5f),
    GLIDE("glide", 0.15f),
    WOB_RATE("wobrate", 0.5f), // LFO division of the beat, see WobbleVoice.RATE_LABELS
    WOB_DEPTH("wobdepth", 0.7f),
    WOB_SHAPE("wobshape", 0f); // LFO waveform, see WobbleVoice.LFO_SHAPES

    companion object {
        /** The voice synth: a bright round saw lead with a short echo, no wobble until asked for. */
        fun voxDefault(p: Param): Float = when (p) {
            SHAPE -> 1f
            CUTOFF -> 0.72f
            RESONANCE -> 0.25f
            WOB_DEPTH -> 0f
            SUB -> 0.2f
            GLIDE -> 0.1f
            DECAY -> 0.3f
            ACCENT -> 0.7f
            DRIVE -> 0.2f
            DELAY -> 0.25f
            REVERB -> 0.25f
            VOLUME -> 0.55f
            else -> p.default
        }

        /** The wobble synth starts from its own settings (a half-open filter, a deep wobble, a heavier drive). */
        fun wobbleDefault(p: Param): Float = when (p) {
            CUTOFF -> 0.55f
            RESONANCE -> 0.45f
            DECAY -> 0.35f
            ACCENT -> 0.7f
            DRIVE -> 0.35f
            DELAY -> 0.1f
            VOLUME -> 0.55f
            else -> p.default
        }

        const val BPM_MIN = 60f
        const val BPM_MAX = 200f
        fun bpmToNorm(bpm: Float) = (bpm - BPM_MIN) / (BPM_MAX - BPM_MIN)
        fun normToBpm(v: Float) = BPM_MIN + v * (BPM_MAX - BPM_MIN)
    }
}

/**
 * The complete instrument: TB-303 voice, step sequencer clocked by the audio
 * sample counter (sample-accurate, no jitter), effects and master limiter.
 *
 * Thread model: [render] is called from a single audio thread. Every other
 * public method is safe to call from the UI thread; they communicate through
 * atomics and a single-producer/single-consumer command queue.
 */
class AcidEngine(val sampleRate: Int, wobble: Boolean = false, val vox: Boolean = false) : SequencerEngine {
    /** True for the engines that use the round-wave wobble voice: the wobble synth and the voice synth. */
    val wobble: Boolean = wobble || vox
    val bank = PatternBank()

    /** Recorded knob movements, looping over 4 or 8 steps. */
    val motion = MotionLoop()

    /** A knob is being held: lets [motion] record it (or be overridden), starting from the value it shows now. */
    fun touchKnob(p: Param) {
        val v = shown(p)
        motion.touch(p, v)
        set(p, v)
    }

    fun releaseKnob(p: Param) = motion.release(p)

    /** Where the knob stands as heard: the automation while it plays, otherwise the knob itself. */
    fun shown(p: Param): Float = motion.current(p) ?: get(p)

    /**
     * How many patterns play in a row (A1, A2, ... each of its own length) before the loop starts over: 1 for
     * an ordinary pattern, the number of bars for a melody taken from a voice (see com.vtlo.vox).
     */
    @Volatile var chain = 1

    /** The value a knob starts at (and returns to on a double click). */
    fun defaultOf(p: Param): Float = if (vox) Param.voxDefault(p) else if (wobble) Param.wobbleDefault(p) else p.default

    private val params = AtomicIntegerArray(Param.entries.size).also { a ->
        Param.entries.forEach { a.set(it.ordinal, defaultOf(it).toRawBits()) }
    }

    fun get(p: Param): Float = Float.fromBits(params.get(p.ordinal))
    fun set(p: Param, value: Float) = params.set(p.ordinal, value.coerceIn(0f, 1f).toRawBits())

    /** Pattern the sequencer switches to at the end of the current loop. */
    @Volatile var selectedPattern = 0

    @Volatile override var isPlaying = false
        private set
    @Volatile var currentStep = -1
        private set
    @Volatile var playingPattern = 0
        private set

    private val fs = sampleRate.toDouble()
    private val voice: SynthVoice = if (this.wobble) WobbleVoice(fs) else Voice303(fs)
    private val wobbleVoice = voice as? WobbleVoice

    /** How open the wobble filter is right now (1 open, 0 closed): the LFO as last rendered. 1 on a TB-303. */
    val wobbleOpen: Float get() = wobbleVoice?.lfoLevel ?: 1f

    // A second voice for notes played from the pads, so they never fight with the step sequencer
    // (which silences its voice on every rest step). Rendered only while it can be heard.
    private val padVoice: SynthVoice = if (this.wobble) WobbleVoice(fs) else Voice303(fs)
    private var padLive = false
    private var padReleaseLeft = 0
    private val drive = Overdrive(fs)
    private val delay = PingPongDelay(fs)
    private val reverb = FdnReverb(fs)
    private val dcL = OnePoleHighpass(8.0, fs)
    private val dcR = OnePoleHighpass(8.0, fs)

    private val queue = IntArray(QUEUE_SIZE)
    private val qWrite = AtomicInteger(0)
    private val qRead = AtomicInteger(0)

    // Smoothed copies of the continuous parameters (audio thread only).
    private val smooth = DoubleArray(Param.entries.size)
    private val smoothCoeff = exp(-1.0 / (0.008 * fs))

    // Sequencer state (audio thread only).
    private var stepIndex = -1
    private var samplesToNextStep = 0.0
    private var gateOffIn = -1.0
    private var prevGate = false
    private var prevSlide = false
    private var chainRunning = false
    private var motionStep = -1 // steps since play, for the automation loop
    private var stepLength = 1.0

    init {
        Param.entries.forEach { smooth[it.ordinal] = defaultOf(it).toDouble() }
    }

    override fun play() = post(CMD_PLAY, 0)
    override fun stop() = post(CMD_STOP, 0)
    override fun panic() = post(CMD_PANIC, 0)

    fun previewNoteOn(note: Int, accent: Boolean) = post(CMD_NOTE_ON, note or (if (accent) 0x100 else 0))
    fun previewNoteOff() = post(CMD_NOTE_OFF, 0)

    /** A note from the pads: sounds whether or not the sequencer runs, on its own voice. */
    fun padNoteOn(note: Int, accent: Boolean) = post(CMD_PAD_ON, note or (if (accent) 0x100 else 0))
    fun padNoteOff() = post(CMD_PAD_OFF, 0)

    private fun post(cmd: Int, arg: Int) {
        val w = qWrite.get()
        if (w - qRead.get() >= QUEUE_SIZE) return // queue full: drop, UI will retry on next gesture
        queue[w and (QUEUE_SIZE - 1)] = (cmd shl 24) or (arg and 0xffffff)
        qWrite.set(w + 1)
    }

    private fun drainCommands() {
        var r = qRead.get()
        val w = qWrite.get()
        while (r != w) {
            val c = queue[r and (QUEUE_SIZE - 1)]
            r++
            val arg = c and 0xffffff
            when (c ushr 24) {
                CMD_PLAY -> if (!isPlaying) {
                    stepIndex = -1
                    samplesToNextStep = 0.0
                    gateOffIn = -1.0
                    prevGate = false
                    prevSlide = false
                    playingPattern = selectedPattern
                    chainRunning = false
                    motionStep = -1
                    wobbleVoice?.resetLfo()
                    isPlaying = true
                }
                CMD_STOP -> {
                    motion.recording = false
                    motion.slot = -1
                    isPlaying = false
                    currentStep = -1
                    voice.noteOff()
                    releasePadVoice()
                }
                CMD_PANIC -> {
                    motion.recording = false
                    motion.slot = -1
                    isPlaying = false
                    currentStep = -1
                    voice.reset()
                    padVoice.reset()
                    padLive = false
                    delay.clear()
                    reverb.clear()
                }
                CMD_NOTE_ON -> if (!isPlaying) voice.noteOn(arg and 0x7f, arg and 0x100 != 0, false)
                CMD_NOTE_OFF -> if (!isPlaying) voice.noteOff()
                CMD_PAD_ON -> {
                    (padVoice as? WobbleVoice)?.lfoPhase = wobbleVoice?.lfoPhase ?: 0.0 // the wobble stays on the beat
                    padVoice.noteOn(arg and 0x7f, arg and 0x100 != 0, false)
                    padLive = true
                    padReleaseLeft = 0
                }
                CMD_PAD_OFF -> releasePadVoice()
            }
        }
        qRead.set(r)
    }

    private fun releasePadVoice() {
        if (!padLive) return
        padVoice.noteOff()
        padReleaseLeft = (0.25 * fs).toInt() // the amplitude release is only a few ms; keep rendering briefly
    }

    /** Renders [frames] interleaved stereo frames into [out]. */
    override fun render(out: FloatArray, frames: Int) {
        drainCommands()
        val bpm = Param.normToBpm(get(Param.TEMPO)).toDouble()
        val swing = get(Param.SWING) * 0.4
        val stepSamples = fs * 60.0 / bpm / 4.0
        val delaySeconds = 3.0 * 60.0 / bpm / 4.0 // dotted eighth
        val waveform = get(Param.WAVEFORM).toDouble()
        voice.waveform = if (waveform >= 0.5) 1.0 else 0.0
        fun lfoStep(rate: Float) = WobbleVoice.RATE_CYCLES[Math.round(rate * (WobbleVoice.RATE_CYCLES.size - 1))] * bpm / 60.0 / fs
        var lfoInc = lfoStep(get(Param.WOB_RATE))
        val lfoShape = Math.round(get(Param.WOB_SHAPE) * (WobbleVoice.LFO_SHAPES.size - 1))

        var o = 0
        for (n in 0 until frames) {
            if (isPlaying) {
                if (samplesToNextStep <= 0.0) {
                    advanceStep(stepSamples)
                    val swung = if (stepIndex % 2 == 0) 1.0 + swing else 1.0 - swing
                    samplesToNextStep += stepSamples * swung
                    stepLength = stepSamples * swung
                    if (gateOffIn >= 0.0) gateOffIn = stepSamples * swung * GATE_FRACTION
                }
                if (gateOffIn >= 0.0) {
                    if (gateOffIn <= 0.0) {
                        voice.noteOff()
                        gateOffIn = -1.0
                    } else {
                        gateOffIn -= 1.0
                    }
                }
            }

            // Where the automation loop is: the step since play plus how far into it.
            var at = -1.0
            if (isPlaying && motion.on) {
                val into = (1.0 - samplesToNextStep / stepLength).coerceIn(0.0, 0.999999)
                at = (motionStep % motion.steps + into) * MotionLoop.SLOTS
                motion.slot = at.toInt()
            }

            // Parameter smoothing (one-pole, ~8 ms).
            for (i in smooth.indices) {
                var knob = Float.fromBits(params.get(i))
                if (at >= 0.0) {
                    knob = motion.value(i, at, knob)
                    if (i == Param.WOB_RATE.ordinal) lfoInc = lfoStep(knob)
                }
                val t = knob.toDouble()
                smooth[i] = t + smoothCoeff * (smooth[i] - t)
            }
            if (isPlaying) samplesToNextStep -= 1.0
            voice.cutoff = smooth[Param.CUTOFF.ordinal]
            voice.resonance = smooth[Param.RESONANCE.ordinal]
            voice.envMod = smooth[Param.ENV_MOD.ordinal]
            voice.decay = smooth[Param.DECAY.ordinal]
            voice.accent = smooth[Param.ACCENT.ordinal]
            voice.tuneSemitones = (smooth[Param.TUNE.ordinal] - 0.5) * 24.0
            if (wobble) {
                val w = voice as WobbleVoice
                w.shape = smooth[Param.SHAPE.ordinal]
                w.sub = smooth[Param.SUB.ordinal]
                w.glide = smooth[Param.GLIDE.ordinal]
                w.lfoDepth = smooth[Param.WOB_DEPTH.ordinal]
                w.lfoShape = lfoShape
                w.lfoInc = lfoInc
                if (padLive) {
                    val pw = padVoice as WobbleVoice
                    pw.shape = w.shape; pw.sub = w.sub; pw.glide = w.glide
                    pw.lfoDepth = w.lfoDepth; pw.lfoShape = lfoShape; pw.lfoInc = lfoInc
                }
            }
            if (padLive) {
                padVoice.cutoff = voice.cutoff
                padVoice.resonance = voice.resonance
                padVoice.envMod = voice.envMod
                padVoice.decay = voice.decay
                padVoice.accent = voice.accent
                padVoice.tuneSemitones = voice.tuneSemitones
                padVoice.waveform = voice.waveform
                if (padReleaseLeft > 0 && --padReleaseLeft == 0) padLive = false
            }

            var x = voice.render()
            if (padLive) x += padVoice.render()
            x = drive.process(x, smooth[Param.DRIVE.ordinal])

            val delayMix = smooth[Param.DELAY.ordinal]
            delay.process(x, delaySeconds, smooth[Param.DELAY_FEEDBACK.ordinal] * 0.9)
            var l = x + delayMix * delay.outL
            var r = x + delayMix * delay.outR

            val revMix = smooth[Param.REVERB.ordinal]
            reverb.process((l + r) * 0.5, 0.82)
            l += revMix * reverb.outL
            r += revMix * reverb.outR

            val vol = smooth[Param.VOLUME.ordinal]
            val gain = 1.0 * vol * vol // headroom: the 303 alone used to peak at -1.5 dBFS on defaults
            l = SoftLimiter.process(dcL.process(l * gain))
            r = SoftLimiter.process(dcR.process(r * gain))
            out[o++] = l.toFloat()
            out[o++] = r.toFloat()
        }
    }

    /** Moves to the next step and fires it. */
    private fun advanceStep(stepSamples: Double) {
        stepIndex++
        motionStep++
        if (stepIndex >= bank.length(playingPattern)) stepIndex = 0
        if (stepIndex == 0) {
            // A chain of patterns (a melody from a voice) moves on to the next one; otherwise the selected pattern plays.
            playingPattern = if (chain > 1 && chainRunning) (playingPattern + 1) % chain else selectedPattern
            chainRunning = true
            wobbleVoice?.resetLfo() // the wobble starts open on the bar
        }
        val s = bank.step(playingPattern, stepIndex)
        val gate = PatternBank.gate(s)
        val slide = PatternBank.slide(s)
        if (gate) {
            voice.noteOn(PatternBank.note(s), PatternBank.accent(s), prevGate && prevSlide)
            // Slide holds the gate into the next step; otherwise release mid-step.
            gateOffIn = if (slide) -1.0 else stepSamples * GATE_FRACTION
        } else {
            voice.noteOff()
            gateOffIn = -1.0
        }
        prevGate = gate
        prevSlide = slide
        currentStep = stepIndex
    }

    companion object {
        private const val QUEUE_SIZE = 256
        private const val GATE_FRACTION = 0.5
        private const val CMD_PLAY = 1
        private const val CMD_STOP = 2
        private const val CMD_PANIC = 3
        private const val CMD_NOTE_ON = 4
        private const val CMD_NOTE_OFF = 5
        private const val CMD_PAD_ON = 6
        private const val CMD_PAD_OFF = 7
    }
}
