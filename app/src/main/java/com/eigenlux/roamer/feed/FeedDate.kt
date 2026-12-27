package com.eigenlux.roamer.feed

import com.golda.patchertiktok.RegionFlag

/** The date and the view counter occupy the same slot on TikTok 48. */
object FeedDate {
    private const val EARLIEST = 1_400_000_000_000L
    private const val DAY = 86_400_000L

    @JvmStatic
    fun millis(value: Any?, now: Long): Long {
        if (value !is Long) return 0
        var time = value
        if (time < EARLIEST / 1000L) return 0
        if (time < EARLIEST) time *= 1000L
        return if (time in EARLIEST until (now + DAY)) time else 0
    }

    @JvmStatic
    fun hasContent(text: CharSequence?): Boolean {
        if (text == null) return false
        var i = skipSpace(text, 0)
        if (i == text.length) return false
        if (text[i] == '·' || text[i] == '•') i = skipSpace(text, i + 1)
        return i < text.length
    }

    @JvmStatic
    fun prefix(text: String?): String? {
        if (text == null) return null
        val i = skipSpace(text, 0)
        if (i == text.length || (text[i] != '·' && text[i] != '•')) return null
        val end = skipSpace(text, i + 1)
        return if (end < text.length) text.substring(0, end) else null
    }

    @JvmStatic
    fun label(original: String, exact: String?, flag: String?): String {
        val prefix = prefix(original) ?: return original
        val date = if (exact == null) RegionFlag.without(original) else prefix + exact
        return if (flag == null) date else "$date $flag"
    }

    private fun skipSpace(s: CharSequence, start: Int): Int {
        var i = start
        while (i < s.length) {
            val ch = s[i]
            if (!ch.isWhitespace() && !Character.isSpaceChar(ch) &&
                ch != '\u200e' && ch != '\u200f' && ch != '\u061c'
            ) {
                break
            }
            i++
        }
        return i
    }

    class Bind(
        @JvmField val parent: Bind?,
        private val post: Any?,
    ) {
        private var dateBranch = false

        fun scheduled(item: Any?, result: Any?) {
            if (post != null && item === post) dateBranch = result == false
        }

        fun datedPost(): Any? = if (dateBranch) post else null
    }
}
