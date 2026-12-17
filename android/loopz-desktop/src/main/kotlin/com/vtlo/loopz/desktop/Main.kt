package com.vtlo.loopz.desktop

import com.vtlo.loopz.Library
import com.vtlo.loopz.LoopzEngine
import com.vtlo.loopz.ui.Host
import com.vtlo.loopz.ui.LoopzScene
import java.awt.Color
import java.awt.Dimension
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import java.io.File
import java.util.Properties
import javax.imageio.ImageIO
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.UIManager
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.concurrent.thread
import kotlin.math.min
import kotlin.system.exitProcess

/** VTLoopz for the desktop. `--screenshots <dir>` renders the scene to PNG files and exits. */
class App(private val dataDir: File, val rate: Int = pickOutputRate()) : Host {
    val engine = LoopzEngine(rate)
    val library = Library()
    private val prefsFile = File(dataDir, "vtloopz.properties")
    private val prefs = Properties().also { p -> if (prefsFile.exists()) runCatching { prefsFile.inputStream().use(p::load) } }
    val scene: LoopzScene
    val output = AudioOutput(engine, rate)
    var frame: JFrame? = null
    private var windowed: java.awt.Rectangle? = null

    /** F11 or Alt+Enter: a borderless window over the whole screen, and back; Esc leaves full screen. */
    fun toggleFullscreen(on: Boolean = !isFullscreen) {
        val f = frame ?: return
        if (on == isFullscreen) return
        val dev = f.graphicsConfiguration?.device ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
        f.dispose()
        if (on) { windowed = f.bounds; f.isUndecorated = true; f.isVisible = true; dev.fullScreenWindow = f }
        else { dev.fullScreenWindow = null; f.isUndecorated = false; windowed?.let { f.bounds = it }; f.isVisible = true }
        isFullscreen = on
        f.contentPane.getComponent(0).requestFocusInWindow()
    }
    var isFullscreen = false
        private set

    init {
        com.vtlo.loopz.BuiltIn.addTo(library, rate) { Tracks.decode(it, rate) }
        scene = LoopzScene(engine, library, this)
        restoreLibrary()
    }

    override var guideAtLaunch: Boolean
        get() = prefs.getProperty("guide", "true").toBoolean()
        set(v) { prefs["guide"] = v.toString(); dataDir.mkdirs(); runCatching { prefsFile.outputStream().use { prefs.store(it, "VTLoopz preferences") } } }

    override fun imageSize(name: String) = Images.size(name)

    override fun addTracks() {
        val chooser = JFileChooser().apply {
            dialogTitle = "Add tracks"
            isMultiSelectionEnabled = true
            fileFilter = FileNameExtensionFilter("Audio (MP3, WAV, AIFF, AU)", "mp3", "wav", "aif", "aiff", "au")
            prefs.getProperty("dir")?.let { currentDirectory = File(it) }
        }
        if (chooser.showOpenDialog(frame) != JFileChooser.APPROVE_OPTION) return
        prefs["dir"] = chooser.currentDirectory.path
        addFiles(chooser.selectedFiles.toList(), null)
    }

    private val libraryFile get() = File(dataDir, "library.txt")

    /** The tracks the DJ added in earlier sessions come back at launch. */
    fun restoreLibrary() {
        val files = runCatching { libraryFile.readLines().map(::File).filter { it.isFile } }.getOrDefault(emptyList())
        for (f in files) library.add(Tracks.entryFor(f, rate))
    }

    /** Adds audio files to the library (analysing them in the background); with [deck] 0 or 1 the first one is loaded there too. */
    fun addFiles(files: List<File>, deck: Int?) {
        val audio = files.filter { it.isFile && it.extension.lowercase() in setOf("mp3", "wav", "aif", "aiff", "au") }
        if (audio.isEmpty()) { scene.toast("Drop MP3, WAV or AIFF files"); return }
        scene.toast("Analysing ${audio.size} file(s)…")
        thread(name = "loopz-analyse", isDaemon = true) {
            var first = true
            for (f in audio) {
                val e = Tracks.entryFor(f, rate)
                library.add(e)
                runCatching { e.load(); if (deck == null || !first) e.unload() }.onFailure { library.entries.remove(e); scene.toast("Could not read ${f.name}"); return@onFailure }
                if (first && deck != null && e.track != null) { engine.load(deck, e.track!!); scene.toast("${"AB"[deck]}: ${e.title}  ${"%.1f".format(e.bpm)} BPM") }
                first = false
            }
            runCatching { dataDir.mkdirs(); libraryFile.writeText(library.entries.filter { !it.builtIn }.joinToString("\n") { it.id } + "\n") }
            if (deck == null) scene.toast("${audio.size} file(s) added")
        }
    }
}

private class View(private val app: App) : JComponent() {
    private var scale = 1f; private var ox = 0f; private var oy = 0f

