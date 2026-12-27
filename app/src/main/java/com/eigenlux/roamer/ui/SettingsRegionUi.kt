package com.eigenlux.roamer.ui

import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckedTextView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Regions
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.FeedLanguages
import com.eigenlux.roamer.feed.CommentTranslatePolicy
import com.eigenlux.roamer.feed.FilterRules
import java.util.ArrayList
import java.util.Collections
import java.util.LinkedHashSet
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.function.Consumer

internal fun ModSettingsActivity.buildRegion(page: SettingsPage, card: LinearLayout) {
    val regionValue = navigation(card, S.REGION, null) { push(regionPage(), true) }
    val languageRow = toggle(card, S.REGION_LANGUAGE, S.REGION_LANGUAGE_DESC, Prefs.REGION_LANGUAGE)
    val ownRow = toggle(card, S.FEED_REGION_OWN, S.FEED_REGION_OWN_DESC, Prefs.FEED_REGION_OWN)
    val feedValue = navigation(card, S.FEED_REGION, null) {
        push(regionPage(S.FEED_REGION, Prefs.text(Prefs.FEED_REGION), false, Consumer { iso ->
            Prefs.setText(Prefs.FEED_REGION, iso)
        }), true)
    }
    val feedRow = feedValue.parent as View
    page.footer(I18n.get(S.REGION_DESC))
    val sync = Runnable {
        updateCountry(regionValue, Prefs.region(), S.OFF)
        val spoofing = Prefs.region().isNotEmpty()
        languageRow.visibility = if (spoofing) View.VISIBLE else View.GONE
        ownRow.visibility = if (spoofing) View.VISIBLE else View.GONE
        feedRow.visibility = if (spoofing && Prefs.on(Prefs.FEED_REGION_OWN)) View.VISIBLE else View.GONE
        updateCountry(feedValue, Prefs.feedRegion(), S.FEED_REGION_PICK)
        page.showInfo(spoofing)
    }
    sync.run()
    page.root.tag = sync
}

internal fun ModSettingsActivity.regionPage(): View =
    regionPage(S.REGION, Prefs.region(), true, Consumer { Prefs.setRegion(it) })

internal fun ModSettingsActivity.regionPage(
    title: S,
    selected: String,
    withOff: Boolean,
    select: Consumer<String>?
): View = choicePicker(title, withOff, Collections.singleton(selected).toMutableSet(), select)

private fun hiddenCountries(): MutableSet<String> =
    LinkedHashSet(FilterRules.countryCodes(Prefs.text(Prefs.FILTER_COUNTRIES)))

internal fun ModSettingsActivity.languagesPage(): View {
    edits.flush()
    return choicePicker(
        S.TRANSLATE_EXCLUDE,
        false,
        LinkedHashSet(CommentTranslatePolicy.exclusions(Prefs.text(Prefs.TRANSLATE_EXCLUDE))),
        null
    )
}

internal fun ModSettingsActivity.feedLanguageSummary(raw: String): String {
    val selection = FeedLanguages.forSelection(raw, I18n.locale().language)
    if (selection.codes.isEmpty()) return I18n.get(S.FEED_LANGUAGE_AUTO)
    val first = selection.codes.iterator().next()
    val labelLocale = I18n.labelLocale()
    var name = Locale(first).getDisplayLanguage(labelLocale)
    if (name.isEmpty()) name = first
    name = name.substring(0, 1).uppercase(labelLocale) + name.substring(1)
    return if (selection.codes.size == 1) name else String.format(locale, I18n.get(S.SPEED_SELECTED), selection.codes.size)
}

internal fun ModSettingsActivity.feedLanguagesPage(): View =
    choicePicker(
        S.FEED_LANGUAGES,
        false,
        LinkedHashSet(CommentTranslatePolicy.exclusions(Prefs.text(Prefs.FEED_LANGUAGES))),
        null
    )

internal fun ModSettingsActivity.countriesPage(): View =
    choicePicker(S.FILTER_COUNTRIES, false, hiddenCountries(), null)

