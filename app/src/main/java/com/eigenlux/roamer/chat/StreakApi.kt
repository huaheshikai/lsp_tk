package com.eigenlux.roamer.chat

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.WildcardType

/**
 * Read-only access to TikTok's local streak records. The obfuscated data provider is found by a
 * log string it contains and captured when TikTok constructs it, so no per-version tables are needed.
 */
class StreakApi @Throws(ReflectiveOperationException::class) constructor(loader: ClassLoader?) {
    private val provider: Any
    private val listMethod: Method
    private val recordTypes = ArrayList<Any>()
    private val accountService: Any
    private val accountGetter: Method
    private val loginGetter: Method
    private val model: Class<*>

    init {
        provider = capturedProvider ?: throw IllegalStateException("Streak provider not created yet")
        model = Class.forName(DATA, false, loader)
        for (name in arrayOf("streak", "convType", "convId", "userStreak", "activeStart", "activeBefore", "endAt")) {
            field(model, name)
        }
        listMethod = Companion.listMethod(provider.javaClass) ?: throw NoSuchMethodException("Streak list method")
        listMethod.isAccessible = true
        val recordType = recordType(listMethod) ?: throw NoSuchFieldException("Streak record type")
        for (constant in recordType.enumConstants ?: emptyArray()) {
            val name = (constant as Enum<*>).name
            if (name == "USER" || name == "CONVERSATION") recordTypes.add(constant)
        }
        if (recordTypes.size != 2) throw NoSuchFieldException("Streak record types unavailable")
        accountService = service(loader, "com.ss.android.ugc.aweme.framework.services.IUserService")
        accountGetter = method(accountService.javaClass, "getCurrentUserID")
        loginGetter = method(accountService.javaClass, "isLogin")
    }

    @Throws(ReflectiveOperationException::class)
    fun account(): String? {
        if (loginGetter.invoke(accountService) != true) return null
        val id = accountGetter.invoke(accountService)
        return if (id is String && StreakPeerPolicy.validId(id)) id else null
    }

    @Throws(ReflectiveOperationException::class)
    fun items(): List<*>? {
        val result = listMethod.invoke(provider, recordTypes) ?: return null
        if (result !is List<*>) throw IllegalStateException("Invalid streak list")
        val items = ArrayList(result)
        for (item in items) {
            if (item != null && !model.isInstance(item)) throw IllegalStateException("Invalid streak model")
        }
        return items
    }

    @Throws(ReflectiveOperationException::class)
    fun candidate(item: Any?, account: String, now: Long): Candidate? {
        if (item == null || !model.isInstance(item) || number(item, "streak") <= 0) return null
        val users = field(model, "userStreak").get(item) as? List<*> ?: return null
        val ids = ArrayList<String?>()
        for (user in users) {
            if (user == null) return null
            val value = field(user.javaClass, "uid").get(user)
            ids.add(
                when (value) {
                    is Number -> value.toLong().toString()
                    is String -> value
                    else -> null
                }
            )
        }
        val peer = StreakPeerPolicy.directPeer(number(item, "convType"), account, ids)
        val conversation = field(model, "convId").get(item) as? String
        if (peer == null || conversation.isNullOrEmpty()) return null
        val start = number(item, "activeStart")
        val before = number(item, "activeBefore")
        val end = number(item, "endAt")
        if (!StreakEligibility.isAtRisk(true, true, start, before, end, now)) return null
        return Candidate(conversation, peer, start, before, end)
    }

    @Throws(ReflectiveOperationException::class)
    fun candidates(items: List<*>, account: String, now: Long): List<Candidate> {
        val latest = LinkedHashMap<String, Any>()
        val ambiguous = HashSet<String>()
        for (item in items) {
            if (item == null || !model.isInstance(item)) continue
            val conversation = field(model, "convId").get(item) as? String
            if (conversation.isNullOrEmpty()) continue
            val previous = latest[conversation]
            val end = StreakKeys.seconds(number(item, "endAt"))
            val previousEnd = if (previous == null) Long.MIN_VALUE else StreakKeys.seconds(number(previous, "endAt"))
            if (end > previousEnd) {
                latest[conversation] = item
                ambiguous.remove(conversation)
            } else if (end == previousEnd) {
                val a = candidate(item, account, now)
                val b = candidate(previous, account, now)
                if ((a == null) != (b == null) || (a != null && b != null && a.peer != b.peer)) {
                    ambiguous.add(conversation)
                }
            }
        }
        val result = ArrayList<Candidate>()
        for ((key, value) in latest) {
            if (ambiguous.contains(key)) continue
            val candidate = candidate(value, account, now)
            if (candidate != null) result.add(candidate)
        }
        return result
    }

    @Throws(ReflectiveOperationException::class)
    fun partners(items: List<*>, account: String): List<AutoStreakManager.Partner> {
        val found = LinkedHashMap<String, AutoStreakManager.Partner>()
        val now = System.currentTimeMillis() / 1000L
        for (item in items) {
            if (item == null || !model.isInstance(item) || number(item, "streak") <= 0) continue
            if (StreakKeys.seconds(number(item, "endAt")) <= now) continue
            val users = field(model, "userStreak").get(item) as? List<*> ?: continue
            val ids = ArrayList<String?>()
            for (user in users) {
                if (user == null) continue
                val value = field(user.javaClass, "uid").get(user)
                ids.add(
                    when (value) {
                        is Number -> value.toLong().toString()
                        is String -> value
                        else -> null
                    }
                )
            }
            val peer = StreakPeerPolicy.directPeer(number(item, "convType"), account, ids)
            val conversation = field(model, "convId").get(item) as? String
            if (peer == null || conversation.isNullOrEmpty()) continue
            val days = number(item, "streak")
            val previous = found[conversation]
            if (previous == null || previous.days < days) {
                found[conversation] = AutoStreakManager.Partner(conversation, peer, days)
            }
        }
        return ArrayList(found.values).apply { sortByDescending { it.days } }
    }

