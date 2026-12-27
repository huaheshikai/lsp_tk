package com.eigenlux.roamer.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.app.ActivityManager
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.Editable
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityEvent
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.window.BackEvent
import android.window.OnBackAnimationCallback
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.eigenlux.roamer.BuildConfig
import com.eigenlux.roamer.ablab.AbLab
import com.eigenlux.roamer.chat.AutoStreakManager
import com.eigenlux.roamer.core.BugReport
import com.eigenlux.roamer.core.FeatureStatus
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.SafeMode
import com.eigenlux.roamer.core.SettingsBackup
import com.eigenlux.roamer.core.SettingsSearch
import com.eigenlux.roamer.core.UpdateCheck
import com.eigenlux.roamer.feed.CommentTranslatePolicy
import com.eigenlux.roamer.playback.HoldSpeed
import com.eigenlux.roamer.playback.SpeedSheet
import com.eigenlux.roamer.privacy.Privacy
import java.lang.ref.WeakReference
import java.util.ArrayDeque
import java.util.ArrayList
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService

/**
 * The module's settings screen. TikTok starts its own settings activity with
 * [EXTRA]; [SettingsEntry] swaps in this class, so the screen lives in
 * TikTok's task and theme without a manifest entry of its own.
 */
class ModSettingsActivity : Activity() {
    internal val pages = ArrayDeque<View>()
    private val prefsListener = Runnable { onPrefsChanged() }
    internal lateinit var palette: Palette
    internal lateinit var locale: Locale
    internal lateinit var stack: FrameLayout
    internal lateinit var restartBar: View
    private var backCallback: Any? = null
    internal var settingsSearch: EditText? = null
    internal var reserveRestartSpace = false
    private var hostVersion: String? = null
    internal lateinit var root: FrameLayout
    internal val edits = TypedEdits(object : TypedEdits.Queue {
        override fun post(task: Runnable, delayMs: Long): Boolean = root.postDelayed(task, delayMs)
        override fun remove(task: Runnable) { root.removeCallbacks(task) }
    })

    /** The open bottom sheet's layer, or null. */
    internal var sheet: FrameLayout? = null
    internal var sheetCleanup: Runnable? = null
    internal var sheetBack: Any? = null

    /** Rebuilds the font sheet's rows after a file is picked. */
    internal var fontChanged: Runnable? = null

    internal var topInset = 0
    internal var bottomInset = 0
    internal var lowRam = false

    internal var importing = false
    internal var lastImport: SettingsBackup? = null
    internal var fileImportPage: View? = null

    /** Streak chats as last read for the recipients sheet; the row's "Selected: N" counts them. */
    @Volatile
    internal var lastPartners: List<AutoStreakManager.Partner>? = null

    // Constructed only if an image-bearing page is opened.
    internal var pictures: ExecutorService? = null
    internal var pictureCache: LruCache<String, ByteArray>? = null

    /** Cached for this settings activity only. No indexing at TikTok startup. */
    internal var countryIndex: CompletableFuture<List<LocalizedChoice>>? = null
    internal var languageIndex: CompletableFuture<List<LocalizedChoice>>? = null
    internal var ageFormat: android.icu.text.MeasureFormat? = null

    internal fun stopSheetWork() {
        val stop = sheetCleanup
        sheetCleanup = null
        stop?.run()
    }

    override fun finish() {
        val closing = !isFinishing
        super.finish()
        if (closing) SettingsTransition.apply(this, false)
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (saved == null) SettingsTransition.apply(this, true)
        Prefs.load(applicationContext)
        AbLab.init(applicationContext)
        locale = resources.configuration.locales[0]
        if (BuildConfig.DEBUG && intent.hasExtra("$EXTRA.LANG")) {
            val tag = intent.getStringExtra("$EXTRA.LANG")
            if (tag != null) locale = Locale.forLanguageTag(tag)
        }
        I18n.use(locale)
        val activity = getSystemService(ActivityManager::class.java)
        lowRam = activity != null && activity.isLowRamDevice
        refreshMotion()
        val dark = if (intent.hasExtra(EXTRA_DARK)) {
            intent.getBooleanExtra(EXTRA_DARK, true)
        } else {
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        }
        val accent = if (Prefs.on(Prefs.ACCENT)) 0xFF000000.toInt() or Prefs.number(Prefs.ACCENT_COLOR).toInt() else 0
        palette = Palette.preview(dark, dark && Prefs.on(Prefs.AMOLED), accent)
        root = FrameLayout(this)
        val rtl = locale.language == "ar"
        root.layoutDirection = if (rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        root.textDirection = if (rtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
        root.setBackgroundColor(palette.background)
        stack = FrameLayout(this)
        root.addView(stack, FrameLayout.LayoutParams(-1, -1))
        val statusScrim = View(this)
        root.addView(statusScrim, FrameLayout.LayoutParams(-1, 0, Gravity.TOP))
        restartBar = buildRestartBar()
        val barParams = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        root.addView(restartBar, barParams)
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                topInset = bars.top
                bottomInset = maxOf(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom)
            } else {
                @Suppress("DEPRECATION")
                topInset = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                bottomInset = insets.systemWindowInsetBottom
            }
            for (index in 0 until stack.childCount) applyInsets(stack.getChildAt(index))
            statusScrim.layoutParams.height = topInset
            statusScrim.requestLayout()
            restartBar.setPadding(dp(12f), dp(8f), dp(12f), dp(12f) + bottomInset)
            val currentSheet = sheet
            if (currentSheet != null && currentSheet.childCount > 1) {
                val panel = currentSheet.getChildAt(1)
                panel.setPadding(0, dp(10f), 0, dp(12f) + bottomInset)
            }
            insets
        }
        setContentView(root)
        setupWindow()
        push(mainPage(), false)
        updateRestartBar(false)
    }

    /**
     * TikTok serves part of its strings through its own Resources subclass, and its code asks the top
     * activity for them, e.g. for in-app message banners.
     */
    override fun getResources(): Resources {
        try {
            val app = applicationContext
            if (app != null) return app.resources
        } catch (_: RuntimeException) {
            // Not attached yet.
        }
        return super.getResources()
    }

    override fun onStart() {
        super.onStart()
        refreshMotion()
        Prefs.listen(prefsListener)
    }

    private fun refreshMotion() {
        val power = getSystemService(PowerManager::class.java)
        saving = lowRam || (power != null && power.isPowerSaveMode)
    }

    override fun onPause() {
        edits.flush()
        super.onPause()
    }

    override fun onStop() {
        Prefs.unlisten(prefsListener)
        super.onStop()
    }

