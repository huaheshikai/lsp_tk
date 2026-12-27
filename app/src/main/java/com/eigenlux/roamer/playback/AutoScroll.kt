package com.eigenlux.roamer.playback

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Foreground
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.media.DownloadModels
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.Palette
import com.golda.patchertiktok.Toggle
import com.golda.patchertiktok.Touch
import com.golda.patchertiktok.Views
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.ArrayDeque
import kotlin.math.roundToInt

/** Auto-scroll in Following, search, chats, and (separately toggled) profiles/liked lists. */
object AutoScroll {
    private const val PANEL = "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel"
    private const val ABILITY = "com.ss.android.ugc.feed.platform.panel.player.IPlayerComponentAbility"
    private const val PAGER = "com.ss.android.ugc.aweme.common.widget.VerticalViewPager"
    private const val MENU_ROW = "com.golda.patchertiktok.autoScrollRow"
    private const val SHARE_PACKAGE = "com.ss.android.ugc.aweme.share.improve.pkg.AwemeSharePackage"
    private const val RECOMMEND = "com.ss.android.ugc.aweme.feed.panel.RecommendFeedFragmentPanel"
    private const val NATIVE = "com.ss.android.ugc.feed.platform.panel.autoscroll.AutoScrollComponent"
    private const val TICK_MS = 400L
    private const val PHOTO_MS = 3_000L
    private val MAIN = Handler(Looper.getMainLooper())

    private var currentAweme: Method? = null
    private var playerAbility: Method? = null
    private var pager: Method? = null
    private var panel = WeakReference<Any>(null)
    private var playing: String? = null
    private var duration = 0L
    private var limit = 0L
    private var last = -1L

    @Volatile
    private var sharePacked = 0L
    private var recommendPanel: Class<*>? = null
    private var shown = WeakReference<Any>(null)

    private val TICK: Runnable = object : Runnable {
        override fun run() {
            try {
                step()
            } catch (error: Throwable) {
                Safe.log("auto-scroll", error)
            }
        }

        private fun step() {
            val feedPanel = panel.get() ?: return
            val id = playing ?: return
            if (!Prefs.on(key(feedPanel)) || !Foreground.shown()) return
            val aweme = invoke(currentAweme, feedPanel) ?: return
            if (id != Reflect.get(aweme, "aid")?.toString()) return
            val value = Reflect.call(invoke(playerAbility, feedPanel), "getCurrentPosition")
            if (value is Number) {
                val position = value.toLong()
                val done = if (limit > 0) {
                    position >= limit || AutoScrollPolicy.looped(last, position, limit)
                } else {
                    AutoScrollPolicy.looped(last, position, duration)
                }
                if (done && next(feedPanel)) {
                    last = -1
                    return
                }
                last = position
            }
            MAIN.postDelayed(this, TICK_MS)
        }
    }

    @JvmStatic
    fun visiblePanel(): Any? = shown.get()

