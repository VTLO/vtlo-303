package com.vtlo.loopz.desktop

import com.vtlo.loopz.ui.LoopzScene
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Renders the scene without a window or a sound card: the intro at a few moments, the guide, and the booth playing two tracks. */
object Screenshots {
    private fun shot(app: App, file: File, now: Long, w: Int = 2000, aspect: Float = LoopzScene.DW / LoopzScene.DH) {
        app.scene.layout(aspect)
        val h = (w / aspect).toInt()
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.scale(w / app.scene.dw.toDouble(), w / app.scene.dw.toDouble())
        app.scene.paint(AwtGfx(g), now)
        g.dispose()
        ImageIO.write(img, "png", file)
    }

    private fun render(app: App, seconds: Double) {
        val buf = FloatArray(1024)
        repeat((seconds * app.rate / 512).toInt()) { app.engine.render(buf, 512) }
    }

    fun run(app: App, dir: File) {
        dir.mkdirs()
        var now = 1_000_000L
        // The intro, in the middle of the puzzle and at the end of it.
        for ((k, t) in listOf(0.2, 1.4, 2.4, 3.8, 5.6).withIndex()) { shot(app, File(dir, "intro-$k.png"), now + (t * 1000).toLong()) }
        // Start the intro clock at `now` then jump over it: first paint sets the start.
        shot(app, File(dir, "intro-end.png"), now + 12_000)
        now += 12_000
        shot(app, File(dir, "guide-0.png"), now + 100)
        // Dismiss the intro and guide by tapping through them: the booth starts empty.
        shot(app, File(dir, "guide-1.png"), now + 200)
        repeat(3) { app.scene.pointerDown(0, 500f, 300f) } // the intro ends on a tap
        app.scene.pointerDown(0, 210f, 500f) // SKIP on the guide
        shot(app, File(dir, "empty.png"), now + 300)
        // The booth: the two tekno tracks, one playing, one cued and synced.
        val songs = app.library.entries.filter { it.builtIn }
        val a = songs.first { it.id.contains("cyclone-part1") }
        val b = songs.first { it.id.contains("cyclone-part3") }
        app.engine.load(0, a.load()); app.engine.load(1, b.load())
        app.engine.decks[0].seek(app.rate * 20.0); app.engine.decks[1].seek(app.rate * 7.0)
        app.engine.decks[0].hotCue(0); app.engine.decks[0].seek(app.rate * 24.0)
        app.engine.decks[0].hotCue(1); app.engine.decks[0].seek(app.rate * 20.0)
        app.engine.decks[0].playing = true
        render(app, 1.0)
        app.engine.playPause(1)
        app.engine.decks[0].autoLoop(4.0)
        app.engine.channels[0].hi = 0.7f; app.engine.channels[1].low = 0.25f; app.engine.channels[1].color = 0.38f
        app.engine.crossfader = 0.4f
        app.engine.fx.on = true
        render(app, 4.0)
        shot(app, File(dir, "booth.png"), now + 400)
        // Full screen on a wide display (20:9 phone in landscape, 16:9 monitor).
        shot(app, File(dir, "booth-wide.png"), now + 450, 2200, 20f / 9f)
        shot(app, File(dir, "booth-16x9.png"), now + 450, 2000, 16f / 9f)
        // The studio page: effects rack and mastering suite.
        app.engine.master.preset("CLUB"); app.engine.fx.kind = com.vtlo.loopz.BeatFx.Kind.ECHO; app.engine.fx.feedback = 0.6f
        app.scene.layout(LoopzScene.DW / LoopzScene.DH)
        app.scene.pointerDown(0, 650f, 16f); app.scene.pointerUp(0, 650f, 16f)
        render(app, 1.0)
        shot(app, File(dir, "studio.png"), now + 500)
        shot(app, File(dir, "studio-wide.png"), now + 500, 2200, 20f / 9f)
        app.scene.layout(LoopzScene.DW / LoopzScene.DH)
    }
}
