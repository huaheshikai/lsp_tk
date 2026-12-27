package com.eigenlux.roamer.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.eigenlux.roamer.core.I18n
import kotlin.math.roundToInt

/**
 * The accent picker: a saturation/brightness square above a hue strip.
 */
class ColorPanel(context: Context) : View(context) {
    fun interface Listener {
        fun onColor(rgb: Int, done: Boolean)
    }

    private val density = context.resources.displayMetrics.density
    private val hsv = floatArrayOf(0f, 1f, 1f)
    private val hue = floatArrayOf(0f, 1f, 1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = 0xFFFFFFFF.toInt()
    }
    private val square = RectF()
    private val strip = RectF()
    private val corner = (12 * density).roundToInt()
    private var saturation: LinearGradient? = null
    private var brightness: LinearGradient? = null
    private var hues: LinearGradient? = null
    private var listener: Listener? = null
    private var dragging = 0

    init {
        contentDescription = I18n.get(I18n.S.ACCENT_PICK)
    }

    fun setListener(listener: Listener?) { this.listener = listener }

    fun setColor(rgb: Int) {
        Color.colorToHSV(0xFF000000.toInt() or rgb, hsv)
        hsv[1] = maxOf(MIN_SATURATION, hsv[1])
        hsv[2] = maxOf(MIN_VALUE, hsv[2])
        invalidate()
    }

    fun color(): Int = Color.HSVToColor(hsv) and 0xFFFFFF

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = (width * 0.62f + 52 * density).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        val knob = 11 * density
        square.set(knob, knob, w - knob, w * 0.62f)
        val top = square.bottom + 20 * density
        strip.set(knob, top, w - knob, top + 14 * density)
        saturation = LinearGradient(
            square.left, 0f, square.right, 0f,
            Color.argb((255 * (1f - MIN_SATURATION)).roundToInt(), 255, 255, 255),
            0x00FFFFFF, Shader.TileMode.CLAMP
        )
        brightness = LinearGradient(
            0f, square.top, 0f, square.bottom,
            Color.TRANSPARENT,
            Color.argb((255 * (1f - MIN_VALUE)).roundToInt(), 0, 0, 0),
            Shader.TileMode.CLAMP
        )
        val colors = intArrayOf(Color.RED, Color.YELLOW, Color.GREEN, Color.CYAN, Color.BLUE, Color.MAGENTA, Color.RED)
        hues = LinearGradient(strip.left, 0f, strip.right, 0f, colors, null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        hue[0] = hsv[0]
        val hueColor = Color.HSVToColor(hue)
        paint.color = hueColor
        canvas.drawRoundRect(square, corner.toFloat(), corner.toFloat(), paint)
        paint.shader = saturation
        canvas.drawRoundRect(square, corner.toFloat(), corner.toFloat(), paint)
        paint.shader = brightness
        canvas.drawRoundRect(square, corner.toFloat(), corner.toFloat(), paint)

        paint.shader = hues
        val radius = strip.height() / 2f
        canvas.drawRoundRect(strip, radius, radius, paint)
        paint.shader = null

        val x = square.left + (hsv[1] - MIN_SATURATION) / (1f - MIN_SATURATION) * square.width()
        val y = square.top + (1f - (hsv[2] - MIN_VALUE) / (1f - MIN_VALUE)) * square.height()
        knob(canvas, x, y, Color.HSVToColor(hsv))
        val hx = strip.left + hsv[0] / 360f * strip.width()
        knob(canvas, hx, strip.centerY(), hueColor)
    }

    private fun knob(canvas: Canvas, x: Float, y: Float, fill: Int) {
        val radius = 10 * density
        paint.color = 0x33000000
        canvas.drawCircle(x, y, radius + 2 * density, paint)
        paint.color = fill
        canvas.drawCircle(x, y, radius, paint)
        canvas.drawCircle(x, y, radius, ring)
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener?.onColor(color(), true)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val slop = 16 * density
                dragging = when {
                    y <= square.bottom + slop / 2 -> 1
                    y >= strip.top - slop -> 2
                    else -> return false
                }
                parent.requestDisallowInterceptTouchEvent(true)
                updateAt(x, y)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                updateAt(x, y)
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging != 0) performClick()
                dragging = 0
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = 0
                return true
            }
            else -> return true
        }
    }

    private fun updateAt(x: Float, y: Float) {
        if (dragging == 1) {
            hsv[1] = MIN_SATURATION + clamp((x - square.left) / square.width()) * (1f - MIN_SATURATION)
            hsv[2] = MIN_VALUE + (1f - clamp((y - square.top) / square.height())) * (1f - MIN_VALUE)
        } else if (dragging == 2) {
            hsv[0] = clamp((x - strip.left) / strip.width()) * 359.9f
        }
        invalidate()
        listener?.onColor(color(), false)
    }

    companion object {
        const val MIN_SATURATION = 0.3f
        const val MIN_VALUE = 0.42f
        private fun clamp(value: Float): Float = value.coerceIn(0f, 1f)
    }
}
