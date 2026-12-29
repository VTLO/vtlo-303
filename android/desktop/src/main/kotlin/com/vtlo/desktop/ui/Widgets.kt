package com.vtlo.desktop.ui

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.geom.RoundRectangle2D
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The palette: neutral dark greys with one orange for what is on or selected, teal for values and the
 * playhead, pink for emphasis (an accented hit, a clip) and a periwinkle for audio. Flat surfaces, thin edges.
 */
object Colors {
    val chassis = Color(0x2F2F2F)
    val panel = Color(0x2A2A2A)
    val panelShade = Color(0x242424)
    val panelEdge = Color(0x3E3E3E)
    val panelHeader = Color(0x1F1F1F)
    val ink = Color(0xD4D4D4)
    val inkMuted = Color(0x8A8A8A)
    val accent = Color(0xFF9F2E)
    val teal = Color(0x22C7D2)
    val pink = Color(0xF2487F)
    val yellow = Color(0xF5D04A)
    val audio = Color(0x9B97F6)
    /** Kept for the widgets that always called the highlight colour "red". */
    val red = accent
    val ledOn = accent
    val ledOff = Color(0x4A4034)
    val knobBody = Color(0x1C1C1C)
    val knobRim = Color(0x4E4E4E)
    val pointer = Color(0xE9E9E9)
    val keyWhite = Color(0xCFCFCF)
    val keyWhitePressed = Color(0x8FDCE2)
    val keyBlack = Color(0x101010)
    val keyBlackPressed = Color(0x1B8E96)
    val keyLabel = Color(0x585858)
    val button = Color(0x3A3A3A)
    val buttonPressed = Color(0x4D4D4D)
    val buttonText = Color(0xDADADA)
    val onAccent = Color(0x141414)
    val panelText = Color(0xA8A8A8)
    val display = Color(0x0F0F0F)

    // The light "device" look: grey cards with dark text, yellow for what is on, cyan value arcs.
    val lightPanel = Color(0xC8C8C8)
    val lightHeader = Color(0xB6B6B6)
    val lightEdge = Color(0x8A8A8A)
    val lightInk = Color(0x1E1E1E)
    val lightMuted = Color(0x4A4A4A)
    val lightButton = Color(0xDCDCDC)
    val lightButtonDown = Color(0xBDBDBD)
    val lightTrack = Color(0xA6A6A6)
    val live = Color(0xF7B73C)
    val liveDown = Color(0xDFA02A)
    val arc = Color(0x3FD3E3)
}

/**
 * Which parts of the page are light device cards: widgets look up their own position to pick the light or the dark
 * drawing, so a knob or a button looks right whichever kind of panel it sits on. Set by the window before painting.
 */
object Surface {
    @Volatile var panels: List<PanelBox> = emptyList()
    fun isLight(x: Float, y: Float): Boolean = panels.lastOrNull { it.contains(x, y) }?.light == true
}

fun font(size: Float, bold: Boolean = true): Font = Font(Font.SANS_SERIF, if (bold) Font.BOLD else Font.PLAIN, 1).deriveFont(size)

fun Graphics2D.textCentered(text: String, cx: Float, baseline: Float, f: Font, c: Color) {
    font = f
    color = c
    drawString(text, cx - fontMetrics.stringWidth(text) / 2f, baseline)
}

fun Graphics2D.textLeft(text: String, x: Float, baseline: Float, f: Font, c: Color) {
    font = f
    color = c
    drawString(text, x, baseline)
}

/** Shrinks [size] until [text] fits [width]. */
fun Graphics2D.fit(text: String, size: Float, width: Float, bold: Boolean = true): Font {
    var s = size
    while (s > 6f && getFontMetrics(font(s, bold)).stringWidth(text) > width) s -= 0.5f
    return font(s, bold)
}

fun Graphics2D.roundRect(x: Float, y: Float, w: Float, h: Float, r: Float, fill: Color?, stroke: Color? = null, width: Float = 1f) {
    val rr = RoundRectangle2D.Float(x, y, w, h, r * 2, r * 2)
    if (fill != null) {
        color = fill; fill(rr)
    }
    if (stroke != null) {
        color = stroke; this.stroke = BasicStroke(width); draw(rr)
    }
}

