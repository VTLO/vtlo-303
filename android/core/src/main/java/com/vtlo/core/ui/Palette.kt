package com.vtlo.core.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View

object Palette {
    // The light "device" look: grey cards with dark text, yellow for what is on, cyan value arcs.
    val lightPanel = Color.parseColor("#C8C8C8")
    val lightHeader = Color.parseColor("#B6B6B6")
    val lightEdge = Color.parseColor("#8A8A8A")
    val lightInk = Color.parseColor("#1E1E1E")
    val lightMuted = Color.parseColor("#4A4A4A")
    val lightButton = Color.parseColor("#DCDCDC")
    val lightButtonDown = Color.parseColor("#BDBDBD")
    val lightTrack = Color.parseColor("#A6A6A6")
    val live = Color.parseColor("#F7B73C")
    val liveDown = Color.parseColor("#DFA02A")
    val arc = Color.parseColor("#3FD3E3")

    /** The tag of a light device card: views inside it draw in the light style. */
    const val LIGHT_TAG = "light-panel"


    val chassis = Color.parseColor("#2F2F2F")
    val panel = Color.parseColor("#2A2A2A")
    val panelShade = Color.parseColor("#242424")
    val panelEdge = Color.parseColor("#3E3E3E")
    val panelHeader = Color.parseColor("#1F1F1F")
    val ink = Color.parseColor("#D4D4D4")
    val inkMuted = Color.parseColor("#8A8A8A")
    /** The one highlight colour: what is on, selected or being dragged. */
    val accent = Color.parseColor("#FF9F2E")
    val teal = Color.parseColor("#22C7D2")
    val pink = Color.parseColor("#F2487F")
    val yellow = Color.parseColor("#F5D04A")
    val audio = Color.parseColor("#9B97F6")
    val red = accent
    val ledOn = accent
    val ledOff = Color.parseColor("#4A4034")
    val knobBody = Color.parseColor("#1C1C1C")
    val knobRim = Color.parseColor("#4E4E4E")
    val knobPointer = Color.parseColor("#E9E9E9")
    val keyWhite = Color.parseColor("#CFCFCF")
    val keyWhitePressed = Color.parseColor("#8FDCE2")
    val keyBlack = Color.parseColor("#101010")
    val keyBlackPressed = Color.parseColor("#1B8E96")
    val keyLabel = Color.parseColor("#585858")
    val buttonDark = Color.parseColor("#3A3A3A")
    val buttonLight = Color.parseColor("#333333")
    val buttonDarkPressed = Color.parseColor("#4D4D4D")
    val buttonText = Color.parseColor("#DADADA")
    val onAccent = Color.parseColor("#141414")
    val panelText = Color.parseColor("#A8A8A8")
    val display = Color.parseColor("#0F0F0F")
}

fun View.dp(v: Float): Float = v * resources.displayMetrics.density
fun View.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpi(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun View.sp(v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)

fun textPaint(color: Int, size: Float, bold: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    this.color = color
    textSize = size
    textAlign = Paint.Align.CENTER
    typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    letterSpacing = 0.06f
}

private val NOTE_NAMES = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

fun noteName(midi: Int): String = NOTE_NAMES[midi % 12] + (midi / 12 - 1)

/** True when this view sits inside a light device card (see [devicePanel]). */
fun View.onLightPanel(): Boolean {
    var p = parent
    while (p is View) {
        if (p.tag == Palette.LIGHT_TAG) return true
        p = p.parent
    }
    return false
}
