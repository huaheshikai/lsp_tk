package com.eigenlux.roamer.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View

/** Menu silhouettes and controls share a 24-unit grid. Build paths once per drawable. */
class Glyph private constructor(
    private val kind: Kind,
    color: Int,
    private val size: Int,
    category: Boolean
) : Drawable() {
    enum class Kind {
        BACK, CHEVRON, EXPAND, COLLAPSE, CHECK, SEARCH, FEED, PLAY, PALETTE, DOWNLOAD,
        COMMENT, GLOBE, GHOST, FLAME, ACCOUNT, INFO, INFO_FILLED, NOTE, IMAGE, SCROLL,
        FLASK, TEXT, TUNE, CLOSE, PLUS, RESET, BOOKMARK, BOOKMARK_FILLED
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    constructor(kind: Kind, color: Int, sizePx: Int) : this(kind, color, sizePx, false)

    init {
        if (category) categoryPath() else outline()
    }

    private fun categoryPath() {
        paint.style = Paint.Style.FILL
        path.fillType = Path.FillType.EVEN_ODD
        when (kind) {
            Kind.ACCOUNT -> {
                path.addCircle(12f, 7.3f, 4.1f, Path.Direction.CW)
                path.moveTo(3.8f, 20.7f)
                path.cubicTo(3.8f, 16.4f, 7.4f, 14f, 12f, 14f)
                path.cubicTo(16.6f, 14f, 20.2f, 16.4f, 20.2f, 20.7f)
                path.close()
            }
            Kind.FEED -> {
                path.addRoundRect(4f, 2f, 20f, 22f, 3.5f, 3.5f, Path.Direction.CW)
                path.addRoundRect(6.5f, 15f, 11f, 16.5f, 0.75f, 0.75f, Path.Direction.CW)
                path.addRoundRect(6.5f, 18f, 13f, 19.5f, 0.75f, 0.75f, Path.Direction.CW)
                for (i in 0..2) path.addCircle(16.5f, 11f + i * 3.5f, 1.15f, Path.Direction.CW)
            }
            Kind.PLAY -> {
                path.addCircle(12f, 12f, 10f, Path.Direction.CW)
                path.moveTo(9.5f, 8f)
                path.quadTo(9.5f, 7f, 10.4f, 7.5f)
                path.lineTo(17f, 11.4f)
                path.quadTo(18f, 12f, 17f, 12.6f)
                path.lineTo(10.4f, 16.5f)
                path.quadTo(9.5f, 17f, 9.5f, 16f)
                path.close()
            }
            Kind.PALETTE -> {
                path.moveTo(12f, 2.5f)
                path.cubicTo(5.5f, 2.5f, 1.5f, 7.1f, 1.5f, 12.5f)
                path.cubicTo(1.5f, 18f, 6f, 21.5f, 11.5f, 21.5f)
                path.cubicTo(14.5f, 21.5f, 15f, 20f, 13.9f, 18f)
                path.cubicTo(12.7f, 15.8f, 14.4f, 14.6f, 17f, 14.6f)
                path.cubicTo(24.4f, 14.6f, 23.8f, 8.5f, 19.1f, 4.9f)
                path.quadTo(16.3f, 2.5f, 12f, 2.5f)
                path.close()
                path.addCircle(5.6f, 12f, 1.5f, Path.Direction.CW)
                path.addCircle(8.5f, 7.6f, 1.6f, Path.Direction.CW)
                path.addCircle(13.9f, 6.7f, 1.6f, Path.Direction.CW)
                path.addCircle(18.5f, 9.7f, 1.5f, Path.Direction.CW)
            }
            Kind.COMMENT -> {
                path.moveTo(12f, 2.5f)
                path.cubicTo(18f, 2.5f, 22.5f, 6.5f, 22.5f, 11.3f)
                path.cubicTo(22.5f, 16.8f, 16.8f, 20.7f, 11.4f, 22f)
                path.quadTo(10.4f, 22.2f, 10.7f, 21.1f)
                path.lineTo(11f, 19.8f)
                path.cubicTo(5.5f, 19.5f, 1.5f, 16f, 1.5f, 11.3f)
                path.cubicTo(1.5f, 6.5f, 6f, 2.5f, 12f, 2.5f)
                path.close()
                for (i in 0..2) path.addCircle(7.5f + i * 4.5f, 11.2f, 1.35f, Path.Direction.CW)
            }
            Kind.DOWNLOAD -> {
                path.moveTo(10f, 2.5f)
                path.lineTo(14f, 2.5f)
                path.lineTo(14f, 10f)
                path.lineTo(19f, 10f)
                path.quadTo(20f, 10f, 19.3f, 11f)
                path.lineTo(12.6f, 18f)
                path.quadTo(12f, 18.6f, 11.4f, 18f)
                path.lineTo(4.7f, 11f)
                path.quadTo(4f, 10f, 5f, 10f)
                path.lineTo(10f, 10f)
                path.close()
                path.addRoundRect(4f, 19.5f, 20f, 22f, 1.25f, 1.25f, Path.Direction.CW)
            }
            Kind.GHOST -> {
                path.addRoundRect(3.5f, 9f, 20.5f, 22f, 3f, 3f, Path.Direction.CW)
                path.moveTo(6.5f, 9f)
                path.lineTo(6.5f, 7.5f)
                path.cubicTo(6.5f, 0f, 17.5f, 0f, 17.5f, 7.5f)
                path.lineTo(17.5f, 9f)
                path.lineTo(15f, 9f)
                path.lineTo(15f, 7.5f)
                path.cubicTo(15f, 3.3f, 9f, 3.3f, 9f, 7.5f)
                path.lineTo(9f, 9f)
                path.close()
                path.addRoundRect(11f, 13f, 13f, 18f, 1f, 1f, Path.Direction.CW)
            }
            Kind.GLOBE -> {
                path.addCircle(12f, 12f, 10f, Path.Direction.CW)
                val cuts = Path().apply {
                    addRect(1f, 8f, 23f, 9.4f, Path.Direction.CW)
                    addRect(1f, 14.6f, 23f, 16f, Path.Direction.CW)
                }
                val meridians = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addOval(6.4f, 0.8f, 17.6f, 23.2f, Path.Direction.CW)
                    addOval(7.9f, 2f, 16.1f, 22f, Path.Direction.CW)
                }
                path.op(cuts, Path.Op.DIFFERENCE)
                path.op(meridians, Path.Op.DIFFERENCE)
            }
            Kind.FLAME -> {
                path.moveTo(14f, 1.4f)
                path.cubicTo(9f, 4.4f, 9.4f, 8f, 7.9f, 10.6f)
                path.quadTo(6.5f, 9.5f, 6.3f, 7.7f)
                path.cubicTo(1f, 12f, 2.6f, 21.8f, 12f, 22f)
                path.cubicTo(21f, 22f, 23.2f, 12.6f, 18.6f, 6.6f)
                path.quadTo(17.9f, 9.7f, 15.6f, 11.2f)
                path.cubicTo(16.2f, 7.6f, 13.9f, 6.3f, 14f, 1.4f)
                path.close()
            }
            Kind.FLASK -> {
                path.moveTo(8f, 2f)
                path.lineTo(16f, 2f)
                path.lineTo(16f, 4.5f)
                path.lineTo(15f, 4.5f)
                path.lineTo(15f, 9f)
                path.lineTo(21f, 18.5f)
                path.quadTo(23f, 22f, 19.4f, 22f)
                path.lineTo(4.6f, 22f)
                path.quadTo(1f, 22f, 3f, 18.5f)
                path.lineTo(9f, 9f)
                path.lineTo(9f, 4.5f)
                path.lineTo(8f, 4.5f)
                path.close()
                path.moveTo(10.9f, 4.5f)
                path.lineTo(13.1f, 4.5f)
                path.lineTo(13.1f, 9.7f)
                path.lineTo(16.3f, 15f)
                path.quadTo(13f, 13.1f, 10f, 14.7f)
                path.quadTo(8.8f, 15.3f, 7.6f, 15f)
                path.lineTo(10.9f, 9.7f)
                path.close()
            }
            else -> {
                paint.style = Paint.Style.STROKE
                outline()
            }
        }
    }

    override fun getIntrinsicWidth(): Int = size
    override fun getIntrinsicHeight(): Int = size

    override fun draw(canvas: Canvas) {
        val b = bounds
        val unit = minOf(b.width(), b.height()) / 24f
        canvas.save()
        canvas.translate(b.left + (b.width() - 24 * unit) / 2f, b.top + (b.height() - 24 * unit) / 2f)
        canvas.scale(unit, unit)
        if ((kind == Kind.BACK || kind == Kind.CHEVRON) && layoutDirection == View.LAYOUT_DIRECTION_RTL) {
            canvas.scale(-1f, 1f, 12f, 12f)
        }
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    private fun outline() {
        when (kind) {
            Kind.BACK -> {
                paint.strokeWidth = 2.2f
                path.moveTo(20.5f, 12f)
                path.lineTo(3.5f, 12f)
                path.moveTo(10.5f, 4.5f)
                path.lineTo(3.2f, 12f)
                path.lineTo(10.5f, 19.5f)
            }
            Kind.EXPAND, Kind.COLLAPSE -> {
                paint.strokeWidth = 2f
                val down = kind == Kind.EXPAND
                path.moveTo(5f, if (down) 9f else 15f)
                path.lineTo(12f, if (down) 16f else 8f)
                path.lineTo(19f, if (down) 9f else 15f)
            }
            Kind.CHEVRON -> {
                paint.strokeWidth = 1.9f
                path.moveTo(9f, 5f)
                path.lineTo(16f, 12f)
                path.lineTo(9f, 19f)
            }
            Kind.CHECK -> {
                paint.strokeWidth = 2.5f
                path.moveTo(4f, 12f)
                path.lineTo(9.5f, 17.5f)
                path.lineTo(20f, 7f)
            }
            Kind.TUNE -> {
                paint.strokeWidth = 1.9f
                path.moveTo(3f, 7f)
                path.lineTo(6f, 7f)
                path.addCircle(8.5f, 7f, 2.5f, Path.Direction.CW)
                path.moveTo(11f, 7f)
                path.lineTo(21f, 7f)
                path.moveTo(3f, 17f)
                path.lineTo(13f, 17f)
                path.addCircle(15.5f, 17f, 2.5f, Path.Direction.CW)
                path.moveTo(18f, 17f)
                path.lineTo(21f, 17f)
            }
            Kind.RESET -> {
                paint.strokeWidth = 1.9f
                path.moveTo(4f, 4f)
                path.lineTo(4f, 10f)
                path.lineTo(10f, 10f)
                path.moveTo(4.3f, 9.5f)
                path.cubicTo(5.4f, 5.2f, 10.1f, 2.8f, 14.4f, 4.1f)
                path.cubicTo(18.9f, 5.4f, 21.3f, 10f, 20f, 14.5f)
                path.cubicTo(18.2f, 21f, 9.6f, 22.7f, 5.3f, 17.1f)
            }
            Kind.BOOKMARK, Kind.BOOKMARK_FILLED -> {
                paint.strokeWidth = 1.9f
                if (kind == Kind.BOOKMARK_FILLED) paint.style = Paint.Style.FILL_AND_STROKE
                path.moveTo(5f, 5f)
                path.quadTo(5f, 3f, 7f, 3f)
                path.lineTo(17f, 3f)
                path.quadTo(19f, 3f, 19f, 5f)
                path.lineTo(19f, 21f)
                path.lineTo(12f, 16.4f)
                path.lineTo(5f, 21f)
                path.close()
            }
            Kind.PLUS -> {
                paint.strokeWidth = 2.1f
                path.moveTo(4f, 12f)
                path.lineTo(20f, 12f)
                path.moveTo(12f, 4f)
                path.lineTo(12f, 20f)
            }
            Kind.CLOSE -> {
                paint.strokeWidth = 2f
                path.moveTo(5.5f, 5.5f)
                path.lineTo(18.5f, 18.5f)
                path.moveTo(18.5f, 5.5f)
                path.lineTo(5.5f, 18.5f)
            }
            Kind.SEARCH -> {
                paint.strokeWidth = 2f
                path.addCircle(10.5f, 10.5f, 6.5f, Path.Direction.CW)
                path.moveTo(15.5f, 15.5f)
                path.lineTo(20.5f, 20.5f)
            }
            Kind.FEED -> {
                paint.strokeWidth = 2f
                path.addRoundRect(6f, 3.5f, 18f, 16.5f, 2.5f, 2.5f, Path.Direction.CW)
                path.moveTo(8f, 20.5f)
                path.lineTo(16f, 20.5f)
            }
            Kind.PLAY -> {
                paint.strokeWidth = 2f
                path.moveTo(8f, 5f)
                path.lineTo(19f, 12f)
                path.lineTo(8f, 19f)
                path.close()
            }
            Kind.PALETTE -> {
                paint.strokeWidth = 2f
                path.addRoundRect(3.5f, 5f, 20.5f, 19f, 3f, 3f, Path.Direction.CW)
                path.moveTo(3.5f, 9.5f)
                path.lineTo(20.5f, 9.5f)
                path.moveTo(9f, 9.5f)
                path.lineTo(9f, 19f)
            }
            Kind.DOWNLOAD -> {
                paint.strokeWidth = 2f
                path.moveTo(12f, 3.5f)
                path.lineTo(12f, 15f)
                path.moveTo(7f, 10.5f)
                path.lineTo(12f, 15.5f)
                path.lineTo(17f, 10.5f)
                path.moveTo(4.5f, 20f)
                path.lineTo(19.5f, 20f)
            }
            Kind.IMAGE -> {
                paint.strokeWidth = 2f
                path.addRoundRect(3.5f, 4.5f, 20.5f, 19.5f, 3f, 3f, Path.Direction.CW)
                path.moveTo(4f, 17f)
                path.lineTo(9f, 12f)
                path.lineTo(13f, 16f)
                path.lineTo(15.5f, 13.5f)
                path.lineTo(20f, 18f)
                path.addCircle(15.5f, 9f, 1.5f, Path.Direction.CW)
            }
            Kind.SCROLL -> {
                paint.strokeWidth = 2f
                path.moveTo(6.5f, 5.5f)
                path.lineTo(12f, 11f)
                path.lineTo(17.5f, 5.5f)
                path.moveTo(6.5f, 13f)
                path.lineTo(12f, 18.5f)
                path.lineTo(17.5f, 13f)
            }
            Kind.NOTE -> {
                paint.strokeWidth = 2f
                path.moveTo(9f, 17.5f)
                path.lineTo(9f, 5.5f)
                path.lineTo(19f, 3.5f)
                path.lineTo(19f, 15.5f)
                path.addCircle(6.5f, 17.5f, 2.5f, Path.Direction.CW)
                path.addCircle(16.5f, 15.5f, 2.5f, Path.Direction.CW)
            }
            Kind.TEXT -> {
                paint.strokeWidth = 2f
                path.moveTo(4.5f, 6.5f)
                path.lineTo(19.5f, 6.5f)
                path.moveTo(4.5f, 12f)
                path.lineTo(19.5f, 12f)
                path.moveTo(4.5f, 17.5f)
                path.lineTo(13.5f, 17.5f)
            }
            Kind.COMMENT -> {
                paint.strokeWidth = 2f
                path.moveTo(5.5f, 4.5f)
                path.lineTo(18.5f, 4.5f)
                path.quadTo(20.5f, 4.5f, 20.5f, 6.5f)
                path.lineTo(20.5f, 14f)
                path.quadTo(20.5f, 16f, 18.5f, 16f)
                path.lineTo(10f, 16f)
                path.lineTo(5.5f, 20f)
                path.lineTo(5.5f, 16f)
                path.quadTo(3.5f, 16f, 3.5f, 14f)
                path.lineTo(3.5f, 6.5f)
                path.quadTo(3.5f, 4.5f, 5.5f, 4.5f)
                path.close()
            }
            Kind.GLOBE -> {
                paint.strokeWidth = 1.9f
                path.addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                path.addOval(8.2f, 3.5f, 15.8f, 20.5f, Path.Direction.CW)
                path.moveTo(3.5f, 12f)
                path.lineTo(20.5f, 12f)
            }
            Kind.GHOST -> {
                paint.strokeWidth = 2f
                path.moveTo(5f, 20f)
                path.lineTo(5f, 11f)
                path.cubicTo(5f, 2f, 19f, 2f, 19f, 11f)
                path.lineTo(19f, 20f)
                path.lineTo(16.5f, 18f)
                path.lineTo(14f, 20f)
                path.lineTo(12f, 18f)
                path.lineTo(10f, 20f)
                path.lineTo(7.5f, 18f)
                path.close()
                path.addCircle(9.5f, 10.5f, 0.6f, Path.Direction.CW)
                path.addCircle(14.5f, 10.5f, 0.6f, Path.Direction.CW)
            }
            Kind.FLAME -> {
                paint.strokeWidth = 2f
                path.moveTo(12f, 21f)
                path.cubicTo(7f, 21f, 5f, 17.5f, 5.5f, 14f)
                path.cubicTo(6f, 10.5f, 9f, 9f, 9.5f, 5f)
                path.cubicTo(12f, 7f, 13f, 9f, 12.5f, 11.5f)
                path.cubicTo(14f, 10.5f, 15f, 9.5f, 15.5f, 8f)
                path.cubicTo(18f, 10.5f, 19f, 13f, 18.5f, 15.5f)
                path.cubicTo(18f, 19f, 15.5f, 21f, 12f, 21f)
                path.close()
            }
            Kind.ACCOUNT -> {
                paint.strokeWidth = 1.9f
                path.addCircle(12f, 7.3f, 4.1f, Path.Direction.CW)
                path.moveTo(3.8f, 20.7f)
                path.cubicTo(3.8f, 16.4f, 7.4f, 14f, 12f, 14f)
                path.cubicTo(16.6f, 14f, 20.2f, 16.4f, 20.2f, 20.7f)
                path.close()
            }
            Kind.INFO_FILLED -> {
                paint.style = Paint.Style.FILL
                path.fillType = Path.FillType.EVEN_ODD
                path.addCircle(12f, 12f, 9.5f, Path.Direction.CW)
                path.addCircle(12f, 7.8f, 1.25f, Path.Direction.CW)
                path.addRoundRect(11f, 10.4f, 13f, 17.5f, 1f, 1f, Path.Direction.CW)
            }
            Kind.INFO -> {
                paint.strokeWidth = 2f
                path.addCircle(12f, 12f, 8.5f, Path.Direction.CW)
                path.moveTo(12f, 11f)
                path.lineTo(12f, 16.5f)
                path.addCircle(12f, 7.8f, 0.5f, Path.Direction.CW)
            }
            Kind.FLASK -> {
                paint.strokeWidth = 2f
                path.moveTo(9.5f, 3.5f)
                path.lineTo(14.5f, 3.5f)
                path.moveTo(10.5f, 3.5f)
                path.lineTo(10.5f, 9.5f)
                path.lineTo(5.2f, 18.2f)
                path.quadTo(4.5f, 20.5f, 7f, 20.5f)
                path.lineTo(17f, 20.5f)
                path.quadTo(19.5f, 20.5f, 18.8f, 18.2f)
                path.lineTo(13.5f, 9.5f)
                path.lineTo(13.5f, 3.5f)
                path.moveTo(7.5f, 14.5f)
                path.lineTo(16.5f, 14.5f)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    companion object {
        @JvmStatic
        fun category(kind: Kind, color: Int, sizePx: Int): Glyph = Glyph(kind, color, sizePx, true)
    }
}
