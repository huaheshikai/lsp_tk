package com.eigenlux.roamer.ui

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.AppRestart
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import java.text.NumberFormat
import java.util.ArrayList
import java.util.function.Consumer
import java.util.function.IntConsumer
import java.util.function.IntSupplier
import kotlin.math.ceil
import kotlin.math.roundToInt

/** A scrolling page with TikTok's collapsing large title and a toolbar. */
internal class SettingsPage(private val activity: ModSettingsActivity, title: String) {
    val root = FrameLayout(activity)
    val content = LinearLayout(activity)
    val scroll = ScrollView(activity)
    val toolbar = FrameLayout(activity)
    private val small = TextView(activity)
    var onInsetsChanged: Runnable? = null
    private val descriptions = ArrayList<Consumer<Boolean>>()
    private var info: ImageView? = null
    private var expanded = false

    init {
        val palette = activity.palette
        root.setBackgroundColor(palette.background)
        root.isClickable = true
        content.orientation = LinearLayout.VERTICAL
        scroll.isVerticalScrollBarEnabled = false
        scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        scroll.clipToPadding = false
        scroll.addView(content, FrameLayout.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val toolbarFill = ColorDrawable(palette.background).apply { alpha = 0 }
        toolbar.background = toolbarFill
        val back = ImageView(activity).apply {
            setImageDrawable(Glyph(Glyph.Kind.BACK, palette.textPrimary, activity.dp(24f)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = I18n.get(S.BACK)
            background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)
            setOnClickListener(Safe.click("settings") {
                if (activity.canNavigateBack()) activity.pop() else activity.finish()
            })
        }
        val backParams = FrameLayout.LayoutParams(
            activity.dp(48f), activity.dp(48f), Gravity.START or Gravity.CENTER_VERTICAL
        ).apply { marginStart = activity.dp(4f) }
        toolbar.addView(back, backParams)

        val toolbarHeight = activity.dp(52f)
        small.text = title
        small.setTextColor(palette.textPrimary)
        small.textSize = 17f
        small.typeface = Fonts.bold(activity)
        small.maxLines = 3
        small.setPadding(0, activity.dp(4f), 0, activity.dp(4f))
        small.ellipsize = TextUtils.TruncateAt.END
        small.gravity = Gravity.CENTER
        small.minHeight = toolbarHeight
        val smallParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            marginStart = activity.dp(52f)
            var endMargin = activity.dp(52f)
            if (title.indexOf(' ') < 0) {
                val textWidth = ceil(small.paint.measureText(title)).toInt()
                val spare = activity.resources.displayMetrics.widthPixels - marginStart - textWidth
                endMargin = maxOf(activity.dp(16f), minOf(endMargin, spare))
            }
            marginEnd = endMargin
        }
        toolbar.addView(small, smallParams)
        root.addView(toolbar, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        if (Build.VERSION.SDK_INT >= 28) small.isAccessibilityHeading = true
        var large: View? = null
        if (title == I18n.get(S.MOD_SETTINGS)) {
            val heading = TextView(activity).apply {
                text = title
                setTextColor(palette.textPrimary)
                textSize = 28f
                typeface = Fonts.bold(activity)
                val titleSide = activity.dp(24f)
                setPadding(titleSide, activity.dp(8f), titleSide, activity.dp(14f))
                if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
            }
            content.addView(heading)
            large = heading
            small.alpha = 0f
        }
        val largeTitle = large
        scroll.setOnScrollChangeListener { _, _, y, _, _ ->
            toolbarFill.alpha = (255 * ModSettingsActivity.clamp(y / activity.dp(20f).toFloat())).roundToInt()
            if (largeTitle != null) {
                val fade = maxOf(0f, minOf(1f, (y - largeTitle.height * 0.5f) / (largeTitle.height * 0.4f)))
                small.alpha = fade
            }
        }
        root.setTag(ModSettingsActivity.R_ID_CONTENT, content)
        small.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
            if (maxOf(toolbarHeight, b - t) != maxOf(toolbarHeight, ob - ot)) activity.applyInsets(root)
        }
        root.setTag(ModSettingsActivity.R_ID_INSETS, ModSettingsActivity.Insettable { top, bottom ->
            toolbar.setPadding(0, top, 0, 0)
            val height = maxOf(toolbarHeight, small.height)
            val extra = if (title == I18n.get(S.MOD_SETTINGS)) 0 else activity.dp(8f)
            val footer = if (!activity.reserveRestartSpace) activity.dp(24f) else activity.dp(96f)
            scroll.setPadding(0, top + height + extra, 0, bottom + footer)
            onInsetsChanged?.run()
        })
    }

    fun detail(binding: Consumer<Boolean>) {
        if (info == null) {
            val palette = activity.palette
            val button = ImageView(activity).apply {
                scaleType = ImageView.ScaleType.CENTER
                isFocusable = true
                background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)
                setOnClickListener(Safe.click("setting details") { toggleDetails() })
            }
            val action = FrameLayout.LayoutParams(
                activity.dp(48f), activity.dp(48f), Gravity.END or Gravity.CENTER_VERTICAL
            ).apply { marginEnd = activity.dp(4f) }
            (small.layoutParams as FrameLayout.LayoutParams).marginEnd = activity.dp(52f)
            val title = small.text
            if (TextUtils.indexOf(title, ' ') < 0) {
                val room = activity.resources.displayMetrics.widthPixels - activity.dp(104f) - 2f
                val measured = small.paint.measureText(title.toString())
                if (measured > room && room >= measured * 0.90f) {
                    small.setTextSize(TypedValue.COMPLEX_UNIT_PX, small.textSize * room / measured)
                }
            }
            toolbar.addView(button, action)
            info = button
            paintInfo()
        }
        descriptions.add(binding)
        binding.accept(expanded)
    }

