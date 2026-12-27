package com.eigenlux.roamer.playback

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** More videos for TikTok's own offline viewing. */
object OfflineMore {
    private const val SPARE = "DOWNLOAD_200_VIDEOS"
    private const val SAVED_COUNT = "keva_cache_count"
    private const val LARGEST_USUAL = 480
    private const val COUNT = 1_500
    private const val MINUTES = 750
    private const val MEGABYTES = 5_000

    @JvmStatic
    fun install(loader: ClassLoader) {
        var choices: Class<*>? = null
        for (name in Discovery.classesUsing(SPARE)) {
            val type = Hooks.findClass(name, loader)
            if (type != null && type.isEnum && Reflect.method(type, "getCount") != null) choices = type
        }
        if (choices == null) {
            RuntimeLog.log("offline videos unavailable: choices not found")
            return
        }
        val lists = hookLists(loader)
        if (lists == 0) {
            RuntimeLog.log("offline videos unavailable: list not found")
            return
        }
        val answers = answer(choices, "getCount", COUNT) +
            answer(choices, "getMinutes", MINUTES) +
            answer(choices, "getSize", MEGABYTES)
        RuntimeLog.log("offline videos: lists=$lists answers=$answers")
    }

    private fun hookLists(loader: ClassLoader): Int {
        val getters = HashSet<Method>()
        for (user in Discovery.methodsUsing(SAVED_COUNT)) {
            val place = user.split("#", limit = 2)
            for (call in Discovery.invokedBy(place[0], place[1])) {
                val parts = call.split("#", limit = 2)
                if (parts[0].startsWith("java.") || parts[0].startsWith("kotlin.")) continue
                val owner = Hooks.findClass(parts[0], loader) ?: continue
                staticList(owner, parts[1])?.let { getters.add(it) }
            }
        }
        for (getter in getters) {
            Hooks.hook(getter, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.OFFLINE_MORE)) return
                    val list = call.getResult() as? List<*> ?: return
                    call.setResult(longer(list))
                }
            })
        }
        return getters.size
    }

    private fun staticList(owner: Class<*>, name: String): Method? = Reflect.methods(owner).firstOrNull {
        it.name == name && it.parameterCount == 0 && Modifier.isStatic(it.modifiers) &&
            List::class.java.isAssignableFrom(it.returnType)
    }

    private fun longer(counts: List<*>): List<*> {
        if (!counts.contains(LARGEST_USUAL) || counts.contains(COUNT)) return counts
        return ArrayList<Any?>(counts).apply { add(COUNT) }
    }

    private fun answer(choices: Class<*>, getter: String, value: Int): Int =
        Hooks.hookAll(choices, getter, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.OFFLINE_MORE) && SPARE == (call.thisObject as? Enum<*>)?.name) {
                    call.setResult(value)
                }
            }
        })
}
