package com.eigenlux.roamer.core

import android.content.Context
import com.eigenlux.roamer.BuildConfig
import java.io.File
import java.io.FileWriter
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps TikTok's Java crashes for the bug report: every uncaught exception passes through
 * Thread.dispatchUncaughtException before any handler (TikTok installs its own), so the stack is
 * written to cache/patcher-crash.log there and the crash then goes on as usual.
 */
object CrashLog {
    const val FILE = "patcher-crash.log"
    private const val LIMIT = 128L * 1024L

    @Volatile
    private var file: File? = null

    @JvmStatic
    fun install(context: Context) {
        file = File(context.cacheDir, FILE)
        Hooks.findAndHook(
            Thread::class.java,
            "dispatchUncaughtException",
            Throwable::class.java,
            object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    write(call.thisObject as? Thread, call.args[0] as? Throwable)
                }
            },
        )
    }

    @Synchronized
    private fun write(thread: Thread?, error: Throwable?) {
        val target = file ?: return
        if (error == null) return
        val stack = StringWriter()
        error.printStackTrace(PrintWriter(stack))
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        // A crash loop keeps only the newest crashes.
        val append = target.length() < LIMIT
        try {
            FileWriter(target, append).use { out ->
                out.write("=== $time · thread ${thread?.name} · module ${BuildConfig.VERSION_NAME}\n")
                out.write(stack.toString())
                out.write("\n")
            }
        } catch (_: Throwable) {
            // Nothing more can be done while crashing.
        }
    }
}
