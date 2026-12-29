package com.vtlo.desktop.ui

import com.vtlo.desktop.Studio
import java.awt.BorderLayout
import java.awt.Cursor
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.KeyboardFocusManager
import java.awt.RenderingHints
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.File
import java.io.OutputStream
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JMenuItem
import com.vtlo.live.LiveSets
import javax.swing.JPopupMenu
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.concurrent.thread
import kotlin.math.min

/** What a screen needs from the window. Main (Swing) thread only. */
interface Host {
    val studio: Studio
    val playing: Boolean
    fun toggleTransport()
    fun toast(message: String)
    /** Asks where to save [name], then renders on a background thread. */
    fun saveWav(name: String, render: (OutputStream) -> Unit)
    /** Lets the user pick an audio file. */
    fun openAudio(onFile: (File) -> Unit)
    fun popup(items: List<String>, x: Float, y: Float, onPick: (Int) -> Unit)
    /** The DRUMS page switched between its layers A and B. */
    fun layerChanged()
}

/** One instrument page, laid out in design units below the tab strip. */
abstract class Screen(protected val host: Host) {
    val widgets = ArrayList<Widget>()

    protected fun <T : Widget> add(w: T, x: Float, y: Float, width: Float, height: Float): T {
        w.place(x, y, width, height)
        widgets.add(w)
        return w
    }

    /** Re-reads every control from the engine (another page may have changed shared state). */
    abstract fun refresh()
    abstract fun onFrame(playing: Boolean)
    /** Computer keyboard; return true if handled. */
    open fun key(code: Int, pressed: Boolean): Boolean = false
    /** The window is closing: stop anything still running. */
    open fun close() {}

    companion object {
        const val TOP = 40f
    }
}

/**
 * The studio window: a tab strip over one of six screens, all painted on a
 * canvas at a fixed design size and scaled to fit the window.
 */
class StudioWindow(override val studio: Studio, screenFactory: (Host) -> List<Screen>) : Host {
    private val frame = JFrame("VTLO 3O3")
    private val canvas = Canvas()
    private val screens: List<Screen>
    private var page = 0 // every launch starts on the first page, blank
    private val strip = ArrayList<Widget>()
    private val tabs = ArrayList<Pad>()
    private val parts = ArrayList<PartToggle>()
    private val scenePads = ArrayList<Pad>()
    private var toastText = ""
    private var toastUntil = 0L
    private var lastPlaying = false
    private val decks = arrayOfNulls<PadDeck>(PART_NAMES.size)
    /** The French guide, open on first launch and from the ? pad. */
    private var guide: GuideLayer? = if (studio.props.getProperty("ui.guideSeen") == "true") null else GuideLayer()

    private var transportOn = false
    override val playing get() = transportOn

