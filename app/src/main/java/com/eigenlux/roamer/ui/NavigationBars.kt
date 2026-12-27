package com.eigenlux.roamer.ui

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** TikTok's own feed tabs. No system UI flags, screen-wide lookups or timers. */
class NavigationBars {
    enum class Kind { TOP, BOTTOM, FRIENDS, CREATE }

    private val entries = WeakHashMap<View, Entry>()
    private var dimTop = false
    private var dimBottom = false
    private var hideFriends = false
    private var hideCreate = false

    private val stripListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(strip: View) {
            try {
                bind(topTarget(strip), Kind.TOP)
            } catch (error: Throwable) {
                Safe.log(LOG, error)
            }
        }

        override fun onViewDetachedFromWindow(strip: View) {}
    }

    private fun bindStrip(strip: View) {
        strip.removeOnAttachStateChangeListener(stripListener)
        strip.addOnAttachStateChangeListener(stripListener)
        if (strip.isAttachedToWindow) stripListener.onViewAttachedToWindow(strip)
    }

    private fun refresh() {
        configure(
            Prefs.on(Prefs.DIM_TOP_BAR),
            Prefs.on(Prefs.DIM_BOTTOM_BAR),
            Prefs.on(Prefs.HIDE_FRIENDS_TAB),
            Prefs.on(Prefs.HIDE_CREATE_TAB)
        )
    }

    fun configure(top: Boolean, bottom: Boolean, friends: Boolean, create: Boolean) {
        if (dimTop == top && dimBottom == bottom && hideFriends == friends && hideCreate == create) return
        dimTop = top
        dimBottom = bottom
        hideFriends = friends
        hideCreate = create
        for ((view, entry) in entries) {
            entry.update(view)
        }
    }

    fun bind(view: View, kind: Kind?) {
        var old = entries[view]
        if (old != null && old.kind != kind) {
            old.stop(view)
            entries.remove(view)
            old = null
        }
        if (kind == null) return
        if (old == null) {
            old = Entry(kind)
            entries[view] = old
        }
        old.update(view)
    }

    private inner class Entry(val kind: Kind) : View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        var watching = false
        var hidden = false
        var previous = Float.NaN

        fun dim(): Boolean = if (kind == Kind.TOP) dimTop else dimBottom
        fun hide(): Boolean = (kind == Kind.FRIENDS && hideFriends) || (kind == Kind.CREATE && hideCreate)

        fun update(view: View) {
            if (!dim() && !hide()) {
                stop(view)
                return
            }
            if (!watching) {
                watching = true
                view.addOnAttachStateChangeListener(this)
                view.addOnLayoutChangeListener(this)
            }
            if (view.isAttachedToWindow) apply(view, dim(), hide())
        }

        fun stop(view: View) {
            if (!watching) return
            watching = false
            view.removeOnLayoutChangeListener(this)
            view.removeOnAttachStateChangeListener(this)
            apply(view, false, false)
        }

        fun apply(view: View, dim: Boolean, hide: Boolean) {
            try {
                val visibility = view.visibility
                if (visibility != View.GONE) hidden = false
                if (hide && visibility == View.VISIBLE) {
                    hidden = true
                    view.visibility = View.GONE
                } else if (!hide && hidden) {
                    hidden = false
                    view.visibility = View.VISIBLE
                }
                val current = view.alpha
                if (current != DIM) previous = Float.NaN
                if (dim && current > DIM) {
                    previous = current
                    view.alpha = DIM
                } else if (!dim && !previous.isNaN()) {
                    view.alpha = previous
                    previous = Float.NaN
                }
            } catch (error: Throwable) {
                Safe.log(LOG, error)
            }
        }

        override fun onViewAttachedToWindow(view: View) {
            if (watching) apply(view, dim(), hide())
        }

        override fun onViewDetachedFromWindow(view: View) {
            apply(view, false, false)
        }

        override fun onLayoutChange(view: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
            if (watching && view.isAttachedToWindow) apply(view, dim(), hide())
        }
    }

    companion object {
        private const val BOTTOM = "com.ss.android.ugc.aweme.hometab.base.BottomTabNode"
        private const val TOP = "com.ss.android.ugc.aweme.homepage.ui.view.tab.top.TopTabLayoutAbility"
        private const val LOG = "navigation bars"
        private val MAIN = Handler(Looper.getMainLooper())
        private val LIVE = NavigationBars()
        const val DIM = 0.48f

        @JvmStatic
        fun install(loader: ClassLoader?) {
            LIVE.refresh()
            Prefs.listen { onMain { LIVE.refresh() } }
            val single = installBottom(Hooks.findClass(BOTTOM, loader))
            val group = installBottom(Hooks.findClass(BOTTOM + "Group", loader))
            val top = installTop(Hooks.findClass(TOP, loader))
            if (!single && !group) RuntimeLog.log("navigation bars unavailable: bottom tab factory")
            if (!top) RuntimeLog.log("navigation bars unavailable: top tab strip")
        }

        private fun onMain(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) action()
            else MAIN.post(Safe.run(LOG, action))
        }

        @JvmStatic
        fun factory(node: Class<*>?): Method? {
            if (node == null) return null
            var match: Method? = null
            for (method in Reflect.methods(node)) {
                if (method.returnType != View::class.java || method.parameterCount != 1 ||
                    Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
                    !method.parameterTypes[0].isInterface
                ) continue
                if (match != null) return null
                match = method
            }
            return match
        }

        private fun installBottom(node: Class<*>?): Boolean {
            val method = factory(node) ?: return false
            return Hooks.tryHook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val view = call.getResult() as? View ?: return
                    val kind = bottomKind(Reflect.call(call.thisObject, "tag"))
                    onMain { LIVE.bind(view, kind) }
                }
            })
        }

        @JvmStatic
        fun bottomKind(tag: Any?): Kind? {
            if (tag !is String || tag.isEmpty()) return null
            return when (tag) {
                "FRIENDS_TAB" -> Kind.FRIENDS
                "PUBLISH" -> Kind.CREATE
                else -> Kind.BOTTOM
            }
        }

        private fun installTop(type: Class<*>?): Boolean {
            if (type == null) return false
            for (constructor in Reflect.constructors(type)) {
                val args = constructor.parameterTypes
                if (args.size != 2 || !HorizontalScrollView::class.java.isAssignableFrom(args[0]) ||
                    args[1] != FrameLayout::class.java
                ) continue
                return Hooks.tryHook(constructor, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        val strip = call.args[0] as? HorizontalScrollView ?: return
                        onMain { LIVE.bindStrip(strip) }
                    }
                })
            }
            return false
        }

        @JvmStatic
        fun topTarget(strip: View): View {
            var parent = strip.parent
            var depth = 0
            while (depth < 10 && parent is View) {
                if (parent === strip.rootView || parent.id == android.R.id.content) break
                val id = parent.id
                if (id == 0x7f0a6f86 || id == 0x7f0a6fbf) {
                    try {
                        val name = parent.resources.getResourceEntryName(id)
                        if ((id == 0x7f0a6f86 && name == "wdu") || (id == 0x7f0a6fbf && name == "v2v")) return parent
                    } catch (_: Resources.NotFoundException) {
                    }
                }
                depth++
                parent = parent.parent
            }
            return strip
        }
    }
}
