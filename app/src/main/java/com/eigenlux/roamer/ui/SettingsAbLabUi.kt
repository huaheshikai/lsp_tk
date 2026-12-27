package com.eigenlux.roamer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.CheckedTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.ablab.AbCatalogUi
import com.eigenlux.roamer.ablab.AbFlagSearch
import com.eigenlux.roamer.ablab.AbLab
import com.eigenlux.roamer.ablab.AbLabForm
import com.eigenlux.roamer.ablab.AbOverrides
import com.eigenlux.roamer.ablab.AbVariants
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.SettingsBackup
import java.util.Objects
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.function.Consumer
import java.util.function.IntConsumer
import java.util.function.IntSupplier
import java.util.function.Predicate

private const val FLAGS_FILE = "TiktokPatchXposed-flags.json"

private val AB_FILTERS = arrayOf(
    S.AB_LAB_FILTER_FEATURED, S.AB_LAB_FILTER_ALL, S.AB_LAB_FILTER_CUSTOM,
    S.AB_LAB_FILTER_MOD, S.AB_LAB_FILTER_READ, S.AB_LAB_FILTER_BOOL, S.AB_LAB_FILTER_NUM,
    S.AB_LAB_FILTER_STR, S.AB_LAB_FILTER_JSON
)
private val AB_ORDER = intArrayOf(0, 2, 1, 3, 4, 5, 6, 7, 8)

internal fun ModSettingsActivity.abLabBadge(): String {
    val custom = AbLab.overrideCount()
    return if (custom > 0) custom.toString() else ""
}

internal fun ModSettingsActivity.abLabPage(): View = AbBrowser(this).page.root

