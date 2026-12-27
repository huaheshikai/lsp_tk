package com.eigenlux.roamer.chat

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Random
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps existing streaks alive while TikTok is in the foreground.
 */
object AutoStreakManager {
    class Partner(
        @JvmField val conversation: String,
        @JvmField val peer: String,
        @JvmField val days: Long
    )

    private val MAIN = Handler(Looper.getMainLooper())
    private val RUNNING = AtomicBoolean()
    private val CHECK = Safe.run("auto streaks") { startCheck() }
    private const val MIN_CHECK_INTERVAL_MS = 300_000L
    private val RANDOM = Random()

    @Volatile private var context: Application? = null
    @Volatile private var loader: ClassLoader? = null
    @Volatile private var foreground = false
    @Volatile private var worker: Thread? = null
    @Volatile private var api: StreakApi? = null
    @Volatile private var sender: StreakSender? = null
    @Volatile private var lastCheckElapsed = 0L
    @Volatile private var startupRetries = 0
    @Volatile private var foregroundSince = 0L
    @Volatile private var syncWaits = 0
    @Volatile private var sentCheck: StreakSentCheck? = null
    @Volatile private var sentCheckFailed = false
    private var lastEnabled = false
    private var lastTime = 0L
    private var lastExcluded = ""

    @JvmStatic
    fun install(app: Application, classLoader: ClassLoader?) {
        context = app
        loader = classLoader
        StreakApi.capture(classLoader)
        StreakSentCheck.capture(classLoader)
        lastEnabled = enabled()
        lastTime = Prefs.number(Prefs.STREAK_TIME)
        lastExcluded = Prefs.on(Prefs.STREAK_ONLY_SELECTED).toString() + Prefs.text(Prefs.STREAK_EXCLUDED)
        Prefs.listen { MAIN.post(Safe.run("auto streaks") { onSettingsChanged() }) }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var started = 0

            override fun onActivityStarted(activity: Activity) {
                if (started++ == 0) onForeground()
            }

            override fun onActivityStopped(activity: Activity) {
                if (started > 0 && --started == 0) onBackground()
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle?) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private fun enabled(): Boolean = Prefs.on(Prefs.AUTO_STREAK)

    private fun onSettingsChanged() {
        val now = enabled()
        val time = Prefs.number(Prefs.STREAK_TIME)
        val excluded = Prefs.on(Prefs.STREAK_ONLY_SELECTED).toString() + Prefs.text(Prefs.STREAK_EXCLUDED)
        val refined = time != lastTime || excluded != lastExcluded
        lastTime = time
        lastExcluded = excluded
        if (now == lastEnabled && !(now && refined)) return
        lastEnabled = now
        if (!now) stop()
        else if (foreground && !RUNNING.get()) schedule(openDelay())
    }

    private fun onForeground() {
        foreground = true
        startupRetries = 0
        syncWaits = 0
        foregroundSince = SystemClock.elapsedRealtime()
        if (enabled()) {
            val remaining = MIN_CHECK_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastCheckElapsed)
            schedule(maxOf(openDelay(), remaining))
        }
    }

    private fun openDelay(): Long = between(60_000L, 120_000L)
    private fun between(from: Long, to: Long): Long = from + (RANDOM.nextDouble() * (to - from)).toLong()

    private fun onBackground() {
        foreground = false
        stop()
    }

    private fun stop() {
        MAIN.removeCallbacks(CHECK)
        worker?.interrupt()
    }

    @Synchronized
    @Throws(Exception::class)
    private fun ensureBindings() {
        if (api == null) api = StreakApi(loader)
        if (sender == null) sender = StreakSender(context ?: throw IllegalStateException("No context"), loader)
    }

    private fun schedule(delay: Long) {
        MAIN.removeCallbacks(CHECK)
        if (enabled() && foreground) MAIN.postDelayed(CHECK, maxOf(1_000L, delay))
    }

    private fun startCheck() {
        if (!enabled() || !foreground || !RUNNING.compareAndSet(false, true)) return
        val thread = Thread({
            try {
                ensureBindings()
                val streakApi = api ?: return@Thread
                val account = streakApi.account()
                val items = streakApi.items()
                if (account == null || items == null) {
                    if (startupRetries++ < 2) schedule(60_000L)
                    return@Thread
                }
                if (!StreakSentCheck.pulledSince(foregroundSince)) {
                    if (syncWaits++ < 6) schedule(20_000L)
                    else RuntimeLog.log("streak check: messages not synced, nothing sent")
                    return@Thread
                }
                lastCheckElapsed = SystemClock.elapsedRealtime()
                scan(account, items)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: Throwable) {
                if (startupRetries++ < 2) schedule(60_000L)
                RuntimeLog.log("streak check stopped: ${error.javaClass.simpleName} ${error.message}")
            } finally {
                worker = null
                RUNNING.set(false)
            }
        }, "tiktok-streak-check").apply { isDaemon = true }
        worker = thread
        thread.start()
    }

