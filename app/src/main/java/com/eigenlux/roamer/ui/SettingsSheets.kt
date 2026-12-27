package com.eigenlux.roamer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import android.os.Build
import android.os.Environment
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.eigenlux.roamer.core.BugReport
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.feed.CommentTranslatePolicy
import com.eigenlux.roamer.feed.RepostCleaner
import com.eigenlux.roamer.media.DownloadFormat
import com.eigenlux.roamer.media.DownloadName
import com.eigenlux.roamer.media.HdUpload
import com.eigenlux.roamer.media.MediaDownload
import com.eigenlux.roamer.playback.PlaybackQuality
import com.eigenlux.roamer.playback.PlaybackSpeed
import com.eigenlux.roamer.playback.RefreshRate
import com.eigenlux.roamer.playback.SpeedInput
import java.util.ArrayList
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.IntConsumer
import java.util.function.IntFunction

private const val REPORT_FILE = "TiktokPatchXposed-report.txt"
private val QUALITY_NAMES = arrayOf(S.QUALITY_AUTO, S.QUALITY_BEST, S.QUALITY_SAVER)
private val PLACE_NAMES = arrayOf(S.DL_PLACE_BY_TYPE, S.DL_PLACE_DOWNLOAD, S.DL_PLACE_DCIM)

// ---- bottom sheet ----------------------------------------------------------------------

internal fun ModSettingsActivity.openSheet(content: View) {
    val replacing = sheet != null
    if (replacing) {
        stopSheetWork()
        sheet?.let { root.removeView(it) }
        sheet = null
    }
    val layer = FrameLayout(this)
    val dim = View(this).apply { setBackgroundColor(0x99000000.toInt()) }
    layer.addView(dim, FrameLayout.LayoutParams(-1, -1))
    val panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        val radius = dp(24f).toFloat()
        background = GradientDrawable().apply {
            setColor(palette.card)
            cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        }
        isClickable = true
        setPadding(0, dp(10f), 0, dp(12f) + bottomInset)
    }
    val grab = View(this).apply {
        background = rounded(palette.textTertiary, dp(2f))
        alpha = 0.6f
    }
    val grabParams = LinearLayout.LayoutParams(dp(36f), dp(4f)).apply {
        gravity = Gravity.CENTER_HORIZONTAL
        bottomMargin = dp(10f)
    }
    panel.addView(grab, grabParams)
    panel.addView(content)
    layer.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
    dim.setOnClickListener(Safe.click("settings") { closeSheet() })
    root.addView(layer, FrameLayout.LayoutParams(-1, -1))
    sheet = layer
    if (!replacing && ModSettingsActivity.motion()) {
        dim.alpha = 0f
        dim.animate().alpha(1f).setDuration(220).setInterpolator(ModSettingsActivity.EASE).start()
        panel.visibility = View.INVISIBLE
        panel.post {
            panel.translationY = panel.height.toFloat()
            panel.visibility = View.VISIBLE
            panel.animate().translationY(0f).setDuration(280).setInterpolator(ModSettingsActivity.OPEN).start()
        }
    }
    if (Build.VERSION.SDK_INT >= 33 && sheetBack == null) {
        val callback = OnBackInvokedCallback { closeSheet() }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        sheetBack = callback
    }
}

internal fun ModSettingsActivity.closeSheet() {
    stopSheetWork()
    val layer = sheet ?: return
    if (layer.findFocus() is EditText) hideKeyboard(layer)
    sheet = null
    fontChanged = null
    if (Build.VERSION.SDK_INT >= 33 && sheetBack != null) {
        onBackInvokedDispatcher.unregisterOnBackInvokedCallback(sheetBack as OnBackInvokedCallback)
        sheetBack = null
    }
    val dim = layer.getChildAt(0)
    val panel = layer.getChildAt(1)
    if (!ModSettingsActivity.motion()) {
        root.removeView(layer)
        return
    }
    dim.animate().alpha(0f).setDuration(180).setInterpolator(ModSettingsActivity.EASE).start()
    panel.animate().translationY(panel.height.toFloat()).setDuration(200).setInterpolator(ModSettingsActivity.EASE)
        .withEndAction { root.removeView(layer) }.start()
}

// ---- common sheets ---------------------------------------------------------------------