    @Throws(ReflectiveOperationException::class)
    fun summary(items: List<*>, now: Long): String {
        var active = 0
        var healthy = 0
        var atRisk = 0
        var expired = 0
        for (item in items) {
            if (item == null || !model.isInstance(item) || number(item, "streak") <= 0 || number(item, "convType") != 1L) continue
            active++
            val before = StreakKeys.seconds(number(item, "activeBefore")) * 1000L
            val end = StreakKeys.seconds(number(item, "endAt")) * 1000L
            when {
                now < before -> healthy++
                now < end -> atRisk++
                else -> expired++
            }
        }
        return "active=$active healthy=$healthy atRisk=$atRisk expired=$expired"
    }

    @Throws(ReflectiveOperationException::class)
    fun nextRiskMillis(item: Any?, now: Long): Long {
        if (item == null || !model.isInstance(item) || number(item, "streak") <= 0 || number(item, "convType") != 1L) {
            return Long.MAX_VALUE
        }
        val before = StreakKeys.seconds(number(item, "activeBefore")) * 1000L
        val end = StreakKeys.seconds(number(item, "endAt")) * 1000L
        return if (before > now && end > before) before else Long.MAX_VALUE
    }

    class Candidate(
        @JvmField val conversation: String,
        @JvmField val peer: String,
        @JvmField val start: Long,
        @JvmField val before: Long,
        @JvmField val end: Long
    ) {
        fun atRisk(now: Long): Boolean = StreakEligibility.isAtRisk(true, true, start, before, end, now)
        fun window(): String? = StreakKeys.window(before, end)
    }

    @Throws(ReflectiveOperationException::class)
    private fun number(item: Any, name: String): Long {
        val value = field(model, name).get(item)
        if (value !is Number) throw IllegalStateException("Invalid streak field $name")
        return value.toLong()
    }

    companion object {
        private const val DATA = "com.ss.android.ugc.aweme.im.streak.api.StreakData"
        private const val PROVIDER_FINGERPRINT = "StreakServerDataSource triggerStreakCompare convId: "
        @Volatile private var capturedProvider: Any? = null

        @JvmStatic
        fun capture(loader: ClassLoader?) {
            for (name in Discovery.classesUsing(PROVIDER_FINGERPRINT)) {
                try {
                    val type = Class.forName(name, false, loader)
                    if (listMethod(type) == null) continue
                    Hooks.hookConstructors(type, object : Hooks.Hook() {
                        override fun after(param: Hooks.Call) {
                            if (!param.hasThrowable()) capturedProvider = param.thisObject
                        }
                    })
                    RuntimeLog.log("streak provider: $name")
                    return
                } catch (_: Throwable) {
                }
            }
            RuntimeLog.log("streak provider not found")
        }

        private fun listMethod(type: Class<*>): Method? {
            for (method in Reflect.methods(type)) {
                val p = method.parameterTypes
                if (Modifier.isStatic(method.modifiers) || p.size != 1 || p[0] != List::class.java ||
                    method.returnType != List::class.java
                ) continue
                if (recordType(method) != null) return method
            }
            return null
        }

        private fun recordType(method: Method): Class<*>? {
            val parameter = method.genericParameterTypes[0] as? ParameterizedType ?: return null
            var argument = parameter.actualTypeArguments[0]
            if (argument is WildcardType) argument = argument.upperBounds[0]
            if (argument !is Class<*> || !argument.isEnum) return null
            var user = false
            var conversation = false
            for (constant in argument.enumConstants ?: emptyArray()) {
                val name = (constant as Enum<*>).name
                user = user || name == "USER"
                conversation = conversation || name == "CONVERSATION"
            }
            return if (user && conversation) argument else null
        }

        @JvmStatic
        @Throws(ReflectiveOperationException::class)
        fun service(loader: ClassLoader?, name: String): Any {
            val managerType = Class.forName("com.ss.android.ugc.aweme.framework.services.ServiceManager", false, loader)
            val manager = method(managerType, "get").invoke(null)
                ?: throw IllegalStateException("ServiceManager unavailable")
            return method(manager.javaClass, "getService", Class::class.java)
                .invoke(manager, Class.forName(name, false, loader))
                ?: throw IllegalStateException("Service unavailable: $name")
        }

        @JvmStatic
        @Throws(NoSuchFieldException::class)
        fun field(type: Class<*>, name: String): Field {
            var current: Class<*>? = type
            while (current != null) {
                try {
                    return current.getDeclaredField(name).apply { isAccessible = true }
                } catch (_: NoSuchFieldException) {
                } catch (_: LinkageError) {
                }
                current = current.superclass
            }
            throw NoSuchFieldException("${type.name}#$name")
        }

        @JvmStatic
        @Throws(NoSuchMethodException::class)
        fun method(type: Class<*>, name: String, vararg parameters: Class<*>): Method =
            type.getMethod(name, *parameters).apply { isAccessible = true }
    }
}
