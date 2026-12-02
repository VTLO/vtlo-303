package com.vtlo.loopz.ui

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A thing on the scene: it paints itself and takes pointers (each finger has an id, so several can play at once). */
abstract class Ctl {
    var x = 0f; var y = 0f; var w = 0f; var h = 0f
    var visible = true
    open val interactive = true
    fun place(x: Float, y: Float, w: Float, h: Float): Ctl { this.x = x; this.y = y; this.w = w; this.h = h; return this }
    open fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h
    abstract fun paint(g: Gfx)
    /** @return true to receive the drag and release of this pointer. */
    open fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean = false
    open fun drag(id: Int, px: Float, py: Float) {}
    open fun release(id: Int, px: Float, py: Float) {}
    open fun wheel(px: Float, py: Float, steps: Int) {}
}

/** A button: momentary or toggle, with a lamp. */
class Btn(
    var label: () -> String,
    val onDown: () -> Unit = {},
    val onUp: () -> Unit = {},
    val lit: () -> Boolean = { false },
    val litColor: Int = C.accent,
    val textSize: Float = 10f,
    val style: Int = 0, // 0 flat, 1 big round-rect transport
) : Ctl() {
    private var down = false

    override fun paint(g: Gfx) {
        val on = lit()
        val bg = if (down) Argb.rgb(0x55555A) else if (on) Argb.mix(C.panel2, litColor, 0.85f) else Argb.rgb(0x2E2E32)
        g.color(bg); g.fillRound(x, y, w, h, 4f)
        g.color(if (on) litColor else C.edge); g.strokeRound(x, y, w, h, 4f, 1.2f)
        val ink = if (on) Argb.rgb(0x101010) else C.ink
        g.color(ink)
        val s = label()
        var size = textSize
        while (size > 6f && g.textWidth(s, size, true) > w - 6f) size -= 0.5f
        g.text(s, x + w / 2, y + h / 2 + size * 0.36f, size, true, 1)
    }

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean { down = true; onDown(); return true }
    override fun release(id: Int, px: Float, py: Float) { if (down) { down = false; onUp() } }
}

/** A rotary knob: chrome cap with a white pointer, a lit ring, drag up or down, double tap to reset. */
class Knob(
    val label: String,
    var value: Float,
    val default: Float,
    val ring: Int,
    val format: (Float) -> String = { "" },
    val onChange: (Float) -> Unit,
) : Ctl() {
    private var lastY = 0f
    private var dragging = -1
    /** When set, the knob shows this value (so presets and other controls move it) unless it is being dragged. */
    var source: (() -> Float)? = null
    var labelFn: (() -> String)? = null

    override fun paint(g: Gfx) {
        source?.let { if (dragging < 0) value = it() }
        val cx = x + w / 2
        val r = min(w * 0.34f, (h - 22f) * 0.5f)
        val cy = y + h * 0.5f + 4f
        g.color(C.muted); g.text(labelFn?.invoke() ?: label, cx, y + 9f, 8f, true, 1)
        // The scale: 270 degrees, the lit part from the centre (bipolar) or from the left (default 0).
        g.color(Argb.rgb(0x3A3A3E)); g.strokeArc(cx, cy, r + 4f, 135f, 270f, 2.4f)
        val a0 = if (default > 0.01f) 270f else 135f
        val a1 = 135f + 270f * value
        g.color(ring)
        if (default > 0.01f) g.strokeArc(cx, cy, r + 4f, min(a0, a1), abs(a1 - a0), 2.8f) else g.strokeArc(cx, cy, r + 4f, 135f, 270f * value, 2.8f)
        g.color(Argb.rgb(0x08080A)); g.fillCircle(cx, cy, r + 0.5f)
        g.color(C.knob); g.fillCircle(cx, cy, r - 1.5f)
        g.color(Argb.rgb(0x3A3A40)); g.fillCircle(cx, cy - 1f, r - 4f)
        val ang = Math.toRadians((135f + 270f * value).toDouble())
        g.color(C.chrome)
        g.line(cx + cos(ang).toFloat() * r * 0.3f, cy + sin(ang).toFloat() * r * 0.3f, cx + cos(ang).toFloat() * (r - 2f), cy + sin(ang).toFloat() * (r - 2f), 2.4f)
        val f = format(value)
        if (f.isNotEmpty()) { g.color(if (dragging >= 0) C.accent else C.muted); g.text(f, cx, y + h - 1f, 8f, false, 1) }
    }

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean {
        if (clicks >= 2) { set(default); return false }
        dragging = id; lastY = py
        return true
    }

    override fun drag(id: Int, px: Float, py: Float) {
        if (id != dragging) return
        set(value + (lastY - py) / 110f)
        lastY = py
    }

    override fun release(id: Int, px: Float, py: Float) { if (id == dragging) dragging = -1 }
    override fun wheel(px: Float, py: Float, steps: Int) = set(value - steps * 0.04f)

    fun set(v: Float) { val n = v.coerceIn(0f, 1f); if (n != value) { value = n; onChange(n) } }
}

/** A vertical fader with a black cap and a white line, like a mixer's line fader. */
class VFader(var value: Float, val color: Int, val onChange: (Float) -> Unit, val topIsOne: Boolean = true, val ticks: Boolean = true) : Ctl() {
    private var drag = -1

    private fun fromY(py: Float) = ((py - y - 12f) / (h - 24f)).coerceIn(0f, 1f).let { if (topIsOne) 1f - it else it }

