package com.eigenlux.roamer.ui

import com.eigenlux.roamer.core.SettingsSearch
import com.eigenlux.roamer.feed.CommentTranslatePolicy
import java.text.Collator
import java.util.Collections
import java.util.Locale

/** Names and search text are resolved once on a worker, never when a list row is rebound. */
class LocalizedChoice(
    @JvmField val iso: String,
    @JvmField val label: String,
    english: String?,
    nativeName: String?
) {
    private val match = SettingsSearch("", iso, label, english, nativeName)

    companion object {
        @JvmStatic
        fun languages(locale: Locale): List<LocalizedChoice> {
            val result = ArrayList<LocalizedChoice>()
            val seen = HashSet<String>()
            for (code in Locale.getISOLanguages()) {
                val iso = CommentTranslatePolicy.language(code)
                if (iso.isEmpty() || !seen.add(iso)) continue
                val language = Locale(iso)
                var name = language.getDisplayLanguage(locale)
                if (name.isEmpty() || iso == name) name = language.getDisplayLanguage(Locale.ENGLISH)
                if (name.isEmpty()) name = iso
                val title = name.substring(0, 1).uppercase(locale) + name.substring(1)
                result.add(
                    LocalizedChoice(
                        iso,
                        title,
                        language.getDisplayLanguage(Locale.ENGLISH),
                        language.getDisplayLanguage(language)
                    )
                )
            }
            CommentTranslatePolicy.language("eng")
            return sorted(result, locale)
        }

        @JvmStatic
        fun sorted(result: MutableList<LocalizedChoice>, locale: Locale): List<LocalizedChoice> {
            val collator = Collator.getInstance(locale)
            result.sortWith { a, b -> collator.compare(a.label, b.label) }
            return Collections.unmodifiableList(result)
        }

        @JvmStatic
        fun selectedFirst(source: List<LocalizedChoice>, chosen: Set<String>): List<LocalizedChoice> {
            if (chosen.isEmpty()) return source
            val ordered = ArrayList<LocalizedChoice>(source.size)
            for (item in source) if (chosen.contains(item.iso)) ordered.add(item)
            for (item in source) if (!chosen.contains(item.iso)) ordered.add(item)
            return ordered
        }

        @JvmStatic
        fun filter(
            source: List<LocalizedChoice>,
            query: String,
            languages: Boolean,
            result: MutableList<LocalizedChoice>
        ) {
            val terms = SettingsSearch.terms(query)
            result.clear()
            if (terms.isEmpty()) {
                result.addAll(source)
                return
            }
            val exact = if (languages) CommentTranslatePolicy.language(query) else if (terms.size == 1) terms[0] else ""
            for (item in source) {
                if (item.iso == exact) result.add(0, item)
                else if (item.match.matches(terms)) result.add(item)
            }
        }
    }
}