fun Graphics2D.dot(cx: Float, cy: Float, r: Float, c: Color) {
    color = c
    fill(Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2))
}

/** Mouse event in design coordinates. */
class Press(val x: Float, val y: Float, val right: Boolean, val clicks: Int, val shift: Boolean)

/** A control on the scaled canvas, positioned in design units. */
abstract class Widget {
    /** True when this widget sits on a light device card. */
    protected fun onLight() = Surface.isLight(x + w / 2, y + h / 2)

    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f
    open val interactive = true
    open val tooltip: String? get() = null

    fun place(x: Float, y: Float, w: Float, h: Float): Widget {
        this.x = x; this.y = y; this.w = w; this.h = h
        return this
    }

    fun contains(px: Float, py: Float) = px >= x && px < x + w && py >= y && py < y + h

    abstract fun paint(g: Graphics2D)
    /** @return true to capture the drag that follows. */
    open fun press(p: Press): Boolean = false
    open fun drag(px: Float, py: Float) {}
    open fun release(px: Float, py: Float) {}
    open fun wheel(steps: Int) {}
}

/** Titled panel background; the title may change (selected pad, track…). */
class PanelBox(var title: () -> String) : Widget() {
    override val interactive = false

    /** Parameter devices are light cards; sequencers, pads, keyboards and displays are dark. */
    val light: Boolean
        get() {
            val t = title()
            return DARK_TITLES.none { t.startsWith(it) }
        }

    override fun paint(g: Graphics2D) {
        val clip = g.clip
        if (light) {
            g.roundRect(x, y, w, h, 6f, Colors.lightPanel, Colors.lightEdge)
            g.clip(RoundRectangle2D.Float(x, y, w, h, 12f, 12f))
            g.color = Colors.lightHeader
            g.fillRect(x.toInt(), y.toInt(), w.toInt() + 1, 22)
            g.color = Colors.lightEdge
            g.fillRect(x.toInt(), y.toInt() + 22, w.toInt() + 1, 1)
            g.clip = clip
            g.dot(x + 13f, y + 11f, 5.4f, Colors.lightInk)
            g.dot(x + 13f, y + 11f, 4.2f, Colors.accent)
            g.textLeft(title(), x + 25f, y + 15f, font(10.5f), Colors.lightInk)
        } else {
            g.roundRect(x, y, w, h, 6f, Colors.panel, Colors.panelEdge)
            g.clip(RoundRectangle2D.Float(x, y, w, h, 12f, 12f))
            g.color = Colors.panelHeader
            g.fillRect(x.toInt(), y.toInt(), w.toInt() + 1, 22)
            g.clip = clip
            g.dot(x + 13f, y + 11f, 4f, Colors.accent)
            g.textLeft(title(), x + 24f, y + 15f, font(10.5f), Colors.ink)
        }
    }

    private companion object {
        val DARK_TITLES = listOf("SEQUENCER", "KEYBOARD", "STEP", "PATTERN", "UTILITY", "PADS", "LOUDNESS", "VOICE  →", "FILTER")
    }
}

/** The dark-on-light version of a text colour used on the dark chassis. */
fun lightOf(c: Color): Color = when (c) {
    Colors.inkMuted, Colors.panelText -> Colors.lightMuted
    Colors.accent -> Color(0xA85A00)
    Colors.ink, Colors.buttonText -> Colors.lightInk
    else -> c
}

class TextBox(var text: () -> String, val size: Float, val color: Color, val bold: Boolean = true) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) = g.textLeft(text(), x, y + h * 0.8f, font(size, bold), if (onLight()) lightOf(color) else color)
}

/** Seven-segment style tempo readout. */
class BpmDisplay(var value: () -> Int) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, Colors.display, Colors.panelEdge)
        g.textCentered("%3d".format(value()), x + w / 2, y + h * 0.72f, Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(h * 0.52f), Colors.accent)
        g.textCentered("BPM", x + w / 2, y + h - 4f, font(7.5f), Colors.inkMuted)
    }
}