private class AbBrowser(private val activity: ModSettingsActivity) {
    val page = SettingsPage(activity, I18n.get(S.AB_LAB_TITLE))
    private val list = ListView(activity)
    private val rows = AbCatalogUi(
        activity,
        activity.palette,
        Consumer { edit(it) },
        Consumer { activity.copyAbKey(it) },
        Predicate { quick(it) }
    )
    private val notice = LinearLayout(activity)
    private val summary = activity.abText(I18n.get(S.AB_LAB_LOADING), 13f, false)
    private val empty = activity.abText("", 15f, false)
    private val limited = activity.abText("", 13f, false)
    private val values = CheckedTextView(activity, null, 0)
    private val tabs = arrayOfNulls<TextView>(AB_FILTERS.size)
    private val search: EditText
    private val module: Map<String, String> = AbOverrides.forced()
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "tpx-ab-search") }
    private val lookup = Runnable { performLookup() }
    private var pending: Future<*>? = null
    private var filter = 0
    private var generation = 0
    private var limit = AbFlagSearch.CAP
    private var ready = false
    private var toTop = true
    private var overviewText = ""

    init {
        val header = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        page.content.addView(header, LinearLayout.LayoutParams(-1, -2))
        val line = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(activity.dp(12f), 0, activity.dp(4f), 0)
        }
        header.addView(line, LinearLayout.LayoutParams(-1, -2))
        search = activity.searchBox(line)
        (search.parent as View).layoutParams = LinearLayout.LayoutParams(0, activity.dp(48f), 1f)
        search.hint = I18n.get(S.AB_LAB_SEARCH)
        search.contentDescription = I18n.get(S.AB_LAB_SEARCH)
        search.setOnEditorActionListener { v, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            activity.hideKeyboard(v)
            request(false, true)
            true
        }
        line.addView(
            activity.abIcon(Glyph.Kind.TUNE, S.AB_LAB_FILTERS) { filters() },
            LinearLayout.LayoutParams(activity.dp(48f), activity.dp(48f))
        )
        addActionsButton()
        addTabs(header)

        list.divider = null
        list.selector = ColorDrawable(0)
        list.itemsCanFocus = true
        list.isVerticalScrollBarEnabled = false
        list.setPadding(activity.dp(8f), activity.dp(8f), activity.dp(8f), 0)
        page.listBelow(header, list, 0)

        val intro = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        notice.orientation = LinearLayout.VERTICAL
        intro.addView(notice, LinearLayout.LayoutParams(-1, -2))
        if (AbLab.heldBack()) showHoldback()
        val info = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(activity.dp(12f), 0, activity.dp(4f), 0)
        }
        summary.setPadding(0, activity.dp(9f), 0, activity.dp(9f))
        info.addView(summary, LinearLayout.LayoutParams(0, -2, 1f))
        values.text = I18n.get(S.AB_LAB_SEARCH_VALUES)
        values.textSize = 13f
        values.gravity = Gravity.CENTER
        values.typeface = Fonts.semibold(activity)
        values.minHeight = activity.dp(48f)
        values.setPaddingRelative(activity.dp(8f), activity.dp(6f), activity.dp(8f), activity.dp(6f))
        values.compoundDrawablePadding = activity.dp(6f)
        values.visibility = View.GONE
        values.setOnClickListener(Safe.click("ab values") {
            values.toggle()
            paintValues()
            request(false, true)
        })
        paintValues()
        info.addView(values, LinearLayout.LayoutParams(-2, -2))
        intro.addView(info, LinearLayout.LayoutParams(-1, -2))
        empty.gravity = Gravity.CENTER
        empty.setPadding(activity.dp(20f), activity.dp(44f), activity.dp(20f), activity.dp(24f))
        empty.visibility = View.GONE
        intro.addView(empty, LinearLayout.LayoutParams(-1, -2))
        list.addHeaderView(intro, null, false)

        limited.setPadding(activity.dp(16f), activity.dp(10f), activity.dp(16f), activity.dp(12f))
        limited.minHeight = activity.dp(52f)
        limited.gravity = Gravity.CENTER
        limited.typeface = Fonts.semibold(activity)
        limited.setTextColor(activity.palette.textPrimary)
        limited.background = RippleDrawable(ColorStateList.valueOf(activity.palette.pressed), null, null)
        limited.setOnClickListener(Safe.click("ab more") {
            if (!ready || activity.sheet != null || activity.pages.peek() != page.root) return@click
            limit += AbFlagSearch.CAP
            request(false, false)
        })
        limited.visibility = View.GONE
        list.addFooterView(limited, null, true)
        list.adapter = rows

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable) {
                values.visibility = if (s.toString().trim().isEmpty()) View.GONE else View.VISIBLE
                paintTabs()
                request(true, true)
            }
        })
        page.root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) { request(false, true) }
            override fun onViewDetachedFromWindow(view: View) {
                generation++
                search.removeCallbacks(lookup)
                worker.shutdownNow()
            }
        })
    }

    private fun addActionsButton() {
        val more = LinearLayout(activity).apply {
            contentDescription = I18n.get(S.MORE)
            gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(activity.palette.pressed), null, null)
        }
        for (i in 0 until 3) {
            val dot = View(activity).apply { background = activity.rounded(activity.palette.textPrimary, activity.dp(2f)) }
            val params = LinearLayout.LayoutParams(activity.dp(4f), activity.dp(4f)).apply {
                if (i > 0) marginStart = activity.dp(4f)
            }
            more.addView(dot, params)
        }
        more.setOnClickListener(Safe.click("ab actions") {
            activity.hideKeyboard(search)
            val actions = activity.abSheet(I18n.get(S.MORE))
            if (overviewText.isNotEmpty()) {
                val stats = activity.abText(overviewText, 14f, false).apply {
                    setPaddingRelative(activity.dp(18f), 0, activity.dp(18f), activity.dp(12f))
                }
                actions.addView(stats)
            }
            activity.navigation(actions, I18n.get(S.AB_LAB_EXPORT), null) {
                activity.closeSheet()
                activity.exportAbFlags()
            }
            val count = AbLab.overrideCount()
            if (count > 0) {
                activity.navigation(actions, I18n.get(S.AB_LAB_RESET_ALL), count.toString()) {
                    activity.openSheet(activity.abResetSheet { refresh() })
                }
            }
            activity.openSheet(activity.abScroll(actions))
        })
        val params = FrameLayout.LayoutParams(
            activity.dp(48f), activity.dp(48f), Gravity.END or Gravity.CENTER_VERTICAL
        ).apply { marginEnd = activity.dp(4f) }
        page.toolbar.addView(more, params)
    }

    private fun addTabs(header: LinearLayout) {
        val bar = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(activity.dp(8f), 0, activity.dp(8f), 0)
        }
        header.addView(bar, LinearLayout.LayoutParams(-1, -2))
        val narrow = activity.resources.configuration.screenWidthDp < 350
        for (id in intArrayOf(0, 2, 1)) {
            val tab = activity.abText(I18n.get(AB_FILTERS[id]), if (narrow) 13f else 14f, true).apply {
                minHeight = activity.dp(48f)
                gravity = Gravity.CENTER
                setPaddingRelative(activity.dp(2f), activity.dp(6f), activity.dp(2f), activity.dp(6f))
                setOnClickListener(Safe.click("ab tab") { select(id) })
            }
            tabs[id] = tab
            val weight = when (id) {
                2 -> 1.28f
                0 -> 1.05f
                else -> 0.76f
            }
            bar.addView(tab, LinearLayout.LayoutParams(0, -2, weight))
        }
        for (id in 3 until AB_FILTERS.size) {
            val active = activity.abText(I18n.get(AB_FILTERS[id]), 14f, true).apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                minHeight = activity.dp(48f)
                setPaddingRelative(activity.dp(18f), 0, activity.dp(18f), 0)
                setCompoundDrawablesRelativeWithIntrinsicBounds(
                    null, null, Glyph(Glyph.Kind.CLOSE, activity.palette.textSecondary, activity.dp(18f)), null
                )
                contentDescription = String.format(activity.locale, I18n.get(S.AB_RESET_LABEL), text)
                setOnClickListener(Safe.click("ab clear filter") { select(1) })
            }
            tabs[id] = active
            header.addView(active, LinearLayout.LayoutParams(-1, -2))
        }
        paintTabs()
    }

    private fun scope(): Int =
        if (filter == 0 && search.text.toString().trim().isNotEmpty()) 1 else filter

    private fun paintTabs() {
        val active = scope()
        for (i in tabs.indices) {
            val tab = tabs[i] ?: continue
            val selected = i == active || (i == 1 && active > 2)
            if (i > 2) {
                tab.visibility = if (selected) View.VISIBLE else View.GONE
                tab.isSelected = selected
                continue
            }
            if (tab.isSelected == selected && tab.background != null) continue
            tab.isSelected = selected
            tab.setTextColor(if (selected) activity.palette.textPrimary else activity.palette.textSecondary)
            val line = LayerDrawable(arrayOf(activity.rounded(if (selected) activity.palette.textPrimary else 0, activity.dp(2f)))).apply {
                setLayerHeight(0, activity.dp(2f))
                setLayerWidth(0, activity.dp(36f))
                setLayerGravity(0, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            }
            tab.background = RippleDrawable(ColorStateList.valueOf(activity.palette.pressed), line, ColorDrawable(0xFFFFFFFF.toInt()))
        }
    }

    private fun paintValues() {
        val on = values.isChecked
        values.setTextColor(if (on) activity.palette.textPrimary else activity.palette.textSecondary)
        val box = activity.rounded(if (on) activity.palette.textPrimary else 0, activity.dp(4f)).apply {
            setSize(activity.dp(17f), activity.dp(17f))
            if (!on) setStroke(maxOf(1, activity.dp(1.5f)), activity.palette.textSecondary)
        }
        val marker: Drawable = if (on) {
            LayerDrawable(arrayOf(box, Glyph(Glyph.Kind.CHECK, activity.palette.background, activity.dp(17f))))
        } else box
        values.setCompoundDrawablesRelativeWithIntrinsicBounds(marker, null, null, null)
    }

    private fun select(id: Int) {
        filter = id
        if (id == 0 && search.length() != 0) search.setText("")
        paintTabs()
        request(false, true)
    }

    private fun filters() {
        activity.hideKeyboard(search)
        val choices = activity.abSheet(I18n.get(S.AB_LAB_FILTERS))
        for (id in AB_ORDER) {
            activity.abChoice(choices, I18n.get(AB_FILTERS[id]), id == scope()) { select(id) }
        }
        activity.openSheet(activity.abScroll(choices))
    }

    private fun showHoldback() {
        val warning = activity.card(notice)
        val detail = activity.abText(I18n.get(S.AB_LAB_HELD), 14f, false).apply {
            setPadding(activity.dp(16f), activity.dp(12f), activity.dp(16f), 0)
        }
        warning.addView(detail)
        activity.navigation(warning, I18n.get(S.AB_LAB_APPLY_AGAIN), null) {
            AbLab.applyAgain()
            refresh()
        }
    }

    private fun refresh() {
        if (!AbLab.heldBack()) notice.removeAllViews()
        request(false, false)
    }

    private fun request(delayed: Boolean, resetPosition: Boolean) {
        if (worker.isShutdown) return
        ready = false
        toTop = toTop || resetPosition
        if (resetPosition) limit = AbFlagSearch.CAP
        generation++
        search.removeCallbacks(lookup)
        pending?.cancel(true)
        if (delayed) search.postDelayed(lookup, 140) else performLookup()
    }

    private fun performLookup() {
        if (worker.isShutdown) return
        val ticket = generation
        val query = search.text.toString().trim()
        val includeValues = values.isChecked
        val selected = scope()
        val pageLimit = limit
        val language = activity.locale
        pending = worker.submit(Safe.run("ab lab search") {
            val catalogue = AbLab.catalogue()
            if (Thread.currentThread().isInterrupted) return@run
            val pins = Prefs.abPins()
            val result = AbFlagSearch(
                catalogue, AbLab.seen(), module, AbLab.overrides(),
                language, selected, query, includeValues, pins, pageLimit
            )
            if (Thread.currentThread().isInterrupted) return@run
            activity.runOnUiThread(Safe.run("ab lab results") {
                if (ticket != generation || worker.isShutdown || !activity.pages.contains(page.root)) return@run
                overviewText = String.format(language, I18n.get(S.AB_LAB_SUMMARY), result.total, result.seen, result.changed)
                val capped = String.format(language, I18n.get(S.AB_LAB_CAPPED), pageLimit)
                summary.text = if (result.capped) capped else String.format(language, I18n.get(S.AB_LAB_FOUND), result.hits.size)
                summary.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                empty.text = I18n.get(if (selected == 2 && result.changed == 0 && query.isEmpty()) S.AB_LAB_NO_CHANGES else S.NOTHING_FOUND)
                empty.visibility = if (result.hits.isEmpty()) View.VISIBLE else View.GONE
                limited.text = I18n.get(S.AB_SHOW_MORE)
                limited.visibility = if (result.capped) View.VISIBLE else View.GONE
                rows.submit(result.hits, selected, pins)
                if (toTop) list.setSelection(0)
                toTop = false
                ready = true
            })
        })
    }

    private fun current(hit: AbFlagSearch.Hit): Boolean {
        if (!ready || activity.sheet != null || activity.pages.peek() != page.root || !rows.owns(hit)) return false
        if (Objects.equals(AbLab.overrideOf(hit.key), hit.custom)) return true
        refresh()
        return false
    }

    private fun quick(hit: AbFlagSearch.Hit): Boolean {
        if (!current(hit)) return false
        if (scope() == 2) {
            if (hit.custom == null) return false
            AbLab.clear(hit.key)
        } else if (!AbCatalogUi.toggle(hit)) {
            return false
        }
        refresh()
        return true
    }

    private fun edit(hit: AbFlagSearch.Hit) {
        if (!current(hit)) return
        activity.hideKeyboard(search)
        when {
            hit.kind == 'Z' -> activity.openSheet(
                activity.abBoolSheet(hit.key, hit.description, hit.original, hit.read, hit.module, hit.custom) { refresh() }
            )
            AbVariants.choices(hit).isNotEmpty() -> activity.openSheet(activity.abVariantSheet(hit) { refresh() })
            else -> activity.openSheet(activity.abManualSheet(hit) { refresh() })
        }
    }
}

