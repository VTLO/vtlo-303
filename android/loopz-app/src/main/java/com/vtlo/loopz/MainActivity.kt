package com.vtlo.loopz

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import com.vtlo.loopz.ui.Host
import com.vtlo.loopz.ui.LoopzScene
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.min

/** VTLoopz on Android: the shared scene on one full-screen view, multi-touch, audio kept alive by the playback service. */
class MainActivity : Activity(), Host {
    private val app get() = application as LoopzApp
    private lateinit var scene: LoopzScene
    private lateinit var view: SceneView

    override var guideAtLaunch: Boolean
        get() = app.prefs().getBoolean("guide", true)
        set(v) { app.prefs().edit().putBoolean("guide", v).apply() }

    override fun imageSize(name: String) = Pictures.size(name)

    override fun addTracks() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_TRACKS)
        } catch (e: Exception) { scene.toast("No file picker available") }
    }

    @Deprecated("Platform API; no AndroidX dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_TRACKS || resultCode != RESULT_OK || data == null) return
        val uris = ArrayList<Uri>()
        data.clipData?.let { for (i in 0 until it.itemCount) uris.add(it.getItemAt(i).uri) }
        data.data?.let { uris.add(it) }
        for (u in uris) runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        scene.toast("Analysing ${uris.size} file(s)…")
        thread(name = "loopz-analyse", isDaemon = true) {
            for (u in uris) {
                val e = entryFor(u)
                app.library.add(e)
                runCatching { e.load(); e.unload() }.onFailure { app.library.entries.remove(e); scene.toast("Could not read ${displayName(u)}") }
            }
            saveLibrary()
            scene.toast("${uris.size} file(s) added")
        }
    }

    private fun entryFor(u: Uri): LibraryEntry {
        val name = displayName(u)
        val (title, artist) = name.split(" - ", limit = 2).let { if (it.size == 2) it[1].trim() to it[0].trim() else name to "" }
        return LibraryEntry(u.toString(), title, artist, 0f, 0.0, false) { TrackDecoder.decode(this, u, title, artist, app.engine.sampleRate) }
    }

    /** The DJ's own tracks are remembered between launches. */
    private fun saveLibrary() = app.prefs().edit().putStringSet("library", app.library.entries.filter { !it.builtIn }.map { it.id }.toSet()).apply()

    private fun restoreLibrary() {
        if (app.library.entries.any { !it.builtIn }) return
        for (id in app.prefs().getStringSet("library", emptySet()).orEmpty()) runCatching { app.library.add(entryFor(Uri.parse(id))) }
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0).substringBeforeLast('.') else null }
    }.getOrNull() ?: "Track"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restoreLibrary()
        scene = LoopzScene(app.engine, app.library, this)
        view = SceneView()
        setContentView(view)
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.decorView.windowInsetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        if (android.os.Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
    }

    override fun onStart() {
        super.onStart()
        app.transport.uiVisible = true
        app.output.start(app.engine)
    }

    override fun onStop() {
        // Decks that are playing keep playing in the foreground service; an idle booth releases the audio device.
        if (app.engine.isPlaying) app.transport.start()
        app.transport.uiVisible = false
        if (!app.engine.isPlaying) app.transport.stop()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val ch = when (keyCode) { KeyEvent.KEYCODE_DPAD_UP -> '↑'; KeyEvent.KEYCODE_DPAD_DOWN -> '↓'; KeyEvent.KEYCODE_ENTER -> '\n'; KeyEvent.KEYCODE_DEL -> '\b'; else -> event.unicodeChar.toChar() }
        if (ch.code in 1..0xFFFF && ch != '\u0000') { scene.keyDown(ch, event.isShiftPressed); scene.keyTyped(ch); return true }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean { val ch = event.unicodeChar.toChar(); if (ch != '\u0000') scene.keyUp(ch); return super.onKeyUp(keyCode, event) }

    private inner class SceneView : View(this) {
        private var scale = 1f; private var ox = 0f; private var oy = 0f
        private var lastDownMs = 0L; private var lastX = -999f; private var lastY = -999f

        private fun dx(x: Float) = (x - ox) / scale
        private fun dy(y: Float) = (y - oy) / scale

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(0xFF0B0B0D.toInt())
            // Full screen in landscape: the scene takes the width of the screen (a wider design on long screens), keeping clear of a camera cut-out.
            var l = 0f; var r = 0f
            if (android.os.Build.VERSION.SDK_INT >= 28) rootWindowInsets?.displayCutout?.let { l = it.safeInsetLeft.toFloat(); r = it.safeInsetRight.toFloat() }
            val availW = (width - l - r).coerceAtLeast(1f)
            scene.layout(availW / height)
            scale = min(availW / scene.dw, height / LoopzScene.DH)
            ox = l + (availW - scene.dw * scale) / 2f; oy = (height - LoopzScene.DH * scale) / 2f
            canvas.translate(ox, oy); canvas.scale(scale, scale)
            canvas.clipRect(0f, 0f, scene.dw, LoopzScene.DH)
            scene.paint(AndroidGfx(canvas), SystemClock.uptimeMillis())
            postInvalidateOnAnimation()
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                    val i = e.actionIndex; val x = dx(e.getX(i)); val y = dy(e.getY(i))
                    val now = e.eventTime
                    val clicks = if (now - lastDownMs < 320 && abs(x - lastX) < 24 && abs(y - lastY) < 24) 2 else 1
                    lastDownMs = now; lastX = x; lastY = y
                    scene.pointerDown(e.getPointerId(i), x, y, clicks)
                }
                MotionEvent.ACTION_MOVE -> for (i in 0 until e.pointerCount) scene.pointerMove(e.getPointerId(i), dx(e.getX(i)), dy(e.getY(i)))
                MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> { val i = e.actionIndex; scene.pointerUp(e.getPointerId(i), dx(e.getX(i)), dy(e.getY(i))) }
                MotionEvent.ACTION_CANCEL -> for (i in 0 until e.pointerCount) scene.pointerUp(e.getPointerId(i), dx(e.getX(i)), dy(e.getY(i)))
            }
            return true
        }
    }

    private companion object { const val REQUEST_TRACKS = 1 }
}
