package com.vtlo.loopz

import java.util.concurrent.atomic.DoubleAdder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * One turntable: a track, a motor that spins up and brakes like a record player, a platter you can stop with a finger and
 * scratch, a pitch fader, cue points, loops and tempo sync. The UI sets the volatile controls; [render] (audio thread) does
 * the rest. Positions are in frames of the track.
 */
class Deck(val index: Int, private val rate: Int) {
    @Volatile var track: Track? = null
        private set

    // ─── Controls (UI thread) ───
    @Volatile var playing = false
    /** CUE held while stopped: plays from the cue point until released. */
    @Volatile var previewing = false
    /** The pitch fader, -1 (slow) .. +1 (fast); [range] is its range in percent (8, 16 or 50). */
    @Volatile var pitch = 0f
    @Volatile var range = 8
    /** Follow the master deck's tempo and beats. */
    @Volatile var sync = false
    /** Nudge the speed for a moment (the jog ring and the bend buttons), -1..1 = ±10 %. */
    @Volatile var bend = 0f
    /** A finger on the platter: the platter follows the hand and nothing else moves it. */
    @Volatile var touching = false
        private set
    @Volatile var cue = 0.0
    val hotCues = DoubleArray(HOT_CUES) { -1.0 }
    @Volatile var loopIn = -1.0
    @Volatile var loopOut = -1.0
    @Volatile var loopOn = false
    /** Vinyl inertia: how fast the motor spins up (seconds) and brakes (seconds). */
    @Volatile var spinUp = 0.15f
    @Volatile var brake = 0.45f

    // ─── Published for the displays ───
    @Volatile var position = 0.0
        private set
    @Volatile var speed = 0f
        private set
    /** The platter's angle in degrees, turning with the record. */
    @Volatile var angle = 0.0
        private set
    @Volatile var level = 0f
        private set

    private val scratchAdd = DoubleAdder()
    @Volatile private var seekTo = Double.NaN
    @Volatile private var alignRequest = false
    private var active: Track? = null
    private var pos = 0.0
    private var spd = 0.0
    private var target = 0.0
    private val tmp = FloatArray(2)
    private var lastBeatPhase = 0.0

    // ─── The track ───
    fun load(t: Track?) {
        playing = false; previewing = false; touching = false
        cue = 0.0; loopIn = -1.0; loopOut = -1.0; loopOn = false
        hotCues.fill(-1.0)
        seekTo = 0.0
        track = t
    }

    /** The speed ratio the pitch fader asks for. */
    val fader: Double get() = 1.0 + pitch * range / 100.0

    /** The ratio in force: the fader, or the master's tempo when synced. Published by the audio thread. */
    @Volatile var ratio = 1.0
        private set

    /** Beats per minute as playing now. */
    val bpmNow: Float get() = (track?.bpm ?: 0f) * ratio.toFloat()

    // ─── Transport ───
    fun seek(frame: Double) { seekTo = frame }

    fun playPause() {
        if (previewing) { previewing = false; playing = true; return }
        playing = !playing
    }

    /** CUE pressed: while playing it returns to the cue point and stops; stopped on the cue point it previews; elsewhere it sets the cue. */
    fun cueDown() {
        val t = track ?: return
        if (playing) { playing = false; seek(cue) }
        else if (abs(position - cue) < rate * 0.04) previewing = true
        else cue = snap(position, t)
    }

    fun cueUp() {
        if (previewing) { previewing = false; seek(cue) }
    }

    /** The beat grid line nearest to [frame] if the track has a grid within 90 ms of it, else [frame]. */
    fun snap(frame: Double, t: Track): Double {
        val b = t.beatFrames
        if (b <= 0.0) return frame
        val first = t.firstBeat * rate
        val n = Math.round((frame - first) / b)
        val g = first + n * b
        return if (abs(g - frame) < rate * 0.09) max(0.0, g) else frame
    }

    fun hotCue(i: Int) {
        val t = track ?: return
        if (hotCues[i] < 0) hotCues[i] = snap(position, t)
        else { seek(hotCues[i]); if (!playing) playing = true }
    }

    fun clearHotCue(i: Int) { hotCues[i] = -1.0 }

    /** A loop of [beats] beats starting on the beat grid line before the playhead; pressed again it ends the loop. */
    fun autoLoop(beats: Double) {
        val t = track ?: return
        if (loopOn && abs((loopOut - loopIn) - beats * t.beatFrames) < 2.0) { loopOn = false; return }
        val b = t.beatFrames
        if (b <= 0.0) return
        val first = t.firstBeat * rate
        val start = first + floor((position - first) / b) * b
        loopIn = max(0.0, start); loopOut = loopIn + beats * b; loopOn = true
    }

    // ─── Platter (vinyl) ───
    fun touch() { if (track != null) touching = true }

