package com.vtlo.acid303

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import com.vtlo.acid303.dsp.Param
import com.vtlo.core.ui.FitScaleLayout
import com.vtlo.core.ui.FlowGrid
import com.vtlo.core.ui.InstrumentScreen
import com.vtlo.core.ui.KnobView
import com.vtlo.core.ui.PadButton
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.ScreenHost
import com.vtlo.core.ui.devicePanel
import com.vtlo.core.ui.dpi
import com.vtlo.core.ui.textPaint
import com.vtlo.looper.LoopClip
import com.vtlo.looper.LoopLane
import com.vtlo.looper.LoopLibrary
import com.vtlo.looper.LooperEngine
import com.vtlo.sampler.AudioDecoder
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * DLOOPER: four audio loops locked to the studio tempo. Pick a loop (amen breaks, drum and bass loops, ten more free
 * drum loops, or your own), press PLAY: it starts on the next bar and follows the tempo. SLICE keeps the pitch; TAPE speeds
 * the loop up and down like a turntable.
 */
class LooperScreen(host: ScreenHost, private val app: StudioApp) : InstrumentScreen(host) {
    private val looper: LooperEngine get() = app.engine.looper
    private val titles = ArrayList<TextView>()
    private val loopButtons = ArrayList<PadButton>()
    private val playButtons = ArrayList<PadButton>()
    private val modeButtons = ArrayList<PadButton>()
    private val knobs = ArrayList<List<KnobView>>()
    private val waves = ArrayList<LoopWaveView>()
    private lateinit var runButton: PadButton
    private lateinit var bpmText: TextView
    private val decoder = Executors.newSingleThreadExecutor()

    private fun dpi(v: Int) = context.dpi(v)
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    override fun build(landscape: Boolean): View {
        titles.clear(); loopButtons.clear(); playButtons.clear(); modeButtons.clear(); knobs.clear(); waves.clear()
        val content = column().apply { val p = dpi(if (landscape) 8 else 10); setPadding(p, p / 2, p, p) }
        content.addView(header(landscape))
        for (i in 0 until LooperEngine.LANES) content.addView(lanePanel(i, landscape))
        refreshAll()
        if (landscape) return FitScaleLayout(context, dpi(DESIGN_WIDTH_DP)).apply { addView(content) }
        return ScrollView(context).apply { isFillViewport = true; addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    private fun header(landscape: Boolean): View {
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(6), dpi(4), dpi(6), dpi(8)) }
        val names = column()
        names.addView(TextView(context).apply {
            text = "VTLO DLOOPER"; setTextColor(Palette.panelText); textSize = if (landscape) 20f else 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.12f
        })
        names.addView(TextView(context).apply { text = "AUDIO LOOPS  ·  LOCKED TO THE STUDIO TEMPO"; setTextColor(Palette.red); textSize = 10f; letterSpacing = 0.15f })
        top.addView(names, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        top.addView(PadButton(context, "BPM -", dark = false).apply { setOnClickListener { nudge(-1f) } }, LinearLayout.LayoutParams(dpi(58), dpi(48)))
        top.addView(PadButton(context, "BPM +", dark = false).apply { setOnClickListener { nudge(1f) } }, LinearLayout.LayoutParams(dpi(58), dpi(48)).apply { marginStart = dpi(4) })
        top.addView(PadButton(context, "ADD LOOP", dark = false).apply {
            contentDescription = "Add your own loop from a file"
            setOnClickListener { addLoop() }
        }, LinearLayout.LayoutParams(dpi(if (landscape) 96 else 80), dpi(48)).apply { marginStart = dpi(4) })
        bpmText = TextView(context).apply {
            setTextColor(Palette.ledOn); textSize = 22f; typeface = Typeface.MONOSPACE; gravity = Gravity.CENTER
            setPadding(dpi(12), dpi(2), dpi(12), dpi(2))
            background = GradientDrawable().apply { setColor(Palette.display); cornerRadius = dpi(6).toFloat(); setStroke(dpi(1), Palette.knobRim) }
        }
        top.addView(bpmText, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dpi(8) })
        runButton = PadButton(context, "RUN", hasLed = true).apply { setOnClickListener { host.toggleTransport() } }
        top.addView(runButton, LinearLayout.LayoutParams(dpi(if (landscape) 120 else 84), dpi(48)).apply { marginStart = dpi(8) })
        return top
    }