internal fun ModSettingsActivity.purgeSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val info = row(content).apply {
        isClickable = false
        background = null
    }
    val status = texts(info, I18n.get(S.REPOST_PURGE), I18n.get(S.REPOST_PURGE_COUNTING)).getChildAt(1) as TextView
    val remove = row(content).apply {
        texts(this, I18n.get(S.REPOST_PURGE), null)
        visibility = View.GONE
    }
    val cancel = row(content)
    texts(cancel, getString(android.R.string.cancel), null)
    cancel.setOnClickListener(Safe.click("settings") { closeSheet() })
    val app = applicationContext
    val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "tpx-reposts") }
    sheetCleanup = Runnable { worker.shutdownNow() }
    val update = Consumer<Runnable> { task ->
        runOnUiThread(Safe.run("repost progress") {
            if (!worker.isShutdown && !isFinishing && !isDestroyed && content.isAttachedToWindow) task.run()
        })
    }
    worker.execute(Safe.run("repost count") {
        val batch = try {
            RepostCleaner.list(
                app,
                BooleanSupplier { !worker.isShutdown },
                IntConsumer { count ->
                    update.accept {
                        status.text = String.format(locale, I18n.get(S.REPOST_PURGE_FOUND), count)
                    }
                }
            )
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return@run
        } catch (error: Exception) {
            val message = if (error is RepostCleaner.AccountChanged) S.REPOST_ACCOUNT_CHANGED else S.REPOST_PURGE_INCOMPLETE
            update.accept { status.text = I18n.get(message) }
            return@run
        }
        update.accept {
            val total = batch.items.size
            if (total == 0) {
                status.text = I18n.get(S.REPOST_PURGE_NONE)
                return@accept
            }
            status.text = String.format(locale, I18n.get(S.REPOST_PURGE_CONFIRM), total)
            remove.visibility = View.VISIBLE
            remove.setOnClickListener(Safe.click("confirm repost removal") {
                if (worker.isShutdown || !remove.isShown || !remove.isEnabled) return@click
                remove.isEnabled = false
                remove.visibility = View.GONE
                status.text = String.format(locale, I18n.get(S.REPOST_PURGE_PROGRESS), 0, total)
                worker.execute(Safe.run("repost removal") {
                    val completed = intArrayOf(0)
                    val progress = object : RepostCleaner.Progress {
                        override fun wanted(): Boolean = !worker.isShutdown
                        override fun removed(done: Int) {
                            completed[0] = done
                            update.accept {
                                status.text = String.format(locale, I18n.get(S.REPOST_PURGE_PROGRESS), done, total)
                            }
                        }
                    }
                    try {
                        val done = RepostCleaner.remove(app, batch, progress)
                        update.accept {
                            status.text = String.format(
                                locale,
                                I18n.get(if (done == total) S.REPOST_PURGE_PROGRESS else S.REPOST_PURGE_STOPPED),
                                done, total
                            )
                        }
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    } catch (_: RepostCleaner.AccountChanged) {
                        update.accept { status.text = I18n.get(S.REPOST_ACCOUNT_CHANGED) }
                    } catch (_: Exception) {
                        update.accept {
                            status.text = String.format(locale, I18n.get(S.REPOST_PURGE_STOPPED), completed[0])
                        }
                    }
                })
            })
        }
    })
    return content
}

internal fun ModSettingsActivity.resetSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val info = row(content).apply {
        isClickable = false
        background = null
    }
    texts(info, I18n.get(S.RESET_CONFIRM), I18n.get(S.RESET_CONFIRM_TEXT))
    val reset = row(content)
    texts(reset, I18n.get(S.RESET_ALL), null)
    reset.setOnClickListener(Safe.click("settings") {
        closeSheet()
        lastImport = null
        Prefs.reset()
        Toast.makeText(this, I18n.get(S.RESET_DONE), Toast.LENGTH_SHORT).show()
    })
    val cancel = row(content)
    texts(cancel, getString(android.R.string.cancel), null)
    cancel.setOnClickListener(Safe.click("settings") { closeSheet() })
    return content
}

internal fun ModSettingsActivity.reportSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val save = row(content)
    texts(save, I18n.get(S.BACKUP_SAVE_FILE), REPORT_FILE)
    save.setOnClickListener(Safe.click("settings") {
        closeSheet()
        val create = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, REPORT_FILE)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(create, ModSettingsActivity.SAVE_REPORT)
        } catch (_: RuntimeException) {
            copyReport()
        }
    })
    val copy = row(content)
    texts(copy, I18n.get(S.BACKUP_COPY), null)
    copy.setOnClickListener(Safe.click("settings") {
        closeSheet()
        copyReport()
    })
    return content
}

internal fun ModSettingsActivity.copyReport() {
    Thread(Safe.run("settings") {
        val text = BugReport.build(this)
        runOnUiThread {
            val clipboard = getSystemService(ClipboardManager::class.java)
            var done = false
            try {
                if (clipboard != null) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("TiktokPatchXposed", text))
                    done = true
                }
            } catch (_: RuntimeException) {
            }
            Toast.makeText(this, I18n.get(if (done) S.REPORT_COPIED else S.COPY_FAILED), Toast.LENGTH_SHORT).show()
        }
    }, "tpx-report").start()
}

