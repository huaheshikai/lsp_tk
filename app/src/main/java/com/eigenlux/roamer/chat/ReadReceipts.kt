package com.eigenlux.roamer.chat

import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

/**
 * Hides "Read" from the people you chat with.
 */
object ReadReceipts {
    private const val SENT = "Mark conversation read request completed successfully"
    private const val LEGACY = "skipMarkReadRequest: corrupted read_index detected, readIndex="
    private const val REQUEST = "com.bytedance.im.core.proto.Request"
    private const val BODY = "com.bytedance.im.core.proto.MarkConversationReadRequestBody"
    private const val SEND_BODY = "com.bytedance.im.core.proto.SendMessageRequestBody"

    private val UNSENT = ConcurrentHashMap<String, Any>()
    private val BUILT = ArrayDeque<Array<Any?>>()
    private val SENDING = ThreadLocal<Boolean>()
    private val MAIN = Handler(Looper.getMainLooper())
    private val AUTOMATIC = ConcurrentHashMap<String, Long>()

    private var success: Constructor<*>? = null
    private var handlerConstructor: Constructor<*>? = null
    private var force: Method? = null
    @Volatile private var core: Any? = null

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val request = Hooks.findClass(REQUEST, loader)
        val body = Hooks.findClass(BODY, loader)
        if (request == null || body == null) {
            RuntimeLog.log("read receipts unavailable: IM models not found")
            return
        }
        val modern = installModern(loader, request)
        val legacy = installLegacy(loader, body)
        val replies = installReplies(loader)
        RuntimeLog.log("read receipts: current=$modern older=$legacy read now=${force != null} on reply=$replies")
    }

    private fun installReplies(loader: ClassLoader?): Int {
        val type = Hooks.findClass(SEND_BODY, loader) ?: return 0
        val conversation: Field = try {
            type.getDeclaredField("conversation_id").apply { isAccessible = true }
        } catch (_: NoSuchFieldException) {
            return 0
        } catch (_: LinkageError) {
            return 0
        }
        return Hooks.hookConstructors(type, object : Hooks.Hook() {
            @Throws(IllegalAccessException::class)
            override fun after(param: Hooks.Call) {
                if (!Prefs.on(Prefs.GHOST_READ) || !Prefs.on(Prefs.READ_ON_REPLY)) return
                val id = string(conversation.get(param.thisObject))
                if (!unsent(id)) return
                val auto = AUTOMATIC[id]
                if (auto != null && System.currentTimeMillis() - auto < 120_000L) return
                MAIN.post(Safe.run("mark as read") { markRead(id) })
            }
        })
    }

    @JvmStatic
    fun automatic(conversation: String?) {
        if (conversation != null) AUTOMATIC[conversation] = System.currentTimeMillis()
    }

    private fun installModern(loader: ClassLoader?, request: Class<*>): Int {
        var hooks = 0
        for (hit in Discovery.methodsUsing(SENT)) {
            val split = hit.indexOf('#')
            val owner = (if (split > 0) Hooks.findClass(hit.substring(0, split), loader) else null) ?: continue
            if (owner == null) continue
            val name = hit.substring(split + 1)
            val answer = result(loader, owner, name) ?: continue
            success = answer
            for (method in Reflect.methods(owner)) {
                val p = method.parameterTypes
                if (method.name == name && p.size == 2 && p[0] == request) {
                    Hooks.hook(method, SEND)
                    hooks++
                } else if (method.returnType == request && p.size == 3 && p[2] == Boolean::class.javaPrimitiveType) {
                    Hooks.hook(method, BUILD)
                }
            }
        }
        return hooks
    }

    private fun result(loader: ClassLoader?, owner: Class<*>, method: String): Constructor<*>? {
        for (call in Discovery.invokedBy(owner.name, method)) {
            val split = call.indexOf('#')
            if (split <= 0 || !call.endsWith("#<init>")) continue
            val type = Hooks.findClass(call.substring(0, split), loader) ?: continue
            try {
                return type.getDeclaredConstructor(
                    java.lang.Boolean.TYPE,
                    String::class.java,
                    java.lang.Integer.TYPE,
                    Exception::class.java
                ).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
            } catch (_: LinkageError) {
            }
        }
        return null
    }

    private val BUILD = object : Hooks.Hook() {
        override fun after(param: Hooks.Call) {
            val res = param.getResult()
            if (!Prefs.on(Prefs.GHOST_READ) || res == null) return
            synchronized(BUILT) {
                BUILT.addFirst(arrayOf(res, param.args[0]))
                while (BUILT.size > 16) BUILT.removeLast()
            }
            if (core == null) core = coreOf(param.thisObject)
        }
    }

    private val SEND = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) {
            if (!Prefs.on(Prefs.GHOST_READ) || SENDING.get() != null) return
            val chat = builtFrom(param.args[0])
            val id = if (chat == null) null else string(Reflect.call(chat, "getConversationId"))
            try {
                val ctor = success ?: return
                param.setResult(ctor.newInstance(true, "", -1014, null))
                if (id != null && chat != null) UNSENT[id] = chat
            } catch (_: Throwable) {
            }
        }
    }

    private fun installLegacy(loader: ClassLoader?, body: Class<*>): Int {
        val owner = (if (loader != null) Discovery.firstClass(loader, LEGACY) else null) ?: return 0
        var hooks = 0
        for (method in Reflect.methods(owner)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE) continue
            if (p.size == 4 && p[0] == Int::class.javaPrimitiveType && p[1] == body && p[2] == String::class.java && p[3] == Int::class.javaPrimitiveType) {
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(param: Hooks.Call) {
                        if (Prefs.on(Prefs.GHOST_READ) && SENDING.get() == null) param.setResult(null)
                    }
                })
                hooks++
            } else if (p.size == 2 && p[1] == String::class.java && !p[0].isPrimitive) {
                force = method.apply { isAccessible = true }
            }
        }
        val constructors = Reflect.constructors(owner)
        if (constructors.size == 1 && constructors[0].parameterTypes.size == 1) {
            handlerConstructor = constructors[0].apply { isAccessible = true }
        }
        return hooks
    }

    @JvmStatic
    fun unsent(conversation: String?): Boolean =
        conversation != null && UNSENT.containsKey(conversation) && force != null && handlerConstructor != null && core != null

    @JvmStatic
    fun markRead(conversation: String?) {
        if (conversation == null) return
        val chat = UNSENT[conversation] ?: return
        val forceMethod = force ?: return
        val ctor = handlerConstructor ?: return
        val imCore = core ?: return
        SENDING.set(true)
        try {
            val sender = ctor.newInstance(imCore)
            forceMethod.invoke(sender, chat, conversation)
            UNSENT.remove(conversation)
        } catch (error: Throwable) {
            RuntimeLog.log("mark as read failed: ${error.javaClass.simpleName}")
        } finally {
            SENDING.remove()
        }
    }

    private fun builtFrom(request: Any?): Any? {
        synchronized(BUILT) {
            for (pair in BUILT) {
                if (pair[0] === request) return pair[1]
            }
        }
        return null
    }

    private fun coreOf(useCase: Any?): Any? {
        val ctor = handlerConstructor ?: return null
        val target = useCase ?: return null
        val type = ctor.parameterTypes[0]
        for (field in Reflect.fields(target.javaClass)) {
            if (!type.isAssignableFrom(field.type)) continue
            try {
                field.isAccessible = true
                return field.get(target)
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun string(value: Any?): String? = value as? String
}