    override fun onDestroy() {
        lastImport = null
        stopSheetWork()
        pictures?.shutdownNow()
        pictureCache?.evictAll()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() {
        when {
            sheet != null -> closeSheet()
            canNavigateBack() -> pop()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // ---- window ----------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    private fun setupWindow() {
        val win = window
        win.setBackgroundDrawable(ColorDrawable(palette.background))
        win.statusBarColor = 0
        win.navigationBarColor = 0
        if (Build.VERSION.SDK_INT >= 29) {
            win.isStatusBarContrastEnforced = false
            win.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            win.setDecorFitsSystemWindows(false)
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            win.insetsController?.setSystemBarsAppearance(if (palette.dark) 0 else light, light)
        } else {
            var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            if (!palette.dark) {
                flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
            win.decorView.systemUiVisibility = flags
        }
    }

    // ---- navigation ------------------------------------------------------------------------

    internal fun push(page: View, animate: Boolean) {
        edits.flush()
        val previous = pages.peek()
        pages.push(page)
        stack.addView(page, FrameLayout.LayoutParams(-1, -1))
        applyInsets(page)
        if (previous != null) {
            if (animate && motion()) axis(page, previous, true, 0f, null)
            else previous.visibility = View.INVISIBLE
        }
        syncBackCallback()
    }

    internal fun canNavigateBack(): Boolean {
        val search = settingsSearch
        return pages.size > 1 || (search != null && search.length() != 0)
    }

    internal fun pop() {
        edits.flush()
        if (pages.size < 2) {
            val search = settingsSearch
            if (search != null && search.length() != 0) {
                hideKeyboard(search)
                search.setText("")
                search.clearFocus()
            }
            return
        }
        val page = pages.pop()
        val previous = pages.peek() ?: return
        hideKeyboard(page)
        (previous.tag as? Runnable)?.run()
        previous.visibility = View.VISIBLE
        val done = Runnable {
            stack.removeView(page)
            restore(previous)
        }
        if (motion()) {
            axis(page, previous, false, kotlin.math.abs(page.translationX) / dp(SHIFT_DP.toFloat()).toFloat(), done)
        } else {
            done.run()
        }
        syncBackCallback()
    }

    private fun axis(page: View, previous: View, `in`: Boolean, startOffset: Float, end: Runnable?) {
        val shift = dp(SHIFT_DP.toFloat()).toFloat()
        val from = if (`in`) 0f else 1f - minOf(1f, startOffset)
        val animator = ValueAnimator.ofFloat(from, if (`in`) 1f else 0f)
        animator.duration = 150
        animator.interpolator = EASE
        animator.addUpdateListener { animation ->
            val t = animation.animatedValue as Float
            page.translationX = shift * (1f - t)
            page.alpha = clamp(t * 1.4f - 0.2f)
            previous.translationX = -shift * 0.5f * t
            previous.alpha = 1f - clamp(t * 1.6f)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (`in`) {
                    restore(page)
                    previous.visibility = View.INVISIBLE
                }
                end?.run()
            }
        })
        animator.start()
    }

    private fun restore(page: View) {
        page.animate().cancel()
        page.scaleX = 1f
        page.scaleY = 1f
        page.alpha = 1f
        page.translationX = 0f
        page.translationY = 0f
        page.visibility = View.VISIBLE
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        val top = pages.peek()
        if (hasFocus && top != null && top.animation == null) {
            top.animate().cancel()
            top.translationX = 0f
            top.visibility = View.VISIBLE
        }
    }

    private fun syncBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return
        val dispatcher = onBackInvokedDispatcher
        if (canNavigateBack() && backCallback == null) {
            val callback: OnBackInvokedCallback = if (Build.VERSION.SDK_INT >= 34) {
                predictiveBack()
            } else {
                OnBackInvokedCallback { pop() }
            }
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        } else if (!canNavigateBack() && backCallback != null) {
            dispatcher.unregisterOnBackInvokedCallback(backCallback as OnBackInvokedCallback)
            backCallback = null
        }
    }

    @TargetApi(34)
    private fun predictiveBack(): OnBackInvokedCallback = object : OnBackAnimationCallback {
        override fun onBackStarted(event: BackEvent) {
            val previous = previousPage()
            if (previous != null && motion()) previous.visibility = View.VISIBLE
        }

        override fun onBackProgressed(event: BackEvent) {
            val page = pages.peek()
            val previous = previousPage()
            if (page == null || previous == null || !motion()) return
            val t = 1f - 0.5f * event.progress
            val shift = dp(SHIFT_DP.toFloat()).toFloat()
            page.translationX = shift * (1f - t)
            page.alpha = clamp(t * 1.4f - 0.2f)
            previous.translationX = -shift * 0.5f * t
            previous.alpha = 1f - clamp(t * 1.6f)
        }

        override fun onBackInvoked() {
            pop()
        }

        override fun onBackCancelled() {
            val page = pages.peek()
            val previous = previousPage()
            if (!motion()) {
                if (page != null) restore(page)
                if (previous != null) previous.visibility = View.INVISIBLE
                return
            }
            page?.animate()?.translationX(0f)?.alpha(1f)?.setDuration(150)?.setInterpolator(EASE)?.start()
            previous?.animate()?.translationX(-dp(SHIFT_DP.toFloat()) * 0.5f)?.alpha(0f)
                ?.setDuration(150)?.setInterpolator(EASE)
                ?.withEndAction { previous.visibility = View.INVISIBLE }?.start()
        }
    }

    private fun previousPage(): View? {
        if (pages.size < 2) return null
        val iterator = pages.iterator()
        iterator.next()
        return iterator.next()
    }

    internal fun applyInsets(page: View) {
        (page.getTag(R_ID_INSETS) as? Insettable)?.apply(topInset, bottomInset)
    }

    internal fun interface Insettable {
        fun apply(top: Int, bottom: Int)
    }

    // ---- pages -----------------------------------------------------------------------------

    internal enum class Category(
        val title: S,
        val icon: Glyph.Kind,
        val hostIcon: String
    ) {
        FEED(S.SECTION_FEED, Glyph.Kind.FEED, "feed_content_fill"),
        PLAYBACK(S.SECTION_PLAYBACK, Glyph.Kind.PLAY, "play_circle_fill"),
        INTERFACE(S.SECTION_INTERFACE, Glyph.Kind.PALETTE, "colors_fill"),
        SOCIAL(S.SECTION_SOCIAL, Glyph.Kind.COMMENT, "comment_fill"),
        SHARING(S.SECTION_SHARING, Glyph.Kind.DOWNLOAD, "download_fill"),
        GHOST(S.SECTION_PRIVACY, Glyph.Kind.GHOST, "lock_fill"),
        REGION(S.SECTION_REGION, Glyph.Kind.GLOBE, "globe_fill"),
        STREAKS(S.SECTION_STREAKS, Glyph.Kind.FLAME, "fire_fill"),
        ACCOUNT(S.ACCOUNT_TOOLS, Glyph.Kind.ACCOUNT, "person_fill"),
        LAB(S.SECTION_LAB, Glyph.Kind.FLASK, "beaker_fill")
    }

    internal class Setting(
        val category: Category,
        val group: S?,
        val title: S,
        val description: S?,
        val key: String
    )

