package com.eigenlux.roamer.chat

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.IdentityHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * The sent time under each chat message.
 */
object MessageTime {
    private val SLOTS = arrayOf(
        "com.ss.android.ugc.aweme.im.sdk.chat.messagelist.skeleton.cell.IMSkeletonLayoutReusedUISlotAssem",
        "com.ss.android.ugc.aweme.im.sdk.chat.messagelist.skeleton.cell.SkeletonLayoutReusedUISlotAssem"
    )
    private const val BUBBLE = "f62"
    private const val LABEL = "tpx_message_time"
    private const val UNSENT_COLOR = 0xFFE53935.toInt()
    private val MAIN = Handler(Looper.getMainLooper())
    private val ROWS = WeakHashMap<ViewGroup, Any?>()
    private val PATHS = ConcurrentHashMap<Class<*>, Array<Field>>()

    private var clock24: SimpleDateFormat? = null
    private var clock12: SimpleDateFormat? = null
    private var clockLocale: Locale? = null
    private var clockZone: TimeZone? = null

    @JvmStatic
    fun install(loader: ClassLoader?) {
        var hooks = 0
        for (name in SLOTS) {
            val slot = Hooks.findClass(name, loader) ?: continue
            val binder = binder(slot) ?: continue
            Hooks.hook(binder, object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    bound(param.thisObject, param.args[0])
                }
            })
            hooks++
        }
        RuntimeLog.log("message time: binders=$hooks")
    }

    private fun binder(slot: Class<*>): Method? {
        var found: Method? = null
        for (method in Reflect.methods(slot)) {
            val p = method.parameterTypes
            if (method.isSynthetic || method.isBridge || Modifier.isStatic(method.modifiers) ||
                Modifier.isAbstract(method.modifiers) || method.returnType != Void.TYPE ||
                p.size != 1 || p[0].isPrimitive || p[0] == Any::class.java || p[0] == String::class.java ||
                View::class.java.isAssignableFrom(p[0]) || p[0].name.startsWith("java.")
            ) continue
            if (found != null) return null
            found = method
        }
        return found
    }

    private fun bound(slot: Any?, item: Any?) {
        val row = Reflect.call(slot, "getContainerView") as? ViewGroup ?: return
        val message = if (Prefs.on(Prefs.MESSAGE_TIME) || Prefs.on(Prefs.KEEP_UNSENT)) message(item) else null
        ROWS[row] = message
        show(row, message)
    }

    @JvmStatic
    fun unsent(uuid: String) {
        MAIN.post(Safe.run("unsent mark") {
            val rows = ArrayList<ViewGroup>()
            for ((row, msg) in ROWS) {
                if (uuid == Reflect.call(msg, "getUuid")) rows.add(row)
            }
            for (row in rows) show(row, ROWS[row])
        })
    }

    private fun show(row: ViewGroup, message: Any?) {
        var label = Hooks.getExtra(row, LABEL) as? Label
        val time = Prefs.on(Prefs.MESSAGE_TIME)
        val created = if (time) Reflect.call(message, "getCreatedAt") else null
        var text: String? = if (created is Long && created > 0) {
            format(DateFormat.is24HourFormat(row.context)).format(Date(created))
        } else null
        var unsent: String? = null
        if (UnsentMessages.marked(message)) {
            unsent = I18n.get(I18n.S.UNSENT_MARK)
            text = if (text == null) unsent else "$text · $unsent"
        }
        if (text == null) {
            label?.setText(null, null)
            return
        }
        if (label == null) {
            label = Label(row).apply { setBounds(0, 0, 1 shl 14, 1 shl 14) }
            row.overlay.add(label)
            Hooks.setExtra(row, LABEL, label)
        }
        label.setText(text, unsent)
        var bottom = row.paddingBottom
        if (bottom == label.applied) bottom = label.base
        label.base = bottom
        label.applied = bottom + label.height()
        row.setPadding(row.paddingLeft, row.paddingTop, row.paddingRight, label.applied)
    }

    private fun format(twentyFour: Boolean): SimpleDateFormat {
        val locale = I18n.locale()
        val zone = TimeZone.getDefault()
        if (locale != clockLocale || zone != clockZone) {
            clockLocale = locale
            clockZone = zone
            clock24 = null
            clock12 = null
        }
        return if (twentyFour) {
            clock24 ?: SimpleDateFormat("HH:mm", locale).also { clock24 = it }
        } else {
            clock12 ?: SimpleDateFormat("h:mm a", locale).also { clock12 = it }
        }
    }

    private class Label(private val row: ViewGroup) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gap: Int
        private var text: String? = null
        private var mark: String? = null
        private var bubble: View? = null
        var base = 0
        var applied = -1

        init {
            val density = row.resources.displayMetrics.density
            paint.textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, row.resources.displayMetrics)
            paint.color = 0xFF8A8B91.toInt()
            markPaint.textSize = paint.textSize
            markPaint.color = UNSENT_COLOR
            gap = (2 * density).roundToInt()
        }

        fun height(): Int {
            val metrics = paint.fontMetricsInt
            return metrics.descent - metrics.ascent + gap * 2
        }

        fun setText(value: String?, marked: String?) {
            text = value
            mark = marked
            invalidateSelf()
            row.invalidate()
        }

        override fun draw(canvas: Canvas) {
            val currentText = text ?: return
            if (bubble == null) {
                val id = row.resources.getIdentifier(BUBBLE, "id", row.context.packageName)
                bubble = if (id == 0) null else row.findViewById(id)
            }
            val b = bubble
            val target = if (b != null && b.visibility == View.VISIBLE && b.width > 0) b else largest(row) ?: return
            var left = target.left
            var right = target.right
            var parent = target.parent
            while (parent is View && parent !== row) {
                left += parent.left
                right += parent.left
                parent = parent.parent
            }
            val mine = left + right > row.width
            val width = paint.measureText(currentText)
            val x = if (mine) right - width - gap * 3 else (left + gap * 3).toFloat()
            val metrics = paint.fontMetricsInt
            val y = (row.height - row.paddingBottom + height() - gap - metrics.descent).toFloat()
            val baseline = minOf(y, (row.height - metrics.descent).toFloat())
            val currentMark = mark
            if (currentMark == null || !currentText.endsWith(currentMark)) {
                canvas.drawText(currentText, x, baseline, paint)
                return
            }
            val plain = currentText.substring(0, currentText.length - currentMark.length)
            canvas.drawText(plain, x, baseline, paint)
            canvas.drawText(currentMark, x + paint.measureText(plain), baseline, markPaint)
        }

        private fun largest(row: ViewGroup): View? {
            var best: View? = null
            var area = 0L
            for (i in 0 until row.childCount) {
                val child = row.getChildAt(i)
                if (child.visibility != View.VISIBLE || child.width >= row.width * 0.9f) continue
                val size = child.width.toLong() * child.height.toLong()
                if (size > area) {
                    area = size
                    best = child
                }
            }
            return best
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            markPaint.alpha = alpha
        }

        override fun setColorFilter(filter: ColorFilter?) {
            paint.colorFilter = filter
            markPaint.colorFilter = filter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    @JvmStatic
    fun message(item: Any?): Any? {
        if (item == null) return null
        val path = PATHS[item.javaClass]
        if (path != null) {
            var value: Any? = item
            for (field in path) {
                value = try {
                    if (value == null) null else field.get(value)
                } catch (_: Throwable) {
                    null
                }
            }
            if (value != null && isMessage(value)) return value
        }
        val routes = IdentityHashMap<Any, Array<Field>>()
        val queue = ArrayDeque<Array<Any>>()
        queue.add(arrayOf(item, 0, emptyArray<Field>()))
        while (queue.isNotEmpty() && routes.size < 200) {
            val entry = queue.poll() ?: break
            val value = entry[0]
            val depth = entry[1] as Int
            @Suppress("UNCHECKED_CAST")
            val route = entry[2] as Array<Field>
            if (routes.put(value, route) != null) continue
            if (isMessage(value)) {
                PATHS[item.javaClass] = route
                return value
            }
            if (depth >= 4) continue
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                if (type.name.startsWith("java.") || type.name.startsWith("android.")) break
                for (field in Reflect.fields(type)) {
                    val kind = field.type
                    if (Modifier.isStatic(field.modifiers) || kind.isPrimitive || kind == String::class.java ||
                        View::class.java.isAssignableFrom(kind) || List::class.java.isAssignableFrom(kind)
                    ) continue
                    try {
                        field.isAccessible = true
                        val next = field.get(value) ?: continue
                        val longer = route.copyOf(route.size + 1)
                        longer[route.size] = field
                        @Suppress("UNCHECKED_CAST")
                        queue.add(arrayOf(next, depth + 1, longer as Array<Field>))
                    } catch (_: Throwable) {
                    }
                }
                type = type.superclass
            }
        }
        return null
    }

    private fun isMessage(value: Any): Boolean =
        Reflect.method(value.javaClass, "getCreatedAt") != null && Reflect.method(value.javaClass, "getUuid") != null
}
