package com.eigenlux.roamer.chat

import android.os.SystemClock
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps a chat message the other person unsent, marked "Unsent" under it. TikTok's message model
 * (found by its "s:is_recalled" ext key) answers isRecalled() and getMessageStatus() for every
 * bind; for a received message that still has its text or attachments, both answer as if it was
 * never unsent.
 */
object UnsentMessages {
    private const val FLAG = "s:is_recalled"
    private const val USER_SERVICE = "com.ss.android.ugc.aweme.framework.services.IUserService"
    private const val ATTACHMENTS = "IMAttachmentDao getAttachments"
    private const val OWN_ID_MS = 30_000L

    private val RECALLERS = HashSet<String>()
    private val KEPT = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    @Volatile private var installed = false
    @Volatile private var classLoader: ClassLoader? = null
    @Volatile private var users: Any? = null
    @Volatile private var ownId: String? = null
    @Volatile private var ownIdRead = 0L

    @JvmStatic
    fun install(loader: ClassLoader?) {
        classLoader = loader
        val model = model(loader)
        if (model == null) {
            RuntimeLog.log("unsent messages unavailable: message model not found")
            return
        }
        val status = Reflect.method(model, "getMessageStatus")
        val available = if (status == null) null else constant(status.returnType, "AVAILABLE")
        if (status == null || available == null) {
            RuntimeLog.log("unsent messages unavailable: message status not recognised")
            return
        }
        RECALLERS.addAll(Discovery.classesUsing("RecallMsgFeature"))
        RECALLERS.addAll(Discovery.classesUsing("RecallMsgUseCase"))

        val hooks = Hooks.hookAll(model, "isRecalled", object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (Prefs.on(Prefs.KEEP_UNSENT) && param.getResult() == true && kept(param.thisObject)) {
                    param.setResult(false)
                }
            }
        })
        Hooks.hook(status, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (!Prefs.on(Prefs.KEEP_UNSENT)) return
                val result = param.getResult()
                if (result is Enum<*> && result.name == "RECALLED" && kept(param.thisObject)) {
                    param.setResult(available)
                }
            }
        })
        val keepContent = object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (Prefs.on(Prefs.KEEP_UNSENT) && RECALLERS.isNotEmpty() && kept(param.thisObject) && fromRecall()) {
                    param.setResult(null)
                    val uuid = Reflect.call(param.thisObject, "getUuid")
                    if (uuid is String && KEPT.add(uuid)) MessageTime.unsent(uuid)
                }
            }
        }
        val guards = Hooks.hookAll(model, "setContent", keepContent) + Hooks.hookAll(model, "setContentPB", keepContent)
        val attachments = keepAttachments(loader)
        installed = hooks > 0
        RuntimeLog.log("unsent messages: hooks=$hooks guards=$guards attachments=$attachments recallers=${RECALLERS.size}")
    }

    private fun keepAttachments(loader: ClassLoader?): Int {
        var name: String? = null
        for (candidate in Discovery.classesUsing(ATTACHMENTS)) name = if (name == null) candidate else ""
        val table = if (name.isNullOrEmpty()) null else Hooks.findClass(name, loader) ?: return 0
        if (table == null) return 0
        val keepRows = object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                val uuid = param.args[0]
                if (Prefs.on(Prefs.KEEP_UNSENT) && uuid is String && KEPT.contains(uuid) && fromRecall()) {
                    param.setResult(null)
                }
            }
        }
        var count = 0
        for (method in Reflect.methods(table)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
                method.returnType != Void.TYPE || p.size != 1 || p[0] != String::class.java
            ) continue
            if (Hooks.tryHook(method, keepRows)) count++
        }
        return count
    }

    /** Whether this message was unsent and is shown only because it is kept. */
    @JvmStatic
    fun marked(message: Any?): Boolean {
        if (!installed || message == null || !Prefs.on(Prefs.KEEP_UNSENT)) return false
        val values = Reflect.call(message, "getExt") as? Map<*, *> ?: return false
        var recalled = values[FLAG] == "1" || values["s:recalled"] == "true"
        if (!recalled && KEPT.isNotEmpty()) {
            val uuid = Reflect.call(message, "getUuid")
            recalled = uuid != null && KEPT.contains(uuid)
        }
        return recalled && kept(message)
    }

    private fun model(loader: ClassLoader?): Class<*>? {
        for (name in Discovery.classesUsing(FLAG)) {
            val type = Hooks.findClass(name, loader)
            if (type != null && Reflect.method(type, "isRecalled") != null &&
                Reflect.method(type, "getUuid") != null && Reflect.method(type, "getMessageStatus") != null
            ) {
                return type
            }
        }
        return null
    }

    private fun kept(message: Any?): Boolean {
        val content = Reflect.call(message, "getContent")
        val text = content is String && content.trim().length > 2
        if (!text) {
            val attachments = Reflect.call(message, "getAttachments")
            if (attachments !is Collection<*> || attachments.isEmpty()) return false
        }
        return !mine(message)
    }

    private fun fromRecall(): Boolean =
        Throwable().stackTrace.any { RECALLERS.contains(it.className) }

    private fun mine(message: Any?): Boolean {
        val sender = Reflect.call(message, "getSender")
        val own = ownId()
        return sender != null && own != null && own == sender.toString()
    }

    private fun ownId(): String? {
        val now = SystemClock.uptimeMillis()
        val cached = ownId
        if (cached != null && now - ownIdRead < OWN_ID_MS) return cached
        try {
            if (users == null) users = StreakApi.service(classLoader, USER_SERVICE)
            val id = Reflect.call(users, "getCurrentUserID")
            ownId = if (id is String && id.isNotEmpty()) id else null
        } catch (_: Throwable) {
            ownId = null
        }
        ownIdRead = now
        return ownId
    }

    private fun constant(type: Class<*>, name: String): Any? =
        type.enumConstants?.firstOrNull { (it as Enum<*>).name == name }
}
