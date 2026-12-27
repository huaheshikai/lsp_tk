package com.eigenlux.roamer.privacy

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale
import java.util.regex.Pattern

/** Only evaluated after an explicit long press. Never treat a link inside another URI as a target. */
object BioLinks {
    private val WORD = Pattern.compile("[^\\s\\p{Z}<>\"«»“”]+")
    private const val LIMIT = 6

    @JvmStatic
    fun find(text: String?): List<String> {
        if (text.isNullOrEmpty() || text.length > 8192) return emptyList()
        val found = ArrayList<String>()
        val words = WORD.matcher(text)
        while (found.size < LIMIT && words.find()) {
            val word = words.group()
            if (word.length > 2048 || word.indexOf('.') < 1) continue
            var start = 0
            var end = word.length
            while (start < end && "([{‘'".indexOf(word[start]) >= 0) start++
            while (end > start && ".,;!?…。！？’'".indexOf(word[end - 1]) >= 0) end--
            if (start >= end) continue
            var i = start - 1
            while (i >= 0 && end > start) {
                val open = "([{".indexOf(word[i])
                if (open >= 0 && ")]}"[open] == word[end - 1]) end--
                i--
            }
            if (start >= end) continue
            var value = word.substring(start, end)
            if (!value.regionMatches(0, "https://", 0, 8, true) &&
                !value.regionMatches(0, "http://", 0, 7, true)
            ) {
                value = "https://$value"
            }
            if (label(value) != null && !found.contains(value)) found.add(value)
        }
        return found
    }

    @JvmStatic
    fun label(value: String?): String? {
        if (value == null || !ExternalLinks.isExternalUrl(value)) return null
        return try {
            val uri = URI(value)
            if (uri.rawUserInfo != null || uri.port == 0 || uri.rawAuthority.endsWith(":")) return null
            val host = uri.host.lowercase(Locale.ROOT)
            val dot = host.lastIndexOf('.')
            if (dot <= 0 || host.length - dot < 3 || host.length > 253) return null
            if (host[dot + 1] < 'a' || host[dot + 1] > 'z') return null
            for (c in value) {
                if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT.toInt()) return null
            }
            if (uri.port < 0) host else "$host:${uri.port}"
        } catch (_: URISyntaxException) {
            null
        }
    }
}