    @JvmStatic
    fun visiblePost(feedPanel: Any?): Any? {
        val reader = currentAweme ?: return null
        return if (feedPanel == null) null else invoke(reader, feedPanel)
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val panelType = Hooks.findClass(PANEL, loader)
        if (panelType == null) {
            RuntimeLog.log("auto-scroll unavailable: feed panel not found")
            return
        }
        val reader = com.eigenlux.roamer.feed.RenderedAdSkip.currentAweme(panelType)
        currentAweme = reader
        recommendPanel = Hooks.findClass(RECOMMEND, loader)
        for (method in Reflect.methods(panelType)) {
            if (method.parameterTypes.isNotEmpty()) continue
            val type = method.returnType.name
            if (playerAbility == null && ABILITY == type) playerAbility = method
            if (pager == null && PAGER == type) pager = method
        }
        val pa = playerAbility
        val pg = pager
        if (reader == null || pa == null || pg == null) {
            RuntimeLog.log("auto-scroll unavailable: player or pager not found")
            return
        }
        reader.isAccessible = true
        pa.isAccessible = true
        pg.isAccessible = true
        for (method in Reflect.methods(panelType)) {
            if (method.name != "onRenderFirstFrame" || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val obj = call.thisObject ?: return
                    shown = WeakReference(obj)
                    if (!recommended(obj)) started(obj)
                }
            })
        }
        Foreground.listen {
            MAIN.removeCallbacks(TICK)
            MAIN.postDelayed(TICK, TICK_MS)
        }
    }

    @JvmStatic
    fun installNative(loader: ClassLoader) {
        val component = Hooks.findClass(NATIVE, loader)
        if (component == null) {
            RuntimeLog.log("native auto-scroll limit unavailable: component not found")
            return
        }
        var keyMethod: Method? = null
        for (hit in Discovery.methodsUsing("first_show_auto_scroll")) {
            val method = own(component, hit)
            if (method != null && method.returnType == String::class.java && method.parameterCount == 0) {
                keyMethod = method
            }
        }
        var hooks = 0
        val feedKey = keyMethod
        if (feedKey != null) {
            feedKey.isAccessible = true
            for (hit in Discovery.methodsUsing("auto_scroll_weak_internet_toast")) {
                val step = own(component, hit) ?: continue
                if (step.returnType != Void.TYPE || step.parameterCount != 0) continue
                Hooks.hook(step, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if ("first_show_auto_scroll" != invoke(feedKey, call.thisObject)) call.setResult(null)
                    }
                })
                hooks++
            }
        }
        RuntimeLog.log("native auto-scroll limit: steps=$hooks")
    }

    private fun own(type: Class<*>, hit: String): Method? {
        val parts = hit.split("#", limit = 2)
        if (parts.size != 2 || parts[0] != type.name) return null
        return Reflect.methods(type).firstOrNull { it.name == parts[1] }
    }

    @JvmStatic
    fun installSharePanel(loader: ClassLoader) {
        val pack = Hooks.findClass(SHARE_PACKAGE, loader)
        if (pack == null) {
            RuntimeLog.log("auto-scroll share panel unavailable: share package not found")
            return
        }
        Touch.install()
        Hooks.hookConstructors(pack, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                sharePacked = SystemClock.uptimeMillis()
            }
        })
        Hooks.findAndHook(Dialog::class.java, "show", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Touch.pressing() || SystemClock.uptimeMillis() - sharePacked > 3_000L) return
                val current = shown.get()
                if (current == null || recommended(current)) return
                val window = (call.thisObject as? Dialog)?.window ?: return
                val decor = window.decorView
                val observer = decor.viewTreeObserver
                observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    private var frames = 0

                    override fun onPreDraw(): Boolean = try {
                        val list = shallowestList(decor)
                        val ready = list != null && list.width > 0
                        if (!ready && ++frames < 30) {
                            true
                        } else {
                            remove(decor, observer, this)
                            if (!ready) {
                                true
                            } else {
                                addToPanel(decor)
                                decor.findViewWithTag<View>(MENU_ROW) == null
                            }
                        }
                    } catch (error: Throwable) {
                        Safe.log("auto-scroll switch", error)
                        true
                    }
                })
            }
        })
    }

    private fun addToPanel(decor: View) {
        if (decor.findViewWithTag<View>(MENU_ROW) != null) return
        val list = shallowestList(decor) ?: return
        val holder = list.parent
        if (holder is ViewGroup) {
            val index = holder.indexOfChild(list)
            val before = if (index > 0) holder.getChildAt(index - 1) else null
            if (before is LinearLayout && before.orientation == LinearLayout.VERTICAL && before.childCount > 0) {
                insert(before, before.getChildAt(before.childCount - 1), before)
                return
            }
        }
        var child: View? = list
        var depth = 0
        while (depth < 6 && child != null) {
            val parent = child.parent
            if (parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL) {
                insert(parent, child, list)
                return
            }
            child = parent as? View
            depth++
        }
    }

    @JvmStatic
    fun shallowestList(root: View?): View? {
        if (root == null) return null
        val queue = ArrayDeque<View>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val view = queue.poll() ?: continue
            if (Views.isRecycler(view)) return view
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
        return null
    }

    private fun insert(list: LinearLayout, after: View, style: View) {
        val sample = Views.firstText(style)
        val color = sample?.currentTextColor ?: Color.WHITE
        val dark = luminance(color) > 0.5f
        val density = list.resources.displayMetrics.density

        val line = LinearLayout(list.context).apply {
            tag = MENU_ROW
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = (56 * density).roundToInt()
            val side = (16 * density).roundToInt()
            setPadding(side, 0, side, 0)
            background = GradientDrawable().apply {
                setColor(if (dark) 0x1AFFFFFF else 0x0D000000)
                cornerRadius = 16 * density
            }
        }

        val iconSize = (24 * density).roundToInt()
        val icon = ImageView(list.context).apply {
            setImageDrawable(Glyph(Glyph.Kind.SCROLL, color, iconSize))
        }
        line.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (12 * density).roundToInt() })

        val title = TextView(list.context).apply {
            text = I18n.get(I18n.S.AUTO_SCROLL_MENU)
            setTextColor(color)
            val minimum = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, list.resources.displayMetrics)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, if (sample != null) maxOf(minimum, sample.textSize) else minimum)
            if (sample != null) typeface = sample.typeface
        }
        line.addView(title, LinearLayout.LayoutParams(0, -2, 1f))

        val toggle = Toggle(list.context, Palette.of(dark))
        val shownPanel = shown.get()
        val prefKey = if (shownPanel == null) Prefs.AUTO_SCROLL else key(shownPanel)
        toggle.setChecked(Prefs.on(prefKey), false)
        line.addView(toggle)
        line.contentDescription = title.text
        toggle.bind(line)
        line.setOnClickListener(Safe.click("auto-scroll switch") {
            val on = !Prefs.on(prefKey)
            Prefs.set(prefKey, on)
            toggle.setChecked(on, true)
            val current = panel.get()
            if (on && current != null) started(current)
        })
        val params = LinearLayout.LayoutParams(-1, -2).apply {
            setMargins((12 * density).roundToInt(), (8 * density).roundToInt(), (12 * density).roundToInt(), 0)
        }
        line.alpha = 0f
        list.addView(line, list.indexOfChild(after) + 1, params)
        val observer = line.viewTreeObserver
        observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean = try {
                if (line.width == 0) {
                    true
                } else {
                    remove(line, observer, this)
                    line.alpha = 1f
                    val live = line.layoutParams as? ViewGroup.MarginLayoutParams ?: return true
                    val cardsList = ArrayList<View>()
                    cards(after, 0, list.width, cardsList)
                    if (cardsList.isNotEmpty() && list === style) {
                        val first = cardsList[0]
                        val listAt = IntArray(2)
                        val cardAt = IntArray(2)
                        val blockAt = IntArray(2)
                        list.getLocationInWindow(listAt)
                        first.getLocationInWindow(cardAt)
                        after.getLocationInWindow(blockAt)
                        live.leftMargin = maxOf(0, cardAt[0] - listAt[0])
                        live.rightMargin = maxOf(0, listAt[0] + list.width - cardAt[0] - first.width)
                        val below = blockAt[1] + after.height - cardAt[1] - first.height
                        live.topMargin = 0
                        live.bottomMargin = if (below in 0..(32 * density).roundToInt()) below else (8 * density).roundToInt()
                        if (below > (32 * density).roundToInt() || below < 0) live.topMargin = (8 * density).roundToInt()
                        line.minimumHeight = first.height
                        copyShape(first, line)
                        line.requestLayout()
                    } else if (cardsList.isNotEmpty()) {
                        val first = cardsList[0]
                        val listAt = IntArray(2)
                        val cardAt = IntArray(2)
                        list.getLocationInWindow(listAt)
                        first.getLocationInWindow(cardAt)
                        live.leftMargin = maxOf(0, cardAt[0] - listAt[0])
                        live.rightMargin = maxOf(0, listAt[0] + list.width - cardAt[0] - first.width)
                        if (cardsList.size > 1) {
                            val nextAt = IntArray(2)
                            cardsList[1].getLocationInWindow(nextAt)
                            val gap = nextAt[1] - cardAt[1] - first.height
                            if (gap in 0..(24 * density).roundToInt()) live.topMargin = gap - endRoom(first)
                        }
                        copyShape(first, line)
                        line.requestLayout()
                    }
                    cardsList.isEmpty()
                }
            } catch (error: Throwable) {
                Safe.log("auto-scroll switch", error)
                true
            }
        })
    }

    private fun remove(
        view: View,
        observer: ViewTreeObserver,
        listener: ViewTreeObserver.OnPreDrawListener,
    ) {
        val live = if (observer.isAlive) observer else view.viewTreeObserver
        if (live.isAlive) live.removeOnPreDrawListener(listener)
    }

    private fun copyShape(from: View, to: View) {
        val state = from.background?.constantState ?: return
        to.background = state.newDrawable(from.resources).mutate()
    }

    private fun endRoom(card: View): Int = (card.parent as? View)?.paddingBottom ?: 0

    private fun cards(view: View, depth: Int, width: Int, out: MutableList<View>) {
        if (depth > 8 || out.size >= 2 || width <= 0) return
        val density = view.resources.displayMetrics.density
        if (depth > 0 && view.background != null &&
            view.width >= width * 0.8f && view.width <= width - 8 * density &&
            view.height >= 40 * density
        ) {
            out.add(view)
            return
        }
        if (view !is ViewGroup) return
        var i = 0
        while (i < view.childCount && out.size < 2) {
            cards(view.getChildAt(i), depth + 1, width, out)
            i++
        }
    }

    private fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    private fun profile(feedPanel: Any): Boolean {
        var type: Class<*>? = feedPanel.javaClass
        while (type != null) {
            if (type.name.endsWith(".ProfileDetailFragmentPanel")) return true
            type = type.superclass
        }
        return false
    }

    private fun recommended(feedPanel: Any): Boolean = recommendPanel?.isInstance(feedPanel) == true

    private fun key(feedPanel: Any): String =
        if (profile(feedPanel)) Prefs.AUTO_SCROLL_PROFILES else Prefs.AUTO_SCROLL

    private fun started(feedPanel: Any) {
        val aweme = invoke(currentAweme, feedPanel) ?: return
        val id = Reflect.get(aweme, "aid")?.toString() ?: return
        if (id != playing || panel.get() !== feedPanel) last = -1
        panel = WeakReference(feedPanel)
        playing = id
        duration = ResumePosition.duration(aweme)
        limit = 0
        if (duration <= 0) {
            val photos = DownloadModels.photoImages(aweme).size
            val seconds = Reflect.call(Reflect.call(aweme, "getMusic"), "getDuration")
            val music = if (seconds is Number) seconds.toLong() * 1_000L else 0L
            if (photos > 0) limit = AutoScrollPolicy.photoTime(photos, PHOTO_MS, music)
        }
        MAIN.removeCallbacks(TICK)
        if (Prefs.on(key(feedPanel)) && (duration > 0 || limit > 0)) MAIN.postDelayed(TICK, TICK_MS)
    }

    private fun next(feedPanel: Any): Boolean {
        val activity = activity(feedPanel)
        if (activity == null || activity.isFinishing || !activity.hasWindowFocus()) return false
        val view = invoke(pager, feedPanel) ?: return false
        val current = Reflect.call(view, "getCurrentItem") as? Int ?: return false
        val target = current + 1
        val adapter = Reflect.call(view, "getAdapter")
        val count = adapter?.let { Reflect.call(it, "getCount") }
        if (count is Int && target >= count) return false
        return try {
            view.javaClass.getMethod("setCurrentItem", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
                .invoke(view, target, true)
            true
        } catch (_: Throwable) {
            try {
                view.javaClass.getMethod("setCurrentItem", Int::class.javaPrimitiveType).invoke(view, target)
                true
            } catch (_: Throwable) {
                false
            }
        }
    }

    private fun activity(feedPanel: Any): Activity? =
        Reflect.call(feedPanel, "getActivity") as? Activity ?: Reflect.get(feedPanel, "activity") as? Activity

    private fun invoke(method: Method?, target: Any?): Any? = try {
        method?.invoke(target)
    } catch (_: Throwable) {
        null
    }
}
