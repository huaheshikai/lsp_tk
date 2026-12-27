package com.eigenlux.roamer.ui

import java.util.regex.Pattern

/** Country flags as emoji, kept apart from Android classes for tests. */
object RegionFlag {
    private val APPENDED = Pattern.compile(" [\\x{1F1E6}-\\x{1F1FF}]{2}$")

    @JvmStatic
    fun valid(iso: String?): Boolean =
        iso != null && iso.length == 2 && letter(iso[0]) && letter(iso[1])

    private fun letter(ch: Char): Boolean = ch in 'A'..'Z' || ch in 'a'..'z'

    @JvmStatic
    fun of(iso: String?): String? {
        if (!valid(iso) || iso == null) return null
        val pair = CharArray(4)
        Character.toChars(0x1F1E6 + iso[0].uppercaseChar().code - 'A'.code, pair, 0)
        Character.toChars(0x1F1E6 + iso[1].uppercaseChar().code - 'A'.code, pair, 2)
        return String(pair)
    }

    @JvmStatic
    fun at(text: String): Int {
        if (text.length < 5 || text[text.length - 5] != ' ') return -1
        val matcher = APPENDED.matcher(text)
        return if (matcher.find(text.length - 5)) matcher.start() + 1 else -1
    }

    @JvmStatic
    fun without(text: String): String {
        val start = at(text)
        return if (start < 0) text else text.substring(0, start - 1)
    }
}