/** Rotary knob: drag up/down, mouse wheel, double-click resets; shift for fine moves. */
class Knob(
    val label: String,
    var default: Float,
    private val format: (Float) -> String,
    private val onChange: (Float) -> Unit,
    var detents: Int = 0,
) : Widget() {
    var value = default
        private set
    private var dragging = false
    private var lastY = 0f
    private var accum = 0f

    /** Told when the knob is taken (true) and let go (false): knob automation records in between. */
    var onGrab: ((Boolean) -> Unit)? = null
    /** A dot by the knob: it has a recorded lane. */
    var marked = false
    private var wheeledAt = 0L

    /** The scroll wheel has no release: the knob is let go once it has rested a moment. */
    fun settle() {
        if (wheeledAt != 0L && System.currentTimeMillis() - wheeledAt > 300) {
            wheeledAt = 0L
            onGrab?.invoke(false)
        }
    }

    override val tooltip get() = "$label: ${format(value)} — drag or scroll, double-click to reset"

    fun set(v: Float, fromUser: Boolean = false) {
        var nv = v.coerceIn(0f, 1f)
        if (detents > 1) nv = (nv * (detents - 1)).roundToInt().toFloat() / (detents - 1)
        if (nv == value) return
        value = nv
        if (fromUser) onChange(nv)
    }

    override fun paint(g: Graphics2D) {
        val light = onLight()
        val cx = x + w / 2
        val r = min(w * 0.3f, (h - 34f) * 0.38f)
        val cy = y + 16f + (h - 34f) / 2
        g.textCentered(label, cx, y + 11f, g.fit(label, 10f, w - 2, false), if (light) Colors.lightMuted else Colors.inkMuted)
        val ar = r * 1.22f
        g.stroke = BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = if (light) Colors.lightTrack else Color(0x3A3A3A)
        g.draw(Arc2D.Float(cx - ar, cy - ar, ar * 2, ar * 2, 225f, -270f, Arc2D.OPEN))
        g.color = if (dragging) (if (light) Colors.liveDown else Colors.accent) else (if (light) Colors.arc else Colors.teal)
        if (value > 0.004f) g.draw(Arc2D.Float(cx - ar, cy - ar, ar * 2, ar * 2, 225f, -270f * value, Arc2D.OPEN))
        g.dot(cx, cy, r, if (light) Color(0xD9D9D9) else Colors.knobBody)
        g.stroke = BasicStroke(1.4f)
        g.color = if (light) Color(0x5E5E5E) else Colors.knobRim
        g.draw(Ellipse2D.Float(cx - r + 0.7f, cy - r + 0.7f, (r - 0.7f) * 2, (r - 0.7f) * 2))
        val a = Math.toRadians(225.0 - 270.0 * value)
        g.stroke = BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        g.color = if (dragging) (if (light) Colors.liveDown else Colors.accent) else (if (light) Colors.lightInk else Colors.pointer)
        g.draw(Line2D.Double(cx + cos(a) * r * 0.2, cy - sin(a) * r * 0.2, cx + cos(a) * r * 0.82, cy - sin(a) * r * 0.82))
        if (marked) g.dot(cx + ar, cy - ar, 3f, Colors.red)
        val txt = format(value)
        g.textCentered(txt, cx, y + h - 4f, g.fit(txt, 11f, w - 2f, false), if (dragging) (if (light) Color(0xA85A00) else Colors.accent) else (if (light) Colors.lightInk else Colors.ink))
    }

    override fun press(p: Press): Boolean {
        if (p.clicks >= 2) {
            onGrab?.invoke(true)
            set(default, true)
            onGrab?.invoke(false)
            return false
        }
        onGrab?.invoke(true)
        dragging = true
        lastY = p.y
        accum = 0f
        return true
    }

    override fun drag(px: Float, py: Float) {
        val d = (lastY - py) / 200f
        lastY = py
        if (detents > 1) {
            accum += d
            val step = 1f / (detents - 1)
            while (accum >= step * 0.6f) { set(value + step, true); accum -= step * 0.6f }
            while (accum <= -step * 0.6f) { set(value - step, true); accum += step * 0.6f }
        } else {
            set(value + d, true)
        }
    }

    override fun release(px: Float, py: Float) {
        dragging = false
        onGrab?.invoke(false)
    }

    override fun wheel(steps: Int) {
        if (wheeledAt == 0L) onGrab?.invoke(true)
        wheeledAt = System.currentTimeMillis()
        val step = if (detents > 1) 1f / (detents - 1) else 0.02f
        set(value - steps * step, true)
    }
}

