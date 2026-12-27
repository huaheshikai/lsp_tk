package com.eigenlux.roamer.chat

import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Reads the part of an Android native crash record ("tombstone") that tells where the crash
 * happened: the signal and fault address, the abort message and causes, and the backtrace of the
 * thread that crashed, as library and function names. Android 12+ writes the record as protobuf
 * (AOSP system/core/debuggerd/proto/tombstone.proto); Android 11 writes text.
 */
object Tombstone {
    /** Frames of the crashing thread kept in the report. */
    const val MAX_FRAMES = 40

    /** The readable summary, or null if the data is neither form. */
    @JvmStatic
    fun read(data: ByteArray, length: Int): String? {
        if (length <= 0) return null
        val text = text(data, length)
        if (text != null) return text
        return try {
            proto(data, length)
        } catch (_: RuntimeException) {
            null
        }
    }

    // ---- Android 12+: protobuf ---------------------------------------------------------------

    private fun proto(data: ByteArray, length: Int): String? {
        val top = Reader(data, 0, length)
        var tid = -1L
        var abort: String? = null
        var signal: IntArray? = null
        val causes = ArrayList<String>()
        val threads = ArrayList<IntArray>()
        val mappings = ArrayList<IntArray>()
        try {
            while (top.more()) {
                val key = top.varint().toInt()
                val field = key ushr 3
                val wire = key and 7
                when {
                    field == 6 && wire == 0 -> tid = top.varint()
                    field == 10 && wire == 2 -> signal = top.range()
                    field == 14 && wire == 2 -> abort = top.string()
                    field == 15 && wire == 2 -> {
                        val cause = top.sub()
                        while (cause.more()) {
                            val k = cause.varint().toInt()
                            if ((k ushr 3) == 1 && (k and 7) == 2) causes.add(cause.string())
                            else cause.skip(k and 7)
                        }
                    }
                    field == 16 && wire == 2 -> threads.add(top.range())
                    field == 17 && wire == 2 -> mappings.add(top.range())
                    else -> top.skip(wire)
                }
            }
        } catch (_: IllegalStateException) {
            // A record larger than the buffer ends mid-field; everything before it still counts.
        }
        val out = StringBuilder()
        var fault = -1L
        if (signal != null) fault = signal(Reader(data, signal[0], signal[1]), out)
        val map = ArrayList<Mapping>()
        try {
            for (entry in mappings) map.add(Mapping(Reader(data, entry[0], entry[1])))
            if (fault >= 0) faultMapping(map, fault, out)
        } catch (_: RuntimeException) {
            // The map is extra; the signal and the backtrace still go in.
        }
        if (!abort.isNullOrEmpty()) out.append("abort: ").append(abort).append('\n')
        for (cause in causes) out.append("cause: ").append(cause).append('\n')
        var found = false
        for (entry in threads) {
            val pair = Reader(data, entry[0], entry[1])
            var id = -1L
            var thread: IntArray? = null
            while (pair.more()) {
                val k = pair.varint().toInt()
                when {
                    (k ushr 3) == 1 && (k and 7) == 0 -> id = pair.varint()
                    (k ushr 3) == 2 && (k and 7) == 2 -> thread = pair.range()
                    else -> pair.skip(k and 7)
                }
            }
            if (thread == null || (tid >= 0 && id != tid)) continue
            thread(Reader(data, thread[0], thread[1]), id, map, out)
            found = true
            break
        }
        if (!found && out.isEmpty()) return null
        if (!found) out.append("(crashing thread not in the record)\n")
        return out.toString()
    }

    private fun faultMapping(map: List<Mapping>, fault: Long, out: StringBuilder) {
        var below: Mapping? = null
        for (mapping in map) {
            if (mapping.contains(fault)) {
                out.append("fault memory: ").append(mapping)
                    .append(", at +0x").append(java.lang.Long.toHexString(fault - mapping.begin)).append('\n')
                return
            }
            if (java.lang.Long.compareUnsigned(mapping.end, fault) <= 0 &&
                (below == null || java.lang.Long.compareUnsigned(mapping.end, below.end) >= 0)
            ) {
                below = mapping
            }
        }
        if (map.isNotEmpty()) out.append("fault memory: none; nearest below is ").append(below).append('\n')
    }

    private class Mapping(input: Reader) {
        var begin = 0L
        var end = 0L
        var offset = 0L
        var read = false
        var write = false
        var execute = false
        var name = ""

        init {
            while (input.more()) {
                val k = input.varint().toInt()
                val field = k ushr 3
                val wire = k and 7
                when {
                    field == 1 && wire == 0 -> begin = input.varint()
                    field == 2 && wire == 0 -> end = input.varint()
                    field == 3 && wire == 0 -> offset = input.varint()
                    field == 4 && wire == 0 -> read = input.varint() != 0L
                    field == 5 && wire == 0 -> write = input.varint() != 0L
                    field == 6 && wire == 0 -> execute = input.varint() != 0L
                    field == 7 && wire == 2 -> name = input.string()
                    else -> input.skip(wire)
                }
            }
        }

