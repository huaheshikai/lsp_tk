package com.eigenlux.roamer.chat

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Fonts
import com.golda.patchertiktok.Views
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.ArrayDeque
import java.util.IdentityHashMap
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Predicate
import kotlin.math.roundToInt

/**
 * "Read all": holding the bottom Inbox tab marks every chat read.
 */
object InboxReadAll {
    private const val TAB = "com.ss.android.ugc.aweme.hometab.base.BottomTabNode"
    private const val INBOX_TAG = "NOTIFICATION"
    private const val CORE_SERVICE = "com.bytedance.ies.im.core.api.proxy.IIMCoreProxyService"
    private const val ALL_QUERY = "IMConversationDao getAllConversation sql = "
    private val MAIN = Handler(Looper.getMainLooper())
    private val RUNNING = AtomicBoolean()

    private var loader: ClassLoader? = null
    private var allChats: InboxQuery? = null
    private val BULK = ConcurrentHashMap<Class<*>, Method>()
    private val NONE: Method = Reflect.methods(InboxReadAll::class.java)[0]

    @JvmStatic
    fun install(classLoader: ClassLoader?) {
        loader = classLoader
        val tab = Hooks.findClass(TAB, classLoader)
        allChats = InboxQuery.resolve(classLoader, Discovery.methodsUsing(ALL_QUERY))
        if (tab == null || allChats == null) {
            RuntimeLog.log("read all unavailable: " + if (tab == null) "tab not found" else "query missing or ambiguous")
            return
        }
        var hooks = 0
        for (method in Reflect.methods(tab)) {
            if (method.returnType != View::class.java || method.parameterTypes.size != 1 ||
                Modifier.isStatic(method.modifiers)
            ) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    val result = param.getResult()
                    if (result is View && INBOX_TAG == Reflect.call(param.thisObject, "tag")) {
                        attach(result)
                    }
                }
            })
            hooks++
        }
        RuntimeLog.log("read all: tab hooks=$hooks")
    }

    private fun attach(tab: View) {
        tab.setOnLongClickListener { view ->
            if (!Prefs.on(Prefs.READ_ALL)) return@setOnLongClickListener false
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            if (RUNNING.compareAndSet(false, true)) {
                Thread(Safe.run("read all") { offer(view) }, "tpx-read-all").start()
            }
            true
        }
    }

    private class Batch {
        var facade: Any? = null
        var bulk: Method? = null
        var chats: List<*> = emptyList<Any?>()
        var unread = 0
    }

    private fun offer(tab: View) {
        var batch: Batch? = null
        try {
            batch = load()
        } catch (error: Throwable) {
            RuntimeLog.log("read all failed: ${error.javaClass.simpleName}")
        } finally {
            RUNNING.set(false)
        }
        val ready = batch
        MAIN.post(Safe.run("read all") { show(tab, ready) })
    }

    @Throws(ReflectiveOperationException::class)
    private fun load(): Batch? {
        val query = allChats ?: return null
        val social = StreakSentCheck.socialObjects(StreakApi.service(loader, CORE_SERVICE))
        val dao = find(social) { query.method.declaringClass.isInstance(it) } ?: return null
        val chats = list(query.invoke(dao)) ?: return null
        val batch = Batch().apply { this.chats = chats }
        for (chat in chats) {
            val count = Reflect.call(chat, "getUnreadCount")
            if (count is Number && count.toLong() > 0) batch.unread++
        }
        if (chats.isEmpty()) return batch
        val chatType = chats[0]?.javaClass ?: return batch
        val facade = find(social) { bulk(it.javaClass, chatType) != null }
        batch.facade = facade
        batch.bulk = if (facade == null) null else bulk(facade.javaClass, chatType)
        return batch
    }

    private fun show(tab: View, batch: Batch?) {
        val activity = Views.activity(tab.context) ?: return
        if (activity.isFinishing) return
        if (batch == null || (batch.unread > 0 && batch.bulk == null)) {
            toast(tab, I18n.get(I18n.S.READ_ALL_FAILED))
            return
        }
        if (batch.unread == 0) {
            toast(tab, I18n.get(I18n.S.READ_ALL_NONE))
            return
        }
        confirm(activity, batch.unread) {
            if (RUNNING.compareAndSet(false, true)) {
                Thread(Safe.run("read all") { mark(tab, batch) }, "tpx-read-all").start()
            }
        }
    }

    private fun confirm(activity: Activity, unread: Int, yes: () -> Unit) {
        val density = activity.resources.displayMetrics.density
        val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val surface = if (dark) 0xFF2A2A2A.toInt() else 0xFFFFFFFF.toInt()
        val primary = if (dark) 0xFFFFFFFF.toInt() else 0xFF161823.toInt()
        val secondary = if (dark) 0xFFC2C2C6.toInt() else 0xFF5F6066.toInt()
        val divider = if (dark) 0xFF3A3A3A.toInt() else 0xFFE3E3E4.toInt()
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = 14 * density
            }
            clipToOutline = true
        }
        val title = label(activity, I18n.get(I18n.S.READ_ALL_CONFIRM), 17f, primary, Fonts.bold(activity))
        title.setPadding(dp(density, 20), dp(density, 24), dp(density, 20), dp(density, 6))
        box.addView(title)
        val text = label(
            activity,
            String.format(Locale.ROOT, I18n.get(I18n.S.READ_ALL_CONFIRM_TEXT), unread),
            14f,
            secondary,
            Fonts.regular(activity)
        )
        text.setPadding(dp(density, 20), 0, dp(density, 20), dp(density, 20))
        box.addView(text)
        box.addView(button(activity, dialog, I18n.get(I18n.S.READ_ALL_ACTION), 0xFFFE2C55.toInt(), divider, density, yes))
        box.addView(button(activity, dialog, activity.getString(android.R.string.cancel), primary, divider, density, null))
        dialog.setContentView(box)
        val window = dialog.window
        if (window != null) {
            window.setBackgroundDrawable(ColorDrawable(0))
            val width = minOf(activity.resources.displayMetrics.widthPixels - dp(density, 56), dp(density, 320))
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }

    private fun label(context: Context, value: String, size: Float, color: Int, face: Typeface): TextView =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            typeface = face
            gravity = Gravity.CENTER
        }

    private fun button(
        activity: Activity,
        dialog: Dialog,
        value: String,
        color: Int,
        divider: Int,
        density: Float,
        action: (() -> Unit)?
    ): View {
        val holder = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val line = View(activity).apply { setBackgroundColor(divider) }
        holder.addView(line, LinearLayout.LayoutParams(-1, maxOf(1, (density * 0.5f).roundToInt())))
        val btn = label(activity, value, 15f, color, Fonts.semibold(activity))
        val ripple = TypedValue()
        if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            btn.setBackgroundResource(ripple.resourceId)
        }
        btn.setOnClickListener(Safe.click("read all") {
            dialog.dismiss()
            action?.invoke()
        })
        holder.addView(btn, LinearLayout.LayoutParams(-1, dp(density, 50)))
        return holder
    }

    private fun dp(density: Float, value: Int): Int = (value * density).roundToInt()

    private fun mark(tab: View, batch: Batch) {
        var done = false
        try {
            val bulkMethod = batch.bulk ?: return
            val callback = bulkMethod.parameterTypes[1]
            val quiet = if (callback.isInterface) {
                Proxy.newProxyInstance(loader, arrayOf(callback)) { _, method, _ -> defaultValue(method.returnType) }
            } else {
                null
            }
            bulkMethod.invoke(batch.facade, batch.chats, quiet)
            done = true
        } catch (error: Throwable) {
            RuntimeLog.log("read all failed: ${error.javaClass.simpleName}")
        } finally {
            RUNNING.set(false)
        }
        toast(tab, I18n.get(if (done) I18n.S.READ_ALL_DONE else I18n.S.READ_ALL_FAILED))
    }

    private fun toast(tab: View, text: String) {
        MAIN.post(Safe.run("read all") { Toast.makeText(tab.context, text, Toast.LENGTH_SHORT).show() })
    }

    private fun bulk(type: Class<*>, chatType: Class<*>): Method? {
        val known = BULK[type]
        if (known != null) return if (known == NONE) null else known
        val pairs = ArrayList<Method>()
        for (method in Reflect.methods(type)) {
            val p = method.parameterTypes
            if (method.returnType == Void.TYPE && p.size == 2 && p[0] == List::class.java &&
                !Modifier.isStatic(method.modifiers) && !p[1].isPrimitive
            ) {
                pairs.add(method)
            }
        }
        var found: Method? = null
        if (pairs.size >= 2) {
            val reads = "${chatType.name}#getConversationId"
            for (method in pairs) {
                if (Discovery.invokedBy(type.name, method.name).contains(reads)) {
                    found = method
                    found.isAccessible = true
                    break
                }
            }
        }
        BULK[type] = found ?: NONE
        return found
    }

    private fun find(roots: List<Any>, wanted: Predicate<Any>): Any? {
        val seen = IdentityHashMap<Any, Boolean>()
        val queue = ArrayDeque<Array<Any>>()
        for (root in roots) queue.add(arrayOf(root, 0))
        while (queue.isNotEmpty() && seen.size < 4000) {
            val entry = queue.poll() ?: break
            val value = entry[0]
            val depth = entry[1] as Int
            if (seen.put(value, true) != null) continue
            if (wanted.test(value)) return value
            if (depth >= 6) continue
            var owner: Class<*>? = value.javaClass
            while (owner != null && owner != Any::class.java) {
                val name = owner.name
                if (name.startsWith("java.") || name.startsWith("android.") || name.startsWith("kotlin.")) break
                for (field in Reflect.fields(owner)) {
                    val kind = field.type
                    if (Modifier.isStatic(field.modifiers) || kind.isPrimitive || kind == String::class.java ||
                        View::class.java.isAssignableFrom(kind)
                    ) continue
                    try {
                        field.isAccessible = true
                        val next = field.get(value)
                        if (next != null) queue.add(arrayOf(next, depth + 1))
                    } catch (_: Throwable) {
                    }
                }
                owner = owner.superclass
            }
        }
        return null
    }

    private fun list(result: Any?): List<*>? {
        if (result is List<*>) return result
        if (result == null) return null
        for (field in Reflect.fields(result.javaClass)) {
            try {
                field.isAccessible = true
                val value = field.get(result)
                if (value is List<*>) return value
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun defaultValue(type: Class<*>): Any? = when (type) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        Float::class.javaPrimitiveType -> 0f
        Double::class.javaPrimitiveType -> 0.0
        Short::class.javaPrimitiveType -> 0.toShort()
        Byte::class.javaPrimitiveType -> 0.toByte()
        Char::class.javaPrimitiveType -> '\u0000'
        else -> null
    }
}
