package com.vtlo.desktop.ui

import com.vtlo.acid303.StudioEngine
import com.vtlo.master.MasterChain
import com.vtlo.master.MasterParam
import com.vtlo.master.MasterPresets
import com.vtlo.master.MasterSection
import com.vtlo.viz.SpectrumAnalyzer
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.Graphics2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import kotlin.math.max
import kotlin.math.min

/**
 * The mastering page: the last stage before the speakers. A five-block chain (EQ, compressor, saturation, stereo,
 * limiter) with an output gain, live displays of what each block does, and loudness meters (LUFS) to master to.
 */
class MasterScreen(host: Host) : Screen(host) {
    private val engine = host.studio.engine
    private val chain = engine.master
    private val knobs = HashMap<MasterParam, Knob>()
    private val switches = HashMap<MasterSection, DeviceSwitch>()
    private val presetPads = ArrayList<Pad>()
    private lateinit var bypassPad: Pad
    private lateinit var run: Pad

    init {
        val t = TOP
        add(TextBox({ "VTLO MASTER" }, 22f, Colors.panelText), 16f, t + 4, 300f, 28f)
        add(TextBox({ "MASTERING  ·  THE LAST STAGE BEFORE THE SPEAKERS" }, 10f, Colors.red), 16f, t + 32, 420f, 14f)
        MasterPresets.ALL.forEachIndexed { i, p ->
            presetPads.add(add(Pad(p.name, dark = false, hint = "${p.name}: ${p.blurb}") { apply(p) }, 392f + i * 64f, t + 6, 60f, 46f))
        }
        bypassPad = add(Pad("BYPASS", led = true, hint = "Hear the mix without the mastering chain") { chain.bypass = !chain.bypass; refresh() }, 722f, t + 6, 100f, 46f)
        run = add(Pad("RUN", led = true, hint = "Start/stop all instruments (Space)") { host.toggleTransport() }, 842f, t + 6, 150f, 46f)

        val y1 = t + 60
        // ── EQ ──
        device(MasterSection.EQ, 8f, y1, 392f, 226f)
        add(EqDisplay(chain, engine.masterTap, host.studio.sampleRate), 18f, y1 + 28, 372f, 92f)
        knob(MasterParam.LOW_CUT, 12f, y1 + 124, 74f)
        knob(MasterParam.LOW, 86f, y1 + 124, 74f)
        knob(MasterParam.MID, 160f, y1 + 124, 74f)
        knob(MasterParam.MID_FREQ, 234f, y1 + 124, 80f)
        knob(MasterParam.HIGH, 314f, y1 + 124, 74f)
        // ── Compressor ──
        device(MasterSection.COMP, 408f, y1, 384f, 226f)
        add(CompDisplay(chain), 418f, y1 + 28, 364f, 92f)
        val cp = listOf(MasterParam.THRESHOLD, MasterParam.RATIO, MasterParam.ATTACK, MasterParam.RELEASE, MasterParam.MAKEUP, MasterParam.MIX)
        cp.forEachIndexed { i, p -> knob(p, 410f + i * 63.5f, y1 + 124, 63.5f) }
        // ── Output ──
        add(PanelBox { "OUTPUT" }, 800f, y1, 192f, 226f)
        add(PeakMeters({ chain.peakL }, { chain.peakR }), 810f, y1 + 30, 62f, 184f)
        knob(MasterParam.OUTPUT, 880f, y1 + 28, 106f, 106f)
        add(Readout("PEAK", { peakText() }), 884f, y1 + 142, 100f, 34f)
        add(Readout("LUFS", { lufs(chain.momentaryLufs) }, big = true), 884f, y1 + 178, 100f, 38f)

        // ── Saturation, stereo, limiter ──
        val y2 = y1 + 234
        device(MasterSection.SAT, 8f, y2, 190f, 150f)
        knob(MasterParam.DRIVE, 12f, y2 + 26, 88f, 118f)
        knob(MasterParam.TONE, 102f, y2 + 26, 92f, 118f)
        device(MasterSection.STEREO, 206f, y2, 340f, 150f)
        knob(MasterParam.WIDTH, 210f, y2 + 26, 86f, 118f)
        knob(MasterParam.BASS_MONO, 296f, y2 + 26, 86f, 118f)
        add(CorrelationMeter { chain.correlation }, 392f, y2 + 38f, 146f, 96f)
        device(MasterSection.LIMIT, 554f, y2, 438f, 150f)
        knob(MasterParam.PUSH, 558f, y2 + 26, 90f, 118f)
        knob(MasterParam.CEILING, 648f, y2 + 26, 90f, 118f)
        add(GrMeter("COMPRESSOR", { chain.compReduction }, 12f), 750f, y2 + 38f, 232f, 40f)
        add(GrMeter("LIMITER", { chain.limitReduction }, 12f), 750f, y2 + 88f, 232f, 40f)

        // ── Loudness ──
        val y3 = y2 + 158
        add(PanelBox { "LOUDNESS  ·  MOMENTARY (LUFS) OVER THE LAST MINUTE" }, 8f, y3, 984f, 122f)
        add(LoudnessGraph(chain), 18f, y3 + 28, 700f, 86f)
        add(Readout("MOMENTARY", { lufs(chain.momentaryLufs) }, big = true), 730f, y3 + 30, 120f, 40f)
        add(Readout("INTEGRATED", { lufs(chain.integratedLufs) }, big = true), 860f, y3 + 30, 124f, 40f)
        add(Pad("RESET", dark = false, hint = "Restart the integrated loudness measurement") { chain.resetMeters() }, 730f, y3 + 78f, 120f, 34f)
        add(TextBox({ "-14 streaming · -9 club" }, 9f, Colors.inkMuted, bold = false), 860f, y3 + 92f, 128f, 14f)
    }

