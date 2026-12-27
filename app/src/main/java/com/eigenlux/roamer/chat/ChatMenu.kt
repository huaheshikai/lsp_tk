package com.eigenlux.roamer.chat

import android.app.Activity
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.feed.TextActions
import com.eigenlux.roamer.media.DownloadFormat
import com.eigenlux.roamer.media.DownloadModels
import com.eigenlux.roamer.media.DownloadsPlus
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.HostIcons
import com.golda.patchertiktok.Views
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

/**
 * Rows added to TikTok's message menu (Reply, Forward, Save…).
 */
object ChatMenu {
    private const val PRESS = "com.ss.android.ugc.aweme.im.sdk.chat.ui.adapter.MessageListLongPressAssem"
    private const val SLOT = "com.ss.android.ugc.aweme.im.sdk.chat.ui.gif.StoreStickerCardReusedUISlot"
    private const val TEMPLATE = "com.ss.android.ugc.aweme.im.message.template.card.StickerTemplate"
    private const val ROW = "tpx_chat_menu_rows"

    private val SLOTS = Collections.synchronizedMap(WeakHashMap<View, Any>())
    private var templateGetter: Method? = null

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val press = Hooks.findClass(PRESS, loader)
        val slot = Hooks.findClass(SLOT, loader)
        val template = Hooks.findClass(TEMPLATE, loader)
        if (press == null || slot == null || template == null) {
            RuntimeLog.log("chat menu unavailable: classes not found")
            return
        }
        var getter: Method? = null
        for (method in Reflect.methods(slot)) {
            if (method.parameterTypes.isEmpty() && method.returnType == template && !Modifier.isStatic(method.modifiers)) {
                if (getter != null) {
                    RuntimeLog.log("chat menu unavailable: sticker getter ambiguous")
                    return
                }
                getter = method
            }
        }
        if (getter == null) {
            RuntimeLog.log("chat menu unavailable: sticker getter not found")
            return
        }
        getter.isAccessible = true
        templateGetter = getter