/** Hardware-style button, optional LED; right-click runs [onRight] when set. */
class Pad(
    var text: String,
    private val led: Boolean = false,
    private val dark: Boolean = true,
    var hint: String? = null,
    private val onRight: (() -> Unit)? = null,
    private val onClick: () -> Unit,
) : Widget() {
    var active = false
    private var down = false

    override val tooltip get() = hint

    override fun paint(g: Graphics2D) {
        if (onLight()) {
            // On a light card: a light button with a dark label; yellow when on.
            val bg = when {
                active -> if (down) Colors.liveDown else Colors.live
                down -> Colors.lightButtonDown
                else -> Colors.lightButton
            }
            g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 4f, bg, if (active) Color(0xB07A12) else Colors.lightEdge)
            g.textCentered(text, x + w / 2, y + h / 2 + 4.5f, g.fit(text, 12f, w - 10), Colors.lightInk)
            return
        }
        // Flat buttons; what is on is filled with the accent colour and carries dark text.
        val bg = when {
            active -> if (down) Color(0xE08A22) else Colors.accent
            down -> Colors.buttonPressed
            dark -> Colors.button
            else -> Color(0x333333)
        }
        g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 4f, bg, if (active) null else Color(0x242424))
        g.textCentered(text, x + w / 2, y + h / 2 + 4.5f, g.fit(text, 12f, w - 10), if (active) Colors.onAccent else if (dark) Colors.buttonText else Colors.ink)
    }

    override fun press(p: Press): Boolean {
        if (p.right) {
            onRight?.invoke()
            return false
        }
        down = true
        return true
    }

    override fun release(px: Float, py: Float) {
        if (down && contains(px, py)) onClick()
        down = false
    }
}

/** 303 step: playhead LED, number, note, accent/slide flags. */
class NoteStep(val index: Int, private val onClick: () -> Unit, private val onRight: () -> Unit) : Widget() {
    var note = ""
    var gate = false
    var accent = false
    var slide = false
    var selected = false
    var playing = false
    var inLength = true

    override val tooltip get() = "Step ${index + 1}: click to select, right-click toggles the gate"

    override fun paint(g: Graphics2D) {
        val fill = when {
            !inLength -> Color(0x1F1F1F)
            gate -> Color(0x3A3A3A)
            else -> Color(0x2C2C2C)
        }
        g.roundRect(x + 2, y + 2, w - 4, h - 4, 4f, fill, if (selected) Colors.accent else Color(0x242424), if (selected) 2.2f else 1f)
        val cx = x + w / 2
        if (playing) g.roundRect(x + 2, y + 2, w - 4, 4f, 2f, Colors.teal)
        g.textCentered("${index + 1}", cx, y + h * 0.36f, font(9f, false), Colors.inkMuted)
        g.textCentered(if (gate) note else "—", cx, y + h * 0.66f, font(13f), if (gate) Colors.ink else Colors.inkMuted)
        if (gate && (accent || slide)) {
            val tag = if (accent && slide) "ACC SLD" else if (accent) "ACC" else "SLD"
            g.textCentered(tag, cx, y + h - 6f, g.fit(tag, 9f, w - 6), if (accent) Colors.accent else Colors.teal)
        }
    }

    override fun press(p: Press): Boolean {
        if (p.right) onRight() else onClick()
        return false
    }
}

/** Drum/sampler grid step: grey off, dark on, red accent; groups of four alternate. */
class GridStep(val step: Int, private val name: () -> String, private val onClick: () -> Unit, private val onRight: () -> Unit) : Widget() {
    var on = false
    var accent = false
    var playing = false
    var inLength = true