internal fun ModSettingsActivity.showHiddenCountries(flags: LinearLayout, count: TextView) {
    val chosen = hiddenCountries()
    count.text = if (chosen.isEmpty()) I18n.get(S.OFF) else chosen.size.toString()
    flags.removeAllViews()
    var shown = 0
    for (iso in chosen) {
        val flag = RegionFlag.of(iso) ?: continue
        val view = ImageView(this).apply { setImageDrawable(FlagDot(flag, dp(18f))) }
        val params = LinearLayout.LayoutParams(dp(18f), dp(18f)).apply {
            if (shown > 0) marginStart = -dp(5f)
        }
        flags.addView(view, params)
        if (++shown == 3) break
    }
}

private fun ModSettingsActivity.choicePicker(
    title: S,
    withOff: Boolean,
    chosen: MutableSet<String>,
    select: Consumer<String>?
): View {
    val feed = title == S.FEED_LANGUAGES
    val languages = feed || title == S.TRANSLATE_EXCLUDE
    val page = SettingsPage(this, I18n.get(title))
    val search = searchField(page)
    val list = ListView(this).apply {
        selector = ColorDrawable(0)
        divider = null
        isVerticalScrollBarEnabled = false
        val edge = dp(8f)
        setPadding(edge, 0, edge, 0)
    }
    page.listBelow(search.parent as View, list, 12)
    val adapter = ChoiceRows(this, chosen, withOff, languages, feed)
    list.adapter = adapter
    if (languages && !feed) {
        page.root.tag = Runnable {
            if (pages.peek() != page.root) return@Runnable
            val raw = Prefs.text(Prefs.TRANSLATE_EXCLUDE)
            if (raw == adapter.saved) return@Runnable
            adapter.saved = raw
            chosen.clear()
            chosen.addAll(CommentTranslatePolicy.exclusions(raw))
            val source = adapter.source
            if (adapter.all != null && source != null) {
                adapter.all = LocalizedChoice.selectedFirst(source, chosen)
                adapter.filter(search.text.toString())
            }
        }
    }
    list.setOnItemClickListener { _, _, position, _ ->
        Safe.run("settings picker") {
            if (page.root != pages.peek() || !adapter.isEnabled(position)) return@run
            if (feed && position < adapter.offset) {
                chosen.clear()
                Prefs.setText(Prefs.FEED_LANGUAGES, "")
                adapter.notifyDataSetChanged()
                return@run
            }
            if (languages && position < adapter.offset) {
                hideKeyboard(search)
                push(excludePage(), true)
                return@run
            }
            val iso = adapter.iso(position)
            if (select != null) {
                select.accept(iso)
                pop()
            } else {
                if (!chosen.remove(iso)) chosen.add(iso)
                when {
                    feed -> Prefs.setText(Prefs.FEED_LANGUAGES, TextUtils.join(",", chosen))
                    languages -> {
                        adapter.saved = CommentTranslatePolicy.withSelection(
                            Prefs.text(Prefs.TRANSLATE_EXCLUDE), iso, chosen.contains(iso)
                        )
                        Prefs.setText(Prefs.TRANSLATE_EXCLUDE, adapter.saved ?: "")
                    }
                    else -> Prefs.setText(Prefs.FILTER_COUNTRIES, TextUtils.join(",", chosen))
                }
                adapter.notifyDataSetChanged()
            }
        }.run()
    }
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) {
            adapter.filter(s.toString())
            list.setSelection(0)
        }
    })
    val language = I18n.labelLocale()
    if (languages && languageIndex == null) {
        languageIndex = CompletableFuture.supplyAsync { LocalizedChoice.languages(language) }
    } else if (!languages && countryIndex == null) {
        countryIndex = CompletableFuture.supplyAsync { Regions.countries(language) }
    }
    val index = if (languages) languageIndex else countryIndex
    index?.whenComplete { items, error ->
        root.post(Safe.run("picker names") {
            if (error != null || lowRam) {
                if (languages && index === languageIndex) languageIndex = null
                if (!languages && index === countryIndex) countryIndex = null
            }
            if (isDestroyed || isFinishing || !pages.contains(page.root)) return@run
            if (error != null) {
                RuntimeLog.log("picker names unavailable: ${error.javaClass.simpleName}")
                adapter.failed = true
                adapter.source = emptyList()
            } else {
                adapter.source = items
            }
            adapter.all = LocalizedChoice.selectedFirst(adapter.source ?: emptyList(), chosen)
            adapter.filter(search.text.toString())
        })
    }
    return page.root
}

