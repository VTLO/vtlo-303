package com.vtlo.loopz.desktop

import com.vtlo.core.audio.SequencerEngine
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine
import kotlin.random.Random

private fun pcm16(rate: Int) = AudioFormat(rate.toFloat(), 16, 2, true, false)

/** The output rate: 48 kHz where the sound card takes it, otherwise 44.1 kHz. */
fun pickOutputRate(): Int = intArrayOf(48000, 44100).firstOrNull {
    AudioSystem.isLineSupported(DataLine.Info(SourceDataLine::class.java, pcm16(it)))
} ?: 48000

/** Drives the engine into a Java Sound line in small blocks (a scratch should answer the hand within a few milliseconds). */
class AudioOutput(private val engine: SequencerEngine, val sampleRate: Int) {
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile var error: String? = null
        private set

    fun start() {
        if (running) return
        running = true
        thread = Thread(::loop, "loopz-audio").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    fun stop() { running = false; thread?.join(1000); thread = null }

    private fun loop() {
        val format = pcm16(sampleRate)
        val line = try {
            (AudioSystem.getLine(DataLine.Info(SourceDataLine::class.java, format)) as SourceDataLine).apply { open(format, BLOCK * 4 * 6); start() }
        } catch (e: Exception) { error = "No audio output: ${e.message}"; running = false; return }
        val buf = FloatArray(BLOCK * 2)
        val bytes = ByteArray(BLOCK * 4)
        val rnd = Random(909)
        try {
            while (running) {
                engine.render(buf, BLOCK)
                var b = 0
                for (v in buf) {
                    val s = ((v + (rnd.nextFloat() - rnd.nextFloat()) / 32768f).coerceIn(-1f, 1f) * 32767f).toInt()
                    bytes[b++] = s.toByte(); bytes[b++] = (s shr 8).toByte()
                }
                line.write(bytes, 0, bytes.size)
            }
        } finally { line.drain(); line.close() }
    }

    private companion object { const val BLOCK = 128 }
}