        fun contains(address: Long): Boolean =
            java.lang.Long.compareUnsigned(address, begin) >= 0 && java.lang.Long.compareUnsigned(address, end) < 0

        fun code(): Boolean {
            val n = name.lowercase(Locale.ROOT)
            return n.contains("dex") || n.contains(".apk") || n.contains(".jar") || n.contains(".oat") ||
                n.contains(".art") || n.contains("linearalloc") || n.contains("dalvik")
        }

        override fun toString(): String = String.format(
            Locale.ROOT,
            "%s%s%s %s +0x%x (0x%x bytes)",
            if (read) "r" else "-",
            if (write) "w" else "-",
            if (execute) "x" else "-",
            if (name.isEmpty()) "[anonymous]" else shortFile(name),
            offset,
            end - begin
        )
    }

    private fun find(map: List<Mapping>, address: Long): Mapping? = map.firstOrNull { it.contains(address) }

    private fun registers(
        names: List<String>,
        values: List<Long>,
        dumps: List<Array<Any>>,
        map: List<Mapping>,
        out: StringBuilder
    ) {
        val line = StringBuilder()
        for (i in values.indices) {
            val mapping = find(map, values[i]) ?: continue
            line.append("  ").append(names[i]).append(" -> ").append(mapping)
                .append(", at +0x").append(java.lang.Long.toHexString(values[i] - mapping.begin)).append('\n')
        }
        if (line.isNotEmpty()) out.append("registers:\n").append(line)
        val seen = ArrayList<String>()
        val near = StringBuilder()
        for (dump in dumps) {
            val register = dump[0] as String
            val begin = dump[1] as Long
            val memory = dump[2] as ByteArray
            val index = names.indexOf(register)
            val base = if (index < 0) begin else values[index]
            var at = 0
            while (at + 8 <= memory.size && seen.size < 60) {
                var word = 0L
                for (b in 7 downTo 0) word = (word shl 8) or (memory[at + b].toLong() and 0xffL)
                val mapping = find(map, word)
                if (mapping != null && mapping.code()) {
                    val text = "$mapping, at +0x${java.lang.Long.toHexString(word - mapping.begin)}"
                    if (!seen.contains(register + text)) {
                        seen.add(register + text)
                        val offset = begin + at - base
                        near.append("  ").append(register)
                            .append(if (offset < 0) "-0x" else "+0x")
                            .append(java.lang.Long.toHexString(kotlin.math.abs(offset)))
                            .append(" -> ").append(text).append('\n')
                    }
                }
                at += 8
            }
        }
        if (near.isNotEmpty()) out.append("pointers near registers:\n").append(near)
    }

    private fun signal(input: Reader, out: StringBuilder): Long {
        var name: String? = null
        var codeName: String? = null
        var number = 0L
        var code = 0L
        var fault = 0L
        var hasFault = false
        while (input.more()) {
            val k = input.varint().toInt()
            val field = k ushr 3
            val wire = k and 7
            when {
                field == 1 && wire == 0 -> number = input.varint()
                field == 2 && wire == 2 -> name = input.string()
                field == 3 && wire == 0 -> code = input.varint()
                field == 4 && wire == 2 -> codeName = input.string()
                field == 8 && wire == 0 -> hasFault = input.varint() != 0L
                field == 9 && wire == 0 -> fault = input.varint()
                else -> input.skip(wire)
            }
        }
        out.append("signal ").append(name ?: number.toString())
            .append(" (").append(codeName ?: code.toInt().toString()).append(')')
        if (hasFault) out.append(", fault address 0x").append(java.lang.Long.toHexString(fault))
        out.append('\n')
        return if (hasFault) fault else -1L
    }