    private fun paintInfo() {
        val button = info ?: return
        button.contentDescription = I18n.get(if (expanded) S.HIDE_HINTS else S.SHOW_HINTS)
        button.isSelected = expanded
        button.setImageDrawable(
            Glyph(if (expanded) Glyph.Kind.INFO_FILLED else Glyph.Kind.INFO, activity.palette.textPrimary, activity.dp(23f))
        )
    }

    fun showInfo(show: Boolean) {
        info?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun toggleDetails() {
        if (activity.pages.peek() != root || activity.sheet != null) return
        val y = scroll.scrollY
        var anchor: View? = null
        var i = 0
        while (y > 0 && i < content.childCount && anchor == null) {
            val group = content.getChildAt(i)
            if (group is OptionsCard && group.bottom > y) {
                for (n in 0 until group.childCount) {
                    val row = group.getChildAt(n)
                    if (row.visibility == View.VISIBLE && group.top + row.bottom > y) {
                        anchor = row
                        break
                    }
                }
            }
            i++
        }
        if (anchor != null) {
            val first = anchor
            val parent = first.parent as View
            val offset = maxOf(0, y - parent.top - first.top)
            content.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    view: View, l: Int, t: Int, r: Int, b: Int,
                    oldL: Int, oldT: Int, oldR: Int, oldB: Int
                ) {
                    view.removeOnLayoutChangeListener(this)
                    if (activity.pages.peek() == root && first.isShown) {
                        scroll.scrollTo(0, parent.top + first.top + minOf(offset, first.height / 2))
                    }
                }
            })
        }
        expanded = !expanded
        paintInfo()
        for (binding in descriptions) binding.accept(expanded)
    }

    /** Keep the search box fixed while the adapter manages its own scrolling and keyboard insets. */
    fun listBelow(header: View, list: ListView, gap: Int) {
        root.addView(list, 1, FrameLayout.LayoutParams(-1, -1))
        val updater = Runnable {
            val params = list.layoutParams as FrameLayout.LayoutParams
            val top = scroll.paddingTop + header.bottom + activity.dp(gap.toFloat())
            val bottom = scroll.paddingBottom
            if (params.topMargin == top && params.bottomMargin == bottom) return@Runnable
            params.topMargin = top
            params.bottomMargin = bottom
            list.layoutParams = params
        }
        onInsetsChanged = updater
        header.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> updater.run() }
        if (header.isLaidOut) updater.run()
    }

    fun section(title: String) { activity.header(content, title) }
    fun card(): LinearLayout = activity.card(content)
    fun options(): LinearLayout = activity.optionsCard(content, this)

    fun footer(text: String) {
        val footer = TextView(activity).apply {
            this.text = text
            setTextColor(activity.palette.textTertiary)
            textSize = 13f
            typeface = Fonts.regular(activity)
            setPadding(activity.dp(24f), activity.dp(8f), activity.dp(24f), 0)
        }
        content.addView(footer)
    }
}

