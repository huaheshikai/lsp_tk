package com.eigenlux.roamer.media

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** Resource bounds for the settings screen's small sticker and avatar previews. */
object PreviewImage {
    /** Largest power of two that keeps the long edge at or above the requested size. */
    @JvmStatic
    @Throws(IOException::class)
    fun sample(width: Int, height: Int, limit: Int): Int {
        if (width <= 0 || height <= 0 || limit <= 0) throw IOException("Invalid preview dimensions")
        return Integer.highestOneBit(maxOf(1, maxOf(width, height) / limit))
    }

    /** Enforce the limit on the stream, including when a server omits or understates its length. */
    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream, length: Long, maxBytes: Int): ByteArray? {
        if (maxBytes <= 0 || length > maxBytes || Thread.currentThread().isInterrupted) return null
        val output = ByteArrayOutputStream(
            if (length > 0) minOf(length, 128L * 1024).toInt() else minOf(maxBytes, 8192)
        )
        val buffer = ByteArray(minOf(maxBytes, 16 * 1024))
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            if (read == 0 || Thread.currentThread().isInterrupted || read > maxBytes - output.size()) return null
            output.write(buffer, 0, read)
        }
        return if (output.size() == 0) null else output.toByteArray()
    }
}
