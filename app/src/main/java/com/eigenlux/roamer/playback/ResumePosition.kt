package com.eigenlux.roamer.playback

import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Foreground
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.feed.RenderedAdSkip
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections

/** Scrolling back to a video starts it where you left it instead of from the beginning. */
object ResumePosition {
    private const val PANEL = "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel"
    private const val ABILITY = "com.ss.android.ugc.feed.platform.panel.player.IPlayerComponentAbility"
    private const val MARGIN_MS = 3_000L
    private val MAIN = Handler(Looper.getMainLooper())
    private val POSITIONS: MutableMap<String, Long> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Long>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>): Boolean = size > 100
        },
    )

    private var currentAweme: Method? = null
    private var playerAbility: Method? = null
    private var panel = WeakReference<Any>(null)
    private var playing: String? = null

    private val SAMPLE: Runnable = object : Runnable {
        override fun run() {
            try {
                step()
            } catch (error: Throwable) {
                Safe.log("resume position", error)
            }
        }

        private fun step() {
            val feedPanel = panel.get() ?: return
            val id = playing ?: return
            if (!Prefs.on(Prefs.RESUME_POSITION) || !Foreground.shown()) return
            val aweme = invoke(currentAweme, feedPanel) ?: return
            if (id != Reflect.get(aweme, "aid")?.toString()) return
            val position = Reflect.call(invoke(playerAbility, feedPanel), "getCurrentPosition")
            if (position is Number) POSITIONS[id] = position.toLong()
            MAIN.postDelayed(this, 1_000L)
        }
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val panelType = Hooks.findClass(PANEL, loader)
        if (panelType == null) {
            RuntimeLog.log("resume position unavailable: feed panel not found")
            return
        }
        val reader = RenderedAdSkip.currentAweme(panelType)
        currentAweme = reader
        for (method in Reflect.methods(panelType)) {
            if (method.parameterTypes.isEmpty() && method.returnType.name == ABILITY) {
                method.isAccessible = true
                playerAbility = method
                break
            }
        }
        if (reader == null || playerAbility == null) {
            RuntimeLog.log("resume position unavailable: player not found")
            return
        }
        reader.isAccessible = true
        var hooks = 0
        for (method in Reflect.methods(panelType)) {
            if (method.name != "onRenderFirstFrame" || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (Prefs.on(Prefs.RESUME_POSITION)) started(call.thisObject)
                }
            })
            hooks++
        }
        Foreground.listen {
            MAIN.removeCallbacks(SAMPLE)
            MAIN.postDelayed(SAMPLE, 1_000L)
        }
        RuntimeLog.log("resume position: hooks=$hooks")
    }

    private fun started(feedPanel: Any?) {
        if (feedPanel == null) return
        val aweme = invoke(currentAweme, feedPanel)
        val id = aweme?.let { Reflect.get(it, "aid")?.toString() } ?: return
        if (id == playing && panel.get() === feedPanel) return
        panel = WeakReference(feedPanel)
        playing = id
        val saved = POSITIONS[id]
        val duration = duration(aweme)
        if (saved != null && duration > 0 && saved in (MARGIN_MS + 1) until (duration - MARGIN_MS)) {
            val manager = Reflect.call(feedPanel, "getPlayerManager")
            val seek = seek(manager)
            if (seek != null && manager != null) {
                try {
                    seek.invoke(manager, saved * 100f / duration)
                } catch (_: Throwable) {
                }
            }
        }
        MAIN.removeCallbacks(SAMPLE)
        MAIN.postDelayed(SAMPLE, 1_000L)
    }

    @JvmStatic
    fun duration(aweme: Any?): Long {
        val video = Reflect.call(aweme, "getVideo") ?: Reflect.get(aweme, "video")
        var value = Reflect.call(video, "getDuration")
        if (value !is Number || value.toLong() <= 0) value = Reflect.call(video, "getVideoLength")
        return if (value is Number) value.toLong() else 0L
    }

    private fun seek(manager: Any?): Method? {
        if (manager == null) return null
        return try {
            manager.javaClass.getMethod("seek", Float::class.javaPrimitiveType).apply { isAccessible = true }
        } catch (_: NoSuchMethodException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    private fun invoke(method: Method?, target: Any): Any? = try {
        method?.invoke(target)
    } catch (_: Throwable) {
        null
    }
}
