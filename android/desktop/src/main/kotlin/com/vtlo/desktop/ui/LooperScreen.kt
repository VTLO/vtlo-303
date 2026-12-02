package com.vtlo.desktop.ui

import com.vtlo.acid303.dsp.Param
import com.vtlo.looper.LoopClip
import com.vtlo.looper.LoopLane
import com.vtlo.looper.LooperEngine
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.geom.Rectangle2D
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * DLOOPER: four audio loops locked to the studio tempo. Pick a loop (amen breaks, drum and bass loops, ten more free
 * drum loops, or your own), press PLAY: it starts on the next bar and follows the tempo. SLICE keeps the pitch (the loop
 * is cut into 1/8, 1/16 or 1/32 notes that are started on the beat); TAPE speeds it up and down like a turntable.
 */
class LooperScreen(host: Host) : Screen(host) {
    private val studio = host.studio
    private val looper: LooperEngine = studio.engine.looper
    private val dropdowns = ArrayList<Dropdown>()
    private val playPads = ArrayList<Pad>()
    private val modePads = ArrayList<Pad>()
    private val knobs = ArrayList<List<Knob>>()
    private lateinit var run: Pad

    init {
        val t = TOP
        add(TextBox({ "VTLO DLOOPER" }, 22f, Colors.panelText), 16f, t + 4, 300f, 28f)
        add(TextBox({ "AUDIO LOOPS  ·  LOCKED TO THE STUDIO TEMPO" }, 10f, Colors.red), 16f, t + 32, 360f, 14f)
        add(Pad("BPM -", dark = false, hint = "Studio tempo down by 1") { nudge(-1f) }, 400f, t + 6, 60f, 46f)
        add(Pad("BPM +", dark = false, hint = "Studio tempo up by 1") { nudge(1f) }, 464f, t + 6, 60f, 46f)
        add(Pad("ADD LOOP", dark = false, hint = "Add your own loop (WAV, AIFF or AU); set its BARS if the tempo is not right") { addLoop() }, 540f, t + 6, 190f, 46f)
        add(BpmDisplay { studio.bass.let { Param.normToBpm(it.get(Param.TEMPO)).roundToInt() } }, 744f, t + 8, 90f, 40f)
        run = add(Pad("RUN", led = true, hint = "Start/stop all instruments (Space)") { host.toggleTransport() }, 842f, t + 6, 150f, 46f)

        for (i in 0 until LooperEngine.LANES) {
            val lane = looper.lanes[i]
            val y = t + 60 + i * 128f
            add(PanelBox { laneTitle(lane) }, 8f, y, 984f, 122f)
            dropdowns.add(add(Dropdown("LOOP", { lane.clip?.name ?: "none: pick a loop" }, "The loop of lane ${i + 1}: amen breaks, drum and bass, free drum loops, your own") { openLoops(it, lane) }, 14f, y + 28, 160f, 44f))
            playPads.add(add(Pad("PLAY", led = true, hint = "Start (at the next bar) or stop this loop") { lane.on = !lane.on; refreshLane(i) }, 14f, y + 78, 52f, 38f))
            modePads.add(add(Pad("SLICE", hint = "SLICE: pieces keep their pitch. TAPE: the loop speeds up and slows down with the tempo") { lane.tape = !lane.tape; refreshLane(i) }, 68f, y + 78, 52f, 38f))
            add(Pad("TEMPO", hint = "Set the studio tempo to this loop's own tempo") { clipBpm(lane)?.let { setTempo(it) } }, 122f, y + 78, 52f, 38f)
            add(LoopWave(lane), 180f, y + 28, 320f, 88f)
            val k = ArrayList<Knob>()
            val kx = 504f
            val kw = (992f - kx) / 7
            fun knob(label: String, def: Float, fmt: (Float) -> String, detents: Int = 0, onChange: (Float) -> Unit) {
                k.add(add(Knob(label, def, fmt, onChange, detents), kx + k.size * kw, y + 24, kw, 96f))
            }
            knob("LEVEL", 0.8f, { v -> "${(v * 100).roundToInt()}" }) { lane.level = it }
            knob("PAN", 0.5f, { v -> val p = ((v - 0.5f) * 200).roundToInt(); if (p < 0) "L${-p}" else if (p > 0) "R$p" else "C" }) { lane.pan = it }
            knob("FILTER", 0.5f, { v -> if (v < 0.47f) "LP ${(v / 0.47f * 100).roundToInt()}" else if (v > 0.53f) "HP ${((v - 0.53f) / 0.47f * 100).roundToInt()}" else "OFF" }) { lane.filter = it }
            knob("SPEED", 0.5f, { v -> listOf("1/2", "1", "2")[(v * 2).roundToInt()] }, 3) { lane.speed = (it * 2).roundToInt() }
            knob("SLICE", 0.5f, { v -> listOf("1/8", "1/16", "1/32")[(v * 2).roundToInt()] }, 3) { lane.grid = (it * 2).roundToInt() }
            knob("BARS", 0.25f, { v -> BARS[(v * 4).roundToInt()] }, 5) { lane.beats = BEATS[(it * 4).roundToInt()] }
            knob("SHIFT", 0f, { v -> "${(v * 15).roundToInt()}" }, 16) { lane.shift = (it * 15).roundToInt() }
            knobs.add(k)
        }
    }