private fun ModSettingsActivity.copyAbKey(key: String) {
    val board = getSystemService(ClipboardManager::class.java) ?: return
    board.setPrimaryClip(ClipData.newPlainText("flag", key))
    Toast.makeText(this, String.format(locale, I18n.get(S.AB_LAB_COPIED), key), Toast.LENGTH_SHORT).show()
}

private fun ModSettingsActivity.exportAbFlags() {
    val create = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("application/json").putExtra(Intent.EXTRA_TITLE, FLAGS_FILE)
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(create, ModSettingsActivity.SAVE_FLAGS)
    } catch (_: RuntimeException) {
        Thread(Safe.run("ab lab export") {
            val json = AbLab.exportAllJson()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val board = getSystemService(ClipboardManager::class.java) ?: return@runOnUiThread
                board.setPrimaryClip(ClipData.newPlainText("flags", json))
                Toast.makeText(this, I18n.get(S.AB_LAB_EXPORTED), Toast.LENGTH_SHORT).show()
            }
        }, "tpx-ab-copy").start()
    }
}

private fun ModSettingsActivity.abText(value: String, size: Float, bold: Boolean): TextView = TextView(this).apply {
    text = value
    typeface = if (bold) Fonts.semibold(this@abText) else Fonts.regular(this@abText)
    setTextColor(if (bold) palette.textPrimary else palette.textSecondary)
    textSize = size
}