/** One drawing pass per group. No spacer views, including when a dependent option disappears. */
@SuppressLint("ViewConstructor")
internal class OptionsCard(activity: ModSettingsActivity, val page: SettingsPage?) : LinearLayout(activity) {
    private val rule = Paint().apply {
        color = activity.palette.hairline
        strokeWidth = maxOf(1f, resources.displayMetrics.density * 0.65f)
    }
    private val start = activity.dp(44f)
    private val end = activity.dp(16f)

    init {
        setWillNotDraw(false)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        var first = true
        for (i in 0 until childCount) {
            val row = getChildAt(i)
            if (row.visibility != VISIBLE) continue
            val y = row.top + rule.strokeWidth / 2f
            if (!first) {
                canvas.drawLine(
                    (if (rtl) end else start).toFloat(), y,
                    (width - if (rtl) start else end).toFloat(), y, rule
                )
            }
            first = false
        }
    }
}

internal fun ModSettingsActivity.header(parent: LinearLayout, title: String) {
    val header = TextView(this).apply {
        text = title
        setTextColor(palette.textSecondary)
        textSize = 13f
        typeface = Fonts.semibold(this@header)
        setPadding(dp(24f), dp(16f), dp(24f), dp(8f))
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    parent.addView(header)
}

internal fun ModSettingsActivity.card(parent: LinearLayout): LinearLayout =
    placeCard(parent, LinearLayout(this))

internal fun ModSettingsActivity.optionsCard(parent: LinearLayout, page: SettingsPage?): LinearLayout =
    placeCard(parent, OptionsCard(this, page))

internal fun ModSettingsActivity.placeCard(parent: LinearLayout, card: LinearLayout): LinearLayout {
    card.orientation = LinearLayout.VERTICAL
    card.background = rounded(palette.card, dp(9f))
    card.clipToOutline = true
    val params = LinearLayout.LayoutParams(-1, -2)
    val sides = dp(8f)
    params.setMargins(sides, 0, sides, 0)
    parent.addView(card, params)
    return card
}

internal fun ModSettingsActivity.row(card: LinearLayout): LinearLayout {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(if (card is OptionsCard) 56f else 53f)
        setPaddingRelative(dp(16f), dp(12f), dp(16f), dp(12f))
        clipToPadding = false
        background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, ColorDrawable(0xFFFFFFFF.toInt()))
        isClickable = true
        isFocusable = true
    }
    card.addView(row, LinearLayout.LayoutParams(-1, -2))
    return row
}

internal fun ModSettingsActivity.subOption(row: View) {
    row.setPaddingRelative(dp(34f), row.paddingTop, row.paddingEnd, row.paddingBottom)
}