private class ChoiceRows(
    private val activity: ModSettingsActivity,
    private val chosen: Set<String>,
    private val withOff: Boolean,
    private val languages: Boolean,
    private val feed: Boolean
) : BaseAdapter() {
    private val appLanguageLabel: String? = if (feed) {
        "${I18n.get(S.FEED_LANGUAGE_AUTO)} · ${activity.feedLanguageSummary("")}"
    } else null
    private val visible = ArrayList<LocalizedChoice>()
    var source: List<LocalizedChoice>? = null
    var all: List<LocalizedChoice>? = null
    var saved: String? = if (languages && !feed) Prefs.text(Prefs.TRANSLATE_EXCLUDE) else null
    var failed = false
    var offset = if (languages) 1 else 0

    fun filter(query: String) {
        offset = if ((languages || (!failed && withOff)) && query.trim().isEmpty()) 1 else 0
        all?.let { LocalizedChoice.filter(it, query, languages, visible) }
        notifyDataSetChanged()
    }

    override fun getCount(): Int {
        if (all == null) return offset
        return if (failed) offset + 1 else maxOf(1, offset + visible.size)
    }

    override fun getItem(position: Int): LocalizedChoice? =
        if (position < offset || !isEnabled(position)) null else visible[position - offset]

    override fun getItemId(position: Int): Long = position.toLong()
    override fun areAllItemsEnabled(): Boolean = false
    override fun isEnabled(position: Int): Boolean = position >= 0 && position < offset + visible.size
    fun iso(position: Int): String = if (position < offset) "" else getItem(position)?.iso ?: ""

    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
        val row = (recycled as? ChoiceLabel) ?: ChoiceLabel(activity, languages)
        val enabled = isEnabled(position)
        val manual = languages && !feed && position < offset
        val automatic = feed && position < offset
        val item = getItem(position)
        val empty = when {
            !failed -> S.NOTHING_FOUND
            languages -> S.LANGUAGES_FAILED
            else -> S.COUNTRIES_FAILED
        }
        row.text = when {
            !enabled -> I18n.get(empty)
            item != null -> item.label
            automatic -> appLanguageLabel
            else -> I18n.get(if (manual) S.TRANSLATE_CODES else S.REGION_OFF)
        }
        row.setTextColor(if (enabled) activity.palette.textPrimary else activity.palette.textSecondary)
        row.isEnabled = enabled
        row.isChecked = enabled && !manual && if (automatic) chosen.isEmpty() else chosen.contains(iso(position))
        if (!languages && item != null) row.flag?.setEmoji(RegionFlag.of(item.iso) ?: "")
        val start = when {
            !enabled || languages -> null
            item == null -> row.globe
            else -> row.flag
        }
        val end = when {
            manual -> row.next
            row.isChecked -> row.check
            else -> null
        }
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(start, null, end, null)
        activity.listBackground(row, position == 0, position + 1 == count)
        return row
    }
}

private class ChoiceLabel(activity: ModSettingsActivity, languages: Boolean) : CheckedTextView(activity, null, 0) {
    val flag: FlagDot? = if (languages) null else FlagDot("", activity.dp(18f))
    val globe: Glyph? = if (languages) null else Glyph(Glyph.Kind.GLOBE, activity.palette.textSecondary, activity.dp(18f))
    val next: Glyph? = if (languages) Glyph(Glyph.Kind.CHEVRON, activity.palette.chevron, activity.dp(18f)) else null
    val check = Glyph(Glyph.Kind.CHECK, activity.palette.accent, activity.dp(22f))

    init {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textSize = 16f
        typeface = Fonts.semibold(context)
        minHeight = activity.dp(52f)
        setPaddingRelative(activity.dp(16f), activity.dp(12f), activity.dp(16f), activity.dp(12f))
        compoundDrawablePadding = activity.dp(10f)
    }
}

internal fun ModSettingsActivity.updateCountry(value: TextView?, iso: String, empty: S) {
    if (value == null || iso == value.tag) return
    val region = Regions.find(iso)
    value.tag = iso
    value.compoundDrawablePadding = dp(6f)
    value.maxLines = 3
    value.text = region?.name(I18n.labelLocale()) ?: I18n.get(empty)
    val flag = if (region == null) null else RegionFlag.of(iso)?.let { FlagDot(it, dp(18f)) }
    value.setCompoundDrawablesRelative(flag, null, null, null)
}