private fun ModSettingsActivity.abIcon(icon: Glyph.Kind, label: S, tap: Runnable): ImageView = ImageView(this).apply {
    scaleType = ImageView.ScaleType.CENTER
    setImageDrawable(Glyph(icon, palette.textPrimary, dp(24f)))
    contentDescription = I18n.get(label)
    background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)
    setOnClickListener(Safe.click("ab menu") { tap.run() })
}

private fun ModSettingsActivity.abSheet(title: String): LinearLayout {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val top = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(18f), 0, dp(6f), 0)
    }
    val label = abText(title, 17f, true).apply {
        typeface = Fonts.bold(this@abSheet)
        setPadding(0, dp(8f), 0, dp(8f))
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    top.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
    top.addView(abIcon(Glyph.Kind.CLOSE, S.CLOSE_PANEL) { closeSheet() }, LinearLayout.LayoutParams(dp(48f), dp(48f)))
    content.addView(top, LinearLayout.LayoutParams(-1, -2))
    return content
}

private fun ModSettingsActivity.abScroll(body: LinearLayout): View {
    val scroll = object : ScrollView(this) {
        override fun onMeasure(width: Int, height: Int) {
            var h = height
            if (MeasureSpec.getMode(h) != MeasureSpec.EXACTLY) {
                var cap = resources.displayMetrics.heightPixels * 3 / 4
                if (MeasureSpec.getMode(h) == MeasureSpec.AT_MOST) cap = minOf(cap, MeasureSpec.getSize(h))
                h = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST)
            }
            super.onMeasure(width, h)
        }
    }
    scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
    scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
    return scroll
}