internal fun ModSettingsActivity.toggle(card: LinearLayout, title: S, description: S?, key: String): View {
    val row = row(card)
    row.tag = title
    val page = (card as? OptionsCard)?.page
    val name = if (page == null) title else SettingStyle.title(title)
    val hint = if (page == null) description else SettingStyle.hint(title, description)
    val full = description?.let { I18n.get(it) }
    if (page != null) optionIcon(row, title, hint != null)
    val labels = texts(row, I18n.get(name), full)
    if (ModSettingsActivity.BETA_KEYS.contains(key)) chip(labels, I18n.get(S.BETA_LABEL), false)
    if (page != null && full != null) {
        val subtitle = labels.getChildAt(1) as TextView
        val compact = hint?.let { I18n.get(it) }
        if (!TextUtils.equals(compact, full)) {
            page.detail { show ->
                subtitle.text = if (show) full else compact
                subtitle.visibility = if (show || compact != null) View.VISIBLE else View.GONE
                if (compact == null) {
                    val icon = row.getChildAt(0).layoutParams as LinearLayout.LayoutParams
                    icon.gravity = if (show) Gravity.TOP else Gravity.CENTER_VERTICAL
                    icon.topMargin = if (show) dp(1f) else 0
                }
            }
        }
    }
    val toggle = Toggle(this, palette)
    toggle.setChecked(Prefs.on(key), false)
    val params = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10f) }
    row.addView(toggle, params)
    var spoken = I18n.get(title)
    if (full != null) spoken = ModSettingsActivity.spokenSentence(spoken, full)
    if (Prefs.RESTART_KEYS.contains(key)) spoken = ModSettingsActivity.spokenSentence(spoken, I18n.get(S.RESTART_HINT))
    row.contentDescription = spoken
    labels.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    toggle.bind(row)
    row.setOnClickListener(Safe.click("settings") {
        val value = !toggle.checked()
        toggle.setChecked(value, true)
        Prefs.set(key, value)
    })
    return row
}

internal fun ModSettingsActivity.navigation(
    card: LinearLayout, title: S, value: String?, click: View.OnClickListener?
): TextView {
    val row = row(card)
    row.tag = title
    val styled = card is OptionsCard
    if (styled) {
        if (title == S.FEED_LANGUAGES) {
            row.setPaddingRelative(dp(44f), row.paddingTop, row.paddingEnd, row.paddingBottom)
        } else {
            optionIcon(row, title, false)
        }
    }
    texts(row, I18n.get(if (styled) SettingStyle.title(title) else title), null)
    return navigationEnd(row, value, click)
}

internal fun ModSettingsActivity.navigation(
    card: LinearLayout, title: String, value: String?, click: View.OnClickListener?
): TextView {
    val row = row(card)
    texts(row, title, null)
    return navigationEnd(row, value, click)
}

internal fun ModSettingsActivity.navigationEnd(
    row: LinearLayout, value: String?, click: View.OnClickListener?
): TextView {
    val end = TextView(this).apply {
        setTextColor(palette.textSecondary)
        textSize = 15f
        typeface = Fonts.regular(this@navigationEnd)
        maxLines = 2
        gravity = Gravity.END or Gravity.CENTER_VERTICAL
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = minOf(dp(154f), resources.displayMetrics.widthPixels / 3)
        if (value != null) text = value
    }
    val valueParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) }
    row.addView(end, valueParams)
    if (click != null) {
        val side = dp(18f)
        val chevron = ImageView(this).apply {
            setImageDrawable(Glyph(Glyph.Kind.CHEVRON, palette.chevron, side))
        }
        val params = LinearLayout.LayoutParams(side, side).apply { marginStart = dp(4f) }
        row.addView(chevron, params)
        row.setOnClickListener(Safe.click("settings", click))
    } else {
        row.isClickable = false
        row.background = null
    }
    return end
}

