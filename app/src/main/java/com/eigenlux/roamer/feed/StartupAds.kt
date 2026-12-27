package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog

/** Splash and TopView ads shown when TikTok opens. */
object StartupAds {
    private val PRELOAD_TASKS = arrayOf(
        "com.bytedance.ies.ugc.aweme.commercialize.splash.SplashAdManagerPreloadTask",
        "com.bytedance.ies.ugc.aweme.commercialize.splash.topview.TopViewPreloadTask",
        "com.bytedance.ies.ugc.aweme.commercialize.splash.topview.TopViewPreloadJsonTask",
        "com.bytedance.ies.ugc.aweme.commercialize.splash.topview.RealTimeSplashTask",
    )

    @JvmStatic
    fun install(loader: ClassLoader) {
        if (!Prefs.on(Prefs.ADS)) return
        var tasks = 0
        val skip = Hooks.constant(null)
        for (name in PRELOAD_TASKS) {
            val task = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(task)) {
                if (method.name == "run" && method.returnType == Void.TYPE) {
                    Hooks.hook(method, skip)
                    tasks++
                }
            }
        }
        var gates = 0
        for (entry in Discovery.methodsUsing("splash_ad_enable")) {
            val parts = entry.split("#", limit = 2)
            val owner = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(owner)) {
                if (method.name == parts[1] &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes.isEmpty()
                ) {
                    Hooks.hook(method, Hooks.constant(false))
                    gates++
                }
            }
        }
        RuntimeLog.log("startup ads: tasks=$tasks gates=$gates")
    }
}
