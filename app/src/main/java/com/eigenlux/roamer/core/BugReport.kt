package com.eigenlux.roamer.core

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Process
import com.eigenlux.roamer.BuildConfig
import com.eigenlux.roamer.ablab.AbLab
import java.io.File
import java.io.FileInputStream
import java.io.FileWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TreeMap

/**
 * Everything an issue needs, as one text the user saves or copies: module and TikTok versions,
 * whether TikTok runs as 32 or 64 bit, device and memory, the switches that are on, features that
 * did not start, why TikTok closed lately, the last Java crashes and the module log of this and
 * the previous launch. No account data, texts the user typed or chat ids are included.
 */
object BugReport {
    /** Each log is cut to its newest part so the report stays a few hundred kilobytes. */
    private const val LOG_TAIL = 160 * 1024
    const val FILE = "patcher-report.txt"

    @JvmStatic
    fun build(context: Context): String {
        val out = StringBuilder(64 * 1024)
        out.append("TiktokPatchXposed bug report\n")
        out.append("Module: ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            out.append("TikTok: ").append(context.packageName).append(' ').append(info.versionName)
                .append(" (").append(code).append(")\n")
        } catch (_: Exception) {
            out.append("TikTok: ").append(context.packageName).append(" (version unknown)\n")
        }
        val app = context.applicationInfo
        out.append("Process: ").append(if (Process.is64Bit()) "64-bit" else "32-bit")
            .append(", libraries ").append(app.nativeLibraryDir).append('\n')
        out.append("Device ABIs: ").append(Build.SUPPORTED_ABIS.contentToString()).append('\n')
        out.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append("), ")
            .append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        out.append("Framework: ").append(Hooks.backendName()).append('\n')
        out.append("Startup mode: ").append(if (SafeMode.active()) "recovery" else "normal").append('\n')
        out.append("Restart pending: ").append(Prefs.restartPending()).append('\n')
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val runtime = Runtime.getRuntime()
        out.append("Memory: heap ").append(runtime.maxMemory() shr 20).append(" MB max, ")
            .append((runtime.totalMemory() - runtime.freeMemory()) shr 20).append(" MB used")
        if (manager != null) {
            out.append(", class ").append(manager.memoryClass).append('/').append(manager.largeMemoryClass)
                .append(" MB, low RAM ").append(manager.isLowRamDevice)
        }
        out.append('\n')

        out.append("\n--- Switches on\n")
        val on = StringBuilder()
        for ((key, value) in TreeMap(Prefs.switches())) {
            if (value) on.append(if (on.isEmpty()) "" else ", ").append(key)
        }
        out.append(if (on.isEmpty()) "(none)" else on).append('\n')
        out.append("region=").append(Prefs.region().ifEmpty { "off" })
            .append(", feed region=").append(Prefs.feedRegion().ifEmpty { "same" }).append('\n')

        if (Prefs.on(Prefs.AB_LAB) || AbLab.overrideCount() > 0) {
            out.append("\n--- Custom A/B flags\n").append(AbLab.reportText()).append('\n')
        }

        out.append("\n--- Features with problems\n")
        var problems = 0
        for (feature in FeatureStatus.features()) {
            val problem = FeatureStatus.problem(feature) ?: continue
            out.append(feature).append(": ").append(problem).append('\n')
            problems++
        }
        if (problems == 0) out.append("(none)\n")

        exits(out, manager)
        val cache = context.cacheDir
        section(out, "Java crashes (native crashes and freezes are in \"Why TikTok closed\")", File(cache, CrashLog.FILE))
        section(out, "Module log, this launch", File(cache, RuntimeLog.FILE))
        section(out, "Module log, previous launch", File(cache, RuntimeLog.PREVIOUS))
        val text = out.toString()
        // Also kept in TikTok's cache, for anyone who can read it there (root).
        try {
            FileWriter(File(cache, FILE), false).use { it.write(text) }
        } catch (_: Exception) {
            // The saved or copied report is what matters.
        }
        return text
    }

    private fun exits(out: StringBuilder, manager: ActivityManager?) {
        out.append("\n--- Why TikTok closed (Android)\n")
        if (Build.VERSION.SDK_INT < 30 || manager == null) {
            out.append("(needs Android 11)\n")
            return
        }
        try {
            val exits = manager.getHistoricalProcessExitReasons(null, 0, 8)
            if (exits.isEmpty()) out.append("(nothing recorded)\n")
            val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)
            var traces = 0
            for (exit in exits) {
                out.append(time.format(Date(exit.timestamp))).append(' ')
                    .append(reason(exit.reason)).append(", status ").append(exit.status)
                    .append(", ").append(exit.processName)
                if (exit.description != null) out.append(": ").append(exit.description)
                out.append('\n')
                val r = exit.reason
                if (traces < 2 && (r == ApplicationExitInfo.REASON_CRASH_NATIVE || r == ApplicationExitInfo.REASON_ANR)) {
                    val trace = trace(exit, r == ApplicationExitInfo.REASON_ANR, manager.isLowRamDevice)
                    if (trace != null) {
                        out.append(trace).append('\n')
                        traces++
                    }
                }
            }
        } catch (error: Throwable) {
            out.append("(unavailable: ").append(error.javaClass.simpleName).append(")\n")
        }
    }

    private fun reason(reason: Int): String = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> "Java crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "freeze (ANR)"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "startup failed"
        ApplicationExitInfo.REASON_EXIT_SELF -> "exited itself"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user"
        ApplicationExitInfo.REASON_USER_STOPPED -> "force stopped"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "too much battery or CPU"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "a needed app closed"
        ApplicationExitInfo.REASON_OTHER -> "closed by the system"
        ApplicationExitInfo.REASON_FREEZER -> "frozen in background"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "an app it uses was updated"
        else -> "reason $reason"
    }

    private fun trace(exit: ApplicationExitInfo, anr: Boolean, lowRam: Boolean): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        return try {
            exit.traceInputStream?.use { ExitTrace.read(it, anr, lowRam) }
        } catch (error: Throwable) {
            "(trace unreadable: ${error.javaClass.simpleName})"
        }
    }

    private fun section(out: StringBuilder, title: String, file: File) {
        out.append("\n--- ").append(title).append('\n')
        val text = tail(file)
        out.append(if (text.isNullOrEmpty()) "(empty)\n" else text)
        if (text != null && !text.endsWith("\n")) out.append('\n')
    }

    private fun tail(file: File): String? {
        if (!file.isFile) return null
        return try {
            FileInputStream(file).use { input ->
                val skip = maxOf(0L, file.length() - LOG_TAIL)
                if (skip > 0) input.skip(skip)
                val data = ByteArray(minOf(LOG_TAIL.toLong(), file.length()).toInt())
                var read = 0
                while (read < data.size) {
                    val n = input.read(data, read, data.size - read)
                    if (n <= 0) break
                    read += n
                }
                val text = String(data, 0, read, StandardCharsets.UTF_8)
                if (skip > 0) "(older lines cut)\n" + text.substring(maxOf(0, text.indexOf('\n') + 1)) else text
            }
        } catch (error: Exception) {
            "(could not read: ${error.javaClass.simpleName})"
        }
    }
}