// ---- double tap & account actions ------------------------------------------------------

internal fun doubleTapLabel(action: String): S = when (action) {
    "comments" -> S.DOUBLE_TAP_COMMENTS
    "like" -> S.DOUBLE_TAP_LIKE
    else -> S.DOUBLE_TAP_NONE
}

internal fun ModSettingsActivity.doubleTapRow(card: LinearLayout): TextView {
    val value = navigation(card, S.DOUBLE_TAP_ACTION, I18n.get(doubleTapLabel(Prefs.doubleTapAction()))) { view ->
        hideKeyboard(view)
        openSheet(doubleTapSheet(view as LinearLayout))
    }
    value.tag = Prefs.DOUBLE_TAP_ACTION
    value.isSingleLine = false
    value.maxLines = 2
    value.setHorizontallyScrolling(false)
    value.maxWidth = minOf(dp(154f), resources.displayMetrics.widthPixels / 3)
    (value.parent as View).tag = S.DOUBLE_TAP_ACTION
    return value
}

internal fun ModSettingsActivity.doubleTapSheet(anchor: LinearLayout): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sheetHeader(content, I18n.get(S.DOUBLE_TAP_ACTION), I18n.get(S.DOUBLE_TAP_HINT))
    val current = Prefs.doubleTapAction()
    for (action in arrayOf("like", "comments", "none")) {
        val selected = action == current
        val label = I18n.get(doubleTapLabel(action))
        val option = row(content)
        texts(option, label, null)
        option.tag = doubleTapLabel(action)
        option.isSelected = selected
        option.contentDescription = label
        option.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(view: View, node: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(view, node)
                node.className = "android.widget.RadioButton"
                node.isCheckable = true
                node.isChecked = selected
            }
        }
        val mark = ImageView(this).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setImageDrawable(radio(selected))
        }
        option.addView(mark, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        option.setOnClickListener(Safe.click("double tap choice") { view ->
            if (sheet == null || !anchor.isAttachedToWindow) return@click
            if (action != Prefs.doubleTapAction()) {
                Prefs.setDoubleTapAction(action)
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            anchor.findViewWithTag<TextView>(Prefs.DOUBLE_TAP_ACTION)?.text = label
            closeSheet()
        })
    }
    return capped(content)
}

internal fun ModSettingsActivity.accountActions(page: SettingsPage) {
    page.content.addView(View(this), LinearLayout.LayoutParams(-1, dp(12f)))
    val remove = row(page.options())
    optionIcon(remove, S.REPOST_PURGE, false)
    remove.tag = S.REPOST_PURGE
    val labels = texts(remove, I18n.get(S.REPOST_PURGE), I18n.get(S.REPOST_PURGE_HINT))
    (labels.getChildAt(0) as TextView).setTextColor(palette.accent)
    val arrow = ImageView(this).apply {
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setImageDrawable(Glyph(Glyph.Kind.CHEVRON, palette.chevron, dp(18f)))
    }
    val params = LinearLayout.LayoutParams(dp(18f), dp(18f)).apply { marginStart = dp(10f) }
    remove.addView(arrow, params)
    remove.setOnClickListener(Safe.click("count reposts") {
        if (sheet == null && pages.peek() == page.root) openSheet(purgeSheet())
    })
}

// ---- opacity & accent color ------------------------------------------------------------

internal fun ModSettingsActivity.opacityRow(page: SettingsPage) {
    page.section(I18n.get(S.OVERLAY_OPACITY))
    val card = page.card()
    val row = row(card).apply {
        tag = S.OVERLAY_OPACITY
        background = null
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START
    }
    val value = TextView(this).apply {
        setTextColor(palette.textPrimary)
        textSize = 17f
        typeface = Fonts.semibold(this@opacityRow)
    }
    row.addView(value)
    val slider = SeekBar(this).apply { max = 90 }
    val current = Prefs.number(Prefs.OVERLAY_OPACITY)
    val percent = if (current <= 0) 100 else maxOf(10, minOf(100, current.toInt()))
    slider.progress = percent - 10
    slider.progressTintList = android.content.res.ColorStateList.valueOf(palette.trackOn)
    slider.thumbTintList = android.content.res.ColorStateList.valueOf(palette.trackOn)
    val percentFormat = java.text.NumberFormat.getPercentInstance(locale)
    value.text = percentFormat.format(percent / 100.0)
    slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(bar: SeekBar, progress: Int, user: Boolean) {
            value.text = percentFormat.format((progress + 10) / 100.0)
        }
        override fun onStartTrackingTouch(bar: SeekBar) {}
        override fun onStopTrackingTouch(bar: SeekBar) {
            Prefs.setNumber(Prefs.OVERLAY_OPACITY, (bar.progress + 10).toLong())
        }
    })
    val params = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8f) }
    row.addView(slider, params)
    page.footer(I18n.get(S.OVERLAY_OPACITY_DESC))
}

