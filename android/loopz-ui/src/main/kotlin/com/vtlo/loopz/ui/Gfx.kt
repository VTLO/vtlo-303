package com.vtlo.loopz.ui

/**
 * The little drawing interface the whole interface is written against. The desktop app implements it with Java 2D and the
 * Android app with Canvas, so one scene serves both. Colours are ARGB ints, units are the scene's design units, y grows down.
 */
interface Gfx {
    fun save()
    fun restore()
    fun translate(x: Float, y: Float)
    fun rotate(degrees: Float)
    fun scale(s: Float)
    fun clip(x: Float, y: Float, w: Float, h: Float)

    fun color(argb: Int)
    /** Multiplies the opacity of everything drawn until [restore] (0..1). */
    fun alpha(a: Float)

    fun fillRect(x: Float, y: Float, w: Float, h: Float)
    fun fillRound(x: Float, y: Float, w: Float, h: Float, r: Float)
    fun strokeRound(x: Float, y: Float, w: Float, h: Float, r: Float, width: Float)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, width: Float)
    fun fillCircle(cx: Float, cy: Float, r: Float)
    fun strokeCircle(cx: Float, cy: Float, r: Float, width: Float)
    /** An arc from [startDeg] (0 = east, clockwise on screen) sweeping [sweepDeg]. */
    fun strokeArc(cx: Float, cy: Float, r: Float, startDeg: Float, sweepDeg: Float, width: Float)
    fun fillPoly(xs: FloatArray, ys: FloatArray, n: Int)
    fun gradientRect(x: Float, y: Float, w: Float, h: Float, topArgb: Int, bottomArgb: Int)

    /** Draws [s] with its baseline at [y]; [align] 0 = left of x, 1 = centred on x, 2 = right of x. */
    fun text(s: String, x: Float, y: Float, size: Float, bold: Boolean, align: Int)
    fun textWidth(s: String, size: Float, bold: Boolean): Float

    /** Draws a picture (by its resource name) into a rectangle; the source rectangle is in 0..1 of the picture (-1 = all). */
    fun image(name: String, x: Float, y: Float, w: Float, h: Float, sx: Float = 0f, sy: Float = 0f, sw: Float = 1f, sh: Float = 1f)
}

/** The picture sizes the scene needs (width / height), supplied by the host. */
fun interface ImageInfo { fun size(name: String): Pair<Int, Int>? }

object Argb {
    fun rgb(hex: Int) = 0xFF000000.toInt() or hex
    fun mix(a: Int, b: Int, t: Float): Int {
        val u = t.coerceIn(0f, 1f)
        fun c(sh: Int) = (((a shr sh) and 0xff) * (1 - u) + ((b shr sh) and 0xff) * u).toInt() and 0xff
        return (c(24) shl 24) or (c(16) shl 16) or (c(8) shl 8) or c(0)
    }
    fun withAlpha(c: Int, a: Float) = (((c ushr 24) * a).toInt().coerceIn(0, 255) shl 24) or (c and 0xFFFFFF)
}

/** The palette: a dark booth with a cyan deck A, an orange deck B and Pioneer-style chrome knobs. */
object C {
    val bg = Argb.rgb(0x141414)
    val panel = Argb.rgb(0x1F1F1F)
    val panel2 = Argb.rgb(0x262626)
    val edge = Argb.rgb(0x3A3A3A)
    val ink = Argb.rgb(0xE6E6E6)
    val muted = Argb.rgb(0x8C8C8C)
    val deckA = Argb.rgb(0x27B7F0)
    val deckB = Argb.rgb(0xFF7B3A)
    val accent = Argb.rgb(0xF7B73C)
    val green = Argb.rgb(0x3DDC84)
    val red = Argb.rgb(0xF0384A)
    val pink = Argb.rgb(0xF2487F)
    val mixer = Argb.rgb(0x0E0E0E)
    val chrome = Argb.rgb(0xC9C9C9)
    val knob = Argb.rgb(0x2A2A2A)
    fun deck(i: Int) = if (i == 0) deckA else deckB
}