    init {
        preferredSize = Dimension(1250, 825)
        isFocusable = true
        val m = object : MouseAdapter() {
            private fun d(e: MouseEvent) = (e.x - ox) / scale to (e.y - oy) / scale
            override fun mousePressed(e: MouseEvent) { requestFocusInWindow(); val (x, y) = d(e); app.scene.pointerDown(0, x, y, e.clickCount) }
            override fun mouseDragged(e: MouseEvent) { val (x, y) = d(e); app.scene.pointerMove(0, x, y) }
            override fun mouseReleased(e: MouseEvent) { val (x, y) = d(e); app.scene.pointerUp(0, x, y) }
            override fun mouseWheelMoved(e: MouseWheelEvent) { val (x, y) = d(e); app.scene.wheel(x, y, e.wheelRotation) }
        }
        addMouseListener(m); addMouseMotionListener(m); addMouseWheelListener(m)
        transferHandler = object : javax.swing.TransferHandler() {
            override fun canImport(s: TransferSupport) = s.isDrop && s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
            @Suppress("UNCHECKED_CAST")
            override fun importData(s: TransferSupport): Boolean {
                if (!canImport(s)) return false
                val files = s.transferable.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor) as List<File>
                val px = (s.dropLocation.dropPoint.x - ox) / scale; val py = (s.dropLocation.dropPoint.y - oy) / scale
                // Drop on a deck (left half: A, right half: B) to load it there; anywhere else adds to the library.
                val onDecks = py in 34f..510f && (px < 380f || px > 620f)
                app.addFiles(files, if (onDecks) (if (px < 500f) 0 else 1) else null)
                return true
            }
        }
        addKeyListener(object : KeyAdapter() {
            override fun keyTyped(e: KeyEvent) { app.scene.keyTyped(e.keyChar) }
            override fun keyPressed(e: KeyEvent) {
                if (e.keyCode == KeyEvent.VK_F11 || (e.keyCode == KeyEvent.VK_ENTER && e.isAltDown)) { app.toggleFullscreen(); return }
                if (e.keyCode == KeyEvent.VK_ESCAPE && app.isFullscreen) { app.toggleFullscreen(false); return }
                val ch = when (e.keyCode) { KeyEvent.VK_UP -> '↑'; KeyEvent.VK_DOWN -> '↓'; KeyEvent.VK_ENTER -> '\n'; else -> e.keyChar }
                if (ch != KeyEvent.CHAR_UNDEFINED) app.scene.keyDown(ch, e.isShiftDown)
            }
            override fun keyReleased(e: KeyEvent) { if (e.keyChar != KeyEvent.CHAR_UNDEFINED) app.scene.keyUp(e.keyChar) }
        })
        setFocusTraversalKeysEnabled(false)
    }

    override fun paintComponent(gr: Graphics) {
        val g = gr as Graphics2D
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.color = Color(0x0B0B0D); g.fillRect(0, 0, width, height)
        // The scene takes the shape of the window: a wide design on wide windows and in full screen.
        app.scene.layout(width.toFloat() / height.coerceAtLeast(1))
        val dw = app.scene.dw
        scale = min(width / dw, height / LoopzScene.DH)
        ox = (width - dw * scale) / 2; oy = (height - LoopzScene.DH * scale) / 2
        g.translate(ox.toDouble(), oy.toDouble()); g.scale(scale.toDouble(), scale.toDouble())
        g.clip = java.awt.geom.Rectangle2D.Float(0f, 0f, dw, LoopzScene.DH)
        app.scene.paint(AwtGfx(g), System.currentTimeMillis())
    }
}

fun main(args: Array<String>) {
    System.setProperty("awt.useSystemAAFontSettings", "on")
    val shots = args.indexOf("--screenshots").takeIf { it >= 0 }?.let { File(args.getOrElse(it + 1) { "." }) }
    val dataDir = if (shots != null) File(shots, "data") else defaultDataDir()
    SwingUtilities.invokeLater {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val app = App(dataDir, if (shots != null) 44100 else pickOutputRate())
        if (shots != null) { Screenshots.run(app, shots); exitProcess(0) }
        val f = JFrame("VTLoopz")
        app.frame = f
        f.defaultCloseOperation = JFrame.EXIT_ON_CLOSE
        f.iconImages = listOfNotNull(Images.get("intro/coin.png"))
        val v = View(app)
        f.contentPane.add(v)
        f.minimumSize = Dimension(800, 540)
        f.pack(); f.setLocationRelativeTo(null)
        f.isVisible = true
        Timer(16) { v.repaint() }.start()
        app.output.start()
    }
}

fun defaultDataDir(): File {
    val appData = System.getenv("APPDATA")
    return if (appData != null) File(appData, "VTLoopz") else File(System.getProperty("user.home"), ".vtloopz")
}
