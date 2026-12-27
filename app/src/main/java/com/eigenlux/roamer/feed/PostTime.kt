package com.eigenlux.roamer.feed

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.function.BiFunction

/** One instance per formatting thread, with four patterns for seconds and earlier years. */
class PostTime {
    private val formats = arrayOfNulls<SimpleDateFormat>(4)
    private val value = Date()
    private var calendar: Calendar? = null
    private var locale: Locale? = null
    private var zone: TimeZone? = null

    fun format(
        millis: Long,
        now: Long,
        language: Locale,
        currentZone: TimeZone,
        seconds: Boolean,
        pattern: BiFunction<Locale, String, String>,
    ): String {
        if (language != locale || currentZone != zone) {
            locale = language
            zone = currentZone
            calendar = Calendar.getInstance(currentZone, language)
            formats.fill(null)
        }
        val cal = calendar!!
        cal.timeInMillis = now
        val year = cal.get(Calendar.YEAR)
        cal.timeInMillis = millis
        val thisYear = cal.get(Calendar.YEAR) == year
        val slot = (if (thisYear) 0 else 1) + (if (seconds) 2 else 0)
        var format = formats[slot]
        if (format == null) {
            val skeleton = (if (thisYear) "dMMM" else "dMMMy") + (if (seconds) "jms" else "jm")
            try {
                val resolved = pattern.apply(language, skeleton)
                if (!resolved.isNullOrBlank() && resolved != skeleton) {
                    format = SimpleDateFormat(resolved, language)
                }
            } catch (_: IllegalArgumentException) {
            }
            if (format == null) {
                val day = if (thisYear) "d MMM" else "d MMM yyyy"
                format = SimpleDateFormat(day + (if (seconds) ", HH:mm:ss" else ", HH:mm"), language)
            }
            format.timeZone = currentZone
            formats[slot] = format
        }
        value.time = millis
        return format.format(value)
    }
}
