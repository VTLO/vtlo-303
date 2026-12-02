package com.vtlo.vox

import com.vtlo.acid303.StudioEngine
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The microphone, as the voice synth needs it: both platforms implement this around their own recorder. */
interface VoxCapture {
    val sampleRate: Int

    /** Starts capturing; returns an error message, or null when it is recording. */
    fun start(): String?

    /** Stops and returns everything captured since [start]. */
    fun stop(): FloatArray

    /** The input level, 0..1, for a meter. */
    val level: Float

    /** Samples captured so far. */
    val frames: Int

    /** The most recent samples, for a live pitch read-out. */
    fun recent(count: Int): FloatArray
}

/**
 * Records a voice in time with the studio and turns it into a melody for the voice synth.
 *
 * Press REC: the transport starts if it is not running, a click plays, and the recording runs until the end of
 * the loop that begins on the next bar line (a bar of count-in at least a beat long, then the loop). The voice is
 * then analysed on a background thread ([VoxAnalyzer]), written into the voice synth's patterns ([VoxMelody.writeTo])
 * and the synth plays it, looping, in time with everything else.
 *
 * Call [tick] on every UI frame; [state] and [message] say what to show.
 */
class VoxSession(
    private val studio: StudioEngine,
    private val capture: VoxCapture,
    /** Starts the transport (the UI's RUN); called when recording begins while nothing is playing. */
    private val startTransport: () -> Unit,
) {
    enum class State { IDLE, ARMED, COUNT_IN, LISTENING, ANALYSING, DONE, ERROR }

    @Volatile var state = State.IDLE
        private set
    @Volatile var message = "Headphones on, press REC and sing a short phrase in time with the click"
        private set

    /** The bars of the loop to record: 1, 2 or 4. */
    @Volatile var bars = 2

    /** The last melody, for display. */
    @Volatile var melody: VoxMelody? = null
        private set

    /** The live pitch while listening, as a MIDI note with fractions, or NaN. */
    @Volatile var livePitch = Double.NaN
        private set

    /** Beats through the loop being sung, 0..bars*4, or -1 outside the loop. */
    @Volatile var loopBeat = -1.0
        private set

    @Volatile private var result: VoxMelody? = null
    private var startBeat = 0.0
    private var barStart = 0.0
    private var endBeat = 0.0
    private var clickBefore = false
    private var synthWasOn = true
    private var lastLive = 0L
    private val tracker = PitchTracker(capture.sampleRate)

    val busy: Boolean get() = state != State.IDLE && state != State.DONE && state != State.ERROR

    /** REC: starts a recording, or cancels the one in progress. */
    fun toggle() {
        if (busy) {
            cancel()
            return
        }
        melody = null
        livePitch = Double.NaN
        state = State.ARMED
        message = "Starting…"
        if (!studio.isPlaying) startTransport()
    }

    fun cancel() {
        if (state == State.LISTENING || state == State.COUNT_IN) capture.stop()
        studio.partOf(studio.vox).on = synthWasOn
        studio.click = clickBefore && studio.click
        state = State.IDLE
        loopBeat = -1.0
        message = "Cancelled"
    }

    fun tick(now: Long = System.currentTimeMillis()) {
        when (state) {
            State.ARMED -> {
                // Wait until the transport is running and its beat clock has started.
                if (!studio.isPlaying) return
                val b = studio.beatNow()
                clickBefore = studio.click
                studio.click = true
                // The synth's old melody would leak into the microphone: it is muted while you sing.
                synthWasOn = studio.partOf(studio.vox).on
                studio.partOf(studio.vox).on = false
                val err = capture.start()
                if (err != null) {
                    studio.partOf(studio.vox).on = synthWasOn
                    studio.click = clickBefore
                    state = State.ERROR
                    message = err
                    return
                }
                startBeat = b
                barStart = ceil((b + 1.0) / 4.0) * 4.0 // at least a beat of count-in
                endBeat = barStart + bars * 4.0
                state = State.COUNT_IN
            }
            State.COUNT_IN, State.LISTENING -> {
                val b = studio.beatNow()
                loopBeat = if (b >= barStart) b - barStart else -1.0
                val countIn = ceil(barStart - b).toInt()
                if (state == State.COUNT_IN) {
                    message = "Count-in: $countIn"
                    if (b >= barStart) state = State.LISTENING
                }
                if (state == State.LISTENING) message = "Sing now"
                if (now - lastLive > 50) {
                    lastLive = now
                    val frame = capture.recent(tracker.frameSize)
                    livePitch = tracker.detect(frame, 0).let { if (it.voiced && it.clarity > 0.7) it.midi else Double.NaN }
                }
                if (b >= endBeat + 0.1) finishRecording()
            }
            State.ANALYSING -> {
                val r = result ?: return
                result = null
                melody = r
                studio.click = clickBefore
                loopBeat = -1.0
                if (r.notes.isEmpty()) {
                    studio.partOf(studio.vox).on = synthWasOn
                    state = State.ERROR
                    message = "No melody found: sing a little louder, one note at a time"
                } else {
                    r.writeTo(studio.vox)
                    studio.partOf(studio.vox).on = true
                    state = State.DONE
                    message = "${r.notes.size} notes, ${r.bars} bars" + if (r.shift != 0) ", moved ${if (r.shift > 0) "up" else "down"} ${Math.abs(r.shift) / 12} octave" + (if (Math.abs(r.shift) > 12) "s" else "") else ""
                }
            }
            else -> {}
        }
    }

    private fun finishRecording() {
        val samples = capture.stop()
        state = State.ANALYSING
        message = "Analysing…"
        val bpm = studio.bpm
        val rate = capture.sampleRate
        val offset = ((barStart - startBeat) * 60.0 / bpm * rate).roundToInt()
        val n = bars
        // The studio's own latency estimate is used twice: the voice follows the click it hears, then reaches the recording.
        val latency = studio.tapLatencySeconds * 2
        Thread({
            result = runCatching { VoxAnalyzer.analyze(samples, rate, bpm, n, latency, offset) }
                .getOrElse { VoxMelody(n, emptyList(), FloatArray(0), VoxAnalyzer.HOP_SECONDS, 0) }
        }, "vtlo-vox").apply { isDaemon = true; start() }
    }
}
