package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.text.NumberFormat
import java.util.Locale

/** Likes, comments, shares, views and profile counts in full ("1 234 567" instead of "1.2M"). */
object ExactCounts {
    private val CALLERS = arrayOf(
        "com.ss.android.ugc.aweme.feed.assem.digg.VideoDiggVM",
        "com.ss.android.ugc.aweme.feed.assem.videocomment.VideoCommentVM",
        "com.ss.android.ugc.aweme.feed.assem.share.VideoShareViewModel",
        "com.ss.android.ugc.aweme.cell.BaseVideoCell",
    )
    private val PROFILE_CALLERS = arrayOf(
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationFollowerProtocol",
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationFollowingProtocol",
        "com.ss.android.ugc.profile.business.ur.platform.business.RelationLikeProtocol",
    )
    private val FORMAT: ThreadLocal<Array<NumberFormat?>> = ThreadLocal.withInitial { arrayOfNulls(1) }
    private val FORMAT_LOCALE: ThreadLocal<Array<Locale?>> = ThreadLocal.withInitial { arrayOfNulls(1) }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val shorteners = LinkedHashSet<Method>()
        val withM = Discovery.methodsUsing("1.0M")
        for (hit in Discovery.methodsUsing("1.0B")) {
            for (method in resolve(loader, hit)) {
                if (isShortener(method) && withM.contains(hit)) shorteners.add(method)
            }
        }
        for (name in CALLERS) {
            val owner = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(owner)) {
                for (call in Discovery.invokedBy(owner.name, method.name)) {
                    for (candidate in resolve(loader, call)) {
                        if (isShortener(candidate) && callsCompactFormatter(loader, candidate)) shorteners.add(candidate)
                    }
                }
            }
        }
        for (method in shorteners) {
            Hooks.tryHook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.EXACT_COUNTS)) return
                    val value = call.args[0] as? Long ?: return
                    if (value >= 10_000) call.setResult(full(value))
                }
            })
        }
        val profile = installProfile(loader)
        RuntimeLog.log("exact counts: shorteners=${shorteners.size} profile=$profile")
    }

    private fun installProfile(loader: ClassLoader): Int {
        val helpers = LinkedHashSet<Method>()
        for (name in PROFILE_CALLERS) {
            val owner = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(owner)) {
                for (call in Discovery.invokedBy(owner.name, method.name)) {
                    for (candidate in resolve(loader, call)) {
                        val p = candidate.parameterTypes
                        if (Modifier.isStatic(candidate.modifiers) &&
                            candidate.returnType == CharSequence::class.java &&
                            p.size == 3 && p[0] == Int::class.javaPrimitiveType &&
                            p[1] == Number::class.java && p[2] == String::class.java
                        ) {
                            helpers.add(candidate)
                        }
                    }
                }
            }
        }
        for (helper in helpers) {
            Hooks.tryHook(helper, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.EXACT_COUNTS)) return
                    val num = call.args[1] as? Number ?: return
                    val value = num.toLong()
                    if (value >= 10_000) call.setResult(full(value))
                }
            })
        }
        return helpers.size
    }

    private fun isShortener(method: Method): Boolean {
        val p = method.parameterTypes
        return Modifier.isStatic(method.modifiers) && method.returnType == String::class.java &&
            p.size == 1 && p[0] == Long::class.javaPrimitiveType
    }

    private fun callsCompactFormatter(loader: ClassLoader, method: Method): Boolean {
        for (call in Discovery.invokedBy(method.declaringClass.name, method.name)) {
            for (callee in resolve(loader, call)) {
                val p = callee.parameterTypes
                if (Modifier.isStatic(callee.modifiers) && callee.returnType == CharSequence::class.java &&
                    p.size >= 3 && p[0] == Number::class.java
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun resolve(loader: ClassLoader, entry: String): List<Method> {
        val found = ArrayList<Method>()
        val parts = entry.split("#", limit = 2)
        if (parts.size != 2 || parts[1].startsWith("<")) return found
        val type = Hooks.findClass(parts[0], loader) ?: return found
        if (type.name.startsWith("java.") || type.name.startsWith("android.")) return found
        for (method in Reflect.methods(type)) {
            if (method.name == parts[1]) found.add(method)
        }
        return found
    }

    @JvmStatic
    fun full(value: Long): String {
        val locale = I18n.locale()
        val cache = FORMAT.get()!!
        val locCache = FORMAT_LOCALE.get()!!
        if (cache[0] == null || locale != locCache[0]) {
            cache[0] = NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = true }
            locCache[0] = locale
        }
        return cache[0]!!.format(value)
    }
}
