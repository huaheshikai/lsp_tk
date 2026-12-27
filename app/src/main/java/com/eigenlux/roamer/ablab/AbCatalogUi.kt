package com.eigenlux.roamer.ablab

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.Palette
import com.golda.patchertiktok.Toggle
import java.util.Locale
import java.util.function.Consumer
import java.util.function.Predicate
import java.util.regex.Pattern
import kotlin.math.roundToInt

/** Only rows in the viewport own views. Editing and changing a flag have separate touch targets. */
class AbCatalogUi(
    private val context: Context,
    private val palette: Palette,
    private val edit: Consumer<AbFlagSearch.Hit>,
    private val copy: Consumer<String>,
    private val quick: Predicate<AbFlagSearch.Hit>
) : BaseAdapter() {
    private var pins: Set<String> = emptySet()
    private var scope = 0
    private var hits: List<AbFlagSearch.Hit> = emptyList()

    fun submit(next: List<AbFlagSearch.Hit>, selected: Int, pinned: Set<String>) {
        scope = selected
        pins = pinned
        hits = next
        notifyDataSetChanged()
    }

    // Hit has identity equality. Recycled views from an older result cannot operate on its keys.
    fun owns(hit: AbFlagSearch.Hit?): Boolean = hit != null && hits.contains(hit)

    override fun getCount(): Int = hits.size
    override fun getItem(position: Int): AbFlagSearch.Hit = hits[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
        val row = if (recycled == null) FlagRow() else recycled as FlagRow
        val group = group(position)
        val first = position == 0 || group(position - 1) != group
        val last = position == count - 1 || group(position + 1) != group
        row.bind(getItem(position), first, last, if (first) group else null)
        return row
    }

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).roundToInt()

    private fun label(size: Float, color: Int, face: Typeface, lines: Int): TextView = TextView(context).apply {
        textSize = size
        setTextColor(color)
        typeface = face
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
    }

    private fun group(index: Int): S? {
        if (scope != 0) return null
        val key = getItem(index).key
        if (pins.contains(key)) return S.AB_PINNED
        return AbLabCatalog.featured()[key]?.group
    }

    private inner class FlagRow : LinearLayout(this@AbCatalogUi.context) {
        val heading = label(14f, palette.textSecondary, Fonts.semibold(context), 2)
        val title = label(16f, palette.textPrimary, Fonts.semibold(context), 2)
        val value = label(14f, palette.textSecondary, Fonts.regular(context), 1)
        val body = LinearLayout(context)
        val surface = GradientDrawable()
        val line = Paint()
        val inset = dp(16f)
        var divider = false
        val corners = FloatArray(8)
        val switchButton = FrameLayout(context)
        val toggle = Toggle(context, palette)
        val reset = ImageView(context)
        val arrow = ImageView(context)
        var hit: AbFlagSearch.Hit? = null

        init {
            orientation = VERTICAL
            heading.setPaddingRelative(dp(12f), dp(12f), dp(12f), dp(8f))
            if (Build.VERSION.SDK_INT >= 28) heading.isAccessibilityHeading = true
            addView(heading, LayoutParams(-1, -2))
            body.gravity = Gravity.CENTER_VERTICAL
            body.minimumHeight = dp(54f)
            body.setPaddingRelative(dp(16f), 0, dp(8f), 0)
            surface.setColor(palette.card)
            body.background = RippleDrawable(ColorStateList.valueOf(palette.pressed), surface, null)
            title.setPaddingRelative(0, dp(11f), dp(8f), dp(11f))
            body.addView(title, LayoutParams(0, -2, 1f))
            value.maxWidth = dp(110f)
            value.gravity = Gravity.END or Gravity.CENTER_VERTICAL
            value.setPaddingRelative(dp(2f), 0, dp(4f), 0)
            body.addView(value, LayoutParams(-2, -2))
            arrow.setImageDrawable(Glyph(Glyph.Kind.CHEVRON, palette.chevron, dp(18f)))
            arrow.scaleType = ImageView.ScaleType.CENTER
            body.addView(arrow, LayoutParams(dp(28f), dp(48f)))
            switchButton.addView(toggle, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            toggle.bind(switchButton)
            switchButton.setOnClickListener(Safe.click("ab switch") {
                val current = hit ?: return@click
                if (switchButton.visibility == VISIBLE && quick.test(current)) {
                    toggle.setChecked(!toggle.checked(), true)
                }
            })
            body.addView(switchButton, LayoutParams(dp(64f), dp(52f)))
            reset.setImageDrawable(Glyph(Glyph.Kind.RESET, palette.textPrimary, dp(21f)))
            reset.scaleType = ImageView.ScaleType.CENTER
            reset.background = RippleDrawable(ColorStateList.valueOf(palette.pressed), null, null)
            reset.setOnClickListener(Safe.click("ab reset") {
                val current = hit ?: return@click
                if (reset.visibility == VISIBLE && current.custom != null) quick.test(current)
            })
            body.addView(reset, LayoutParams(dp(48f), dp(48f)))
            body.isFocusable = true
            body.setOnClickListener(Safe.click("ab edit") {
                val current = hit ?: return@click
                edit.accept(current)
            })
            body.setOnLongClickListener {
                val current = hit ?: return@setOnLongClickListener true
                Safe.run("ab copy") { copy.accept(current.key) }.run()
                true
            }
            addView(body, LayoutParams(-1, -2))
            line.color = palette.hairline
            line.strokeWidth = maxOf(1f, resources.displayMetrics.density * .65f)
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (divider) {
                val y = body.bottom - line.strokeWidth / 2f
                canvas.drawLine(inset.toFloat(), y, (width - inset).toFloat(), y, line)
            }
        }

        fun bind(item: AbFlagSearch.Hit, first: Boolean, last: Boolean, group: S?) {
            val same = hit != null && hit?.key == item.key
            hit = item
            heading.visibility = if (group == null) GONE else VISIBLE
            if (group != null) heading.text = I18n.get(group)
            if (divider == last) {
                divider = !last
                invalidate()
            }
            corners.fill(if (first) dp(8f).toFloat() else 0f, 0, 4)
            corners.fill(if (last) dp(8f).toFloat() else 0f, 4, 8)
            surface.cornerRadii = corners
            val caption = listTitle(item.key, item.description)
            body.tag = item.key
            title.text = caption
            val changed = item.custom != null
            val removable = scope == 2 && changed
            val state = switchState(item)
            val useSwitch = !removable && state != null && !AbLab.heldBack()
            switchButton.visibility = if (useSwitch) VISIBLE else GONE
            reset.visibility = if (removable) VISIBLE else GONE
            arrow.visibility = if (!removable && !useSwitch) VISIBLE else GONE
            switchButton.tag = if (useSwitch) "switch:${item.key}" else null
            reset.tag = if (removable) "reset:${item.key}" else null
            if (useSwitch && state != null) {
                switchButton.contentDescription = caption
                if (!same || toggle.checked() != state) toggle.setChecked(state, false)
            }
            if (removable) {
                reset.contentDescription = String.format(Locale.getDefault(), I18n.get(S.AB_RESET_LABEL), caption)
            }
            val hint: String? = if (!useSwitch && changed) {
                if (state != null) {
                    I18n.get(if (state) S.AB_STATE_ON else S.AB_STATE_OFF)
                } else {
                    val variant = AbVariants.label(item, AbLab.valueOf(item.custom))
                    I18n.get(variant ?: S.AB_LAB_CUSTOM_BADGE)
                }
            } else {
                null
            }
            value.visibility = if (hint == null) GONE else VISIBLE
            value.text = hint
            var accessible = if (changed) "$caption. ${I18n.get(S.AB_LAB_CUSTOM_BADGE)}" else caption
            if (hint != null && hint != I18n.get(S.AB_LAB_CUSTOM_BADGE)) accessible += ". $hint"
            body.contentDescription = accessible
        }
    }

    companion object {
        // Only trim our own value hints. User keys and descriptions generated from them stay verbatim.
        private val HINT = Pattern.compile(" \\((?:v?\\d+|true|false) = [^()]+\\)$")

        @JvmStatic
        fun listTitle(key: String, description: String?): String {
            if (description.isNullOrEmpty()) return key
            if (!AbLabCatalog.isFeatured(key)) return description
            val title = HINT.matcher(AbLabCatalog.shortLabel(key, description)).replaceFirst("")
            return title.replace("2x", "2×").replace("3x", "3×")
        }

        /** Format the module's value as the getter would. A numeric 1 may represent a boolean. */
        @JvmStatic
        fun moduleValue(kind: Char, typed: String?): String? {
            if (typed == null || kind == 'O') return null
            val raw = AbLab.valueOf(typed)
            if (kind == 'Z' || kind == 'I' || kind == 'J') {
                val type = when (kind) {
                    'Z' -> Boolean::class.javaPrimitiveType!!
                    'I' -> Int::class.javaPrimitiveType!!
                    else -> Long::class.javaPrimitiveType!!
                }
                val value: Any = if (kind == 'Z' && (AbLab.typeOf(typed) == 'I' || AbLab.typeOf(typed) == 'J')) {
                    try {
                        raw.toLong()
                    } catch (_: NumberFormatException) {
                        return null
                    }
                } else {
                    raw
                }
                return AbOverrides.convert(value, type, null)?.toString()
            }
            return if (AbLab.validateValue(kind, raw) == null) raw else null
        }

        /** A visible empty string is different from an unavailable value or a JSON null. */
        @JvmStatic
        fun compact(raw: String?, limit: Int): String {
            if (raw == null) return "—"
            if (raw.isEmpty()) return "\"\""
            var value = raw
            if (value.length > limit) {
                val end = if (Character.isHighSurrogate(value[limit - 1])) limit - 1 else limit
                value = value.substring(0, end) + "…"
            }
            return value.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ')
        }

        // Some experiments store a variant number. Never infer a switch from a 0 or 1 alone.
        private fun binaryNumber(key: String): Boolean = when (key) {
            "background_play_enable", "enable_pip_feed", "enable_pip_feed_pad",
            "fyp_auto_scroll", "comment_by_shooting", "comment_enable_live_photo",
            "inbox_bb_archive_enable", "audio_comment_publish", "enable_self_repost",
            "long_press_quick_comment", "tt_comment_repost_interaction",
            "repost_support_reply", "repost_support_digg", "camera_teleprompter_mode" -> true
            else -> false
        }

        private fun binary(kind: Char, typed: String?): Boolean? {
            if (typed == null) return null
            if (kind == 'Z' && AbLab.typeOf(typed) == 'Z' && AbLab.validateValue('Z', AbLab.valueOf(typed)) != null) return null
            val raw = moduleValue(kind, typed)
            return when (raw) {
                "1", "true" -> true
                "0", "false" -> false
                else -> null
            }
        }

        @JvmStatic
        fun fallback(hit: AbFlagSearch.Hit): Boolean? {
            if (hit.kind != 'Z' && !((hit.kind == 'I' || hit.kind == 'J') && binaryNumber(hit.key))) return null
            // A newly introduced variant must retain its actual numeric editor.
            if (hit.kind != 'Z' && ((hit.read != null && binary(hit.kind, hit.read) == null) ||
                    (hit.original != null && binary(hit.kind, hit.original) == null))
            ) return null
            val module = binary(hit.kind, hit.module)
            if (module != null) return module
            if (hit.module != null && moduleValue(hit.kind, hit.module) != null) return null
            return binary(hit.kind, hit.read ?: hit.original)
        }

        @JvmStatic
        fun switchState(hit: AbFlagSearch.Hit): Boolean? {
            val base = fallback(hit) ?: return null
            return if (hit.custom == null) base else binary(hit.kind, hit.custom)
        }

        @JvmStatic
        fun toggle(hit: AbFlagSearch.Hit): Boolean {
            val before = switchState(hit)
            if (before == null || AbLab.heldBack()) return false
            val next = !before
            if (fallback(hit) == next) AbLab.clear(hit.key)
            else AbLab.set(hit.key, hit.kind, if (hit.kind == 'Z') next.toString() else if (next) "1" else "0")
            return true
        }
    }
}
