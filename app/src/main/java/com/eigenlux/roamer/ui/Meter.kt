package com.eigenlux.roamer.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.roundToInt

/**
 * How many settings of a group are on, as a small "5/13" chip.
 */
@SuppressLint("ViewConstructor")
class Meter(
    context: Context,
    private val primary: Int,
    private val secondary: Int,
    background: Int
) : View(context) {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private var total = 0
    private var filled = 0

    init {
        fill.color = background
        val density = context.resources.displayMetrics.density
        text.textSize = 12 * context.resources.displayMetrics.scaledDensity
        text.typeface = Typeface.create(Fonts.semibold(context), Typeface.NORMAL)
        text.fontFeatureSettings = "tnum"
        minimumHeight = (22 * density).roundToInt()
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun set(filled: Int, total: Int) {
        if (filled == this.filled && total == this.total) return
        this.filled = filled
        this.total = total
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val density = resources.displayMetrics.density
        val width = text.measureText("$total/$total") + 16 * density
        setMeasuredDimension(width.roundToInt(), (22 * density).roundToInt())
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        box.set(0f, 0f, width.toFloat(), height.toFloat())
        canvas.drawRoundRect(box, 8 * density, 8 * density, fill)
        val count = filled.toString()
        val rest = "/$total"
        val w = text.measureText(count + rest)
        val x = (width - w) / 2f
        val y = height / 2f - (text.descent() + text.ascent()) / 2f
        text.color = if (filled > 0) primary else secondary
        canvas.drawText(count, x, y, text)
        text.color = secondary
        canvas.drawText(rest, x + text.measureText(count), y, text)
    }
}
