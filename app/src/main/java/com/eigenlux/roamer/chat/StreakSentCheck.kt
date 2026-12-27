package com.eigenlux.roamer.chat

import android.os.SystemClock
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * "Did this account already send anything in this chat since the streak day began?", answered
 * from TikTok's local message history.
 */
class StreakSentCheck @Throws(ReflectiveOperationException::class) constructor(loader: ClassLoader?) {
    enum class Answer { SENT, NOT_SENT, UNKNOWN }

    private var operator: Any? = null
    private var query: Method? = null

    init {
        val service = StreakApi.service(loader, CORE_SERVICE)
        var resolved = false
        outer@ for (client in socialObjects(service)) {
            for (getter in Reflect.publicMethods(client.javaClass)) {
                if (getter.parameterTypes.isNotEmpty() || Modifier.isStatic(getter.modifiers)) continue
                val candidate = senderSince(getter.returnType, wanted) ?: continue
                getter.isAccessible = true
                val value = getter.invoke(client) ?: continue
                candidate.isAccessible = true
                operator = value
                query = candidate
                resolved = true
                break@outer
            }
        }
        if (!resolved) throw NoSuchMethodException("Sent-since query")
    }

    fun check(account: String, conversation: String, activeBefore: Long): Answer {
        val since = StreakKeys.seconds(activeBefore) * 1000L - 1
        val rows = try {
            query?.invoke(operator, conversation, since, account)
        } catch (_: ReflectiveOperationException) {
            return Answer.UNKNOWN
        } catch (_: RuntimeException) {
            return Answer.UNKNOWN
        }
        if (rows !is List<*>) return Answer.UNKNOWN
        for (message in rows) {
            if (message == null) continue
            val ok = Reflect.call(message, "isSuccessStatus")
            val id = Reflect.call(message, "getMsgId")
            if (ok == true && id is Number && id.toLong() > 0) return Answer.SENT
        }
        return Answer.NOT_SENT
    }

    companion object {
        private const val CORE_SERVICE = "com.bytedance.ies.im.core.api.proxy.IIMCoreProxyService"
        private const val SOCIAL_IM = "TIKTOK_SOCIAL_IM"
        private const val PULL_DONE = "PullCompleted(inbox="
        private const val SENT_FINGERPRINT = "InlineMsgHelper: tryInsertRemindInlineMsgForGroupChat, has sent message already"

        @Volatile private var watching = false
        @Volatile private var lastPull = -1L
        @Volatile private var wanted: List<String> = ArrayList()

        @JvmStatic
        fun capture(loader: ClassLoader?) {
            var hooks = 0
            for (name in Discovery.classesUsing(PULL_DONE)) {
                val event = Hooks.findClass(name, loader) ?: continue
                hooks += Hooks.hookConstructors(event, object : Hooks.Hook() {
                    override fun after(param: Hooks.Call) {
                        for (arg in param.args) {
                            if (arg is Boolean) {
                                if (arg) lastPull = SystemClock.elapsedRealtime()
                                return
                            }
                        }
                    }
                })
            }
            watching = hooks > 0
            wanted = queriesUsedBySentCheck()
            RuntimeLog.log("streak sync watch: $hooks, sent query names ${wanted.size}")
        }

        @JvmStatic
        fun pulledSince(elapsed: Long): Boolean = !watching || lastPull >= elapsed

        @JvmStatic
        @Throws(ReflectiveOperationException::class)
        fun socialObjects(service: Any): List<Any> {
            val found = ArrayList<Any>()
            for (method in Reflect.publicMethods(service.javaClass)) {
                val p = method.parameterTypes
                if (p.size != 1 || !p[0].isEnum || method.returnType.isPrimitive) continue
                for (constant in p[0].enumConstants ?: emptyArray()) {
                    if (SOCIAL_IM != (constant as Enum<*>).name) continue
                    method.isAccessible = true
                    val value = method.invoke(service, constant)
                    if (value != null) found.add(value)
                }
            }
            return found
        }

        private fun queriesUsedBySentCheck(): List<String> {
            val names = ArrayList<String>()
            for (hit in Discovery.methodsUsing(SENT_FINGERPRINT)) {
                val split = hit.indexOf('#')
                if (split <= 0) continue
                for (call in Discovery.invokedBy(hit.substring(0, split), hit.substring(split + 1))) {
                    val at = call.indexOf('#')
                    if (at > 0) names.add(call.substring(at + 1))
                }
            }
            return names
        }

        private fun senderSince(type: Class<*>, wanted: List<String>): Method? {
            val shaped = ArrayList<Method>()
            for (method in Reflect.publicMethods(type)) {
                val p = method.parameterTypes
                if (p.size == 3 && p[0] == String::class.java && p[1] == Long::class.javaPrimitiveType &&
                    p[2] == String::class.java && List::class.java.isAssignableFrom(method.returnType)
                ) {
                    shaped.add(method)
                }
            }
            for (method in shaped) if (wanted.contains(method.name)) return method
            return if (shaped.size == 1 && wanted.isEmpty()) shaped[0] else null
        }
    }
}
