package com.eigenlux.roamer.ablab

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.JsonReader
import android.util.JsonToken
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Palette
import com.golda.patchertiktok.Toggle
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.io.StringReader
import kotlin.math.abs
import kotlin.math.rint
import kotlin.math.roundToInt

/**
 * Turns a JSONObject A/B flag into an interactive form (toggles, numeric inputs, text inputs,
 * comma-separated lists and nested sections) styled with our module's monochrome palette.
 */
class AbLabForm private constructor(
    private val context: Context,
    private val palette: Palette,
    obj: JSONObject
) {
    private fun interface Reader {
        @Throws(Exception::class)
        fun read(): Any?
    }

    private val rootReader: Reader
    @JvmField val view: View

    init {
        val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.rootReader = buildObject(container, obj, 0)
        this.view = container
    }

    /** Serializes the current form values back to compact JSON, or returns null on validation error. */
    fun toJson(errorOut: StringBuilder?): String? {
        return try {
            rootReader.read().toString()
        } catch (error: Throwable) {
            errorOut?.append(error.message ?: error.javaClass.simpleName)
            null
        }
    }

    private fun buildObject(parent: LinearLayout, obj: JSONObject, depth: Int): Reader {
        val keys = ArrayList<String>()
        val readers = ArrayList<Reader>()
        val it = obj.keys()
        while (it.hasNext()) {
            val key = it.next()
            keys.add(key)
            readers.add(buildField(parent, key, obj.opt(key), depth))
        }
        return Reader {
            val out = JSONObject()
            for (i in keys.indices) out.put(keys[i], readers[i].read())
            out
        }
    }

    private fun buildField(parent: LinearLayout, key: String, value: Any?, depth: Int): Reader {
        if (value is Boolean) return buildToggle(parent, key, value, depth)
        if (value is Number) return buildNumber(parent, key, value, depth)
        if (value is String) {
            val input = buildInput(parent, key, value, InputType.TYPE_CLASS_TEXT, depth, false)
            return Reader { input.text.toString() }
        }
        if (value is JSONObject) {
            parent.addView(label(key, depth, true))
            return buildObject(parent, value, depth + 1)
        }
        if (value is JSONArray && isPlainArray(value)) {
            return buildList(parent, key, value, depth)
        }
        val raw = buildInput(
            parent,
            key,
            if (value == null || value === JSONObject.NULL) "null" else value.toString(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            depth,
            true
        )
        return Reader {
            val trimmed = raw.text.toString().trim()
            if (trimmed.isEmpty() || trimmed == "null") JSONObject.NULL else parseJson(trimmed)
        }
    }

    private fun buildToggle(parent: LinearLayout, key: String, initial: Boolean, depth: Int): Reader {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(12) * depth, dp(8), 0, dp(8))
            minimumHeight = dp(48)
            contentDescription = key
        }
        val title = TextView(context).apply {
            text = key
            setTextColor(palette.textPrimary)
            textSize = 14f
        }
        row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Toggle(context, palette)
        toggle.setChecked(initial, false)
        row.addView(toggle)
        toggle.bind(row)
        row.setOnClickListener(Safe.click("ab form") { toggle.setChecked(!toggle.checked(), true) })
        parent.addView(row)
        return Reader { toggle.checked() }
    }

    private fun buildNumber(parent: LinearLayout, key: String, initial: Number, depth: Int): Reader {
        val whole = isWhole(initial)
        val inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
            (if (whole) 0 else InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val input = buildInput(parent, key, plainNumber(initial), inputType, depth, false)
        return Reader { parseNumber(input.text.toString().trim(), whole, key) }
    }

    private fun buildList(parent: LinearLayout, key: String, array: JSONArray, depth: Int): Reader {
        val joined = StringBuilder()
        var itemType = if (array.length() == 0) '?' else 'S'
        var whole = true
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            if (i > 0) joined.append(", ")
            if (item is Number) {
                whole = whole and isWhole(item)
                joined.append(plainNumber(item))
                itemType = 'N'
            } else {
                if (item is Boolean) itemType = 'Z'
                joined.append(item)
            }
        }
        val finalType = itemType
        val finalWhole = whole
        val input = buildInput(
            parent,
            "$key (a, b, c)",
            joined.toString(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            depth,
            false
        )
        return Reader {
            val out = JSONArray()
            val trimmed = input.text.toString().trim()
            if (trimmed.isNotEmpty()) {
                for (part in trimmed.split(",")) {
                    val item = part.trim()
                    if (item.isEmpty()) throw IllegalArgumentException(key)
                    when {
                        finalType == 'N' -> out.put(parseNumber(item, finalWhole, key))
                        finalType == 'Z' -> {
                            if (!item.equals("true", ignoreCase = true) && !item.equals("false", ignoreCase = true)) {
                                throw IllegalArgumentException(key)
                            }
                            out.put(item.toBoolean())
                        }
                        finalType == '?' && item.matches(Regex("-?\\d+")) -> out.put(item.toLong())
                        else -> out.put(item)
                    }
                }
            }
            out
        }
    }

    private fun buildInput(
        parent: LinearLayout,
        key: String,
        value: String,
        inputType: Int,
        depth: Int,
        mono: Boolean
    ): EditText {
        parent.addView(label(key, depth, false))
        val input = EditText(context).apply {
            setText(value)
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textSecondary)
            textSize = if (mono) 12f else 14f
            this.inputType = inputType
            if (mono) {
                typeface = Typeface.MONOSPACE
                maxLines = 6
            } else {
                isSingleLine = false
                maxLines = 3
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(palette.background)
                setStroke(dp(1), palette.hairline)
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        val params = LinearLayout.LayoutParams(-1, -2).apply {
            leftMargin = dp(12) * depth
            topMargin = dp(4)
        }
        parent.addView(input, params)
        return input
    }

    private fun label(text: String, depth: Int, section: Boolean): TextView = TextView(context).apply {
        this.text = text
        setTextColor(if (section) palette.textPrimary else palette.textSecondary)
        textSize = if (section) 13f else 12f
        if (section) typeface = Fonts.semibold(context)
        setPadding(dp(12) * depth, dp(if (section) 14 else 10), 0, 0)
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).roundToInt()

    companion object {
        /** Returns a form when [json] is a valid JSONObject, or null otherwise. */
        @JvmStatic
        fun of(context: Context, palette: Palette, json: String?): AbLabForm? {
            if (json.isNullOrBlank()) return null
            return try {
                val parsed = parseJson(json.trim())
                if (parsed is JSONObject) AbLabForm(context, palette, parsed) else null
            } catch (_: Throwable) {
                null
            }
        }

        @JvmStatic
        @Throws(JSONException::class)
        fun parseJson(text: String): Any {
            // JSONTokener accepts unquoted strings and comments. Validate exactly one JSON
            // value first. The surrounding array lets Android's reader accept scalar roots.
            try {
                JsonReader(StringReader("[$text]")).use { reader ->
                    reader.beginArray()
                    if (!reader.hasNext()) throw JSONException("JSON")
                    reader.skipValue()
                    reader.endArray()
                    if (reader.peek() != JsonToken.END_DOCUMENT) throw JSONException("JSON")
                }
            } catch (_: IOException) {
                throw JSONException("JSON")
            } catch (_: IllegalStateException) {
                throw JSONException("JSON")
            }
            val parser = JSONTokener(text)
            val value = parser.nextValue()
            if (parser.nextClean() != '\u0000') throw JSONException("JSON")
            return value
        }

        /** Comma-separated fields are safe only if round-tripping cannot change an element. */
        private fun isPlainArray(array: JSONArray): Boolean {
            var type: Class<*>? = null
            for (i in 0 until array.length()) {
                val item = array.opt(i) ?: return false
                if (item is String) {
                    if (item.isEmpty() || item != item.trim() || item.indexOf(',') >= 0 ||
                        item.indexOf('\n') >= 0 || item.indexOf('\r') >= 0
                    ) return false
                } else if (item !is Boolean && item !is Number) {
                    return false
                }
                if (type != null && item.javaClass != type) return false
                type = item.javaClass
            }
            return true
        }

        private fun isWhole(number: Number): Boolean {
            if (number is Int || number is Long) return true
            val d = number.toDouble()
            return d == rint(d) && !d.isInfinite() && abs(d) < 9e15 && !number.toString().contains("E")
        }

        private fun plainNumber(number: Number): String {
            if (number is Int || number is Long) return number.toString()
            val s = number.toString()
            return if (s.endsWith(".0") && !s.contains("E")) s.substring(0, s.length - 2) else s
        }

        private fun parseNumber(text: String, whole: Boolean, field: String): Any {
            return try {
                if (!whole) {
                    val number = text.toDouble()
                    if (!number.isFinite()) throw NumberFormatException()
                    number
                } else {
                    val value = text.toLong()
                    if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else value
                }
            } catch (_: NumberFormatException) {
                throw IllegalArgumentException("$field: $text")
            }
        }
    }
}