internal fun ModSettingsActivity.colorPage(): View {
    val page = SettingsPage(this, I18n.get(S.ACCENT_PICK))
    val current = Prefs.number(Prefs.ACCENT_COLOR).toInt() and 0xFFFFFF

    val sampleCard = page.card()
    val sampleRow = row(sampleCard).apply { background = null }
    texts(sampleRow, I18n.get(S.ACCENT_SAMPLE), null)
    val sample = TextView(this).apply {
        typeface = Fonts.semibold(this@colorPage)
        textSize = 17f
        text = I18n.get(S.ACCENT_SHORT)
        setTextColor(0xFF000000.toInt() or current)
    }
    sampleRow.addView(sample, LinearLayout.LayoutParams(-2, -2))

    page.content.addView(View(this), LinearLayout.LayoutParams(-1, dp(12f)))
    val panelCard = page.card()
    val panel = ColorPanel(this).apply { setColor(current) }
    val panelParams = LinearLayout.LayoutParams(-1, -2)
    panelParams.setMargins(dp(8f), dp(10f), dp(8f), dp(4f))
    panelCard.addView(panel, panelParams)

    page.section(I18n.get(S.ACCENT_HEX))
    val hexCard = page.card()
    val row = row(hexCard).apply { background = null }
    val preview = ImageView(this)
    val chip = swatch(current, dp(26f))
    preview.setImageDrawable(chip)
    val previewParams = LinearLayout.LayoutParams(dp(26f), dp(26f)).apply { marginEnd = dp(12f) }
    row.addView(preview, previewParams)
    val hex = EditText(this).apply {
        background = null
        setPadding(0, 0, 0, 0)
        setText(String.format(Locale.ROOT, "#%06X", current))
        hint = I18n.get(S.ACCENT_HEX)
        setTextColor(palette.textPrimary)
        textSize = 17f
        typeface = Fonts.semibold(this@colorPage)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        filters = arrayOf(InputFilter.LengthFilter(7))
        imeOptions = EditorInfo.IME_ACTION_DONE
    }
    row.addView(hex, LinearLayout.LayoutParams(0, -2, 1f))
    val typing = booleanArrayOf(false)
    val show = IntConsumer { rgb ->
        chip.setColor(0xFF000000.toInt() or rgb)
        sample.setTextColor(0xFF000000.toInt() or rgb)
    }
    panel.setListener { rgb, done ->
        show.accept(rgb)
        typing[0] = true
        hex.setText(String.format(Locale.ROOT, "#%06X", rgb))
        typing[0] = false
        if (done) {
            Prefs.setNumber(Prefs.ACCENT_COLOR, rgb.toLong())
            panel.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    hex.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) {
            if (typing[0]) return
            val rgb = parseHex(s.toString()) ?: return
            show.accept(rgb)
            panel.setColor(rgb)
        }
    })
    hex.setOnEditorActionListener { view, _, _ ->
        val rgb = parseHex(hex.text.toString())
        if (rgb != null) {
            Prefs.setNumber(Prefs.ACCENT_COLOR, rgb.toLong())
            hideKeyboard(view)
            pop()
        }
        true
    }
    page.footer(I18n.get(S.ACCENT_FOOTER))
    return page.root
}

private fun parseHex(value: String): Int? {
    val hex = value.trim().replace("#", "")
    if (!hex.matches(Regex("[0-9a-fA-F]{6}"))) return null
    return hex.toInt(16)
}

// ---- font ------------------------------------------------------------------------------

internal fun ModSettingsActivity.fontLabel(): String {
    if (!Prefs.on(Prefs.FONT)) return I18n.get(S.FONT_TIKTOK)
    if (FontSwap.SOURCE_FILE != Prefs.text(Prefs.FONT_SOURCE)) return I18n.get(S.FONT_SYSTEM)
    val name = Prefs.text(Prefs.FONT_FILE)
    val dot = name.lastIndexOf('.')
    return if (dot > 0) name.substring(0, dot) else name
}

private fun ModSettingsActivity.fontPreview(choice: Int): Typeface {
    if (choice == 1) return Typeface.create("sans-serif", Typeface.NORMAL)
    if (choice == 2) {
        val file = FontSwap.file(this)
        if (file.isFile) {
            return try {
                Typeface.createFromFile(file)
            } catch (_: RuntimeException) {
                Fonts.regular(this)
            }
        }
    }
    return Fonts.regular(this)
}

