package com.vtlo.desktop

import com.vtlo.live.LiveSet
import com.vtlo.live.LiveSets
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlin.math.roundToInt

/**
 * Renders the two live sets as songs for VTLoopz: each set's scenes are played in an arrangement, one scene change per bar
 * boundary, to a mono 16-bit 44.1 kHz WAV. (`--render-songs <dir>`)
 */
object RenderSongs {
    private const val RATE = 44100

    // Scene numbers (0-7) and how many bars each plays.
    private val plan = listOf(0 to 4, 1 to 4, 2 to 8, 3 to 4, 2 to 8, 5 to 4, 3 to 4, 2 to 4, 6 to 4) // INTRO, GROOVE, DROP, BUILD, DROP, BREAK, BUILD, DROP, OUTRO

    fun run(dir: File) {
        dir.mkdirs()
        val tmp = Files.createTempDirectory("vtlo-render").toFile()
        val index = ArrayList<String>()
        val set = LiveSets.hardtekTribe
        // Two simple tekno tracks from the Hardtekno Tribe set: the full arrangement at 155 BPM and a shorter, slower cut at 148 BPM.
        val tracks = listOf(
            Triple("vtlo-hardtekno-tribe", "Hardtekno Tribe" to 155, plan),
            Triple("vtlo-tekno-nights", "Tekno Nights" to 148, listOf(0 to 4, 1 to 8, 2 to 8, 5 to 4, 3 to 4, 2 to 8, 4 to 2, 2 to 8, 6 to 4)),
        )
        for ((file, nb, arr) in tracks) {
            val studio = Studio(tmp, sampleRate = RATE)
            set.load(studio.engine)
            studio.bass.set(com.vtlo.acid303.dsp.Param.TEMPO, com.vtlo.acid303.dsp.Param.bpmToNorm(nb.second.toFloat()))
            val pcm = render(studio, arr)
            write(File(dir, "$file.wav"), pcm)
            index.add("$file|${nb.first}|VTLO (PACTK)|${nb.second}")
            println("$file: ${pcm.size / RATE} s")
        }
        File(dir, "index.txt").writeText(index.joinToString("\n") + "\n")
    }

    private fun render(s: Studio, plan: List<Pair<Int, Int>>): ShortArray {
        val e = s.engine
        e.play()
        val bpm = com.vtlo.acid303.dsp.Param.normToBpm(s.bass.get(com.vtlo.acid303.dsp.Param.TEMPO))
        val barFrames = RATE * 60.0 / bpm * 4
        val out = ArrayList<Short>()
        val buf = FloatArray(1024)
        var frame = 0L
        var bar = 0
        for ((scene, bars) in plan) {
            e.selectScene(scene)
            val end = ((bar + bars) * barFrames).toLong()
            while (frame < end) {
                val n = minOf(512L, end - frame).toInt()
                e.render(buf, n)
                for (i in 0 until n) out.add(((buf[2 * i] + buf[2 * i + 1]) * 0.5f * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                frame += n
            }
            bar += bars
        }
        e.stop()
        return out.toShortArray()
    }

    private fun write(f: File, d: ShortArray) {
        RandomAccessFile(f, "rw").use { r ->
            r.setLength(0)
            val b = java.nio.ByteBuffer.allocate(44 + d.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()); b.putInt(36 + d.size * 2); b.put("WAVEfmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
            b.putInt(RATE); b.putInt(RATE * 2); b.putShort(2); b.putShort(16); b.put("data".toByteArray()); b.putInt(d.size * 2)
            for (v in d) b.putShort(v)
            r.write(b.array())
        }
    }
}
