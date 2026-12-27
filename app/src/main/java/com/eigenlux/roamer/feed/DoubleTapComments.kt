package com.eigenlux.roamer.feed

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.golda.patchertiktok.Views
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** Opens the same comment sheet as the visible feed button, without sending touch events. */
class DoubleTapComments(
    private val itemType: Class<*>,
    private val click: Method,
) {
    private val buttons: MutableSet<Any> = Collections.newSetFromMap(WeakHashMap())
    private var lastOpened = -DEBOUNCE_MS

    fun track(component: Any?) {
        if (component != null && Looper.myLooper() == Looper.getMainLooper()) buttons.add(component)
    }

    fun open(source: Any?, path: Array<Method>) {
        if (Looper.myLooper() != Looper.getMainLooper() || buttons.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        if (now - lastOpened < DEBOUNCE_MS) return
        var host = Reflect.call(source, "getActivity")
        if (host !is Activity) {
            val context = Reflect.call(source, "getContext") as? Context ?: return
            host = Views.activity(context)
        }
        val activity = host as? Activity ?: return
        if (activity.isFinishing || activity.isDestroyed || !activity.hasWindowFocus()) return
        try {
            var post: Any? = source
            for (getter in path) {
                post = getter.invoke(post)
                if (post == null) return
            }
            var selected: Any? = null
            var button: View? = null
            for (component in buttons) {
                val content = Reflect.call(component, "getContentView") as? View ?: continue
                if (!available(activity, content)) continue
                if (boundPost(component) !== post) continue
                if (selected != null) return
                selected = component
                button = content
            }
            if (selected == null || button == null) return
            lastOpened = now
            click.invoke(selected, button, null)
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        } catch (_: LinkageError) {
        }
    }

    private fun boundPost(component: Any): Any? {
        val proxy = Reflect.get(component, "cellProxy") ?: return null
        var item: Any? = null
        var type: Class<*>? = proxy.javaClass
        while (type != null && type != Any::class.java) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers) || !field.type.isAssignableFrom(itemType)) continue
                field.isAccessible = true
                val value = field.get(proxy)
                if (!itemType.isInstance(value)) continue
                if (item != null && item !== value) return null
                item = value
            }
            type = type.superclass
        }
        return Reflect.call(item, "getAweme")
    }

    companion object {
        private const val COMPONENT = "com.ss.android.ugc.aweme.feed.assem.videocomment.VideoCommentAssem"
        private const val ABILITY = "com.ss.android.ugc.aweme.feed.assem.ability.IVideoCommentAbility"
        private const val ITEM = "com.ss.android.ugc.aweme.feed.model.VideoItemParams"
        const val DEBOUNCE_MS = 500L

        @JvmStatic
        fun install(loader: ClassLoader): DoubleTapComments? {
            return try {
                val type = Hooks.findClass(COMPONENT, loader)
                val ability = Hooks.findClass(ABILITY, loader)
                val item = Hooks.findClass(ITEM, loader)
                if (type == null || item == null || ability == null || !ability.isAssignableFrom(type)) {
                    null
                } else {
                    var click: Method? = null
                    for (entry in Reflect.methods(ability)) {
                        if (entry.returnType != Void.TYPE || entry.parameterCount != 1 ||
                            entry.parameterTypes[0] != Int::class.javaPrimitiveType || Modifier.isStatic(entry.modifiers)
                        ) {
                            continue
                        }
                        val calls = Discovery.invokedBy(type.name, entry.name)
                        if (!calls.contains("${item.name}#getAweme")) continue
                        val found = clickMethod(type, calls) ?: continue
                        if (click != null && click != found) return null
                        click = found
                    }
                    if (click == null) {
                        null
                    } else {
                        val result = DoubleTapComments(item, click)
                        val created = type.getDeclaredMethod("onViewCreated", View::class.java)
                        if (Hooks.tryHook(created, object : Hooks.Hook() {
                                override fun after(call: Hooks.Call) {
                                    if (!call.hasThrowable()) result.track(call.thisObject)
                                }
                            })
                        ) {
                            result
                        } else {
                            null
                        }
                    }
                }
            } catch (_: ReflectiveOperationException) {
                null
            } catch (_: LinkageError) {
                null
            } catch (_: RuntimeException) {
                null
            }
        }

        @JvmStatic
        fun clickMethod(type: Class<*>, calls: List<String>): Method? {
            var click: Method? = null
            for (method in Reflect.methods(type)) {
                if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers) ||
                    !Modifier.isPublic(method.modifiers) || method.parameterCount != 2 ||
                    !calls.contains("${type.name}#${method.name}")
                ) {
                    continue
                }
                val params = method.parameterTypes
                if (params[0] != View::class.java || params[1] != String::class.java) continue
                if (click != null) return null
                click = method
            }
            return click
        }

        private fun available(activity: Activity, view: View): Boolean {
            if (view.rootView !== activity.window.peekDecorView() || !view.isAttachedToWindow ||
                !view.isShown || !view.isEnabled || !view.isClickable
            ) {
                return false
            }
            var parent = view.parent
            while (parent is View) {
                if (parent.alpha <= 0f) return false
                parent = parent.parent
            }
            if (view.alpha <= 0f) return false
            val visible = Rect()
            return view.getGlobalVisibleRect(visible) && visible.width() * 2 >= view.width &&
                visible.height() * 2 >= view.height
        }
    }
}
