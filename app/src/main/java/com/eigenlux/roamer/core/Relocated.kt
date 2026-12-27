package com.eigenlux.roamer.core

import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

/**
 * TikTok moves classes between packages when it reorganises its code, but usually keeps their
 * names. When a readable class the module relies on is not where it was, it is looked up by its
 * simple name in TikTok's own code, and the closest match by package is used. Results are kept in
 * a small file per TikTok build, so the dex scan happens once after an update.
 */
object Relocated {
    private const val NONE = "-"
    private val FOUND = ConcurrentHashMap<String, String>()
    private var finder: DexFinder? = null
    private var store: File? = null
    private var build: String? = null
    private val CODE_PATH_PATTERN = Pattern.compile("(?:zip file|dex file) \"([^\"]+)\"")

    @JvmStatic
    fun find(name: String?, loader: ClassLoader?): Class<*>? {
        if (loader == null || name == null || !(name.startsWith("com.ss.") || name.startsWith("com.bytedance."))) return null
        val moved = FOUND[name] ?: locate(name, loader)
        if (NONE == moved) return null
        return try {
            Class.forName(moved, false, loader)
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    private fun locate(name: String, loader: ClassLoader): String {
        FOUND[name]?.let { return it }
        load(loader)
        FOUND[name]?.let { return it }
        var result = NONE
        val simple = name.substring(name.lastIndexOf('.') + 1)
        // Short or generic names would match unrelated classes.
        if (simple.length >= 8) {
            result = try {
                closest(name, finder(loader).classesNamed(simple), loader)
            } catch (_: Throwable) {
                NONE
            }
        }
        FOUND[name] = result
        save()
        if (NONE != result) RuntimeLog.log("class moved: $name -> $result")
        return result
    }

    /** The candidate sharing the longest package prefix with the old name; none if that is a tie. */
    private fun closest(name: String, candidates: List<String>, loader: ClassLoader): String {
        var best = NONE
        // At least the first three package parts (com.ss.android, com.bytedance.x) must match.
        var minimum = 0
        var dots = 0
        while (minimum < name.length && dots < 3) {
            if (name[minimum] == '.') dots++
            minimum++
        }
        var bestScore = minimum - 1
        var tie = false
        for (candidate in candidates) {
            if (candidate == name) continue
            try {
                Class.forName(candidate, false, loader)
            } catch (_: Throwable) {
                continue
            }
            var score = 0
            val limit = minOf(name.length, candidate.length)
            while (score < limit && name[score] == candidate[score]) score++
            if (score > bestScore) {
                best = candidate
                bestScore = score
                tie = false
            } else if (score == bestScore) {
                tie = true
            }
        }
        return if (tie) NONE else best
    }

    private fun finder(loader: ClassLoader): DexFinder {
        finder?.let { return it }
        // Shares Discovery's scratch folder, which is emptied once startup is over.
        val scratch = store?.parentFile?.parentFile?.let { File(it, "cache/tpx_dex") }
        val created = DexFinder(ArrayList(codePaths(loader)), scratch)
        finder = created
        return created
    }

    /** The APK and dex files a class loader reads, from its public description. */
    @JvmStatic
    fun codePaths(loader: ClassLoader?): Set<String> {
        val paths = LinkedHashSet<String>()
        var current = loader
        while (current != null) {
            val matcher = CODE_PATH_PATTERN.matcher(current.toString())
            while (matcher.find()) {
                val path = matcher.group(1) ?: continue
                if (!path.contains("split_config.") && File(path).isFile) paths.add(path)
            }
            current = current.parent
        }
        return paths
    }

    /** Releases the mapped dex files once startup is over. */
    @JvmStatic
    @Synchronized
    fun release() {
        finder = null
    }

    private fun load(loader: ClassLoader) {
        if (store != null) return
        val paths = codePaths(loader)
        if (paths.isEmpty()) return
        val apk = File(paths.iterator().next())
        build = "${apk.path}:${apk.lastModified()}"
        val packageName = packageOf(apk) ?: return
        val target = File("/data/data/$packageName/files/tpx_relocated.txt")
        store = target
        try {
            if (!target.isFile) return
            val lines = Files.readAllLines(target.toPath(), StandardCharsets.UTF_8)
            if (lines.isEmpty() || build != lines[0]) return
            for (line in lines.subList(1, lines.size)) {
                val split = line.indexOf('=')
                if (split > 0) FOUND.putIfAbsent(line.substring(0, split), line.substring(split + 1))
            }
        } catch (_: Throwable) {
            // Looked up again.
        }
    }

    private fun save() {
        val target = store ?: return
        try {
            val folder = target.parentFile
            if (folder != null && !folder.isDirectory && !folder.mkdirs()) return
            val text = StringBuilder(build.orEmpty()).append('\n')
            for ((key, value) in FOUND) {
                text.append(key).append('=').append(value).append('\n')
            }
            Files.write(target.toPath(), text.toString().toByteArray(StandardCharsets.UTF_8))
        } catch (_: Throwable) {
            // Kept for this run only.
        }
    }

    /** The package name from an installed APK path (/data/app/~~x/<package>-y/base.apk). */
    private fun packageOf(apk: File): String? {
        val folder = apk.parentFile ?: return null
        val name = folder.name
        val dash = name.indexOf('-')
        return if (dash > 0) name.substring(0, dash) else null
    }
}
