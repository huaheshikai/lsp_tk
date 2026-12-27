package com.eigenlux.roamer.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.Spannable
import android.text.TextUtils
import android.text.style.LineHeightSpan
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.math.roundToInt

/** A single additional row at the end of Profile -> menu, in the menu's own scrolling content. */
object ProfileMenuEntry {
    private const val FRAGMENT = "com.ss.android.ugc.profile.business.profile.menu.ProfilePageMenuFragment"
    private const val WATCH = "com.golda.patchertiktok.menuWatch"
    private val ROW = Any()

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val fragment = Hooks.findClass(FRAGMENT, loader)
        if (fragment == null) {
            RuntimeLog.log("profile menu unavailable: page not found")
            return
        }
        Hooks.findAndHook(fragment, "onViewCreated", View::class.java, Bundle::class.java, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (call.hasThrowable()) return
                val root = call.args[0] as? View ?: return
                val owner = WeakReference(call.thisObject)
                root.post(Safe.run("profile menu") { watch(root, owner) })
            }
        })
        Hooks.hookAll(fragment, "onNodeShow", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val root = Reflect.call(call.thisObject, "getView") as? View ?: return
                val owner = WeakReference(call.thisObject)
                root.post(Safe.run("profile menu") { watch(root, owner) })
            }
        })
    }

    private fun watch(root: View, owner: WeakReference<Any?>) {
        val list = scrollingContent(root, 0) ?: return
        if (Hooks.getExtra(list, WATCH) == null) {
            Hooks.setExtra(list, WATCH, true)
            list.addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or, ob ->
                if (b - t != ob - ot || r - l != or - ol) {
                    v.post(Safe.run("profile menu") { addIfReady(list, root, owner) })
                }
            }
        }
        addIfReady(list, root, owner)
    }

    private fun scrollingContent(root: View, depth: Int): LinearLayout? {
        if (root !is ViewGroup || depth > 7) return null
        if ((root is ScrollView || root.javaClass.name.endsWith("NestedScrollView")) &&
            root.childCount == 1 && root.getChildAt(0) is LinearLayout
        ) {
            val content = root.getChildAt(0) as LinearLayout
            return if (content.orientation == LinearLayout.VERTICAL) content else null
        }
        for (i in 0 until root.childCount) {
            val found = scrollingContent(root.getChildAt(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    @SuppressLint("DiscouragedApi")
    private fun addIfReady(list: LinearLayout, root: View, owner: WeakReference<Any?>) {
        if (!list.isAttachedToWindow || list.childCount < 2 || list.findViewWithTag<View>(ROW) != null) return
        val context = list.context
        val titleId = context.resources.getIdentifier("title_tv", "id", context.packageName)
        if (titleId == 0) return
        var title: TextView? = null
        for (i in list.childCount - 1 downTo 0) {
            val child = list.getChildAt(i)
            if (child.visibility != View.VISIBLE) continue
            val text = child.findViewById<View>(titleId)
            if (text is TextView) {
                title = text
                break
            }
        }
        val sampleTitle = title ?: return
        I18n.use(context.resources.configuration.locales.get(0))
        val label = I18n.get(I18n.S.MOD_SETTINGS)
        val wrapper = LinearLayout(context)
        val open = Safe.click("profile menu") {
            if (SettingsEntry.openFromProfile(wrapper)) dismissMenu(owner.get(), root)
        }
        val row = try {
            nativeRow(sampleTitle, label, open)
        } catch (error: ReflectiveOperationException) {
            RuntimeLog.log("profile menu: using plain row, ${error.javaClass.simpleName}")
            plainRow(sampleTitle, label, open)
        } catch (error: LinkageError) {
            RuntimeLog.log("profile menu: using plain row, ${error.javaClass.simpleName}")
            plainRow(sampleTitle, label, open)
        } catch (error: RuntimeException) {
            RuntimeLog.log("profile menu: using plain row, ${error.javaClass.simpleName}")
            plainRow(sampleTitle, label, open)
        }
        wrapper.tag = ROW
        wrapper.addView(row, LinearLayout.LayoutParams(-1, -2))
        list.addView(wrapper, LinearLayout.LayoutParams(-1, -2))
    }

    @JvmStatic
    fun dismissMenu(fragment: Any?, root: View?) {
        if (fragment == null || root == null || !root.isAttachedToWindow ||
            Reflect.call(fragment, "getView") !== root ||
            "page_setting" != Reflect.call(fragment, "getHoxNodeTag")
        ) return
        var parent: View = root
        for (level in 0..3) {
            val next = parent.parent as? View ?: return
            parent = next
            val id = parent.id
            if (id == View.NO_ID || id == 0) continue
            try {
                if ("viewpager" != parent.resources.getResourceEntryName(id)) continue
            } catch (_: Resources.NotFoundException) {
                continue
            }
            val current = Reflect.call(parent, "getCurrentItem")
            val count = Reflect.call(Reflect.call(parent, "getAdapter"), "getCount")
            if (current !is Int || count !is Int || current <= 0 || current != count - 1) return
            parent.performAccessibilityAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null)
            return
        }
    }

    @Throws(ReflectiveOperationException::class)
    private fun nativeRow(title: TextView, label: String, open: View.OnClickListener): View {
        var model: View = title
        for (level in 0..4) {
            val next = model.parent as? View ?: break
            model = next
            if (model !is LinearLayout) continue
            val type = model.javaClass
            val getAccessory = try {
                type.getMethod("getAccessory")
            } catch (_: NoSuchMethodException) {
                continue
            }
            val existing = getAccessory.invoke(model) ?: continue
            val context = model.context
            val cell = type.getConstructor(Context::class.java, AttributeSet::class.java, java.lang.Integer.TYPE)
                .newInstance(context, null, 0) as View
            type.getMethod("setTitle", CharSequence::class.java).invoke(cell, label)
            type.getMethod("setTitleMaxLines", java.lang.Integer.TYPE).invoke(cell, 2)
            (cell as LinearLayout).gravity = model.gravity
            type.getMethod("setWithSeparator", java.lang.Boolean.TYPE).invoke(cell, false)
            setIcon(cell)
            val arrow = existing.javaClass.getConstructor(Context::class.java, AttributeSet::class.java)
                .newInstance(context, null)
            var attach: Method? = null
            for (method in Reflect.methods(existing.javaClass)) {
                if (!Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
                    method.parameterCount == 1 && method.parameterTypes[0] == View.OnClickListener::class.java
                ) {
                    if (attach != null) throw NoSuchMethodException("multiple disclosure actions")
                    attach = method
                }
            }
            if (attach == null) throw NoSuchMethodException("disclosure action")
            attach.invoke(arrow, open)
            type.getMethod("setAccessory", getAccessory.returnType).invoke(cell, arrow)
            if (!cell.hasOnClickListeners()) cell.setOnClickListener(open)
            carryInsets(model, cell, 0)
            val rendered = cell.findViewById<TextView>(title.id)
            if (rendered == null || !label.contentEquals(rendered.text)) throw NoSuchFieldException("title")
            rendered.setTextColor(title.textColors)
            rendered.typeface = title.typeface
            if (rendered.textSize != title.textSize) {
                rendered.setTextSize(TypedValue.COMPLEX_UNIT_PX, title.textSize)
            }
            rendered.ellipsize = TextUtils.TruncateAt.END
            matchTitleLines(rendered, title, label)

            val icons = ArrayList<ImageView>(2)
            collectIcons(cell, icons)
            if (icons.size != 2) throw NoSuchFieldException("disclosure icons")
            val color = title.currentTextColor
            HostIcons.configure(icons[0], "puzzle", dp(context, 20), dp(context, 20), color)
            HostIcons.configure(
                icons[1],
                "chevron_right_slim_thin_ltr",
                dp(context, 8),
                dp(context, 16),
                (color and 0x00ffffff) or 0xa6000000.toInt()
            )
            return cell
        }
        throw NoSuchMethodException("profile disclosure row")
    }

    private fun matchTitleLines(rendered: TextView, sample: TextView, label: String) {
        val layout = sample.layout ?: return
        if (layout.lineCount == 0) return
        val ascent = layout.getLineAscent(0)
        val descent = layout.getLineDescent(0)
        if (ascent >= 0 || descent < 0 || descent - ascent < sample.textSize) return
        rendered.includeFontPadding = false
        rendered.setLineSpacing(0f, 1f)
        rendered.minHeight = 0
        rendered.setPaddingRelative(sample.paddingStart, 0, sample.paddingEnd, 0)
        rendered.setText(label, TextView.BufferType.SPANNABLE)
        val text = rendered.text as? Spannable ?: return
        for (span in text.getSpans(0, text.length, LineHeightSpan::class.java)) text.removeSpan(span)
        val metrics = LineHeightSpan { _, _, _, _, _, fm ->
            fm.top = ascent
            fm.ascent = ascent
            fm.bottom = descent
            fm.descent = descent
        }
        text.setSpan(metrics, 0, text.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun collectIcons(view: View, icons: MutableList<ImageView>) {
        if (view.visibility != View.VISIBLE) return
        if (HostIcons.isIcon(view)) icons.add(view as ImageView)
        if (view !is ViewGroup) return
        for (i in 0 until view.childCount) collectIcons(view.getChildAt(i), icons)
    }

    @SuppressLint("DiscouragedApi")
    @Throws(ReflectiveOperationException::class)
    private fun setIcon(cell: View) {
        val context = cell.context
        val id = context.resources.getIdentifier("icon_puzzle", "raw", context.packageName)
        if (id == 0) throw NoSuchFieldException("menu icon")
        for (method in Reflect.methods(cell.javaClass)) {
            if (method.name != "setIcon" || method.parameterCount != 1) continue
            val type = method.parameterTypes[0]
            if (type.isInterface || type.isPrimitive) continue
            val icon = type.getConstructor().newInstance()
            var ids = 0
            var sizes = 0
            for (field in Reflect.fields(type)) {
                if (field.type != java.lang.Integer.TYPE || Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                val initial = field.getInt(icon)
                if (initial == 0) {
                    field.setInt(icon, id)
                    ids++
                }
                if (initial == -1) {
                    field.setInt(icon, dp(context, 20))
                    sizes++
                }
            }
            if (ids != 1 || sizes != 2) continue
            method.invoke(cell, icon)
            return
        }
        throw NoSuchMethodException("menu icon")
    }

    private fun carryInsets(sample: View, target: View, depth: Int) {
        if (depth > 5 || sample.javaClass != target.javaClass) return
        target.setPaddingRelative(sample.paddingStart, sample.paddingTop, sample.paddingEnd, sample.paddingBottom)
        val src = sample.layoutParams as? ViewGroup.MarginLayoutParams
        val dst = target.layoutParams as? ViewGroup.MarginLayoutParams
        if (src != null && dst != null) {
            dst.marginStart = src.marginStart
            dst.marginEnd = src.marginEnd
            dst.topMargin = src.topMargin
            dst.bottomMargin = src.bottomMargin
            if (target is ImageView) {
                dst.width = src.width
                dst.height = src.height
            }
            target.layoutParams = dst
        }
        if (sample !is ViewGroup || target !is ViewGroup) return
        if (sample.childCount != target.childCount) return
        for (i in 0 until sample.childCount) carryInsets(sample.getChildAt(i), target.getChildAt(i), depth + 1)
    }

    private fun plainRow(sample: TextView, label: String, open: View.OnClickListener): View {
        val context = sample.context
        val color = sample.currentTextColor
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(context, 24), dp(context, 12), dp(context, 24), dp(context, 12))
            minimumHeight = dp(context, 48)
        }
        val icon = HostIcons.create(context, "puzzle", dp(context, 20), color) ?: ImageView(context).apply {
            setImageDrawable(Glyph(Glyph.Kind.TUNE, color, dp(context, 20)))
        }
        row.addView(icon, dp(context, 20), dp(context, 20))
        val text = TextView(context).apply {
            this.text = label
            setTextSize(TypedValue.COMPLEX_UNIT_PX, sample.textSize)
            setTextColor(sample.textColors)
            typeface = sample.typeface
            includeFontPadding = false
            setPaddingRelative(dp(context, 12), 0, dp(context, 8), 0)
        }
        row.addView(text, LinearLayout.LayoutParams(0, -2, 1f))
        val arrow = ImageView(context).apply {
            setImageDrawable(Glyph(Glyph.Kind.CHEVRON, (color and 0x00ffffff) or 0xa6000000.toInt(), dp(context, 16)))
        }
        row.addView(arrow, dp(context, 16), dp(context, 16))
        row.background = RippleDrawable(
            ColorStateList.valueOf((color and 0x00ffffff) or 0x18000000),
            null,
            ColorDrawable(0xffffffff.toInt())
        )
        row.contentDescription = label
        row.isFocusable = true
        row.setOnClickListener(open)
        return row
    }

    private fun dp(context: Context, value: Int): Int =
        (context.resources.displayMetrics.density * value).roundToInt()
}
