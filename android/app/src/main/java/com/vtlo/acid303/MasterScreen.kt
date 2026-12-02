package com.vtlo.acid303

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import com.vtlo.acid303.StudioEngine
import com.vtlo.core.ui.FitScaleLayout
import com.vtlo.core.ui.FlowGrid
import com.vtlo.core.ui.InstrumentScreen
import com.vtlo.core.ui.KnobView
import com.vtlo.core.ui.PadButton
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.ScreenHost
import com.vtlo.core.ui.devicePanel
import com.vtlo.core.ui.dpi
import com.vtlo.master.MasterParam
import com.vtlo.master.MasterPresets
import com.vtlo.master.MasterSection

/**
 * The mastering page: the last stage before the speakers. EQ, compressor, saturation, stereo width and a limiter, an
 * output gain, live displays of what each block does and loudness meters (LUFS) to master to.
 */
class MasterScreen(host: ScreenHost, private val engine: StudioEngine, private val sampleRate: Int) : InstrumentScreen(host) {
    private val chain = engine.master
    private val knobs = HashMap<MasterParam, KnobView>()
    private val switches = HashMap<MasterSection, PadButton>()
    private val displays = ArrayList<View>()
    private lateinit var bypass: PadButton
    private lateinit var play: PadButton

    private fun dpi(v: Int) = context.dpi(v)
    private fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    override fun build(landscape: Boolean): View {
        knobs.clear(); switches.clear(); displays.clear()
        val content = column().apply { val p = dpi(if (landscape) 8 else 10); setPadding(p, p / 2, p, p) }
        content.addView(header(landscape))
        if (landscape) {
            fun row(vararg v: Pair<View, Float>) = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                v.forEachIndexed { i, (view, w) -> addView(view, LinearLayout.LayoutParams(0, WRAP_CONTENT, w).apply { if (i < v.size - 1) marginEnd = dpi(8) }) }
            }
            content.addView(row(eq() to 1.15f, comp() to 1.1f, output() to 0.6f))
            content.addView(row(sat() to 0.6f, stereo() to 0.8f, limiter() to 1.3f))
            content.addView(loudness())
            refreshAll()
            return FitScaleLayout(context, dpi(DESIGN_WIDTH_DP)).apply { addView(content) }
        }
        listOf(eq(), comp(), output(), sat(), stereo(), limiter(), loudness()).forEach { content.addView(it) }
        refreshAll()
        return ScrollView(context).apply { isFillViewport = true; addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
    }

