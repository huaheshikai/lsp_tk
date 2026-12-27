package com.eigenlux.roamer.playback

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.eigenlux.roamer.core.Foreground
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Scales the feed overlay layer alpha, applies OLED burn-in dimming/shifting,
 * and hides selected overlay components.
 */
object Overlay {
    private const val LAYER = "com.ss.android.ugc.feed.platform.componentmanager.view.InteractAreaRootLayout"
    private const val FEED = "com.ss.android.ugc.aweme.feed."
    private const val DATE_LABEL = "tv_post_time"
    private const val BUTTONS = "buttons"
    private const val MUSIC = "music"
    private const val CAPTION = "caption"
    private const val REQUESTED = "com.golda.patchertiktok.alpha"
    private const val IDLE_MS = 4_000L
    private const val SHIFT_MS = 60_000L
    private const val DIMMED = 0.3f

    private val COMPONENTS = arrayOf(
        arrayOf("${FEED}assem.avatar.FeedAvatarAssemWrap", BUTTONS),
        arrayOf("${FEED}assem.digg.VideoDiggAssem", BUTTONS),
        arrayOf("${FEED}assem.videocomment.VideoCommentAssem", BUTTONS),
        arrayOf("${FEED}favorite.VideoFavoriteAssem", BUTTONS),
        arrayOf("${FEED}assem.share.VideoShareAssem", BUTTONS),
        arrayOf("${FEED}assem.music.VideoMusicCoverAssem", MUSIC),
        arrayOf("${FEED}assem.videoauthorinfo.VideoAuthorInfoRelationAssem", CAPTION),
        arrayOf("${FEED}assem.desc.VideoDescAssem", CAPTION),
        arrayOf("${FEED}assem.music.VideoMusicTitleAssem", CAPTION),
        arrayOf("${FEED}assem.videoauthorinfo.VideoInfoGenreTagContainerAssem", CAPTION),
        arrayOf("${FEED}assem.tikbot.TakoAssem", "tako"),
        arrayOf("${FEED}assem.tikbot.TakoAssemRoof", "tako"),
    )

    private val PARTS = WeakHashMap<View, String>()
    private val OURS = WeakHashMap<View, Boolean>()
    private val HIDDEN = WeakHashMap<View, String>()
    private var components = false
    private val MAIN = Handler(Looper.getMainLooper())
    private val LAYERS = ArrayList<WeakReference<View>>()

    @Volatile
    private var lastTouch = SystemClock.uptimeMillis()

    @Volatile
    private var dimmed = false
    private var shift = 0