private fun fontChoice(): Int {
    if (!Prefs.on(Prefs.FONT)) return 0
    return if (FontSwap.SOURCE_FILE == Prefs.text(Prefs.FONT_SOURCE)) 2 else 1
}

internal fun ModSettingsActivity.fontSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val sample = TextView(this).apply {
        text = I18n.get(S.FONT_SAMPLE)
        setTextColor(palette.textPrimary)
        textSize = 22f
        setPadding(dp(18f), dp(6f), dp(18f), dp(14f))
    }
    content.addView(sample)
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    content.addView(list)
    val hasFile = FontSwap.file(this).isFile && Prefs.text(Prefs.FONT_FILE).isNotEmpty()
    val titles = arrayOf(S.FONT_TIKTOK, S.FONT_SYSTEM, S.FONT_FROM_FILE)
    val marks = ArrayList<ImageView>()
    val render = arrayOfNulls<Runnable>(1)
    render[0] = Runnable {
        val chosen = fontChoice()
        sample.typeface = fontPreview(chosen)
        for (index in marks.indices) marks[index].setImageDrawable(radio(index == chosen))
    }
    for (index in titles.indices) {
        val choice = index
        val row = row(list)
        val detail = if (choice == 2) {
            if (hasFile) "${Prefs.text(Prefs.FONT_FILE)} · ${I18n.get(S.FONT_CHANGE)}" else I18n.get(S.FONT_PICK)
        } else null
        val labels = texts(row, I18n.get(titles[index]), detail)
        val mark = ImageView(this)
        row.addView(mark, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        marks.add(mark)
        if (choice == 2 && labels.childCount > 1) {
            labels.getChildAt(labels.childCount - 1).setOnClickListener(Safe.click("settings") { pickFont() })
        }
        row.setOnClickListener(Safe.click("settings") {
            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (choice == 2 && !(FontSwap.file(this).isFile && Prefs.text(Prefs.FONT_FILE).isNotEmpty())) {
                pickFont()
                return@click
            }
            Prefs.set(Prefs.FONT, choice != 0)
            if (choice != 0) Prefs.setText(Prefs.FONT_SOURCE, if (choice == 2) FontSwap.SOURCE_FILE else FontSwap.SOURCE_SYSTEM)
            render[0]?.run()
        })
    }
    render[0]?.run()
    fontChanged = Runnable {
        if (sheet == null) return@Runnable
        openSheet(fontSheet())
    }
    return content
}

private fun ModSettingsActivity.pickFont() {
    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").apply {
        putExtra(
            Intent.EXTRA_MIME_TYPES,
            arrayOf(
                "font/ttf", "font/otf", "font/sfnt", "font/collection",
                "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/octet-stream"
            )
        )
    }
    try {
        @Suppress("DEPRECATION")
        startActivityForResult(pick, ModSettingsActivity.PICK_FONT)
    } catch (_: RuntimeException) {
        Toast.makeText(this, I18n.get(S.FONT_FAILED), Toast.LENGTH_SHORT).show()
    }
}

// ---- refresh rate, quality, speed, bitrate ---------------------------------------------

internal fun ModSettingsActivity.refreshLabel(): String {
    val rate = Prefs.number(Prefs.REFRESH_RATE)
    return if (rate <= 0) I18n.get(S.FONT_TIKTOK) else String.format(locale, I18n.get(S.REFRESH_HZ), rate)
}

internal fun ModSettingsActivity.refreshSheet(): View {
    val choices = ArrayList<Int>().apply {
        add(0)
        addAll(RefreshRate.rates(this@refreshSheet))
    }
    return choiceSheet(
        Prefs.REFRESH_RATE,
        choices,
        { hz -> if (hz == 0) I18n.get(S.FONT_TIKTOK) else String.format(locale, I18n.get(S.REFRESH_HZ), hz) },
        S.REFRESH_FOOTER
    ) { window.attributes = window.attributes }
}

internal fun ModSettingsActivity.qualityLabel(key: String): String {
    val mode = Prefs.number(key)
    return I18n.get(QUALITY_NAMES[if (mode >= 0 && mode < QUALITY_NAMES.size) mode.toInt() else 0])
}

internal fun ModSettingsActivity.qualitySheet(key: String): View {
    val choices = listOf(PlaybackQuality.AUTO, PlaybackQuality.BEST, PlaybackQuality.SAVER)
    return choiceSheet(key, choices, { mode -> I18n.get(QUALITY_NAMES[mode]) }, S.QUALITY_FOOTER, null)
}

internal fun ModSettingsActivity.holdSpeedLabel(value: Int): String =
    if (value == 0) "${SpeedInput.label(2f, locale)} · TikTok" else SpeedInput.label(value / 100f, locale)

