package com.eigenlux.roamer.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.charset.StandardCharsets
import java.util.Arrays
import java.util.zip.DataFormatException
import java.util.zip.Inflater

/**
 * Finds obfuscated TikTok code by the string constants it uses. String literals survive
 * obfuscation, so this keeps hooks working across TikTok updates without name tables.
 */
class DexFinder @JvmOverloads constructor(
    apkPaths: List<String>,
    private val scratch: File? = null,
) {
    /** A method that loads one of the searched strings. */
    class Hit(
        @JvmField val className: String,
        @JvmField val methodName: String,
    )

    private val dexes = ArrayList<ByteBuffer>()

    init {
        for (path in apkPaths) {
            try {
                mapDexEntries(File(path))
            } catch (error: IOException) {
                RuntimeLog.log("dex index skipped ${File(path).name}: ${error.javaClass.simpleName}")
            } catch (error: RuntimeException) {
                RuntimeLog.log("dex index skipped ${File(path).name}: ${error.javaClass.simpleName}")
            }
        }
    }

    /** Classes defined anywhere in TikTok's code whose simple name is [simpleName]. */
    fun classesNamed(simpleName: String): List<String> {
        val tail = "/$simpleName;".toByteArray(StandardCharsets.UTF_8)
        val found = ArrayList<String>()
        for (dex in dexes) {
            val count = dex.getInt(0x60)
            val definitions = dex.getInt(0x64)
            val typeIds = dex.getInt(0x44)
            val stringIds = dex.getInt(0x3C)
            for (index in 0 until count) {
                val type = dex.getInt(definitions + index * 32)
                var offset = dex.getInt(stringIds + dex.getInt(typeIds + type * 4) * 4)
                while ((dex.get(offset++).toInt() and 0x80) != 0) { /* skip uleb128 length */ }
                var end = offset
                while (dex.get(end).toInt() != 0) end++
                if (end - offset < tail.size) continue
                var match = true
                var at = 0
                while (at < tail.size && match) {
                    match = dex.get(end - tail.size + at) == tail[at]
                    at++
                }
                if (match) found.add(typeName(dex, type))
            }
        }
        return found
    }

    /** Methods whose code contains a const-string of [literal]. */
    fun methodsUsing(literal: String): List<Hit> {
        val hits = ArrayList<Hit>()
        for (dex in dexes) {
            val index = findString(dex, literal)
            if (index >= 0) {
                scanCode(dex, { _, position, opcode, start ->
                    if (opcode == 0x1a) return@scanCode (dex.getShort(start + position * 2 + 2).toInt() and 0xffff) == index
                    opcode == 0x1b && dex.getInt(start + position * 2 + 2) == index
                }, hits)
            }
        }
        return hits
    }

    /** Methods that reference [className] via const-class, new-instance, check-cast or instance-of. */
    fun methodsReferencing(className: String): List<Hit> {
        val hits = ArrayList<Hit>()
        val descriptor = "L${className.replace('.', '/')};"
        for (dex in dexes) {
            val string = findString(dex, descriptor)
            if (string < 0) continue
            val type = findType(dex, string)
            if (type < 0) continue
            scanCode(dex, { _, position, opcode, start ->
                if (opcode == 0x1c || opcode == 0x1f || opcode == 0x22) {
                    return@scanCode (dex.getShort(start + position * 2 + 2).toInt() and 0xffff) == type
                }
                opcode == 0x20 && (dex.getShort(start + position * 2 + 2).toInt() and 0xffff) == type
            }, hits)
        }
        return hits
    }

    /** Methods that invoke any method named [methodName] declared on [className]. */
    fun methodsCalling(className: String, methodName: String): List<Hit> {
        val hits = ArrayList<Hit>()
        val descriptor = "L${className.replace('.', '/')};"
        for (dex in dexes) {
            val string = findString(dex, descriptor)
            val name = findString(dex, methodName)
            if (string < 0 || name < 0) continue
            val type = findType(dex, string)
            if (type < 0) continue
            val methodIds = dex.getInt(0x5C)
            scanCode(dex, { _, position, opcode, start ->
                if ((opcode < 0x6e || opcode > 0x72) && (opcode < 0x74 || opcode > 0x78)) return@scanCode false
                val target = dex.getShort(start + position * 2 + 2).toInt() and 0xffff
                (dex.getShort(methodIds + target * 8).toInt() and 0xffff) == type &&
                    dex.getInt(methodIds + target * 8 + 4) == name
            }, hits)
        }
        return hits
    }

    /** "class#method" for every method invoked from `className#methodName`. */
    fun invokedBy(className: String, methodName: String): List<String> {
        val calls = ArrayList<String>()
        val descriptor = "L${className.replace('.', '/')};"
        for (dex in dexes) {
            val string = findString(dex, descriptor)
            if (string < 0) continue
            val type = findType(dex, string)
            if (type < 0) continue
            val methodIds = dex.getInt(0x5C)
            forEachMethod(dex, type) { _, methodIndex, code ->
                if (methodName != string(dex, dex.getInt(methodIds + methodIndex * 8 + 4))) return@forEachMethod
                walk(dex, code) { _, position, opcode, start ->
                    if (opcode in 0x6e..0x72 || opcode in 0x74..0x78) {
                        val target = dex.getShort(start + position * 2 + 2).toInt() and 0xffff
                        val owner = dex.getShort(methodIds + target * 8).toInt() and 0xffff
                        calls.add("${typeName(dex, owner)}#${string(dex, dex.getInt(methodIds + target * 8 + 4))}")
                    }
                    false
                }
            }
        }
        return calls
    }

    fun classesUsing(literal: String): Set<String> {
        val result = LinkedHashSet<String>()
        for (hit in methodsUsing(literal)) result.add(hit.className)
        return result
    }

    @Throws(IOException::class)
    private fun mapDexEntries(apk: File) {
        RandomAccessFile(apk, "r").use { file ->
            file.channel.use { channel ->
                val length = channel.size()
                val tail = minOf(length, 65_557L).toInt()
                val end = ByteBuffer.allocate(tail).order(ByteOrder.LITTLE_ENDIAN)
                channel.read(end, length - tail)
                var eocd = -1
                for (position in tail - 22 downTo 0) {
                    if (end.getInt(position) == 0x06054b50) {
                        eocd = position
                        break
                    }
                }
                if (eocd < 0) throw IOException("No zip directory")
                val entries = end.getShort(eocd + 10).toInt() and 0xffff
                val directoryOffset = end.getInt(eocd + 16).toLong() and 0xffffffffL
                val directorySize = end.getInt(eocd + 12).toLong() and 0xffffffffL
                val directory = ByteBuffer.allocate(directorySize.toInt()).order(ByteOrder.LITTLE_ENDIAN)
                channel.read(directory, directoryOffset)
                val packed = ArrayList<LongArray>()
                val packedNames = ArrayList<String>()
                var position = 0
                for (entry in 0 until entries) {
                    if (directory.getInt(position) != 0x02014b50) break
                    val method = directory.getShort(position + 10).toInt() and 0xffff
                    val size = directory.getInt(position + 24).toLong() and 0xffffffffL
                    val nameLength = directory.getShort(position + 28).toInt() and 0xffff
                    val extraLength = directory.getShort(position + 30).toInt() and 0xffff
                    val commentLength = directory.getShort(position + 32).toInt() and 0xffff
                    val localOffset = directory.getInt(position + 42).toLong() and 0xffffffffL
                    val nameBytes = ByteArray(nameLength) { idx -> directory.get(position + 46 + idx) }
                    val name = String(nameBytes, StandardCharsets.UTF_8)
                    val packedSize = directory.getInt(position + 20).toLong() and 0xffffffffL
                    position += 46 + nameLength + extraLength + commentLength
                    if (!name.startsWith("classes") || !name.endsWith(".dex") || name.contains("/")) continue
                    val local = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
                    channel.read(local, localOffset)
                    val data = localOffset + 30 + (local.getShort(26).toInt() and 0xffff) + (local.getShort(28).toInt() and 0xffff)
                    if (method == 8) {
                        packed.add(longArrayOf(data, packedSize, size))
                        packedNames.add(name)
                        continue
                    }
                    if (method != 0) continue
                    val mapped = channel.map(FileChannel.MapMode.READ_ONLY, data, size)
                    mapped.order(ByteOrder.LITTLE_ENDIAN)
                    dexes.add(mapped)
                }
                if (packed.isEmpty()) return
                val fromVdex = mapVdex(apk)
                if (fromVdex >= packed.size) {
                    RuntimeLog.log("dex index: ${apk.name} read from vdex ($fromVdex)")
                    return
                }
                val scratchDir = scratch ?: throw IOException("compressed dex and no scratch folder")
                val start = System.currentTimeMillis()
                for (index in packed.indices) {
                    val entry = packed[index]
                    val out = File(scratchDir, "${apk.name}-${packedNames[index]}")
                    if (out.length() != entry[2]) unpack(channel, entry[0], entry[1], out)
                    dexes.add(map(out))
                }
                RuntimeLog.log(
                    "dex index: ${apk.name} unpacked ${packed.size} dex in ${System.currentTimeMillis() - start} ms",
                )
            }
        }
    }

    private fun mapVdex(apk: File): Int {
        val oat = File(apk.parentFile, "oat")
        val base = apk.name.replaceFirst(Regex("\\.apk$"), "")
        for (isa in arrayOf("arm64", "arm", "x86_64", "x86", "riscv64")) {
            val vdex = File(File(oat, isa), "$base.vdex")
            if (!vdex.isFile) continue
            val found = ArrayList<ByteBuffer>()
            try {
                val file = map(vdex)
                val limit = file.capacity() - 0x70
                var at = 0
                while (at <= limit) {
                    if (file.getInt(at) != 0x0a786564 ||
                        file.getInt(at + 0x28) != 0x12345678 ||
                        file.getInt(at + 0x24) != 0x70
                    ) {
                        at += 4
                        continue
                    }
                    val size = file.getInt(at + 0x20)
                    if (size < 0x70 || size > file.capacity() - at) {
                        at += 4
                        continue
                    }
                    val dup = file.duplicate()
                    dup.position(at)
                    dup.limit(at + size)
                    val slice = dup.slice()
                    slice.order(ByteOrder.LITTLE_ENDIAN)
                    found.add(slice)
                    at += (size and 3.inv())
                }
            } catch (_: IOException) {
                continue
            } catch (_: RuntimeException) {
                continue
            }
            if (found.isNotEmpty()) {
                dexes.addAll(found)
                return found.size
            }
        }
        return 0
    }

    companion object {
        private val WIDTH = IntArray(256).also { width ->
            Arrays.fill(width, 1)
            val ranges = arrayOf(
                intArrayOf(0x02, 0x02, 2), intArrayOf(0x03, 0x03, 3), intArrayOf(0x05, 0x05, 2),
                intArrayOf(0x06, 0x06, 3), intArrayOf(0x08, 0x08, 2), intArrayOf(0x09, 0x09, 3),
                intArrayOf(0x13, 0x13, 2), intArrayOf(0x14, 0x14, 3), intArrayOf(0x15, 0x16, 2),
                intArrayOf(0x17, 0x17, 3), intArrayOf(0x18, 0x18, 5), intArrayOf(0x19, 0x19, 2),
                intArrayOf(0x1a, 0x1a, 2), intArrayOf(0x1b, 0x1b, 3), intArrayOf(0x1c, 0x1c, 2),
                intArrayOf(0x1f, 0x20, 2), intArrayOf(0x22, 0x23, 2), intArrayOf(0x24, 0x26, 3),
                intArrayOf(0x29, 0x29, 2), intArrayOf(0x2a, 0x2c, 3), intArrayOf(0x2d, 0x31, 2),
                intArrayOf(0x32, 0x3d, 2), intArrayOf(0x44, 0x6d, 2), intArrayOf(0x6e, 0x72, 3),
                intArrayOf(0x74, 0x78, 3), intArrayOf(0x90, 0xaf, 2), intArrayOf(0xd0, 0xe2, 2),
                intArrayOf(0xfa, 0xfb, 4), intArrayOf(0xfc, 0xfd, 3), intArrayOf(0xfe, 0xff, 2),
            )
            for (range in ranges) {
                for (opcode in range[0]..range[1]) width[opcode] = range[2]
            }
        }

        @Throws(IOException::class)
        private fun unpack(channel: FileChannel, data: Long, packedSize: Long, out: File) {
            val folder = out.parentFile
            if (folder != null && !folder.isDirectory && !folder.mkdirs()) throw IOException("no scratch folder")
            val inflater = Inflater(true)
            val input = ByteArray(1 shl 16)
            val output = ByteArray(1 shl 18)
            try {
                FileOutputStream(out).use { stream ->
                    var position = data
                    var left = packedSize
                    while (!inflater.finished()) {
                        if (inflater.needsInput()) {
                            if (left <= 0) throw IOException("truncated dex entry")
                            val chunk = ByteBuffer.wrap(input, 0, minOf(input.size.toLong(), left).toInt())
                            val read = channel.read(chunk, position)
                            if (read <= 0) throw IOException("truncated dex entry")
                            position += read
                            left -= read
                            inflater.setInput(input, 0, read)
                        }
                        val produced = inflater.inflate(output)
                        if (produced > 0) stream.write(output, 0, produced)
                        else if (inflater.needsDictionary()) throw IOException("bad dex entry")
                    }
                }
            } catch (broken: DataFormatException) {
                out.delete()
                throw IOException(broken)
            } finally {
                inflater.end()
            }
        }

        @Throws(IOException::class)
        private fun map(file: File): ByteBuffer {
            RandomAccessFile(file, "r").use { input ->
                input.channel.use { channel ->
                    val mapped = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size())
                    mapped.order(ByteOrder.LITTLE_ENDIAN)
                    return mapped
                }
            }
        }

        private fun findString(dex: ByteBuffer, literal: String): Int {
            val count = dex.getInt(0x38)
            val ids = dex.getInt(0x3C)
            var low = 0
            var high = count - 1
            while (low <= high) {
                val middle = (low + high) ushr 1
                val compare = compare(dex, dex.getInt(ids + middle * 4), literal)
                if (compare == 0) return middle
                if (compare < 0) low = middle + 1 else high = middle - 1
            }
            return -1
        }

        private fun compare(dex: ByteBuffer, offset: Int, value: String): Int {
            var position = offset
            while ((dex.get(position++).toInt() and 0x80) != 0) { /* skip uleb128 length */ }
            var index = 0
            while (true) {
                val a = dex.get(position).toInt() and 0xff
                if (a == 0) return if (index == value.length) 0 else -1
                val decoded: Char
                if (a < 0x80) {
                    decoded = a.toChar()
                    position++
                } else if ((a and 0xe0) == 0xc0) {
                    decoded = (((a and 0x1f) shl 6) or (dex.get(position + 1).toInt() and 0x3f)).toChar()
                    position += 2
                } else {
                    decoded = (
                        ((a and 0x0f) shl 12) or
                            ((dex.get(position + 1).toInt() and 0x3f) shl 6) or
                            (dex.get(position + 2).toInt() and 0x3f)
                        ).toChar()
                    position += 3
                }
                if (index == value.length) return 1
                val expected = value[index++]
                if (decoded != expected) return if (decoded < expected) -1 else 1
            }
        }

        private fun string(dex: ByteBuffer, index: Int): String {
            var position = dex.getInt(dex.getInt(0x3C) + index * 4)
            while ((dex.get(position++).toInt() and 0x80) != 0) { /* skip uleb128 length */ }
            val builder = StringBuilder()
            while (true) {
                val a = dex.get(position).toInt() and 0xff
                if (a == 0) return builder.toString()
                if (a < 0x80) {
                    builder.append(a.toChar())
                    position++
                } else if ((a and 0xe0) == 0xc0) {
                    builder.append((((a and 0x1f) shl 6) or (dex.get(position + 1).toInt() and 0x3f)).toChar())
                    position += 2
                } else {
                    builder.append(
                        (
                            ((a and 0x0f) shl 12) or
                                ((dex.get(position + 1).toInt() and 0x3f) shl 6) or
                                (dex.get(position + 2).toInt() and 0x3f)
                            ).toChar(),
                    )
                    position += 3
                }
            }
        }

        private fun typeName(dex: ByteBuffer, typeIndex: Int): String {
            val descriptor = string(dex, dex.getInt(dex.getInt(0x44) + typeIndex * 4))
            return descriptor.substring(1, descriptor.length - 1).replace('/', '.')
        }

        private fun scanCode(
            dex: ByteBuffer,
            matcher: (unit: Int, position: Int, opcode: Int, start: Int) -> Boolean,
            hits: MutableList<Hit>,
        ) {
            val methodIds = dex.getInt(0x5C)
            forEachMethod(dex, -1) { definition, methodIndex, code ->
                if (!walk(dex, code, matcher)) return@forEachMethod
                val nameIndex = dex.getInt(methodIds + methodIndex * 8 + 4)
                hits.add(Hit(typeName(dex, dex.getInt(definition)), string(dex, nameIndex)))
            }
        }

        private fun forEachMethod(
            dex: ByteBuffer,
            onlyType: Int,
            visitor: (definition: Int, methodIndex: Int, code: Int) -> Unit,
        ) {
            val classCount = dex.getInt(0x60)
            val classDefs = dex.getInt(0x64)
            val cursor = IntArray(1)
            for (c in 0 until classCount) {
                val definition = classDefs + c * 32
                if (onlyType >= 0 && dex.getInt(definition) != onlyType) continue
                val classData = dex.getInt(definition + 24)
                if (classData == 0) continue
                cursor[0] = classData
                val staticFields = uleb(dex, cursor)
                val instanceFields = uleb(dex, cursor)
                val directMethods = uleb(dex, cursor)
                val virtualMethods = uleb(dex, cursor)
                for (field in 0 until staticFields + instanceFields) {
                    uleb(dex, cursor)
                    uleb(dex, cursor)
                }
                for (group in 0 until 2) {
                    var methodIndex = 0
                    val methods = if (group == 0) directMethods else virtualMethods
                    for (method in 0 until methods) {
                        methodIndex += uleb(dex, cursor)
                        uleb(dex, cursor)
                        val code = uleb(dex, cursor)
                        if (code != 0) visitor(definition, methodIndex, code)
                    }
                }
            }
        }

        private fun walk(
            dex: ByteBuffer,
            code: Int,
            matcher: (unit: Int, position: Int, opcode: Int, start: Int) -> Boolean,
        ): Boolean {
            val units = dex.getInt(code + 12)
            val start = code + 16
            var position = 0
            while (position < units) {
                val unit = dex.getShort(start + position * 2).toInt() and 0xffff
                val opcode = unit and 0xff
                if (opcode == 0x00 && unit != 0) {
                    position += when (unit) {
                        0x0100 -> (dex.getShort(start + position * 2 + 2).toInt() and 0xffff) * 2 + 4
                        0x0200 -> (dex.getShort(start + position * 2 + 2).toInt() and 0xffff) * 4 + 2
                        0x0300 -> {
                            val width = dex.getShort(start + position * 2 + 2).toInt() and 0xffff
                            val size = dex.getInt(start + position * 2 + 4).toLong() and 0xffffffffL
                            ((size * width + 1) / 2).toInt() + 4
                        }
                        else -> 1
                    }
                    continue
                }
                if (matcher(unit, position, opcode, start)) return true
                position += WIDTH[opcode]
            }
            return false
        }

        private fun findType(dex: ByteBuffer, stringIndex: Int): Int {
            val count = dex.getInt(0x40)
            val ids = dex.getInt(0x44)
            var low = 0
            var high = count - 1
            while (low <= high) {
                val middle = (low + high) ushr 1
                val value = dex.getInt(ids + middle * 4)
                if (value == stringIndex) return middle
                if (value < stringIndex) low = middle + 1 else high = middle - 1
            }
            return -1
        }

        private fun uleb(dex: ByteBuffer, cursor: IntArray): Int {
            var result = 0
            var shift = 0
            var value: Int
            do {
                value = dex.get(cursor[0]++).toInt() and 0xff
                result = result or ((value and 0x7f) shl shift)
                shift += 7
            } while ((value and 0x80) != 0)
            return result
        }
    }
}
