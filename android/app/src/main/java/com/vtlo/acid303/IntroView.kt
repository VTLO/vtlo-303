package com.vtlo.acid303

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.vtlo.intro.Intro

/** The opening animation ([Intro]) over the whole app. A tap skips it; [onDone] removes it. */
class IntroView(context: Context, private val onDone: () -> Unit) : View(context) {
    private val picture: Bitmap = Intro.picture().use { BitmapFactory.decodeStream(it) }
    private val textured = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val flat = Paint()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val path = Path()
    private var start = 0L
    private var done = false

    init {
        isClickable = true // nothing underneath gets the touches while it plays
        // Textured, tinted vertices are only drawn by hardware canvases from Android 10.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && start != 0L) {
            start = minOf(start, SystemClock.uptimeMillis() - (Intro.SKIP_TO * 1000).toLong())
            performClick()
        }
        return true
    }

    override fun onDraw(canvas: Canvas) {
        if (done) return
        if (start == 0L) start = SystemClock.uptimeMillis()
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        if (t >= Intro.DURATION) { done = true; post(onDone); return }
        val w = width.toFloat(); val h = height.toFloat()
        alpha = Intro.overlayAlpha(t)
        canvas.drawColor(0xFF070707.toInt())
        Intro.diagrams(t, w, h, object : Intro.Pen {
            override fun line(points: FloatArray, color: Int, width: Float) {
                stroke.color = color
                stroke.strokeWidth = width
                canvas.drawPath(trace(points, false), stroke)
            }

            override fun dot(x: Float, y: Float, radius: Float, color: Int) {
                fill.color = color
                canvas.drawCircle(x, y, radius, fill)
            }

            override fun text(s: String, x: Float, y: Float, size: Float, color: Int) {
                fill.color = color
                fill.textSize = size
                canvas.drawText(s, x, y, fill)
            }
        })
        for (piece in Intro.pieces(t, w, h)) piece(canvas, piece, w, h)
        postInvalidateOnAnimation()
    }

    private fun piece(canvas: Canvas, piece: Intro.Piece, w: Float, h: Float) {
        val n = piece.triangles.size * 3
        val xy = FloatArray(n * 2)
        val uv = FloatArray(n * 2)
        val shade = IntArray(n * 2) // drawVertices wants as many colours as coordinates
        val sheen = IntArray(n * 2)
        val a = (piece.alpha * 255).toInt()
        piece.triangles.forEachIndexed { i, tri ->
            tri.xy.copyInto(xy, i * 6)
            for (k in 0 until 6) uv[i * 6 + k] = tri.uv[k] * (if (k % 2 == 0) picture.width else picture.height)
            val grey = ((1 - (1 - tri.light) * 0.85f) * 255).toInt()
            for (v in 0 until 3) {
                shade[i * 3 + v] = (a shl 24) or (grey shl 16) or (grey shl 8) or grey
                sheen[i * 3 + v] = ((tri.light * tri.light * 0.13f * a).toInt() shl 24) or 0xFFFFFF
            }
        }
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, xy, 0, uv, 0, shade, 0, null, 0, 0, textured)
        flat.color = -1
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, n * 2, xy, 0, null, 0, sheen, 0, null, 0, 0, flat)
        stroke.color = ((130 * piece.alpha).toInt() shl 24) or 0xFFA12E
        stroke.strokeWidth = minOf(w, h) / 600f
        piece.outline.forEach { canvas.drawPath(trace(it, false), stroke) }
    }

    private fun trace(p: FloatArray, close: Boolean): Path {
        path.rewind()
        path.moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) path.lineTo(p[i], p[i + 1])
        if (close) path.close()
        return path
    }
}