    private fun knob(p: MasterParam, x: Float, y: Float, w: Float, h: Float = 100f) {
        knobs[p] = add(Knob(p.label, p.default, { v -> p.text(v) }, { v -> chain.set(p, v) }), x, y, w, h)
    }

    private fun device(s: MasterSection, x: Float, y: Float, w: Float, h: Float) {
        add(PanelBox { s.label }, x, y, w, h)
        switches[s] = add(DeviceSwitch({ chain.isOn(s) }, "Switch ${s.label} on or off") { chain.setOn(s, !chain.isOn(s)) }, x + 5f, y + 2f, 18f, 18f)
    }

    private fun apply(p: MasterPresets.Preset) {
        MasterPresets.apply(chain, p)
        refresh()
        host.toast("${p.name}: ${p.blurb}")
    }

    private fun peakText(): String {
        val v = max(chain.peakL, chain.peakR)
        return if (v < 1e-4f) "-inf" else String.format("%.1f dB", 20 * Math.log10(v.toDouble()))
    }

    private fun lufs(v: Float) = if (v <= -69f) "-inf" else String.format("%.1f", v)

    override fun refresh() {
        MasterParam.entries.forEach { knobs[it]?.set(chain.get(it)) }
        bypassPad.active = chain.bypass
        run.active = host.playing
        run.text = if (host.playing) "STOP" else "RUN"
    }

    override fun onFrame(playing: Boolean) {
        run.active = playing
        run.text = if (playing) "STOP" else "RUN"
        bypassPad.active = chain.bypass
    }
}

// ─── Widgets ─────────────────────────────────────────────

/** The device's power button: lit orange when the block is on. */
class DeviceSwitch(private val on: () -> Boolean, override val tooltip: String?, private val onClick: () -> Unit) : Widget() {
    override fun paint(g: Graphics2D) {
        val light = onLight()
        g.dot(x + w / 2, y + h / 2, 6.4f, if (light) Colors.lightInk else Color(0x555555))
        g.dot(x + w / 2, y + h / 2, 5.2f, if (on()) Colors.accent else (if (light) Color(0xA0A0A0) else Color(0x555555)))
    }
    override fun press(p: Press): Boolean { onClick(); return false }
}

private val DISPLAY_BG = Color(0x161616)
private val DISPLAY_EDGE = Color(0x363636)
private val DISPLAY_GRID = Color(0x2C2C2C)

private fun dbText(v: Int) = if (v > 0) "+$v" else "$v"