    private fun lanePanel(i: Int, landscape: Boolean): View {
        val lane = looper.lanes[i]
        val panel = devicePanel(context, "LANE ${i + 1}")
        titles.add(panel.getChildAt(0) as TextView)
        val row = LinearLayout(context).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        val left = column()
        val loop = PadButton(context, "LOOP", dark = false).apply {
            contentDescription = "Loop of lane ${i + 1}"
            setOnClickListener { openLoops(this, lane) }
        }
        loopButtons.add(loop)
        left.addView(loop, LinearLayout.LayoutParams(MATCH_PARENT, dpi(44)))
        val buttons = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val play = PadButton(context, "PLAY", hasLed = true, dark = false).apply {
            contentDescription = "Start at the next bar or stop lane ${i + 1}"
            setOnClickListener { lane.on = !lane.on; refreshLane(i) }
        }
        val mode = PadButton(context, "SLICE", dark = false).apply {
            contentDescription = "SLICE keeps the pitch, TAPE follows the tempo like a turntable"
            setOnClickListener { lane.tape = !lane.tape; refreshLane(i) }
        }
        val tempo = PadButton(context, "TEMPO", dark = false).apply {
            contentDescription = "Set the studio tempo to this loop's own tempo"
            setOnClickListener { lane.clip?.bpmFor(lane.beats, looper.sampleRate)?.let { setTempo(it) } }
        }
        playButtons.add(play); modeButtons.add(mode)
        for (b in listOf(play, mode, tempo)) buttons.addView(b, LinearLayout.LayoutParams(0, dpi(44), 1f).apply { marginEnd = dpi(3) })
        left.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dpi(4) })
        row.addView(left, if (landscape) LinearLayout.LayoutParams(dpi(190), WRAP_CONTENT) else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val wave = LoopWaveView(context, lane).also { waves.add(it) }
        row.addView(wave, if (landscape) LinearLayout.LayoutParams(0, dpi(92), 1f).apply { marginStart = dpi(8); marginEnd = dpi(8) }
        else LinearLayout.LayoutParams(MATCH_PARENT, dpi(80)).apply { topMargin = dpi(6) })
        val grid = FlowGrid(context, dpi(48))
        val k = ArrayList<KnobView>()
        fun knob(label: String, def: Float, fmt: (Float) -> String, detents: Int = 0, onChange: (Float) -> Unit) { k.add(KnobView(context, label, def, fmt, onChange, detents).also(grid::addView)) }
        knob("LEVEL", 0.8f, { v -> "${(v * 100).roundToInt()}" }) { lane.level = it }
        knob("PAN", 0.5f, { v -> val p = ((v - 0.5f) * 200).roundToInt(); if (p < 0) "L${-p}" else if (p > 0) "R$p" else "C" }) { lane.pan = it }
        knob("FILTER", 0.5f, { v -> if (v < 0.47f) "LP ${(v / 0.47f * 100).roundToInt()}" else if (v > 0.53f) "HP ${((v - 0.53f) / 0.47f * 100).roundToInt()}" else "OFF" }) { lane.filter = it }
        knob("SPEED", 0.5f, { v -> listOf("1/2", "1", "2")[(v * 2).roundToInt()] }, 3) { lane.speed = (it * 2).roundToInt() }
        knob("SLICE", 0.5f, { v -> listOf("1/8", "1/16", "1/32")[(v * 2).roundToInt()] }, 3) { lane.grid = (it * 2).roundToInt() }
        knob("BARS", 0.25f, { v -> BARS[(v * 4).roundToInt()] }, 5) { lane.beats = BEATS[(it * 4).roundToInt()]; refreshLane(i) }
        knob("SHIFT", 0f, { v -> "${(v * 15).roundToInt()}" }, 16) { lane.shift = (it * 15).roundToInt() }
        knobs.add(k)
        row.addView(grid, if (landscape) LinearLayout.LayoutParams(dpi(420), WRAP_CONTENT) else LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        panel.addView(row)
        return panel
    }

    private fun nudge(d: Float) = setTempo(Param.normToBpm(app.bass.get(Param.TEMPO)) + d)

    private fun setTempo(bpm: Float) {
        val b = bpm.coerceIn(Param.BPM_MIN, Param.BPM_MAX)
        app.bass.set(Param.TEMPO, Param.bpmToNorm(b))
        refreshBpm()
        host.toast("Tempo ${b.roundToInt()} BPM")
    }

    private fun openLoops(anchor: View, lane: LoopLane) {
        val clips = looper.library.all
        PopupMenu(context, anchor).apply {
            menu.add(0, 0, 0, "none (empty lane)")
            clips.forEachIndexed { i, c -> menu.add(0, i + 1, i + 1, "${c.category}   ${c.name}  ·  ${"%.0f".format(c.bpmFor(c.defaultBeats, looper.sampleRate))} BPM") }
            setOnMenuItemClickListener { item ->
                lane.set(if (item.itemId == 0) null else clips[item.itemId - 1])
                if (item.itemId == 0) lane.on = false
                refreshLane(lane.index)
                true
            }
            show()
        }
    }

    private fun addLoop() {
        host.requestOpenAudio { uri ->
            host.toast("Loading…")
            decoder.execute {
                val data = runCatching { AudioDecoder.decode(context, uri, looper.sampleRate, 120) }.getOrNull()
                val name = displayName(uri)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (data == null || data.size < looper.sampleRate / 4) host.toast("Could not read the file")
                    else {
                        val beats = LoopLibrary.guessBeats(data.size.toDouble() / looper.sampleRate)
                        val clip = app.addLoop(name, data, beats)
                        val lane = looper.lanes.firstOrNull { it.clip == null } ?: looper.lanes.last()
                        lane.set(clip)
                        refreshLane(lane.index)
                        host.toast("${clip.name}: ${BARS[BEATS.indexOfFirst { it == beats }.coerceAtLeast(0)]} bar(s), ${"%.0f".format(clip.bpmFor(beats, looper.sampleRate))} BPM. Wrong? Turn BARS")
                    }
                }
            }
        }
    }

    private fun displayName(uri: Uri): String =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0).substringBeforeLast('.') else null
            }
        }.getOrNull() ?: "Loop"

    private fun refreshBpm() {
        if (::bpmText.isInitialized) bpmText.text = "%3d".format(Param.normToBpm(app.bass.get(Param.TEMPO)).roundToInt())
    }

    private fun refreshLane(i: Int) {
        if (i >= titles.size) return
        val lane = looper.lanes[i]
        val c = lane.clip
        titles[i].text = if (c == null) "LANE ${i + 1}" else "LANE ${i + 1} · ${c.name} · ${"%.0f".format(c.bpmFor(lane.beats, looper.sampleRate))} BPM · ${BARS[BEATS.indexOfFirst { it == lane.beats }.coerceAtLeast(0)]} bar"
        loopButtons[i].setLabel(c?.name ?: "LOOP: pick one")
        playButtons[i].active = lane.on
        playButtons[i].setLabel(if (lane.on && !lane.audible && host.transport.playing) "WAIT" else "PLAY")
        modeButtons[i].active = lane.tape
        modeButtons[i].setLabel(if (lane.tape) "TAPE" else "SLICE")
        val k = knobs[i]
        k[0].setValue(lane.level); k[1].setValue(lane.pan); k[2].setValue(lane.filter)
        k[3].setValue(lane.speed / 2f); k[4].setValue(lane.grid / 2f)
        k[5].setValue(BEATS.indexOfFirst { it == lane.beats }.coerceAtLeast(0) / 4f); k[6].setValue(lane.shift / 15f)
        waves[i].invalidate()
    }

    override fun refreshAll() {
        for (i in titles.indices) refreshLane(i)
        refreshBpm()
        onTransportChanged(host.transport.playing)
    }

    override fun onFrame(playing: Boolean) {
        waves.forEach { it.invalidate() }
        for (i in playButtons.indices) {
            val lane = looper.lanes[i]
            val label = if (lane.on && !lane.audible && playing) "WAIT" else "PLAY"
            if (playButtons[i].text != label) playButtons[i].setLabel(label)
        }
    }

    override fun onTransportChanged(playing: Boolean) {
        if (!::runButton.isInitialized) return
        runButton.active = playing
        runButton.setLabel(if (playing) "STOP" else "RUN")
    }

    private companion object {
        const val DESIGN_WIDTH_DP = 900
        val BEATS = floatArrayOf(2f, 4f, 8f, 16f, 32f)
        val BARS = listOf("1/2", "1", "2", "4", "8")
    }
}