    override val tooltip get() = "${name()} step ${step + 1}: click on/off, right-click accent"

    override fun paint(g: Graphics2D) {
        var fill = when {
            accent -> Colors.pink
            on -> Colors.accent
            (step / 4) % 2 == 0 -> Color(0x383838)
            else -> Color(0x2F2F2F)
        }
        if (!inLength) fill = Color(fill.red, fill.green, fill.blue, 70)
        g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 3f, fill)
        if (playing) {
            g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 3f, Color(Colors.teal.red, Colors.teal.green, Colors.teal.blue, if (on) 120 else 55), Colors.teal, 1.6f)
        }
    }

    override fun press(p: Press): Boolean {
        if (p.right) onRight() else onClick()
        return false
    }
}

/** Step numbers with the playhead LED. */
class Ruler(var current: () -> Int, var length: () -> Int) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        val cw = w / 16
        for (i in 0 until 16) {
            val cx = x + (i + 0.5f) * cw
            g.dot(cx - 7f, y + h / 2, 3f, if (i == current()) Colors.teal else Color(0x3A3A3A))
            g.textLeft("${i + 1}", cx - 2f, y + h / 2 + 3.5f, font(9f, false), if (i < length()) Colors.ink else Colors.panelEdge)
        }
    }
}

/** Track selector with hit LED and a small tag; red outline when selected. */
/** A drop-down: a caption, the current choice and a chevron; a click opens the list. */
class Dropdown(private val caption: String, private val value: () -> String, override val tooltip: String?, private val onOpen: (Dropdown) -> Unit) : Widget() {
    private var down = false

    override fun paint(g: Graphics2D) {
        val light = onLight()
        g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 4f, if (light) (if (down) Colors.lightButtonDown else Colors.lightButton) else (if (down) Colors.buttonPressed else Colors.button), if (light) Colors.lightEdge else Color(0x242424))
        g.textLeft(caption, x + 8f, y + 12f, font(8f, false), if (light) Colors.lightMuted else Colors.panelText)
        g.textLeft(value(), x + 8f, y + h - 9f, g.fit(value(), 12f, w - 30f), if (light) Colors.lightInk else Colors.buttonText)
        val cx = x + w - 11f
        val cy = y + h - 12f
        g.color = if (light) Colors.lightMuted else Colors.panelText
        g.fill(java.awt.geom.Path2D.Float().apply { moveTo(cx - 3.5f, cy - 2f); lineTo(cx + 3.5f, cy - 2f); lineTo(cx, cy + 2.5f); closePath() })
    }

    override fun press(p: Press): Boolean { down = true; return true }
    override fun release(px: Float, py: Float) {
        if (down && contains(px, py)) onOpen(this)
        down = false
    }
}

class TrackPad(private val onClick: () -> Unit) : Widget() {
    var name = ""
    var tag = ""
    var selected = false
    var lit = false

    override val tooltip get() = "$name ($tag kit): click to select and hear it"

    override fun paint(g: Graphics2D) {
        g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 4f, if (lit) Colors.buttonPressed else Colors.button,
            if (selected) Colors.accent else Color(0x242424), if (selected) 2.2f else 1f)
        g.dot(x + 10f, y + h / 2, 3.5f, if (lit) Colors.teal else Color(0x555555))
        val f = font(8f, false)
        g.font = f
        val tw = g.fontMetrics.stringWidth(tag)
        g.textLeft(name, x + 18f, y + h / 2 + 4.5f, g.fit(name, min(12f, h * 0.45f), w - 26f - tw), Colors.buttonText)
        g.textLeft(tag, x + w - 6f - tw, y + h / 2 + 3f, f, Colors.panelText)
    }

    override fun press(p: Press): Boolean {
        onClick()
        return false
    }
}

/** One-octave keyboard; drag across keys for glissando. */
class Keys(private val onDown: (Int) -> Unit, private val onUp: () -> Unit) : Widget() {
    var highlighted = -1
    var octave = ""
    private var pressed = -1
    private val white = intArrayOf(0, 2, 4, 5, 7, 9, 11, 12)
    private val black = intArrayOf(1, 3, 6, 8, 10)
    private val blackPos = floatArrayOf(1f, 2f, 4f, 5f, 6f)
    private val names = arrayOf("C", "D", "E", "F", "G", "A", "B", "C")