/** The EQ response (yellow) over the live spectrum of the mix (teal), on a log frequency axis. */
class EqDisplay(private val chain: MasterChain, private val tap: com.vtlo.viz.SignalTap, rate: Int) : Widget() {
    override val interactive = false
    private val spec = SpectrumAnalyzer(rate, bands = 72)
    private val curve = FloatArray(160)
    private var last = 0L

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, DISPLAY_BG, DISPLAY_EDGE)
        val now = System.nanoTime()
        if (now - last > 12_000_000L) { last = now; spec.update(tap) }
        val px = x + 6f; val pw = w - 12f; val py = y + 6f; val ph = h - 20f
        // Grid: ±6, ±12 dB and decades.
        g.color = DISPLAY_GRID
        for (d in intArrayOf(-12, -6, 0, 6, 12)) g.fill(Rectangle2D.Float(px, py + ph / 2 - d / 12f * ph / 2, pw, 1f))
        for ((hz, label) in listOf(50.0 to "50", 100.0 to "100", 500.0 to "500", 1000.0 to "1k", 5000.0 to "5k", 10000.0 to "10k")) {
            val gx = px + (Math.log10(hz / 20.0) / 3.0).toFloat() * pw
            g.color = DISPLAY_GRID
            g.fill(Rectangle2D.Float(gx, py, 1f, ph))
            g.textLeft(label, gx + 2f, y + h - 4f, font(7f, false), Colors.inkMuted)
        }
        g.textLeft("+12", px + 2f, py + 8f, font(7f, false), Colors.inkMuted)
        g.textLeft("-12", px + 2f, py + ph - 2f, font(7f, false), Colors.inkMuted)
        // The spectrum, faint, behind.
        val n = spec.bands
        g.paint = GradientPaint(0f, py, Color(34, 199, 210, 120), 0f, py + ph, Color(34, 199, 210, 20))
        for (b in 0 until n) {
            val hz = spec.hzOf(b)
            val bx = px + (Math.log10(hz / 20.0) / 3.0).toFloat() * pw
            val v = spec.levels[b]
            if (v > 0.01f) g.fill(Rectangle2D.Float(bx - pw / n / 2, py + ph * (1 - v), pw / n, ph * v))
        }
        g.paint = null
        // The response curve.
        chain.eqCurve(curve)
        val path = Path2D.Float()
        for (i in curve.indices) {
            val cx = px + i / (curve.size - 1f) * pw
            val cy = py + ph / 2 - (curve[i].coerceIn(-12f, 12f) / 12f) * ph / 2
            if (i == 0) path.moveTo(cx, cy) else path.lineTo(cx, cy)
        }
        g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Colors.accent
        g.draw(path)
        g.stroke = BasicStroke(1f)
    }
}

/** The compressor: its transfer curve with the live input level riding on it, and the gain reduction history. */
class CompDisplay(private val chain: MasterChain) : Widget() {
    override val interactive = false
    private val history = FloatArray(220)
    private var pos = 0
    private var last = 0L

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, DISPLAY_BG, DISPLAY_EDGE)
        val now = System.nanoTime()
        if (now - last > 30_000_000L) { last = now; history[pos % history.size] = chain.compReduction; pos++ }
        // Transfer curve: input -48..0 dB across, output -48..0 up.
        val s = h - 14f
        val px = x + 8f; val py = y + 7f
        g.color = DISPLAY_GRID
        for (i in 0..4) { g.fill(Rectangle2D.Float(px + i * s / 4, py, 1f, s)); g.fill(Rectangle2D.Float(px, py + i * s / 4, s, 1f)) }
        g.color = Color(0x3C3C3C)
        g.draw(java.awt.geom.Line2D.Float(px, py + s, px + s, py))
        val path = Path2D.Float()
        for (i in 0..48) {
            val inDb = -48f + i
            val out = chain.compOut(inDb).coerceIn(-48f, 12f)
            val cx = px + (inDb + 48f) / 48f * s
            val cy = py + s - (out + 48f) / 48f * s
            if (i == 0) path.moveTo(cx, cy) else path.lineTo(cx, cy)
        }
        g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Colors.accent
        g.draw(path)
        g.stroke = BasicStroke(1f)
        val inDb = chain.inputDb.coerceIn(-48f, 0f)
        val out = chain.compOut(inDb).coerceIn(-48f, 0f)
        g.dot(px + (inDb + 48f) / 48f * s, py + s - (out + 48f) / 48f * s, 3.6f, Colors.teal)
        g.textLeft("IN", px + s - 12f, py + s + 1f, font(7f, false), Colors.inkMuted)
        // Gain reduction history, scrolling left, growing downwards.
        val gx = px + s + 14f; val gw = x + w - 8f - gx
        g.textLeft("GAIN REDUCTION", gx, py + 8f, font(8f), Colors.inkMuted)
        val base = py + 14f; val gh = s - 14f
        g.color = DISPLAY_GRID
        for (d in intArrayOf(3, 6, 9)) g.fill(Rectangle2D.Float(gx, base + d / 12f * gh, gw, 1f))
        g.paint = GradientPaint(0f, base, Color(34, 199, 210, 150), 0f, base + gh, Color(34, 199, 210, 30))
        val fill = Path2D.Float()
        fill.moveTo(gx, base)
        for (i in 0 until history.size) {
            val v = history[(pos + i) % history.size]
            fill.lineTo(gx + i / (history.size - 1f) * gw, base + (min(v, 12f) / 12f) * gh)
        }
        fill.lineTo(gx + gw, base)
        fill.closePath()
        g.fill(fill)
        g.paint = null
    }
}