private fun ModSettingsActivity.abChoice(
    content: LinearLayout,
    label: String,
    selected: Boolean,
    change: Runnable
) {
    abChoice(content, label, null, selected, change)
}

private fun ModSettingsActivity.abChoice(
    content: LinearLayout,
    label: String,
    hint: String?,
    selected: Boolean,
    change: Runnable
) {
    val option = row(content)
    texts(option, label, hint)
    val mark = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.CHECK, palette.accent, dp(22f)))
        visibility = if (selected) View.VISIBLE else View.INVISIBLE
    }
    option.addView(mark, LinearLayout.LayoutParams(dp(22f), dp(22f)))
    option.isSelected = selected
    option.setOnClickListener(Safe.click("ab choice") {
        closeSheet()
        if (!selected) change.run()
    })
}

private fun ModSettingsActivity.abEditor(
    key: String,
    desc: String?,
    kind: Char,
    host: String?,
    module: String?,
    refresh: Runnable
): LinearLayout {
    val title = AbCatalogUi.listTitle(key, desc)
    val content = abSheet(title)
    if (SettingsBackup.validPin(key)) {
        val top = content.getChildAt(0) as LinearLayout
        val pin = abIcon(Glyph.Kind.BOOKMARK, S.AB_PIN) {}
        paintBookmark(pin, Prefs.abPins().contains(key))
        pin.setOnClickListener(Safe.click("ab bookmark") {
            Prefs.pinAb(key, !Prefs.abPins().contains(key))
            paintBookmark(pin, Prefs.abPins().contains(key))
            refresh.run()
        })
        top.addView(pin, 1, LinearLayout.LayoutParams(dp(48f), dp(48f)))
    }
    val details = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
    }
    val expand = Glyph(Glyph.Kind.EXPAND, palette.textSecondary, dp(18f))
    val collapse = Glyph(Glyph.Kind.COLLAPSE, palette.textSecondary, dp(18f))
    val source = abText("", 13.5f, false)
    val reveal = abText(I18n.get(S.AB_LAB_DETAILS), 14f, false).apply {
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        minHeight = dp(48f)
        setPaddingRelative(dp(18f), 0, dp(18f), 0)
        compoundDrawablePadding = dp(6f)
        setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, expand, null)
        background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)
        setOnClickListener {
            val open = details.visibility != View.VISIBLE
            details.visibility = if (open) View.VISIBLE else View.GONE
            isSelected = open
            setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, if (open) collapse else expand, null)
            text = I18n.get(if (open) S.AB_LAB_HIDE_DETAILS else S.AB_LAB_DETAILS)
            if (open && source.length() == 0) {
                var info = abKindShort(kind)
                if (host != null) info += "  ·  TikTok  ${abSourceValue(AbLab.valueOf(host))}"
                if (module != null) info += "\n${I18n.get(S.AB_LAB_MOD_BADGE)}  ${abSourceValue(module)}"
                source.text = info
            }
        }
    }
    content.addView(reveal, LinearLayout.LayoutParams(-1, -2))
    content.addView(details, LinearLayout.LayoutParams(-1, -2))
    if (!desc.isNullOrEmpty() && title != desc) {
        val meaning = abText(desc, 14f, false).apply {
            setPaddingRelative(dp(18f), 0, dp(18f), dp(6f))
        }
        details.addView(meaning, LinearLayout.LayoutParams(-1, -2))
    }
    val detail = abText(key, 13f, false).apply {
        typeface = Typeface.MONOSPACE
        textDirection = View.TEXT_DIRECTION_LTR
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        setTextIsSelectable(true)
        setPaddingRelative(dp(18f), 0, dp(18f), dp(6f))
    }
    details.addView(detail, LinearLayout.LayoutParams(-1, -2))
    source.setTextIsSelectable(true)
    source.textDirection = View.TEXT_DIRECTION_LTR
    source.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
    source.setPaddingRelative(dp(18f), dp(2f), dp(18f), dp(12f))
    source.setLineSpacing(0f, 1.12f)
    details.addView(source, LinearLayout.LayoutParams(-1, -2))
    val copy = abText(I18n.get(S.AB_COPY_KEY), 14f, true).apply {
        setPaddingRelative(dp(18f), 0, dp(18f), 0)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(48f)
        setOnClickListener(Safe.click("ab copy") { copyAbKey(key) })
    }
    details.addView(copy, LinearLayout.LayoutParams(-1, -2))
    val rule = View(this).apply { setBackgroundColor(palette.hairline) }
    content.addView(rule, LinearLayout.LayoutParams(-1, maxOf(1, dp(0.5f))))
    return content
}