        val remember = object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                val view = Reflect.call(param.thisObject, "getContainerView")
                val target = param.thisObject
                if (view is View && target != null) SLOTS[view] = target
            }
        }
        var binds = 0
        for (method in Reflect.methods(slot)) {
            if (method.parameterTypes.size == 1 && method.returnType == Void.TYPE &&
                !Modifier.isStatic(method.modifiers) && !Modifier.isAbstract(method.modifiers) &&
                !View::class.java.isAssignableFrom(method.parameterTypes[0])
            ) {
                Hooks.hook(method, remember)
                binds++
            }
        }
        var menus = 0
        for (method in Reflect.methods(press)) {
            if (method.parameterTypes.size != 1 || method.returnType != Void.TYPE || method.isBridge) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    if (Prefs.on(Prefs.CHAT_STICKER) || Prefs.on(Prefs.GHOST_READ) || Prefs.on(Prefs.MESSAGE_LINKS)) {
                        pressed(param.args[0])
                    }
                }
            })
            menus++
        }
        RuntimeLog.log("chat menu: binds=$binds menus=$menus")
    }

    private fun pressed(payload: Any?) {
        if (payload == null) return
        var bubble: View? = null
        var actions: List<*>? = null
        var chat: String? = null
        for (field in Reflect.fields(payload.javaClass)) {
            try {
                field.isAccessible = true
                val value = field.get(payload)
                if (value is View && bubble == null) bubble = value
                if (value is List<*> && actions == null) actions = value
                val id = if (!Prefs.on(Prefs.GHOST_READ) || value == null) null else Reflect.call(value, "getConversationId")
                if (id is String && chat == null) chat = id
            } catch (_: Throwable) {
            }
        }
        val pressedBubble = bubble ?: return
        val actionList = actions ?: return
        if (actionList.isEmpty()) return
        val rows = ArrayList<Row>()
        val sticker = if (Prefs.on(Prefs.CHAT_STICKER)) sticker(pressedBubble) else emptyList()
        val activity = Views.activity(pressedBubble.context) ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val message = TextActions.message(pressedBubble)
        if (message != null) {
            rows.add(Row(I18n.get(I18n.S.MESSAGE_LINKS), Glyph.Kind.GLOBE) {
                if (!message.current()) return@Row
                activity.window.decorView.post(Safe.run("message links") {
                    if (message.current()) message.choice.show(activity)
                })
            })
        }
        if (sticker.isNotEmpty()) {
            rows.add(Row(I18n.get(I18n.S.CM_SAVE_STICKER), Glyph.Kind.DOWNLOAD) {
                DownloadsPlus.save(activity, "chat_sticker_${System.currentTimeMillis()}", sticker)
            })
        }
        val conversation = chat
        if (Prefs.on(Prefs.GHOST_READ) && ReadReceipts.unsent(conversation)) {
            rows.add(Row(I18n.get(I18n.S.READ_NOW), Glyph.Kind.CHECK) { ReadReceipts.markRead(conversation) })
        }
        if (rows.isEmpty()) return
        val decor = activity.window.decorView
        val count = actionList.size
        val observer = decor.viewTreeObserver
        observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            private var frames = 0

            override fun onPreDraw(): Boolean = try {
                guardedPreDraw()
            } catch (error: Throwable) {
                Safe.log("chat menu", error)
                true
            }

            private fun guardedPreDraw(): Boolean {
                val menu = menu(decor, count)
                if (menu == null && ++frames < 40) return true
                val live = if (observer.isAlive) observer else decor.viewTreeObserver
                if (live.isAlive) live.removeOnPreDrawListener(this)
                val holder = menu?.parent as? FrameLayout ?: return true
                if (holder.findViewWithTag<View>(ROW) != null) return true
                addRows(activity, holder, menu, rows)
                return false
            }
        })
    }

    private fun sticker(bubble: View): List<DownloadModels.Item> {
        val getter = templateGetter ?: return emptyList()
        val views = ArrayList<View>()
        collect(bubble, views, 0)
        for (view in views) {
            val slot = SLOTS[view] ?: continue
            try {
                val template = getter.invoke(slot)
                val image = Reflect.get(template, "imageComponent")
                val urls = Reflect.get(image, "urls")
                val key = Reflect.get(image, "decryptKey")
                if (urls !is List<*> || (key != null && "" != key)) continue
                val list = urls.filterIsInstance<String>()
                if (list.isNotEmpty()) {
                    return listOf(DownloadModels.Item(DownloadFormat.Kind.PHOTO, list, 0, 0, 0, 0, false))
                }
            } catch (_: Throwable) {
            }
        }
        return emptyList()
    }

    private fun collect(view: View, out: MutableList<View>, depth: Int) {
        out.add(view)
        if (depth > 8 || view !is ViewGroup) return
        for (i in 0 until view.childCount) collect(view.getChildAt(i), out, depth + 1)
    }

    private fun menu(root: View, rows: Int): ViewGroup? {
        if (root.visibility != View.VISIBLE || root !is ViewGroup) return null
        if (Views.isRecycler(root) && root.childCount == rows && root.width > 0) {
            var labelled = true
            var i = 0
            while (i < rows && labelled) {
                labelled = Views.firstText(root.getChildAt(i)) != null
                i++
            }
            if (labelled) return root
        }
        for (i in root.childCount - 1 downTo 0) {
            val found = menu(root.getChildAt(i), rows)
            if (found != null) return found
        }
        return null
    }

    private class Row(val title: String, val icon: Glyph.Kind, val action: () -> Unit)

    private fun addRows(activity: Activity, holder: FrameLayout, menu: ViewGroup, rows: List<Row>) {
        val sample = menu.getChildAt(0)
        val label = Views.firstText(sample) ?: return
        if (sample.height == 0) return
        val parent = label.parent as? ViewGroup
        val theirIcon = if (parent != null && parent.childCount > 1) parent.getChildAt(0) else null
        val density = menu.resources.displayMetrics.density
        val labelX = offset(label, sample)
        val size = if (theirIcon != null && theirIcon.width > 0) theirIcon.width else (24 * density).roundToInt()
        val iconLeft = if (theirIcon != null) offset(theirIcon, sample) else maxOf(0, labelX - size - (12 * density).roundToInt())
        val height = sample.height
        val ripple = TypedValue()
        val hasRipple = activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)

        val block = LinearLayout(holder.context).apply {
            tag = ROW
            orientation = LinearLayout.VERTICAL
        }
        for (item in rows) {
            val row = LinearLayout(holder.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val icon = (if (item.icon == Glyph.Kind.GLOBE) {
                HostIcons.create(holder.context, "link_fill", size, label.currentTextColor)
            } else null) ?: ImageView(holder.context).apply {
                setImageDrawable(Glyph(item.icon, label.currentTextColor, size))
            }
            val iconParams = LinearLayout.LayoutParams(size, size).apply {
                leftMargin = iconLeft
                rightMargin = maxOf(0, labelX - iconLeft - size)
            }
            row.addView(icon, iconParams)
            val title = TextView(holder.context).apply {
                text = item.title
                setTextColor(label.currentTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, label.textSize)
                typeface = label.typeface
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(label.totalPaddingLeft, 0, 0, 0)
            }
            row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            if (hasRipple) row.setBackgroundResource(ripple.resourceId)
            row.setOnClickListener(Safe.click("chat menu") {
                item.action()
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            })
            block.addView(row, LinearLayout.LayoutParams(-1, height))
        }
        val total = height * rows.size
        menu.clipToPadding = false
        menu.setPadding(menu.paddingLeft, menu.paddingTop, menu.paddingRight, menu.paddingBottom + total)
        val params = FrameLayout.LayoutParams(sample.width, total, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = offset(sample, holder) - holder.paddingLeft
            bottomMargin = maxOf(0, holder.height - menu.bottom)
        }
        holder.addView(block, params)
    }

    private fun offset(view: View, ancestor: View): Int {
        var x = 0
        var v: View? = view
        while (v != null && v !== ancestor) {
            val p = v.parent as? View
            x += v.left - (p?.scrollX ?: 0)
            v = p
        }
        return x
    }
}