    /** The hand turns the platter by [frames] (negative = backwards). */
    fun scratch(frames: Double) { if (touching) scratchAdd.add(frames) }

    fun release() { touching = false }

    /** Make the beats line up with [master] now (the audio thread does it on its next block). */
    fun align() { alignRequest = true }

    // ─── Beat grid ───
    fun beatPhase(p: Double = position): Double {
        val t = track ?: return 0.0
        val b = t.beatFrames
        if (b <= 0.0) return 0.0
        val x = (p - t.firstBeat * rate) / b
        return x - floor(x)
    }

    /** The playhead in beats from beat one. */
    fun beats(p: Double = position): Double {
        val t = track ?: return 0.0
        val b = t.beatFrames
        return if (b > 0) (p - t.firstBeat * rate) / b else 0.0
    }

    // ─── Audio thread ───
    /**
     * Renders [frames] frames into [out] (interleaved stereo, overwritten). [master] is the deck whose tempo this one follows when
     * [sync] is on (null: none).
     */
    fun render(out: FloatArray, frames: Int, master: Deck?) {
        val t = track
        if (t !== active) { active = t; pos = 0.0; spd = 0.0; target = 0.0 }
        val sk = seekTo
        if (!sk.isNaN()) { seekTo = Double.NaN; pos = sk.coerceIn(0.0, (t?.frames ?: 0).toDouble()); target = pos; if (!playing && !previewing) spd = 0.0 }
        java.util.Arrays.fill(out, 0, frames * 2, 0f)
        if (t == null) { level = 0f; position = 0.0; speed = 0f; ratio = fader; return }

        // The tempo ratio: the fader, or the master's tempo.
        var r = fader
        val followMaster = sync && master != null && master !== this && master.playing && master.track?.bpm ?: 0f > 0f && t.bpm > 0f
        var phaseNudge = 1.0
        if (followMaster && master != null) {
            r = master.bpmNow.toDouble() / t.bpm
            val e = wrap(beatPhase(pos) - master.beatPhase(master.position))
            if (alignRequest) {
                alignRequest = false
                if (abs(e) * t.beatFrames > rate * 0.02) { pos -= e * t.beatFrames; target = pos }
            } else if (playing && !touching) phaseNudge = (1.0 - e * 0.35).coerceIn(0.97, 1.03)
        } else alignRequest = false
        ratio = r
        val wantSpeed = (if (playing || previewing) r * phaseNudge * (1.0 + bend * 0.1) else 0.0)

        val kUp = 1.0 - exp(-1.0 / (max(0.01f, spinUp) * rate))
        val kDown = 1.0 - exp(-1.0 / (max(0.01f, brake) * rate))
        val kHold = 1.0 - exp(-1.0 / (0.004 * rate))
        var wasTouching = touching
        if (wasTouching && !touchingPrev) { target = pos; spd = 0.0 }
        if (!wasTouching && touchingPrev) spd = (pos - lastPos) / max(1, frames)
        touchingPrev = wasTouching
        target += scratchAdd.sumThenReset()
        var peak = 0f
        val n = t.frames.toDouble()
        val blockStart = pos
        for (i in 0 until frames) {
            val before = pos
            if (touching) {
                pos += (target - pos) * kHold
                spd = pos - before
            } else {
                val k = if (wantSpeed > spd) kUp else kDown
                spd += (wantSpeed - spd) * k
                pos += spd
                if (loopOn && loopOut > loopIn && pos >= loopOut) pos -= (loopOut - loopIn)
            }
            if (pos < 0.0) { pos = 0.0; if (spd < 0) spd = 0.0; if (touching) target = 0.0 }
            if (pos >= n - 1) { pos = n - 1; spd = 0.0; if (!touching) { playing = false; previewing = false } }
            t.read(pos, tmp)
            // A record that is not moving makes no sound: fade out below a twentieth of normal speed.
            val g = (abs(spd) * 20.0).coerceAtMost(1.0).toFloat()
            out[2 * i] = tmp[0] * g; out[2 * i + 1] = tmp[1] * g
            val a = max(abs(out[2 * i]), abs(out[2 * i + 1])); if (a > peak) peak = a
        }
        lastPos = pos
        position = pos
        speed = (spd * 1.0).toFloat() // frames per frame: 1.0 = normal speed
        // The platter turns at 33 1/3 rpm at normal speed: 200 degrees per second.
        angle = (angle + (pos - blockStart) / rate * 200.0) % 360.0
        level = max(peak, level * 0.9f)
    }

    private var touchingPrev = false
    private var lastPos = 0.0

    private fun wrap(e: Double): Double { var x = e % 1.0; if (x > 0.5) x -= 1.0; if (x < -0.5) x += 1.0; return x }

    companion object { const val HOT_CUES = 8 }
}
