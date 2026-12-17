package com.vtlo.loopz.ui

import com.vtlo.loopz.BeatFx
import com.vtlo.loopz.LoopzEngine
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * The STUDIO page: the editable effects rack on the left (kind, time, level, feedback, tone, mix, where it is inserted) and the
 * mastering suite on the right (EQ, compressor, colour, width, limiter, output meters, presets).
 */
class StudioPage(private val e: LoopzEngine, dw: Float = LoopzScene.DW) {
    val ctls = ArrayList<Ctl>()
    private val fx = e.fx
    private val m = e.master

    private fun knob(label: String, x: Float, y: Float, ring: Int, def: Float, get: () -> Float, set: (Float) -> Unit, fmt: (Float) -> String): Knob =
        Knob(label, get(), def, ring, fmt, set).also { it.source = get; ctls.add(it.place(x, y, 88f, 78f)) }

    private fun db(v: Float, span: Float) = "%+.1f dB".format((v - 0.5f) * span)

    init {
        // ─── Effects rack ───
        val pw = (dw - 24f) / 2f; val pad = (pw - 484f) / 2f
        val lx = 8f + pad; val top = 38f
        ctls.add(Panel("FX RACK", { "${BeatFx.DIVISIONS[fx.division].label} beat  ·  ${listOf("master", "deck A", "deck B")[fx.target]}" }).place(8f, top, pw, 470f))
        BeatFx.Kind.entries.forEachIndexed { i, k ->
            ctls.add(Btn({ k.label }, onDown = { fx.kind = k }, lit = { fx.kind == k }, litColor = C.accent, textSize = 10f).place(lx + 16f + i * 117f, top + 30f, 111f, 28f))
        }
        ctls.add(label("TIME", lx + 16f, top + 76f))
        BeatFx.DIVISIONS.forEachIndexed { i, d ->
            ctls.add(Btn({ d.label }, onDown = { fx.division = i }, lit = { fx.division == i }, litColor = C.deckA, textSize = 10f).place(lx + 16f + i * 77f, top + 82f, 71f, 26f))
        }
        val ky = top + 118f
        knob("DEPTH", lx + 16f, ky, C.accent, 0.5f, { fx.depth }, { fx.depth = it }) { "%d%%".format((it * 100).toInt()) }
        knob(fx.kind.feedbackName, lx + 114f, ky, C.accent, 0.5f, { fx.feedback }, { fx.feedback = it }) { "%d%%".format((it * 100).toInt()) }
            .labelFn = { fx.kind.feedbackName }
        knob("TONE", lx + 212f, ky, Argb.rgb(0x6FD66F), 0.5f, { fx.tone }, { fx.tone = it }) { if (it < 0.48f) "dark" else if (it > 0.52f) "thin" else "flat" }
        knob("MIX", lx + 310f, ky, C.pink, 0.7f, { fx.mix }, { fx.mix = it }) { "%d%%".format((it * 100).toInt()) }
        ctls.add(label("INSERT ON", lx + 16f, ky + 94f))
        listOf("MASTER", "DECK A", "DECK B").forEachIndexed { i, n ->
            ctls.add(Btn({ n }, onDown = { fx.target = i }, lit = { fx.target == i }, litColor = if (i == 2) C.deckB else if (i == 1) C.deckA else C.green, textSize = 10f).place(lx + 16f + i * 154f, ky + 100f, 148f, 26f))
        }
        ctls.add(Btn({ if (fx.on) "FX ON" else "FX OFF" }, onDown = { fx.on = !fx.on }, lit = { fx.on }, litColor = Argb.rgb(0x3D8BFF), textSize = 13f).place(lx + 16f, ky + 136f, 460f, 30f))
        ctls.add(object : Ctl() {
            override val interactive = false
            override fun paint(g: Gfx) = paintScope(g, lx + 16f, ky + 176f, 452f, 124f)
        })

        // ─── Mastering suite ───
        val rx = 16f + pw + pad
        ctls.add(Panel("MASTERING SUITE", { if (m.on) "on" else "bypassed" }).place(16f + pw, top, pw, 470f))
        ctls.add(Btn({ if (m.on) "ON" else "BYPASS" }, onDown = { m.on = !m.on }, lit = { m.on }, litColor = C.green, textSize = 10f).place(rx + 16f, top + 30f, 80f, 28f))
        listOf("FLAT", "CLUB", "WARM", "LOUD").forEachIndexed { i, n ->
            ctls.add(Btn({ n }, onDown = { m.preset(n) }, textSize = 10f).place(rx + 112f + i * 92f, top + 30f, 86f, 28f))
        }
        var y = top + 68f
        ctls.add(label("EQUALISER", rx + 16f, y + 8f)); ctls.add(label("COLOUR", rx + 306f, y + 8f))
        y += 12f
        knob("LOW", rx + 10f, y, Argb.rgb(0x4FB0FF), 0.5f, { m.low }, { m.low = it }) { db(it, 18f) }
        knob("MID", rx + 98f, y, Argb.rgb(0x6FD66F), 0.5f, { m.mid }, { m.mid = it }) { db(it, 18f) }
        knob("HIGH", rx + 186f, y, Argb.rgb(0xF7B73C), 0.5f, { m.high }, { m.high = it }) { db(it, 18f) }
        knob("DRIVE", rx + 300f, y, C.pink, 0f, { m.drive }, { m.drive = it }) { "%d%%".format((it * 100).toInt()) }
        knob("WIDTH", rx + 388f, y, Argb.rgb(0xB48CFF), 0.5f, { m.width }, { m.width = it }) { "%d%%".format((it * 200).toInt()) }
        y += 86f
        ctls.add(label("COMPRESSOR", rx + 16f, y + 8f))
        ctls.add(Btn({ "ON" }, onDown = { m.compOn = !m.compOn }, lit = { m.compOn }, litColor = C.green, textSize = 8.5f).place(rx + 88f, y - 6f, 34f, 14f))
        y += 12f
        knob("THRESH", rx + 10f, y, C.accent, 0.3f, { m.threshold }, { m.threshold = it }) { "%.0f dB".format(-it * 30f) }
        knob("RATIO", rx + 98f, y, C.accent, 0.25f, { m.ratioK }, { m.ratioK = it }) { "%.1f:1".format(1f + it * 11f) }
        knob("ATTACK", rx + 186f, y, C.accent, 0.15f, { m.attack }, { m.attack = it }) { "%.0f ms".format(1f + it * 59f) }
        knob("RELEASE", rx + 274f, y, C.accent, 0.3f, { m.release }, { m.release = it }) { "%.0f ms".format(30f + it * 470f) }
        knob("MAKEUP", rx + 362f, y, C.accent, 0.25f, { m.makeup }, { m.makeup = it }) { "+%.1f dB".format(it * 12f) }
        y += 80f
        ctls.add(HBar("GR", { m.reductionDb }, db = false, range = 12f, color = C.accent).place(rx + 16f, y, 452f, 9f))
        y += 22f
        ctls.add(label("LIMITER", rx + 16f, y + 8f))
        ctls.add(Btn({ "ON" }, onDown = { m.limiterOn = !m.limiterOn }, lit = { m.limiterOn }, litColor = C.green, textSize = 8.5f).place(rx + 62f, y - 6f, 34f, 14f))
        y += 12f
        knob("CEILING", rx + 10f, y, C.red, 0.1f, { m.ceiling }, { m.ceiling = it }) { "%.1f dB".format(-it * 6f) }
        knob("OUT GAIN", rx + 98f, y, Argb.rgb(0xDDDDDD), 0.5f, { m.gain }, { m.gain = it }) { db(it, 12f) }
        ctls.add(HBar("OUT L", { e.peakL }).place(rx + 200f, y + 12f, 268f, 10f))
        ctls.add(HBar("OUT R", { e.peakR }).place(rx + 200f, y + 30f, 268f, 10f))
        ctls.add(HBar("LIMIT", { m.limitDb }, db = false, range = 9f, color = C.red).place(rx + 200f, y + 48f, 268f, 10f))
    }