private fun ModSettingsActivity.paintBookmark(pin: ImageView, pinned: Boolean) {
    pin.isSelected = pinned
    pin.contentDescription = I18n.get(if (pinned) S.AB_UNPIN else S.AB_PIN)
    pin.tooltipText = pin.contentDescription
    pin.setImageDrawable(Glyph(if (pinned) Glyph.Kind.BOOKMARK_FILLED else Glyph.Kind.BOOKMARK, palette.textPrimary, dp(22f)))
}

private fun abSourceValue(value: String): String = value.ifEmpty { "\"\"" }

private fun abKindShort(kind: Char): String = when (kind) {
    'Z' -> "BOOL"
    'I' -> "INT"
    'J' -> "LONG"
    'F' -> "FLOAT"
    'D' -> "DOUBLE"
    'O' -> "JSON"
    else -> "STR"
}

private fun ModSettingsActivity.abManualSheet(hit: AbFlagSearch.Hit, onChanged: Runnable): View =
    abValueSheet(hit.key, hit.description, hit.kind, hit.original, hit.read, hit.module, hit.custom, onChanged)

private fun ModSettingsActivity.automaticChoice(
    choices: LinearLayout,
    key: String,
    automatic: Boolean,
    module: String?,
    current: String?,
    onChanged: Runnable
) {
    val origin = if (module == null) "TikTok" else I18n.get(S.AB_LAB_MOD_BADGE)
    val hint = if (current == null) origin else "$origin · $current"
    abChoice(choices, I18n.get(S.AB_AUTO), hint, automatic) {
        AbLab.clear(key)
        onChanged.run()
    }
}

