package com.vtlo.core.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Hardware-style push button with an optional status LED. */
@SuppressLint("ViewConstructor")
open class PadButton(
    context: Context,
    var text: String,
    private val hasLed: Boolean = false,
    private val dark: Boolean = true,
    /** A quiet switch: a power dot shows the state instead of filling the button (the mix switches of the top bar). */
    private val pill: Boolean = false,
) : View(context) {

    var active = false
        set(v) {
            if (field != v) {
                field = v
                if (Build.VERSION.SDK_INT >= 30) stateDescription = if (v) "on" else "off"
                invalidate()
            }
        }

    private val rect = RectF()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(1f); color = Color.parseColor("#242424")
    }
    private val label = textPaint(if (dark) Palette.buttonText else Palette.ink, sp(12f))

    init {
        isClickable = true
        isFocusable = true
        contentDescription = text
        minimumHeight = dpi(48)
        minimumWidth = dpi(48)
    }

    fun setLabel(t: String) {
        text = t
        contentDescription = t
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            resolveSize(dpi(64), widthMeasureSpec),
            resolveSize(dpi(if (hasLed) 56 else 48), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val inset = dp(2f)
        rect.set(inset, inset, width - inset, height - inset)
        if (pill) {
            bg.color = if (isPressed) Palette.buttonDarkPressed else Color.parseColor("#252525")
            canvas.drawRoundRect(rect, dp(4f), dp(4f), bg)
            canvas.drawRoundRect(rect, dp(4f), dp(4f), edge)
            bg.color = if (active) Palette.accent else Color.parseColor("#555555")
            canvas.drawCircle(dp(12f), height / 2f, dp(3.6f), bg)
            label.color = if (active) Palette.ink else Palette.inkMuted
            label.textSize = min(sp(11f), (width - dp(24f)) / max(3f, text.length * 0.62f))
            label.textAlign = Paint.Align.LEFT
            canvas.drawText(text, dp(20f), height / 2f + label.textSize * 0.35f, label)
            label.textAlign = Paint.Align.CENTER
            return
        }
        if (onLightPanel()) {
            // On a light card: a light button with a dark label; yellow when on.
            bg.color = when { active -> if (isPressed) Palette.liveDown else Palette.live; isPressed -> Palette.lightButtonDown; else -> Palette.lightButton }
            edge.color = if (active) Color.parseColor("#B07A12") else Palette.lightEdge
            label.color = Palette.lightInk
            val r = dp(4f)
            canvas.drawRoundRect(rect, r, r, bg)
            canvas.drawRoundRect(rect, r, r, edge)
            label.textSize = min(sp(12f), width / max(4f, text.length * 0.75f))
            canvas.drawText(text, width / 2f, height / 2f + label.textSize * 0.35f, label)
            return
        }
        edge.color = Color.parseColor("#242424")
        // Flat buttons; what is on is filled with the accent colour and carries dark text.
        bg.color = when {
            active -> if (isPressed) Color.parseColor("#E08A22") else Palette.accent
            isPressed -> Palette.buttonDarkPressed
            dark -> Palette.buttonDark
            else -> Palette.buttonLight
        }
        label.color = if (active) Palette.onAccent else if (dark) Palette.buttonText else Palette.ink
        val radius = dp(4f)
        canvas.drawRoundRect(rect, radius, radius, bg)
        if (!active) canvas.drawRoundRect(rect, radius, radius, edge)
        val textY = height / 2f + label.textSize * 0.35f
        label.textSize = min(sp(12f), width / max(4f, text.length * 0.75f))
        canvas.drawText(text, width / 2f, textY, label)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        return super.performClick()
    }

    override fun getAccessibilityClassName(): CharSequence =
        if (hasLed) "android.widget.ToggleButton" else Button::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (hasLed) {
            info.isCheckable = true
            if (Build.VERSION.SDK_INT >= 36) {
                info.setChecked(if (active) AccessibilityNodeInfo.CHECKED_STATE_TRUE else AccessibilityNodeInfo.CHECKED_STATE_FALSE)
            } else {
                @Suppress("DEPRECATION")
                info.isChecked = active
            }
        }
    }
}

