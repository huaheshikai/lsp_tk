package com.eigenlux.roamer.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.BuildConfig
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.function.Supplier
import java.util.regex.Pattern

/**
 * Checks GitHub for a newer release of Roamer. Runs automatically at most once per day
 * when the user enables it (off by default), or on demand from Settings -> More.
 */
object UpdateCheck {
    const val API_URL = "https://api.github.com/repos/huaheshikai/lsp_tk/releases/latest"
    const val RELEASES_URL = "https://github.com/huaheshikai/lsp_tk/releases/latest"
    private const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val TIMEOUT_MS = 8_000
    private const val MAX_BYTES = 256 * 1024
    private val CHECKS = Checks()
    private const val TAG_URL = "https://github.com/huaheshikai/lsp_tk/releases/tag/"
    private val TAG = Pattern.compile("(?:(\\d+)-)?[vV]?(\\d+(?:\\.\\d+){1,3})")
    private val VERSION = Pattern.compile(
        "[vV]?(\\d+(?:\\.\\d+){0,3})(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z.-]+)?",
    )

    class Result(
        @JvmField val newer: Boolean,
        @JvmField val versionCode: Int,
        @JvmField val versionName: String,
        @JvmField val url: String,
    )

    fun interface Callback {
        /** Called on the main thread when a manual check completes; [result] is null on network error. */
        fun onDone(result: Result?)
    }

    /** Automatic and manual callers can share a request, including its failure. */
    class Checks {
        private var running: CompletableFuture<Result?>? = null

        @Synchronized
        fun start(executor: Executor, work: Supplier<Result?>): CompletableFuture<Result?> {
            val current = running
            if (current == null || current.isDone) {
                running = CompletableFuture.supplyAsync(work, executor)
            }
            return running!!
        }
    }

    @JvmStatic
    fun due(last: Long, now: Long): Boolean = last <= 0 || last > now || now - last >= CHECK_INTERVAL_MS

    @JvmStatic
    fun maybeCheck(context: Context?) {
        if (Prefs.on(Prefs.UPDATE_CHECK) && due(Prefs.number(Prefs.UPDATE_LAST_CHECK), System.currentTimeMillis())) {
            checkAsync(null)
        }
    }

    @JvmStatic
    fun checkAsync(callback: Callback?) {
        val request = try {
            CHECKS.start(
                Executor { task ->
                    val worker = Thread(task, "tpx-update")
                    worker.isDaemon = true
                    worker.start()
                },
                Supplier {
                    val body = fetch(API_URL)
                    val result = parseRelease(body, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)
                    Prefs.cacheUpdate(System.currentTimeMillis(), result)
                    result
                },
            )
        } catch (error: RuntimeException) {
            Safe.log("update worker", error)
            deliver(callback, null)
            return
        }
        request.whenComplete { result, error ->
            if (error != null) Safe.log("update check", error)
            deliver(callback, result)
        }
    }

    private fun deliver(callback: Callback?, result: Result?) {
        if (callback == null) return
        Handler(Looper.getMainLooper()).post(Safe.run("update check ui") { callback.onDone(result) })
    }

    @JvmStatic
    fun availableVersion(): String {
        val latest = Prefs.text(Prefs.UPDATE_AVAILABLE).trim()
        if (latest.isEmpty() || latest.length > 96 || !VERSION.matcher(latest).matches()) return ""
        val code = Prefs.number(Prefs.UPDATE_CODE)
        return if (newer(code, latest, BuildConfig.VERSION_CODE, BuildConfig.VERSION_NAME)) latest else ""
    }

    @JvmStatic
    fun availableUrl(): String {
        val url = Prefs.text(Prefs.UPDATE_URL).trim()
        return if (url.length <= TAG_URL.length + 96 && url.startsWith(TAG_URL) &&
            TAG.matcher(url.substring(TAG_URL.length)).matches()
        ) {
            url
        } else {
            RELEASES_URL
        }
    }

    private fun newer(code: Long, name: String, currentCode: Int, currentName: String): Boolean =
        if (code > 0) code > currentCode else compareSemver(name, currentName) > 0

    /** Only a stable, top-level GitHub release tag identifies the download page for this project. */
    @JvmStatic
    fun parseRelease(json: String?, currentCode: Int, currentName: String): Result? {
        if (json.isNullOrEmpty() || json.length > MAX_BYTES) return null
        return try {
            val release = JSONObject(json)
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
            val tag = release.optString("tag_name", "").trim()
            if (tag.length > 96) return null
            val parts = TAG.matcher(tag)
            if (!parts.matches()) return null
            val code = parts.group(1)?.toInt() ?: 0
            val name = parts.group(2) ?: return null
            Result(newer(code.toLong(), name, currentCode, currentName), code, name, TAG_URL + tag)
        } catch (_: JSONException) {
            null
        } catch (_: NumberFormatException) {
            null
        }
    }

    /** Numeric components are compared as digit strings so even a malformed long tag cannot overflow. */
    @JvmStatic
    fun compareSemver(a: String?, b: String?): Int {
        val left = VERSION.matcher(a.orEmpty())
        val right = VERSION.matcher(b.orEmpty())
        val valid = left.matches()
        val otherValid = right.matches()
        if (!valid || !otherValid) return valid.compareTo(otherValid)
        var x = left.group(1).orEmpty().split(".")
        var y = right.group(1).orEmpty().split(".")
        for (i in 0 until maxOf(x.size, y.size)) {
            val diff = compareDigits(if (i < x.size) x[i] else "0", if (i < y.size) y[i] else "0")
            if (diff != 0) return diff
        }
        val pre = left.group(2)
        val other = right.group(2)
        if (pre == null || other == null) return (pre == null).compareTo(other == null)
        x = pre.split(".")
        y = other.split(".")
        for (i in 0 until minOf(x.size, y.size)) {
            val numeric = digits(x[i])
            val otherNumeric = digits(y[i])
            if (numeric != otherNumeric) return if (numeric) -1 else 1
            val diff = if (numeric) compareDigits(x[i], y[i]) else x[i].compareTo(y[i])
            if (diff != 0) return diff
        }
        return x.size.compareTo(y.size)
    }

    private fun digits(value: String): Boolean = value.all { it.isDigit() }

    private fun compareDigits(left: String, right: String): Int {
        var a = 0
        var b = 0
        while (a < left.length - 1 && left[a] == '0') a++
        while (b < right.length - 1 && right[b] == '0') b++
        val length = (left.length - a).compareTo(right.length - b)
        return if (length != 0) length else left.substring(a).compareTo(right.substring(b))
    }

    private fun fetch(url: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "RoamerTikTok/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode != 200) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    if (out.size() > MAX_BYTES) return null
                }
                String(out.toByteArray(), StandardCharsets.UTF_8)
            }
        } catch (error: Throwable) {
            RuntimeLog.log("update check failed: ${error.javaClass.simpleName}")
            null
        } finally {
            conn?.disconnect()
        }
    }
}
