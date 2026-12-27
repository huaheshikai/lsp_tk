package com.eigenlux.roamer.playback

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.method.DigitsKeyListener
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.CheckedTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.Palette
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The list edits TikTok's speed choices. A single custom value has its own small numeric editor. */
class SpeedSheet(
    context: Context,
    private val palette: Palette,
    private val locale: Locale,
    close: Runnable,
) : LinearLayout(context) {

    private val speeds = SpeedInput(Prefs.text(Prefs.SPEEDS), Prefs.on(Prefs.SPEED_3X))
    private val title: TextView
    private val add: TextView
    private val reset: TextView
    private val inlineActionWidth: Int
    private val dismiss: ImageView
    private val list: ListView
    private val rows = Rows()
    private val actions: LinearLayout
    private var editor: LinearLayout? = null
    private var number: EditText? = null

    init {
        orientation = VERTICAL
        val top = FrameLayout(context)
        title = text(I18n.get(S.SPEEDS), 17f, Fonts.bold(context), palette.textPrimary).apply {
            gravity = Gravity.CENTER
            setPadding(dp(56f), dp(6f), dp(56f), dp(6f))
            minHeight = dp(48f)
        }
        top.addView(title, FrameLayout.LayoutParams(-1, -2))
        dismiss = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER
            setImageDrawable(Glyph(Glyph.Kind.CLOSE, palette.textPrimary, dp(24f)))
            contentDescription = I18n.get(S.CLOSE_PANEL)
            background = press()
            setOnClickListener(Safe.click("close speeds") {
                if (editing()) showChoices() else close.run()
            })
        }
        val target = FrameLayout.LayoutParams(dp(48f), dp(48f), Gravity.END or Gravity.CENTER_VERTICAL).apply {
            marginEnd = dp(7f)
        }
        top.addView(dismiss, target)
        addView(top, LayoutParams(-1, -2))
        divider()

        list = object : ListView(context) {
            override fun onMeasure(width: Int, height: Int) {
                if (MeasureSpec.getMode(height) == MeasureSpec.EXACTLY) {
                    super.onMeasure(width, height)
                    return
                }
                val screen = resources.displayMetrics.heightPixels
                var available = minOf(screen * 3 / 5, screen - dp(176f))
                if (MeasureSpec.getMode(height) != MeasureSpec.UNSPECIFIED) {
                    available = minOf(available, MeasureSpec.getSize(height))
                }
                val limit = if (available < dp(48f)) maxOf(0, available) else (available / dp(48f)) * dp(48f)
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
            }
        }.apply {
            selector = ColorDrawable(0)
            isVerticalScrollBarEnabled = false
            divider = null
            adapter = rows
            setOnItemClickListener { _, view, position, _ ->
                Safe.run("select speed") {
                    if (position < 0 || position >= rows.count) return@run
                    if (!speeds.toggle(rows.getItem(position))) {
                        Toast.makeText(context, I18n.get(S.SPEED_KEEP_ONE), Toast.LENGTH_SHORT).show()
                        return@run
                    }
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    save()
                }.run()
            }
        }
        addView(list, LayoutParams(-1, -2, 1f))

        actions = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(8f), dp(2f), dp(8f), 0)
        }
        add = action(I18n.get(S.SPEED_ADD), palette.textPrimary).apply {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Glyph(Glyph.Kind.PLUS, palette.textPrimary, dp(20f)),
                null,
                null,
                null,
            )
            compoundDrawablePadding = dp(10f)
            setOnClickListener(Safe.click("new speed") { showEditor() })
        }
        actions.addView(add, LayoutParams(0, -2, 1f))
        reset = action(I18n.get(S.SPEED_RESET), palette.textSecondary).apply {
            setOnClickListener(Safe.click("reset speeds") {
                speeds.reset()
                save()
                list.setSelection(0)
            })
        }
        actions.addView(reset, LayoutParams(-2, -2))
        inlineActionWidth = actions.paddingStart + actions.paddingEnd + actionWidth(add) + actionWidth(reset)
        divider()
        addView(actions, LayoutParams(-1, -2))
        updateReset()
    }

    override fun onMeasure(width: Int, height: Int) {
        val stack = MeasureSpec.getMode(width) != MeasureSpec.UNSPECIFIED &&
            MeasureSpec.getSize(width) < inlineActionWidth
        if (stack != (actions.orientation == VERTICAL)) {
            actions.orientation = if (stack) VERTICAL else HORIZONTAL
            actions.gravity = if (stack) Gravity.CENTER else Gravity.CENTER_VERTICAL
            val params = add.layoutParams as LayoutParams
            params.width = if (stack) LayoutParams.WRAP_CONTENT else 0
            params.weight = if (stack) 0f else 1f
        }
        super.onMeasure(width, height)
    }

    private fun save() {
        Prefs.setText(Prefs.SPEEDS, speeds.stored())
        rows.notifyDataSetChanged()
        updateReset()
    }

    private fun updateReset() {
        reset.isEnabled = !speeds.isNative()
        reset.alpha = if (speeds.isNative()) 0.48f else 1f
    }

    private fun divider() {
        val line = View(context)
        line.setBackgroundColor(palette.hairline)
        addView(line, LayoutParams(-1, maxOf(1, dp(0.5f))))
    }

    private fun text(value: String, size: Float, face: Typeface, color: Int): TextView = TextView(context).apply {
        text = value
        textSize = size
        typeface = face
        setTextColor(color)
    }

    private fun action(value: String, color: Int): TextView =
        text(value, 16f, Fonts.semibold(context), color).apply {
            minHeight = dp(52f)
            setPaddingRelative(dp(12f), dp(10f), dp(12f), dp(10f))
            gravity = Gravity.CENTER
            background = press()
        }

    private fun press(): Drawable =
        RippleDrawable(ColorStateList.valueOf(palette.pressed), null, ColorDrawable(Color.WHITE))

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).roundToInt()

    private inner class Rows : BaseAdapter() {
        override fun getCount(): Int = speeds.options.size
        override fun getItem(position: Int): Float = speeds.options[position]
        override fun getItemId(position: Int): Long = java.lang.Float.floatToIntBits(getItem(position)).toLong()
        override fun hasStableIds(): Boolean = true

        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            val row = (recycled as? SpeedRow) ?: SpeedRow()
            val speed = getItem(position)
            val selected = speeds.checked(speed)
            val value = SpeedInput.label(speed, locale)
            if (speed == 1f) {
                val normal = SpannableString("$value   ${I18n.get(S.SPEED_NORMAL)}")
                normal.setSpan(ForegroundColorSpan(palette.textSecondary), value.length, normal.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                normal.setSpan(RelativeSizeSpan(0.85f), value.length, normal.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                row.text = normal
            } else {
                row.text = value
            }
            row.isChecked = selected
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, if (selected) row.on else row.off, null)
            return row
        }
    }

    private inner class SpeedRow : CheckedTextView(this@SpeedSheet.context, null, 0) {
        val on: Drawable = mark(true)
        val off: Drawable = mark(false)

        init {
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            typeface = Fonts.semibold(context)
            textSize = 17f
            setTextColor(palette.textPrimary)
            setPaddingRelative(dp(20f), dp(10f), dp(20f), dp(10f))
            minHeight = dp(48f)
            compoundDrawablePadding = dp(12f)
            background = press()
        }

        private fun mark(chosen: Boolean): Drawable {
            val circle = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setSize(dp(22f), dp(22f))
            }
            if (!chosen) {
                circle.setStroke(dp(1.5f), if (palette.dark) 0xFF707275.toInt() else 0xFFB7B8BE.toInt())
                return circle
            }
            circle.setColor(palette.accent)
            val ink = if (Color.luminance(palette.accent) > 0.55f) Color.BLACK else Color.WHITE
            return LayerDrawable(arrayOf(circle, Glyph(Glyph.Kind.CHECK, ink, dp(16f)))).apply {
                setLayerInset(1, dp(3f), dp(3f), dp(3f), dp(3f))
            }
        }
    }

    fun editing(): Boolean = editor?.visibility == VISIBLE

    private fun showEditor() {
        if (editor == null) createEditor()
        title.text = I18n.get(S.SPEED_ADD)
        dismiss.contentDescription = I18n.get(S.BACK)
        list.visibility = GONE
        actions.visibility = GONE
        editor?.visibility = VISIBLE
        val field = number ?: return
        field.setText("")
        field.requestFocus()
        field.post(Safe.run("speed keyboard") {
            if (!isAttachedToWindow || !editing()) return@run
            context.getSystemService(InputMethodManager::class.java)
                ?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        })
    }

    private fun createEditor() {
        val ctx = context
        val panel = LinearLayout(ctx).apply {
            orientation = VERTICAL
            setPadding(dp(20f), dp(12f), dp(20f), dp(4f))
        }
        val line = LinearLayout(ctx).apply { gravity = Gravity.CENTER_VERTICAL }
        val field = EditText(ctx).apply {
            background = null
            setSingleLine(true)
            textSize = 26f
            typeface = Fonts.semibold(ctx)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            hint = SpeedInput.localize("1.75", locale)
            keyListener = DigitsKeyListener.getInstance("0123456789.,٠١٢٣٤٥٦٧٨٩٫۰۱۲۳۴۵۶۷۸۹０１２３４５６７８９，．")
            setRawInputType(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(12))
            minHeight = dp(52f)
            setPadding(0, 0, 0, 0)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            contentDescription = I18n.get(S.SPEED_ADD)
        }
        line.addView(field, LayoutParams(0, -2, 1f))
        val confirm = action(I18n.get(S.SPEED_CONFIRM), palette.accent).apply {
            maxWidth = resources.displayMetrics.widthPixels / 2
        }
        line.addView(confirm, LayoutParams(-2, -2))
        panel.addView(line, LayoutParams(-1, -2))
        val range = String.format(
            locale,
            I18n.get(S.SPEEDS_FOOTER),
            SpeedInput.label(0.25f, locale),
            SpeedInput.label(3f, locale),
        )
        val note = text(range, 14f, Fonts.regular(ctx), palette.textSecondary).apply {
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
            setPadding(0, dp(4f), 0, dp(12f))
        }
        panel.addView(note, LayoutParams(-1, -2))
        addView(panel, LayoutParams(-1, -2))
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val value = SpeedInput.single(s?.toString())
                val duplicate = speeds.checked(value)
                val valid = value.isFinite() && !duplicate
                note.text = if (duplicate) I18n.get(S.SPEED_DUPLICATE) else range
                confirm.isEnabled = valid
                confirm.alpha = if (valid) 1f else 0.45f
            }
        })
        confirm.setOnClickListener(Safe.click("add speed") {
            val value = SpeedInput.single(field.text.toString())
            if (!speeds.add(value)) return@click
            save()
            showChoices()
            list.setSelection(maxOf(0, speeds.options.indexOf(value) - 2))
        })
        field.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            if (confirm.isEnabled) confirm.performClick()
            true
        }
        editor = panel
        number = field
    }

    private fun showChoices() {
        val field = number
        if (field != null) {
            context.getSystemService(InputMethodManager::class.java)
                ?.hideSoftInputFromWindow(field.windowToken, 0)
            field.clearFocus()
        }
        editor?.visibility = GONE
        title.text = I18n.get(S.SPEEDS)
        dismiss.contentDescription = I18n.get(S.CLOSE_PANEL)
        list.visibility = VISIBLE
        actions.visibility = VISIBLE
    }

    companion object {
        private fun actionWidth(label: TextView): Int =
            label.compoundPaddingStart + label.compoundPaddingEnd +
                ceil(label.paint.measureText(label.text.toString())).toInt()
    }
}