    override fun paint(g: Gfx) {
        val cx = x + w / 2
        g.color(Argb.rgb(0x050506)); g.fillRound(cx - 3f, y + 4f, 6f, h - 8f, 3f)
        if (ticks) { g.color(Argb.rgb(0x606064)); for (i in 0..10) { val ty = y + 12f + (h - 24f) * i / 10f; g.fillRect(cx - 12f, ty, 5f, 1f); g.fillRect(cx + 7f, ty, 5f, 1f) } }
        val t = if (topIsOne) 1f - value else value
        val cy = y + 12f + (h - 24f) * t
        g.color(Argb.rgb(0x000000)); g.fillRound(cx - 12f, cy - 11f, 24f, 22f, 3f)
        g.color(Argb.rgb(0x2C2C30)); g.fillRound(cx - 11f, cy - 10f, 22f, 8f, 2f)
        g.color(Argb.rgb(0xF2F2F2)); g.fillRect(cx - 11f, cy - 1f, 22f, 2.4f)
        g.color(color); g.fillRect(cx - 11f, cy + 5f, 22f, 2f)
    }

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean { drag = id; set(fromY(py)); return true }
    override fun drag(id: Int, px: Float, py: Float) { if (id == drag) set(fromY(py)) }
    override fun release(id: Int, px: Float, py: Float) { if (id == drag) drag = -1 }
    override fun wheel(px: Float, py: Float, steps: Int) = set(value - steps * 0.04f * (if (topIsOne) 1 else -1))
    fun set(v: Float) { val n = v.coerceIn(0f, 1f); if (n != value) { value = n; onChange(n) } }
}

/** The crossfader: a horizontal fader. */
class HFader(var value: Float, val onChange: (Float) -> Unit) : Ctl() {
    private var drag = -1

    private fun fromX(px: Float) = ((px - x - 16f) / (w - 32f)).coerceIn(0f, 1f)

    override fun paint(g: Gfx) {
        val cy = y + h / 2
        g.color(Argb.rgb(0x050506)); g.fillRound(x + 4f, cy - 3f, w - 8f, 6f, 3f)
        g.color(Argb.rgb(0x606064)); for (i in 0..8) g.fillRect(x + 16f + (w - 32f) * i / 8f, cy - 9f, 1f, 4f)
        val cx = x + 16f + (w - 32f) * value
        g.color(Argb.rgb(0x000000)); g.fillRound(cx - 12f, cy - 10f, 24f, 20f, 3f)
        g.color(Argb.rgb(0x2C2C30)); g.fillRound(cx - 11f, cy - 9f, 22f, 7f, 2f)
        g.color(Argb.rgb(0xF2F2F2)); g.fillRect(cx - 1.2f, cy - 9f, 2.4f, 18f)
    }

    override fun press(id: Int, px: Float, py: Float, clicks: Int): Boolean {
        if (clicks >= 2) { set(0.5f); return false }
        drag = id; set(fromX(px)); return true
    }
    override fun drag(id: Int, px: Float, py: Float) { if (id == drag) set(fromX(px)) }
    override fun release(id: Int, px: Float, py: Float) { if (id == drag) drag = -1 }
    override fun wheel(px: Float, py: Float, steps: Int) = set(value + steps * 0.04f)
    fun set(v: Float) { val n = v.coerceIn(0f, 1f); if (n != value) { value = n; onChange(n) } }
}

/** A vertical LED meter (green, amber, red) for a level 0..1 (peak). */
class Meter(val level: () -> Float) : Ctl() {
    override val interactive = false

    override fun paint(g: Gfx) {
        val v = level()
        val db = if (v < 1e-4f) -80f else 20f * Math.log10(v.toDouble()).toFloat()
        val f = ((db + 42f) / 42f).coerceIn(0f, 1f)
        val segs = 14
        val sh = (h - 2f) / segs
        for (i in 0 until segs) {
            val on = (i + 1f) / segs <= f
            val c = if (i >= segs - 2) C.red else if (i >= segs - 5) C.accent else C.green
            g.color(if (on) c else Argb.rgb(0x1E1E22))
            g.fillRect(x, y + h - (i + 1) * sh, w, sh - 1.4f)
        }
    }
}

/** A horizontal level bar with a label (output level, gain reduction). [fromRight] fills from the right (gain reduction). */
class HBar(val label: String, val level: () -> Float, val db: Boolean = true, val range: Float = 42f, val color: Int = C.green) : Ctl() {
    override val interactive = false
    override fun paint(g: Gfx) {
        g.color(C.muted); g.text(label, x, y + h - 2f, 8f, true, 0)
        val bx = x + 44f; val bw = w - 44f
        g.color(Argb.rgb(0x1E1E22)); g.fillRound(bx, y, bw, h, 3f)
        val v = level()
        val f = if (db) { val d = if (v < 1e-4f) -80f else 20f * Math.log10(v.toDouble()).toFloat(); ((d + range) / range).coerceIn(0f, 1f) } else (v / range).coerceIn(0f, 1f)
        g.color(if (db && f > 0.93f) C.red else if (db && f > 0.78f) C.accent else color)
        if (f > 0.01f) g.fillRound(bx, y, bw * f, h, 3f)
    }
}

/** A plain panel with a title. */
class Panel(val title: String, val sub: () -> String = { "" }) : Ctl() {
    override val interactive = false
    override fun paint(g: Gfx) {
        g.color(C.mixer); g.fillRound(x, y, w, h, 6f)
        g.color(C.edge); g.strokeRound(x, y, w, h, 6f, 1f)
        g.color(C.ink); g.text(title, x + 12f, y + 17f, 10.5f, true, 0)
        val t = sub(); if (t.isNotEmpty()) { g.color(C.muted); g.text(t, x + w - 12f, y + 17f, 9f, false, 2) }
    }
}