    init {
        screens = screenFactory(this)
        buildStrip()
        // Every instrument page can show a 16-pad deck below it, hidden until asked for.
        for (i in decks.indices) {
            decks[i] = PadDeck(this, i, studio.props.getProperty("deck.$i").toBoolean()) { open -> studio.props["deck.$i"] = open.toString() }
        }
        frame.defaultCloseOperation = JFrame.DO_NOTHING_ON_CLOSE
        frame.contentPane.add(canvas, BorderLayout.CENTER)
        frame.minimumSize = Dimension(800, 520)
        frame.size = Dimension(1320, 860)
        frame.setLocationRelativeTo(null)
        frame.iconImages = listOf(16, 32, 48, 256).map(::icon)
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowClosing(e: WindowEvent) = close()
        })
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { e ->
            if (!frame.isActive) return@addKeyEventDispatcher false
            handleKey(e)
        }
        Timer(16) { frameTick() }.start()
        screens.forEach { it.refresh() }
        refreshStrip()
    }

    private var fullscreen = false
    private var windowed: java.awt.Rectangle? = null

    /** F11 or Alt+Enter: the studio fills the whole screen (the design scales to fit, the rest is background); again to leave. */
    private fun toggleFullscreen() {
        val dev = frame.graphicsConfiguration?.device ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
        frame.dispose()
        if (!fullscreen) { windowed = frame.bounds; frame.isUndecorated = true; frame.isVisible = true; dev.fullScreenWindow = frame }
        else { dev.fullScreenWindow = null; frame.isUndecorated = false; windowed?.let { frame.bounds = it }; frame.isVisible = true }
        fullscreen = !fullscreen
        canvas.requestFocusInWindow()
    }

    private var intro: IntroLayer? = null

    fun show() {
        // The opening animation, over the studio until it ends or a click or key skips it.
        intro = runCatching { IntroLayer() }.getOrNull()
        Timer(30) { e ->
            canvas.repaint()
            if (intro?.done != false) { intro = null; (e.source as Timer).stop() }
        }.start()
        frame.isVisible = true
        studio.output.start()
        Timer(500) { studio.output.error?.let(::toast) }.apply { isRepeats = false; start() }
    }

    // ─── Strip ───────────────────────────────────────────────

    private fun buildStrip() {
        PAGE_NAMES.forEachIndexed { i, label ->
            val t = Pad(label, dark = false, hint = "Show $label (F${i + 1})") { setPage(i) }
            t.place(6f + i * 52f, 4f, 49f, 32f)
            tabs.add(t); strip.add(t)
        }
        PART_NAMES.forEachIndexed { i, name ->
            val p = PartToggle(name, { studio.engine.parts[i].level }, "Take ${PART_TITLES[i]} in or out of the mix (the bar is its level)") {
                val part = studio.engine.parts[i]
                part.on = !part.on
                refreshStrip()
            }
            p.place(478f + i * 39f, 4f, 38f, 32f)
            parts.add(p); strip.add(p)
        }
        strip.add(Pad("?", dark = false, hint = "Guide (en français)") { guide = GuideLayer() }.place(754f, 4f, 24f, 32f))
        strip.add(Pad("FILE", dark = false, hint = "Project: start a new one, open a saved one, save this one (the app always starts blank)") { fileMenu() }.place(780f, 4f, 36f, 32f))
        // Live: SET loads a complete set (sounds, tempo, eight scenes); the scene pads move every instrument to the same pattern.
        strip.add(Pad("SET", dark = false, hint = "Load a live set: UK drum and bass or hardtekno tribe (replaces patterns A1-A8)") { setMenu() }.place(818f, 4f, 34f, 32f))
        for (i in 0 until 4) {
            val p = Pad("${i + 1}", led = true, dark = false, hint = "Scene ${i + 1}: every instrument switches to pattern A${i + 1} at the end of its bar (Alt+${i + 1})") { selectScene(i) }
            p.place(856f + i * 26f, 4f, 24f, 32f)
            scenePads.add(p); strip.add(p)
        }
        // Upper-right emblem, flipping continuously; not interactive, so it never takes a click.
        strip.add(Coin().place(962f, 3f, 34f, 34f))
        // The live visualiser under every page: levels, spectrum, scope, rhythm.
        strip.add(VizBar(studio.engine, studio.sampleRate, { partOf(page) }, { transportOn }).place(8f, VIZ_Y, 984f, VIZ_H))
    }

    // ─── Projects ───────────────────────────────────────────

    private fun fileMenu() {
        val pad = strip.firstOrNull { it is Pad && it.text == "FILE" } ?: return
        host_popup(listOf("New project (clear everything)", "Open project…", "Save project…"), pad.x, pad.y + pad.h) { i ->
            when (i) {
                0 -> if (confirm("Clear everything and start a new project? Unsaved work is lost.")) { studio.newProject(); afterProjectChange(); toast("New project: everything is blank") }
                1 -> openProject()
                else -> saveProject()
            }
        }
    }

    private fun confirm(message: String) =
        javax.swing.JOptionPane.showConfirmDialog(frame, message, "VTLO 3O3", javax.swing.JOptionPane.OK_CANCEL_OPTION) == javax.swing.JOptionPane.OK_OPTION

    private fun projectChooser(title: String) = JFileChooser().apply {
        dialogTitle = title
        fileFilter = FileNameExtensionFilter("VTLO project (.${com.vtlo.project.Project.EXTENSION})", com.vtlo.project.Project.EXTENSION)
        lastProjectDir?.let { currentDirectory = it }
    }

    private var lastProjectDir: File? = studio.props.getProperty("ui.projectDir")?.let(::File)

    private fun saveProject() {
        val c = projectChooser("Save project")
        if (c.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return
        var f = c.selectedFile
        if (!f.name.endsWith("." + com.vtlo.project.Project.EXTENSION)) f = File(f.path + "." + com.vtlo.project.Project.EXTENSION)
        if (f.exists() && !confirm("${f.name} exists. Replace it?")) return
        runCatching { studio.saveProject(f) }.onSuccess { remember(f); toast("Saved ${f.name}") }.onFailure { toast("Could not save: ${it.message}") }
    }

    private fun openProject() {
        val c = projectChooser("Open project")
        if (c.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return
        val f = c.selectedFile
        runCatching { studio.openProject(f) }.onSuccess { ok ->
            if (ok) { remember(f); afterProjectChange(); toast("Opened ${f.name}") } else toast("${f.name} is not a VTLO project")
        }.onFailure { toast("Could not open: ${it.message}") }
    }

    private fun remember(f: File) { lastProjectDir = f.parentFile; studio.props["ui.projectDir"] = f.parent ?: "" }

    /** The engines were replaced under the screens: everything re-reads its controls. */
    private fun afterProjectChange() {
        transportOn = false
        screens.forEach { it.refresh() }
        decks.forEach { it?.refresh() }
        refreshStrip()
        canvas.repaint()
    }

    private fun setMenu() {
        val pad = strip.firstOrNull { it is Pad && it.text == "SET" } ?: return
        host_popup(LiveSets.all.map { "${it.name}  ·  ${it.bpm} BPM  ·  scenes: ${it.scenes.take(7).joinToString(" ")}" }, pad.x, pad.y + pad.h) { i ->
            val set = LiveSets.all[i]
            set.load(studio.engine)
            screens.forEach { it.refresh() }
            decks.forEach { it?.refresh() }
            refreshStrip()
            toast("${set.name} loaded: ${set.description}. Scenes 1-4 on the strip, Alt+1..8 on the keyboard")
        }
    }

    private fun host_popup(items: List<String>, x: Float, y: Float, onPick: (Int) -> Unit) = popup(items, x, y, onPick)

    private fun selectScene(scene: Int) {
        studio.engine.selectScene(scene)
        refreshStrip()
    }

    private fun refreshStrip() {
        val scene = studio.engine.scene()
        scenePads.forEachIndexed { i, p -> p.active = i == scene }
        tabs.forEachIndexed { i, t -> t.active = i == page }
        studio.engine.parts.forEachIndexed { i, part ->
            val name = PART_NAMES[i]
            parts[i].on = part.on
            parts[i].text = name
        }
    }

    /** The studio part a page plays: the instrument pages play their own part (DRUMS, the active layer); FX and MASTER none. */
    fun partOf(p: Int): Int = when {
        p < 4 -> p
        p == 4 -> (screens[4] as? DrumScreen)?.partIndex ?: 4
        p == 6 -> 6 // the sampler (DLOOPER, FX and MASTER have no part: they play the loops and the whole mix)
        else -> -1
    }

    private fun deckOf(p: Int): PadDeck? = decks.getOrNull(partOf(p))

    override fun layerChanged() {
        deckOf(page)?.refresh()
        refreshStrip()
        canvas.repaint()
    }

    private fun setPage(p: Int) {
        page = (p + screens.size) % screens.size
        screens[page].refresh()
        deckOf(page)?.refresh()
        refreshStrip()
        canvas.repaint()
    }

    // ─── Host ────────────────────────────────────────────────

    override fun toggleTransport() {
        if (transportOn) {
            studio.engine.stop()
            transportOn = false
        } else {
            studio.engine.play()
            transportOn = true
        }
    }

    override fun toast(message: String) {
        toastText = message
        toastUntil = System.currentTimeMillis() + 2500
        canvas.repaint()
    }

    override fun saveWav(name: String, render: (OutputStream) -> Unit) {
        val chooser = JFileChooser().apply {
            dialogTitle = "Export WAV"
            selectedFile = File(System.getProperty("user.home"), name)
            fileFilter = FileNameExtensionFilter("WAV audio", "wav")
        }
        if (chooser.showSaveDialog(frame) != JFileChooser.APPROVE_OPTION) return
        val file = chooser.selectedFile.let { if (it.name.endsWith(".wav", true)) it else File(it.path + ".wav") }
        toast("Rendering…")
        thread(name = "vtlo-export", isDaemon = true) {
            val ok = runCatching { file.outputStream().use(render) }.isSuccess
            SwingUtilities.invokeLater { toast(if (ok) "Exported ${file.name}" else "Export failed") }
        }
    }

    override fun openAudio(onFile: (File) -> Unit) {
        val chooser = JFileChooser().apply {
            dialogTitle = "Load a sample"
            fileFilter = FileNameExtensionFilter("Audio (WAV, AIFF, AU)", "wav", "aif", "aiff", "au")
        }
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) onFile(chooser.selectedFile)
    }

    override fun popup(items: List<String>, x: Float, y: Float, onPick: (Int) -> Unit) {
        val menu = JPopupMenu()
        items.forEachIndexed { i, s -> menu.add(JMenuItem(s).apply { addActionListener { onPick(i) } }) }
        val (sx, sy) = canvas.toScreen(x, y)
        menu.show(canvas, sx, sy)
    }

    // ─── Loop, keys, close ───────────────────────────────────

    private fun frameTick() {
        val playing = playing
        if (playing != lastPlaying) {
            lastPlaying = playing
            screens.forEach { it.refresh() }
        }
        screens[page].onFrame(playing)
        deckOf(page)?.onFrame(playing)
        canvas.repaint()
    }

    private fun closeGuideIfDone() {
        if (guide?.overlay?.finished != true) return
        guide = null
        studio.props["ui.guideSeen"] = "true"
        runCatching { studio.savePrefs() }
    }

    private fun handleKey(e: KeyEvent): Boolean {
        intro?.let { if (e.id == KeyEvent.KEY_PRESSED) it.skip(); return true }
        val pressed = e.id == KeyEvent.KEY_PRESSED
        if (e.id != KeyEvent.KEY_PRESSED && e.id != KeyEvent.KEY_RELEASED) return false
        // With a deck open, its keys (1-4, Q-R, A-F, Z-V) play the pads instead of the page's own keys.
        if (!e.isControlDown && !e.isAltDown) {
            val deck = deckOf(page)
            if (deck != null && deck.expanded && deck.key(e.keyCode, pressed)) return true
        }
        guide?.let {
            if (pressed) it.key(e.keyCode)
            closeGuideIfDone()
            return true
        }
        if (pressed && (e.keyCode == KeyEvent.VK_F11 || (e.keyCode == KeyEvent.VK_ENTER && e.isAltDown))) { toggleFullscreen(); return true }
        if (pressed) when (e.keyCode) {
            KeyEvent.VK_SPACE -> { toggleTransport(); return true }
            KeyEvent.VK_TAB -> { setPage(page + if (e.isShiftDown) -1 else 1); return true }
            KeyEvent.VK_F1 -> { setPage(0); return true }
            KeyEvent.VK_F2 -> { setPage(1); return true }
            KeyEvent.VK_F3 -> { setPage(2); return true }
            KeyEvent.VK_F4 -> { setPage(3); return true }
            KeyEvent.VK_F5 -> { setPage(4); return true }
            KeyEvent.VK_F6 -> { setPage(5); return true }
            KeyEvent.VK_F7 -> { setPage(6); return true }
            KeyEvent.VK_F8 -> { setPage(7); return true }
            KeyEvent.VK_F9 -> { setPage(8); return true }
            in KeyEvent.VK_1..KeyEvent.VK_8 -> if (e.isAltDown) { selectScene(e.keyCode - KeyEvent.VK_1); return true }
            KeyEvent.VK_ESCAPE -> {
                studio.engine.panic(); transportOn = false
                return true
            }
        }
        if (e.isControlDown || e.isAltDown) return false
        return screens[page].key(e.keyCode, pressed)
    }

    private fun close() {
        screens.forEach { it.close() }
        runCatching { studio.savePrefs() }
        studio.output.stop()
        frame.dispose()
        System.exit(0)
    }

    /** Renders the current page to an image (used for screenshots and tests). */
    fun snapshot(width: Int, height: Int, pageIndex: Int = page, guidePage: Int = -1, deckOpen: Boolean = false): BufferedImage {
        page = pageIndex
        deckOf(page)?.apply { setExpanded(deckOpen); onFrame(false) }
        guide = if (guidePage >= 0) GuideLayer(guidePage, animate = false) else null
        screens[page].refresh()
        refreshStrip()
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        canvas.paintAll(g, width, height)
        g.dispose()
        return img
    }

    // ─── Scripting (the video guide recorder drives the window through these) ──

    /** Every widget on the current page, in design units. */
    fun scriptWidgets(): List<Widget> = strip + screens[page].widgets + (deckOf(page)?.widgets() ?: emptyList())

    fun scriptPage(): Int = page

    /** Shows drum layer A (0) or B (1) on the DRUMS page. */
    fun scriptDrumLayer(layer: Int) = (screens[4] as DrumScreen).selectLayer(layer)

    /** Re-reads every control of every page (after the script or a demo filled the studio). */
    fun scriptRefreshAll() = afterProjectChange()

    /** Re-reads every control of the page (after the script changed the engine). */
    fun scriptRefresh() { screens[page].refresh() }

    fun scriptSetPage(p: Int) = setPage(p)

    /** 0 = press, 1 = drag, 2 = release, at a point in design units. */
    fun scriptPointer(kind: Int, x: Float, y: Float) {
        when (kind) {
            0 -> canvas.pointerPress(x, y, false, 1, false)
            1 -> canvas.pointerDrag(x, y)
            else -> canvas.pointerRelease(x, y)
        }
    }

    /** Renders the current page as it is, advancing the playhead and flashes, with an optional overlay in design units. */
    fun render(width: Int, height: Int, overlay: ((Graphics2D) -> Unit)? = null): BufferedImage {
        val playing = playing
        if (playing != lastPlaying) {
            lastPlaying = playing
            screens.forEach { it.refresh() }
        }
        screens[page].onFrame(playing)
        deckOf(page)?.onFrame(playing)
        refreshStrip()
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        canvas.paintAll(g, width, height, overlay)
        g.dispose()
        return img
    }

    // ─── Canvas ──────────────────────────────────────────────

    private inner class Canvas : JComponent() {
        private var scale = 1f
        private var ox = 0f
        private var oy = 0f
        private var captured: Widget? = null

        init {
            isFocusable = true
            preferredSize = Dimension(DW.toInt(), DH.toInt())
            toolTipText = ""
            val mouse = object : MouseAdapter() {
                override fun mousePressed(e: MouseEvent) {
                    requestFocusInWindow()
                    val (x, y) = toDesign(e.x, e.y)
                    pointerPress(x, y, SwingUtilities.isRightMouseButton(e), e.clickCount, e.isShiftDown)
                }

                override fun mouseDragged(e: MouseEvent) {
                    val (x, y) = toDesign(e.x, e.y)
                    pointerDrag(x, y)
                }

                override fun mouseReleased(e: MouseEvent) {
                    val (x, y) = toDesign(e.x, e.y)
                    pointerRelease(x, y)
                }

                override fun mouseMoved(e: MouseEvent) {
                    val (x, y) = toDesign(e.x, e.y)
                    cursor = if (guide == null && hit(x, y) != null) Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) else Cursor.getDefaultCursor()
                }

                override fun mouseWheelMoved(e: MouseWheelEvent) {
                    val (x, y) = toDesign(e.x, e.y)
                    if (guide == null) hit(x, y)?.wheel(e.wheelRotation)
                    afterInput()
                }
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
            addMouseWheelListener(mouse)
        }

        /** Pointer input in design units: what the mouse listener and the video recorder both use. */
        fun pointerPress(x: Float, y: Float, right: Boolean, clicks: Int, shift: Boolean) {
            intro?.let { it.skip(); return }
            guide?.let {
                it.overlay.tap(x, y)
                closeGuideIfDone()
                repaint()
                return
            }
            val w = hit(x, y) ?: return
            if (w.press(Press(x, y, right, clicks, shift))) captured = w
            afterInput()
        }

        fun pointerDrag(x: Float, y: Float) {
            captured?.drag(x, y)
            afterInput()
        }

        fun pointerRelease(x: Float, y: Float) {
            captured?.release(x, y)
            captured = null
            afterInput()
        }

        private fun afterInput() {
            refreshStrip()
            repaint()
        }

        private fun widgets() = strip + screens[page].widgets + (deckOf(page)?.widgets() ?: emptyList())

        private fun hit(x: Float, y: Float): Widget? = widgets().lastOrNull { it.interactive && it.contains(x, y) }

        fun toDesign(px: Int, py: Int) = (px - ox) / scale to (py - oy) / scale
        fun toScreen(x: Float, y: Float) = (x * scale + ox).toInt() to (y * scale + oy).toInt()

        override fun getToolTipText(e: MouseEvent): String? {
            val (x, y) = toDesign(e.x, e.y)
            return if (guide != null) null else hit(x, y)?.tooltip
        }

        override fun paintComponent(g: Graphics) {
            paintAll(g as Graphics2D, width, height)
            intro?.paint(g, width, height)
        }

        fun paintAll(g: Graphics2D, width: Int, height: Int, overlay: ((Graphics2D) -> Unit)? = null) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            // Crisp at any size and on high-DPI screens: quality rendering, fractional text metrics, smooth image scaling.
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            g.color = Colors.chassis
            g.fillRect(0, 0, width, height)
            val dh = DH + (deckOf(page)?.height ?: 0f) // the deck, when the page has one, adds to the design height
            scale = min(width / DW, height / dh)
            ox = (width - DW * scale) / 2
            oy = (height - dh * scale) / 2
            val saved: AffineTransform = g.transform
            g.translate(ox.toDouble(), oy.toDouble())
            g.scale(scale.toDouble(), scale.toDouble())
            // The top bar: a slightly lighter band with a hairline under it, across the whole window.
            g.color = Color(0x1E1E1E)
            g.fill(java.awt.geom.Rectangle2D.Float(-ox / scale, 0f, width / scale, Screen.TOP))
            g.color = Color(0x2E2E2E)
            g.fill(java.awt.geom.Rectangle2D.Float(-ox / scale, Screen.TOP, width / scale, 1f))
            Surface.panels = screens[page].widgets.filterIsInstance<PanelBox>()
            for (w in widgets()) w.paint(g)
            if (System.currentTimeMillis() < toastUntil) {
                g.font = font(13f)
                val tw = g.fontMetrics.stringWidth(toastText) + 32f
                g.roundRect(DW / 2 - tw / 2, DH - 52f, tw, 34f, 17f, java.awt.Color(0x2A2A2A), Colors.accent)
                g.textCentered(toastText, DW / 2, DH - 30f, font(13f), Colors.buttonText)
            }
            guide?.paint(g, -ox / scale, -oy / scale, width / scale, height / scale)
            overlay?.invoke(g)
            g.transform = saved
        }
    }

    companion object {
        /** Page order groups the instruments: bass lines, drum machines, sampler, then the master effects. */
        val PAGE_NAMES = listOf("BASS 1", "BASS 2", "WOBBLE", "VOXSYNTH", "DRUMS", "DLOOPER", "SAMPLER", "FX", "MASTER")

        /** What each mix switch stands for. */
        val PART_TITLES = listOf("BASS 1", "BASS 2", "WOBBLE", "VOXSYNTH", "DRUMS A", "DRUMS B", "SAMPLER")

        /** Mix switches, one per part; FX and MASTER act on the whole mix. */
        val PART_NAMES = listOf("B1", "B2", "WB", "VX", "D1", "D2", "SMP")
        const val DW = 1000f
        /** The visualiser band under the pages. */
        const val VIZ_Y = 624f
        const val VIZ_H = 76f
        const val DH = 704f

        /** The app icon: a resonant sawtooth, as on Android. */
        fun icon(size: Int): BufferedImage {
            val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            val s = size / 108f
            g.roundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.18f, Colors.chassis)
            g.stroke = java.awt.BasicStroke(5f * s, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            g.color = Colors.panel
            val saw = java.awt.geom.Path2D.Float().apply {
                moveTo(22 * s, 70 * s); lineTo(40 * s, 36 * s); lineTo(40 * s, 70 * s); lineTo(58 * s, 36 * s)
                lineTo(58 * s, 70 * s); lineTo(76 * s, 36 * s); lineTo(76 * s, 70 * s)
            }
            g.draw(saw)
            g.color = Colors.ledOn
            g.stroke = java.awt.BasicStroke(4f * s, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Path2D.Float().apply {
                moveTo(22 * s, 82 * s); curveTo(46 * s, 82 * s, 60 * s, 80 * s, 68 * s, 74 * s)
                curveTo(73 * s, 68 * s, 75 * s, 62 * s, 77 * s, 62 * s); curveTo(80 * s, 62 * s, 81 * s, 74 * s, 86 * s, 82 * s)
            })
            g.dispose()
            return img
        }
    }
}