/** Two vertical peak meters with hold, in dB. */
class PeakMeters(private val l: () -> Float, private val r: () -> Float) : Widget() {
    override val interactive = false
    private var holdL = 0f; private var holdR = 0f
    private var holdUntil = 0L

    private fun frac(v: Float): Float {
        val db = if (v <= 1e-5f) -96.0 else 20 * Math.log10(v.toDouble())
        return ((db + 54) / 54).coerceIn(0.0, 1.0).toFloat()
    }

    override fun paint(g: Graphics2D) {
        val vl = l(); val vr = r()
        val now = System.currentTimeMillis()
        if (vl >= holdL || vr >= holdR || now > holdUntil) {
            if (vl >= holdL) holdL = vl
            if (vr >= holdR) holdR = vr
            holdUntil = now + 1200
        }
        if (now > holdUntil) { holdL = vl; holdR = vr }
        val bw = 18f
        val top = y + 4f
        val bh = h - 8f
        val values = floatArrayOf(vl, vr)
        val holds = floatArrayOf(holdL, holdR)
        for (i in 0..1) {
            val bx = x + 2f + i * (bw + 4f)
            g.roundRect(bx, top, bw, bh, 2f, DISPLAY_BG)
            val f = frac(values[i])
            val segs = 28
            val sh = bh / segs
            for (s in 0 until segs) {
                val sf = (s + 1f) / segs
                if (sf > f) break
                g.color = if (sf > 0.94f) Colors.pink else if (sf > 0.78f) Colors.yellow else Colors.teal
                g.fill(Rectangle2D.Float(bx + 1.5f, top + bh - (s + 1) * sh + 0.8f, bw - 3f, sh - 1.4f))
            }
            val hf = frac(holds[i])
            if (hf > 0.02f) { g.color = Colors.ink; g.fill(Rectangle2D.Float(bx + 1.5f, top + bh * (1 - hf) - 0.5f, bw - 3f, 1.6f)) }
        }
        val sx = x + 2f + 2 * (bw + 4f) + 1f
        for (db in intArrayOf(0, -6, -12, -24, -48)) g.textLeft(if (db == 0) "0" else "$db", sx, top + bh * (1 - (db + 54) / 54f) + 3f, font(7f, false), Colors.inkMuted)
    }
}

/** A label and a number, in a dark display. */
class Readout(private val label: String, private val text: () -> String, private val big: Boolean = false) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, DISPLAY_BG, DISPLAY_EDGE)
        g.textLeft(label, x + 7f, y + 11f, font(7.5f), Colors.inkMuted)
        val t = text()
        g.textLeft(t, x + 7f, y + h - 6f, g.fit(t, if (big) 17f else 12f, w - 14f), Colors.accent)
    }
}

/** A horizontal gain-reduction bar: grows from the right as the block pulls the level down. */
class GrMeter(private val label: String, private val value: () -> Float, private val range: Float) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        g.textLeft(label + " REDUCTION", x, y + 9f, font(8f), if (onLight()) Colors.lightMuted else Colors.inkMuted)
        val by = y + 14f; val bh = h - 14f
        g.roundRect(x, by, w, bh, 3f, DISPLAY_BG, DISPLAY_EDGE)
        val v = (value() / range).coerceIn(0f, 1f)
        if (v > 0.002f) g.roundRect(x + w - 3f - (w - 6f) * v, by + 3f, (w - 6f) * v, bh - 6f, 2f, Colors.teal)
        for (d in intArrayOf(3, 6, 9)) {
            val gx = x + w - 3f - (w - 6f) * d / range
            g.color = Color(0x4A4A4A)
            g.fill(Rectangle2D.Float(gx, by + 3f, 1f, bh - 6f))
            g.textLeft("$d", gx - 3f, by + bh - 1f + 8f, font(6.5f, false), if (onLight()) Colors.lightMuted else Colors.inkMuted)
        }
        g.textLeft(String.format("%.1f dB", value()), x + 6f, by + bh / 2 + 4f, font(10f), Colors.buttonText)
    }
}

