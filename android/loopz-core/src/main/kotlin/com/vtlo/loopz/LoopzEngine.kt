package com.vtlo.loopz

import com.vtlo.core.audio.SequencerEngine
import com.vtlo.core.dsp.SoftLimiter
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The DJ system: two decks into a mixer (trim, EQ, colour filter, channel faders, crossfader), beat effects and a master
 * output with a limiter. The sound card callback calls [render]; everything else is set from the UI thread.
 */
class LoopzEngine(val sampleRate: Int) : SequencerEngine {
    val decks = arrayOf(Deck(0, sampleRate), Deck(1, sampleRate))
    val channels = arrayOf(Channel(sampleRate).apply { assign = 1 }, Channel(sampleRate).apply { assign = 2 })
    val fx = BeatFx(sampleRate)
    /** The mastering suite on the master bus. */
    val master = MasterChain(sampleRate)

    /** The crossfader: 0 = all deck A, 1 = all deck B. */
    @Volatile var crossfader = 0.5f
    /** 0 = smooth (both open across the middle), 1 = sharp (a quick cut at the ends). */
    @Volatile var crossfaderCurve = 0
    @Volatile var masterLevel = 0.75f
    @Volatile var balance = 0.5f

    /** The deck the other follows when SYNC is on. */
    @Volatile var masterDeck = 0

    /** When on, a deck that starts while the other one plays follows its tempo and beats on its own (BPM auto sync). */
    @Volatile var autoSync = true

    @Volatile var peakL = 0f; private set
    @Volatile var peakR = 0f; private set
    @Volatile var clip = false; private set

    private val bufs = Array(2) { FloatArray(0) }
    private var wasPlaying = BooleanArray(2)
    private var running = true

    override val isPlaying: Boolean get() = decks.any { it.playing }
    override fun play() { running = true }
    override fun stop() { decks.forEach { it.playing = false } }
    override fun panic() { decks.forEach { it.playing = false; it.previewing = false }; fx.reset() }

    // ─── Loading and sync (UI thread) ───

    /** Puts [t] on deck [i]; with auto sync the tempo of a playing deck is taken over. */
    fun load(i: Int, t: Track) {
        decks[i].load(t)
        decks[i].sync = false
        if (autoSync && decks[1 - i].playing) { decks[i].sync = true; masterDeck = 1 - i }
    }

    /** SYNC pressed on deck [i]: it follows the other deck; the beats are lined up at once. */
    fun syncOn(i: Int) {
        decks[i].sync = true
        masterDeck = 1 - i
        decks[i].align()
    }

    fun syncOff(i: Int) { decks[i].sync = false }

    /** Plays or pauses deck [i]; with auto sync, starting next to a playing deck joins its beat. */
    fun playPause(i: Int) {
        val d = decks[i]
        val starting = !d.playing && !d.previewing
        d.playPause()
        if (starting && autoSync && decks[1 - i].playing && d.track?.bpm ?: 0f > 0f && decks[1 - i].track?.bpm ?: 0f > 0f) {
            d.sync = true; masterDeck = 1 - i; d.align()
        }
    }

    /** Which deck sets the tempo: the chosen master, or the one that is playing. */
    private fun masterFor(i: Int): Deck? {
        val m = decks[masterDeck.coerceIn(0, 1)]
        return if (m !== decks[i]) m else decks[1 - i]
    }

    // ─── Audio ───

    override fun render(out: FloatArray, frames: Int) {
        val n = frames * 2
        for (i in 0..1) if (bufs[i].size < n) bufs[i] = FloatArray(n)
        // The tempo master hands over when it stops and the other one is still going.
        if (!decks[masterDeck].playing && decks[1 - masterDeck].playing) masterDeck = 1 - masterDeck
        java.util.Arrays.fill(out, 0, n, 0f)
        val md = decks.firstOrNull { it.playing && (it.track?.bpm ?: 0f) > 0f }
        val bpm = md?.bpmNow?.takeIf { it > 0f } ?: 120f
        val beat = md?.beats() ?: 0.0
        val fxTarget = fx.target
        for (i in 0..1) {
            val d = decks[i]
            d.render(bufs[i], frames, if (d.sync) masterFor(i) else null)
            val ch = channels[i]
            val x = crossfader.toDouble()
            val xf = when (ch.assign) { 1 -> gain(1.0 - x); 2 -> gain(x); else -> 1.0 }
            if (fxTarget == i + 1) fx.process(bufs[i], frames, bpm, beat)
            ch.process(bufs[i], frames, xf)
            val b = bufs[i]
            for (k in 0 until n) out[k] += b[k]
        }
        // The master: level, balance, beat effects, the mastering suite, a soft limiter.
        val lvl = masterLevel.toDouble().pow(1.6) * 1.15
        val bl = (if (balance < 0.5f) 1.0 else 2.0 * (1.0 - balance)); val br = (if (balance > 0.5f) 1.0 else 2.0 * balance)
        var i = 0
        for (f in 0 until frames) { out[i] = (out[i] * lvl * bl).toFloat(); out[i + 1] = (out[i + 1] * lvl * br).toFloat(); i += 2 }
        if (fxTarget == 0) fx.process(out, frames, bpm, beat)
        master.process(out, frames)
        var pl = 0f; var pr = 0f; var c = false
        i = 0
        for (f in 0 until frames) {
            val l = SoftLimiter.process(out[i].toDouble()).toFloat(); val r = SoftLimiter.process(out[i + 1].toDouble()).toFloat()
            out[i] = l; out[i + 1] = r
            if (abs(l) > pl) pl = abs(l); if (abs(r) > pr) pr = abs(r)
            if (abs(out[i]) > 0.98f || abs(out[i + 1]) > 0.98f) c = true
            i += 2
        }
        peakL = max(pl, peakL * 0.93f); peakR = max(pr, peakR * 0.93f)
        clip = c
    }

    /** Crossfader gain of one side from the fader position on that side (1 = full), by the chosen curve. */
    private fun gain(side: Double): Double = if (crossfaderCurve == 0) {
        // Smooth: full over the first half, then a constant-power fade out.
        if (side >= 0.5) 1.0 else sin(side * PI)
    } else {
        // Sharp: open until very close to the far end.
        if (side >= 0.04) 1.0 else side / 0.04
    }

    private fun sin(x: Double) = kotlin.math.sin(x)
}
