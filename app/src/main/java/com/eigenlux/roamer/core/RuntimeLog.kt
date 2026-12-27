package com.eigenlux.roamer.core

import android.content.Context
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * LSPosed drops module lines after the first dozen of a process, so every line also goes to
 * TikTok's cache/patcher.log (rewritten on each launch, capped at 256 KB). The previous launch's
 * log is kept as patcher-prev.log, so a crash is still there after TikTok restarts.
 */
object RuntimeLog {
    const val FILE = "patcher.log"
    const val PREVIOUS = "patcher-prev.log"
    private const val LIMIT = 256L * 1024L
    private val EARLY = ArrayList<String>()
    private val TIME = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private var file: File? = null

    @JvmStatic
    fun log(message: String) {
        FeatureStatus.observe(message)
        Hooks.log(message)
        write(message)
    }

    /** Called once the Application context exists; lines logged before that are written first. */
    @JvmStatic
    @Synchronized
    fun attach(context: Context) {
        if (file != null) return
        try {
            val target = File(context.cacheDir, FILE)
            val previous = File(context.cacheDir, PREVIOUS)
            if (target.isFile && (!previous.exists() || previous.delete())) target.renameTo(previous)
            FileWriter(target, false).use { out ->
                for (line in EARLY) out.write(line)
            }
            file = target
        } catch (_: Throwable) {
            // No log file; LSPosed's log is still there.
        }
        EARLY.clear()
    }

    @Synchronized
    private fun write(message: String) {
        val line = "${TIME.format(Date())} $message\n"
        val target = file
        if (target == null) {
            if (EARLY.size < 200) EARLY.add(line)
            return
        }
        if (target.length() > LIMIT) return
        try {
            FileWriter(target, true).use { out -> out.write(line) }
        } catch (_: Throwable) {
            // Best effort only.
        }
    }
}
