package com.eigenlux.roamer.playback

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Modifier

/** Keeps the phone's brightness on TikTok's camera, editor and publishing screens. */
object Brightness {
    private const val MANAGER = "com.ss.android.ugc.aweme.property.BrightnessManager"
    private const val LEGACY = "creative_tools_opti_max_brightness"
    private const val OWNER = "androidx.lifecycle.LifecycleOwner"

    @JvmStatic
    fun install(loader: ClassLoader) {
        val owner = Hooks.findClass(OWNER, loader) ?: return
        var hooks = 0
        val manager = Hooks.findClass(MANAGER, loader)
        if (manager != null) hooks += hookStarts(manager, null, owner)
        for (hit in Discovery.methodsUsing(LEGACY)) {
            val parts = hit.split("#", limit = 2)
            val type = Hooks.findClass(parts[0], loader)
            if (type != null && type != manager) hooks += hookStarts(type, parts[1], owner)
        }
        RuntimeLog.log("keep brightness: starts=$hooks")
    }

    private fun hookStarts(type: Class<*>, name: String?, owner: Class<*>): Int {
        var hooks = 0
        for (method in Reflect.methods(type)) {
            val p = method.parameterTypes
            if (!Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE ||
                p.size != 3 || p[1] != owner || (name != null && method.name != name)
            ) {
                continue
            }
            Hooks.hook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (Prefs.on(Prefs.KEEP_BRIGHTNESS)) call.setResult(null)
                }
            })
            hooks++
        }
        return hooks
    }
}