internal fun ModSettingsActivity.bitrateLabel(): String {
    val mbps = Prefs.number(Prefs.HD_BITRATE)
    return if (mbps <= 0) I18n.get(S.FONT_TIKTOK) else String.format(locale, I18n.get(S.HD_MBPS), mbps)
}

internal fun ModSettingsActivity.bitrateSheet(): View {
    val choices = HdUpload.CHOICES.toList()
    return choiceSheet(
        Prefs.HD_BITRATE,
        choices,
        { mbps -> if (mbps == 0) I18n.get(S.FONT_TIKTOK) else String.format(locale, I18n.get(S.HD_MBPS), mbps) },
        S.HD_BITRATE_DESC,
        null
    )
}

internal fun ModSettingsActivity.choiceSheet(
    key: String,
    choices: List<Int>,
    label: IntFunction<String>,
    note: S,
    picked: Runnable?
): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val marks = ArrayList<ImageView>()
    val render = Runnable {
        val chosen = Prefs.number(key)
        for (index in marks.indices) marks[index].setImageDrawable(radio(choices[index].toLong() == chosen))
    }
    for (value in choices) {
        val row = row(content)
        val caption = label.apply(value)
        val labels = texts(row, caption, null)
        labels.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        row.contentDescription = caption
        row.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(v: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(v, info)
                info.className = "android.widget.RadioButton"
                info.isCheckable = true
                info.isChecked = Prefs.number(key) == value.toLong()
            }
        }
        val mark = ImageView(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        row.addView(mark, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        marks.add(mark)
        row.setOnClickListener(Safe.click("settings") {
            row.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            Prefs.setNumber(key, value.toLong())
            picked?.run()
            render.run()
        })
    }
    val footer = TextView(this).apply {
        text = I18n.get(note)
        setTextColor(palette.textTertiary)
        textSize = 13f
        typeface = Fonts.regular(this@choiceSheet)
        setPadding(dp(18f), dp(8f), dp(18f), dp(6f))
    }
    content.addView(footer)
    render.run()
    return content
}

internal fun ModSettingsActivity.speedsLabel(stored: String): String {
    if (stored.trim().isEmpty()) return I18n.get(S.SPEEDS_TIKTOK)
    return String.format(locale, I18n.get(S.SPEED_SELECTED), PlaybackSpeed.parseSpeeds(stored).size)
}

// ---- hide / save / exclude / filter / age pages ----------------------------------------

internal fun ModSettingsActivity.hidePage(): View {
    val page = SettingsPage(this, I18n.get(S.HIDE_PARTS))
    val card = page.card()
    val keys = arrayOf(Prefs.HIDE_BUTTONS, Prefs.HIDE_MUSIC, Prefs.HIDE_CAPTION, Prefs.HIDE_TAKO)
    val titles = arrayOf(S.HIDE_BUTTONS, S.HIDE_MUSIC, S.HIDE_CAPTION, S.HIDE_TAKO)
    val descriptions = arrayOf(S.HIDE_BUTTONS_DESC, null, null, S.HIDE_TAKO_DESC)
    for (index in keys.indices) toggle(card, titles[index], descriptions[index], keys[index])
    page.footer(I18n.get(S.HIDE_PARTS_FOOTER))
    return page.root
}

internal fun ModSettingsActivity.placeLabel(): String {
    val place = Prefs.number(Prefs.DOWNLOAD_PLACE)
    val base = when (place.toInt()) {
        MediaDownload.PLACE_DOWNLOAD -> Environment.DIRECTORY_DOWNLOADS
        MediaDownload.PLACE_DCIM -> Environment.DIRECTORY_DCIM
        else -> Environment.DIRECTORY_MOVIES
    }
    val folder = Prefs.text(Prefs.DOWNLOAD_FOLDER).trim()
    return "$base/${folder.ifEmpty { DownloadName.DEFAULT_FOLDER }}"
}