internal fun ModSettingsActivity.optionIcon(row: LinearLayout, title: S, alignTitle: Boolean) {
    val side = dp(20f)
    val name = SettingStyle.icon(title)
    val icon = (if (name == null) null else HostIcons.create(this, name, side, palette.icon)) ?: ImageView(this).apply {
        setImageDrawable(Glyph.category(SettingStyle.fallback(title), palette.icon, side))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val params = LinearLayout.LayoutParams(side, side).apply {
        marginEnd = dp(8f)
        if (alignTitle) {
            gravity = Gravity.TOP
            topMargin = dp(1f)
        }
    }
    row.addView(icon, 0, params)
}

internal fun ModSettingsActivity.choice(card: LinearLayout, title: String, selected: Boolean, select: Runnable): View {
    val row = row(card)
    row.minimumHeight = dp(52f)
    texts(row, title, null)
    val check = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.CHECK, palette.accent, dp(22f)))
        visibility = if (selected) View.VISIBLE else View.INVISIBLE
    }
    row.addView(check, LinearLayout.LayoutParams(dp(22f), dp(22f)))
    row.isSelected = selected
    row.setOnClickListener(Safe.click("settings") { view ->
        select.run()
        hideKeyboard(view)
        pop()
    })
    return row
}

internal fun ModSettingsActivity.chip(texts: LinearLayout, label: String, warm: Boolean) {
    val first = texts.getChildAt(0)
    val line: LinearLayout
    if (first is LinearLayout) {
        line = first
    } else {
        texts.removeView(first)
        line = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(first, LinearLayout.LayoutParams(-2, -2, 1f))
        }
        texts.addView(line, 0, LinearLayout.LayoutParams(-2, -2))
    }
    val badge = TextView(this).apply {
        text = label
        textSize = if (warm) 13f else 10.5f
        typeface = Fonts.regular(this@chip)
        setTextColor(if (warm) palette.textTertiary else palette.textSecondary)
        if (!warm) {
            val outline = rounded(0, dp(9f))
            outline.setStroke(maxOf(1, dp(0.75f)), palette.textTertiary)
            background = outline
            setPadding(dp(6f), 0, dp(6f), dp(1f))
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    val params = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) }
    line.addView(badge, params)
}

internal fun ModSettingsActivity.texts(row: LinearLayout, title: String, description: String?): LinearLayout {
    val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val titleView = TextView(this).apply {
        text = title
        setTextColor(palette.textPrimary)
        textSize = 16f
        typeface = Fonts.semibold(this@texts)
    }
    container.addView(titleView)
    if (description != null) {
        val descriptionView = TextView(this).apply {
            text = description
            setTextColor(palette.textSecondary)
            textSize = 13.5f
            setLineSpacing(0f, 1.02f)
            typeface = Fonts.regular(this@texts)
            setPadding(0, dp(2f), 0, 0)
        }
        container.addView(descriptionView)
    }
    container.contentDescription = if (description == null) title else "$title. $description"
    row.addView(container, LinearLayout.LayoutParams(0, -2, 1f))
    return container
}

internal fun ModSettingsActivity.searchBox(parent: LinearLayout): EditText {
    val box = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), 0, dp(12f), 0)
        background = rounded(palette.field, dp(8f))
    }
    val glass = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.SEARCH, palette.textSecondary, dp(18f)))
    }
    box.addView(glass, LinearLayout.LayoutParams(dp(18f), dp(18f)))
    val search = EditText(this).apply {
        background = null
        hint = I18n.get(S.SEARCH_SETTINGS)
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 16f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setPaddingRelative(dp(8f), 0, 0, 0)
        typeface = Fonts.regular(this@searchBox)
    }
    val height = dp(48f)
    box.addView(search, LinearLayout.LayoutParams(0, height, 1f))
    val clear = ImageView(this).apply {
        contentDescription = I18n.get(S.SEARCH_CLEAR)
        setImageDrawable(Glyph(Glyph.Kind.CLOSE, palette.textSecondary, dp(20f)))
        scaleType = ImageView.ScaleType.CENTER
        visibility = View.GONE
        setOnClickListener {
            search.setText("")
            search.requestFocus()
        }
    }
    box.setPaddingRelative(dp(12f), 0, 0, 0)
    box.addView(clear, LinearLayout.LayoutParams(dp(48f), height))
    search.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) {
            clear.visibility = if (s.isEmpty()) View.GONE else View.VISIBLE
        }
    })
    val boxParams = LinearLayout.LayoutParams(-1, height)
    boxParams.setMargins(dp(8f), dp(2f), dp(8f), dp(12f))
    parent.addView(box, boxParams)
    return search
}

