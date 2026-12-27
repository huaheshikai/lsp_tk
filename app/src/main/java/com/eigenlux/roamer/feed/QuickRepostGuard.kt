package com.eigenlux.roamer.feed

import android.view.View
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.function.Function

/** Consume only the feed heart's long press. Neither a regular like nor Share is a target. */
class QuickRepostGuard : Hooks.Hook() {
    override fun before(call: Hooks.Call) {
        if (Prefs.on(Prefs.BLOCK_HOLD_REPOST)) call.setResult(true)
    }

    companion object {
        private const val HEART = "com.ss.android.ugc.aweme.feed.assem.digg.VideoDiggAssem"
        private const val HOLD = "Long press detected on digg button for aweme: "
        private const val PANEL = "long_press_like_panel"

        @JvmStatic
        fun install(loader: ClassLoader) {
            val target = try {
                find(Class.forName(HEART, false, loader), Function { Discovery.methodsUsing(it) })
            } catch (_: ClassNotFoundException) {
                null
            } catch (_: LinkageError) {
                null
            }
            if (target == null || !Hooks.tryHook(target, QuickRepostGuard())) {
                RuntimeLog.log("quick repost guard unavailable: no verified heart long press")
                return
            }
            RuntimeLog.log("quick repost guard: ready")
        }

        @JvmStatic
        fun find(type: Class<*>, uses: Function<String, List<String>>): Method? {
            val name = uniqueName(type, uses.apply(HOLD)) ?: return null
            var match: Method? = null
            for (method in Reflect.methods(type)) {
                if (name != method.name) continue
                val flags = method.modifiers
                if (match != null || !Modifier.isPublic(flags) || Modifier.isStatic(flags) || Modifier.isAbstract(flags) ||
                    method.returnType != Boolean::class.javaPrimitiveType || method.parameterCount != 1 ||
                    method.parameterTypes[0] != View::class.java
                ) {
                    return null
                }
                match = method
            }
            return if (match != null && name == uniqueName(type, uses.apply(PANEL))) match else null
        }

        private fun uniqueName(type: Class<*>, hits: List<String>): String? {
            val prefix = "${type.name}#"
            var name: String? = null
            for (hit in hits) {
                if (!hit.startsWith(prefix)) continue
                if (name != null) return null
                name = hit.substring(prefix.length)
            }
            return name
        }
    }
}