internal fun ModSettingsActivity.savePage(): View {
    val page = SettingsPage(this, I18n.get(S.DL_PLACE))
    val example = TextView(this)
    val preview = Safe.run("settings") {
        val now = System.currentTimeMillis()
        val sample = DownloadName.Info("tiktok", "TikTok", "7412345678901234567", now)
        val name = DownloadName.file(
            Prefs.text(Prefs.DOWNLOAD_NAME), sample, DownloadFormat.Kind.VIDEO, "1080p",
            1, 1, "${now}_1a2b3c4d", "mp4", now, TimeZone.getDefault()
        )
        val path = MediaDownload.target(DownloadFormat.Kind.VIDEO, sample, now).path
        example.text = String.format(locale, I18n.get(S.DL_EXAMPLE), "$path/$name")
    }
    page.section(I18n.get(S.DL_PLACE_WHERE))
    val places = listOf(MediaDownload.PLACE_BY_TYPE, MediaDownload.PLACE_DOWNLOAD, MediaDownload.PLACE_DCIM)
    page.card().addView(choiceSheet(Prefs.DOWNLOAD_PLACE, places, { place -> I18n.get(PLACE_NAMES[place]) }, S.DL_PLACE_FOOTER, preview))
    page.section(I18n.get(S.DL_FOLDER))
    val folder = textField(page.card(), Prefs.DOWNLOAD_FOLDER, DownloadName.DEFAULT_FOLDER, preview)
    page.footer(I18n.get(S.DL_FOLDER_FOOTER))
    page.section(I18n.get(S.DL_NAME))
    val name = textField(page.card(), Prefs.DOWNLOAD_NAME, "TikTok_{id}_…", preview)
    page.footer(I18n.get(S.DL_NAME_FOOTER))
    example.setTextColor(palette.textSecondary)
    example.textSize = 13f
    example.typeface = Fonts.regular(this)
    example.setTextIsSelectable(true)
    example.setPadding(dp(24f), dp(14f), dp(24f), 0)
    page.content.addView(example)
    for (field in arrayOf(folder, name)) {
        field.isSingleLine = true
        field.minLines = 1
    }
    preview.run()
    return page.root
}

internal fun ModSettingsActivity.excludePage(): View {
    val page = SettingsPage(this, I18n.get(S.TRANSLATE_CODES))
    val field = textField(page.card(), Prefs.TRANSLATE_EXCLUDE, I18n.get(S.TRANSLATE_EXCLUDE_HINT))
    val summary = TextView(this).apply {
        typeface = Fonts.regular(this@excludePage)
        textSize = 14f
        setTextColor(palette.textSecondary)
        setPaddingRelative(dp(24f), dp(10f), dp(24f), 0)
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    page.content.addView(summary)
    val explain = Runnable {
        val input = field.text.toString()
        val unknown = CommentTranslatePolicy.invalidCodes(input)
        val labels = CommentTranslatePolicy.languageNames(input, I18n.labelLocale())
        val warning = if (unknown.isEmpty()) "" else String.format(locale, I18n.get(S.TRANSLATE_INVALID_CODES), unknown)
        summary.text = when {
            labels.isEmpty() -> warning
            warning.isEmpty() -> labels
            else -> "$labels\n$warning"
        }
        summary.visibility = if (summary.length() == 0) View.GONE else View.VISIBLE
    }
    field.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) {
            field.removeCallbacks(explain)
            field.postDelayed(explain, 240)
        }
    })
    explain.run()
    page.footer(I18n.get(S.TRANSLATE_EXCLUDE_INFO))
    return page.root
}

internal fun ModSettingsActivity.filterPage(): View {
    val page = SettingsPage(this, I18n.get(S.CUSTOM_FILTER))
    page.section(I18n.get(S.FILTER_WORDS))
    textField(page.card(), Prefs.FILTER_WORDS, I18n.get(S.FILTER_WORDS_HINT))
    page.section(I18n.get(S.FILTER_AUTHORS))
    textField(page.card(), Prefs.FILTER_AUTHORS, I18n.get(S.FILTER_AUTHORS_HINT))
    page.section(I18n.get(S.FILTER_COUNTRIES_SECTION))
    val count = navigation(page.card(), I18n.get(S.FILTER_COUNTRIES), null) { push(countriesPage(), true) }
    val flags = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    val countryRow = count.parent as LinearLayout
    countryRow.addView(flags, countryRow.indexOfChild(count), LinearLayout.LayoutParams(-2, -2))
    val sync = Runnable { showHiddenCountries(flags, count) }
    sync.run()
    page.root.tag = sync
    page.footer(I18n.get(S.FILTER_COUNTRIES_FOOTER))
    page.section(I18n.get(S.FILTER_MIN))
    val minimum = page.card()
    numberRow(minimum, I18n.get(S.FILTER_MIN_LIKES), Prefs.FILTER_MIN_LIKES)
    numberRow(minimum, I18n.get(S.FILTER_MIN_VIEWS), Prefs.FILTER_MIN_VIEWS)
    page.footer(I18n.get(S.FILTER_FOOTER))
    return page.root
}

internal fun ModSettingsActivity.textField(
    card: LinearLayout, key: String, hint: String, afterSave: Runnable? = null
): EditText {
    val field = EditText(this).apply {
        background = null
        setText(Prefs.text(key))
        this.hint = hint
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 16f
        typeface = Fonts.regular(this@textField)
        gravity = Gravity.TOP or Gravity.START
        minLines = 2
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
    }
    saveAfterTyping(field) {
        Prefs.setText(key, field.text.toString())
        afterSave?.run()
    }
    card.addView(field, LinearLayout.LayoutParams(-1, -2))
    return field
}

