package com.eigenlux.roamer.playback

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap

/** Keeps explicit speed choices across feed items and supplies the native menu's speed list. */
object PlaybackSpeed {
    @JvmField
    @Volatile
    var remember = false

    @JvmField
    @Volatile
    var speeds = ""

    @JvmField
    @Volatile
    var INLINE_PROVIDER: Method? = null

    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val FILE = "tiktokpatchxposed"
    private const val KEY = "playback_speed"
    private const val THREE_TIMES = "feed_support_3x_speed"
    private const val INLINE_SPEEDS = "com.golda.patchertiktok.inlineSpeeds"
    private val DEFAULT_SPEEDS = listOf(0.5f, 1f, 1.5f, 2f)
    private val LOGGED = ConcurrentHashMap.newKeySet<String>()
    private val SELECTING: ThreadLocal<Int> = ThreadLocal.withInitial { 0 }
    private val APPLYING: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }
    private val CHECKING: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }

    @Volatile
    private var preferences: SharedPreferences? = null

    @Volatile
    private var chosenSpeed = Float.NaN

    @Volatile
    private var parsed = ParsedSpeeds("", DEFAULT_SPEEDS)
    private var installed = false

    @JvmStatic
    @Synchronized
    fun configure(keepSpeed: Boolean, customSpeeds: String?) {
        speeds = customSpeeds.orEmpty()
        remember = keepSpeed
        preferences?.let { readSpeed(it) }
    }

    @JvmStatic
    fun getSpeed(): Float {
        val value = chosenSpeed
        return if (value.isFinite()) value else 1f
    }

    @JvmStatic
    fun parseSpeeds(input: String?): List<Float> {
        val values = TreeSet<Float>()
        if (input != null) {
            for (token in input.trim().split(Regex("[,;\\s]+"))) {
                if (token.isEmpty()) continue
                val value = token.toFloatOrNull()
                if (value != null && value.isFinite()) values.add(clamp(value))
            }
        }
        return ArrayList(if (values.isEmpty()) DEFAULT_SPEEDS else values)
    }

    @JvmStatic
    @Synchronized
    fun install(app: Context, loader: ClassLoader) {
        if (installed) return
        installed = true
        try {
            val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            preferences = prefs
            readSpeed(prefs)
        } catch (error: RuntimeException) {
            logOnce("preferences", "speed storage unavailable: ${error.javaClass.simpleName}")
        }
        try {
            installRemember(loader)
        } catch (error: Throwable) {
            logOnce("remember-install", "remember hooks unavailable: ${error.javaClass.simpleName}")
        }
        try {
            installMenu(loader)
        } catch (error: Throwable) {
            logOnce("menu-install", "custom menu unavailable: ${error.javaClass.simpleName}")
        }
    }

    @Throws(Throwable::class)
    private fun installRemember(loader: ClassLoader) {
        val aweme = Hooks.findClass(AWEME, loader)
        if (aweme == null) {
            logOnce("remember-install", "remember hooks unavailable: Aweme missing")
            return
        }
        val selections = LinkedHashSet(Discovery.methodsUsing("swipe_up_lock_persist"))
        selections.retainAll(Discovery.methodsUsing("long_press").toSet())
        selections.retainAll(Discovery.methodsUsing("click_share_button").toSet())
        val candidates = matching(
            loader, selections, true, Void.TYPE,
            Float::class.javaPrimitiveType!!, aweme, String::class.java, String::class.java,
        )
        if (candidates.size != 1) {
            logOnce("remember-install", "remember hooks unavailable: selection anchor missing or ambiguous")
            return
        }
        val select = candidates.iterator().next()
        val manager = select.declaringClass
        var gate: Method? = null
        var restore: Method? = null
        val getters = ArrayList<Method>()
        for (method in Reflect.methods(manager)) {
            if (signature(method, true, Boolean::class.javaPrimitiveType!!, aweme) &&
                calls(method).contains("$AWEME#isCanPlay")
            ) {
                if (gate != null) {
                    logOnce("remember-install", "remember hooks unavailable: ambiguous eligibility gate")
                    return
                }
                gate = method
            }
            if (signature(method, true, Void.TYPE, aweme, String::class.java) &&
                calls(method).contains("${manager.name}#${select.name}")
            ) {
                if (restore != null) {
                    logOnce("remember-install", "remember hooks unavailable: ambiguous restore")
                    return
                }
                restore = method
            }
            if (signature(method, true, Float::class.javaPrimitiveType!!, aweme) &&
                calls(method).contains("android.text.TextUtils#equals")
            ) {
                getters.add(method)
            }
        }
        if (gate == null || restore == null || getters.isEmpty() ||
            !calls(restore).contains("${manager.name}#${gate.name}")
        ) {
            logOnce("remember-install", "remember hooks unavailable: restore, gate or speed getters missing")
            return
        }
        select.isAccessible = true
        gate.isAccessible = true
        val state = SpeedManager(select, gate)
        Hooks.hook(select, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                SELECTING.set((SELECTING.get() ?: 0) + 1)
            }

            override fun after(call: Hooks.Call) {
                val depth = (SELECTING.get() ?: 1) - 1
                if (depth == 0) SELECTING.remove() else SELECTING.set(depth)
                if (call.hasThrowable() || APPLYING.get() == true) return
                val value = call.args[0] as Float
                val source = call.args[3]
                if (explicitChoice(source)) {
                    if (value.isFinite()) saveSpeed(clamp(value))
                } else if (source == null && value == 1f && remember) {
                    state.apply(call.args[1], call.args[2] as? String)
                }
            }
        })
        Hooks.hook(restore, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (remember && !call.hasThrowable()) state.apply(call.args[0], call.args[1] as? String)
            }
        })
        for (getter in getters) {
            Hooks.hook(getter, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (remember && (SELECTING.get() ?: 0) == 0 && !call.hasThrowable() &&
                        call.getResult() == 1f && state.eligible(call.args[0])
                    ) {
                        call.setResult(getSpeed())
                    }
                }
            })
        }
        logOnce("remember-installed", "remember hooks installed; speed readers=${getters.size}")
    }

    private fun explicitChoice(source: Any?): Boolean =
        source == "long_press" || source == "click_share_button" || source == "swipe_up_lock_persist"

    private class SpeedManager(private val select: Method, private val gate: Method) {
        fun eligible(aweme: Any?): Boolean {
            if (aweme == null || CHECKING.get() == true) return false
            CHECKING.set(true)
            return try {
                gate.invoke(null, aweme) == true
            } catch (_: Throwable) {
                logOnce("eligibility", "remember skipped: eligibility invocation failed")
                false
            } finally {
                CHECKING.remove()
            }
        }

        fun apply(aweme: Any?, eventType: String?) {
            if (APPLYING.get() == true || !eligible(aweme)) return
            APPLYING.set(true)
            try {
                select.invoke(null, getSpeed(), aweme, eventType.orEmpty(), "")
            } catch (_: Throwable) {
                logOnce("apply", "remember skipped: native speed application failed")
            } finally {
                APPLYING.remove()
            }
        }
    }

    private fun installMenu(loader: ClassLoader) {
        try {
            installInlineMenu(loader)
        } catch (error: Throwable) {
            logOnce("inline-install", "custom inline menu unavailable: ${error.javaClass.simpleName}")
        }
        try {
            installSheetMenu(loader)
        } catch (error: Throwable) {
            logOnce("sheet-install", "custom speed sheet unavailable: ${error.javaClass.simpleName}")
        }
    }

    private fun installInlineMenu(loader: ClassLoader) {
        val sharePackage = Hooks.findClass("com.ss.android.ugc.aweme.share.base.model.BaseSharePackage", loader)
        if (sharePackage == null) {
            logOnce("inline-install", "custom inline menu unavailable: BaseSharePackage missing")
            return
        }
        val providers = LinkedHashSet<Method>()
        val builders = ArrayList<Method>()
        for (marker in matching(loader, Discovery.methodsUsing("is_highlight_fast_speed"), false, Void.TYPE, sharePackage)) {
            if (!calls(marker).contains("android.os.BaseBundle#getBoolean")) continue
            val row = marker.declaringClass
            for (provider in Reflect.methods(row)) {
                if (!signature(provider, false, List::class.java)) continue
                val listCall = "${row.name}#${provider.name}"
                val rowBuilders = ArrayList<Method>()
                var rebuilds = false
                var creates = false
                for (builder in Reflect.methods(row)) {
                    val p = builder.parameterTypes
                    val rebuild = signature(builder, false, Void.TYPE, Context::class.java, ViewGroup::class.java)
                    val create = !Modifier.isStatic(builder.modifiers) && !Modifier.isAbstract(builder.modifiers) &&
                        builder.returnType == View::class.java && p.size == 3 &&
                        p[0] == ViewGroup::class.java && p[1] == Context::class.java
                    if ((!rebuild && !create) || !calls(builder).contains(listCall) ||
                        !calls(builder).contains("android.view.ViewGroup#addView")
                    ) {
                        continue
                    }
                    val formatsFloat = Reflect.methods(row).any { formatter ->
                        signature(formatter, false, String::class.java, Float::class.javaPrimitiveType!!) &&
                            calls(builder).contains("${row.name}#${formatter.name}") &&
                            calls(formatter).contains("java.lang.StringBuilder#append")
                    }
                    if (!formatsFloat) continue
                    rowBuilders.add(builder)
                    rebuilds = rebuilds || rebuild
                    creates = creates || create
                }
                if (rebuilds && creates) {
                    providers.add(provider)
                    builders.addAll(rowBuilders)
                }
            }
        }
        if (providers.size != 1) {
            if (providers.isEmpty() && installLazyInline(loader, sharePackage)) return
            logOnce("inline-install", "custom inline menu unavailable: row list provider missing or ambiguous")
            return
        }
        for (builder in LinkedHashSet(builders)) {
            Hooks.hook(builder, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    val obj = call.thisObject ?: return
                    try {
                        Hooks.setExtra(obj, INLINE_SPEEDS, null)
                    } catch (_: Throwable) {
                        logOnce("inline-bind", "custom inline menu skipped: row binding failed")
                    }
                }
            })
        }
        val targetProvider = providers.iterator().next()
        hookSpeedList(targetProvider, "inline", true, null)
        INLINE_PROVIDER = targetProvider
        logOnce("inline-installed", "custom inline menu hook installed")
    }

    private fun installLazyInline(loader: ClassLoader, sharePackage: Class<*>): Boolean {
        val markers = matching(loader, Discovery.methodsUsing("is_highlight_fast_speed"), false, Void.TYPE, sharePackage)
        if (markers.size != 1) return false
        val marker = markers.iterator().next()
        if (!calls(marker).contains("android.os.BaseBundle#getBoolean")) return false
        val row = marker.declaringClass
        val binds = ArrayList<Method>()
        var creates = false
        var rebuilds = false
        for (method in Reflect.methods(row)) {
            val p = method.parameterTypes
            val create = !Modifier.isStatic(method.modifiers) && method.returnType == View::class.java &&
                p.size == 3 && p[0] == ViewGroup::class.java && p[1] == Context::class.java
            val rebuild = signature(method, false, Void.TYPE, Context::class.java, ViewGroup::class.java)
            if (!create && !rebuild) continue
            val refs = calls(method)
            if (!refs.contains("java.lang.Number#floatValue") ||
                !refs.contains("android.view.ViewGroup#addView") ||
                !refs.contains("java.lang.Iterable#iterator")
            ) {
                continue
            }
            val formats = Reflect.methods(row).any { formatter ->
                signature(formatter, false, String::class.java, Float::class.javaPrimitiveType!!) &&
                    refs.contains("${row.name}#${formatter.name}")
            }
            if (!formats) continue
            binds.add(method)
            creates = creates || create
            rebuilds = rebuilds || rebuild
        }
        if (!creates || !rebuilds) return false
        val initializers = LinkedHashSet<String>()
        for (call in Discovery.invokedBy(row.name, "<init>")) {
            val at = call.indexOf('#')
            if (at > 0) initializers.add(call.substring(0, at))
        }
        val providers = LinkedHashSet<Method>()
        for (getter in speedExperiments(loader, LinkedHashSet())) {
            for (caller in Discovery.methodsCalling(getter.declaringClass.name, getter.name)) {
                val parts = caller.split("#", limit = 2)
                if (parts.size != 2 || !initializers.contains(parts[0]) || !parts[1].startsWith("invoke$")) continue
                val owner = Hooks.findClass(parts[0], loader) ?: continue
                try {
                    val factory = owner.getDeclaredMethod(parts[1], owner)
                    if (signature(factory, true, Any::class.java, owner) &&
                        calls(factory).contains("java.lang.Float#valueOf")
                    ) {
                        providers.add(factory)
                    }
                } catch (_: NoSuchMethodException) {
                }
            }
        }
        if (providers.isEmpty()) return false
        val depth = ThreadLocal.withInitial { IntArray(1) }
        for (bind in binds) {
            Hooks.hook(bind, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    depth.get()!![0]++
                }

                override fun after(call: Hooks.Call) {
                    depth.get()!![0]--
                }
            })
        }
        for (provider in providers) hookSpeedList(provider, "inline", false, depth)
        logOnce("inline-installed", "custom inline menu hook installed (lazy)")
        return true
    }

    private fun speedExperiments(loader: ClassLoader, factories: MutableSet<Method>): Set<Method> {
        val experimentGetters = LinkedHashSet<Method>()
        for (entry in Discovery.methodsUsing(THREE_TIMES)) {
            val parts = entry.split("#", limit = 2)
            if (parts.size != 2) continue
            val type = Hooks.findClass(parts[0], loader) ?: continue
            factories.addAll(matching(loader, listOf(entry), true, List::class.java))
            experimentGetters.addAll(matching(loader, listOf(entry), true, Boolean::class.javaPrimitiveType!!))
            val booleanSupplier = Reflect.methods(type).any { method ->
                method.name == parts[1] && signature(method, false, Any::class.java) &&
                    calls(method).contains("java.lang.Boolean#valueOf")
            }
            if (!booleanSupplier) continue
            for (caller in Discovery.methodsCalling(type.name, "<init>")) {
                val owner = caller.split("#", limit = 2)
                if (owner.size != 2 || owner[1] != "<clinit>") continue
                val holder = Hooks.findClass(owner[0], loader) ?: continue
                val getters = Reflect.methods(holder).filter { signature(it, true, Boolean::class.javaPrimitiveType!!) }
                if (getters.size == 1) experimentGetters.add(getters[0])
            }
        }
        return experimentGetters
    }

    private fun installSheetMenu(loader: ClassLoader) {
        val factories = LinkedHashSet<Method>()
        for (getter in speedExperiments(loader, factories)) {
            factories.addAll(
                matching(loader, Discovery.methodsCalling(getter.declaringClass.name, getter.name), true, List::class.java),
            )
        }
        if (factories.size != 1) {
            logOnce("sheet-install", "custom speed sheet unavailable: list factory missing or ambiguous")
            return
        }
        hookSpeedList(factories.iterator().next(), "sheet", false, null)
        logOnce("sheet-installed", "custom speed sheet hook installed")
    }

    private fun hookSpeedList(
        provider: Method,
        surface: String,
        inline: Boolean,
        bindDepth: ThreadLocal<IntArray>?,
    ) {
        Hooks.hook(provider, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                try {
                    if (call.hasThrowable() || (bindDepth != null && bindDepth.get()!![0] == 0)) return
                    val configured = speeds
                    val custom = configured.isNotBlank()
                    if (!inline && !custom) return
                    val resultList = call.getResult() as? List<*>
                    if (resultList == null || !nativeSpeedList(resultList)) {
                        logOnce("$surface-shape", "custom $surface menu skipped: unexpected native speed list")
                        return
                    }
                    if (inline) {
                        val obj = call.thisObject
                        val snapshot = obj?.let { Hooks.getExtra(it, INLINE_SPEEDS) }
                        if (snapshot is List<*>) {
                            call.setResult(ArrayList(snapshot))
                            return
                        }
                        logOnce("inline-reached", "inline menu speed provider reached")
                        if (!custom) {
                            if (obj != null) Hooks.setExtra(obj, INLINE_SPEEDS, ArrayList(resultList))
                            return
                        }
                    }
                    var current = parsed
                    if (configured != current.input) {
                        current = ParsedSpeeds(configured, parseSpeeds(configured).toList())
                        parsed = current
                    }
                    if (inline && call.thisObject != null) {
                        Hooks.setExtra(call.thisObject!!, INLINE_SPEEDS, current.values)
                    }
                    call.setResult(ArrayList(current.values))
                    logOnce("$surface-replaced", "custom $surface menu applied; options=${current.values.size}")
                } catch (_: Throwable) {
                    logOnce("$surface-callback", "custom $surface menu skipped: list replacement failed")
                }
            }
        })
    }

    @JvmStatic
    fun nativeSpeedList(result: Any?): Boolean {
        val values = result as? List<*> ?: return false
        return values == DEFAULT_SPEEDS || values == listOf(0.5f, 1f, 1.5f, 2f, 3f)
    }

    private class ParsedSpeeds(val input: String, val values: List<Float>)

    private fun matching(
        loader: ClassLoader,
        entries: Iterable<String>,
        isStatic: Boolean,
        result: Class<*>,
        vararg parameters: Class<*>,
    ): Set<Method> {
        val matches = LinkedHashSet<Method>()
        for (entry in entries) {
            val parts = entry.split("#", limit = 2)
            if (parts.size != 2) continue
            val type = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(type)) {
                if (method.name == parts[1] && signature(method, isStatic, result, *parameters)) {
                    matches.add(method)
                }
            }
        }
        return matches
    }

    private fun signature(
        method: Method,
        isStatic: Boolean,
        result: Class<*>,
        vararg parameters: Class<*>,
    ): Boolean = Modifier.isStatic(method.modifiers) == isStatic &&
        !Modifier.isAbstract(method.modifiers) &&
        method.returnType == result &&
        method.parameterTypes.contentEquals(parameters)

    private fun calls(method: Method): List<String> =
        Discovery.invokedBy(method.declaringClass.name, method.name)

    private fun clamp(value: Float): Float = value.coerceIn(0.25f, 3f)

    private fun readSpeed(prefs: SharedPreferences) {
        chosenSpeed = try {
            val value = prefs.getFloat(KEY, 1f)
            if (value.isFinite()) clamp(value) else 1f
        } catch (_: Throwable) {
            logOnce("preferences-read", "saved speed unavailable; using 1x")
            1f
        }
    }

    @Synchronized
    private fun saveSpeed(value: Float) {
        chosenSpeed = value
        val prefs = preferences ?: return
        try {
            prefs.edit().putFloat(KEY, value).apply()
        } catch (_: Throwable) {
            logOnce("preferences-write", "speed persistence unavailable; keeping the in-memory choice")
        }
    }

    private fun logOnce(key: String, message: String) {
        if (!LOGGED.add(key)) return
        try {
            RuntimeLog.log("playback speed: $message")
        } catch (_: Throwable) {
        }
    }
}
