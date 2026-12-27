package com.eigenlux.roamer.media

import android.app.Activity
import android.app.ActivityManager
import android.app.Dialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.PowerManager
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.HostIcons
import com.golda.patchertiktok.Palette
import kotlin.math.abs
import kotlin.math.roundToInt

/** The quality picker: a sheet that slides up from the bottom in the module's own colors. */
class DownloadSheet private constructor(private val activity: Activity) {
    class Row(
        @JvmField val title: String,
        @JvmField val detail: String?,
        @JvmField val icon: Glyph.Kind?,
        @JvmField val tile: Int,
        @JvmField val best: Boolean
    ) {
        /** A download arrow at the end; off for rows that are not downloads. */
        @JvmField var arrow: Boolean = true
        @JvmField var image: Drawable? = null
    }

    fun interface Pick {
        fun picked(index: Int)
    }

    private enum class Mode { DEFAULT, FACTS, TEXT }

    private val palette: Palette
    private val dialog: Dialog
    private val sheet: LinearLayout
    private var closing = false
    private var scroll: View? = null
    private val animate: Boolean

    init {
        val memory = activity.getSystemService(ActivityManager::class.java)
        val power = activity.getSystemService(PowerManager::class.java)
        animate = android.animation.ValueAnimator.areAnimatorsEnabled() &&
            (memory == null || !memory.isLowRamDevice) &&
            (power == null || !power.isPowerSaveMode)
        val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        palette = Palette.of(night != Configuration.UI_MODE_NIGHT_NO)
        dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        sheet = DragSheet().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8f), 0, dp(12f))
            val background = GradientDrawable().apply {
                setColor(if (palette.dark) 0xFF1A1A1A.toInt() else palette.card)
                val radius = dp(20f).toFloat()
                cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
            }
            this.background = background
        }
    }

    private fun open(
        heading: String,
        subheading: String?,
        rows: List<Row>,
        pick: Pick,
        dismissed: Runnable?,
        mode: Mode,
        body: String?
    ) {
        val facts = mode == Mode.FACTS
        val textActions = mode == Mode.TEXT
        val handle = View(activity).apply {
            background = GradientDrawable().apply {
                setColor(if (palette.dark) 0xFF4A4A4A.toInt() else 0xFFD6D6D8.toInt())
                cornerRadius = dp(2f).toFloat()
            }
        }
        val handleParams = LinearLayout.LayoutParams(dp(36f), dp(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(10f)
        }
        sheet.addView(handle, handleParams)

        val title = text(heading, 16f, palette.textPrimary, true).apply {
            setPadding(dp(20f), 0, dp(20f), 0)
            isSingleLine = false
            if (facts || textActions) {
                gravity = Gravity.CENTER
                typeface = Fonts.bold(activity)
                textSize = 17f
            }
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        sheet.addView(title)
        if (!TextUtils.isEmpty(subheading)) {
            val sub = text(subheading, 12f, palette.textSecondary, false).apply {
                setPadding(dp(20f), dp(2f), dp(20f), 0)
                if (facts) {
                    isSingleLine = false
                    gravity = Gravity.CENTER
                    textSize = 13f
                }
            }
            sheet.addView(sub)
        }

        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6f), 0, dp(4f))
        }
        if (textActions && body != null) {
            val selection = text(body, 16f, palette.textPrimary, false).apply {
                isSingleLine = false
                setTextIsSelectable(true)
                typeface = Fonts.regular(activity)
                setPadding(dp(20f), dp(12f), dp(20f), dp(16f))
                setLineSpacing(dp(2f).toFloat(), 1f)
            }
            list.addView(selection, LinearLayout.LayoutParams(-1, -2))
        }
        for (index in rows.indices) {
            val item = rows[index]
            val row = when {
                facts -> factRow(item)
                textActions -> textAction(item)
                else -> row(item)
            }
            row.setOnClickListener(Safe.click("download sheet") {
                if (closing) return@click
                pick.picked(index)
                close()
            })
            list.addView(row)
        }
        val content = object : ScrollView(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                var limit = (resources.displayMetrics.heightPixels * (if (facts) 0.65f else 0.55f)).toInt()
                if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) {
                    limit = minOf(limit, maxOf(0, MeasureSpec.getSize(heightSpec) - dp(60f)))
                }
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(list)
        }
        scroll = content
        sheet.addView(content, LinearLayout.LayoutParams(-1, -2))

        val cancel = text(
            if (facts || textActions) I18n.get(I18n.S.CLOSE_PANEL) else activity.getString(android.R.string.cancel),
            15f,
            palette.textPrimary,
            true
        ).apply {
            gravity = Gravity.CENTER
            val pill = GradientDrawable().apply {
                setColor(palette.field)
                cornerRadius = dp(12f).toFloat()
            }
            background = RippleDrawable(ColorStateList.valueOf(palette.pressed), pill, null)
            setOnClickListener(Safe.click("download sheet") { close() })
            minHeight = dp(48f)
        }
        val cancelParams = LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(dp(16f), dp(4f), dp(16f), 0)
        }
        sheet.addView(cancel, cancelParams)

        present(dismissed)
    }

    private fun present(dismissed: Runnable?) {
        dialog.setContentView(sheet)
        dialog.setCanceledOnTouchOutside(true)
        dialog.setOnKeyListener { _, code, event ->
            if (code != KeyEvent.KEYCODE_BACK) return@setOnKeyListener false
            if (event.action == KeyEvent.ACTION_UP) close()
            true
        }
        dialog.setOnDismissListener { dismissed?.run() }
        val window = dialog.window
        if (window != null) {
            window.setBackgroundDrawable(ColorDrawable(0))
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            window.setGravity(Gravity.BOTTOM)
            window.setWindowAnimations(0)
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setDimAmount(0.55f)
        }
        if (animate) sheet.alpha = 0f
        dialog.show()
        if (animate) {
            sheet.post(Safe.run("download sheet") {
                if (closing || !dialog.isShowing) return@run
                sheet.translationY = sheet.height.toFloat()
                sheet.alpha = 1f
                sheet.animate().translationY(0f).setDuration(260)
                    .setInterpolator(PathInterpolator(0.2f, 0.9f, 0.25f, 1f)).start()
            })
        }
    }

    private fun textAction(item: Row): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52f)
            setPadding(dp(20f), dp(9f), dp(20f), dp(9f))
            background = RippleDrawable(
                ColorStateList.valueOf(palette.pressed),
                null,
                ColorDrawable(0xFFFFFFFF.toInt())
            )
        }
        val size = dp(20f)
        val icon = HostIcons.create(activity, if (item.detail != null) "link_fill" else "doc_on_doc_fill", size, palette.icon)
            ?: ImageView(activity).apply { item.icon?.let { setImageDrawable(Glyph(it, palette.icon, size)) } }
        val iconParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = dp(12f) }
        row.addView(icon, iconParams)
        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val title = text(item.title, 15f, palette.textPrimary, true).apply {
            isSingleLine = false
            typeface = Fonts.semibold(activity)
        }
        labels.addView(title)
        if (item.detail != null) {
            val url = text(item.detail, 13f, palette.textSecondary, false).apply {
                textDirection = View.TEXT_DIRECTION_LTR
                isSingleLine = false
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(2f), 0, 0)
            }
            labels.addView(url)
        }
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    /** A plain two-column row for local metadata, without a download action or a coloured tile. */
    private fun factRow(item: Row): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(48f)
            setPadding(dp(20f), dp(7f), dp(20f), dp(7f))
            background = RippleDrawable(
                ColorStateList.valueOf(palette.pressed),
                null,
                ColorDrawable(0xFFFFFFFF.toInt())
            )
        }
        val name = text(item.title, 15f, palette.textSecondary, false).apply {
            isSingleLine = false
            typeface = Fonts.regular(activity)
        }
        val value = text(item.detail, 15f, palette.textPrimary, true).apply {
            isSingleLine = false
            typeface = Fonts.semibold(activity)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            if (item.image != null) {
                setCompoundDrawablesRelativeWithIntrinsicBounds(item.image, null, null, null)
                compoundDrawablePadding = dp(6f)
            }
        }
        // Keep a short value against the trailing edge. Let long dates and large type wrap.
        val width = activity.resources.displayMetrics.widthPixels - dp(40f)
        if (activity.resources.configuration.fontScale > 1.25f || width < dp(280f)) {
            row.orientation = LinearLayout.VERTICAL
            value.gravity = Gravity.START or Gravity.CENTER_VERTICAL
            row.addView(name, LinearLayout.LayoutParams(-1, -2))
            row.addView(value, LinearLayout.LayoutParams(-1, -2))
        } else {
            value.maxWidth = maxOf(dp(112f), (width * 0.58f).roundToInt())
            val left = LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(12f) }
            row.addView(name, left)
            row.addView(value, LinearLayout.LayoutParams(-2, -2))
        }
        return row
    }

    private fun row(item: Row): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52f)
            setPadding(dp(20f), dp(6f), dp(16f), dp(6f))
            background = RippleDrawable(
                ColorStateList.valueOf(palette.pressed),
                null,
                ColorDrawable(0xFFFFFFFF.toInt())
            )
        }
        val tile = ImageView(activity).apply {
            background = GradientDrawable().apply {
                setColor(item.tile)
                cornerRadius = dp(10f).toFloat()
            }
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(item.image ?: item.icon?.let { Glyph(it, 0xFFFFFFFF.toInt(), dp(18f)) })
        }
        val tileParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { marginEnd = dp(12f) }
        row.addView(tile, tileParams)

        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val line = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        line.addView(text(item.title, 15f, palette.textPrimary, true))
        if (item.best) {
            val badge = text(I18n.get(I18n.S.DL_BEST), 11f, 0xFFFFFFFF.toInt(), true).apply {
                background = GradientDrawable().apply {
                    setColor(palette.accent)
                    cornerRadius = dp(8f).toFloat()
                }
                setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
            }
            val badgeParams = LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) }
            line.addView(badge, badgeParams)
        }
        texts.addView(line)
        if (!TextUtils.isEmpty(item.detail)) {
            val detail = text(item.detail, 12f, palette.textSecondary, false).apply {
                setPadding(0, dp(1f), 0, 0)
            }
            texts.addView(detail)
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))

        if (item.arrow) {
            val arrow = ImageView(activity).apply {
                setImageDrawable(Glyph(Glyph.Kind.DOWNLOAD, palette.chevron, dp(18f)))
            }
            row.addView(arrow, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        }
        return row
    }

    private fun close() {
        if (closing) return
        closing = true
        sheet.animate().cancel()
        if (!animate) {
            dialog.dismiss()
            return
        }
        sheet.animate().translationY(sheet.height.toFloat()).setStartDelay(0).setDuration(200)
            .setInterpolator(PathInterpolator(0.4f, 0f, 1f, 1f))
            .withEndAction {
                try {
                    dialog.dismiss()
                } catch (_: RuntimeException) {
                    // The activity went away while the sheet was closing.
                }
            }.start()
    }

    /** Follows the finger when dragged down; a long or quick drag closes it, a short one springs back. */
    private inner class DragSheet : LinearLayout(activity) {
        private val slop = ViewConfiguration.get(activity).scaledTouchSlop
        private var startY = 0f
        private var dragging = false
        private var fromScrolledContent = false
        private var velocity: VelocityTracker? = null

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    dragging = false
                    val s = scroll
                    fromScrolledContent = s != null && s.canScrollVertically(-1) &&
                        event.y >= s.top && event.y < s.bottom
                    track(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    track(event)
                    if (!closing && !fromScrolledContent && event.rawY - startY > slop) {
                        dragging = true
                        startY = event.rawY
                        return true
                    }
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> recycleTracker()
            }
            return false
        }

        override fun performClick(): Boolean = super.performClick()

        override fun onTouchEvent(event: MotionEvent): Boolean {
            track(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    dragging = true
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (dragging) translationY = maxOf(0f, event.rawY - startY)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    var speed = 0f
                    val tracker = velocity
                    if (tracker != null) {
                        tracker.computeCurrentVelocity(1000)
                        speed = tracker.yVelocity
                        recycleTracker()
                    }
                    dragging = false
                    val up = event.actionMasked == MotionEvent.ACTION_UP
                    if (up && abs(event.rawY - startY) <= slop && translationY == 0f) performClick()
                    if (up && (translationY > height * 0.25f || (speed > 1200 && translationY > 0))) {
                        close()
                    } else if (!animate) {
                        translationY = 0f
                    } else {
                        animate().translationY(0f).setStartDelay(0).setDuration(180)
                            .setInterpolator(DecelerateInterpolator()).start()
                    }
                    return true
                }
                else -> return true
            }
        }

        override fun onDetachedFromWindow() {
            recycleTracker()
            super.onDetachedFromWindow()
        }

        private fun recycleTracker() {
            velocity?.recycle()
            velocity = null
        }

        private fun track(event: MotionEvent) {
            val tracker = velocity ?: VelocityTracker.obtain().also { velocity = it }
            val raw = MotionEvent.obtain(event)
            raw.setLocation(event.rawX, event.rawY)
            tracker.addMovement(raw)
            raw.recycle()
        }
    }

    private fun text(value: String?, sp: Float, color: Int, medium: Boolean): TextView = TextView(activity).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        if (medium) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun dp(value: Float): Int = (value * activity.resources.displayMetrics.density).roundToInt()

    companion object {
        const val VIDEO_TILE = 0xFF20D5EC.toInt()
        const val AUDIO_TILE = 0xFF8C6CF5.toInt()
        const val PHOTO_TILE = 0xFFFF9F1A.toInt()
        const val APP_TILE = 0xFF8A8B91.toInt()

        /** Shows the sheet; [dismissed] runs once when it closes, after [pick] if a row was chosen. */
        @JvmStatic
        fun show(
            activity: Activity,
            heading: String,
            subheading: String?,
            rows: List<Row>,
            pick: Pick,
            dismissed: Runnable?
        ) {
            DownloadSheet(activity).open(heading, subheading, rows, pick, dismissed, Mode.DEFAULT, null)
        }

        @JvmStatic
        fun showFacts(activity: Activity, rows: List<Row>, pick: Pick, dismissed: Runnable?) {
            DownloadSheet(activity).open(
                I18n.get(I18n.S.VIDEO_INFO),
                I18n.get(I18n.S.RI_TAP_COPY),
                rows,
                pick,
                dismissed,
                Mode.FACTS,
                null
            )
        }

        @JvmStatic
        fun showText(activity: Activity, title: String, text: String?, rows: List<Row>, pick: Pick) {
            DownloadSheet(activity).open(title, null, rows, pick, null, Mode.TEXT, text)
        }

        @JvmStatic
        fun showPhotos(activity: Activity, picker: PhotoPicker) {
            val modal = DownloadSheet(activity)
            modal.scroll = picker.build(modal.sheet, modal.palette) { modal.close() }
            modal.present { picker.dismissed() }
        }
    }
}
