package com.vtlo.loopz

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vtlo.core.dsp.Resampler
import java.io.IOException
import java.nio.ByteOrder

/** Decodes any audio file the device can play (MP3, AAC, OGG, FLAC, WAV…) into a stereo track at the engine rate. */
object TrackDecoder {
    const val MAX_SECONDS = 14 * 60

    fun decode(context: Context, uri: Uri, title: String, artist: String, rate: Int): Track {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: throw IOException("No audio track")
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            try {
                codec.configure(format, null, null, 0); codec.start()
                var l = FloatArray(srcRate * 8); var r = FloatArray(srcRate * 8)
                var n = 0
                var float = false
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                while (true) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = codec.getInputBuffer(i)!!
                            val size = extractor.readSampleData(buf, 0)
                            if (size < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0); extractor.advance() }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            srcRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            float = f.containsKey(MediaFormat.KEY_PCM_ENCODING) && f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        o >= 0 -> {
                            val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            val frames = info.size / ((if (float) 4 else 2) * channels)
                            if (n + frames > l.size) { l = l.copyOf(maxOf(l.size * 2, n + frames)); r = r.copyOf(l.size) }
                            for (f in 0 until frames) {
                                var a = 0f; var b = 0f
                                for (c in 0 until channels) { val v = if (float) buf.float else buf.short / 32768f; if (c == 0) a = v; if (c == 1) b = v }
                                l[n] = a; r[n] = if (channels > 1) b else a; n++
                            }
                            codec.releaseOutputBuffer(o, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || n >= srcRate * MAX_SECONDS) break
                        }
                    }
                }
                val ll = Resampler.resample(l.copyOf(n), srcRate, rate)
                val rr = Resampler.resample(r.copyOf(n), srcRate, rate)
                return Track.of(uri.toString(), title, artist, rate, ll, rr)
            } finally { codec.release() }
        } finally { extractor.release() }
    }
}
