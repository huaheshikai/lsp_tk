package com.eigenlux.roamer.core

import com.eigenlux.roamer.chat.Tombstone
import java.io.IOException
import java.io.InputStream
import java.nio.charset.StandardCharsets

/** Bounded, on-demand reads of Android exit traces. Never search arbitrary memory dumps for words. */
object ExitTrace {
    private const val ANR_BYTES = 6 * 1024
    private const val START_BYTES = 32 * 1024
    private const val TEXT_BYTES = 128 * 1024
    private const val LOW_RAM_BYTES = 4 * 1024 * 1024
    private const val MAX_BYTES = 16 * 1024 * 1024
    private const val JIT_NOTE =
        "Pattern: ART JIT / DexCache::SetResolvedType (compare JingMatrix/Vector#1091; cause unconfirmed)\n"

    @JvmStatic
    @Throws(IOException::class)
    fun read(input: InputStream, anr: Boolean, lowRam: Boolean): String? {
        var limit = if (anr) ANR_BYTES else if (lowRam) LOW_RAM_BYTES else MAX_BYTES
        var data = ByteArray(minOf(START_BYTES, limit))
        var read = 0
        while (read < limit) {
            if (read == data.size) {
                if (read == START_BYTES && Tombstone.isText(data, read)) limit = TEXT_BYTES
                // Check EOF before doubling. Exact-sized inputs need no extra allocation.
                val next = input.read()
                if (next < 0) break
                data = data.copyOf(minOf(limit, read * 2))
                data[read++] = next.toByte()
            }
            val n = input.read(data, read, data.size - read)
            if (n <= 0) break
            read += n
        }
        if (read == 0) return null
        if (anr) return String(data, 0, read, StandardCharsets.UTF_8)
        val parsed = Tombstone.read(data, read) ?: return "(unrecognised native crash record; raw data omitted)"
        return if (artJitPattern(parsed)) parsed + JIT_NOTE else parsed
    }

    /** Require the fault, the crashed thread and frame zero together. Not a diagnosis. */
    @JvmStatic
    fun artJitPattern(trace: String): Boolean {
        var segv = false
        var jit = false
        var top = false
        for (line in trace.split("\n")) {
            val s = line.trim()
            if (s.startsWith("signal ") && s.contains("SIGSEGV")) segv = true
            if (s.startsWith("crashed thread: Jit thread pool (") ||
                (s.startsWith("pid:") && s.contains("name: Jit thread pool "))
            ) {
                jit = true
            }
            if (s.startsWith("#00 pc ") && s.contains("libart.so ") &&
                s.contains("DexCache::SetResolvedType(")
            ) {
                top = true
            }
        }
        return segv && jit && top
    }
}
