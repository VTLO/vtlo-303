package com.vtlo.acid303

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import com.vtlo.acid303.dsp.Param
import com.vtlo.core.audio.Transport
import com.vtlo.core.ui.InstrumentScreen
import com.vtlo.core.ui.PadButton
import com.vtlo.core.ui.PagerLayout
import com.vtlo.core.ui.Palette
import com.vtlo.core.ui.ScreenHost
import com.vtlo.core.ui.applySystemInsets
import com.vtlo.core.ui.dpi
import com.vtlo.core.ui.enableEdgeToEdge
import com.vtlo.core.ui.hideSystemBars
import com.vtlo.core.ui.isLandscape
import com.vtlo.drums.DrumScreen
import com.vtlo.live.LiveSets
import com.vtlo.sampler.SamplerScreen
import java.io.OutputStream
import java.util.concurrent.Executors

/**
 * The studio window: a tab strip (pages, parts in the mix, orientation) over a
 * swipeable pager holding the bass lines, wobble synth, drum machines, sampler and effects screens.
 */
class MainActivity : Activity(), ScreenHost {

    private val app get() = application as StudioApp
    override val activity: Activity get() = this
    override val transport: Transport get() = app.transport

    private lateinit var screens: List<InstrumentScreen>
    private lateinit var pager: PagerLayout
    private lateinit var viz: VizBarView
    private val decks = arrayOfNulls<PadDeck>(PART_NAMES.size)
    private var drumLayer = 0
    private val drumHolders = arrayOfNulls<View>(2)

    /** The screen a page shows: DRUMS shows the active layer, the pages after it are one screen further along. */
    private fun screenOf(page: Int) = when { page < 4 -> page; page == 4 -> 4 + drumLayer; else -> page + 1 } // screens: 0-3 instruments, 4-5 drum layers, 6 DLOOPER, 7 sampler, 8 FX, 9 MASTER

    /** The studio part a page plays, or -1 (FX and MASTER play the whole mix). */
    private fun partOf(page: Int) = when { page < 4 -> page; page == 4 -> 4 + drumLayer; page == 6 -> 6; else -> -1 }

    private fun setDrumLayer(layer: Int) {
        if (layer == drumLayer) return
        drumLayer = layer
        drumHolders.forEachIndexed { i, v -> v?.visibility = if (i == layer) View.VISIBLE else View.GONE }
        screens[4 + layer].refreshAll()
        decks[4 + layer]?.refresh()
        refreshStrip()
    }
    private val tabs = ArrayList<PadButton>()
    private val partButtons = ArrayList<PadButton>()
    private lateinit var orientationButton: PadButton
    private lateinit var root: FrameLayout
    private var guide: GuideView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val exportExecutor = Executors.newSingleThreadExecutor()
    private var pendingExport: ((OutputStream) -> Unit)? = null

