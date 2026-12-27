package com.eigenlux.roamer.media

import android.app.Activity
import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Touch
import java.lang.reflect.Modifier

/**
 * Saves stories and profile highlights. Holding a story pauses it through the story cell's
 * long-press monitor; when the finger stays down a moment longer, the download sheet opens for the
 * story under it. The monitor keeps the bound cell model, which holds that very story, so a swipe
 * or a preloaded neighbour cannot change what is saved.
 */
object StoryDownload {
    private const val MONITOR = "com.ss.android.ugc.aweme.story.feed.collection.component.LongPressMonitorComponent"
    private const val ITEM = "com.ss.android.ugc.aweme.feed.model.VideoItemParams"

    /** How long the finger stays after the story paused before the sheet opens. */
    private const val EXTRA_HOLD_MS = 250L
    private val MAIN = Handler(Looper.getMainLooper())

    private var itemType: Class<*>? = null
    @Volatile
    private var open = false

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val monitor = Hooks.findClass(MONITOR, loader)
        itemType = Hooks.findClass(ITEM, loader)
        if (monitor == null || itemType == null) {
            RuntimeLog.log("story download unavailable: long-press monitor not found")
            return
        }
        Touch.install()
        var hooks = 0
        for (method in Reflect.methods(monitor)) {
            val modifiers = method.modifiers
            if (method.parameterTypes.isNotEmpty() || method.returnType != Void.TYPE ||
                Modifier.isStatic(modifiers) || !Modifier.isPublic(modifiers) || method.name.startsWith("on")
            ) continue
            // Pause and resume are the monitor's plain void methods; the pause is the one that runs
            // while the finger is still on the story.
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    if (!Prefs.on(Prefs.STORY_DOWNLOAD) || open || !Touch.pressing()) return
                    val component = param.thisObject
                    MAIN.postDelayed(Safe.run("story download") { held(component) }, EXTRA_HOLD_MS)
                }
            })
            hooks++
        }
        RuntimeLog.log("story download: hooks=$hooks")
    }

    private fun held(component: Any?) {
        if (open || !Touch.pressing()) return
        val story = story(component)
        val activity: Activity = Touch.activity() ?: return
        if (story == null || activity.isFinishing) return
        open = DownloadsPlus.offer(activity, story) { open = false }
    }

    /** The story the monitor's cell is bound to: cellProxy -> VideoItemParams -> Aweme. */
    private fun story(component: Any?): Any? {
        val proxy = Reflect.get(component, "cellProxy") ?: return null
        val targetType = itemType ?: return null
        var type: Class<*>? = proxy.javaClass
        while (type != null && type != Any::class.java) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(proxy)
                    if (targetType.isInstance(value)) return Reflect.call(value, "getAweme")
                } catch (_: Throwable) {
                    // Next field.
                }
            }
            type = type.superclass
        }
        return null
    }
}
