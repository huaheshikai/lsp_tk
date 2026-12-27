package com.eigenlux.roamer.ablab

import java.util.Collections
import java.util.Locale
import java.util.SortedMap
import java.util.TreeSet

/** A snapshot for one query. Reading, sorting and searching the catalogue never needs a View. */
class AbFlagSearch @JvmOverloads constructor(
    catalogue: Map<String, String>,
    observed: Map<String, String>,
    module: Map<String, String>,
    overrides: Map<String, String>,
    locale: Locale?,
    filter: Int,
    query: String,
    inValues: Boolean,
    pins: Set<String> = Collections.emptySet(),
    limit: Int = CAP
) {
    class Hit(
        @JvmField val key: String,
        @JvmField val description: String,
        @JvmField val kind: Char,
        @JvmField val original: String?,
        @JvmField val read: String?,
        @JvmField val module: String?,
        @JvmField val custom: String?
    )

    @JvmField val hits = ArrayList<Hit>()
    private val labelQuery: String
    private val words: Array<String>?
    private val limit: Int = maxOf(CAP, limit)
    private val generated: AbLabCatalog.TitleQuery?
    @JvmField val total: Int
    @JvmField val seen: Int
    @JvmField val changed: Int
    @JvmField var capped = false

    init {
        // The large, immutable registry is already sorted. Only count extra keys for the summary.
        val extra = ArrayList<String>()
        for (key in observed.keys) if (!catalogue.containsKey(key)) extra.add(key)
        for (key in module.keys) if (!catalogue.containsKey(key) && !observed.containsKey(key)) extra.add(key)
        for (key in overrides.keys) {
            if (!catalogue.containsKey(key) && !observed.containsKey(key) && !module.containsKey(key)) extra.add(key)
        }
        total = catalogue.size + extra.size
        seen = observed.size
        changed = overrides.size
        val literal = query.trim()
        val q = literal.lowercase(Locale.ROOT)
        // Only human-facing speed labels use ×. Keep raw key and value comparisons literal.
        labelQuery = q.replace("2×", "2x").replace("3×", "3x").replace('ё', 'е')
        words = if (labelQuery.indexOf(' ') < 0) null else labelQuery.split(Regex("\\s+")).toTypedArray()
        // A query in Featured also searches the rest of the catalogue.
        val selected = if (filter == 0 && q.isNotEmpty()) 1 else filter
        generated = if (q.isEmpty()) null else AbLabCatalog.TitleQuery(q, locale)
        val keys: Collection<String> = when {
            selected == 0 -> LinkedHashSet<String>(pins).apply { addAll(AbLabCatalog.featured().keys) }
            selected == 2 || selected == 3 || selected == 4 -> TreeSet(
                (if (selected == 2) overrides else if (selected == 3) module else observed).keys
            )
            extra.isEmpty() && catalogue is SortedMap<*, *> && (catalogue as SortedMap<*, *>).comparator() == null ->
                catalogue.keys
            else -> ArrayList<String>(total).apply {
                addAll(catalogue.keys)
                addAll(extra)
                sort()
            }
        }
        // Keep exact, case-sensitive matches ahead of substrings even beyond the first page.
        if (q.isNotEmpty()) {
            if (keys.contains(literal)) {
                add(literal, catalogue[literal], observed[literal], module[literal], overrides[literal], locale, selected, q, inValues)
            }
            for (key in keys) {
                if (Thread.currentThread().isInterrupted || capped) break
                if (key != literal && key.equals(literal, ignoreCase = true)) {
                    add(key, catalogue[key], observed[key], module[key], overrides[key], locale, selected, q, inValues)
                }
            }
        }
        if (!Thread.currentThread().isInterrupted && !capped) {
            for (key in keys) {
                if (Thread.currentThread().isInterrupted || capped) break
                if (q.isNotEmpty() && key.equals(literal, ignoreCase = true)) continue
                add(key, catalogue[key], observed[key], module[key], overrides[key], locale, selected, q, inValues)
            }
        }
    }

    private fun matchesTitle(key: String, description: String, q: String): Boolean {
        var title = description.lowercase(Locale.ROOT)
        if (!AbLabCatalog.isFeatured(key)) return title.contains(q)
        title = title.replace('ё', 'е')
        val shortTitle = AbLabCatalog.shortLabel(key, description).lowercase(Locale.ROOT).replace('ё', 'е')
        if (title.contains(labelQuery) || shortTitle.contains(labelQuery)) return true
        val terms = words ?: return false
        return terms.all { title.contains(it) || shortTitle.contains(it) }
    }

    private fun add(
        key: String,
        original: String?,
        read: String?,
        module: String?,
        custom: String?,
        locale: Locale?,
        filter: Int,
        q: String,
        inValues: Boolean
    ) {
        // A module constant can be an integer even when the real getter is boolean.
        val active = read ?: original ?: custom ?: module ?: return
        val kind = AbLab.typeOf(active)
        if (!matches(filter, kind, custom != null, module != null, read != null)) return
        val direct = q.isEmpty() || AbLabCatalog.containsText(key, q) ||
            (inValues && (AbLabCatalog.valueContains(custom, q) || AbLabCatalog.valueContains(read, q) ||
                AbLabCatalog.valueContains(module, q) || AbLabCatalog.valueContains(original, q)))
        if (!direct && !AbLabCatalog.isFeatured(key) && generated?.possible(key) != true) return
        val description = AbLabCatalog.describe(key, locale)
        if (!direct && !matchesTitle(key, description, q)) return
        if (hits.size == limit) {
            capped = true
            return
        }
        hits.add(Hit(key, description, kind, original, read, module, custom))
    }

    companion object {
        const val CAP = 200

        private fun matches(filter: Int, kind: Char, isCustom: Boolean, isMod: Boolean, isRead: Boolean): Boolean =
            when (filter) {
                0 -> true
                2 -> isCustom
                3 -> isMod
                4 -> isRead
                5 -> kind == 'Z'
                6 -> kind == 'I' || kind == 'J' || kind == 'F' || kind == 'D'
                7 -> kind == 'S'
                8 -> kind == 'O'
                else -> true
            }
    }
}