/** One step of the sequencer: playhead LED, note, accent/slide flags. */
@SuppressLint("ViewConstructor")
class StepCell(context: Context, val index: Int) : View(context) {
    var note = 36
    var gate = false
    var accent = false
    var slide = false
    var selectedStep = false
    var playing = false
    var inLength = true

    private val rect = RectF()
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val led = Paint(Paint.ANTI_ALIAS_FLAG)
    private val num = textPaint(Palette.inkMuted, sp(9f))
    private val noteText = textPaint(Palette.ink, sp(13f))
    private val flag = textPaint(Palette.accent, sp(9f))

    init {
        isClickable = true
        isLongClickable = true
        isFocusable = true
    }

    fun refresh() {
        contentDescription = buildString {
            append("Step ").append(index + 1).append(", ")
            if (gate) append(noteName(note)) else append("rest")
            if (gate && accent) append(", accent")
            if (gate && slide) append(", slide")
            if (!inLength) append(", beyond pattern length")
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(dpi(48), widthMeasureSpec), resolveSize(dpi(72), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val inset = dp(2f)
        rect.set(inset, inset, width - inset, height - inset)
        bg.color = when {
            isPressed -> Palette.buttonDarkPressed
            !inLength -> Color.parseColor("#1F1F1F")
            gate -> Color.parseColor("#3A3A3A")
            else -> Color.parseColor("#2C2C2C")
        }
        val radius = dp(4f)
        canvas.drawRoundRect(rect, radius, radius, bg)
        border.color = if (selectedStep) Palette.accent else Color.parseColor("#242424")
        border.strokeWidth = dp(if (selectedStep) 2.2f else 1f)
        canvas.drawRoundRect(rect, radius, radius, border)

        val cx = width / 2f
        // Rows scale with the cell height so short (landscape) cells stay legible.
        val h = height.toFloat()
        // The playhead: a teal bar along the top edge.
        if (playing) {
            led.color = Palette.teal
            canvas.drawRoundRect(inset, inset, width - inset, inset + dp(4f), dp(2f), dp(2f), led)
        }
        num.textSize = min(sp(9f), h * 0.14f)
        canvas.drawText((index + 1).toString(), cx, h * 0.38f, num)

        noteText.color = if (gate) Palette.ink else Palette.inkMuted
        noteText.textSize = min(min(sp(13f), width / 3.2f), h * 0.22f)
        canvas.drawText(if (gate) noteName(note) else "—", cx, h * 0.66f, noteText)
        if (gate && (accent || slide)) {
            flag.textSize = min(min(sp(9f), width / 5.5f), h * 0.14f)
            val tag = if (accent && slide) "ACC SLD" else if (accent) "ACC" else "SLD"
            flag.color = if (accent) Palette.accent else Palette.teal
            canvas.drawText(tag, cx, h - dp(5f), flag)
        }
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name
}

/**
 * Lays out equally sized children in as many columns as fit [minCellWidth]
 * (capped at [maxColumns]), wrapping to more rows on narrow screens.
 */
@SuppressLint("ViewConstructor")
class FlowGrid(
    context: Context,
    private val minCellWidth: Int,
    private val maxColumns: Int = Int.MAX_VALUE,
    private val cellHeight: Int = 0,
    /** If set, the column count is restricted to these values (e.g. 4, 8, 16). */
    private val allowedColumns: IntArray? = null,
) : ViewGroup(context) {

    private var columns = 1

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        val n = childCount
        if (n == 0) {
            setMeasuredDimension(width, 0); return
        }
        val fit = (width / minCellWidth).coerceIn(1, min(n, maxColumns))
        if (allowedColumns != null) {
            columns = allowedColumns.filter { it <= fit }.maxOrNull() ?: allowedColumns.min()
        } else {
            // Balance rows so the last row is not nearly empty.
            val r = (n + fit - 1) / fit
            columns = (n + r - 1) / r
        }
        val rows = (n + columns - 1) / columns
        val cellW = width / columns
        var cellH = cellHeight
        if (cellH == 0) {
            for (i in 0 until n) {
                val c = getChildAt(i)
                c.measure(
                    MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                )
                cellH = max(cellH, c.measuredHeight)
            }
        }
        for (i in 0 until n) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(cellW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(cellH, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec),
            rows * cellH + paddingTop + paddingBottom
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l - paddingLeft - paddingRight
        val cellW = width / columns
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val col = i % columns
            val row = i / columns
            val x = paddingLeft + col * cellW
            val y = paddingTop + row * c.measuredHeight
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }
}

/**
 * One-octave (13 key) keyboard. Reports key index 0..12 on press and release,
 * supports glissando by dragging across keys.
 */
class KeyboardView(context: Context) : View(context) {
    var onKeyDown: ((Int) -> Unit)? = null
    var onKeyUp: (() -> Unit)? = null
    /** Key index highlighted as the selected step's note, or -1. */
    var highlighted = -1
        set(v) { field = v; invalidate() }
    var octaveLabel = ""
        set(v) { field = v; invalidate() }

    private var pressed = -1
    private val white = Paint(Paint.ANTI_ALIAS_FLAG)
    private val black = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.panelEdge; strokeWidth = dp(1f) }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.ledOn }
    private val keyLabel = textPaint(Palette.keyLabel, sp(10f), bold = false)
    private val rect = RectF()

    private val whiteKeys = intArrayOf(0, 2, 4, 5, 7, 9, 11, 12)
    private val blackKeys = intArrayOf(1, 3, 6, 8, 10)
    private val blackPos = floatArrayOf(1f, 2f, 4f, 5f, 6f) // boundary index between white keys
    private val names = arrayOf("C", "D", "E", "F", "G", "A", "B", "C")

    init {
        isFocusable = true
        contentDescription = "Keyboard"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = resolveSize(min(dpi(150), max(dpi(110), w / 4)), heightMeasureSpec)
        setMeasuredDimension(w, h)
    }

    private fun keyAt(x: Float, y: Float): Int {
        val ww = width / 8f
        if (y < height * 0.6f) {
            for (i in blackKeys.indices) {
                val cx = blackPos[i] * ww
                if (x >= cx - ww * 0.32f && x <= cx + ww * 0.32f) return blackKeys[i]
            }
        }
        val wi = (x / ww).toInt().coerceIn(0, 7)
        return whiteKeys[wi]
    }

    override fun onDraw(canvas: Canvas) {
        val ww = width / 8f
        val r = dp(4f)
        for (i in 0 until 8) {
            val k = whiteKeys[i]
            rect.set(i * ww + dp(1f), 0f, (i + 1) * ww - dp(1f), height.toFloat())
            white.color = if (pressed == k) Palette.keyWhitePressed else Palette.keyWhite
            canvas.drawRoundRect(rect, r, r, white)
            if (highlighted == k) canvas.drawCircle(rect.centerX(), height - dp(30f), dp(5f), mark)
            canvas.drawText(
                if (i == 0 || i == 7) names[i] + octaveLabel.let { if (i == 7) nextOctave(it) else it } else names[i],
                rect.centerX(), height - dp(10f), keyLabel
            )
        }
        for (i in blackKeys.indices) {
            val k = blackKeys[i]
            val cx = blackPos[i] * ww
            rect.set(cx - ww * 0.3f, 0f, cx + ww * 0.3f, height * 0.6f)
            black.color = if (pressed == k) Palette.keyBlackPressed else Palette.keyBlack
            canvas.drawRoundRect(rect, r, r, black)
            if (highlighted == k) canvas.drawCircle(cx, height * 0.6f - dp(12f), dp(4f), mark)
        }
        canvas.drawLine(0f, 0f, width.toFloat(), 0f, line)
    }

    private fun nextOctave(o: String) = o.toIntOrNull()?.plus(1)?.toString() ?: ""

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) parent?.requestDisallowInterceptTouchEvent(true)
                val k = keyAt(event.x.coerceIn(0f, width - 1f), event.y)
                if (k != pressed) {
                    pressed = k
                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onKeyDown?.invoke(k)
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                pressed = -1
                onKeyUp?.invoke()
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()
}

/**
 * Lays out its single child at a fixed design width and scales it uniformly
 * (touch included) so the whole child fits inside this view, centred.
 */
@SuppressLint("ViewConstructor")
class FitScaleLayout(context: Context, private val designWidth: Int) : ViewGroup(context) {
    private var scale = 1f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        val child = getChildAt(0)
        if (child != null) {
            child.measure(
                MeasureSpec.makeMeasureSpec(designWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            )
            scale = min(w / designWidth.toFloat(), h / child.measuredHeight.toFloat().coerceAtLeast(1f))
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val child = getChildAt(0) ?: return
        val left = ((width - child.measuredWidth * scale) / 2f).toInt()
        val top = ((height - child.measuredHeight * scale) / 2f).toInt()
        child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        child.pivotX = 0f
        child.pivotY = 0f
        child.scaleX = scale
        child.scaleY = scale
    }
}

/**
 * Horizontal pager: full-size pages side by side, swiped with snapping.
 * Children that track their own drags (knobs, keyboards) disallow interception,
 * so only drags that start elsewhere turn pages.
 */
class PagerLayout(context: Context) : ViewGroup(context) {
    var onPageChanged: ((Int) -> Unit)? = null
    var currentPage = 0
        private set

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity
    private val scroller = OverScroller(context)
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragging = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = r - l
        for (i in 0 until childCount) getChildAt(i).layout(i * w, 0, (i + 1) * w, b - t)
        if (!scroller.isFinished) return
        scrollTo(currentPage * w, 0)
    }