private fun ModSettingsActivity.abVariantSheet(hit: AbFlagSearch.Hit, onChanged: Runnable): View {
    val host = hit.read ?: hit.original
    val module = AbCatalogUi.moduleValue(hit.kind, hit.module)
    val fallback = module ?: AbLab.valueOf(host)
    val inherited = AbVariants.label(hit, fallback)
    val content = abEditor(hit.key, hit.description, hit.kind, host, module, onChanged)
    val choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    content.addView(choices, 1, LinearLayout.LayoutParams(-1, -2))
    automaticChoice(choices, hit.key, hit.custom == null, module, inherited?.let { I18n.get(it) }, onChanged)
    val current = AbLab.valueOf(hit.custom)
    for (choice in AbVariants.choices(hit)) {
        abChoice(choices, I18n.get(choice.label), choice.value == current) {
            AbLab.set(hit.key, hit.kind, choice.value)
            onChanged.run()
        }
    }
    val customCaption = if (hit.custom != null && AbVariants.label(hit, current) == null) {
        AbCatalogUi.compact(current, 12)
    } else null
    navigation(choices, I18n.get(S.AB_MANUAL), customCaption) { openSheet(abManualSheet(hit, onChanged)) }
    return abScroll(content)
}

private fun ModSettingsActivity.abBoolSheet(
    key: String,
    desc: String?,
    defTyped: String?,
    seenTyped: String?,
    modTyped: String?,
    customTyped: String?,
    onChanged: Runnable
): View {
    val current = AbCatalogUi.moduleValue('Z', customTyped)
    val module = AbCatalogUi.moduleValue('Z', modTyped)
    val hostTyped = seenTyped ?: defTyped
    val content = abEditor(key, desc, 'Z', hostTyped, module, onChanged)
    val choices = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    content.addView(choices, 1, LinearLayout.LayoutParams(-1, -2))
    val fallback = module ?: AbCatalogUi.moduleValue('Z', hostTyped)
    val fallbackLabel = fallback?.let { I18n.get(if (it == "true") S.AB_STATE_ON else S.AB_STATE_OFF) }
    automaticChoice(choices, key, current == null, module, fallbackLabel, onChanged)
    abChoice(choices, I18n.get(S.AB_LAB_ON), current == "true") {
        AbLab.set(key, 'Z', "true")
        onChanged.run()
    }
    abChoice(choices, I18n.get(S.AB_LAB_OFF), current == "false") {
        AbLab.set(key, 'Z', "false")
        onChanged.run()
    }
    return abScroll(content)
}

