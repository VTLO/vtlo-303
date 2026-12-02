package com.vtlo.desktop

import com.vtlo.desktop.ui.BassScreen
import com.vtlo.desktop.ui.DrumScreen
import com.vtlo.desktop.ui.FxScreen
import com.vtlo.desktop.ui.LooperScreen
import com.vtlo.desktop.ui.MasterScreen
import com.vtlo.desktop.ui.SamplerScreen
import com.vtlo.desktop.ui.StudioWindow
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import javax.swing.UIManager
import kotlin.system.exitProcess

/**
 * VTLO 3O3 desktop. `--screenshots <dir>` renders the five screens to PNG and
 * exits (used to check the layout without a sound card). `--video <dir>` records the
 * video guide frames and soundtrack (see GuideVideo).
 */
fun main(args: Array<String>) {
    args.indexOf("--render-songs").takeIf { it >= 0 }?.let { RenderSongs.run(File(args.getOrElse(it + 1) { "." })); exitProcess(0) }
    System.setProperty("awt.useSystemAAFontSettings", "on")
    val video = args.indexOf("--video").takeIf { it >= 0 }?.let { File(args.getOrElse(it + 1) { "." }) }
    val scenario = args.indexOf("--scenario").takeIf { it >= 0 }?.let { args.getOrElse(it + 1) { "guide" } } ?: "guide"
    val shots = args.indexOf("--screenshots").takeIf { it >= 0 }?.let { File(args.getOrElse(it + 1) { "." }) }
    SwingUtilities.invokeLater {
        runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }
        val dataDir = if (video != null) File(video, "data") else if (shots != null) File(shots, "data") else Studio.defaultDataDir()
        val studio = if (video != null) Studio(dataDir, sampleRate = 48000).also { it.props["ui.guideSeen"] = "true" } else Studio(dataDir)
        if (video != null && scenario != "live") GuideMusic.setUp(studio) // before the window, so the screens show the programmed patterns
        val window = StudioWindow(studio) { host -> listOf(BassScreen(host), BassScreen(host, 2), BassScreen(host, 3), BassScreen(host, 4), DrumScreen(host), LooperScreen(host), SamplerScreen(host), FxScreen(host), MasterScreen(host)) }
        if (video != null) {
            // The video guide: a scripted session on a fresh studio, off the UI thread so frames can be paced in real time.
            Thread({
                runCatching { GuideVideo(window, studio, scenario).record(video) }.onFailure { it.printStackTrace() }
                exitProcess(0)
            }, "vtlo-video").start()
            return@invokeLater
        }
        if (shots != null) {
            shots.mkdirs()
            Demo.load(studio)
            window.scriptRefreshAll()
            // A phrase on the voice synth, so its page shows a melody.
            com.vtlo.vox.VoxMelody(2, listOf(com.vtlo.vox.VoxNote(0, 4, 57, true), com.vtlo.vox.VoxNote(4, 2, 60, false), com.vtlo.vox.VoxNote(6, 4, 64, false), com.vtlo.vox.VoxNote(11, 3, 62, false), com.vtlo.vox.VoxNote(16, 8, 55, true), com.vtlo.vox.VoxNote(24, 4, 57, false), com.vtlo.vox.VoxNote(28, 3, 60, false)), FloatArray(0), 0.01, 0).writeTo(studio.vox)
            // The studio playing, so the visualiser shows a mix: every snapshot follows a second or two of rendered audio.
            if (!window.playing) window.toggleTransport()
            val block = FloatArray(2048)
            fun play(seconds: Double) { repeat((seconds * studio.sampleRate / 1024).toInt()) { studio.engine.render(block, 1024) } }
            val w = 2400
            val h = (w * StudioWindow.DH / StudioWindow.DW).toInt()
            val hDeck = (w * (StudioWindow.DH + 203f) / StudioWindow.DW).toInt()
            listOf("bass", "bass2", "wobble", "voxsynth", "drums", "dlooper", "sampler", "fx", "master").forEachIndexed { i, name ->
                play(1.9)
                ImageIO.write(window.snapshot(w, h, i), "png", File(shots, "desktop-$name.png"))
            }
            play(1.9)
            ImageIO.write(window.snapshot(w, hDeck, 4, deckOpen = true), "png", File(shots, "desktop-deck-drums.png"))
            play(1.9)
            ImageIO.write(window.snapshot(w, hDeck, 0, deckOpen = true), "png", File(shots, "desktop-deck-bass.png"))
            listOf(0, 3).forEach { g -> ImageIO.write(window.snapshot(w, h, 0, guidePage = g), "png", File(shots, "desktop-guide-$g.png")) }
            exitProcess(0)
        }
        window.show()
    }
}