    private fun header(landscape: Boolean): View {
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(6), dpi(4), dpi(6), dpi(8)) }
        val titles = column()
        titles.addView(TextView(context).apply {
            text = "VTLO MASTER"; setTextColor(Palette.panelText); textSize = if (landscape) 20f else 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD); letterSpacing = 0.12f
        })
        titles.addView(TextView(context).apply { text = "MASTERING  ·  THE LAST STAGE BEFORE THE SPEAKERS"; setTextColor(Palette.red); textSize = 10f; letterSpacing = 0.15f })
        top.addView(titles, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val preset = PadButton(context, "PRESET", dark = false).apply {
            contentDescription = "Mastering presets"
            setOnClickListener { presetMenu(this) }
        }
        top.addView(preset, LinearLayout.LayoutParams(dpi(if (landscape) 96 else 80), dpi(48)))
        bypass = PadButton(context, "BYPASS", hasLed = true, dark = false).apply {
            contentDescription = "Hear the mix without the mastering chain"
            setOnClickListener { chain.bypass = !chain.bypass; refreshAll() }
        }
        top.addView(bypass, LinearLayout.LayoutParams(dpi(if (landscape) 96 else 84), dpi(48)).apply { marginStart = dpi(8) })
        play = PadButton(context, "RUN", hasLed = true).apply { setOnClickListener { host.toggleTransport() } }
        top.addView(play, LinearLayout.LayoutParams(dpi(if (landscape) 130 else 90), dpi(48)).apply { marginStart = dpi(8) })
        return top
    }

    private fun presetMenu(anchor: View) {
        PopupMenu(context, anchor).apply {
            MasterPresets.ALL.forEachIndexed { i, p -> menu.add(0, i, i, "${p.name}  ·  ${p.blurb}") }
            setOnMenuItemClickListener { item ->
                MasterPresets.apply(chain, MasterPresets.ALL[item.itemId])
                refreshAll()
                host.toast(MasterPresets.ALL[item.itemId].name)
                true
            }
            show()
        }
    }

    private fun knob(p: MasterParam) = KnobView(context, p.label, p.default, { v -> p.text(v) }, { v -> chain.set(p, v) }).also { knobs[p] = it }

    private fun device(s: MasterSection, vararg shown: View, params: List<MasterParam>): LinearLayout {
        val panel = devicePanel(context, s.label, bottomMarginDp = 8)
        val sw = PadButton(context, "ON", hasLed = false, dark = false).apply {
            contentDescription = "${s.label} on or off"
            setOnClickListener { chain.setOn(s, !chain.isOn(s)); refreshAll() }
        }
        switches[s] = sw
        panel.addView(sw, LinearLayout.LayoutParams(dpi(64), dpi(36)).apply { gravity = Gravity.END })
        shown.forEach { v -> displays.add(v); panel.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dpi(6) }) }
        panel.addView(FlowGrid(context, dpi(62)).also { g -> params.forEach { g.addView(knob(it)) } })
        return panel
    }

    private fun eq() = device(MasterSection.EQ, EqView(context, chain, engine.masterTap, sampleRate),
        params = listOf(MasterParam.LOW_CUT, MasterParam.LOW, MasterParam.MID, MasterParam.MID_FREQ, MasterParam.HIGH))

    private fun comp() = device(MasterSection.COMP, CompView(context, chain),
        params = listOf(MasterParam.THRESHOLD, MasterParam.RATIO, MasterParam.ATTACK, MasterParam.RELEASE, MasterParam.MAKEUP, MasterParam.MIX))

    private fun sat() = device(MasterSection.SAT, params = listOf(MasterParam.DRIVE, MasterParam.TONE))
    private fun stereo() = device(MasterSection.STEREO, params = listOf(MasterParam.WIDTH, MasterParam.BASS_MONO))
    private fun limiter() = device(MasterSection.LIMIT, ReductionView(context, chain), params = listOf(MasterParam.PUSH, MasterParam.CEILING))

    private fun output(): LinearLayout = devicePanel(context, "OUTPUT").apply {
        MetersView(context, chain).also { displays.add(it); addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dpi(6) }) }
        addView(FlowGrid(context, dpi(62)).also { it.addView(knob(MasterParam.OUTPUT)) })
    }

    private fun loudness(): LinearLayout = devicePanel(context, "LOUDNESS  ·  MOMENTARY (LUFS), LAST MINUTE").apply {
        LoudnessView(context, chain).also { displays.add(it); addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dpi(6) }) }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(TextView(context).apply { text = "Targets: -14 streaming  ·  -9 club"; setTextColor(Palette.inkMuted); textSize = 10f }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(PadButton(context, "RESET", dark = false).apply {
            contentDescription = "Restart the integrated loudness measurement"
            setOnClickListener { chain.resetMeters() }
        }, LinearLayout.LayoutParams(dpi(96), dpi(44)))
        addView(row)
    }

    override fun refreshAll() {
        MasterParam.entries.forEach { knobs[it]?.setValue(chain.get(it)) }
        MasterSection.entries.forEach { s -> switches[s]?.apply { active = chain.isOn(s); setLabel(if (active) "ON" else "OFF") } }
        if (::bypass.isInitialized) bypass.active = chain.bypass
        onTransportChanged(host.transport.playing)
    }

    override fun onFrame(playing: Boolean) {
        displays.forEach { it.invalidate() }
    }

    override fun onTransportChanged(playing: Boolean) {
        if (!::play.isInitialized) return
        play.active = playing
        play.setLabel(if (playing) "STOP" else "RUN")
    }

    private companion object {
        const val DESIGN_WIDTH_DP = 900
    }
}