    private fun thread(input: Reader, id: Long, map: List<Mapping>, out: StringBuilder) {
        var name: String? = null
        val frames = ArrayList<String>()
        val registerNames = ArrayList<String>()
        val registerValues = ArrayList<Long>()
        val dumps = ArrayList<Array<Any>>()
        var total = 0
        while (input.more()) {
            val k = input.varint().toInt()
            val field = k ushr 3
            val wire = k and 7
            when {
                field == 2 && wire == 2 -> name = input.string()
                field == 3 && wire == 2 -> {
                    val register = input.sub()
                    var registerName = "?"
                    var value = 0L
                    while (register.more()) {
                        val r = register.varint().toInt()
                        when {
                            (r ushr 3) == 1 && (r and 7) == 2 -> registerName = register.string()
                            (r ushr 3) == 2 && (r and 7) == 0 -> value = register.varint()
                            else -> register.skip(r and 7)
                        }
                    }
                    registerNames.add(registerName)
                    registerValues.add(value)
                }
                field == 4 && wire == 2 -> {
                    val frame = input.sub()
                    if (total++ < MAX_FRAMES) frames.add(frame(frame, frames.size))
                }
                field == 5 && wire == 2 -> {
                    val dump = input.sub()
                    var register = "?"
                    var begin = 0L
                    var memory = ByteArray(0)
                    while (dump.more()) {
                        val d = dump.varint().toInt()
                        when {
                            (d ushr 3) == 1 && (d and 7) == 2 -> register = dump.string()
                            (d ushr 3) == 3 && (d and 7) == 0 -> begin = dump.varint()
                            (d ushr 3) == 4 && (d and 7) == 2 -> memory = dump.bytes()
                            else -> dump.skip(d and 7)
                        }
                    }
                    dumps.add(arrayOf(register, begin, memory))
                }
                else -> input.skip(wire)
            }
        }
        out.append("crashed thread: ").append(name ?: "?").append(" (").append(id).append(")\n")
        for (frame in frames) out.append(frame).append('\n')
        if (total > frames.size) out.append("  … ").append(total - frames.size).append(" more frames\n")
        try {
            registers(registerNames, registerValues, dumps, map, out)
        } catch (_: RuntimeException) {
            // Registers are extra; the backtrace is already in.
        }
    }

    private fun frame(input: Reader, index: Int): String {
        var pc = 0L
        var offset = 0L
        var function: String? = null
        var file: String? = null
        while (input.more()) {
            val k = input.varint().toInt()
            val field = k ushr 3
            val wire = k and 7
            when {
                field == 1 && wire == 0 -> pc = input.varint()
                field == 4 && wire == 2 -> function = input.string()
                field == 5 && wire == 0 -> offset = input.varint()
                field == 6 && wire == 2 -> file = input.string()
                else -> input.skip(wire)
            }
        }
        val line = StringBuilder(String.format(Locale.ROOT, "  #%02d pc %08x  %s", index, pc, shortFile(file)))
        if (!function.isNullOrEmpty()) line.append(" (").append(function).append('+').append(offset).append(')')
        return line.toString()
    }

    @JvmStatic
    fun shortFile(file: String?): String {
        if (file.isNullOrEmpty()) return "?"
        val slash = file.lastIndexOf('/')
        return if (slash < 0) file else file.substring(slash + 1)
    }

    private class Reader(private val data: ByteArray, private var at: Int, to: Int) {
        private val end = minOf(to, data.size)

        fun more(): Boolean = at < end

        fun varint(): Long {
            var value = 0L
            var shift = 0
            while (shift < 64) {
                if (at >= end) throw IllegalStateException("truncated varint")
                val b = data[at++]
                value = value or ((b.toLong() and 0x7fL) shl shift)
                if ((b.toInt() and 0x80) == 0) return value
                shift += 7
            }
            throw IllegalStateException("bad varint")
        }

        fun range(): IntArray {
            val length = varint()
            if (length < 0 || length > end - at) throw IllegalStateException("bad length")
            val range = intArrayOf(at, at + length.toInt())
            at += length.toInt()
            return range
        }

        fun sub(): Reader {
            val range = range()
            return Reader(data, range[0], range[1])
        }

        fun string(): String {
            val range = range()
            return String(data, range[0], range[1] - range[0], StandardCharsets.UTF_8)
        }

        fun bytes(): ByteArray {
            val range = range()
            return data.copyOfRange(range[0], range[1])
        }

        fun skip(wire: Int) {
            when (wire) {
                0 -> varint()
                1 -> at += 8
                2 -> range()
                5 -> at += 4
                else -> throw IllegalStateException("wire type $wire")
            }
            if (at > end) throw IllegalStateException("truncated field")
        }
    }

    // ---- Android 11: text --------------------------------------------------------------------

    @JvmStatic
    fun isText(data: ByteArray, length: Int): Boolean {
        val head = String(data, 0, minOf(length, 64), StandardCharsets.US_ASCII)
        return head.startsWith("*** ***") || head.startsWith("Build fingerprint")
    }

    private fun text(data: ByteArray, length: Int): String? {
        if (!isText(data, length)) return null
        val all = String(data, 0, length, StandardCharsets.UTF_8)
        val out = StringBuilder()
        var frames = 0
        for (line in all.split("\n")) {
            if (line.startsWith("--- --- ---")) break
            val trimmed = line.trim()
            if (trimmed.startsWith("pid:") || trimmed.startsWith("signal ") ||
                trimmed.startsWith("Abort message") || trimmed.startsWith("Cause:")
            ) {
                out.append(trimmed).append('\n')
            } else if (trimmed.startsWith("#") && frames < MAX_FRAMES) {
                out.append("  ").append(trimmed.replace(Regex("/data/app/\\S*/"), "")).append('\n')
                frames++
            }
        }
        return if (out.isEmpty()) null else out.toString()
    }
}
