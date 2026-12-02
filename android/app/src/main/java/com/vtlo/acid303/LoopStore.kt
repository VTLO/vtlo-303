package com.vtlo.acid303

import android.content.Context
import com.vtlo.core.audio.WavWriter
import com.vtlo.core.dsp.Resampler
import com.vtlo.core.dsp.WavReader
import com.vtlo.looper.LoopClip
import com.vtlo.looper.LoopLibrary
import java.io.File
import java.util.Properties

/** The loop library: the built-in loops (assets) and the loops the user added, kept in app storage between launches. */
object LoopStore {
    private fun dir(context: Context) = File(context.filesDir, "loops")

    fun load(context: Context, rate: Int): LoopLibrary {
        val lib = LoopLibrary.load(rate) { context.assets.open(it) }
        val index = Properties().also { p -> File(dir(context), "index.properties").takeIf { it.exists() }?.inputStream()?.use(p::load) }
        for (name in index.stringPropertyNames().sorted()) {
            val f = File(dir(context), "$name.wav")
            if (!f.exists()) continue
            runCatching {
                val w = f.inputStream().use(WavReader::read)
                lib.add(LoopClip("user:$name", name, "MY LOOPS", Resampler.resample(w.data, w.sampleRate, rate), index.getProperty(name).toFloat(), false))
            }
        }
        return lib
    }

    fun add(context: Context, lib: LoopLibrary, name: String, data: FloatArray, beats: Float): LoopClip {
        val clean = name.replace(Regex("[^A-Za-z0-9 _()-]"), "").trim().take(28).ifEmpty { "Loop" }
        val id = lib.freshId(clean)
        val clip = LoopClip(id, id.removePrefix("user:"), "MY LOOPS", data, beats, false)
        lib.add(clip)
        runCatching {
            dir(context).mkdirs()
            File(dir(context), "${clip.name}.wav").outputStream().use { WavWriter.writeMonoFloat(it, data, lib.sampleRate) }
            val f = File(dir(context), "index.properties")
            val index = Properties().also { p -> if (f.exists()) f.inputStream().use(p::load) }
            index[clip.name] = beats.toString()
            f.outputStream().use { index.store(it, "user loops: name = length in quarter notes") }
        }
        return clip
    }
}