/** The loop's waveform with its slices or beats and the playhead. */
class LoopWaveView(context: Context, private val lane: LoopLane) : View(context) {
    private val d = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = textPaint(Palette.inkMuted, 10f * d, false)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h)
        fill.style = Paint.Style.FILL; fill.color = 0xFF161616.toInt(); c.drawRoundRect(r, 4 * d, 4 * d, fill)
        fill.style = Paint.Style.STROKE; fill.strokeWidth = d; fill.color = 0xFF363636.toInt(); c.drawRoundRect(r, 4 * d, 4 * d, fill)
        fill.style = Paint.Style.FILL
        val clip: LoopClip? = lane.clip
        if (clip == null) { c.drawText("pick a loop in LOOP, or ADD LOOP", w / 2, h / 2 + 4 * d, label); return }
        val px = 4 * d; val pw = w - 8 * d; val mid = h / 2; val amp = h / 2 - 5 * d
        val beats = lane.beats
        fill.color = 0xFF2C2C2C.toInt()
        if (!lane.tape) {
            val n = (beats / lane.sliceBeats).roundToInt()
            for (i in 0 until n) c.drawRect(px + i * pw / n, 3 * d, px + i * pw / n + d, h - 3 * d, fill)
        }
        var b = 0f
        while (b < beats) {
            fill.color = if (b % 4f == 0f) 0xFF66592F.toInt() else 0xFF3A3A3A.toInt()
            c.drawRect(px + b / beats * pw, 3 * d, px + b / beats * pw + (if (b % 4f == 0f) 1.6f * d else d), h - 3 * d, fill)
            b += 1f
        }
        val peaks = clip.peaks
        val shift = lane.shift * 0.25f / beats
        fill.color = if (lane.audible) Palette.teal else 0xFF4E8A90.toInt()
        for (x in 0 until pw.toInt()) {
            var u = x / pw + shift
            if (u >= 1f) u -= 1f
            val hh = max(0.8f * d, peaks[(u * (peaks.size - 1)).toInt().coerceIn(0, peaks.size - 1)] * amp)
            c.drawRect(px + x, mid - hh, px + x + 1f, mid + hh, fill)
        }
        if (lane.on && !lane.audible) { fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.6f * d; fill.color = Palette.live; c.drawRect(d, d, w - d, h - d, fill); fill.style = Paint.Style.FILL }
        if (lane.audible) {
            val pos = (lane.position - shift).let { if (it < 0f) it + 1f else it }
            fill.color = Palette.accent
            c.drawRect(px + pos * pw - d, 2 * d, px + pos * pw + 1.2f * d, h - 2 * d, fill)
        }
    }
}