    private fun laneTitle(lane: LoopLane): String {
        val c = lane.clip ?: return "LANE ${lane.index + 1}"
        return "LANE ${lane.index + 1} · ${c.name} · ${"%.0f".format(c.bpmFor(lane.beats, looper.sampleRate))} BPM · ${BARS[BEATS.indexOfFirst { it == lane.beats }.coerceAtLeast(0)]} bar${if (lane.beats > 4) "s" else ""}"
    }

    private fun clipBpm(lane: LoopLane): Float? = lane.clip?.bpmFor(lane.beats, looper.sampleRate)

    private fun setTempo(bpm: Float) {
        val b = bpm.coerceIn(Param.BPM_MIN, Param.BPM_MAX)
        studio.bass.set(Param.TEMPO, Param.bpmToNorm(b))
        host.toast("Tempo ${b.roundToInt()} BPM")
    }

    private fun nudge(d: Float) = setTempo(Param.normToBpm(studio.bass.get(Param.TEMPO)) + d)

    private fun openLoops(anchor: Widget, lane: LoopLane) {
        val clips = looper.library.all
        val items = listOf("none (empty lane)") + clips.map { "${it.category}   ${it.name}  ·  ${"%.0f".format(it.bpmFor(it.defaultBeats, looper.sampleRate))} BPM" }
        host.popup(items, anchor.x, anchor.y + anchor.h) { i ->
            lane.set(if (i == 0) null else clips[i - 1])
            if (i == 0) lane.on = false
            refreshLane(lane.index)
        }
    }

    private fun addLoop() {
        host.openAudio { file ->
            host.toast("Loading…")
            thread(name = "vtlo-loop", isDaemon = true) {
                val data = runCatching { AudioFiles.decode(file, looper.sampleRate, 120) }.getOrNull()
                javax.swing.SwingUtilities.invokeLater {
                    if (data == null || data.size < looper.sampleRate / 4) host.toast("Could not read ${file.name}")
                    else {
                        val beats = com.vtlo.looper.LoopLibrary.guessBeats(data.size.toDouble() / looper.sampleRate)
                        val clip = studio.addLoop(file.nameWithoutExtension, data, beats)
                        val lane = looper.lanes.firstOrNull { it.clip == null } ?: looper.lanes.last()
                        lane.set(clip)
                        refreshLane(lane.index)
                        host.toast("${clip.name}: ${BARS[BEATS.indexOfFirst { it == beats }.coerceAtLeast(0)]} bar(s), ${"%.0f".format(clip.bpmFor(beats, looper.sampleRate))} BPM. Wrong? Turn BARS")
                    }
                }
            }
        }
    }

