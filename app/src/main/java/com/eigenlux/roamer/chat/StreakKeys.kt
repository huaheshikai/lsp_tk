package com.eigenlux.roamer.chat

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object StreakKeys {
    @JvmStatic
    fun hash(prefix: String, vararg parts: String): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            for (part in parts) {
                val bytes = part.toByteArray(StandardCharsets.UTF_8)
                digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                digest.update(bytes)
            }
            val result = StringBuilder(prefix)
            val hex = "0123456789abcdef".toCharArray()
            for (value in digest.digest()) {
                val unsigned = value.toInt() and 255
                result.append(hex[unsigned ushr 4]).append(hex[unsigned and 15])
            }
            result.toString()
        } catch (error: Exception) {
            throw IllegalStateException("Cannot form delivery identity", error)
        }
    }

    @JvmStatic
    fun window(activeBefore: Long, endAt: Long): String? {
        val start = seconds(activeBefore)
        val end = seconds(endAt)
        return if (start > 0 && end > start) "$start:$end" else null
    }

    @JvmStatic
    fun seconds(timestamp: Long): Long =
        if (timestamp > 10_000_000_000L) timestamp / 1000L else timestamp
}