    private val WATCH: Runnable = object : Runnable {
        private var shifted = SystemClock.uptimeMillis()

        override fun run() {
            try {
                step()
            } catch (error: Throwable) {
                Safe.log("burn-in protection", error)
            }
        }

        private fun step() {
            if (!Prefs.on(Prefs.BURN_IN) || !Foreground.shown()) return
            val now = SystemClock.uptimeMillis()
            if (!dimmed && dims() && now - lastTouch > IDLE_MS) {
                dimmed = true
                for (view in layers()) {
                    val alpha = (Hooks.getExtra(view, REQUESTED) as? Float) ?: 1f
                    view.animate().alpha(alpha * factor()).setDuration(600).start()
                }
            }
            if (now - shifted > SHIFT_MS) {
                shifted = now
                shift = (shift + 1) % 4
                val density = Resources.getSystem().displayMetrics.density
                val dx = (if (shift == 1) 2 else if (shift == 3) -2 else 0) * density
                val dy = (if (shift == 0) 2 else if (shift == 2) -2 else 0) * density
                for (view in layers()) view.animate().translationX(dx).translationY(dy).setDuration(1_500).start()
            }
            MAIN.postDelayed(this, 1_000L)
        }
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val layer = Hooks.findClass(LAYER, loader)
        val setAlpha = declared(layer, "setAlpha", Float::class.javaPrimitiveType!!)
        val touch = declared(layer, "dispatchTouchEvent", MotionEvent::class.java)
        if (layer == null || setAlpha == null || touch == null) {
            RuntimeLog.log("overlay unavailable: interface layer not found")
            return
        }
        Hooks.hook(setAlpha, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                val obj = call.thisObject ?: return
                val requested = call.args[0] as Float
                Hooks.setExtra(obj, REQUESTED, requested)
                call.args[0] = requested * factor()
            }
        })
        Hooks.hook(touch, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                lastTouch = SystemClock.uptimeMillis()
                if (dimmed) {
                    dimmed = false
                    refresh()
                }
            }
        })
        for (constructor in Reflect.constructors(layer)) {
            Hooks.hook(constructor, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val view = call.thisObject as? View ?: return
                    synchronized(LAYERS) {
                        LAYERS.removeIf { it.get() == null }
                        LAYERS.add(WeakReference(view))
                    }
                    view.post(Safe.run("overlay") { apply(view) })
                    view.viewTreeObserver.addOnGlobalLayoutListener {
                        Safe.run("overlay") { hideParts(view) }.run()
                    }
                }
            })
        }
        installParts(loader)
        schedule()
        Prefs.listen {
            MAIN.post(Safe.run("overlay") {
                refresh()
                schedule()
            })
        }
        Foreground.listen(::schedule)
        RuntimeLog.log("overlay installed")
    }

    private fun installParts(loader: ClassLoader) {
        val kinds = LinkedHashMap<Class<*>, String>()
        val methods = HashSet<Method>()
        var sides = false
        for (entry in COMPONENTS) {
            val type = Hooks.findClass(entry[0], loader) ?: continue
            try {
                methods.add(type.getMethod("onViewCreated", View::class.java))
                kinds[type] = entry[1]
                sides = sides || entry[1] != "tako"
            } catch (_: NoSuchMethodException) {
            } catch (_: LinkageError) {
            }
        }
        components = sides
        if (!kinds.containsValue("tako")) RuntimeLog.log("tako button not found")
        if (!sides) RuntimeLog.log("overlay parts: components not found, hiding by position")
        if (methods.isEmpty()) return
        val hook = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val view = call.args.firstOrNull() as? View ?: return
                val kind = kinds.entries.firstOrNull { it.key.isInstance(call.thisObject) }?.value ?: return
                if (PARTS.put(view, kind) == null) {
                    view.viewTreeObserver.addOnPreDrawListener(Safe.preDraw("overlay") { !enforce(view) })
                }
                enforce(view)
            }
        }
        for (method in methods) Hooks.hook(method, hook)
    }

    private fun partWanted(kind: String): Boolean = when (kind) {
        BUTTONS -> Prefs.on(Prefs.HIDE_BUTTONS)
        MUSIC -> Prefs.on(Prefs.HIDE_MUSIC)
        CAPTION -> Prefs.on(Prefs.HIDE_CAPTION)
        else -> Prefs.on(Prefs.HIDE_TAKO)
    }

    private fun adoptDate(view: View) {
        val parent = view.parent as? ViewGroup ?: return
        @Suppress("DiscouragedApi")
        val id = view.resources.getIdentifier(DATE_LABEL, "id", view.context.packageName)
        val date = if (id == 0) null else parent.findViewById<View>(id)
        if (date == null || date === view || PARTS.containsKey(date)) return
        PARTS[date] = CAPTION
        date.viewTreeObserver.addOnPreDrawListener(Safe.preDraw("overlay") { !enforce(date) })
    }

    private fun enforce(view: View): Boolean {
        val kind = PARTS[view] ?: return false
        val ours = OURS.containsKey(view)
        if (CAPTION == kind && partWanted(kind)) adoptDate(view)
        if (partWanted(kind)) {
            if (view.visibility != View.VISIBLE) return false
            OURS[view] = true
            view.visibility = if (kind == "tako") View.GONE else View.INVISIBLE
            return true
        }
        if (ours) {
            OURS.remove(view)
            val hidden = if (kind == "tako") View.GONE else View.INVISIBLE
            if (view.visibility == hidden) view.visibility = View.VISIBLE
        }
        return false
    }

    private fun declared(type: Class<*>?, name: String, vararg parameters: Class<*>): Method? {
        if (type == null) return null
        return try {
            type.getDeclaredMethod(name, *parameters)
        } catch (_: NoSuchMethodException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    @JvmStatic
    fun settingsLoaded() {
        MAIN.post(Safe.run("overlay", ::schedule))
    }

    private fun schedule() {
        MAIN.removeCallbacks(WATCH)
        if (Prefs.on(Prefs.BURN_IN)) MAIN.postDelayed(WATCH, 1_000L)
    }

    private fun factor(): Float {
        var opacity = (Prefs.number(Prefs.OVERLAY_OPACITY) / 100f).coerceIn(0.1f, 1f)
        if (Prefs.number(Prefs.OVERLAY_OPACITY) <= 0) opacity = 1f
        return if (dimmed && dims()) minOf(opacity, DIMMED) else opacity
    }

    private fun dims(): Boolean = Prefs.on(Prefs.BURN_IN) && Prefs.on(Prefs.BURN_IN_DIM)

    @JvmStatic
    fun hideParts(layer: View) {
        if (components) return
        val buttons = Prefs.on(Prefs.HIDE_BUTTONS)
        val caption = Prefs.on(Prefs.HIDE_CAPTION)
        val music = Prefs.on(Prefs.HIDE_MUSIC)
        restore(buttons, caption, music)
        if (!buttons && !caption && !music) return
        val width = layer.width
        val height = layer.height
        if (width <= 0 || height <= 0 || layer !is ViewGroup) return
        val origin = IntArray(2)
        layer.getLocationInWindow(origin)
        walk(layer, origin, width, height, buttons, caption, music)
    }

    private fun restore(buttons: Boolean, caption: Boolean, music: Boolean) {
        if (HIDDEN.isEmpty()) return
        val entries = HIDDEN.entries.iterator()
        while (entries.hasNext()) {
            val entry = entries.next()
            if (wanted(entry.value, buttons, caption, music)) continue
            val view = entry.key
            entries.remove()
            if (view != null && view.visibility == View.INVISIBLE) view.visibility = View.VISIBLE
        }
    }

    private fun walk(
        group: ViewGroup,
        origin: IntArray,
        width: Int,
        height: Int,
        buttons: Boolean,
        caption: Boolean,
        music: Boolean,
    ) {
        val at = IntArray(2)
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (HIDDEN[child] != null) {
                if (child.visibility == View.VISIBLE) child.visibility = View.INVISIBLE
                continue
            }
            if (child.visibility != View.VISIBLE) continue
            child.getLocationInWindow(at)
            val left = (at[0] - origin[0]) / width.toFloat()
            val top = (at[1] - origin[1]) / height.toFloat()
            val right = left + child.width / width.toFloat()
            val w = right - left
            val kind = when {
                left >= 0.78f && right >= 0.95f && w <= 0.25f -> BUTTONS
                left >= 0.6f && right >= 0.95f && top >= 0.75f && w <= 0.32f &&
                    abs(child.width - child.height) < child.width / 4 -> MUSIC
                left <= 0.1f && right <= 0.85f && w >= 0.4f && top >= 0.6f -> CAPTION
                else -> null
            }
            if (kind != null) {
                if (wanted(kind, buttons, caption, music)) {
                    HIDDEN[child] = kind
                    child.visibility = View.INVISIBLE
                }
            } else if (child is ViewGroup) {
                walk(child, origin, width, height, buttons, caption, music)
            }
        }
    }

    private fun wanted(kind: String, buttons: Boolean, caption: Boolean, music: Boolean): Boolean =
        when (kind) {
            BUTTONS -> buttons
            MUSIC -> music
            else -> caption
        }

    private fun apply(view: View) {
        val alpha = (Hooks.getExtra(view, REQUESTED) as? Float) ?: 1f
        view.animate().cancel()
        view.alpha = alpha
        if (!Prefs.on(Prefs.BURN_IN)) {
            view.translationX = 0f
            view.translationY = 0f
        }
    }

    private fun refresh() {
        restore(Prefs.on(Prefs.HIDE_BUTTONS), Prefs.on(Prefs.HIDE_CAPTION), Prefs.on(Prefs.HIDE_MUSIC))
        for (view in layers()) {
            apply(view)
            hideParts(view)
        }
        for (part in ArrayList(PARTS.keys)) {
            if (part != null) enforce(part)
        }
    }

    private fun layers(): List<View> {
        val views = ArrayList<View>()
        synchronized(LAYERS) {
            for (ref in LAYERS) {
                val view = ref.get()
                if (view != null && view.isAttachedToWindow) views.add(view)
            }
        }
        return views
    }
}
