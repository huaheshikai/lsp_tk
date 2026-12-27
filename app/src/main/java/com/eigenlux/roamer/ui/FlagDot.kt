package com.eigenlux.roamer.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/** A country flag cropped to a small circle: the flag emoji drawn oversized and clipped. */
class FlagDot(private var emoji: String, private val size: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val circle = Path()
    private val baselineOffset: Float

    init {
        // Emoji flags are wider than tall and have a margin; this size makes the flag cover the circle.
        paint.textSize = size * 1.6f
        paint.textAlign = Paint.Align.CENTER
        baselineOffset = -(paint.ascent() + paint.descent()) / 2f
        setBounds(0, 0, size, size)
    }

    fun setEmoji(value: String) {
        if (value == emoji) return
        emoji = value
        invalidateSelf()
    }

    override fun onBoundsChange(bounds: Rect) {
        circle.reset()
        circle.addCircle(bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() / 2f, Path.Direction.CW)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.save()
        canvas.clipPath(circle)
        canvas.drawText(emoji, b.exactCenterX(), b.exactCenterY() + baselineOffset, paint)
        canvas.restore()
    }

    override fun getIntrinsicWidth(): Int = size
    override fun getIntrinsicHeight(): Int = size
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
