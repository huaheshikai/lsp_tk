package com.eigenlux.roamer.feed

import android.content.Context
import android.text.format.DateFormat
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.golda.patchertiktok.RegionFlag
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.TimeZone
import java.util.function.BiFunction

/**
 * Dates as a date and time instead of "2d ago".
 * Preserves the TikTok 48.3.3+ fix resolving `AwemeExtKt.isScheduleVideo(Aweme)` directly
 * via `getDeclaredMethod` (avoiding `NoClassDefFoundError` on unloaded split classes) plus
 * flexible state constructor fallback.
 */
object ExactTime {
    private const val FEED_VM = "com.ss.android.ugc.aweme.feed.assem.videoauthorinfo.VideoAuthorInfoVM"
    private const val ITEM = "com.ss.android.ugc.aweme.feed.model.VideoItemParams"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val CELL = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell"
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private val REPOSTS = arrayOf(
        "com.ss.android.ugc.aweme.upvote.detail.panel.UpvotePanelListCell",
        "com.ss.android.ugc.aweme.upvote.detail.replypanel.list.BaseRepostCell",
        "com.ss.android.ugc.aweme.upvote.detail.reposttab.RepostListCell",
    )
    private const val EARLIEST = 1_400_000_000_000L

    private val SCOPE: ThreadLocal<IntArray> = ThreadLocal.withInitial { IntArray(1) }
    private val POST: ThreadLocal<LongArray> = ThreadLocal.withInitial { LongArray(1) }
    private val FORMATS: ThreadLocal<PostTime> = ThreadLocal.withInitial { PostTime() }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val helpers = LinkedHashSet<Method>()
        var scopes = 0
        Hooks.findClass(CELL, loader)?.let { cell ->
            for (method in Reflect.methods(cell)) {
                val p = method.parameterTypes
                if (p.size != 2 || p[0] != Int::class.javaPrimitiveType || p[1] != Boolean::class.javaPrimitiveType ||
                    method.returnType != Void.TYPE
                ) {
                    continue
                }
                val calls = Discovery.invokedBy(cell.name, method.name)
                if (!calls.contains("$COMMENT#getCreateTime")) continue
                scopes += scope(method)
                helpers.addAll(dateHelpers(loader, calls))
            }
        }
        for (name in REPOSTS) {
            val owner = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(owner)) {
                if (Modifier.isAbstract(method.modifiers)) continue
                val found = dateHelpers(loader, Discovery.invokedBy(owner.name, method.name))
                if (found.isEmpty()) continue
                scopes += scope(method)
                helpers.addAll(found)
            }
        }
        var installedHelpers = 0
        for (helper in helpers) {
            if (Hooks.tryHook(helper, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        if (SCOPE.get()!![0] == 0 || !Prefs.on(Prefs.EXACT_TIME)) return
                        val millis = call.args[0] as? Long ?: return
                        if (millis in EARLIEST until (System.currentTimeMillis() + 86_400_000L)) {
                            call.setResult(format(millis))
                        }
                    }
                })
            ) {
                installedHelpers++
            }
        }
        val feed = installFeed(loader)
        if (feed == 0) RuntimeLog.log("exact time: feed date unavailable")
        RuntimeLog.log("exact time: scopes=$scopes helpers=$installedHelpers feed=$feed")
    }

    private fun dateHelpers(loader: ClassLoader, calls: List<String>): Set<Method> {
        val found = LinkedHashSet<Method>()
        for (call in calls) {
            val parts = call.split("#", limit = 2)
            if (parts.size != 2 || parts[1].startsWith("<")) continue
            val type = Hooks.findClass(parts[0], loader) ?: continue
            if (type.name.startsWith("java.") || type.name.startsWith("android.")) continue
            for (method in Reflect.methods(type)) {
                val p = method.parameterTypes
                if (method.name != parts[1] || !Modifier.isStatic(method.modifiers) ||
                    method.returnType != String::class.java || p.isEmpty() || p[0] != Long::class.javaPrimitiveType
                ) {
                    continue
                }
                if (p.size == 1 || (p.size == 2 && p[1] == Context::class.java)) found.add(method)
            }
        }
        return found
    }

    private fun scope(method: Method): Int =
        if (Hooks.tryHook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    SCOPE.get()!![0]++
                }

                override fun after(call: Hooks.Call) {
                    SCOPE.get()!![0]--
                }
            })
        ) {
            1
        } else {
            0
        }

    private fun installFeed(loader: ClassLoader): Int {
        val vm = Hooks.findClass(FEED_VM, loader)
        val item = Hooks.findClass(ITEM, loader)
        if (vm == null || item == null) return 0
        var prefix: Method? = null
        var prefixes = 0
        for (method in Reflect.methods(vm)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) && method.returnType == String::class.java &&
                p.size == 1 && p[0] == String::class.java
            ) {
                prefix = method
                prefixes++
            }
        }
        if (prefixes != 1 || prefix == null) return installInlineFeed(loader, vm, item)
        var hooks = 0
        for (method in Reflect.methods(vm)) {
            val p = method.parameterTypes
            if (method.name != "paramSync2StateAccept" || p.size != 2 || p[1] != item) continue
            if (Hooks.tryHook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val created = if (Prefs.on(Prefs.EXACT_TIME)) {
                            Reflect.call(Reflect.call(call.args[1], "getAweme"), "getCreateTime")
                        } else {
                            null
                        }
                        POST.get()!![0] = FeedDate.millis(created, System.currentTimeMillis())
                    }

                    override fun after(call: Hooks.Call) {
                        POST.get()!![0] = 0
                    }
                })
            ) {
                hooks++
            }
        }
        if (hooks == 0) return 0
        return if (Hooks.tryHook(prefix, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val millis = POST.get()!![0]
                    val shown = call.getResult() as? String ?: return
                    if (millis == 0L || !Prefs.on(Prefs.EXACT_TIME) || shown.isEmpty()) return
                    val date = call.args[0] as? String
                    val at = if (date.isNullOrEmpty()) -1 else shown.lastIndexOf(date)
                    call.setResult((if (at >= 0) shown.substring(0, at) else "· ") + format(millis))
                }
            })
        ) {
            hooks + 1
        } else {
            0
        }
    }

    private fun installInlineFeed(loader: ClassLoader, vm: Class<*>, item: Class<*>): Int {
        for (method in Reflect.methods(vm)) {
            val params = method.parameterTypes
            if (method.name != "paramSync2StateAccept" || params.size != 2 || params[1] != item) continue
            val calls = Discovery.invokedBy(vm.name, method.name)
            if (!calls.contains("$AWEME#getCreateTime")) continue
            val awemeClass = Hooks.findClass(AWEME, loader)
            var scheduled: Method? = null
            var exactState: Constructor<*>? = null
            var fallbackState: Constructor<*>? = null
            for (call in calls) {
                if (call.endsWith("#isScheduleVideo")) {
                    val type = Hooks.findClass(call.substring(0, call.indexOf('#')), loader) ?: continue
                    // Direct getDeclaredMethod avoids NoClassDefFoundError from unloaded split classes on TikTok 48.3.3+.
                    var direct: Method? = null
                    if (awemeClass != null) {
                        try {
                            val m = type.getDeclaredMethod("isScheduleVideo", awemeClass)
                            if (m.returnType == Boolean::class.javaPrimitiveType && Modifier.isStatic(m.modifiers)) {
                                direct = m
                            }
                        } catch (_: Throwable) {
                        }
                    }
                    if (direct != null) {
                        if (scheduled != null && scheduled != direct) return 0
                        scheduled = direct
                    } else {
                        for (candidate in Reflect.methods(type)) {
                            val args = candidate.parameterTypes
                            if (candidate.name != "isScheduleVideo" || args.size != 1 ||
                                args[0].name != AWEME || candidate.returnType != Boolean::class.javaPrimitiveType ||
                                !Modifier.isStatic(candidate.modifiers)
                            ) {
                                continue
                            }
                            if (scheduled != null && scheduled != candidate) return 0
                            scheduled = candidate
                        }
                    }
                } else if (call.endsWith("#<init>")) {
                    val type = Hooks.findClass(call.substring(0, call.indexOf('#')), loader) ?: continue
                    if (!method.returnType.isAssignableFrom(type)) continue
                    for (ctor in Reflect.constructors(type)) {
                        val args = ctor.parameterTypes
                        if (args.size == 5 && args[0] == String::class.java &&
                            args[1] == Int::class.javaPrimitiveType && args[2] == Int::class.javaPrimitiveType &&
                            args[3].name == "kotlin.Pair" && args[4] == String::class.java
                        ) {
                            if (exactState != null && exactState != ctor) return 0
                            exactState = ctor
                        } else if (args.size >= 4 && !isSyntheticDefaultCtor(args) && countStrings(args) >= 2) {
                            if (fallbackState == null || args.size > fallbackState.parameterTypes.size) {
                                fallbackState = ctor
                            }
                        }
                    }
                }
            }
            val state = exactState ?: fallbackState
            if (scheduled == null || state == null) {
                RuntimeLog.log(
                    "exact time: inline probe scheduled=${scheduled != null} state=${state != null} calls=${calls.size}",
                )
                continue
            }
            val fixedIndex = exactState != null
            val binding = ThreadLocal<FeedDate.Bind>()
            if (!Hooks.tryHook(state, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val post = binding.get()?.datedPost() ?: return
                        val targetIdx = if (fixedIndex) 4 else findDateArgIndex(call.args)
                        if (targetIdx !in call.args.indices) return
                        val original = call.args[targetIdx] as? String ?: return
                        if (FeedDate.prefix(original) == null) return
                        val time = if (Prefs.on(Prefs.EXACT_TIME)) {
                            FeedDate.millis(Reflect.call(post, "getCreateTime"), System.currentTimeMillis())
                        } else {
                            0L
                        }
                        val flag = if (Prefs.on(Prefs.AUTHOR_REGION)) RegionFlag.of(AuthorRegion.region(post)) else null
                        if (time > 0 || flag != null) {
                            call.args[targetIdx] = FeedDate.label(original, if (time > 0) format(time) else null, flag)
                        }
                    }
                })
            ) {
                return 0
            }
            if (!Hooks.tryHook(scheduled, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        binding.get()?.scheduled(call.args[0], call.getResult())
                    }
                })
            ) {
                return 0
            }
            if (!Hooks.tryHook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val parent = binding.get()
                        val enabled = Prefs.on(Prefs.EXACT_TIME) || Prefs.on(Prefs.AUTHOR_REGION)
                        if (enabled || parent != null) {
                            val post = if (enabled) Reflect.call(call.args[1], "getAweme") else null
                            binding.set(FeedDate.Bind(parent, post))
                        }
                    }

                    override fun after(call: Hooks.Call) {
                        val bind = binding.get() ?: return
                        if (bind.parent == null) binding.remove() else binding.set(bind.parent)
                    }
                })
            ) {
                return 0
            }
            return 3
        }
        return 0
    }

    private fun isSyntheticDefaultCtor(args: Array<Class<*>>): Boolean =
        args.isNotEmpty() && args[args.size - 1].name == "kotlin.jvm.internal.DefaultConstructorMarker"

    private fun countStrings(args: Array<Class<*>>): Int = args.count { it == String::class.java }

    private fun findDateArgIndex(args: Array<Any?>): Int {
        for (i in args.indices.reversed()) {
            val s = args[i] as? String ?: continue
            if (FeedDate.prefix(s) != null) return i
        }
        return -1
    }

    @JvmStatic
    fun format(millis: Long): String = FORMATS.get()!!.format(
        millis,
        System.currentTimeMillis(),
        I18n.locale(),
        TimeZone.getDefault(),
        Prefs.on(Prefs.EXACT_TIME_SECONDS),
        BiFunction { locale, skeleton -> DateFormat.getBestDateTimePattern(locale, skeleton) },
    )
}
