package com.eigenlux.roamer.playback

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.function.BooleanSupplier
import java.util.function.LongSupplier

/** One FLV transfer. Only an interrupted source can produce a usable partial recording. */
class LiveStreamCopy @JvmOverloads constructor(
    private val limit: Long = MAX_BYTES,
) {
    fun interface Source {
        @Throws(IOException::class)
        fun open(): InputStream?
    }

    enum class End { EOF, STOP, NETWORK, SIZE, TIME, SPACE }

    private var bytes = 0L

    init {
        require(limit in MIN_BYTES.toLong()..MAX_BYTES) { "Invalid file limit" }
    }

    fun bytes(): Long = bytes

    @Throws(IOException::class)
    fun transfer(
        source: Source,
        destination: OutputStream?,
        stop: BooleanSupplier,
        elapsed: LongSupplier,
        lowSpace: BooleanSupplier,
    ): End {
        (destination ?: throw IOException("MediaStore stream unavailable")).use { out ->
            var end: End? = null
            try {
                (source.open() ?: throw IOException("LIVE stream unavailable")).use { input ->
                    end = copy(input, out, stop, elapsed, lowSpace)
                }
            } catch (error: IOException) {
                val finished = end ?: throw error
                if (finished == End.EOF) end = if (stop.asBoolean) End.STOP else End.NETWORK
            }
            return end!!
        }
    }

    @Throws(IOException::class)
    private fun copy(
        input: InputStream,
        out: OutputStream,
        stop: BooleanSupplier,
        elapsed: LongSupplier,
        lowSpace: BooleanSupplier,
    ): End {
        val buffer = ByteArray(MIN_BYTES)
        var buffered = 0
        var minimum = MIN_BYTES.toLong()
        var nextSpaceCheck = SPACE_INTERVAL.toLong()
        val reason: End
        while (true) {
            if (stop.asBoolean) {
                reason = End.STOP
                break
            }
            if (bytes >= limit) {
                reason = End.SIZE
                break
            }
            if (elapsed.asLong >= MAX_MS) {
                reason = End.TIME
                break
            }
            val capacity = minOf(buffer.size.toLong(), limit - bytes).toInt()
            val read = try {
                val n = input.read(buffer, buffered, capacity - buffered)
                if (n == 0) throw IOException("Empty LIVE read")
                n
            } catch (error: IOException) {
                if (bytes < minimum) throw error
                reason = if (stop.asBoolean) End.STOP else End.NETWORK
                break
            }
            if (read < 0) {
                reason = End.EOF
                break
            }
            buffered += read
            if (bytes == 0L) {
                if (buffered < HEADER) continue
                val offset = ((buffer[5].toLong() and 255L) shl 24) or
                    ((buffer[6].toLong() and 255L) shl 16) or
                    ((buffer[7].toLong() and 255L) shl 8) or
                    (buffer[8].toLong() and 255L)
                if (buffer[0] != 'F'.code.toByte() || buffer[1] != 'L'.code.toByte() ||
                    buffer[2] != 'V'.code.toByte() || offset < HEADER || offset > (1 shl 20)
                ) {
                    throw IOException("Invalid FLV header")
                }
                minimum = maxOf(minimum, offset + 4)
            }
            out.write(buffer, 0, buffered)
            bytes += buffered
            buffered = 0
            if (bytes >= nextSpaceCheck) {
                if (lowSpace.asBoolean) {
                    reason = End.SPACE
                    break
                }
                nextSpaceCheck += SPACE_INTERVAL
            }
        }
        if (bytes < minimum) throw IOException("Stream ended at once")
        out.flush()
        return reason
    }

    companion object {
        const val MIN_BYTES = 64 * 1024
        const val MAX_BYTES = 4L shl 30
        const val MAX_MS = 6 * 3_600_000L
        const val SPACE_INTERVAL = 16 shl 20
        private const val HEADER = 9
    }
}
