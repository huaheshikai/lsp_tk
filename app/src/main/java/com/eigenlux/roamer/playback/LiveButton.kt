package com.eigenlux.roamer.playback

import android.view.View
import android.widget.ImageView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect

/** Hides the LIVE entry in the top-left corner of the home feed. */
object LiveButton {
    private const val GENERATOR = "com.bytedance.tiktok.homepage.mainfragment.toolbar.LiveIconGenerator"

    @JvmStatic
    fun install(loader: ClassLoader) {
        val generator = Hooks.findClass(GENERATOR, loader)
        if (generator == null) {
            com.eigenlux.roamer.core.RuntimeLog.log("LIVE button: generator not found")
            return
        }
        for (method in Reflect.methods(generator)) {
            val p = method.parameterTypes
            when {
                method.name == "enabled" && method.returnType == Boolean::class.javaPrimitiveType && p.isEmpty() -> {
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun after(call: Hooks.Call) {
                            if (Prefs.on(Prefs.LIVE)) call.setResult(false)
                        }
                    })
                }
                View::class.java.isAssignableFrom(method.returnType) &&
                    p.size == 1 && p[0].name == "android.content.Context" -> {
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun after(call: Hooks.Call) {
                            if (!Prefs.on(Prefs.LIVE)) return
                            hide(call.getResult())
                            hideIcons(call.thisObject)
                        }
                    })
                }
                method.returnType == Void.TYPE && p.size == 1 && p[0] == Boolean::class.javaPrimitiveType -> {
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun before(call: Hooks.Call) {
                            if (Prefs.on(Prefs.LIVE)) call.args[0] = false
                        }

                        override fun after(call: Hooks.Call) {
                            if (Prefs.on(Prefs.LIVE)) hideIcons(call.thisObject)
                        }
                    })
                }
            }
        }
        val keepHidden = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.LIVE)) hideIcons(call.thisObject)
            }
        }
        Hooks.hookAll(generator, "onCreate", keepHidden)
        Hooks.hookAll(generator, "onResume", keepHidden)
        Hooks.hookAll(generator, "onLiveIconEntranceEnable", keepHidden)
    }

    private fun hideIcons(generator: Any?) {
        if (generator == null) return
        var type: Class<*>? = generator.javaClass
        while (type != null) {
            for (field in Reflect.fields(type)) {
                if (!ImageView::class.java.isAssignableFrom(field.type)) continue
                try {
                    field.isAccessible = true
                    hide(field.get(generator))
                } catch (_: Throwable) {
                }
            }
            type = type.superclass
        }
    }

    private fun hide(value: Any?) {
        val view = value as? View ?: return
        view.visibility = View.GONE
        view.isClickable = false
        view.isLongClickable = false
    }
}