    private var lastPlaying = false
    private var animating = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!animating) return
            val playing = transport.playing
            if (playing != lastPlaying) {
                lastPlaying = playing
                screens.forEach { it.onTransportChanged(playing) }
            }
            screens[screenOf(pager.currentPage)].onFrame(playing)
            decks.getOrNull(partOf(pager.currentPage))?.onFrame(playing)
            viz.part = partOf(pager.currentPage)
            viz.invalidate()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyOrientation(Orientation.saved(app.prefs()))
        volumeControlStream = AudioManager.STREAM_MUSIC
        screens = listOf(
            BassScreen(this, app.bass),
            BassScreen(this, app.bass2, number = 2),
            BassScreen(this, app.wobble, number = 3),
            BassScreen(this, app.vox, number = 4),
            DrumScreen(this, app.drums, app::drumSamplesFor),
            DrumScreen(this, app.drums2, app::drumSamplesFor, number = 2),
            LooperScreen(this, app),
            SamplerScreen(this, app.sampler),
            FxScreen(this, app.fx) { Param.normToBpm(app.bass.get(Param.TEMPO)) },
            MasterScreen(this, app.engine, app.engine.bass.sampleRate),
        )
        drumLayer = savedInstanceState?.getInt(STATE_LAYER, 0)?.coerceIn(0, 1) ?: 0 // a launch starts blank, on layer A
        (screens[4] as DrumScreen).onLayer = ::setDrumLayer
        (screens[5] as DrumScreen).onLayer = ::setDrumLayer
        val page = savedInstanceState?.getInt(STATE_PAGE) ?: 0 // a launch starts on the first page

        setContentView(buildUi())
        enableEdgeToEdge()
        if (isLandscape()) hideSystemBars()
        pager.setPage(page, animate = false)
        refreshStrip()
        // French guide on first launch (and kept open across a rotation).
        val guidePage = savedInstanceState?.getInt(STATE_GUIDE, -1) ?: -1
        if (guidePage >= 0) showGuide(guidePage)
        else if (savedInstanceState == null && !app.prefs().getBoolean(KEY_GUIDE_SEEN, false)) showGuide(0)
        if (savedInstanceState == null) showIntro() // on a launch, not on a rotation
    }

    /** The opening animation, above everything else until it ends or is tapped away. */
    private fun showIntro() {
        var view: IntroView? = null
        view = IntroView(this) { view?.let(root::removeView) }
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    }

    private fun showGuide(startPage: Int = 0) {
        if (guide != null) return
        val view = GuideView(this, startPage) { closeGuide() }
        guide = view
        root.addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        view.requestFocus()
    }

    private fun closeGuide() {
        val view = guide ?: return
        guide = null
        root.removeView(view)
        app.prefs().edit().putBoolean(KEY_GUIDE_SEEN, true).apply()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_PAGE, pager.currentPage)
        outState.putInt(STATE_LAYER, drumLayer)
        guide?.let { outState.putInt(STATE_GUIDE, it.overlay.page) }
    }

    override fun onStart() {
        super.onStart()
        transport.uiVisible = true
        app.output.start(app.engine)
        lastPlaying = transport.playing
        screens.forEach { it.refreshAll() }
        animating = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onStop() {
        animating = false
        if (!isChangingConfigurations) screens.forEach { it.onHostStop() }
        // Playback continues in the foreground service; an idle audio device is released.
        if (!isChangingConfigurations) transport.uiVisible = false
        super.onStop()
    }

    override fun onDestroy() {
        exportExecutor.shutdown()
        super.onDestroy()
    }

    // ─── UI ──────────────────────────────────────────────────

    private fun buildUi(): View {
        root = FrameLayout(this).apply { setBackgroundColor(Palette.chassis) }
        applySystemInsets(root)
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        column.addView(strip(isLandscape()))
        pager = PagerLayout(this).apply {
            val landscape = isLandscape()
            // Every instrument screen can show a 16-pad deck below it, hidden until asked for; the two drum layers share one page.
            val wrapped = screens.mapIndexed { i, screen ->
                val page = screen.build(landscape)
                val part = if (i <= 5) i else if (i == 7) 6 else -1 // the loop player, FX and MASTER have no pad deck
                if (part >= 0) {
                    val deck = PadDeck(this@MainActivity, app, part, landscape, app.prefs().getBoolean("deck_$part", false)) { open ->
                        app.prefs().edit().putBoolean("deck_$part", open).apply()
                    }
                    decks[part] = deck
                    deck.wrap(page)
                } else page
            }
            for (p in 0 until PAGES.size) {
                if (p == 4) {
                    val holder = android.widget.FrameLayout(this@MainActivity)
                    for (l in 0..1) {
                        val v = wrapped[4 + l]
                        drumHolders[l] = v
                        v.visibility = if (l == drumLayer) View.VISIBLE else View.GONE
                        holder.addView(v, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                    }
                    addView(holder)
                } else addView(wrapped[screenOf(p)])
            }
            onPageChanged = { p ->
                screens[screenOf(p)].refreshAll()
                decks.getOrNull(partOf(p))?.refresh()
                refreshStrip()
            }
        }
        column.addView(pager, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        viz = VizBarView(this, app.engine) { transport.playing }
        column.addView(viz, LinearLayout.LayoutParams(MATCH_PARENT, dpi(if (isLandscape()) 66 else 78)).apply { setMargins(dpi(4), dpi(3), dpi(4), dpi(3)) })
        return root
    }

    /**
     * Pages, parts in the mix and the orientation option. One row in landscape;
     * in portrait the part switches and orientation move to a second row.
     */
    private fun strip(landscape: Boolean): View {
        fun row() = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val pad = dpi(6)
            setPadding(pad, dpi(2), pad, 0)
        }
        // Seven pages and six mix switches fit on one row only on a wide landscape screen; otherwise two rows.
        val oneRow = landscape && resources.configuration.screenWidthDp >= ONE_ROW_MIN_WIDTH_DP
        val first = row()
        val second = if (oneRow) first else row()
        val tabWeight = 1f
        val partWeight = if (oneRow) 0.75f else 0.9f
        fun add(r: LinearLayout, v: View, weight: Float) = r.addView(v, LinearLayout.LayoutParams(0, MATCH_PARENT, weight).apply {
            marginEnd = dpi(4)
        })
        PAGES.forEachIndexed { i, label ->
            val tab = PadButton(this, label, dark = false).apply {
                contentDescription = "Show $label"
                setOnClickListener { pager.setPage(i, animate = true) }
            }
            tabs.add(tab)
            add(first, tab, tabWeight)
        }
        if (oneRow) first.addView(View(this), LinearLayout.LayoutParams(0, 1, 0.3f))
        app.engine.parts.forEachIndexed { i, part ->
            val b = PadButton(this, PART_NAMES[i], pill = true).apply {
                setOnClickListener {
                    part.on = !part.on
                    refreshStrip()
                }
            }
            partButtons.add(b)
            add(second, b, partWeight)
        }
        val file = PadButton(this, "FILE", dark = false).apply {
            contentDescription = "Project: new, open, save"
            setOnClickListener { showFileMenu(this) }
        }
        add(second, file, if (oneRow) 0.6f else 0.8f)
        val live = PadButton(this, "LIVE", dark = false).apply {
            contentDescription = "Live sets and scenes"
            setOnClickListener { showLiveMenu(this) }
        }
        add(second, live, if (oneRow) 0.7f else 0.9f)
        orientationButton = PadButton(this, "").apply {
            setOnClickListener {
                val next = Orientation.saved(app.prefs()).next()
                app.prefs().edit().putString(KEY_ORIENTATION, next.name).apply()
                applyOrientation(next)
                refreshStrip()
            }
        }
        add(second, orientationButton, if (oneRow) 1.2f else 1.7f)
        val help = PadButton(this, "?", dark = false).apply {
            contentDescription = "Afficher le guide"
            setOnClickListener { showGuide() }
        }
        add(second, help, if (oneRow) 0.45f else 0.55f)
        val height = dpi(STRIP_HEIGHT_DP)
        // Upper-right emblem: decorative, square, never in the way of a tap.
        first.addView(CoinView(this), LinearLayout.LayoutParams(height - dpi(4), MATCH_PARENT))
        if (oneRow) return first.apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, height) }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(first, LinearLayout.LayoutParams(MATCH_PARENT, height))
            addView(second, LinearLayout.LayoutParams(MATCH_PARENT, height))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, height * 2)
        }
    }

    /** The project menu: the app starts blank every time; a project is saved and opened on purpose. */
    private fun showFileMenu(anchor: View) {
        android.widget.PopupMenu(this, anchor).apply {
            menu.add(0, 0, 0, "New project (clear everything)")
            menu.add(0, 1, 1, "Open project…")
            menu.add(0, 2, 2, "Save project…")
            setOnMenuItemClickListener { item ->
                when (item.itemId) {
                    0 -> android.app.AlertDialog.Builder(this@MainActivity)
                        .setMessage("Clear everything and start a new project? Unsaved work is lost.")
                        .setPositiveButton("CLEAR") { _, _ -> app.newProject(); afterProjectChange(); toast("New project: everything is blank") }
                        .setNegativeButton("CANCEL", null).show()
                    1 -> pickProject(open = true)
                    else -> pickProject(open = false)
                }
                true
            }
            show()
        }
    }

    private fun pickProject(open: Boolean) {
        val intent = Intent(if (open) Intent.ACTION_OPEN_DOCUMENT else Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (open) "*/*" else "application/octet-stream"
            if (!open) putExtra(Intent.EXTRA_TITLE, "my-project.${com.vtlo.project.Project.EXTENSION}")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, if (open) REQUEST_OPEN_PROJECT else REQUEST_SAVE_PROJECT)
        } catch (e: Exception) {
            toast("No file picker available")
        }
    }

    /** The engines were replaced under the screens: everything re-reads its controls. */
    private fun afterProjectChange() {
        screens.forEach { it.refreshAll() }
        decks.forEach { it?.refresh() }
        refreshStrip()
    }

    /**
     * The live menu: load a complete set (sounds, tempo and eight scenes, replacing patterns A1 to A8 of every
     * instrument), or move every instrument to the same scene; each switches at the end of its own bar.
     */
    private fun showLiveMenu(anchor: View) {
        android.widget.PopupMenu(this, anchor).apply {
            LiveSets.all.forEachIndexed { i, set -> menu.add(0, 100 + i, i, "Load ${set.name} · ${set.bpm} BPM") }
            for (scene in 0 until 8) menu.add(1, scene, 10 + scene, "Scene ${scene + 1} (pattern A${scene + 1})")
            setOnMenuItemClickListener { item ->
                if (item.itemId >= 100) {
                    val set = LiveSets.all[item.itemId - 100]
                    set.load(app.engine)
                    screens.forEach { it.refreshAll() }
                    decks.forEach { it?.refresh() }
                    toast("${set.name} loaded. Scenes 1-8 are in this menu")
                } else {
                    app.engine.selectScene(item.itemId)
                    toast("Scene ${item.itemId + 1}")
                }
                true
            }
            show()
        }
    }

    private fun refreshStrip() {
        tabs.forEachIndexed { i, t -> t.active = i == pager.currentPage }
        app.engine.parts.forEachIndexed { i, part ->
            val b = partButtons[i]
            val name = PART_NAMES[i]
            b.active = part.on
            b.setLabel(if (part.on) "$name ON" else "$name OFF")
            b.contentDescription = "${PART_TITLES[i]} in the mix: " + if (part.on) "on" else "off"
        }
        val o = Orientation.saved(app.prefs())
        orientationButton.setLabel(o.label)
        orientationButton.contentDescription = "Screen orientation: ${o.label.lowercase()}. Tap to change"
    }

    /**
     * The user's choice of screen orientation. Large screens on Android 16+ may
     * ignore it; the pages then adapt to the window shape instead.
     */
    @SuppressLint("SourceLockedOrientationActivity")
    private fun applyOrientation(o: Orientation) {
        if (requestedOrientation != o.request) requestedOrientation = o.request
    }

    private enum class Orientation(val label: String, val request: Int) {
        LANDSCAPE("LANDSCAPE", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE),
        PORTRAIT("PORTRAIT", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT),
        AUTO("AUTO ROTATE", ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);

        fun next() = entries[(ordinal + 1) % entries.size]

        companion object {
            fun saved(prefs: android.content.SharedPreferences) =
                entries.firstOrNull { it.name == prefs.getString(KEY_ORIENTATION, null) } ?: LANDSCAPE
        }
    }

    // ─── ScreenHost ──────────────────────────────────────────

    override fun toggleTransport() {
        if (transport.playing) {
            transport.stop()
        } else {
            if (!transport.start()) {
                toast("Audio is in use by another app")
                return
            }
            requestNotificationPermissionOnce()
        }
        lastPlaying = transport.playing
        screens.forEach { it.onTransportChanged(lastPlaying) }
    }

    override fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private var pendingPermission: ((Boolean) -> Unit)? = null
    private var pendingOpen: ((Uri) -> Unit)? = null

    override fun requestPermission(permission: String, onResult: (Boolean) -> Unit) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return onResult(true)
        pendingPermission = onResult
        requestPermissions(arrayOf(permission), REQUEST_PERMISSION)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSION) return
        val callback = pendingPermission
        pendingPermission = null
        callback?.invoke(grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED)
    }

    override fun requestOpenAudio(onPicked: (Uri) -> Unit) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
        }
        try {
            pendingOpen = onPicked
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_OPEN)
        } catch (e: Exception) {
            pendingOpen = null
            toast("No file picker available")
        }
    }

    /** The playback notification needs this on Android 13+; playback works without it. */
    private fun requestNotificationPermissionOnce() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        val prefs = app.prefs()
        if (prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return
        prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
    }

    /** WAV export through the Storage Access Framework: no storage permission needed. */
    override fun requestExport(fileName: String, render: (OutputStream) -> Unit) {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/wav"
            putExtra(Intent.EXTRA_TITLE, fileName)
        }
        try {
            pendingExport = render
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_EXPORT)
        } catch (e: Exception) {
            pendingExport = null
            toast("No file picker available")
        }
    }

    @Deprecated("Platform API; no AndroidX dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_SAVE_PROJECT || requestCode == REQUEST_OPEN_PROJECT) {
            val uri = data?.data
            if (resultCode != RESULT_OK || uri == null) return
            val opening = requestCode == REQUEST_OPEN_PROJECT
            exportExecutor.execute {
                val ok = try {
                    if (opening) contentResolver.openInputStream(uri)?.use { app.openProject(it) } == true
                    else { contentResolver.openOutputStream(uri)?.use { app.saveProject(it) }; true }
                } catch (e: Exception) { false }
                mainHandler.post {
                    if (opening && ok) afterProjectChange()
                    toast(if (ok) (if (opening) "Project opened" else "Project saved") else (if (opening) "Not a VTLO project" else "Could not save"))
                }
            }
            return
        }
        if (requestCode == REQUEST_OPEN) {
            val callback = pendingOpen
            pendingOpen = null
            val uri = data?.data
            if (resultCode == RESULT_OK && uri != null) callback?.invoke(uri)
            return
        }
        if (requestCode != REQUEST_EXPORT) return
        val render = pendingExport
        pendingExport = null
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null || render == null) return
        toast("Rendering…")
        exportExecutor.execute {
            val ok = try {
                contentResolver.openOutputStream(uri)?.use(render) != null
            } catch (e: Exception) {
                false
            }
            mainHandler.post { toast(if (ok) "WAV exported" else "Export failed") }
        }
    }

    companion object {
        const val STATE_PAGE = "page"
        const val STATE_GUIDE = "guide_page"
        const val KEY_PAGE = "page"
        const val KEY_ORIENTATION = "orientation"
        const val KEY_GUIDE_SEEN = "guide_seen"
        const val STRIP_HEIGHT_DP = 40
        const val REQUEST_EXPORT = 1
        const val REQUEST_NOTIFICATIONS = 2
        const val REQUEST_PERMISSION = 3
        const val REQUEST_OPEN = 4
        /** Page order groups the instruments: bass lines, drum machines, sampler, then the master effects. */
        val PAGES = listOf("BASS 1", "BASS 2", "WOBBLE", "VOXSYNTH", "DRUMS", "DLOOPER", "SAMPLER", "FX", "MASTER")

        /** What each mix switch stands for. */
        val PART_TITLES = listOf("BASS 1", "BASS 2", "WOBBLE", "VOXSYNTH", "DRUMS A", "DRUMS B", "SAMPLER")
        const val STATE_LAYER = "drum_layer"
        const val REQUEST_SAVE_PROJECT = 5
        const val REQUEST_OPEN_PROJECT = 6

        /** Mix switches for the first five pages (the FX page has none: it acts on the whole mix). */
        val PART_NAMES = listOf("B1", "B2", "WB", "VX", "D1", "D2", "SMP")
        const val ONE_ROW_MIN_WIDTH_DP = 1000
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    }
}
