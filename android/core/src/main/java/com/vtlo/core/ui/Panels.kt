package com.vtlo.core.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView

private val DARK_TITLES = listOf("SEQUENCER", "KEYBOARD", "STEP", "PATTERN", "UTILITY", "PADS", "LOUDNESS", "VOICE →", "VOICE  →", "FILTER", "SAMPLE")

/**
 * A device card with a title. Parameter devices (knobs) are light grey cards with dark text and a yellow power dot, like
 * a Live device; sequencers, pads, keyboards and displays are dark cards. Views inside a light card draw in the light style.
 */
fun devicePanel(context: Context, title: String, bottomMarginDp: Int = 8): LinearLayout {
    val light = DARK_TITLES.none { title.startsWith(it) }
    return LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(context.dpi(8), context.dpi(6), context.dpi(8), context.dpi(8))
        background = GradientDrawable().apply {
            setColor(if (light) Palette.lightPanel else Palette.panel)
            cornerRadius = context.dpi(8).toFloat()
            setStroke(context.dpi(1), if (light) Palette.lightEdge else Palette.panelEdge)
        }
        if (light) tag = Palette.LIGHT_TAG
        addView(TextView(context).apply {
            text = title
            setTextColor(if (light) Palette.lightInk else Palette.ink)
            textSize = 11f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            letterSpacing = 0.12f
            setPadding(context.dpi(4), 0, 0, context.dpi(4))
            isFocusable = false
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        })
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = context.dpi(bottomMarginDp) }
    }
}