internal fun ModSettingsActivity.saveAfterTyping(field: EditText, save: Runnable) {
    val writer = Safe.run("save settings field", save)
    field.addTextChangedListener(object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable) { edits.changed(writer) }
    })
    field.setOnFocusChangeListener { _, focused -> if (!focused) edits.flush() }
}

internal fun ModSettingsActivity.numberRow(card: LinearLayout, title: String, key: String) {
    val row = row(card).apply { background = null }
    texts(row, title, null)
    val field = EditText(this).apply {
        background = rounded(palette.field, dp(10f))
        val value = Prefs.number(key)
        if (value > 0) setText(value.toString())
        hint = "0"
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 16f
        gravity = Gravity.CENTER
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(10))
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        minWidth = dp(96f)
    }
    saveAfterTyping(field) {
        val parsed = try {
            if (field.length() == 0) 0L else field.text.toString().toLong()
        } catch (_: NumberFormatException) {
            0L
        }
        Prefs.setNumber(key, parsed)
    }
    val params = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12f) }
    row.addView(field, params)
    row.setOnClickListener(Safe.click("settings") { field.requestFocus() })
}

internal fun ModSettingsActivity.agePage(): View {
    val page = SettingsPage(this, I18n.get(S.OLD_AGE))
    val presets = page.card()
    val days = Prefs.oldVideoDays()
    val hours = Prefs.oldVideoHours()
    var custom = true
    for (preset in ModSettingsActivity.AGE_HOUR_PRESETS) {
        if (preset == hours) custom = false
        choice(presets, ageUnit(preset, true), preset == hours) { Prefs.setOldVideoHours(preset) }
    }
    for (index in ModSettingsActivity.AGE_DAYS.indices) {
        val preset = ModSettingsActivity.AGE_DAYS[index]
        val chosen = hours == 0 && preset == days
        if (chosen) custom = false
        choice(presets, I18n.get(ModSettingsActivity.AGE_NAMES[index]), chosen) { Prefs.setOldVideoDays(preset) }
    }
    page.section(I18n.get(S.AGE_CUSTOM))
    val card = page.card()
    ageField(card, S.AGE_DAYS_HINT, if (custom && hours == 0) days else 0, IntConsumer { Prefs.setOldVideoDays(it) })
    ageField(card, S.AGE_HOURS_HINT, if (custom && hours > 0) hours else 0, IntConsumer { Prefs.setOldVideoHours(it) })
    return page.root
}

private fun ModSettingsActivity.ageField(card: LinearLayout, hint: S, value: Int, save: IntConsumer) {
    val row = row(card).apply { background = null }
    val field = EditText(this).apply {
        background = null
        setPadding(0, 0, 0, 0)
        this.hint = I18n.get(hint)
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 17f
        typeface = Fonts.semibold(this@ageField)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_NUMBER
        filters = arrayOf(InputFilter.LengthFilter(4))
        imeOptions = EditorInfo.IME_ACTION_DONE
        if (value > 0) setText(value.toString())
    }
    row.addView(field, LinearLayout.LayoutParams(0, -2, 1f))
    val check = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.CHECK, palette.accent, dp(22f)))
        visibility = if (value > 0) View.VISIBLE else View.INVISIBLE
    }
    row.addView(check, LinearLayout.LayoutParams(dp(22f), dp(22f)))
    row.setOnClickListener(Safe.click("settings") { field.requestFocus() })
    field.setOnEditorActionListener { _, _, _ ->
        val number = try {
            field.text.toString().trim().toInt()
        } catch (_: NumberFormatException) {
            0
        }
        if (number > 0) {
            save.accept(number)
            pop()
        }
        true
    }
}

private fun ModSettingsActivity.ageUnit(value: Int, hours: Boolean): String {
    val format = ageFormat ?: MeasureFormat.getInstance(
        I18n.labelLocale(), MeasureFormat.FormatWidth.WIDE
    ).also { ageFormat = it }
    return format.formatMeasures(Measure(value, if (hours) MeasureUnit.HOUR else MeasureUnit.DAY))
}

internal fun ModSettingsActivity.ageLabel(): String {
    val hours = Prefs.oldVideoHours()
    if (hours > 0) return ageUnit(hours, true)
    val days = Prefs.oldVideoDays()
    for (index in ModSettingsActivity.AGE_DAYS.indices) {
        if (ModSettingsActivity.AGE_DAYS[index] == days) return I18n.get(ModSettingsActivity.AGE_NAMES[index])
    }
    return ageUnit(days, false)
}
