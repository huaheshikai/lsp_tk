package com.eigenlux.roamer.feed

import com.golda.patchertiktok.RegionFlag
import java.util.Locale

/**
 * The user's own feed filter: words or #hashtags, @authors, minimum likes and views, countries.
 * Pure logic, so the matching can be tested without TikTok.
 */
class FilterRules private constructor(
    words: Set<String>,
    private val authors: Set<String>,
    @JvmField val minLikes: Long,
    @JvmField val minViews: Long,
    private val countries: Set<String>,
) {
    private val words: Array<String> = words.toTypedArray()
    private val exactTags: Set<String>

    init {
        val tags = HashSet<String>()
        for (word in this.words) {
            if (word.startsWith("#")) tags.add(word.substring(1))
        }
        exactTags = if (tags.isEmpty()) emptySet() else tags
    }

    fun isEmpty(): Boolean =
        words.isEmpty() && authors.isEmpty() && minLikes == 0L && minViews == 0L && countries.isEmpty()

    fun hasCountries(): Boolean = countries.isNotEmpty()

    fun hasAuthors(): Boolean = authors.isNotEmpty()

    fun hasWords(): Boolean = words.isNotEmpty()

    fun hidesLikes(value: Long): Boolean = value >= 0 && value < minLikes

    fun hidesViews(value: Long): Boolean = value >= 0 && value < minViews

    fun hidesAuthor(value: String?): Boolean = hasAuthors() && authors.contains(normalize(value))

    fun hidesCountry(region: String?): Boolean =
        countries.isNotEmpty() && region != null && countries.contains(region.trim().lowercase(Locale.ROOT))

    fun hides(
        description: String?,
        hashtags: List<String>?,
        username: String?,
        nickname: String?,
        likes: Long,
        views: Long,
    ): Boolean {
        if (hidesLikes(likes) || hidesViews(views) || hidesAuthor(username) || hidesAuthor(nickname)) return true
        if (!hasWords()) return false
        if (hidesDescription(description)) return true
        if (hashtags != null) {
            for (tag in hashtags) if (hidesHashtag(tag)) return true
        }
        return false
    }

    fun hidesDescription(description: String?): Boolean {
        val text = normalize(description)
        for (word in words) {
            if (if (word.startsWith("#")) containsWord(text, word) else text.contains(word)) return true
        }
        return false
    }

    fun hidesHashtag(value: String?): Boolean {
        val tag = stripPrefix(normalize(value), '#')
        if (tag.isEmpty()) return false
        if (exactTags.contains(tag)) return true
        for (word in words) {
            if (!word.startsWith("#") && tag.contains(word)) return true
        }
        return false
    }

    companion object {
        @JvmField
        val NONE = FilterRules(emptySet(), emptySet(), 0, 0, emptySet())

        @JvmStatic
        fun parse(words: String?, authors: String?, minLikes: Long, minViews: Long): FilterRules =
            parse(words, authors, minLikes, minViews, null)

        @JvmStatic
        fun parse(
            words: String?,
            authors: String?,
            minLikes: Long,
            minViews: Long,
            countries: String?,
        ): FilterRules {
            val codes = countryCodes(countries)
            val terms = split(words, false)
            val names = split(authors, true)
            if (terms.isEmpty() && names.isEmpty() && codes.isEmpty() && minLikes <= 0 && minViews <= 0) return NONE
            return FilterRules(terms, names, maxOf(0L, minLikes), maxOf(0L, minViews), codes)
        }

        @JvmStatic
        fun countryCodes(countries: String?): Set<String> {
            val codes = HashSet(split(countries, false))
            if (codes.isNotEmpty()) codes.removeIf { !RegionFlag.valid(it) }
            return codes
        }

        private fun containsWord(text: String, hashtag: String): Boolean {
            var from = 0
            while (true) {
                val at = text.indexOf(hashtag, from)
                if (at < 0) return false
                val end = at + hashtag.length
                if (end == text.length || (!text[end].isLetterOrDigit() && text[end] != '_')) return true
                from = at + 1
            }
        }

        private fun split(value: String?, author: Boolean): Set<String> {
            if (value.isNullOrBlank()) return emptySet()
            val entries = LinkedHashSet<String>()
            for (part in value.split(Regex("[,،，、\\r\\n\\u2028\\u2029]+"))) {
                var entry = normalize(part)
                if (author) entry = stripPrefix(entry, '@')
                if (entry.isNotEmpty() && entry != "#") entries.add(entry)
            }
            return entries
        }

        private fun stripPrefix(value: String, prefix: Char): String =
            if (value.isNotEmpty() && value[0] == prefix) value.substring(1) else value

        private fun normalize(value: String?): String = value?.trim()?.lowercase(Locale.ROOT).orEmpty()
    }
}