private fun ModSettingsActivity.abValueSheet(
    key: String,
    desc: String?,
    kind: Char,
    defTyped: String?,
    seenTyped: String?,
    modTyped: String?,
    customTyped: String?,
    onChanged: Runnable
): View {
    val host = seenTyped ?: defTyped
    val module = AbCatalogUi.moduleValue(kind, modTyped)
    val initial = when {
        customTyped != null -> AbLab.valueOf(customTyped)
        module != null -> module
        else -> AbLab.valueOf(host)
    }
    val content = abEditor(key, desc, kind, host, module, onChanged)
    val editor = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18f), dp(14f), dp(18f), dp(8f))
    }
    content.addView(editor, LinearLayout.LayoutParams(-1, -2))

    val raw = EditText(this).apply {
        setTextColor(palette.textPrimary)
        textSize = if (kind == 'O') 13f else 16f
        if (kind == 'I' || kind == 'J' || kind == 'F' || kind == 'D') {
            setRawInputType(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                    (if (kind == 'F' || kind == 'D') InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
            )
            setSelectAllOnFocus(true)
        } else {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            minLines = if (kind == 'O') 3 else 1
            maxLines = if (kind == 'O') 10 else 5
        }
        textDirection = View.TEXT_DIRECTION_LTR
        typeface = if (kind == 'O') Typeface.MONOSPACE else Fonts.regular(this@abValueSheet)
        contentDescription = key
        background = rounded(if (palette.field == palette.card) palette.background else palette.field, dp(8f))
        setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
        minHeight = dp(48f)
        setText(initial)
    }

    val invalid = abText("", 14f, false).apply {
        setPadding(dp(18f), dp(6f), dp(18f), dp(6f))
        setTextColor(if (palette.dark) 0xFFFF889B.toInt() else 0xFFBB1638.toInt())
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility = View.GONE
    }
    val error = Consumer<String> { problem ->
        invalid.text = String.format(locale, I18n.get(S.AB_LAB_INVALID), AbCatalogUi.compact(problem, 60))
        invalid.visibility = View.VISIBLE
    }

    val form = arrayOf(if (kind == 'O') AbLabForm.of(this, palette, initial) else null)
    val formMode = booleanArrayOf(form[0] != null)
    val fields = FrameLayout(this)
    if (formMode[0]) {
        form[0]?.let { fields.addView(it.view) }
        val modes = segmented(
            arrayOf(I18n.get(S.AB_LAB_FORM), I18n.get(S.AB_LAB_RAW_JSON)),
            IntSupplier { if (formMode[0]) 0 else 1 },
            IntConsumer { picked ->
                if (picked == 0) {
                    val rebuilt = AbLabForm.of(this, palette, raw.text.toString())
                    if (rebuilt == null) {
                        error.accept("JSON")
                        return@IntConsumer
                    }
                    form[0] = rebuilt
                    fields.removeAllViews()
                    fields.addView(rebuilt.view)
                } else {
                    val failed = StringBuilder()
                    val json = form[0]?.toJson(failed)
                    if (json == null) {
                        error.accept(failed.toString())
                        return@IntConsumer
                    }
                    raw.setText(json)
                }
                invalid.visibility = View.GONE
                formMode[0] = picked == 0
                fields.visibility = if (formMode[0]) View.VISIBLE else View.GONE
                raw.visibility = if (formMode[0]) View.GONE else View.VISIBLE
            }
        )
        val p = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8f) }
        editor.addView(modes, p)
        editor.addView(fields, LinearLayout.LayoutParams(-1, -2))
        raw.visibility = View.GONE
    }
    editor.addView(raw, LinearLayout.LayoutParams(-1, -2))
    if (customTyped != null) {
        val fallback = if (module == null) {
            "TikTok · ${AbCatalogUi.compact(host?.let { AbLab.valueOf(it) }, 32)}"
        } else {
            "${I18n.get(S.AB_LAB_MOD_BADGE)} · ${AbCatalogUi.compact(module, 32)}"
        }
        navigation(content, I18n.get(S.AB_LAB_RESET_ONE), fallback) {
            AbLab.clear(key)
            closeSheet()
            onChanged.run()
        }
    }

    val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    panel.addView(abScroll(content), LinearLayout.LayoutParams(-1, -2, 1f))
    panel.addView(invalid, LinearLayout.LayoutParams(-1, -2))
    abActions(panel, I18n.get(S.AB_LAB_SAVE)) {
        val value: String
        if (formMode[0]) {
            val failed = StringBuilder()
            val built = form[0]?.toJson(failed)
            if (built == null) {
                error.accept(failed.toString())
                return@abActions
            }
            value = built
        } else {
            val text = raw.text.toString()
            value = if (kind != 'S') text.trim() else text
            val problem = AbLab.validateValue(kind, value)
            if (problem != null) {
                error.accept(if (kind == 'O') "JSON" else abKindShort(kind))
                return@abActions
            }
        }
        AbLab.set(key, kind, value)
        closeSheet()
        onChanged.run()
    }
    return panel
}

private fun ModSettingsActivity.abActions(panel: LinearLayout, action: String, confirm: Runnable) {
    val actions = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
    }
    val cancel = abText(getString(android.R.string.cancel), 15f, true)
    val apply = abText(action, 15f, true)
    for (button in arrayOf(cancel, apply)) {
        button.minHeight = dp(48f)
        button.gravity = Gravity.CENTER
        button.setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        actions.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
    }
    cancel.background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, rounded(0xFFFFFFFF.toInt(), dp(8f)))
    cancel.setOnClickListener(Safe.click("ab cancel") { closeSheet() })
    apply.setTextColor(palette.background)
    apply.background = RippleDrawable(
        ColorStateList.valueOf(if (palette.dark) 0x22000000 else 0x33FFFFFF),
        rounded(palette.textPrimary, dp(8f)),
        null
    )
    apply.setOnClickListener(Safe.click("ab save") { confirm.run() })
    panel.addView(actions, LinearLayout.LayoutParams(-1, -2))
}

private fun ModSettingsActivity.abResetSheet(onChanged: Runnable): View {
    val content = abSheet(I18n.get(S.AB_LAB_RESET_ALL))
    val message = abText(I18n.get(S.AB_LAB_RESET_ASK), 15f, false).apply {
        setPadding(dp(18f), dp(4f), dp(18f), dp(14f))
    }
    content.addView(message)
    abActions(content, I18n.get(S.AB_LAB_RESET_ONE)) {
        AbLab.clearAll()
        closeSheet()
        onChanged.run()
    }
    return abScroll(content)
}
