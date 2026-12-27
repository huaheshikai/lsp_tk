package com.eigenlux.roamer.chat

import java.util.Calendar
import java.util.TimeZone

/** When a streak that is fading gets its message, for the "send at" setting. */
object StreakTiming {
    /** A streak that would burn out before the chosen time still gets its message this long before the end. */
    const val SAFETY_MS = 60 * 60_000L

    /** [com.eigenlux.roamer.core.Prefs.STREAK_TIME] value: 0 means "as soon as it starts fading", else 1 + minute of the day. */
    @JvmStatic
    fun minuteOfDay(stored: Long): Int =
        if (stored <= 0 || stored > 24 * 60) -1 else stored.toInt() - 1

    /**
     * 0 to send now; otherwise the moment to send. Without a chosen time it is always now. With one,
     * a fading streak waits for today's chosen time, unless its end comes first.
     */
    @JvmStatic
    fun sendAt(now: Long, endMillis: Long, minuteOfDay: Int, zone: TimeZone): Long {
        if (minuteOfDay < 0) return 0
        val calendar = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
            set(Calendar.MINUTE, minuteOfDay % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val target = calendar.timeInMillis
        if (now >= target) return 0
        val latest = endMillis - SAFETY_MS
        if (latest <= now) return 0
        return minOf(target, latest)
    }
}
