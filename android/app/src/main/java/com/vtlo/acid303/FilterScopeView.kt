package com.vtlo.acid303

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.vtlo.acid303.dsp.AcidEngine
import com.vtlo.acid303.dsp.Param
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.dp
import com.vtlo.core.ui.dpi
import com.vtlo.core.ui.sp
import com.vtlo.core.ui.textPaint
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The wobble filter drawn like a rack device's response: the 24 dB low-pass over a logarithmic frequency axis,
 * with the closed (orange) and open (pink) positions and the live curve (teal, filled) sweeping between them.
 */
class FilterScopeView(context: Context, private val engine: AcidEngine) : View(context) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.display }
    private val grid = Paint().apply { color = Color.parseColor("#242424"); strokeWidth = dp(1f) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(1.6f) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f) }
    private val label = textPaint(Palette.inkMuted, sp(9f), bold = false).apply { textAlign = Paint.Align.LEFT }
    private val readout = textPaint(Palette.teal, sp(11f), bold = false).apply { textAlign = Paint.Align.LEFT }
    private val mark = textPaint(Palette.teal, sp(9f))
    private val rect = RectF()

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(dpi(200), widthMeasureSpec), resolveSize(dpi(96), heightMeasureSpec))
    }

    private fun db(f: Double, fc: Double, reso: Double): Double {
        val r = f / fc
        val a = sqrt((1 - r * r) * (1 - r * r) + (1.5 - 1.42 * reso).let { it * it } * r * r)
        val b = sqrt((1 - r * r) * (1 - r * r) + 1.44 * r * r)
        return -20 * log10(a * b)
    }

    private fun curve(fc: Double, reso: Double, closeShape: Boolean): Path {
        val p = Path()
        val n = 140
        for (i in 0..n) {
            val f = 20.0 * 1000.0.pow(i / n.toDouble())
            val d = db(f, fc, reso).coerceIn(-48.0, 18.0)
            val x = width * i / n.toFloat()
            val y = height * ((18.0 - d) / 66.0).toFloat()
            if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
        }
        if (closeShape) {
            p.lineTo(width.toFloat(), height.toFloat())
            p.lineTo(0f, height.toFloat())
            p.close()
        }
        return p
    }

    private fun xOf(f: Double) = width * (log10(f.coerceIn(20.0, 20000.0) / 20.0) / 3.0).toFloat()

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(rect, dp(3f), dp(3f), bg)
        for ((f, t) in listOf(100.0 to "100", 1000.0 to "1k", 10000.0 to "10k")) {
            val x = xOf(f)
            canvas.drawLine(x, 0f, x, height.toFloat(), grid)
            canvas.drawText(t, x + dp(3f), height - dp(4f), label)
        }
        canvas.drawLine(0f, height * 18f / 66f, width.toFloat(), height * 18f / 66f, grid)

        val reso = engine.get(Param.RESONANCE).toDouble()
        val depth = engine.get(Param.WOB_DEPTH).toDouble()
        val open = 80.0 * (14000.0 / 80.0).pow(engine.get(Param.CUTOFF).toDouble())
        val closed = (open * 2.0.pow(-depth * 6.0)).coerceAtLeast(12.0)
        val live = open * 2.0.pow(-depth * 6.0 * (1.0 - engine.wobbleOpen))

        for ((fc, c) in listOf(closed to Palette.accent, open to Palette.pink)) {
            fill.color = Color.argb(34, Color.red(c), Color.green(c), Color.blue(c))
            canvas.drawPath(curve(fc, reso, true), fill)
            line.color = Color.argb(200, Color.red(c), Color.green(c), Color.blue(c))
            canvas.drawPath(curve(fc, reso, false), line)
        }
        fill.color = Color.argb(70, Color.red(Palette.teal), Color.green(Palette.teal), Color.blue(Palette.teal))
        canvas.drawPath(curve(live, reso, true), fill)
        line.color = Palette.teal
        line.strokeWidth = dp(2.2f)
        canvas.drawPath(curve(live, reso, false), line)
        line.strokeWidth = dp(1.6f)

        for ((fc, c, t) in listOf(Triple(closed, Palette.accent, "C"), Triple(open, Palette.pink, "O"), Triple(live, Palette.teal, "~"))) {
            val x = xOf(fc)
            val y = height * ((18.0 - db(fc, fc, reso).coerceIn(-48.0, 18.0)) / 66.0).toFloat()
            fill.color = Palette.display
            canvas.drawCircle(x, y, dp(7.5f), fill)
            ring.color = c
            canvas.drawCircle(x, y, dp(7.5f), ring)
            mark.color = c
            canvas.drawText(t, x - mark.measureText(t) / 2f, y + dp(3f), mark)
        }
        canvas.drawText("${live.toInt().coerceAtLeast(1)} Hz", dp(8f), dp(14f), readout)
    }
}
