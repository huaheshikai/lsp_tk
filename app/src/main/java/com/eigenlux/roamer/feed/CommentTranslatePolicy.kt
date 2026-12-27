package com.eigenlux.roamer.feed

import java.util.Collections
import java.util.Locale
import java.util.MissingResourceException
import java.util.regex.Pattern

/** Android-free language eligibility and bounded, monotonic dispatch accounting. */
object CommentTranslatePolicy {
    private val TAG = Pattern.compile("[a-z]{2,3}(-[a-z0-9]{2,8})*")
    private val SEPARATORS = Pattern.compile("[,;\\s\\p{Z}،؛，、；]+")

    @JvmStatic
    fun language(value: String?): String {
        if (value == null) return ""
        val tag = value.trim().lowercase(Locale.ROOT).replace('_', '-')
        if (tag.length < 2 || tag.length > 63) return ""
        if (tag.length != 2 && !TAG.matcher(tag).matches()) return ""
        val separator = tag.indexOf('-')
        val primary = if (separator < 0) tag else tag.substring(0, separator)
        val codes = if (primary.length == 2) Iso2.CODES else Iso3.CODES
        return codes[primary].orEmpty()
    }

    @JvmStatic
    fun exclusions(input: String?): Set<String> {
        if (input.isNullOrEmpty()) return emptySet()
        val result = LinkedHashSet<String>()
        for (token in SEPARATORS.split(input)) {
            val lang = language(token)
            if (lang.isNotEmpty()) result.add(lang)
        }
        return Collections.unmodifiableSet(result)
    }

    @JvmStatic
    fun withSelection(input: String?, code: String?, selected: Boolean): String {
        val old = input.orEmpty()
        val iso = language(code)
        if (iso.isEmpty()) return old
        val kept = StringBuilder()
        var found = false
        for (token in SEPARATORS.split(old)) {
            if (token.isEmpty()) continue
            if (iso == language(token)) {
                if (selected) return old
                found = true
                continue
            }
            if (kept.isNotEmpty()) kept.append(", ")
            kept.append(token)
        }
        if (!selected) return if (found) kept.toString() else old
        return if (kept.isEmpty()) iso else "${old.trim()}, $iso"
    }

    @JvmStatic
    fun eligible(source: String?, app: String?, excluded: Set<String>): Boolean {
        val from = language(source)
        val to = language(app)
        return from.isNotEmpty() && to.isNotEmpty() && from != to && !excluded.contains(from)
    }

    @JvmStatic
    fun canUseNativeSwitch(active: Boolean, excluded: Set<String>): Boolean = active && excluded.isEmpty()

    @JvmStatic
    fun invalidCodes(input: String?): String {
        if (input.isNullOrEmpty()) return ""
        val invalid = LinkedHashSet<String>()
        for (token in SEPARATORS.split(input)) {
            if (token.isEmpty() || language(token).isNotEmpty()) continue
            invalid.add(if (token.length <= 32) token else token.substring(0, 31) + "…")
            if (invalid.size == 4) break
        }
        return invalid.joinToString(", ")
    }

    @JvmStatic
    fun languageNames(input: String?, locale: Locale): String {
        val names = StringBuilder()
        for (code in exclusions(input)) {
            if (names.isNotEmpty()) names.append(" · ")
            names.append(Locale(code).getDisplayLanguage(locale))
        }
        return names.toString()
    }

    @JvmStatic
    fun rate(value: Int): Int = value.coerceIn(1, 5)

    @JvmStatic
    fun key(id: String?, target: String?): String {
        if (id.isNullOrBlank() || language(target).isEmpty()) return ""
        return "$id\u0000${target!!.trim().lowercase(Locale.ROOT).replace('_', '-')}"
    }

    private object Iso2 {
        val CODES: Map<String, String> = HashMap<String, String>().apply {
            for (code in Locale.getISOLanguages()) put(code, code)
            put("in", "id")
            put("id", "id")
            put("iw", "he")
            put("he", "he")
            put("ji", "yi")
            put("yi", "yi")
        }
    }

    private object Iso3 {
        val CODES: Map<String, String> = HashMap<String, String>().apply {
            for ((key) in Iso2.CODES) {
                try {
                    put(Locale(key).isO3Language, key)
                } catch (_: MissingResourceException) {
                }
            }
        }
    }

    class Gate(private val capacity: Int, private val ttlMs: Long) {
        private val attempts = LinkedHashMap<String, Long>()
        private var nextDispatch = 0L
        private var lastDispatch = -1L

        init {
            require(capacity >= 1 && ttlMs >= 1) { "Invalid gate bounds" }
        }

        @Synchronized
        fun seen(key: String, now: Long): Boolean {
            expire(now)
            return key.isEmpty() || attempts.containsKey(key) || attempts.size >= capacity
        }

        @Synchronized
        fun delay(now: Long): Long = maxOf(0L, nextDispatch - now)

        @Synchronized
        fun delay(now: Long, perSecond: Int): Long {
            val limit = if (lastDispatch < 0) {
                nextDispatch
            } else {
                maxOf(nextDispatch, lastDispatch + 1000 / rate(perSecond) + 1)
            }
            return maxOf(0L, limit - now)
        }

        @Synchronized
        fun acquire(key: String, now: Long, perSecond: Int): Boolean {
            if (seen(key, now) || delay(now, perSecond) > 0) return false
            attempts[key] = now
            lastDispatch = now
            nextDispatch = now + 1000 / rate(perSecond) + 1
            return true
        }

        @Synchronized
        fun remember(key: String, now: Long) {
            expire(now)
            if (key.isNotEmpty() && (attempts.containsKey(key) || attempts.size < capacity)) {
                attempts.remove(key)
                attempts[key] = now
            }
        }

        private fun expire(now: Long) {
            val iterator = attempts.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (now - entry.value < ttlMs) break
                iterator.remove()
            }
        }
    }
}