internal fun ModSettingsActivity.searchField(page: SettingsPage): EditText {
    val box = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12f), 0, dp(12f), 0)
        background = rounded(palette.field, dp(8f))
    }
    val glass = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.SEARCH, palette.textSecondary, dp(18f)))
    }
    box.addView(glass, LinearLayout.LayoutParams(dp(18f), dp(18f)))
    val search = EditText(this).apply {
        background = null
        hint = I18n.get(S.SEARCH)
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 16f
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setPaddingRelative(dp(8f), 0, 0, 0)
    }
    box.addView(search, LinearLayout.LayoutParams(0, dp(40f), 1f))
    val boxParams = LinearLayout.LayoutParams(-1, dp(40f))
    boxParams.setMargins(dp(16f), dp(8f), dp(16f), dp(12f))
    page.content.addView(box, boxParams)
    return search
}

internal fun ModSettingsActivity.listBackground(label: TextView, first: Boolean, last: Boolean) {
    val shape = (if (first) 1 else 0) or (if (last) 2 else 0)
    if (shape == label.tag) return
    val corner = dp(8f).toFloat()
    val top = if (first) corner else 0f
    val bottom = if (last) corner else 0f
    val fill = rounded(palette.card, 0).apply {
        cornerRadii = floatArrayOf(top, top, top, top, bottom, bottom, bottom, bottom)
    }
    label.background = RippleDrawable(ColorStateList.valueOf(palette.pressed), fill, null)
    label.tag = shape
}

internal fun ModSettingsActivity.rounded(color: Int, radius: Int): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

internal fun ModSettingsActivity.radio(on: Boolean): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(dp(22f), dp(22f))
        if (on) {
            setColor(palette.background)
            setStroke(dp(6.5f), palette.trackOn)
        } else {
            setColor(0)
            setStroke(dp(2f), palette.textTertiary)
        }
    }

internal fun ModSettingsActivity.checkBox(on: Boolean): Drawable {
    val square = GradientDrawable().apply {
        cornerRadius = dp(6f).toFloat()
        setSize(dp(22f), dp(22f))
    }
    if (!on) {
        square.setStroke(dp(2f), palette.textTertiary)
        return square
    }
    square.setColor(palette.accent)
    val check = Glyph(Glyph.Kind.CHECK, palette.background, dp(16f))
    return LayerDrawable(arrayOf(square, check)).apply {
        setLayerInset(1, dp(3f), dp(3f), dp(3f), dp(3f))
    }
}

internal fun ModSettingsActivity.swatch(rgb: Int, size: Int): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0xFF000000.toInt() or rgb)
        setStroke(dp(1f), if (palette.dark) 0x33FFFFFF else 0x22000000)
        setSize(size, size)
        setBounds(0, 0, size, size)
    }

internal fun ModSettingsActivity.wheel(max: Int, value: Int): NumberPicker {
    val twoDigits = NumberFormat.getIntegerInstance(locale).apply {
        minimumIntegerDigits = 2
        isGroupingUsed = false
    }
    return NumberPicker(this).apply {
        minValue = 0
        maxValue = max
        this.value = value
        setFormatter { number -> twoDigits.format(number) }
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        background = rounded(palette.pressed, dp(12f))
        if (Build.VERSION.SDK_INT >= 29) {
            textColor = palette.textPrimary
            selectionDividerHeight = 0
        }
    }
}