    private fun refreshLane(i: Int) {
        val lane = looper.lanes[i]
        playPads[i].active = lane.on
        playPads[i].text = if (lane.on && !lane.audible && host.playing) "WAIT" else "PLAY"
        modePads[i].active = lane.tape
        modePads[i].text = if (lane.tape) "TAPE" else "SLICE"
        val k = knobs[i]
        k[0].set(lane.level); k[1].set(lane.pan); k[2].set(lane.filter)
        k[3].set(lane.speed / 2f); k[4].set(lane.grid / 2f)
        k[5].set(BEATS.indexOfFirst { it == lane.beats }.coerceAtLeast(0) / 4f)
        k[6].set(lane.shift / 15f)
    }

    override fun refresh() {
        for (i in 0 until LooperEngine.LANES) refreshLane(i)
        run.active = host.playing
        run.text = if (host.playing) "STOP" else "RUN"
    }

    override fun onFrame(playing: Boolean) {
        run.active = playing
        run.text = if (playing) "STOP" else "RUN"
        for (i in 0 until LooperEngine.LANES) {
            val lane = looper.lanes[i]
            playPads[i].active = lane.on
            playPads[i].text = if (lane.on && !lane.audible && playing) "WAIT" else "PLAY"
        }
    }

    private companion object {
        val BEATS = floatArrayOf(2f, 4f, 8f, 16f, 32f)
        val BARS = listOf("1/2", "1", "2", "4", "8")
    }
}

/** The loop's waveform with its slices or beats and the playhead. */
class LoopWave(private val lane: LoopLane) : Widget() {
    override val interactive = false

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, Color(0x161616), Color(0x363636))
        val clip: LoopClip? = lane.clip
        if (clip == null) {
            g.textCentered("pick a loop in LOOP, or ADD LOOP", x + w / 2, y + h / 2 + 4f, font(10f, false), Colors.inkMuted)
            return
        }
        val px = x + 4f; val pw = w - 8f; val mid = y + h / 2; val amp = h / 2 - 5f
        val queued = lane.on && !lane.audible
        // Beat lines (bars brighter) and, in SLICE mode, the slice grid.
        val beats = lane.beats
        g.color = Color(0x2C2C2C)
        if (!lane.tape) {
            val n = (beats / lane.sliceBeats).roundToInt()
            for (i in 0 until n) g.fill(Rectangle2D.Float(px + i * pw / n, y + 3f, 1f, h - 6f))
        }
        var b = 0f
        while (b < beats) {
            g.color = if (b % 4f == 0f) Color(0x66592F) else Color(0x3A3A3A)
            g.fill(Rectangle2D.Float(px + b / beats * pw, y + 3f, if (b % 4f == 0f) 1.6f else 1f, h - 6f))
            b += 1f
        }
        // Peaks.
        val peaks = clip.peaks
        val shift = lane.shift * 0.25f / beats
        g.color = if (lane.audible) Colors.teal else Color(0x4E8A90)
        val cols = pw.toInt()
        for (c in 0 until cols) {
            var u = c / pw + shift
            if (u >= 1f) u -= 1f
            val pk = peaks[(u * (peaks.size - 1)).toInt().coerceIn(0, peaks.size - 1)]
            val hh = max(0.8f, pk * amp)
            g.fill(Rectangle2D.Float(px + c, mid - hh, 1f, hh * 2))
        }
        if (queued) { g.color = Colors.live; g.stroke = BasicStroke(1.6f); g.draw(Rectangle2D.Float(x + 1f, y + 1f, w - 2f, h - 2f)); g.stroke = BasicStroke(1f) }
        if (lane.audible) {
            val pos = (lane.position - shift).let { if (it < 0f) it + 1f else it }
            g.color = Colors.accent
            g.fill(Rectangle2D.Float(px + pos * pw - 1f, y + 2f, 2.2f, h - 4f))
        }
    }
}