    fun setPage(page: Int, animate: Boolean) {
        val p = page.coerceIn(0, maxOf(0, childCount - 1))
        val changed = p != currentPage
        currentPage = p
        if (width == 0) return
        if (animate) {
            scroller.startScroll(scrollX, 0, p * width - scrollX, 0, 280)
            postInvalidateOnAnimation()
        } else {
            scroller.forceFinished(true)
            scrollTo(p * width, 0)
        }
        if (changed) {
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SCROLLED)
            onPageChanged?.invoke(p)
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollTo(scroller.currX, 0)
            postInvalidateOnAnimation()
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x; downY = ev.y; lastX = ev.x
                dragging = !scroller.isFinished
                if (dragging) scroller.forceFinished(true)
                tracker?.recycle()
                tracker = VelocityTracker.obtain().also { it.addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                tracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (!dragging && abs(dx) > slop && abs(dx) > abs(dy) * 1.5f) {
                    dragging = true
                    lastX = ev.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = false
        }
        return dragging
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        tracker?.addMovement(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> return true
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    if (abs(ev.x - downX) <= slop) return true
                    dragging = true
                    lastX = ev.x
                }
                val maxX = (childCount - 1) * width
                scrollTo((scrollX + (lastX - ev.x).toInt()).coerceIn(0, maxOf(0, maxX)), 0)
                lastX = ev.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val t = tracker
                t?.computeCurrentVelocity(1000)
                val vx = t?.xVelocity ?: 0f
                val target = when {
                    vx < -minFling * 4 -> currentPage + 1
                    vx > minFling * 4 -> currentPage - 1
                    else -> ((scrollX + width / 2) / maxOf(1, width))
                }
                dragging = false
                tracker?.recycle()
                tracker = null
                val p = target.coerceIn(0, maxOf(0, childCount - 1))
                if (p == currentPage) {
                    scroller.startScroll(scrollX, 0, p * width - scrollX, 0, 220)
                    postInvalidateOnAnimation()
                } else {
                    setPage(p, animate = true)
                }
            }
        }
        return true
    }
}
