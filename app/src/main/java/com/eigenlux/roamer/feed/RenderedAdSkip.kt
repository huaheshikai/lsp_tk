package com.eigenlux.roamer.feed

import android.app.Activity
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Last line of defence: an ad inserted into the feed after filtering is skipped with a swipe
 * once its first frame renders, but only while the main feed activity is in the foreground.
 */
object RenderedAdSkip {
    private const val PANEL = "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val SKIPPED = "com.golda.patchertiktok.adSkipped"

    @JvmStatic
    fun install(loader: ClassLoader) {
        val panel = Hooks.findClass(PANEL, loader) ?: return
        val current = currentAweme(panel) ?: return
        current.isAccessible = true
        var hooks = 0
        for (method in Reflect.methods(panel)) {
            if (method.name != "onRenderFirstFrame" || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.ADS)) return
                    try {
                        val aweme = current.invoke(call.thisObject)
                        if (FeedFilter.isAd(aweme)) skip(call.thisObject, aweme)
                    } catch (_: Throwable) {
                    }
                }
            })
            hooks++
        }
        RuntimeLog.log("rendered ad skip: hooks=$hooks")
    }

    @JvmStatic
    fun currentAweme(panel: Class<*>): Method? {
        for (method in Reflect.methods(panel)) {
            if (method.name == "getCurrentAweme" &&
                method.parameterTypes.isEmpty() &&
                method.returnType.name == AWEME
            ) {
                return method
            }
        }
        for (method in Reflect.methods(panel)) {
            if (method.parameterTypes.isEmpty() &&
                method.returnType.name == AWEME &&
                Modifier.isPublic(method.modifiers) &&
                Modifier.isFinal(method.modifiers)
            ) {
                return method
            }
        }
        return null
    }

    private fun skip(panel: Any?, aweme: Any?) {
        if (aweme == null || Hooks.getExtra(aweme, SKIPPED) == true) return
        var activity = Reflect.get(panel, "activity") as? Activity
        if (activity == null) activity = Reflect.call(panel, "getActivity") as? Activity
        if (activity == null || activity.isFinishing || !activity.hasWindowFocus()) return
        Hooks.setExtra(aweme, SKIPPED, true)
        val decor = activity.window.decorView
        decor.postDelayed(Safe.run("ad skip") { swipe(decor) }, 80L)
    }

    private fun swipe(view: View) {
        val width = view.width
        val height = view.height
        if (width <= 0 || height <= 0) return
        val x = width / 2f
        val startY = height * 0.80f
        val endY = height * 0.20f
        val down = SystemClock.uptimeMillis()
        touch(view, MotionEvent.ACTION_DOWN, x, startY, down, down)
        for (step in 1..10) {
            touch(view, MotionEvent.ACTION_MOVE, x, startY + (endY - startY) * step / 10f, down, down + step * 6L)
        }
        touch(view, MotionEvent.ACTION_UP, x, endY, down, down + 66L)
    }

    private fun touch(view: View, action: Int, x: Float, y: Float, down: Long, time: Long) {
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        try {
            view.dispatchTouchEvent(event)
        } finally {
            event.recycle()
        }
    }
}