/** The stereo correlation: -1 (out of phase) .. 0 .. +1 (mono). */
class CorrelationMeter(private val value: () -> Float) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        val lm = if (onLight()) Colors.lightMuted else Colors.inkMuted
        g.textLeft("PHASE CORRELATION", x, y + 9f, font(8f), lm)
        val by = y + 20f; val bh = 30f
        g.roundRect(x, by, w, bh, 3f, DISPLAY_BG, DISPLAY_EDGE)
        g.color = Color(0x4A4A4A)
        g.fill(Rectangle2D.Float(x + w / 2, by + 3f, 1f, bh - 6f))
        val v = value().coerceIn(-1f, 1f)
        val cx = x + w / 2 + v * (w / 2 - 6f)
        val c = if (v < 0f) Colors.pink else Colors.teal
        g.roundRect(min(cx, x + w / 2), by + 6f, kotlin.math.abs(cx - (x + w / 2)).coerceAtLeast(2f), bh - 12f, 2f, c)
        g.dot(cx, by + bh / 2, 4f, Colors.ink)
        g.textLeft("-1", x + 2f, by + bh + 10f, font(7.5f, false), lm)
        g.textLeft("0", x + w / 2 - 2f, by + bh + 10f, font(7.5f, false), lm)
        g.textLeft("+1", x + w - 12f, by + bh + 10f, font(7.5f, false), lm)
        g.textLeft(if (v > 0.5f) "MONO-SAFE" else if (v < 0f) "PHASE PROBLEM" else "WIDE", x + 2f, by + bh + 28f, font(9f), if (v < 0f) Color(0xC0225A) else (if (onLight()) Colors.lightInk else Colors.buttonText))
    }
}

/** The momentary loudness over the last minute, with the usual targets. */
class LoudnessGraph(private val chain: MasterChain) : Widget() {
    override val interactive = false
    private val history = FloatArray(600) { -70f } // 100 ms each
    private var pos = 0
    private var last = 0L

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, DISPLAY_BG, DISPLAY_EDGE)
        val now = System.currentTimeMillis()
        if (now - last >= 100) { last = now; history[pos % history.size] = chain.momentaryLufs; pos++ }
        val px = x + 30f; val pw = w - 36f; val py = y + 6f; val ph = h - 12f
        fun yOf(l: Float) = py + ph * (1f - (l + 40f) / 40f).coerceIn(0f, 1f)
        for (l in intArrayOf(-40, -30, -20, -14, -9, 0)) {
            g.color = if (l == -14 || l == -9) Color(0x5B4A22) else DISPLAY_GRID
            g.fill(Rectangle2D.Float(px, yOf(l.toFloat()), pw, 1f))
            g.textLeft("$l", x + 4f, yOf(l.toFloat()) + 3f, font(7f, false), if (l == -14 || l == -9) Colors.accent else Colors.inkMuted)
        }
        val path = Path2D.Float()
        val fill = Path2D.Float()
        var started = false
        for (i in 0 until history.size) {
            val v = history[(pos + i) % history.size]
            val vx = px + i / (history.size - 1f) * pw
            val vy = yOf(v.coerceAtLeast(-40f))
            if (!started) { path.moveTo(vx, vy); fill.moveTo(vx, py + ph); fill.lineTo(vx, vy); started = true } else { path.lineTo(vx, vy); fill.lineTo(vx, vy) }
        }
        fill.lineTo(px + pw, py + ph); fill.closePath()
        g.paint = GradientPaint(0f, py, Color(34, 199, 210, 120), 0f, py + ph, Color(34, 199, 210, 10))
        g.fill(fill)
        g.paint = null
        g.stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = Colors.teal
        g.draw(path)
        g.stroke = BasicStroke(1f)
    }
}
