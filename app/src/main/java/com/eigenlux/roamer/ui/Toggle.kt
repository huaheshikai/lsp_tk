package com.eigenlux.roamer.ui

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.Interpolator
import android.view.animation.PathInterpolator
import android.widget.Switch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The row owns the setting, accessibility focus and click action. Only a gesture starting on
 * the visible switch can drag its thumb. A vertical gesture belongs to the scrolling list.
 */
@SuppressLint("ViewConstructor")
class Toggle(context: Context, private val palette: Palette) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var action: View? = null
    private var animator: ValueAnimator? = null
    private var pressure: ValueAnimator? = null
    private var checked = false
    private var tracking = false
    private var dragging = false
    private var progress = 0f
    private var pressed = 0f
    private var startX = 0f
    private var startY = 0f
    private var startPosition = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isFocusable = false
    }

    fun bind(target: View) {
        action = target
        target.isFocusable = true
        target.accessibilityDelegate = object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Switch::class.java.name
                info.isCheckable = true
                info.isChecked = checked
            }
        }
    }

    fun checked(): Boolean = checked

    fun setChecked(value: Boolean, animate: Boolean) {
        val changed = value != checked
        checked = value
        if (!animate) {
            clearTouch()
            settle()
            return
        }
        val target = action
        if (changed && target != null && isAttachedToWindow) {
            val feedback = if (Build.VERSION.SDK_INT >= 34) {
                if (value) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.TOGGLE_OFF
            } else {
                HapticFeedbackConstants.CLOCK_TICK
            }
            target.performHapticFeedback(feedback)
        }
        moveToState()
    }

    private fun motion(): Boolean = isAttachedToWindow && ModSettingsActivity.motion()

    private fun moveToState() {
        animator?.cancel()
        val end = if (checked) 1f else 0f
        if (progress == end || !motion()) {
            progress = end
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, end).apply {
            duration = (100 + (85 * abs(end - progress)).roundToInt()).toLong()
            interpolator = EASE
            addUpdateListener { a ->
                progress = a.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun press(down: Boolean) {
        pressure?.cancel()
        val end = if (down) 1f else 0f
        if (!motion()) {
            pressed = 0f
            invalidate()
            return
        }
        if (pressed == end) return
        pressure = ValueAnimator.ofFloat(pressed, end).apply {
            duration = if (down) 85L else 130L
            interpolator = EASE
            addUpdateListener { a ->
                pressed = a.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun performClick(): Boolean {
        val target = action ?: return super.performClick()
        return target.isEnabled && target.isShown && target.performClick()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val target = action ?: return super.onTouchEvent(event)
        val type = event.actionMasked
        if (type == MotionEvent.ACTION_DOWN) {
            if (!isEnabled || !target.isEnabled || !target.isShown) return false
            tracking = true
            dragging = false
            startX = event.x
            startY = event.y
            startPosition = if (checked) 1f else 0f
            press(true)
            return true
        }
        if (!tracking) return false
        if (type == MotionEvent.ACTION_CANCEL || event.pointerCount != 1 ||
            !isEnabled || !target.isEnabled || !target.isShown
        ) {
            cancelGesture()
            return true
        }
        val dx = event.x - startX
        val dy = event.y - startY
        if (!dragging && maxOf(abs(dx), abs(dy)) > slop) {
            if (abs(dy) >= abs(dx)) {
                cancelGesture()
                return true
            }
            dragging = true
            animator?.cancel()
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        if (dragging) {
            val direction = if (layoutDirection == LAYOUT_DIRECTION_RTL) -1f else 1f
            val travel = maxOf(1, width - height)
            progress = (startPosition + direction * dx / travel).coerceIn(0f, 1f)
            invalidate()
        }
        if (type == MotionEvent.ACTION_UP) {
            val flip = !dragging || (progress >= 0.5f) != checked
            val before = checked
            clearTouch()
            press(false)
            if (flip) performClick()
            if (before == checked) moveToState()
        }
        return true
    }

    private fun clearTouch() {
        if (dragging) parent?.requestDisallowInterceptTouchEvent(false)
        tracking = false
        dragging = false
    }

    private fun cancelGesture() {
        clearTouch()
        press(false)
        moveToState()
    }

    private fun settle() {
        animator?.cancel()
        pressure?.cancel()
        animator = null
        pressure = null
        pressed = 0f
        progress = if (checked) 1f else 0f
        invalidate()
    }

    override fun onDetachedFromWindow() {
        clearTouch()
        settle()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val density = resources.displayMetrics.density
        setMeasuredDimension(
            resolveSize((48 * density).roundToInt(), widthSpec),
            resolveSize((27.25f * density).roundToInt(), heightSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = h / 2f
        paint.color = blend(palette.trackOff, palette.trackOn, progress)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, paint)
        val at = if (layoutDirection == LAYOUT_DIRECTION_RTL) 1f - progress else progress
        val radius = h * (0.405f + pressed * 0.012f)
        val center = r + (w - h) * at
        val stretch = minOf(h * 0.088f, maxOf(0f, w - h)) * pressed
        val left = center - radius - stretch * at
        val right = center + radius + stretch * (1f - at)
        rect.set(left, r - radius, right, r + radius)
        paint.color = 0x16000000
        canvas.drawRoundRect(left, rect.top + h * 0.025f, right, rect.bottom + h * 0.025f, radius, radius, paint)
        paint.color = palette.thumb
        canvas.drawRoundRect(rect, radius, radius, paint)
    }

    companion object {
        private val EASE: Interpolator = PathInterpolator(0.23f, 1f, 0.32f, 1f)

        private fun blend(from: Int, to: Int, amount: Float): Int = Color.argb(
            255,
            (((from shr 16) and 255) * (1 - amount) + ((to shr 16) and 255) * amount).roundToInt(),
            (((from shr 8) and 255) * (1 - amount) + ((to shr 8) and 255) * amount).roundToInt(),
            ((from and 255) * (1 - amount) + (to and 255) * amount).roundToInt()
        )
    }
}