    private fun label(t: String, x: Float, y: Float) = object : Ctl() {
        override val interactive = false
        override fun paint(g: Gfx) { g.color(C.muted); g.text(t, x, y, 8.5f, true, 0) }
    }

    /** A drawing of what the effect does: echo taps, reverb rings, the flanger comb, the roll slices. */
    private fun paintScope(g: Gfx, x: Float, y: Float, w: Float, h: Float) {
        g.color(Argb.rgb(0x0A0A0C)); g.fillRound(x, y, w, h, 5f)
        g.color(C.edge); g.strokeRound(x, y, w, h, 5f, 1f)
        val on = if (fx.on) 1f else 0.35f
        val col = Argb.withAlpha(C.accent, on)
        val base = y + h - 14f
        val spacing = (w - 40f) / 8f * (BeatFx.DIVISIONS[fx.division].beats.toFloat() / 2f).coerceIn(0.35f, 1.4f)
        val pulse = 0.75f + 0.25f * fx.wetLevel
        g.save(); g.clip(x + 1f, y + 1f, w - 2f, h - 2f)
        when (fx.kind) {
            BeatFx.Kind.ECHO -> {
                var a = 1f; var k = 0
                while (a > 0.04f && x + 20f + k * spacing < x + w - 10f) {
                    g.color(Argb.withAlpha(if (k == 0) C.ink else C.accent, on * a)); g.fillRound(x + 20f + k * spacing, base - (h - 36f) * a, 8f, (h - 36f) * a, 2f)
                    a *= 0.2f + 0.7f * fx.feedback; k++
                }
            }
            BeatFx.Kind.REVERB -> {
                val n = 3 + (fx.feedback * 8).toInt()
                for (k in 1..n) { g.color(Argb.withAlpha(C.deckA, on * (1f - k / (n + 1f)) * pulse)); g.strokeCircle(x + w / 2, y + h / 2, 10f + k * (h / 2f - 12f) / n * (0.5f + fx.feedback), 1.6f) }
                g.color(Argb.withAlpha(C.ink, on)); g.fillCircle(x + w / 2, y + h / 2, 4f)
            }
            BeatFx.Kind.FLANGER -> {
                val amp = (h * 0.3f) * (0.3f + 0.7f * fx.depth)
                val cycles = 2f + 4f * (BeatFx.DIVISIONS.size - fx.division) / BeatFx.DIVISIONS.size
                for (layer in 0..2) {
                    g.color(Argb.withAlpha(if (layer == 0) C.ink else C.pink, on * (1f - layer * 0.3f)))
                    var px = x + 8f; var py = y + h / 2
                    for (i in 1..120) {
                        val nx = x + 8f + (w - 16f) * i / 120f
                        val ny = y + h / 2 + sin((i / 120f * cycles * 2 * PI + layer * 0.7 * fx.feedback + Time.now / 600.0).toDouble()).toFloat() * amp * (1f - layer * 0.25f)
                        g.line(px, py, nx, ny, 1.6f); px = nx; py = ny
                    }
                }
            }
            BeatFx.Kind.ROLL -> {
                val slices = 2 + fx.division * 2
                val sw = (w - 40f) / slices
                for (k in 0 until slices) {
                    val gate = 1f - 0.7f * (1f - fx.feedback)
                    g.color(Argb.withAlpha(C.accent, on)); g.fillRect(x + 20f + k * sw, y + 20f, sw * gate * 0.85f, h - 40f)
                }
            }
        }
        g.restore()
    }
}
