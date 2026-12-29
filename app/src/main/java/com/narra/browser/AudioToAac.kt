package com.narra.browser

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException

/** mp4 に入れられない音声(MP3 など)を、AAC の m4a に変換する */
object AudioToAac {
    /** 音声が AAC なら false */
    fun needed(file: File): Boolean {
        val x = MediaExtractor()
        return try {
            x.setDataSource(file.path)
            x.trackCount > 0 && x.getTrackFormat(0).getString(MediaFormat.KEY_MIME) != MediaFormat.MIMETYPE_AUDIO_AAC
        } finally {
            x.release()
        }
    }

    fun convert(input: File, out: File, stop: () -> Boolean) {
        val x = MediaExtractor()
        var dec: MediaCodec? = null
        var enc: MediaCodec? = null
        val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            x.setDataSource(input.path)
            x.selectTrack(0)
            val format = x.getTrackFormat(0)
            val decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            dec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var track = -1
            var finished = false
            var bytesPerSecond = 0L
            var frame = 4
            var written = 0L
            var inputDone = false
            var decodeDone = false

            fun drain() {
                val e = enc ?: return
                while (!finished) {
                    val i = e.dequeueOutputBuffer(encInfo, 10000)
                    if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        track = muxer.addTrack(e.outputFormat)
                        muxer.start()
                    } else if (i >= 0) {
                        val config = encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                        if (!config && encInfo.size > 0) muxer.writeSampleData(track, e.getOutputBuffer(i)!!, encInfo)
                        if (encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finished = true
                        e.releaseOutputBuffer(i, false)
                    } else break
                }
            }

            while (!finished) {
                if (stop()) throw IOException("中止しました")
                if (!inputDone) {
                    val i = decoder.dequeueInputBuffer(10000)
                    if (i >= 0) {
                        val n = x.readSampleData(decoder.getInputBuffer(i)!!, 0)
                        if (n < 0) {
                            decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(i, 0, n, x.sampleTime, 0)
                            x.advance()
                        }
                    }
                }
                if (!decodeDone) {
                    val o = decoder.dequeueOutputBuffer(info, 10000)
                    if (o >= 0) {
                        val e = enc ?: run {
                            val pcm = decoder.outputFormat
                            val rate = pcm.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            val channels = pcm.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            frame = channels * 2
                            bytesPerSecond = rate.toLong() * frame
                            val target = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels)
                            target.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                            target.setInteger(MediaFormat.KEY_BIT_RATE, 96000 * channels)
                            val created = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                            enc = created
                            created.configure(target, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                            created.start()
                            created
                        }
                        val data = decoder.getOutputBuffer(o)!!
                        data.position(info.offset)
                        data.limit(info.offset + info.size)
                        val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        var endSent = false
                        // 大きい場合は分けて渡す。最後は終了の印も送る
                        while (data.hasRemaining() || (end && !endSent)) {
                            if (stop()) throw IOException("中止しました")
                            val j = e.dequeueInputBuffer(10000)
                            if (j >= 0) {
                                val buf = e.getInputBuffer(j)!!
                                buf.clear()
                                val n = minOf(data.remaining(), buf.capacity() / frame * frame)
                                val part = data.duplicate()
                                part.limit(part.position() + n)
                                buf.put(part)
                                data.position(data.position() + n)
                                val last = end && !data.hasRemaining()
                                e.queueInputBuffer(j, 0, n, written * 1_000_000 / bytesPerSecond,
                                    if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                                written += n
                                if (last) endSent = true
                            }
                            drain()
                        }
                        decoder.releaseOutputBuffer(o, false)
                        if (end) decodeDone = true
                    }
                }
                drain()
            }
            muxer.stop()
        } finally {
            runCatching { dec?.release() }
            runCatching { enc?.release() }
            x.release()
            runCatching { muxer.release() }
        }
    }
}