    private fun mainPage(): View {
        val page = SettingsPage(this, I18n.get(S.MOD_SETTINGS))
        val search = searchBox(page.content)
        settingsSearch = search
        val groups = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.content.addView(groups, LinearLayout.LayoutParams(-1, -2))

        val list = optionsCard(groups, null)
        var selectedCountry: TextView? = null
        for (category in Category.values()) {
            val value = navigation(list, I18n.get(category.title), null) { view ->
                hideKeyboard(view)
                push(categoryPage(category), true)
            }
            val row = value.parent as LinearLayout
            if (category == Category.REGION) selectedCountry = value
            row.setPaddingRelative(dp(16f), dp(12f), dp(16f), dp(12f))
            val side = dp(20f)
            val icon = HostIcons.create(this, category.hostIcon, side, palette.icon) ?: ImageView(this).apply {
                setImageDrawable(Glyph.category(category.icon, palette.icon, side))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val params = LinearLayout.LayoutParams(side, side).apply { marginEnd = dp(8f) }
            row.addView(icon, 0, params)
        }
        val homeCountry = selectedCountry
        updateCountry(homeCountry, Prefs.region(), S.OFF)
        val abShortcut = navigation(list, S.AB_LAB_TITLE, null) { view ->
            if (pages.peek() != page.root || !Prefs.on(Prefs.AB_LAB)) return@navigation
            hideKeyboard(view)
            push(abLabPage(), true)
        }
        val shortcuts = abShortcut.parent as View
        list.removeView(shortcuts)
        list.addView(shortcuts, Category.LAB.ordinal)
        shortcuts.visibility = if (Prefs.on(Prefs.AB_LAB)) View.VISIBLE else View.GONE
        val footer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val about = card(footer)
        val status = row(about)
        val statusDetail = texts(status, I18n.get(S.STATUS_TITLE), statusLineText()).getChildAt(1) as TextView
        val arrow = ImageView(this).apply {
            setImageDrawable(Glyph(Glyph.Kind.CHEVRON, palette.chevron, dp(18f)))
        }
        status.addView(arrow, LinearLayout.LayoutParams(dp(18f), dp(18f)))
        status.setOnClickListener(Safe.click("settings") { v ->
            hideKeyboard(v)
            push(statusPage(), true)
        })
        val update = UpdateCheck.availableVersion()
        val version = if (update.isEmpty()) BuildConfig.VERSION_NAME else String.format(locale, I18n.get(S.UPDATE_FOUND), update)
        val moreVersion = navigation(about, I18n.get(S.MORE), version) { view ->
            hideKeyboard(view)
            push(morePage(), true)
        }
        val warn = SafeMode.active() || FeatureStatus.problems() > 0
        val spacing = LinearLayout.LayoutParams(-1, -2)
        if (warn) spacing.bottomMargin = dp(12f) else spacing.topMargin = dp(12f)
        groups.addView(footer, if (warn) 0 else groups.childCount, spacing)

        search.setOnEditorActionListener { view, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            hideKeyboard(view)
            true
        }
        val results = SearchResults(page, search, groups)
        search.addTextChangedListener(results)
        page.root.tag = Runnable {
            if (search.length() > 0) results.notifyDataSetChanged()
            updateCountry(homeCountry, Prefs.region(), S.OFF)
            shortcuts.visibility = if (Prefs.on(Prefs.AB_LAB)) View.VISIBLE else View.GONE
            val latest = UpdateCheck.availableVersion()
            val caption = if (latest.isEmpty()) BuildConfig.VERSION_NAME else String.format(locale, I18n.get(S.UPDATE_FOUND), latest)
            if (!TextUtils.equals(caption, moreVersion.text)) moreVersion.text = caption
            val line = statusLineText()
            if (!TextUtils.equals(line, statusDetail.text)) {
                statusDetail.text = line
                (statusDetail.parent as View).contentDescription = "${I18n.get(S.STATUS_TITLE)}. $line"
            }
        }
        return page.root
    }

    private class SearchRow {
        val category: Category?
        val title: S
        val parent: S?
        val match: SettingsSearch

        constructor(setting: Setting) {
            category = setting.category
            title = setting.title
            parent = if (category == Category.REGION) S.REGION else null
            val compact = SettingStyle.title(title)
            val hint = SettingStyle.hint(title, setting.description)
            match = SettingsSearch(
                setting.key,
                I18n.get(title),
                I18n.get(category.title),
                setting.description?.let { I18n.get(it) },
                setting.group?.let { I18n.get(it) },
                if (compact == title) null else I18n.get(compact),
                if (hint == null || hint == setting.description) null else I18n.get(hint)
            )
        }

        constructor(category: Category?, title: S, parent: S?) {
            this.category = category
            this.title = title
            this.parent = parent
            match = SettingsSearch.extra(title, section())
        }

        fun section(): S = category?.title ?: S.MORE
    }

    private inner class SearchResults(
        private val page: SettingsPage,
        private val field: EditText,
        private val groups: LinearLayout
    ) : BaseAdapter(), Runnable, TextWatcher {
        private val rows = ArrayList<Any>()
        private var index: List<SearchRow>? = null
        private var list: ListView? = null
        private var queued = false

        override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) {}

        override fun afterTextChanged(s: Editable) {
            syncBackCallback()
            if (s.isEmpty()) {
                field.removeCallbacks(this)
                queued = false
                clearResults()
            } else if (!queued) {
                queued = true
                field.postOnAnimation(this)
            }
        }

        private fun clearResults() {
            list?.let {
                it.visibility = View.GONE
                rows.clear()
                notifyDataSetChanged()
            }
            groups.visibility = View.VISIBLE
            page.scroll.scrollTo(0, 0)
        }

        override fun run() {
            queued = false
            if (pages.peek() != page.root || !field.isAttachedToWindow) return
            val terms = SettingsSearch.terms(field.text.toString())
            if (terms.isEmpty()) {
                clearResults()
                return
            }
            val currentIndex = index ?: searchIndex().also { index = it }
            val resultList = list ?: createList()
            rows.clear()
            var shown: S? = null
            for (result in currentIndex) {
                if (!result.match.matches(terms)) continue
                if (shown != result.section()) {
                    shown = result.section()
                    rows.add(shown)
                }
                rows.add(result)
            }
            if (rows.isEmpty()) rows.add(S.NOTHING_FOUND)
            groups.visibility = View.GONE
            page.scroll.scrollTo(0, 0)
            page.onInsetsChanged?.run()
            resultList.visibility = View.VISIBLE
            notifyDataSetChanged()
            resultList.setSelection(0)
        }

        private fun createList(): ListView {
            val created = ListView(this@ModSettingsActivity).apply {
                divider = null
                selector = ColorDrawable(0)
                isVerticalScrollBarEnabled = false
                setPadding(dp(8f), 0, dp(8f), 0)
                adapter = this@SearchResults
                setOnItemClickListener { _, _, position, _ ->
                    Safe.run("settings search") {
                        if (queued || position >= rows.size || !isEnabled(position) || pages.peek() != page.root) return@run
                        val result = rows[position] as SearchRow
                        hideKeyboard(field)
                        if (result.title == S.STATUS_TITLE) {
                            push(statusPage(), true)
                        } else {
                            val next = if (result.category == null) morePage() else categoryPage(result.category)
                            push(next, true)
                            revealSetting(next, result)
                        }
                    }.run()
                }
            }
            page.listBelow(field.parent as View, created, 8)
            list = created
            return created
        }

        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun areAllItemsEnabled(): Boolean = false
        override fun isEnabled(position: Int): Boolean = rows[position] is SearchRow
        override fun getViewTypeCount(): Int = 3
        override fun getItemViewType(position: Int): Int = when {
            isEnabled(position) -> 0
            rows[position] == S.NOTHING_FOUND -> 2
            else -> 1
        }

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val type = getItemViewType(position)
            val label = (recycled as? TextView) ?: TextView(this@ModSettingsActivity).apply {
                typeface = if (type == 2) Fonts.regular(context) else Fonts.semibold(context)
                textSize = if (type == 0) 16f else if (type == 1) 13f else 15f
                setTextColor(if (type == 0) palette.textPrimary else if (type == 1) palette.textTertiary else palette.textSecondary)
                gravity = if (type == 2) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
                if (type == 0) {
                    minHeight = dp(53f)
                    setPaddingRelative(dp(16f), dp(12f), dp(16f), dp(12f))
                    compoundDrawablePadding = dp(12f)
                    setCompoundDrawablesRelativeWithIntrinsicBounds(
                        null, null, Glyph(Glyph.Kind.CHEVRON, palette.chevron, dp(18f)), null
                    )
                } else {
                    setPadding(dp(16f), dp(if (type == 1) 16f else 32f), dp(16f), dp(8f))
                    if (type == 1 && Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
                }
            }
            if (type == 0) {
                val first = position == 0 || !isEnabled(position - 1)
                val last = position == rows.size - 1 || !isEnabled(position + 1)
                listBackground(label, first, last)
                val key = (rows[position] as SearchRow).title
                val title = I18n.get(key)
                val required = SettingsSearch.prerequisite(key)
                if (required == null) {
                    label.text = title
                } else {
                    val text = SpannableString("$title\n${SettingsSearch.prerequisiteHint(required)}")
                    val from = title.length + 1
                    text.setSpan(RelativeSizeSpan(0.875f), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    text.setSpan(ForegroundColorSpan(palette.textSecondary), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    label.text = text
                }
            } else {
                label.text = I18n.get(rows[position] as S)
            }
            return label
        }
    }

    private fun revealSetting(page: View, result: SearchRow) {
        val required = SettingsSearch.prerequisite(result.title)
        var row = page.findViewWithTag<View>(required ?: result.title)
        if ((row == null || row.visibility != View.VISIBLE) && result.parent != null) {
            row = page.findViewWithTag(result.parent)
        }
        if ((row == null || row.visibility != View.VISIBLE) && result.category == Category.REGION) {
            row = page.findViewWithTag(S.REGION)
        }
        if (row == null || row.visibility != View.VISIBLE) return
        val target = row
        val content = page.getTag(R_ID_CONTENT) as? View ?: return
        val scroll = content.parent as? ScrollView ?: return
        target.post {
            if (pages.peek() != page || !target.isShown) return@post
            val bounds = Rect()
            target.getDrawingRect(bounds)
            scroll.offsetDescendantRectToMyCoords(target, bounds)
            val room = scroll.height - scroll.paddingTop - scroll.paddingBottom
            scroll.scrollTo(0, maxOf(0, bounds.top - scroll.paddingTop - maxOf(0, (room - bounds.height()) / 2)))
            if (motion()) {
                target.isPressed = true
                target.postDelayed({ target.isPressed = false }, 350)
            }
            target.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
        }
    }

    internal fun morePage(): View {
        val page = SettingsPage(this, I18n.get(S.MORE))
        val about = page.card()
        navigation(about, S.VERSION, BuildConfig.VERSION_NAME, null)
        toggle(about, S.UPDATE_CHECK, S.UPDATE_CHECK_DESC, Prefs.UPDATE_CHECK)
        val cachedUpdate = UpdateCheck.availableVersion()
        val checkValue = arrayOfNulls<TextView>(1)
        checkValue[0] = navigation(
            about,
            S.UPDATE_CHECK_NOW,
            if (cachedUpdate.isEmpty()) null else String.format(locale, I18n.get(S.UPDATE_FOUND), cachedUpdate)
        ) {
            val ready = UpdateCheck.availableVersion()
            val status = checkValue[0] ?: return@navigation
            if (ready.isNotEmpty() && status.tag == true) {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpdateCheck.availableUrl())))
                } catch (_: RuntimeException) {
                }
                return@navigation
            }
            if (status.tag == false) return@navigation
            status.tag = false
            status.text = I18n.get(S.UPDATE_CHECKING)
            status.setTextColor(palette.textSecondary)
            val target = WeakReference(status)
            val accent = palette.accent
            UpdateCheck.checkAsync { result ->
                val label = target.get() ?: return@checkAsync
                if (!label.isAttachedToWindow) return@checkAsync
                if (result != null && result.newer) {
                    label.text = String.format(I18n.locale(), I18n.get(S.UPDATE_FOUND), result.versionName)
                    label.setTextColor(accent)
                    label.tag = true
                } else {
                    label.text = I18n.get(if (result == null) S.UPDATE_FAILED else S.UPDATE_LATEST)
                    label.tag = null
                }
            }
        }
        if (cachedUpdate.isNotEmpty()) {
            checkValue[0]?.setTextColor(palette.accent)
            checkValue[0]?.tag = true
        }
        navigation(about, S.BACKUP_EXPORT, null) { openSheet(exportSheet()) }
        navigation(about, S.BACKUP_IMPORT, null) { push(importPage(), true) }
        val undoValue = navigation(about, S.BACKUP_UNDO, null) {
            val last = lastImport ?: return@navigation
            reviewChanges(page.root, { Prefs.reviewUndo(last) }, true)
        }
        val undo = undoValue.parent as View
        val syncImport = Runnable { undo.visibility = if (lastImport == null) View.GONE else View.VISIBLE }
        syncImport.run()
        page.root.tag = syncImport
        navigation(about, S.SOURCE_CODE, null) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
            } catch (_: RuntimeException) {
            }
        }
        page.content.addView(View(this), LinearLayout.LayoutParams(-1, dp(12f)))
        val help = page.card()
        val report = row(help)
        report.tag = S.BUG_REPORT
        texts(report, I18n.get(S.BUG_REPORT), I18n.get(S.BUG_REPORT_DESC))
        report.setOnClickListener(Safe.click("settings") { openSheet(reportSheet()) })
        navigation(help, S.RESET_ALL, null) { openSheet(resetSheet()) }
        return page.root
    }

    private fun statusLineText(): String {
        if (SafeMode.active()) return I18n.get(S.SAFE_MODE)
        return "${I18n.get(S.STATUS_ACTIVE)} · ${statusText()} · " +
            String.format(locale, I18n.get(S.ENABLED_COUNT), enabledCount(), SETTINGS.size)
    }

    private fun enabledCount(): Int {
        var enabled = 0
        for (setting in SETTINGS) if (Prefs.on(setting.key)) enabled++
        return enabled
    }

    internal fun statusPage(): View {
        val page = SettingsPage(this, I18n.get(S.STATUS_TITLE))
        val card = page.card()
        for (feature in FeatureStatus.features()) {
            var title: String? = null
            for (entry in FEATURE_TITLES) {
                if (entry[0] == feature) title = I18n.get(S.valueOf(entry[1]))
            }
            if (title == null) continue
            val problem = FeatureStatus.problem(feature)
            val row = row(card)
            row.background = null
            val dot = View(this)
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (problem == null) 0xFF2BB673.toInt() else 0xFFFF9F0A.toInt())
            }
            dot.background = circle
            val dotParams = LinearLayout.LayoutParams(dp(8f), dp(8f)).apply { marginEnd = dp(14f) }
            row.addView(dot, dotParams)
            var detail = I18n.get(if (problem == null) S.STATUS_OK else S.STATUS_PROBLEM)
            if (problem != null) detail += " · $feature"
            texts(row, title, if (problem == null) detail else "$detail\n$problem")
        }
        page.footer(I18n.get(S.STATUS_FOOTER))
        return page.root
    }

    private fun statusText(): String {
        if (hostVersion == null) {
            hostVersion = try {
                packageManager.getPackageInfo(packageName, 0).versionName
            } catch (_: Exception) {
                "?"
            }
        }
        val problems = FeatureStatus.problems()
        val features = if (problems == 0) I18n.get(S.STATUS_ALL_OK) else String.format(locale, I18n.get(S.STATUS_SOME), problems)
        return "TikTok $hostVersion · $features"
    }

    internal fun categoryPage(category: Category): View {
        val page = SettingsPage(this, I18n.get(category.title))
        if (category == Category.REGION) {
            buildRegion(page, page.options())
            return page.root
        }
        if (category == Category.STREAKS) {
            val sync = streaks(page)
            sync.run()
            page.root.tag = sync
            return page.root
        }
        val syncs = ArrayList<Runnable>()
        var card: LinearLayout? = null
        var group: S? = null
        for (setting in SETTINGS) {
            if (setting.category != category) continue
            if (card == null || setting.group != group) {
                group = setting.group
                if (category == Category.FEED && group == S.GROUP_FILTERS) {
                    page.section(I18n.get(S.FOR_YOU))
                } else if (group != null) {
                    page.section(I18n.get(if (group == S.GROUP_REMOVE) S.FEED_HIDE else group))
                }
                card = page.options()
            }
            if (Prefs.AUTO_SCROLL == setting.key) {
                val action = doubleTapRow(card)
                syncs.add(Runnable { action.text = I18n.get(doubleTapLabel(Prefs.doubleTapAction())) })
            }
            toggle(card, setting.title, setting.description, setting.key)
            extras(card, setting.key, syncs)
        }
        if (category == Category.ACCOUNT) accountActions(page)
        if (category == Category.INTERFACE) opacityRow(page)
        for (sync in syncs) sync.run()
        if (syncs.isNotEmpty()) page.root.tag = Runnable { for (sync in syncs) sync.run() }
        return page.root
    }

    private fun extras(card: LinearLayout, key: String, syncs: MutableList<Runnable>) {
        when (key) {
            Prefs.BURN_IN -> {
                val dim = toggle(card, S.BURN_IN_DIM, S.BURN_IN_DIM_DESC, Prefs.BURN_IN_DIM)
                subOption(dim)
                syncs.add(Runnable { dim.visibility = if (Prefs.on(Prefs.BURN_IN)) View.VISIBLE else View.GONE })
                navigation(card, S.HIDE_PARTS, null) { push(hidePage(), true) }
                val rate = navigation(card, S.REFRESH_RATE, refreshLabel()) { openSheet(refreshSheet()) }
                syncs.add(Runnable { rate.text = refreshLabel() })
            }
            Prefs.ACCENT -> {
                val value = navigation(card, S.ACCENT_PICK, null) { push(colorPage(), true) }
                val row = value.parent as View
                syncs.add(Runnable {
                    value.setCompoundDrawablesRelative(swatch(Prefs.number(Prefs.ACCENT_COLOR).toInt(), dp(22f)), null, null, null)
                    row.visibility = if (Prefs.on(Prefs.ACCENT)) View.VISIBLE else View.GONE
                })
            }
            Prefs.HD_UPLOAD -> {
                val value = navigation(card, S.HD_BITRATE, bitrateLabel()) { openSheet(bitrateSheet()) }
                val row = value.parent as View
                syncs.add(Runnable {
                    value.text = bitrateLabel()
                    row.visibility = if (Prefs.on(Prefs.HD_UPLOAD)) View.VISIBLE else View.GONE
                })
            }
            Prefs.QUALITY_PICKER -> {
                val value = navigation(card, S.DL_PLACE, placeLabel()) { push(savePage(), true) }
                syncs.add(Runnable { value.text = placeLabel() })
            }
            Prefs.EXACT_TIME -> {
                val seconds = toggle(card, S.EXACT_TIME_SECONDS, null, Prefs.EXACT_TIME_SECONDS)
                subOption(seconds)
                syncs.add(Runnable { seconds.visibility = if (Prefs.on(Prefs.EXACT_TIME)) View.VISIBLE else View.GONE })
            }
            Prefs.SPOOF_ANDROID_ID -> {
                val seedValue = navigation(card, S.ANDROID_ID_SEED, Privacy.androidId()) {
                    val input = EditText(this).apply {
                        isSingleLine = true
                        setText(Prefs.text(Prefs.ANDROID_ID_SEED))
                        hint = "例如: my-device-01"
                    }
                    val pad = dp(20f)
                    val wrap = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(pad, dp(10f), pad, 0)
                        addView(input)
                    }
                    AlertDialog.Builder(this)
                        .setTitle(I18n.get(S.ANDROID_ID_SEED))
                        .setMessage(String.format(locale, I18n.get(S.ANDROID_ID_SEED_HINT), Privacy.androidId()))
                        .setView(wrap)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            Prefs.setText(Prefs.ANDROID_ID_SEED, input.text.toString().trim())
                            for (s in syncs) s.run()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                subOption(seedValue.parent as View)
                val resetRow = navigation(card, S.ANDROID_ID_RESET, "") {
                    val next = Privacy.regenerateAndroidId()
                    Toast.makeText(
                        this,
                        String.format(locale, I18n.get(S.ANDROID_ID_RESET_DONE), next),
                        Toast.LENGTH_SHORT
                    ).show()
                    for (s in syncs) s.run()
                }
                subOption(resetRow.parent as View)
                syncs.add(Runnable {
                    val visible = Prefs.on(Prefs.SPOOF_ANDROID_ID)
                    (seedValue.parent as View).visibility = if (visible) View.VISIBLE else View.GONE
                    (resetRow.parent as View).visibility = if (visible) View.VISIBLE else View.GONE
                    val seed = Prefs.text(Prefs.ANDROID_ID_SEED)
                    seedValue.text = (if (seed.isEmpty()) "" else "$seed → ") + Privacy.androidId()
                })
            }
            Prefs.PREFER_H264 -> {
                val wifi = navigation(card, S.QUALITY_WIFI, qualityLabel(Prefs.QUALITY_WIFI)) {
                    openSheet(qualitySheet(Prefs.QUALITY_WIFI))
                }
                val mobile = navigation(card, S.QUALITY_MOBILE, qualityLabel(Prefs.QUALITY_MOBILE)) {
                    openSheet(qualitySheet(Prefs.QUALITY_MOBILE))
                }
                syncs.add(Runnable {
                    wifi.text = qualityLabel(Prefs.QUALITY_WIFI)
                    mobile.text = qualityLabel(Prefs.QUALITY_MOBILE)
                })
            }
            Prefs.AMOLED -> {
                val value = navigation(card, S.FONT, fontLabel()) { openSheet(fontSheet()) }
                syncs.add(Runnable { value.text = fontLabel() })
            }
            Prefs.REMEMBER_SPEED -> {
                val value = navigation(card, S.SPEEDS, null) { view ->
                    hideKeyboard(view)
                    openSheet(SpeedSheet(this, palette, locale) { closeSheet() })
                }
                val last = arrayOfNulls<String>(1)
                syncs.add(Runnable {
                    val raw = Prefs.text(Prefs.SPEEDS)
                    if (raw == last[0]) return@Runnable
                    last[0] = raw
                    value.text = speedsLabel(raw)
                })
            }
            Prefs.EXTRA_GESTURES -> {
                val speed = navigation(card, S.HOLD_SPEED, null) {
                    if (pages.peek() == null || !Prefs.on(Prefs.EXTRA_GESTURES)) return@navigation
                    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                    sheetHeader(content, I18n.get(S.HOLD_SPEED), null)
                    content.addView(capped(choiceSheet(Prefs.HOLD_SPEED, HoldSpeed.CHOICES, ::holdSpeedLabel, S.HOLD_SPEED_DESC) {
                        closeSheet()
                    }))
                    openSheet(content)
                }
                val row = speed.parent as View
                syncs.add(Runnable {
                    val show = Prefs.on(Prefs.EXTRA_GESTURES)
                    row.visibility = if (show) View.VISIBLE else View.GONE
                    if (show) speed.text = holdSpeedLabel(Prefs.number(Prefs.HOLD_SPEED).toInt())
                })
            }
            Prefs.FILTER_LANGUAGE -> {
                val value = navigation(card, S.FEED_LANGUAGES, null) {
                    if (Prefs.on(Prefs.FILTER_LANGUAGE)) push(feedLanguagesPage(), true)
                }
                val row = value.parent as View
                val last = arrayOfNulls<String>(1)
                syncs.add(Runnable {
                    val enabled = Prefs.on(Prefs.FILTER_LANGUAGE)
                    row.visibility = if (enabled) View.VISIBLE else View.GONE
                    if (!enabled) return@Runnable
                    val raw = Prefs.text(Prefs.FEED_LANGUAGES)
                    if (raw == last[0]) return@Runnable
                    last[0] = raw
                    value.text = feedLanguageSummary(raw)
                })
            }
            Prefs.AUTO_TRANSLATE -> {
                val value = navigation(card, S.TRANSLATE_EXCLUDE, null) { push(languagesPage(), true) }
                val row = value.parent as View
                val last = arrayOfNulls<String>(1)
                syncs.add(Runnable {
                    val enabled = Prefs.on(Prefs.AUTO_TRANSLATE)
                    row.visibility = if (enabled) View.VISIBLE else View.GONE
                    if (!enabled) return@Runnable
                    val raw = Prefs.text(Prefs.TRANSLATE_EXCLUDE)
                    if (raw == last[0]) return@Runnable
                    last[0] = raw
                    val names = CommentTranslatePolicy.languageNames(raw, I18n.labelLocale())
                    value.text = names.ifEmpty { raw }
                })
            }
            Prefs.CUSTOM_FILTER -> {
                val setup = navigation(card, S.FILTER_SETUP, null) { push(filterPage(), true) }.parent as View
                syncs.add(Runnable { setup.visibility = if (Prefs.on(Prefs.CUSTOM_FILTER)) View.VISIBLE else View.GONE })
            }
            Prefs.OLD_VIDEOS -> {
                val value = navigation(card, S.OLD_AGE, null) { push(agePage(), true) }
                val row = value.parent as View
                syncs.add(Runnable {
                    val enabled = Prefs.on(Prefs.OLD_VIDEOS)
                    if (enabled) value.text = ageLabel()
                    row.visibility = if (enabled) View.VISIBLE else View.GONE
                })
            }
            Prefs.AB_LAB -> {
                val value = navigation(card, S.AB_LAB_OPEN, abLabBadge()) { push(abLabPage(), true) }
                val row = value.parent as View
                syncs.add(Runnable {
                    value.text = abLabBadge()
                    row.visibility = if (Prefs.on(Prefs.AB_LAB)) View.VISIBLE else View.GONE
                })
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(request, result, data)
        val uri = data?.data
        if (request == OPEN_BACKUP && (result != RESULT_OK || uri == null)) fileImportPage = null
        if (result != RESULT_OK || uri == null) return
        if (request == SAVE_BACKUP || request == OPEN_BACKUP) {
            backupFile(request, uri)
            return
        }
        if (request == SAVE_REPORT) {
            Thread(Safe.run("settings") {
                val done = writeText(uri, BugReport.build(this))
                runOnUiThread {
                    Toast.makeText(this, I18n.get(if (done) S.REPORT_SAVED else S.FILE_SAVE_FAILED), Toast.LENGTH_SHORT).show()
                }
            }, "tpx-report").start()
            return
        }
        if (request == SAVE_FLAGS) {
            Thread(Safe.run("settings") {
                val done = writeText(uri, AbLab.exportAllJson())
                runOnUiThread {
                    Toast.makeText(this, I18n.get(if (done) S.AB_LAB_EXPORTED else S.FILE_SAVE_FAILED), Toast.LENGTH_SHORT).show()
                }
            }, "tpx-flags-export").start()
            return
        }
        if (request != PICK_FONT) return
        val name = displayName(uri)
        Thread(Safe.run("settings") {
            val error = FontSwap.importFont(this, uri)
            runOnUiThread {
                if (error != null) {
                    Toast.makeText(this, I18n.get(S.FONT_FAILED), Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                Prefs.setText(Prefs.FONT_FILE, name)
                Prefs.setText(Prefs.FONT_SOURCE, FontSwap.SOURCE_FILE)
                Prefs.set(Prefs.FONT, true)
                fontChanged?.run()
            }
        }, "tpx-font-import").start()
    }

    internal fun onPrefsChanged() {
        runOnUiThread {
            updateRestartBar(true)
            for (page in pages) (page.tag as? Runnable)?.run()
        }
    }

    private fun updateRestartBar(animate: Boolean) {
        val show = Prefs.restartPending()
        if (show == reserveRestartSpace) return
        reserveRestartSpace = show
        restartBar.animate().cancel()
        for (page in pages) applyInsets(page)
        if (!show) {
            if (animate && motion()) {
                restartBar.animate().alpha(0f).translationY(dp(12f).toFloat()).setDuration(150).setInterpolator(PRESS)
                    .withEndAction { if (!reserveRestartSpace) restartBar.visibility = View.GONE }.start()
            } else {
                restartBar.visibility = View.GONE
            }
            return
        }
        restartBar.visibility = View.VISIBLE
        restartBar.alpha = 1f
        restartBar.translationY = 0f
        if (animate && motion()) {
            restartBar.alpha = 0f
            restartBar.translationY = dp(12f).toFloat()
            restartBar.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(EASE).start()
        }
    }

    companion object {
        const val EXTRA = "com.golda.patchertiktok.SETTINGS"
        const val EXTRA_DARK = "com.golda.patchertiktok.DARK"
        const val SOURCE_URL = "https://github.com/huaheshikai/lsp_tk"

        internal const val PICK_FONT = 41
        internal const val SAVE_BACKUP = 42
        internal const val OPEN_BACKUP = 43
        internal const val SAVE_REPORT = 44
        internal const val SAVE_FLAGS = 45

        internal const val SHIFT_DP = 18
        internal const val R_ID_INSETS = 0x7f0b0001
        internal const val R_ID_CONTENT = 0x7f0b0002

        internal val EASE: Interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        internal val OPEN: Interpolator = PathInterpolator(0.32f, 0.72f, 0f, 1f)
        internal val PRESS: Interpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)

        internal val AGE_HOUR_PRESETS = intArrayOf(3, 6, 12)
        internal val AGE_DAYS = intArrayOf(7, 30, 90, 180, 365, 730)
        internal val AGE_NAMES = arrayOf(S.AGE_WEEK, S.AGE_MONTH, S.AGE_3_MONTHS, S.AGE_6_MONTHS, S.AGE_YEAR, S.AGE_2_YEARS)

        @Volatile
        private var saving = false

        @JvmStatic
        fun motion(): Boolean = ValueAnimator.areAnimatorsEnabled() && !saving

        internal fun clamp(value: Float): Float = maxOf(0f, minOf(1f, value))

        @JvmStatic
        fun blend(from: Int, to: Int, amount: Float): Int {
            val a = (((from ushr 24) and 255) + (((to ushr 24) and 255) - ((from ushr 24) and 255)) * amount).toInt()
            val r = (((from shr 16) and 255) + (((to shr 16) and 255) - ((from shr 16) and 255)) * amount).toInt()
            val g = (((from shr 8) and 255) + (((to shr 8) and 255) - ((from shr 8) and 255)) * amount).toInt()
            val b = ((from and 255) + ((to and 255) - (from and 255)) * amount).toInt()
            return (a shl 24) or (r shl 16) or (g shl 8) or b
        }

        internal fun spokenSentence(first: String, next: String): String {
            if (first.isEmpty()) return next
            if (next.isEmpty()) return first
            val last = first[first.length - 1]
            return first + (if (".!?…。！？؟".indexOf(last) >= 0) " " else ". ") + next
        }

        internal val SETTINGS = arrayOf(
            Setting(Category.FEED, S.GROUP_REMOVE, S.ADS, S.ADS_DESC, Prefs.ADS),
            Setting(Category.FEED, S.GROUP_REMOVE, S.LIVE, S.LIVE_DESC, Prefs.LIVE),
            Setting(Category.FEED, S.GROUP_REMOVE, S.HIDE_PHOTOS, S.HIDE_PHOTOS_DESC, Prefs.HIDE_PHOTOS),
            Setting(Category.FEED, S.GROUP_REMOVE, S.ACQUAINTANCES, S.ACQUAINTANCES_DESC, Prefs.ACQUAINTANCES),
            Setting(Category.FEED, S.GROUP_REMOVE, S.PROMO, S.PROMO_DESC, Prefs.PROMO),
            Setting(Category.FEED, S.GROUP_FILTERS, S.FILTER_LANGUAGE, S.FILTER_LANGUAGE_DESC, Prefs.FILTER_LANGUAGE),
            Setting(Category.FEED, S.GROUP_FILTERS, S.AI_CONTENT, S.AI_CONTENT_DESC, Prefs.AI_CONTENT),
            Setting(Category.FEED, S.GROUP_FILTERS, S.OLD_VIDEOS, S.OLD_VIDEOS_DESC, Prefs.OLD_VIDEOS),
            Setting(Category.FEED, S.GROUP_FILTERS, S.HIDE_SEEN, S.HIDE_SEEN_DESC, Prefs.HIDE_SEEN),
            Setting(Category.FEED, S.GROUP_FILTERS, S.CUSTOM_FILTER, S.CUSTOM_FILTER_DESC, Prefs.CUSTOM_FILTER),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.AUTO_SCROLL, S.AUTO_SCROLL_DESC, Prefs.AUTO_SCROLL),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.EXTRA_AUTO_SCROLL, S.EXTRA_AUTO_SCROLL_DESC, Prefs.EXTRA_AUTO_SCROLL),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.REMEMBER_SPEED, S.REMEMBER_SPEED_DESC, Prefs.REMEMBER_SPEED),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.SPEED_3X, S.SPEED_3X_DESC, Prefs.SPEED_3X),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.EXTRA_GESTURES, S.EXTRA_GESTURES_DESC, Prefs.EXTRA_GESTURES),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.RESUME_POSITION, S.RESUME_POSITION_DESC, Prefs.RESUME_POSITION),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.UNMUTE, S.UNMUTE_DESC, Prefs.UNMUTE),
            Setting(Category.PLAYBACK, S.GROUP_PLAYBACK, S.EXTRA_BACKGROUND_PLAY, null, Prefs.EXTRA_BACKGROUND_PLAY),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.REMEMBER_CLEAN, S.REMEMBER_CLEAN_DESC, Prefs.REMEMBER_CLEAN),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.SEEKBAR, S.SEEKBAR_DESC, Prefs.SEEKBAR),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.EXACT_TIME, S.EXACT_TIME_DESC, Prefs.EXACT_TIME),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.VIDEO_INFO, S.VIDEO_INFO_DESC, Prefs.VIDEO_INFO),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.EXTRA_FEED_DATE, null, Prefs.EXTRA_FEED_DATE),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.EXACT_COUNTS, S.EXACT_COUNTS_DESC, Prefs.EXACT_COUNTS),
            Setting(Category.PLAYBACK, S.GROUP_SCREEN, S.PIP_FEED, S.PIP_FEED_DESC, Prefs.PIP_FEED),
            Setting(Category.PLAYBACK, S.GROUP_QUALITY, S.PREFER_H264, S.PREFER_H264_DESC, Prefs.PREFER_H264),
            Setting(Category.PLAYBACK, S.GROUP_QUALITY, S.NO_HDR, S.NO_HDR_DESC, Prefs.NO_HDR),
            Setting(Category.PLAYBACK, S.GROUP_QUALITY, S.PHOTO_BEST, S.PHOTO_BEST_DESC, Prefs.PHOTO_BEST),
            Setting(Category.INTERFACE, S.GROUP_COLORS, S.ACCENT, S.ACCENT_DESC, Prefs.ACCENT),
            Setting(Category.INTERFACE, S.GROUP_COLORS, S.AMOLED, S.AMOLED_DESC, Prefs.AMOLED),
            Setting(Category.INTERFACE, S.GROUP_COLORS, S.CLASSIC_EMOJI, S.CLASSIC_EMOJI_DESC, Prefs.CLASSIC_EMOJI),
            Setting(Category.INTERFACE, S.GROUP_SCREEN, S.BURN_IN, S.BURN_IN_DESC, Prefs.BURN_IN),
            Setting(Category.INTERFACE, S.GROUP_SCREEN, S.KEEP_BRIGHTNESS, S.KEEP_BRIGHTNESS_DESC, Prefs.KEEP_BRIGHTNESS),
            Setting(Category.INTERFACE, S.GROUP_NAVIGATION, S.DIM_TOP_BAR, null, Prefs.DIM_TOP_BAR),
            Setting(Category.INTERFACE, S.GROUP_NAVIGATION, S.DIM_BOTTOM_BAR, null, Prefs.DIM_BOTTOM_BAR),
            Setting(Category.INTERFACE, S.GROUP_NAVIGATION, S.HIDE_FRIENDS_TAB, null, Prefs.HIDE_FRIENDS_TAB),
            Setting(Category.INTERFACE, S.GROUP_NAVIGATION, S.HIDE_CREATE_TAB, null, Prefs.HIDE_CREATE_TAB),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.NEW_PROFILE, S.NEW_PROFILE_DESC, Prefs.NEW_PROFILE),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.ACCOUNT_DATE, S.ACCOUNT_DATE_DESC, Prefs.ACCOUNT_DATE),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.HIDE_INBOX_STORIES, S.HIDE_INBOX_STORIES_DESC, Prefs.HIDE_INBOX_STORIES),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.HIDE_INBOX_SUGGESTED, S.HIDE_INBOX_SUGGESTED_DESC, Prefs.HIDE_INBOX_SUGGESTED),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.MESSAGE_TIME, S.MESSAGE_TIME_DESC, Prefs.MESSAGE_TIME),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.READ_ALL, S.READ_ALL_DESC, Prefs.READ_ALL),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.KEEP_UNSENT, S.KEEP_UNSENT_DESC, Prefs.KEEP_UNSENT),
            Setting(Category.INTERFACE, S.GROUP_PROFILE, S.EXTRA_CHAT_ARCHIVE, null, Prefs.EXTRA_CHAT_ARCHIVE),
            Setting(Category.SOCIAL, null, S.COPY_COMMENT, S.COPY_COMMENT_DESC, Prefs.COPY_COMMENT_TEXT),
            Setting(Category.SOCIAL, null, S.AUTO_TRANSLATE, S.AUTO_TRANSLATE_DESC, Prefs.AUTO_TRANSLATE),
            Setting(Category.SOCIAL, null, S.EXTRA_FAVORITES, S.EXTRA_FAVORITES_DESC, Prefs.EXTRA_FAVORITES),
            Setting(Category.SOCIAL, null, S.EXTRA_COMMENT_MEDIA, S.EXTRA_COMMENT_MEDIA_DESC, Prefs.EXTRA_COMMENT_MEDIA),
            Setting(Category.SOCIAL, null, S.EXTRA_COMMENT_TOOLS, null, Prefs.EXTRA_COMMENT_TOOLS),
            Setting(Category.SOCIAL, null, S.COMMENT_PHOTOS, S.COMMENT_PHOTOS_DESC, Prefs.COMMENT_PHOTOS),
            Setting(Category.SOCIAL, null, S.AUTHOR_REGION, S.AUTHOR_REGION_DESC, Prefs.AUTHOR_REGION),
            Setting(Category.SOCIAL, null, S.REGION_DETAILS, S.REGION_DETAILS_DESC, Prefs.REGION_DETAILS),
            Setting(Category.SOCIAL, null, S.COMMENT_HANDLE, S.COMMENT_HANDLE_DESC, Prefs.COMMENT_HANDLE),
            Setting(Category.SOCIAL, null, S.COMMENT_NO_LIMIT, S.COMMENT_NO_LIMIT_DESC, Prefs.COMMENT_NO_LIMIT),
            Setting(Category.SOCIAL, null, S.COPY_PROFILE, S.COPY_PROFILE_DESC, Prefs.COPY_PROFILE),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.NO_WATERMARK, null, Prefs.NO_WATERMARK),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.DOWNLOAD_ANY, S.DOWNLOAD_ANY_DESC, Prefs.DOWNLOAD_ANY),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.QUALITY_PICKER, S.QUALITY_PICKER_DESC, Prefs.QUALITY_PICKER),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.SAVE_ALL_PHOTOS, S.SAVE_ALL_PHOTOS_DESC, Prefs.SAVE_ALL_PHOTOS),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.COMMENT_MEDIA, S.COMMENT_MEDIA_DESC, Prefs.COMMENT_MEDIA),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.STORY_DOWNLOAD, S.STORY_DOWNLOAD_DESC, Prefs.STORY_DOWNLOAD),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.AVATAR_DOWNLOAD, S.AVATAR_DOWNLOAD_DESC, Prefs.AVATAR_DOWNLOAD),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.LIVE_RECORD, S.LIVE_RECORD_DESC, Prefs.LIVE_RECORD),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.OFFLINE_MORE, S.OFFLINE_MORE_DESC, Prefs.OFFLINE_MORE),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.CHAT_STICKER, S.CHAT_STICKER_DESC, Prefs.CHAT_STICKER),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.HD_UPLOAD, S.HD_UPLOAD_DESC, Prefs.HD_UPLOAD),
            Setting(Category.SHARING, S.GROUP_MEDIA, S.UPLOAD_ORIGINAL, S.UPLOAD_ORIGINAL_DESC, Prefs.UPLOAD_ORIGINAL),
            Setting(Category.SHARING, S.GROUP_LINKS, S.CLEAN_LINKS, S.CLEAN_LINKS_DESC, Prefs.CLEAN_LINKS),
            Setting(Category.SHARING, S.GROUP_LINKS, S.EXTERNAL_BROWSER, S.EXTERNAL_BROWSER_DESC, Prefs.EXTERNAL_BROWSER),
            Setting(Category.SHARING, S.GROUP_LINKS, S.BIO_LINKS, S.BIO_LINKS_DESC, Prefs.BIO_LINKS),
            Setting(Category.SHARING, S.GROUP_LINKS, S.COMMENT_ACTIONS, S.COMMENT_ACTIONS_DESC, Prefs.COMMENT_ACTIONS),
            Setting(Category.SHARING, S.GROUP_LINKS, S.MESSAGE_LINKS, S.MESSAGE_LINKS_DESC, Prefs.MESSAGE_LINKS),
            Setting(Category.SHARING, S.GROUP_LINKS, S.SCREENSHOTS, S.SCREENSHOTS_DESC, Prefs.SCREENSHOTS),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_STORIES, S.GHOST_STORIES_DESC, Prefs.GHOST_STORIES),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_HIGHLIGHTS, S.GHOST_HIGHLIGHTS_DESC, Prefs.GHOST_HIGHLIGHTS),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_PROFILE, S.GHOST_PROFILE_DESC, Prefs.GHOST_PROFILE),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_POSTS, S.GHOST_POSTS_DESC, Prefs.GHOST_POSTS),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_TYPING, S.GHOST_TYPING_DESC, Prefs.GHOST_TYPING),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_ONLINE, S.GHOST_ONLINE_DESC, Prefs.GHOST_ONLINE),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.GHOST_READ, S.GHOST_READ_DESC, Prefs.GHOST_READ),
            Setting(Category.GHOST, S.GROUP_INVISIBLE, S.READ_ON_REPLY, S.READ_ON_REPLY_DESC, Prefs.READ_ON_REPLY),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.PRE_LAUNCH_GUARD, S.PRE_LAUNCH_GUARD_DESC, Prefs.PRE_LAUNCH_GUARD),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.BLOCK_LOCATION, S.BLOCK_LOCATION_DESC, Prefs.BLOCK_LOCATION),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.FAKE_GPS, S.FAKE_GPS_DESC, Prefs.FAKE_GPS),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.HIDE_WIFI, S.HIDE_WIFI_DESC, Prefs.HIDE_WIFI),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.HIDE_VPN, S.HIDE_VPN_DESC, Prefs.HIDE_VPN),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.UNMETERED_NETWORK, S.UNMETERED_NETWORK_DESC, Prefs.UNMETERED_NETWORK),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.HIDE_IME, S.HIDE_IME_DESC, Prefs.HIDE_IME),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.SPOOF_ANDROID_ID, S.SPOOF_ANDROID_ID_DESC, Prefs.SPOOF_ANDROID_ID),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.HIDE_ROOT, S.HIDE_ROOT_DESC, Prefs.HIDE_ROOT),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.NO_MOTION_SENSORS, S.NO_MOTION_SENSORS_DESC, Prefs.NO_MOTION_SENSORS),
            Setting(Category.GHOST, S.GROUP_DEVICE, S.HIDE_PASSKEY, S.HIDE_PASSKEY_DESC, Prefs.HIDE_PASSKEY),
            Setting(Category.GHOST, S.GROUP_ANALYTICS, S.NO_TRACKERS, S.NO_TRACKERS_DESC, Prefs.NO_TRACKERS),
            Setting(Category.GHOST, S.GROUP_ANALYTICS, S.NO_TIKTOK_ANALYTICS, S.NO_TIKTOK_ANALYTICS_DESC, Prefs.NO_TIKTOK_ANALYTICS),
            Setting(Category.REGION, null, S.REGION_LANGUAGE, S.REGION_LANGUAGE_DESC, Prefs.REGION_LANGUAGE),
            Setting(Category.REGION, null, S.FEED_REGION_OWN, S.FEED_REGION_OWN_DESC, Prefs.FEED_REGION_OWN),
            Setting(Category.STREAKS, null, S.AUTO_STREAK, S.AUTO_STREAK_DESC, Prefs.AUTO_STREAK),
            Setting(Category.ACCOUNT, null, S.BLOCK_HOLD_REPOST, S.BLOCK_HOLD_REPOST_DESC, Prefs.BLOCK_HOLD_REPOST),
            Setting(Category.ACCOUNT, null, S.COMMENT_REPOSTS, S.COMMENT_REPOSTS_DESC, Prefs.COMMENT_REPOSTS),
            Setting(Category.ACCOUNT, null, S.SELF_REPOST, S.SELF_REPOST_DESC, Prefs.SELF_REPOST),
            Setting(Category.LAB, null, S.NO_LOGIN_WALL, S.NO_LOGIN_WALL_DESC, Prefs.NO_LOGIN_WALL),
            Setting(Category.LAB, null, S.NO_HASHTAG_LIMIT, S.NO_HASHTAG_LIMIT_DESC, Prefs.NO_HASHTAG_LIMIT),
            Setting(Category.LAB, null, S.CAMERA_EXTRAS, S.CAMERA_EXTRAS_DESC, Prefs.CAMERA_EXTRAS),
            Setting(Category.LAB, null, S.AB_LAB, S.AB_LAB_DESC, Prefs.AB_LAB)
        )

        internal val BETA_KEYS = setOf(
            Prefs.NO_LOGIN_WALL, Prefs.BLOCK_LOCATION, Prefs.HIDE_VPN, Prefs.SPOOF_ANDROID_ID,
            Prefs.UNMUTE, Prefs.SELF_REPOST, Prefs.HD_UPLOAD, Prefs.GHOST_ONLINE, Prefs.GHOST_READ,
            Prefs.COMMENT_PHOTOS, Prefs.NO_HASHTAG_LIMIT, Prefs.CAMERA_EXTRAS, Prefs.HIDE_ROOT, Prefs.PIP_FEED,
            Prefs.PREFER_H264, Prefs.PHOTO_BEST, Prefs.NO_MOTION_SENSORS, Prefs.NO_TIKTOK_ANALYTICS, Prefs.UPLOAD_ORIGINAL,
            Prefs.FEED_REGION_OWN, Prefs.KEEP_UNSENT, Prefs.ACCOUNT_DATE, Prefs.LIVE_RECORD, Prefs.COMMENT_NO_LIMIT,
            Prefs.CLASSIC_EMOJI, Prefs.OFFLINE_MORE
        )

        internal val FEATURE_TITLES = arrayOf(
            arrayOf("profile menu", "MOD_SETTINGS"),
            arrayOf("navigation bars", "GROUP_NAVIGATION"),
            arrayOf("feed filter", "ADS"),
            arrayOf("search ads", "PROMO"),
            arrayOf("rendered ads", "ADS"),
            arrayOf("startup ads", "ADS"),
            arrayOf("LIVE button", "LIVE"),
            arrayOf("seekbar", "SEEKBAR"),
            arrayOf("remember clear display", "REMEMBER_CLEAN"),
            arrayOf("edge speed", "HOLD_SPEED"),
            arrayOf("resume position", "RESUME_POSITION"),
            arrayOf("playback speed", "REMEMBER_SPEED"),
            arrayOf("downloads plus", "QUALITY_PICKER"),
            arrayOf("auto-scroll", "AUTO_SCROLL"),
            arrayOf("comment media", "COMMENT_MEDIA"),
            arrayOf("comment copy", "COPY_COMMENT"),
            arrayOf("external browser", "EXTERNAL_BROWSER"),
            arrayOf("interface", "HIDE_INBOX_STORIES"),
            arrayOf("overlay", "OVERLAY_OPACITY"),
            arrayOf("accent color", "ACCENT"),
            arrayOf("seen videos", "HIDE_SEEN"),
            arrayOf("author region", "AUTHOR_REGION"),
            arrayOf("comment author", "COMMENT_HANDLE"),
            arrayOf("comment limit", "COMMENT_NO_LIMIT"),
            arrayOf("offline videos", "OFFLINE_MORE"),
            arrayOf("exact time", "EXACT_TIME"),
            arrayOf("exact counts", "EXACT_COUNTS"),
            arrayOf("keep brightness", "KEEP_BRIGHTNESS"),
            arrayOf("device checks", "HIDE_ROOT"),
            arrayOf("playback quality", "PREFER_H264"),
            arrayOf("photo quality", "PHOTO_BEST"),
            arrayOf("trackers", "NO_TRACKERS"),
            arrayOf("analytics", "NO_TIKTOK_ANALYTICS"),
            arrayOf("comment translation", "AUTO_TRANSLATE"),
            arrayOf("downloads", "NO_WATERMARK"),
            arrayOf("clean links", "CLEAN_LINKS"),
            arrayOf("invisible mode", "SECTION_GHOST"),
            arrayOf("region", "REGION"),
            arrayOf("recommendation", "REGION_LANGUAGE"),
            arrayOf("A/B overrides", "AB_LAB_TITLE"),
            arrayOf("auto streaks", "AUTO_STREAK"),
            arrayOf("streak sticker", "STREAK_STICKER"),
            arrayOf("friend card", "ACQUAINTANCES"),
            arrayOf("unmute", "UNMUTE"),
            arrayOf("font", "FONT"),
            arrayOf("privacy", "SECTION_PRIVACY"),
            arrayOf("launch guard", "PRE_LAUNCH_GUARD"),
            arrayOf("refresh rate", "REFRESH_RATE"),
            arrayOf("story download", "STORY_DOWNLOAD"),
            arrayOf("avatar download", "AVATAR_DOWNLOAD"),
            arrayOf("message time", "MESSAGE_TIME"),
            arrayOf("chat menu", "CHAT_STICKER"),
            arrayOf("hd upload", "HD_UPLOAD"),
            arrayOf("read receipts", "GHOST_READ"),
            arrayOf("read all", "READ_ALL"),
            arrayOf("unsent messages", "KEEP_UNSENT"),
            arrayOf("double tap like", "DOUBLE_TAP_ACTION"),
            arrayOf("hold repost", "BLOCK_HOLD_REPOST"),
            arrayOf("LIVE record", "LIVE_RECORD")
        )

        private fun searchIndex(): List<SearchRow> {
            val index = ArrayList<SearchRow>()
            for (setting in SETTINGS) {
                val category = setting.category
                if (Prefs.REGION_LANGUAGE == setting.key) index.add(SearchRow(category, S.REGION, null))
                if (Prefs.AUTO_SCROLL == setting.key) index.add(SearchRow(category, S.DOUBLE_TAP_ACTION, null))
                index.add(SearchRow(setting))
                for (title in SettingsSearch.related(setting.key)) {
                    index.add(SearchRow(category, title, setting.title))
                }
                if (Prefs.SELF_REPOST == setting.key) index.add(SearchRow(category, S.REPOST_PURGE, null))
            }
            for (title in arrayOf(
                S.STATUS_TITLE, S.VERSION, S.UPDATE_CHECK, S.UPDATE_CHECK_NOW,
                S.BACKUP_EXPORT, S.BACKUP_IMPORT, S.SOURCE_CODE, S.BUG_REPORT, S.RESET_ALL
            )) {
                index.add(SearchRow(null, title, null))
            }
            return index
        }
    }
}
