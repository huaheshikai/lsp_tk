package com.eigenlux.roamer.feed

import android.graphics.Typeface
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** When an account was made, under its name on a profile. */
object AccountDate {
    private const val VIEW = "com.golda.patchertiktok.accountDate"
    private const val FIRST = 1388534400L

    @JvmStatic
    fun createdSeconds(uid: String?, nowSeconds: Long): Long {
        if (uid == null) return 0
        val id = uid.trim().toLongOrNull() ?: return 0
        val seconds = id ushr 32
        return if (seconds in FIRST..(nowSeconds + 86400)) seconds else 0
    }

    @JvmStatic
    fun show(name: TextView, user: Any?) {
        val uid = Reflect.call(user, "getUid")
        val created = if (Prefs.on(Prefs.ACCOUNT_DATE) && uid is String) {
            createdSeconds(uid, System.currentTimeMillis() / 1000)
        } else {
            0L
        }
        var row: View = name
        var column: LinearLayout? = null
        var depth = 0
        while (depth < 5 && row.parent is View) {
            val parent = row.parent as View
            if (parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL) {
                column = parent
                break
            }
            row = parent
            depth++
        }
        if (column == null) return
        var date = Hooks.getExtra(column, VIEW) as? TextView
        if (created == 0L) {
            date?.visibility = View.GONE
            return
        }
        if (date == null) {
            date = TextView(name.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            Hooks.setExtra(column, VIEW, date)
        }
        date.typeface = Typeface.create(name.typeface, Typeface.NORMAL)
        date.setTextColor((name.currentTextColor and 0x00FFFFFF) or 0x99000000.toInt())
        date.text = String.format(locale(name), I18n.get(I18n.S.ACCOUNT_CREATED), format(name, created))
        date.visibility = View.VISIBLE
        val params = params(date, name, column)
        val index = column.indexOfChild(row) + 1
        if (date.parent === column && column.indexOfChild(date) == index) {
            val old = date.layoutParams
            if (old !is LinearLayout.LayoutParams || old.gravity != params.gravity || old.marginStart != params.marginStart) {
                date.layoutParams = params
            }
            return
        }
        (date.parent as? ViewGroup)?.removeView(date)
        column.addView(date, column.indexOfChild(row) + 1, params)
    }

    private fun params(date: TextView, name: TextView, column: LinearLayout): LinearLayout.LayoutParams {
        val density = name.resources.displayMetrics.density
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (2 * density).roundToInt()
            gravity = Gravity.START
        }
        val screen = name.rootView
        if (name.width == 0 || column.width == 0 || screen.width == 0) return params
        val at = IntArray(2)
        val box = IntArray(2)
        val whole = IntArray(2)
        name.getLocationOnScreen(at)
        column.getLocationOnScreen(box)
        screen.getLocationOnScreen(whole)
        val slack = 24 * density
        val centered = abs(at[0] + name.width / 2f - (whole[0] + screen.width / 2f)) < slack
        val rtl = column.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val start = if (rtl) {
            box[0] + column.width - column.paddingRight - at[0] - name.width
        } else {
            at[0] - box[0] - column.paddingLeft
        }
        params.gravity = if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START
        params.marginStart = if (centered) 0 else maxOf(0, start)
        date.gravity = if (centered) Gravity.CENTER_HORIZONTAL else Gravity.START
        return params
    }

    private fun locale(view: View): Locale = view.resources.configuration.locales[0]

    private fun format(view: View, seconds: Long): String {
        val loc = locale(view)
        val skeleton = if (DateFormat.is24HourFormat(view.context)) "dMMMMyyyyHHmmss" else "dMMMMyyyyhmmssa"
        return SimpleDateFormat(DateFormat.getBestDateTimePattern(loc, skeleton), loc).format(Date(seconds * 1000))
    }
}
