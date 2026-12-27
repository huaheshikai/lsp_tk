package com.eigenlux.roamer.media

import android.app.Activity
import android.app.ActivityManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.Palette
import java.util.function.Consumer
import kotlin.math.roundToInt

/** Choose original photos using separate low-resolution previews. Nothing is saved on a tile tap. */
class PhotoPicker(
    private val host: Activity,
    items: List<DownloadModels.Item>,
    private val save: Save,
    private val cancel: Runnable,
    private val loader: Loader
) {
    fun interface Save {
        fun submit(items: List<DownloadModels.Item>): Boolean
    }

    interface Loader {
        fun load(position: Int, urls: List<String>, display: Consumer<Bitmap?>): Runnable?
        fun close()
    }

    private val selection = PhotoSelection(items)
    private lateinit var grid: GridView
    private lateinit var all: TextView
    private lateinit var download: TextView
    private var closed = false
    private var submitted = false
    private lateinit var palette: Palette

    fun dismissed() {
        if (closed) return
        closed = true
        try {
            loader.close()
        } finally {
            if (!submitted) cancel.run()
        }
    }

    fun build(sheet: LinearLayout, colors: Palette, close: Runnable): View {
        palette = colors
        val bar = FrameLayout(host)
        val title = label(I18n.get(S.DL_PICK_PHOTOS), 17)
        title.setPadding(dp(50f), dp(8f), dp(50f), dp(8f))
        if (Build.VERSION.SDK_INT >= 28) title.isAccessibilityHeading = true
        bar.addView(title, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
        val dismiss = ImageView(host).apply {
            setImageDrawable(Glyph(Glyph.Kind.CLOSE, colors.textPrimary, dp(22f)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = I18n.get(S.CLOSE_PANEL)
            setOnClickListener(Safe.click("photo picker") { close.run() })
        }
        bar.addView(dismiss, FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.CENTER_VERTICAL or Gravity.END))
        sheet.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val columns = (host.resources.configuration.screenWidthDp / 112).coerceIn(3, 6)
        val gap = dp(3f)
        grid = object : GridView(host) {
            override fun onMeasure(width: Int, height: Int) {
                val available = MeasureSpec.getSize(width) - paddingLeft - paddingRight
                val size = maxOf(1, (available - gap * (columns - 1)) / columns)
                val rows = (selection.photos.size + columns - 1) / columns
                val desired = rows * tileHeight(size) + (rows - 1) * gap
                var limit = (resources.displayMetrics.heightPixels * 0.57f).roundToInt()
                if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) {
                    limit = minOf(limit, maxOf(0, MeasureSpec.getSize(height) - dp(80f)))
                }
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(minOf(desired, limit), MeasureSpec.EXACTLY))
            }
        }
        grid.setPadding(dp(12f), 0, dp(12f), 0)
        grid.numColumns = columns
        grid.stretchMode = GridView.STRETCH_COLUMN_WIDTH
        grid.horizontalSpacing = gap
        grid.verticalSpacing = gap
        grid.isVerticalScrollBarEnabled = false
        grid.selector = ColorDrawable(0)
        grid.adapter = Pictures()
        grid.setOnItemClickListener { _, _, position, _ ->
            if (closed || submitted) return@setOnItemClickListener
            selection.toggle(position)
            refresh()
        }
        sheet.addView(grid, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val actions = LinearLayout(host).apply {
            gravity = Gravity.CENTER_VERTICAL
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(12f), dp(12f), dp(12f), 0)
        }
        all = label("", 15).apply {
            background = button(colors.field)
            setOnClickListener(Safe.click("photo picker") {
                if (closed || submitted) return@click
                selection.toggleAll()
                refresh()
            })
        }
        download = label("", 15).apply {
            setOnClickListener(Safe.click("photo picker") {
                if (closed || submitted || selection.count() == 0 || host.isFinishing || host.isDestroyed) return@click
                submitted = true
                var accepted = false
                try {
                    accepted = save.submit(selection.selected())
                } finally {
                    submitted = accepted
                    if (accepted) close.run()
                }
            })
        }
        val first = LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply { marginEnd = dp(8f) }
        actions.addView(all, first)
        actions.addView(download, LinearLayout.LayoutParams(0, MATCH_PARENT, 1.12f))
        sheet.addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        refresh()
        return grid
    }

    private fun refresh() {
        all.text = I18n.get(if (selection.all()) S.PICK_NONE else S.PICK_ALL)
        val count = selection.count()
        download.text = String.format(I18n.labelLocale(), I18n.get(S.PICK_DOWNLOAD), count)
        val ready = count > 0
        download.isEnabled = ready
        download.setTextColor(if (ready) 0xFFFFFFFF.toInt() else palette.textTertiary)
        download.background = button(if (ready) palette.accent else palette.field)
        for (i in 0 until grid.childCount) {
            val view = grid.getChildAt(i)
            if (view is Tile) view.sync()
        }
    }

    private fun label(value: String, sp: Int): TextView = TextView(host).apply {
        gravity = Gravity.CENTER
        text = value
        setTextColor(palette.textPrimary)
        textSize = sp.toFloat()
        typeface = Fonts.bold(host)
        minHeight = dp(48f)
        setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
        includeFontPadding = false
    }

    private fun button(color: Int): RippleDrawable {
        val fill = GradientDrawable().apply {
            cornerRadius = dp(10f).toFloat()
            setColor(color)
        }
        return RippleDrawable(ColorStateList.valueOf(0x22000000), fill, null)
    }

    private fun dp(value: Float): Int = (host.resources.displayMetrics.density * value).roundToInt()

    private inner class Pictures : BaseAdapter() {
        override fun getCount(): Int = selection.photos.size
        override fun getItem(position: Int): DownloadModels.Item = selection.photos[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun hasStableIds(): Boolean = true
        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val tile = if (recycled is Tile) recycled else Tile()
            tile.bind(position)
            return tile
        }
    }

    /** The row and its index are checked again when a late image arrives after a fast scroll. */
    private inner class Tile : ImageView(host) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Fonts.bold(host)
            textAlign = Paint.Align.CENTER
        }
        private val tick = Glyph(Glyph.Kind.CHECK, 0xFFFFFFFF.toInt(), dp(15f))
        private val missing = Glyph(Glyph.Kind.IMAGE, palette.textSecondary, dp(27f))
        private val badge = RectF()
        private var position = -1
        private var generation = 0
        private var stop: Runnable? = null
        private var unavailable = false
        private var checked = false
        private var number = ""

        init {
            scaleType = ScaleType.CENTER_CROP
            setBackgroundColor(palette.field)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            isFocusable = false
        }

        override fun onMeasure(width: Int, height: Int) {
            val size = MeasureSpec.getSize(width)
            setMeasuredDimension(size, tileHeight(size))
        }

        fun bind(index: Int) {
            if (position != index) {
                reset()
                position = index
                number = String.format(I18n.labelLocale(), "%d", index + 1)
                description()
            }
            sync()
            if (isAttachedToWindow) request()
        }

        private fun request() {
            if (closed || position < 0 || drawable != null || unavailable || stop != null) return
            val request = ++generation
            val index = position
            stop = loader.load(index, selection.photos[index].previews) { image ->
                if (closed || request != generation || index != position) return@load
                unavailable = image == null
                setImageBitmap(image)
                description()
                invalidate()
            }
        }

        private fun description() {
            val label = String.format(I18n.labelLocale(), I18n.get(S.PICK_POSITION), position + 1, selection.photos.size)
            contentDescription = if (unavailable) "$label. ${I18n.get(S.PICK_NO_PREVIEW)}" else label
        }

        fun sync() {
            checked = selection.has(position)
            isActivated = checked
            invalidate()
        }

        private fun reset() {
            generation++
            stop?.run()
            stop = null
            setImageDrawable(null)
            unavailable = false
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            request()
        }

        override fun onDetachedFromWindow() {
            reset()
            super.onDetachedFromWindow()
        }

        override fun onInitializeAccessibilityNodeInfo(node: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(node)
            node.className = "android.widget.CheckBox"
            node.isCheckable = true
            node.isChecked = checked
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width
            val h = height
            if (position < 0) return
            val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
            if (unavailable) {
                val half = dp(14f)
                missing.setBounds(w / 2 - half, h / 2 - half, w / 2 + half, h / 2 + half)
                missing.draw(canvas)
            }
            if (checked) canvas.drawColor(0x31000000)
            val x = (if (rtl) dp(18f) else w - dp(18f)).toFloat()
            val y = dp(18f).toFloat()
            val r = dp(10f).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = if (checked) palette.accent else 0x44000000
            canvas.drawCircle(x, y, r, paint)
            paint.color = 0xFFFFFFFF.toInt()
            paint.strokeWidth = dp(1.5f).toFloat()
            paint.style = Paint.Style.STROKE
            canvas.drawCircle(x, y, r, paint)
            if (checked) {
                val half = dp(7f)
                tick.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
                tick.draw(canvas)
            }
            paint.style = Paint.Style.FILL
            paint.textSize = dp(12f).toFloat()
            val badgeWidth = maxOf(dp(21f).toFloat(), paint.measureText(number) + dp(10f))
            val start = if (rtl) w - badgeWidth - dp(6f) else dp(6f).toFloat()
            badge.set(start, (h - dp(25f)).toFloat(), start + badgeWidth, (h - dp(6f)).toFloat())
            paint.color = 0x8C000000.toInt()
            canvas.drawRoundRect(badge, dp(5f).toFloat(), dp(5f).toFloat(), paint)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawText(number, badge.centerX(), badge.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }

    companion object {
        @JvmStatic
        fun show(host: Activity?, items: List<DownloadModels.Item>?, save: Save, cancel: Runnable): Boolean {
            if (host == null || host.isFinishing || host.isDestroyed || items == null || !PhotoSelection.available(items)) {
                return false
            }
            val memory = host.getSystemService(ActivityManager::class.java)
            val loader = PhotoPreviews(memory != null && memory.isLowRamDevice)
            return try {
                DownloadSheet.showPhotos(host, PhotoPicker(host, items, save, cancel, loader))
                true
            } catch (_: RuntimeException) {
                loader.close()
                false
            } catch (_: LinkageError) {
                loader.close()
                false
            }
        }

        private fun tileHeight(size: Int): Int = (size * 1.24f).roundToInt()
    }
}
