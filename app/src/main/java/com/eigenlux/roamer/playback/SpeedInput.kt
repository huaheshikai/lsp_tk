package com.eigenlux.roamer.playback

import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.TreeSet

/** The editor always keeps the original module's space-separated, dot-decimal storage format. */
class SpeedInput(stored: String?, private val nativeThree: Boolean) {
    private val selected = TreeSet<Float>()
    private var nativeMenu = false

    @JvmField
    val options = ArrayList<Float>()

    init {
        if (stored.isNullOrBlank()) {
            reset()
        } else {
            selected.addAll(PlaybackSpeed.parseSpeeds(stored))
            rebuild()
        }
    }

    private fun rebuild() {
        val all = TreeSet(PRESETS)
        all.addAll(selected)
        options.clear()
        options.addAll(all)
    }

    fun reset() {
        selected.clear()
        selected.addAll(PlaybackSpeed.parseSpeeds(""))
        if (nativeThree) selected.add(3f)
        nativeMenu = true
        rebuild()
    }

    fun isNative(): Boolean = nativeMenu

    fun checked(value: Float): Boolean = selected.contains(value)

    fun toggle(value: Float): Boolean {
        if (selected.contains(value)) {
            if (selected.size == 1) return false
            selected.remove(value)
        } else {
            if (!options.contains(value)) return false
            selected.add(value)
        }
        nativeMenu = false
        return true
    }

    fun add(value: Float): Boolean {
        if (!value.isFinite() || value < 0.25f || value > 3f || !selected.add(value)) return false
        nativeMenu = false
        if (!options.contains(value)) {
            options.add(value)
            options.sort()
        }
        return true
    }

    fun stored(): String {
        if (nativeMenu) return ""
        return selected.joinToString(" ") { number(it) }
    }

    companion object {
        private val PRESETS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f)

        private fun number(value: Float): String =
            if (value % 1f == 0f) value.toInt().toString() else value.toString()

        @JvmStatic
        fun single(typed: String?): Float {
            if (typed == null || typed.length > 32) return Float.NaN
            var token = typed.trim()
            if (token.endsWith("×") || token.endsWith("x") || token.endsWith("X")) {
                token = token.substring(0, token.length - 1).trim()
            }
            val number = StringBuilder(token.length)
            for (c in token) {
                val digit = Character.digit(c, 10)
                when {
                    digit >= 0 -> number.append(('0'.code + digit).toChar())
                    c == '.' || c == ',' || c == '٫' || c == '．' || c == '，' -> number.append('.')
                    else -> return Float.NaN
                }
            }
            val value = number.toString().toFloatOrNull() ?: return Float.NaN
            return if (value in 0.25f..3f) value else Float.NaN
        }

        @JvmStatic
        fun label(value: Float, locale: Locale): String = "${localize(number(value), locale)}×"

        @JvmStatic
        fun localize(text: String, locale: Locale): String {
            val symbols = DecimalFormatSymbols.getInstance(locale)
            val zero = symbols.zeroDigit
            val point = symbols.decimalSeparator
            if (zero == '0' && point == '.') return text
            val out = StringBuilder(text.length)
            for (c in text) {
                if (c in '0'..'9') out.append((zero.code + (c.code - '0'.code)).toChar())
                else out.append(if (c == '.') point else c)
            }
            return out.toString()
        }
    }
}
