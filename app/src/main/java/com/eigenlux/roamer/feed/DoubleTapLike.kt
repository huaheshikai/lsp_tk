package com.eigenlux.roamer.feed

import android.view.MotionEvent
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Intercept only the video's double tap. */
object DoubleTapLike {
    private const val FEED = "com.ss.android.ugc.feed.platform.panel.digg.DiggPanelComponent"
    private val HANDLERS = arrayOf(FEED, "com.ss.android.ugc.aweme.feed.landscape.LandscapeFragmentPanel")
    private const val PAGER = "com.ss.android.ugc.feed.platform.panel.viewpager.IViewPagerComponentAbility"
    private const val POST = "com.ss.android.ugc.aweme.feed.model.Aweme"

    @JvmStatic
    fun install(loader: ClassLoader) {
        val comments = DoubleTapComments.install(loader)
        val coverage = Coverage()
        for (name in HANDLERS) {
            val handler = Hooks.findClass(name, loader) ?: continue
            val methods = Reflect.methods(handler)
            val path = if (comments != null && uniqueGesture(methods)) resolve(handler, loader) else null
            for (method in methods) {
                if (method.name != "handleDoubleClick" || method.returnType != Void.TYPE ||
                    Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers)
                ) {
                    continue
                }
                val supported = path != null && motionGesture(method)
                if (Hooks.tryHook(method, object : Hooks.Hook() {
                        override fun before(call: Hooks.Call) {
                            dispatch(
                                call,
                                Prefs.doubleTapAction(),
                                if (supported) Runnable { comments!!.open(call.thisObject, path!!) } else null,
                            )
                        }
                    })
                ) {
                    coverage.installed(FEED == name, method, supported)
                }
            }
        }
        RuntimeLog.log(coverage.status())
    }

    class Coverage {
        private var hooks = 0
        private var routes = 0
        private var feedGesture = false
        private var feedComments = false

        fun installed(feed: Boolean, method: Method, comments: Boolean) {
            hooks++
            if (comments) routes++
            if (feed && motionGesture(method)) {
                feedGesture = true
                feedComments = feedComments || comments
            }
        }

        fun status(): String = when {
            !feedGesture -> "double tap like unavailable: feed gesture not intercepted"
            !feedComments -> "double tap like: feed comment action unavailable"
            else -> "double tap like: hooks=$hooks comment routes=$routes"
        }
    }

    private fun motionGesture(method: Method): Boolean =
        method.parameterCount == 1 && method.parameterTypes[0] == MotionEvent::class.java

    @JvmStatic
    fun uniqueGesture(methods: Array<Method>): Boolean {
        var gesture: Method? = null
        for (method in methods) {
            if (method.name != "handleDoubleClick") continue
            if (gesture != null) return false
            gesture = method
        }
        return gesture != null && motionGesture(gesture) && gesture.returnType == Void.TYPE &&
            !Modifier.isStatic(gesture.modifiers) && !Modifier.isAbstract(gesture.modifiers)
    }

    @JvmStatic
    fun dispatch(call: Hooks.Call, action: String?, comments: Runnable?) {
        if ("like" == action) return
        call.setResult(null)
        if ("comments" != action || comments == null) return
        try {
            comments.run()
        } catch (_: Throwable) {
        }
    }

    private fun resolve(handler: Class<*>, loader: ClassLoader): Array<Method>? = try {
        postPath(
            handler,
            Hooks.findClass(PAGER, loader),
            Hooks.findClass(POST, loader),
            Discovery.invokedBy(handler.name, "handleDoubleClick"),
        )
    } catch (_: RuntimeException) {
        null
    } catch (_: LinkageError) {
        null
    }

    @JvmStatic
    fun postPath(handler: Class<*>, pager: Class<*>?, post: Class<*>?, calls: List<String>): Array<Method>? {
        if (post == null) return null
        var page: Method? = null
        for (method in Reflect.methods(handler)) {
            val type = method.returnType
            if ((type != post && type != pager) || !calledGetter(method, calls)) continue
            if (page != null) return null
            page = method
        }
        if (page == null) return null
        if (page.returnType == post) return arrayOf(page)
        var cell: Method? = null
        var current: Method? = null
        for (method in Reflect.methods(pager!!)) {
            if (!calledGetter(method, calls) || !calls.contains("${method.returnType.name}#getAweme")) continue
            val item = Reflect.method(method.returnType, "getAweme")
            if (item == null || item.returnType != post || Modifier.isStatic(item.modifiers)) continue
            if (cell != null) return null
            cell = method
            current = item
        }
        return if (cell == null || current == null) null else arrayOf(page, cell, current)
    }

    private fun calledGetter(method: Method, calls: List<String>): Boolean =
        method.parameterCount == 0 && Modifier.isPublic(method.modifiers) &&
            !Modifier.isStatic(method.modifiers) &&
            calls.contains("${method.declaringClass.name}#${method.name}")
}
