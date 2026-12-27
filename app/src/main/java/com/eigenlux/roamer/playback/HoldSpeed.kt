package com.eigenlux.roamer.playback

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.Collections
import java.util.function.Function

/**
 * The edge gesture and the release can call the very same float setter. Scope the change to
 * the synchronous start method.
 */
object HoldSpeed {
    @JvmField
    val CHOICES: List<Int> = Collections.unmodifiableList(listOf(125, 150, 175, 0, 250, 300))
    private const val EDGE = "com.ss.android.ugc.aweme.feed.longvideo.edgespeedup.EdgeSpeedupAssem"
    private const val POST = "com.ss.android.ugc.aweme.feed.model.VideoItemParams#getAweme"

    @JvmStatic
    fun valid(value: Long): Boolean =
        value == 0L || value == 125L || value == 150L || value == 175L || value == 250L || value == 300L

    @JvmStatic
    fun enabled(): Boolean {
        val value = Prefs.number(Prefs.HOLD_SPEED)
        return Prefs.on(Prefs.EXTRA_GESTURES) && value != 0L && valid(value)
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val component = Hooks.findClass(EDGE, loader)
        val route = component?.let { locate(it, Function { name -> Discovery.invokedBy(EDGE, name) }) }
        if (route == null) {
            RuntimeLog.log("edge speed unavailable: no verified edge gesture")
            return
        }
        val gate = Gate()
        val ok = Hooks.tryHook(route[1], object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!gate.accepts(call.thisObject, call.args[0]) || !Prefs.on(Prefs.EXTRA_GESTURES)) return
                val choice = Prefs.number(Prefs.HOLD_SPEED)
                if (choice > 0 && valid(choice)) call.args[0] = choice / 100f
            }
        }) && Hooks.tryHook(route[0], object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                gate.enter(call.thisObject)
            }

            override fun after(call: Hooks.Call) {
                gate.leave()
            }
        })
        RuntimeLog.log(if (ok) "edge speed: ready" else "edge speed unavailable: hook failed")
    }

    class Gate {
        private val stack = ThreadLocal<ArrayDeque<Any>>()

        fun enter(component: Any?) {
            if (component == null) return
            val owners = stack.get() ?: ArrayDeque<Any>(2).also { stack.set(it) }
            owners.push(component)
        }

        fun leave() {
            val owners = stack.get()
            if (owners != null && owners.isNotEmpty()) owners.pop()
            if (owners == null || owners.isEmpty()) stack.remove()
        }

        fun accepts(component: Any?, requested: Any?): Boolean {
            val owners = stack.get()
            return component != null && owners != null && owners.peek() === component && requested == 2f
        }
    }

    @JvmStatic
    fun locate(component: Class<*>, calls: Function<String, List<String>>): Array<Method>? {
        val methods = Reflect.methods(component)
        var setter: Method? = null
        for (method in methods) {
            if (!candidate(methods, method, 1)) continue
            val body = calls.apply(method.name)
            if (!body.contains(POST) || !callsSpeedGetter(body)) continue
            if (setter != null) return null
            setter = method
        }
        val targetSetter = setter ?: return null
        val apply = "${component.name}#${targetSetter.name}"
        var start: Method? = null
        for (method in methods) {
            if (!candidate(methods, method, 2)) continue
            val body = calls.apply(method.name)
            if (!body.contains(apply) || !body.contains(POST) ||
                !body.contains("android.view.View#getWidth") ||
                !body.contains("java.lang.System#currentTimeMillis")
            ) {
                continue
            }
            if (start != null) return null
            start = method
        }
        return if (start == null) null else arrayOf(start, targetSetter)
    }

    private fun candidate(methods: Array<Method>, method: Method, count: Int): Boolean {
        val flags = method.modifiers
        if (!Modifier.isPublic(flags) || Modifier.isStatic(flags) || Modifier.isAbstract(flags) ||
            method.returnType != Void.TYPE || method.parameterCount != count
        ) {
            return false
        }
        if (method.parameterTypes.any { it != Float::class.javaPrimitiveType }) return false
        return methods.none { it !== method && it.name == method.name }
    }

    private fun callsSpeedGetter(body: List<String>): Boolean = body.any { it.endsWith("#getSpeed") }
}
