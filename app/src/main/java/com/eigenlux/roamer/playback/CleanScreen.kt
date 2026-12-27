package com.eigenlux.roamer.playback

import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Keeps TikTok's "Clear display" on while scrolling. */
object CleanScreen {
    private const val PANEL = "com.ss.android.ugc.feed.platform.panel.clearmode.ClearModePanelComponent"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private val IN_EVENT: ThreadLocal<IntArray> = ThreadLocal.withInitial { IntArray(1) }
    private val LAST = ThreadLocal<Any>()
    private val MAIN = Handler(Looper.getMainLooper())

    @Volatile
    private var chosen = false

    @Volatile
    private var enterEvent: Any? = null

    @JvmStatic
    fun install(loader: ClassLoader) {
        val panel = Hooks.findClass(PANEL, loader)
        val aweme = Hooks.findClass(AWEME, loader)
        if (panel == null || aweme == null) {
            RuntimeLog.log("remember clear display unavailable: panel not found")
            return
        }
        var event: Method? = null
        val changes = ArrayList<Method>()
        for (method in Reflect.methods(panel)) {
            if (Modifier.isAbstract(method.modifiers) || method.isSynthetic || method.returnType != Void.TYPE) continue
            val p = method.parameterTypes
            if (method.name == "onClearModeEvent" && p.size == 1) event = method
            else if (p.size == 2 && p[1] == Boolean::class.javaPrimitiveType && p[0] == aweme) changes.add(method)
        }
        val dispatch = event
        if (dispatch == null || changes.size != 1) {
            RuntimeLog.log("remember clear display unavailable: panel methods not recognised")
            return
        }
        Hooks.hook(dispatch, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                IN_EVENT.get()!![0]++
                LAST.set(call.args[0])
            }

            override fun after(call: Hooks.Call) {
                IN_EVENT.get()!![0]--
                LAST.remove()
            }
        })
        Hooks.hook(changes[0], object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                val on = call.args[1] == true
                if (IN_EVENT.get()!![0] > 0) {
                    chosen = on
                    if (on) enterEvent = LAST.get()
                } else if (!on && chosen && Prefs.on(Prefs.REMEMBER_CLEAN)) {
                    val owner = call.thisObject ?: return
                    val replay = enterEvent ?: return
                    MAIN.postDelayed(Safe.run("clear display") { replay(dispatch, owner, replay) }, 200)
                }
            }
        })
        RuntimeLog.log("remember clear display installed")
    }

    private fun replay(dispatch: Method, panel: Any, event: Any) {
        if (!chosen || !Prefs.on(Prefs.REMEMBER_CLEAN)) return
        try {
            dispatch.isAccessible = true
            dispatch.invoke(panel, event)
        } catch (error: Throwable) {
            RuntimeLog.log("remember clear display failed: ${error.javaClass.simpleName}")
        }
    }
}
