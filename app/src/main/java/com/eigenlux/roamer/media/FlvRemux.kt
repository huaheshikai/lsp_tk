package com.eigenlux.roamer.media

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

object FlvRemux {
    const val AVC = "video/avc"
    const val HEVC = "video/hevc"
    private const val AAC = "audio/mp4a-latm"
    private val START = byteArrayOf(0, 0, 0, 1)
    private val RATES = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)
    private const val SCAN_TAGS = 2000

    fun interface Source {
        @Throws(IOException::class)
        fun open(): InputStream?
    }

    class VideoConfig(
        @JvmField val mime: String,
        @JvmField val csd0: ByteArray,
        @JvmField val csd1: ByteArray?,
        @JvmField val lengthSize: Int
    )

    class AudioConfig(
        @JvmField val asc: ByteArray,
        @JvmField val sampleRate: Int,
        @JvmField val channels: Int
    )

    class Video {
        @JvmField var mime: String? = null
        @JvmField var config = false
        @JvmField var key = false
        @JvmField var cts = 0
        @JvmField var offset = 0
    }

    class Tag {
        @JvmField var type = 0
        @JvmField var timestamp = 0L
        @JvmField var size = 0
        @JvmField var data = ByteArray(64 * 1024)
    }

    private class Probe {
        var video: VideoConfig? = null
        var audio: AudioConfig? = null
        var width = 0
        var height = 0
    }

    @Throws(IOException::class)
    private fun probe(source: Source): Probe {
        val probe = Probe()
        var hasVideo = false
        var hasAudio = false
        val video = Video()
        val tag = Tag()
        Reader(source.open()).use { reader ->
            var seen = 0
            while (seen < SCAN_TAGS && reader.next(tag)) {
                if (tag.type == 18) {
                    if (probe.width == 0) probe.width = metaNumber(tag.data, tag.size, "width").toInt()
                    if (probe.height == 0) probe.height = metaNumber(tag.data, tag.size, "height").toInt()
                } else if (tag.type == 9 && parseVideo(tag.data, tag.size, video)) {
                    hasVideo = true
                    val mime = video.mime ?: throw IOException("unsupported video codec")
                    if (video.config && probe.video == null) probe.video = videoConfig(mime, tag.data, video.offset, tag.size)
                } else if (tag.type == 8 && tag.size >= 2) {
                    hasAudio = true
                    if (((tag.data[0].toInt() and 0xFF) shr 4) != 10) throw IOException("unsupported audio codec")
                    if (tag.data[1].toInt() == 0 && probe.audio == null) probe.audio = audioConfig(tag.data, 2, tag.size)
                }
                if (probe.video != null && probe.audio != null) break
                if (seen > 300 && (!hasVideo || probe.video != null) && (!hasAudio || probe.audio != null)) break
                seen++
            }
        }
        if (hasVideo && probe.video == null) throw IOException("no video configuration")
        if (hasAudio && probe.audio == null) throw IOException("no audio configuration")
        if (probe.video == null && probe.audio == null) throw IOException("no media")
        return probe
    }

    @JvmStatic
    @Throws(IOException::class)
    fun remux(source: Source, out: FileDescriptor, width: Int, height: Int) {
        val probe = probe(source)
        val videoConfig = probe.video
        val audioConfig = probe.audio
        var w = width
        var h = height
        if (w <= 0 || h <= 0) {
            w = probe.width
            h = probe.height
        }
        if (w <= 0 || h <= 0) {
            w = 720
            h = 1280
        }

        val video = Video()
        val tag = Tag()
        val muxer = MediaMuxer(out, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var started = false
        try {
            var videoTrack = -1
            var audioTrack = -1
            if (videoConfig != null) {
                val format = MediaFormat.createVideoFormat(videoConfig.mime, w, h)
                format.setByteBuffer("csd-0", ByteBuffer.wrap(videoConfig.csd0))
                if (videoConfig.csd1 != null) format.setByteBuffer("csd-1", ByteBuffer.wrap(videoConfig.csd1))
                videoTrack = muxer.addTrack(format)
            }
            if (audioConfig != null) {
                val format = MediaFormat.createAudioFormat(AAC, audioConfig.sampleRate, audioConfig.channels)
                format.setByteBuffer("csd-0", ByteBuffer.wrap(audioConfig.asc))
                audioTrack = muxer.addTrack(format)
            }
            muxer.start()
            started = true

            val info = MediaCodec.BufferInfo()
            var frame = ByteArray(256 * 1024)
            var base = -1L
            var lastVideo = Long.MIN_VALUE
            var lastAudio = Long.MIN_VALUE
            var written = 0
            Reader(source.open()).use { reader ->
                while (reader.next(tag)) {
                    if (tag.type == 9 && videoTrack >= 0 && videoConfig != null) {
                        if (!parseVideo(tag.data, tag.size, video) || video.config || videoConfig.mime != video.mime) continue
                        if (base < 0 && !video.key) continue
                        if (base < 0) base = tag.timestamp
                        val dts = maxOf(tag.timestamp, if (lastVideo == Long.MIN_VALUE) tag.timestamp else lastVideo + 1)
                        lastVideo = dts
                        val length = tag.size - video.offset
                        if (length <= 0) continue
                        // Each 2-byte unit (1-byte length) can grow to 5 bytes with its start code.
                        if (frame.size < length * 3 + 16) frame = ByteArray(length * 3 + 16)
                        val size = annexB(tag.data, video.offset, tag.size, videoConfig.lengthSize, frame)
                        if (size <= 0) continue
                        info.set(
                            0,
                            size,
                            maxOf(0L, dts + video.cts - base) * 1000L,
                            if (video.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        )
                        muxer.writeSampleData(videoTrack, ByteBuffer.wrap(frame), info)
                        written++
                    } else if (tag.type == 8 && audioTrack >= 0 && tag.size > 2 && tag.data[1].toInt() == 1) {
                        if (base < 0 && videoTrack >= 0) continue
                        if (base < 0) base = tag.timestamp
                        if (tag.timestamp < base) continue
                        val time = maxOf(tag.timestamp, if (lastAudio == Long.MIN_VALUE) tag.timestamp else lastAudio + 1)
                        lastAudio = time
                        info.set(2, tag.size - 2, (time - base) * 1000L, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        muxer.writeSampleData(audioTrack, ByteBuffer.wrap(tag.data), info)
                        written++
                    }
                }
            }
            if (written == 0) throw IOException("no samples")
            muxer.stop()
            started = false
        } finally {
            if (started) {
                try {
                    muxer.stop()
                } catch (_: RuntimeException) {
                }
            }
            muxer.release()
        }
    }

    @JvmStatic
    fun parseVideo(d: ByteArray, size: Int, out: Video): Boolean {
        if (size < 1) return false
        val first = d[0].toInt() and 0xFF
        out.mime = null
        out.config = false
        out.cts = 0
        if ((first and 0x80) != 0) {
            if (size < 5) return false
            val frame = (first shr 4) and 0x07
            val packet = first and 0x0F
            val fourcc = String(d, 1, 4, StandardCharsets.US_ASCII)
            out.mime = when (fourcc) {
                "hvc1" -> HEVC
                "avc1" -> AVC
                else -> null
            }
            out.key = frame == 1
            if (frame == 5) return false
            when (packet) {
                0 -> {
                    out.config = true
                    out.offset = 5
                }
                1 -> {
                    if (size < 8) return false
                    out.cts = signed24(d, 5)
                    out.offset = 8
                }
                3 -> {
                    out.offset = 5
                }
                else -> return false
            }
            return true
        }
        val frame = first shr 4
        val codec = first and 0x0F
        if (frame == 5 || size < 5) return false
        out.mime = when (codec) {
            7 -> AVC
            12 -> HEVC
            else -> null
        }
        out.key = frame == 1
        when (d[1].toInt()) {
            0 -> out.config = true
            1 -> out.cts = signed24(d, 2)
            else -> return false
        }
        out.offset = 5
        return true
    }

    @JvmStatic
    @Throws(IOException::class)
    fun videoConfig(mime: String, d: ByteArray, offset: Int, end: Int): VideoConfig =
        if (AVC == mime) avcConfig(d, offset, end) else hevcConfig(d, offset, end)

    @JvmStatic
    @Throws(IOException::class)
    fun avcConfig(d: ByteArray, offset: Int, end: Int): VideoConfig {
        if (end - offset < 7) throw IOException("short avcC")
        val lengthSize = (d[offset + 4].toInt() and 0x03) + 1
        var position = offset + 5
        val sps = ByteArrayOutputStream()
        val pps = ByteArrayOutputStream()
        var count = d[position++].toInt() and 0x1F
        for (i in 0 until count) position = copyUnit(d, position, end, sps)
        if (position >= end) throw IOException("avcC without PPS")
        count = d[position++].toInt() and 0xFF
        for (i in 0 until count) position = copyUnit(d, position, end, pps)
        if (sps.size() == 0 || pps.size() == 0) throw IOException("avcC without parameter sets")
        return VideoConfig(AVC, sps.toByteArray(), pps.toByteArray(), lengthSize)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun hevcConfig(d: ByteArray, offset: Int, end: Int): VideoConfig {
        if (end - offset < 23) throw IOException("short hvcC")
        val lengthSize = (d[offset + 21].toInt() and 0x03) + 1
        val arrays = d[offset + 22].toInt() and 0xFF
        var position = offset + 23
        val units = ByteArrayOutputStream()
        for (a in 0 until arrays) {
            if (position + 3 > end) throw IOException("short hvcC array")
            val type = d[position].toInt() and 0x3F
            val count = u16(d, position + 1)
            position += 3
            for (i in 0 until count) {
                if (type in 32..34) {
                    position = copyUnit(d, position, end, units)
                } else {
                    if (position + 2 > end) throw IOException("short hvcC unit")
                    position += 2 + u16(d, position)
                }
            }
        }
        if (units.size() == 0) throw IOException("hvcC without parameter sets")
        return VideoConfig(HEVC, units.toByteArray(), null, lengthSize)
    }

    @JvmStatic
    @Throws(IOException::class)
    fun audioConfig(d: ByteArray, offset: Int, end: Int): AudioConfig {
        if (end - offset < 2) throw IOException("short AudioSpecificConfig")
        val asc = ByteArray(end - offset)
        System.arraycopy(d, offset, asc, 0, asc.size)
        val bits = Bits(asc)
        val type = bits.read(5)
        if (type == 31) bits.read(6)
        val index = bits.read(4)
        val rate = if (index == 15) bits.read(24) else if (index < RATES.size) RATES[index] else 0
        val channels = bits.read(4)
        if (rate <= 0) throw IOException("bad AAC sample rate")
        return AudioConfig(asc, rate, if (channels in 1..7) channels else 2)
    }

    @JvmStatic
    fun annexB(d: ByteArray, offset: Int, end: Int, lengthSize: Int, out: ByteArray): Int {
        var written = 0
        var position = offset
        while (position + lengthSize <= end) {
            var length = 0
            for (i in 0 until lengthSize) length = (length shl 8) or (d[position + i].toInt() and 0xFF)
            position += lengthSize
            if (length <= 0 || position + length > end) break
            System.arraycopy(START, 0, out, written, 4)
            System.arraycopy(d, position, out, written + 4, length)
            written += 4 + length
            position += length
        }
        return written
    }

    @JvmStatic
    fun metaNumber(d: ByteArray, size: Int, key: String): Double {
        val name = key.toByteArray(StandardCharsets.US_ASCII)
        var i = 0
        while (i + 2 + name.size + 9 <= size) {
            if (d[i].toInt() != 0 || (d[i + 1].toInt() and 0xFF) != name.size) {
                i++
                continue
            }
            var match = true
            var j = 0
            while (j < name.size && match) {
                match = d[i + 2 + j] == name[j]
                j++
            }
            if (!match || d[i + 2 + name.size].toInt() != 0) {
                i++
                continue
            }
            var bits = 0L
            for (k in 0 until 8) {
                bits = (bits shl 8) or (d[i + 3 + name.size + k].toLong() and 0xFFL)
            }
            val value = java.lang.Double.longBitsToDouble(bits)
            return if (value > 0 && value < 100_000) value else 0.0
        }
        return 0.0
    }

    @Throws(IOException::class)
    private fun copyUnit(d: ByteArray, position: Int, end: Int, out: ByteArrayOutputStream): Int {
        if (position + 2 > end) throw IOException("short parameter set")
        val length = u16(d, position)
        val start = position + 2
        if (start + length > end) throw IOException("short parameter set")
        out.write(START, 0, 4)
        out.write(d, start, length)
        return start + length
    }

    private fun u16(d: ByteArray, offset: Int): Int =
        ((d[offset].toInt() and 0xFF) shl 8) or (d[offset + 1].toInt() and 0xFF)

    private fun signed24(d: ByteArray, offset: Int): Int {
        val value = ((d[offset].toInt() and 0xFF) shl 16) or
            ((d[offset + 1].toInt() and 0xFF) shl 8) or
            (d[offset + 2].toInt() and 0xFF)
        return if ((value and 0x800000) != 0) value - 0x1000000 else value
    }

    class Reader @Throws(IOException::class) constructor(raw: InputStream?) : Closeable {
        private val input: InputStream
        private val header = ByteArray(11)

        init {
            if (raw == null) throw IOException("no input")
            input = BufferedInputStream(raw, 256 * 1024)
            val head = ByteArray(9)
            if (!fill(head, 9)) throw IOException("short FLV header")
            if (head[0].toInt() != 'F'.code || head[1].toInt() != 'L'.code || head[2].toInt() != 'V'.code) {
                throw IOException("not an FLV file")
            }
            val offset = ((head[5].toLong() and 0xFFL) shl 24) or
                (((head[6].toInt() and 0xFF) shl 16).toLong()) or
                (((head[7].toInt() and 0xFF) shl 8).toLong()) or
                ((head[8].toInt() and 0xFF).toLong())
            if (offset < 9 || offset > (1 shl 20)) throw IOException("bad FLV header")
            skipFully(offset.toInt() - 9 + 4)
        }

        @Throws(IOException::class)
        fun next(tag: Tag): Boolean {
            if (!fill(header, 11)) return false
            val size = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            val time = (((header[4].toInt() and 0xFF) shl 16).toLong()) or
                (((header[5].toInt() and 0xFF) shl 8).toLong()) or
                ((header[6].toInt() and 0xFF).toLong()) or
                ((header[7].toLong() and 0xFFL) shl 24)
            if (tag.data.size < size) tag.data = ByteArray(size)
            if (!fill(tag.data, size)) return false
            skipFully(4)
            tag.type = header[0].toInt() and 0x1F
            tag.timestamp = time
            tag.size = size
            return true
        }

        @Throws(IOException::class)
        private fun fill(buffer: ByteArray, length: Int): Boolean {
            var read = 0
            while (read < length) {
                val count = input.read(buffer, read, length - read)
                if (count < 0) return false
                read += count
            }
            return true
        }

        @Throws(IOException::class)
        private fun skipFully(count: Int) {
            var remaining = count
            while (remaining > 0) {
                var skipped = input.skip(remaining.toLong())
                if (skipped <= 0) {
                    if (input.read() < 0) return
                    skipped = 1
                }
                remaining -= skipped.toInt()
            }
        }

        @Throws(IOException::class)
        override fun close() {
            input.close()
        }
    }

    private class Bits(private val data: ByteArray) {
        private var position = 0

        fun read(count: Int): Int {
            var value = 0
            for (i in 0 until count) {
                val index = position shr 3
                val bit = if (index < data.size) ((data[index].toInt() and 0xFF) shr (7 - (position and 7))) and 1 else 0
                value = (value shl 1) or bit
                position++
            }
            return value
        }
    }
}