    override val tooltip get() = "Sets the selected step's note (computer keys Z S X D C V G B H N J M ,)"

    private fun keyAt(px: Float, py: Float): Int {
        val ww = w / 8
        if (py < y + h * 0.6f) {
            for (i in black.indices) {
                val cx = x + blackPos[i] * ww
                if (abs(px - cx) <= ww * 0.32f) return black[i]
            }
        }
        return white[((px - x) / ww).toInt().coerceIn(0, 7)]
    }

    override fun paint(g: Graphics2D) {
        val ww = w / 8
        for (i in 0 until 8) {
            val k = white[i]
            g.roundRect(x + i * ww + 1, y, ww - 2, h, 4f, if (pressed == k) Colors.keyWhitePressed else Colors.keyWhite)
            if (highlighted == k) g.dot(x + i * ww + ww / 2, y + h - 30f, 5f, Colors.accent)
            val label = if (i == 0) names[i] + octave else if (i == 7) names[i] + (octave.toIntOrNull()?.plus(1) ?: "") else names[i]
            g.textCentered(label, x + i * ww + ww / 2, y + h - 10f, font(10f, false), Colors.keyLabel)
        }
        for (i in black.indices) {
            val k = black[i]
            val cx = x + blackPos[i] * ww
            g.roundRect(cx - ww * 0.3f, y, ww * 0.6f, h * 0.6f, 4f, if (pressed == k) Colors.keyBlackPressed else Colors.keyBlack)
            if (highlighted == k) g.dot(cx, y + h * 0.6f - 12f, 4f, Colors.accent)
        }
    }

    override fun press(p: Press): Boolean {
        pressed = keyAt(p.x, p.y)
        onDown(pressed)
        return true
    }

    override fun drag(px: Float, py: Float) {
        val k = keyAt(px.coerceIn(x, x + w - 1), py)
        if (k != pressed) {
            pressed = k
            onDown(k)
        }
    }

    override fun release(px: Float, py: Float) {
        pressed = -1
        onUp()
    }
}

/** Sample waveform with draggable trim markers and playhead; shows a recording live. */
class Waveform(private val onTrim: (Float, Float) -> Unit) : Widget() {
    private var data: FloatArray? = null
    private var columns = FloatArray(0)
    private var columnsFor = -1f
    var start = 0f
    var end = 1f
    var playhead = -1f
    var label = ""
    var recording: Triple<FloatArray, Int, Int>? = null
    private var dragging = 0

    override val tooltip get() = if (data == null) null else "Drag the red markers to trim"

    fun setSample(d: FloatArray?, s: Float, e: Float) {
        if (d !== data) columnsFor = -1f
        data = d
        start = min(s, e); end = max(s, e)
    }