internal fun ModSettingsActivity.segmented(
    labels: Array<String>,
    current: IntSupplier,
    pick: IntConsumer
): View {
    val bar = LinearLayout(this).apply {
        setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
        background = rounded(palette.pressed, dp(10f))
    }
    val items = ArrayList<TextView>()
    val render = Runnable {
        val chosen = current.asInt
        for (index in items.indices) {
            val item = items[index]
            val on = index == chosen
            item.background = if (on) rounded(palette.trackOff, dp(8f)) else null
            item.setTextColor(if (on) palette.textPrimary else palette.textSecondary)
            item.typeface = if (on) Fonts.semibold(this) else Fonts.regular(this)
            item.isSelected = on
        }
    }
    for (index in labels.indices) {
        val chosen = index
        val item = TextView(this).apply {
            text = labels[index]
            textSize = 14f
            gravity = Gravity.CENTER
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener(Safe.click("settings") { view ->
                if (!view.isEnabled || current.asInt == chosen) return@click
                view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                pick.accept(chosen)
                render.run()
            })
        }
        bar.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        items.add(item)
    }
    render.run()
    bar.tag = render
    return bar
}

internal fun ModSettingsActivity.sheetHeader(content: LinearLayout, title: String, description: String?) {
    val heading = TextView(this).apply {
        text = title
        setTextColor(palette.textPrimary)
        textSize = 18f
        typeface = Fonts.bold(this@sheetHeader)
        setPadding(dp(18f), 0, dp(18f), if (description == null) dp(8f) else 0)
        if (description == null) gravity = Gravity.CENTER_HORIZONTAL
        if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
    }
    content.addView(heading)
    if (description == null) return
    val line = TextView(this).apply {
        text = description
        setTextColor(palette.textSecondary)
        textSize = 13.5f
        typeface = Fonts.regular(this@sheetHeader)
        setPadding(dp(18f), dp(4f), dp(18f), dp(12f))
    }
    content.addView(line)
}

internal fun ModSettingsActivity.capped(body: View): View {
    val scroll = object : ScrollView(this) {
        override fun onMeasure(width: Int, height: Int) {
            var cap = resources.displayMetrics.heightPixels / 2
            if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) {
                cap = minOf(cap, MeasureSpec.getSize(height))
            }
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST))
        }
    }
    scroll.isVerticalScrollBarEnabled = false
    scroll.overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
    scroll.addView(body, FrameLayout.LayoutParams(-1, -2))
    return scroll
}

internal fun ModSettingsActivity.enable(view: View, on: Boolean) {
    view.isEnabled = on
    if (view is ViewGroup) {
        for (index in 0 until view.childCount) enable(view.getChildAt(index), on)
    }
}

internal fun ModSettingsActivity.buildRestartBar(): View {
    val bar = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
    }
    val inner = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16f), dp(8f), dp(8f), dp(8f))
        background = rounded(palette.textPrimary, dp(12f))
    }
    val hint = TextView(this).apply {
        text = I18n.get(S.RESTART_HINT)
        setTextColor(ModSettingsActivity.blend(palette.background, palette.textPrimary, 0.35f))
        textSize = 13.5f
        typeface = Fonts.regular(this@buildRestartBar)
    }
    inner.addView(hint, LinearLayout.LayoutParams(0, -2, 1f))
    val button = TextView(this).apply {
        text = I18n.get(S.RESTART)
        setTextColor(palette.background)
        textSize = 15f
        typeface = Fonts.semibold(this@buildRestartBar)
        gravity = Gravity.CENTER
        setPadding(dp(14f), 0, dp(14f), 0)
        minHeight = dp(40f)
        background = RippleDrawable(
            ColorStateList.valueOf(if (palette.dark) 0x22000000 else 0x33FFFFFF),
            null,
            rounded(0xFFFFFFFF.toInt(), dp(10f))
        )
        setOnClickListener(Safe.click("settings") { AppRestart.restart(this@buildRestartBar) })
    }
    val buttonParams = LinearLayout.LayoutParams(-2, dp(40f)).apply { marginStart = dp(12f) }
    inner.addView(button, buttonParams)
    bar.addView(inner, LinearLayout.LayoutParams(-1, -2))
    return bar
}

internal fun ModSettingsActivity.toast(message: S) {
    Toast.makeText(this, I18n.get(message), Toast.LENGTH_SHORT).show()
}

internal fun ModSettingsActivity.hideKeyboard(view: View) {
    getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0)
}

internal fun ModSettingsActivity.dp(value: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).roundToInt()
