package com.eigenlux.roamer.core

import android.os.Handler
import android.os.Looper
import android.os.Process
import java.io.File
import java.io.FileWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files

/**
 * When TikTok keeps closing right after it starts, the module stands back once: every launch is
 * counted until it has run for 20 seconds, and after three short launches in a row (within ten
 * minutes) the next one starts with only the settings and the bug report. TikTok then opens, so
 * the report with the recorded crash can be saved. A launch that lasts resets the count.
 */
object SafeMode {
    private const val FILE = "patcher-launches"
    private const val SHORT_LAUNCHES = 3
    private const val WINDOW_MS = 10 * 60_000L
    private const val STABLE_MS = 20_000L

    @Volatile
    private var activeFlag: Boolean = false

    @Volatile
    private var file: File? = null

    @JvmStatic
    fun active(): Boolean = activeFlag

    /** Called as TikTok's main process loads, before anything else is hooked. */
    @JvmStatic
    fun enter(packageName: String) {
        var cache = File("/data/user/${Process.myUid() / 100_000}/$packageName/cache")
        if (!cache.isDirectory) cache = File("/data/data/$packageName/cache")
        enter(File(cache, FILE), System.currentTimeMillis())
    }

    @JvmStatic
    fun recentLaunches(saved: String?, now: Long): Int {
        if (saved == null || saved.length > 64) return 0
        val parts = saved.trim().split(" ")
        if (parts.size != 2) return 0
        return try {
            val previous = parts[1].toLong()
            val count = parts[0].toInt()
            if (previous > 0 && previous <= now && now - previous < WINDOW_MS && count in 0..SHORT_LAUNCHES) {
                count
            } else {
                0
            }
        } catch (_: NumberFormatException) {
            0
        }
    }

    @JvmStatic
    fun enter(record: File, now: Long) {
        file = record
        var count = 0
        try {
            if (record.isFile && record.length() <= 64) {
                count = recentLaunches(String(Files.readAllBytes(record.toPath()), StandardCharsets.UTF_8), now)
            }
        } catch (_: Throwable) {
            // A broken file counts as no short launches.
        }
        activeFlag = count >= SHORT_LAUNCHES
        // In safe mode the count starts over, so the next launch is a normal one again.
        save(if (activeFlag) 0 else count + 1, now)
    }

    /** Called once the app has started: a launch that survives a while is not a short one. */
    @JvmStatic
    fun started() {
        Handler(Looper.getMainLooper()).postDelayed(
            Safe.run("safe mode") { save(0, System.currentTimeMillis()) },
            STABLE_MS,
        )
    }

    /** A settings restart has a known cause. It breaks a run of unexpected short exits. */
    @JvmStatic
    fun plannedRestart() {
        save(0, System.currentTimeMillis())
    }

    private fun save(count: Int, time: Long) {
        val target = file ?: return
        try {
            FileWriter(target, false).use { out -> out.write("$count $time") }
        } catch (_: Throwable) {
            // Without the file the module simply never enters safe mode.
        }
    }
}