    private fun rebuild() {
        val d = data ?: return
        val cols = w.toInt().coerceAtLeast(1)
        columns = FloatArray(cols * 2)
        for (c in 0 until cols) {
            val a = (c.toLong() * d.size / cols).toInt()
            val b = max(a + 1, ((c + 1).toLong() * d.size / cols).toInt()).coerceAtMost(d.size)
            var lo = 0f
            var hi = 0f
            for (i in a until b) {
                if (d[i] < lo) lo = d[i]
                if (d[i] > hi) hi = d[i]
            }
            columns[c * 2] = lo; columns[c * 2 + 1] = hi
        }
        columnsFor = w
    }

    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 6f, Colors.display)
        val mid = y + h / 2
        val amp = h * 0.45f
        g.stroke = BasicStroke(1f)
        val rec = recording
        if (rec != null) {
            val (ov, count, cap) = rec
            g.color = Colors.ledOn
            for (i in 0 until min(count, ov.size)) {
                val px = x + i.toFloat() / cap * w
                g.draw(Line2D.Float(px, mid - ov[i] * amp, px, mid + ov[i] * amp))
            }
            g.textLeft("● REC", x + 8f, y + 16f, font(11f), Colors.ledOn)
            return
        }
        val d = data
        if (d == null) {
            g.textCentered("EMPTY · REC OR LOAD", x + w / 2, mid + 4f, font(10f, false), Colors.panelText)
            return
        }
        if (columnsFor != w) rebuild()
        val sx = x + start * w
        val ex = x + end * w
        for (c in 0 until columns.size / 2) {
            val px = x + c
            g.color = if (px in sx..ex) Colors.audio else Color(0x4A4880)
            g.draw(Line2D.Float(px, mid - columns[c * 2 + 1] * amp, px, mid - columns[c * 2] * amp))
        }
        g.color = Color(0, 0, 0, 120)
        g.fill(java.awt.geom.Rectangle2D.Float(x, y, sx - x, h))
        g.fill(java.awt.geom.Rectangle2D.Float(ex, y, x + w - ex, h))
        g.stroke = BasicStroke(2f)
        g.color = Colors.ledOn
        g.draw(Line2D.Float(sx, y, sx, y + h))
        g.draw(Line2D.Float(ex, y, ex, y + h))
        g.dot(sx, y + 6f, 5f, Colors.ledOn)
        g.dot(ex, y + h - 6f, 5f, Colors.ledOn)
        if (playhead in 0f..1f) {
            g.color = Colors.keyWhite
            g.stroke = BasicStroke(1.5f)
            g.draw(Line2D.Float(x + playhead * w, y, x + playhead * w, y + h))
        }
        g.textLeft(label, x + 8f, y + 15f, font(10f, false), Colors.panelText)
    }

    override fun press(p: Press): Boolean {
        if (data == null || recording != null) return false
        val f = ((p.x - x) / w).coerceIn(0f, 1f)
        dragging = if (abs(f - start) <= abs(f - end)) 1 else 2
        drag(p.x, p.y)
        return true
    }

    override fun drag(px: Float, py: Float) {
        val f = ((px - x) / w).coerceIn(0f, 1f)
        if (dragging == 1) start = min(f, end - 0.002f).coerceAtLeast(0f)
        if (dragging == 2) end = max(f, start + 0.002f).coerceAtMost(1f)
        onTrim(start, end)
    }

    override fun release(px: Float, py: Float) {
        dragging = 0
    }
}

/** Sampler pad: number, sample name, hit LED, dot when it has steps. */
class SamplePad(val pad: Int, private val onClick: () -> Unit) : Widget() {
    var name = ""
    var empty = true
    var selected = false
    var lit = false
    var hasSteps = false

    override val tooltip get() = "Pad ${pad + 1}: click to select and play (keys Q W E R / A S D F)"

    override fun paint(g: Graphics2D) {
        g.roundRect(x + 2, y + 2, w - 4, h - 4, 4f, if (lit) Colors.buttonPressed else Colors.button,
            if (selected) Colors.accent else Color(0x242424), if (selected) 2.2f else 1f)
        g.dot(x + w - 10f, y + 10f, 3.5f, if (lit) Colors.teal else Color(0x555555))
        if (hasSteps) g.dot(x + w - 10f, y + h - 10f, 2.5f, Colors.panelText)
        g.textLeft("${pad + 1}", x + 9f, y + h * 0.45f, font(13f), Colors.buttonText)
        val label = if (empty) "EMPTY" else name
        g.textLeft(label, x + 9f, y + h * 0.82f, g.fit(label, 9f, w - 22, false), if (empty) Colors.knobRim else Colors.panelText)
    }

    override fun press(p: Press): Boolean {
        onClick()
        return false
    }
}

/** Input level, −48 dB to 0 dB. */
class Meter(var level: () -> Float) : Widget() {
    override val interactive = false
    override fun paint(g: Graphics2D) {
        g.roundRect(x, y, w, h, 4f, Colors.display)
        val l = level()
        val db = if (l <= 1e-5f) -96.0 else 20 * Math.log10(l.toDouble())
        val f = ((db + 48) / 48).coerceIn(0.0, 1.0).toFloat()
        val c = if (f > 0.94f) Colors.pink else if (f > 0.75f) Colors.yellow else Colors.teal
        if (f > 0f) g.roundRect(x + 3, y + 3, (w - 6) * f, h - 6, 2f, c)
    }
}