    @Throws(Exception::class)
    private fun scan(account: String, items: List<*>) {
        val streakApi = api ?: return
        val streakSender = sender ?: return
        val app = context ?: return
        val candidates = streakApi.candidates(items, account, System.currentTimeMillis())
        var confirmed = 0
        var unresolved = 0
        var skipped = 0
        var waiting = 0
        var waitUntil = Long.MAX_VALUE
        val excluded = excluded()
        val minute = StreakTiming.minuteOfDay(Prefs.number(Prefs.STREAK_TIME))
        for (initial in candidates) {
            if (Thread.currentThread().isInterrupted || !foreground || !enabled()) break
            if (account != streakApi.account()) break
            if (excluded.contains(initial.conversation)) {
                skipped++
                continue
            }
            val whenMillis = StreakTiming.sendAt(
                System.currentTimeMillis(),
                StreakKeys.seconds(initial.end) * 1000L,
                minute,
                TimeZone.getDefault()
            )
            if (whenMillis > 0) {
                waitUntil = minOf(waitUntil, whenMillis)
                waiting++
                continue
            }
            var current: StreakApi.Candidate? = null
            val fresh = streakApi.items() ?: break
            for (candidate in streakApi.candidates(fresh, account, System.currentTimeMillis())) {
                if (initial.conversation == candidate.conversation &&
                    initial.peer == candidate.peer && initial.window() == candidate.window()
                ) {
                    current = candidate
                    break
                }
            }
            if (current == null) {
                RuntimeLog.log("streak window ${initial.window()}: renewed meanwhile")
                skipped++
                continue
            }
            val selected = current
            if (sentSince(account, selected) == StreakSentCheck.Answer.SENT) {
                RuntimeLog.log("streak window ${selected.window()}: already sent today")
                skipped++
                continue
            }
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val result = streakSender.send(account, selected, day) {
                if (!enabled() || !foreground || !selected.atRisk(System.currentTimeMillis())) return@send false
                try {
                    account == streakApi.account()
                } catch (_: ReflectiveOperationException) {
                    false
                }
            }
            RuntimeLog.log("streak window ${selected.window()}: $result")
            when (result) {
                "CONFIRMED" -> confirmed++
                "UNKNOWN", "RETRY" -> unresolved++
                else -> skipped++
            }
            if (result == "UNKNOWN") StreakNotice.failed(app)
            if (result != "PREVIOUS_ATTEMPT" && result != "CANCELLED") Thread.sleep(between(8_000L, 18_000L))
        }
        var next = Long.MAX_VALUE
        val now = System.currentTimeMillis()
        for (item in items) next = minOf(next, streakApi.nextRiskMillis(item, now))
        RuntimeLog.log(
            "streak check: records=${items.size} ${streakApi.summary(items, now)}" +
                " eligible=${candidates.size} confirmed=$confirmed unresolved=$unresolved" +
                " skipped=$skipped waiting=$waiting" +
                (if (next == Long.MAX_VALUE) "" else " nextRiskIn=${(next - now) / 60_000L}m") +
                (if (waitUntil == Long.MAX_VALUE) "" else " sendIn=${(waitUntil - now) / 60_000L}m")
        )
        var delay = Long.MAX_VALUE
        if (next != Long.MAX_VALUE) delay = maxOf(MIN_CHECK_INTERVAL_MS, next - now + between(60_000L, 600_000L))
        if (waitUntil != Long.MAX_VALUE) delay = minOf(delay, maxOf(60_000L, waitUntil - now + between(30_000L, 150_000L)))
        if (delay != Long.MAX_VALUE) schedule(delay)
    }

    @JvmStatic
    fun loader(): ClassLoader? = loader

    @JvmStatic
    fun partners(): List<Partner>? {
        return try {
            ensureBindings()
            val streakApi = api ?: return null
            val account = streakApi.account()
            val items = streakApi.items()
            if (account == null || items == null) null else streakApi.partners(items, account)
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    fun excluded(): Set<String> {
        val result = HashSet<String>()
        if (!Prefs.on(Prefs.STREAK_ONLY_SELECTED)) return result
        for (id in Prefs.text(Prefs.STREAK_EXCLUDED).split(",")) {
            val trimmed = id.trim()
            if (trimmed.isNotEmpty()) result.add(trimmed)
        }
        return result
    }

    private fun sentSince(account: String, candidate: StreakApi.Candidate): StreakSentCheck.Answer {
        if (sentCheck == null && !sentCheckFailed) {
            try {
                sentCheck = StreakSentCheck(loader)
            } catch (error: Throwable) {
                sentCheckFailed = true
                RuntimeLog.log("streak sent check unavailable: ${error.javaClass.simpleName} ${error.message}")
            }
        }
        return sentCheck?.check(account, candidate.conversation, candidate.before) ?: StreakSentCheck.Answer.UNKNOWN
    }
}