/** A part's switch in the mix: a power dot, its name and a slim level meter, like a rack device header. */
class PartToggle(var text: String, private val level: () -> Float, override val tooltip: String?, private val onClick: () -> Unit) : Widget() {
    var on = true
    private var down = false

    override fun paint(g: Graphics2D) {
        g.roundRect(x + 1.5f, y + 1.5f, w - 3, h - 3, 4f, if (down) Colors.buttonPressed else Color(0x252525), Color(0x333333))
        g.dot(x + 8f, y + h / 2, 3.2f, if (on) Colors.accent else Color(0x555555))
        g.textLeft(text, x + 14f, y + h / 2 + 3.5f, font(9f), if (on) Colors.ink else Colors.inkMuted)
        // The meter: teal, yellow near the top, pink at the clip.
        val mx = x + w - 6.5f
        val mh = h - 10f
        g.roundRect(mx, y + 5f, 3.5f, mh, 1.5f, Color(0x161616))
        val l = level()
        val db = if (l <= 1e-5f) -96.0 else 20 * Math.log10(l.toDouble())
        val f = ((db + 48) / 48).coerceIn(0.0, 1.0).toFloat()
        if (f > 0f) g.roundRect(mx, y + 5f + mh * (1f - f), 3.5f, mh * f, 1.5f, if (f > 0.94f) Colors.pink else if (f > 0.75f) Colors.yellow else Colors.teal)
    }

    override fun press(p: Press): Boolean {
        down = true
        return true
    }

    override fun release(px: Float, py: Float) {
        if (down && contains(px, py)) onClick()
        down = false
    }
}

/**
 * Two-faced emblem flipping around its vertical axis (robot / winking smiley). Decorative only: it is not
 * interactive, so clicks and drags pass straight through it.
 */
class Coin : Widget() {
    override val interactive = false
    private val front = face("coin_front.png")
    private val back = face("coin_back.png")
    private val start = System.nanoTime()

    override fun paint(g: Graphics2D) {
        val t = ((System.nanoTime() - start) / 1_000_000L % PERIOD_MS).toDouble() / PERIOD_MS
        draw(g, x + w / 2f, y + h / 2f, min(w, h) / 2f, (2.0 * Math.PI * t).toFloat())
    }

    /** Draws the coin turned by [angle] radians around its vertical axis (also used by the guide). */
    fun draw(g: Graphics2D, cx: Float, cy: Float, r: Float, angle: Float) {
        val c = cos(angle)
        val s = sin(angle)
        val half = r * max(abs(c), 0.04f)
        val edge = 2f * r * 0.035f * s
        g.color = RIM
        g.fill(Ellipse2D.Float(cx - half + edge, cy - r, 2f * half, 2f * r))
        val img = if (c >= 0f) front else back
        if (img != null) {
            val old = g.getRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION)
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            val tx = java.awt.geom.AffineTransform().apply {
                translate((cx - half).toDouble(), (cy - r).toDouble())
                scale(2.0 * half / img.width, 2.0 * r / img.height)
            }
            g.drawImage(img, tx, null)
            if (old != null) g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, old)
        }
        val dim = ((1f - abs(c)) * 120f).toInt()
        if (dim > 0) {
            g.color = Color(0, 0, 0, dim)
            g.fill(Ellipse2D.Float(cx - half, cy - r, 2f * half, 2f * r))
        }
    }

    private companion object {
        const val PERIOD_MS = 4000L
        val RIM = Color(0x46, 0x22, 0x0F)
        fun face(name: String): java.awt.image.BufferedImage? {
            // Decode in memory: the default disk cache creates a temp file for every read.
            javax.imageio.ImageIO.setUseCache(false)
            return Coin::class.java.getResourceAsStream("/coin/$name")?.use(javax.imageio.ImageIO::read)
        }
    }
}
