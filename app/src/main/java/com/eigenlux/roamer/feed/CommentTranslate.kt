package com.eigenlux.roamer.feed

import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** Auto-translates comments using TikTok's native presenter and cache. */
object CommentTranslate {
    @JvmField
    @Volatile
    var enabled = false

    @JvmField
    @Volatile
    var excludedLanguages = ""

    @JvmField
    @Volatile
    var maxPerSecond = 2

    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private const val CELL = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell"
    private const val POWER_CELL = "com.bytedance.ies.powerlist.PowerCell"
    private const val LIVE_DATA = "com.ss.android.ugc.aweme.arch.widgets.base.NextLiveData"
    private const val BODY = "com.ss.android.ugc.aweme.comment.translation.MultiTranslationBody"
    private const val TRANSLATION = "com.ss.android.ugc.aweme.translation.service.ITranslationService"
    private const val SETTINGS = "com.ss.android.ugc.aweme.setting.services.ISettingService"
    private const val INLINE_BUTTON = "addTranslateStatusButton, aid:"
    private const val CAPTION_KEVA = "com.ss.android.ugc.aweme.service.ICaptionKevaService"
    private const val QUEUE_LIMIT = 64
    private const val DEBOUNCE_MS = 250L

    private val GATE = CommentTranslatePolicy.Gate(512, 600_000L)
    private val FAILED = AtomicBoolean()
    private val UNSUPPORTED = AtomicBoolean()
    private val PENDING = LinkedHashMap<String, Pending>()
    private val VISIBLE = Rect()

    @Volatile
    private var exclusions = Exclusions("")

    @Volatile
    private var generation = 0L

    @Volatile
    private var ready = false

    @Volatile
    private var inline = false
    private var installed = false
    private var handler: Handler? = null
    private var scheduled = false
    private var anchors: Anchors? = null
    private val DRAIN = Safe.run("comment translation", ::drain)

    @JvmStatic
    @Synchronized
    fun configure(autoTranslate: Boolean, excluded: String?) {
        configure(autoTranslate, excluded, 2)
    }

    @JvmStatic
    @Synchronized
    fun configure(autoTranslate: Boolean, excluded: String?, perSecond: Int) {
        val languages = excluded.orEmpty()
        val rate = CommentTranslatePolicy.rate(perSecond)
        if (enabled == autoTranslate && rate == maxPerSecond &&
            languages == excludedLanguages && languages == exclusions.input
        ) {
            return
        }
        excludedLanguages = languages
        if (languages != exclusions.input) exclusions = Exclusions(languages)
        maxPerSecond = rate
        generation++
        inline = false
        enabled = autoTranslate
    }

    @JvmStatic
    @Synchronized
    fun install(loader: ClassLoader) {
        if (installed) return
        installed = true
        try {
            val found = discover(loader)
            anchors = found
            handler = Handler(Looper.getMainLooper())
            val visible = object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!ready || !enabled || call.hasThrowable()) return
                    try {
                        bound(call.thisObject)
                    } catch (error: Throwable) {
                        fail("cell binding changed", error)
                    }
                }
            }
            Hooks.hook(found.bind, visible)
            Hooks.hook(found.attach, visible)
            val manual = object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (!ready || !enabled) return
                    try {
                        val comment = found.presenterComment.get(call.thisObject) ?: return
                        GATE.remember(key(comment, found.targetLanguage()), SystemClock.elapsedRealtime())
                    } catch (error: Throwable) {
                        fail("manual action changed", error)
                    }
                }
            }
            Hooks.hook(found.translate, manual)
            Hooks.hook(found.reset, manual)
            ready = true
            RuntimeLog.log("comment auto-translate: native cell hook installed")
            RuntimeLog.log("comment auto-translate: native switch hooks=${hookNativeSwitch(loader)}")
        } catch (error: Throwable) {
            fail("anchors missing or ambiguous; feature skipped", error)
        }
    }

    @Throws(Throwable::class)
    private fun hookNativeSwitch(loader: ClassLoader): Int {
        val keva = required(CAPTION_KEVA, loader)
        val asked = LinkedHashSet<String>()
        for (renderer in Discovery.methodsUsing(INLINE_BUTTON)) {
            val parts = renderer.split("#", limit = 2)
            val owner = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(owner)) {
                if (method.name != parts[1]) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (useNativeSwitch()) inline = true
                    }
                })
            }
            for (call in Discovery.invokedBy(parts[0], parts[1])) {
                if (call.startsWith("$CAPTION_KEVA#")) asked.add(call.substring(CAPTION_KEVA.length + 1))
            }
        }
        val services = required("com.ss.android.ugc.aweme.framework.services.ServiceManager", loader)
        val impl = services.getMethod("getService", Class::class.java)
            .invoke(services.getMethod("get").invoke(null), keva) ?: return 0
        var hooks = 0
        for (name in asked) {
            val getter = try {
                impl.javaClass.getMethod(name)
            } catch (_: NoSuchMethodException) {
                continue
            } catch (_: LinkageError) {
                continue
            }
            if (getter.returnType != Boolean::class.javaPrimitiveType) continue
            for (target in resolve(loader, Discovery.invokedBy(impl.javaClass.name, name))) {
                if (!Modifier.isStatic(target.modifiers) ||
                    target.returnType != Boolean::class.javaPrimitiveType ||
                    target.parameterCount != 0
                ) {
                    continue
                }
                Hooks.hook(target, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        if (useNativeSwitch() && call.getResult() != true) call.setResult(true)
                    }
                })
                hooks++
            }
        }
        return hooks
    }

    private fun useNativeSwitch(): Boolean =
        CommentTranslatePolicy.canUseNativeSwitch(ready && enabled, exclusions.values)

    @Throws(Throwable::class)
    private fun bound(cell: Any?) {
        val found = anchors ?: return
        if (cell == null || inline || Looper.myLooper() != Looper.getMainLooper()) return
        val view = found.itemView.get(cell) as? View ?: return
        val presenter = found.presenter(cell) ?: return
        val comment = found.presenterComment.get(presenter) ?: return
        val target = found.targetLanguage()
        if (!eligible(comment, target)) return
        val id = key(comment, target)
        if (GATE.seen(id, SystemClock.elapsedRealtime())) return
        if (!PENDING.containsKey(id) && PENDING.size >= QUEUE_LIMIT) return
        PENDING[id] = Pending(cell, comment, view, target, generation, SystemClock.elapsedRealtime() + DEBOUNCE_MS)
        schedule(DEBOUNCE_MS)
    }

    @Throws(Throwable::class)
    private fun eligible(comment: Any, target: String?): Boolean {
        val found = anchors ?: return false
        if (!enabled || !ready || found.translated.invoke(comment) == true) return false
        if (found.translatable.invoke(comment) == false) return false
        val app = found.appLanguage.invoke(found.settingService) as? String
        val appCode = CommentTranslatePolicy.language(app)
        if (appCode.isEmpty() || appCode != CommentTranslatePolicy.language(target)) {
            if (UNSUPPORTED.compareAndSet(false, true)) {
                RuntimeLog.log(
                    "comment auto-translate skipped: native target differs from app language or language missing",
                )
            }
            return false
        }
        val configured = excludedLanguages
        var current = exclusions
        if (configured != current.input) {
            current = Exclusions(configured)
            exclusions = current
        }
        return CommentTranslatePolicy.eligible(found.language.invoke(comment) as? String, app, current.values)
    }

    @Throws(Throwable::class)
    private fun key(comment: Any, target: String?): String =
        CommentTranslatePolicy.key(anchors?.cid?.invoke(comment) as? String, target)

    private fun schedule(delay: Long) {
        if (scheduled) return
        scheduled = handler?.postDelayed(DRAIN, maxOf(1L, delay)) == true
    }

    private fun drain() {
        scheduled = false
        val found = anchors ?: return
        if (!ready || !enabled || inline) {
            PENDING.clear()
            return
        }
        try {
            val now = SystemClock.elapsedRealtime()
            val iterator = PENDING.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val pending = entry.value
                val cell = pending.cell.get()
                val comment = pending.comment.get()
                val view = pending.view.get()
                val presenter = cell?.let { found.presenter(it) }
                if (pending.generation != generation || comment == null || view == null || presenter == null ||
                    found.presenterComment.get(presenter) !== comment ||
                    pending.target != found.targetLanguage() ||
                    !eligible(comment, pending.target) || GATE.seen(entry.key, now)
                ) {
                    iterator.remove()
                    continue
                }
                if (now < pending.due) {
                    schedule(pending.due - now)
                    return
                }
                if (!view.isAttachedToWindow || !view.isShown || view.windowVisibility != View.VISIBLE ||
                    !view.getGlobalVisibleRect(VISIBLE)
                ) {
                    iterator.remove()
                    continue
                }
                val delay = GATE.delay(now, maxPerSecond)
                if (delay > 0) {
                    schedule(delay)
                    return
                }
                val id = entry.key
                iterator.remove()
                if (GATE.acquire(id, now, maxPerSecond)) {
                    found.translate.invoke(presenter)
                }
                if (PENDING.isNotEmpty()) {
                    schedule(maxOf(1L, GATE.delay(SystemClock.elapsedRealtime(), maxPerSecond)))
                }
                return
            }
        } catch (error: Throwable) {
            fail("native action failed; feature stopped", error)
        }
    }

    @Throws(Throwable::class)
    private fun discover(loader: ClassLoader): Anchors {
        val comment = required(COMMENT, loader)
        val cell = required(CELL, loader)
        val observer = required("androidx.lifecycle.Observer", loader)
        val liveData = required(LIVE_DATA, loader)
        val translation = required(TRANSLATION, loader)
        val setting = required(SETTINGS, loader)
        var bind: Method? = null
        for (method in Reflect.methods(cell)) {
            if (Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE ||
                method.parameterCount != 1 || Modifier.isAbstract(method.modifiers)
            ) {
                continue
            }
            val calls = calls(method)
            if (!calls.contains("$POWER_CELL#onBindItemView") ||
                !calls.contains("$COMMENT#getCommentLanguage") ||
                !calls.contains("$LIVE_DATA#observe")
            ) {
                continue
            }
            if (bind != null) throw IllegalStateException("Ambiguous comment bind")
            bind = method
        }
        if (bind == null) throw NoSuchMethodException("Comment bind")
        val attach = cell.getDeclaredMethod("onViewAttachedToWindow")
        if (!signature(attach, false, Void.TYPE)) throw NoSuchMethodException("Cell attachment")

        val dispatchers = LinkedHashSet<Method>()
        for (provider in resolve(loader, calls(bind))) {
            if (!signature(provider, true, liveData, String::class.java)) continue
            for (method in Reflect.methods(provider.declaringClass)) {
                val p = method.parameterTypes
                if (!Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE ||
                    p.size != 3 || p[0] != List::class.java || p[2] != Boolean::class.javaPrimitiveType
                ) {
                    continue
                }
                val invoked = calls(method)
                if (invoked.contains("$COMMENT#clone") && invoked.contains("$BODY#<init>") &&
                    invoked.contains("androidx.lifecycle.LiveData#setValue")
                ) {
                    dispatchers.add(method)
                }
            }
        }
        val dispatch = only(dispatchers, "Native translation dispatch")
        val actions = LinkedHashSet<Method>()
        for (caller in resolve(loader, Discovery.methodsCalling(dispatch.declaringClass.name, dispatch.name))) {
            if (caller.name != "translate" || !signature(caller, false, Void.TYPE) ||
                !observer.isAssignableFrom(caller.declaringClass) ||
                caller.declaringClass.superclass != Any::class.java
            ) {
                continue
            }
            if (uniqueField(caller.declaringClass, comment) != null &&
                uniqueField(caller.declaringClass, Context::class.java) != null &&
                calls(caller).contains("java.util.Collections#singletonList")
            ) {
                actions.add(caller)
            }
        }
        val action = only(actions, "Native comment presenter")
        val presenter = action.declaringClass
        val reset = presenter.getDeclaredMethod("resetTranslate")
        if (!signature(reset, false, Void.TYPE)) throw NoSuchMethodException("Reset action")
        val model = uniqueField(presenter, comment) ?: throw NoSuchFieldException("Presenter comment")
        var controller: Field? = null
        var presenterField: Field? = null
        for (field in Reflect.fields(cell)) {
            if (Modifier.isStatic(field.modifiers)) continue
            for (nested in Reflect.fields(field.type)) {
                if (Modifier.isStatic(nested.modifiers) || !nested.type.isInterface ||
                    !nested.type.isAssignableFrom(presenter)
                ) {
                    continue
                }
                try {
                    val tr = nested.type.getMethod("translate")
                    val orig = nested.type.getMethod("resetTranslate")
                    if (tr.returnType != Void.TYPE || tr.parameterCount != 0 ||
                        orig.returnType != Void.TYPE || orig.parameterCount != 0
                    ) {
                        continue
                    }
                } catch (_: NoSuchMethodException) {
                    continue
                } catch (_: LinkageError) {
                    continue
                }
                if (controller != null) throw IllegalStateException("Ambiguous presenter path")
                controller = field
                presenterField = nested
            }
        }
        if (controller == null || presenterField == null) throw NoSuchFieldException("Presenter path")

        val targets = LinkedHashSet<Method>()
        for (entry in calls(dispatch)) {
            val parts = entry.split("#", limit = 2)
            if (parts.size != 2 || parts[1] != "<init>") continue
            val request = Hooks.findClass(parts[0], loader) ?: continue
            val requestShape = Reflect.constructors(request).any { ctor ->
                ctor.parameterTypes.contentEquals(arrayOf(List::class.java, dispatch.parameterTypes[1]))
            }
            if (!requestShape) continue
            for (target in resolve(loader, Discovery.invokedBy(request.name, "<init>"))) {
                if (target.declaringClass == translation && !Modifier.isStatic(target.modifiers) &&
                    target.returnType == String::class.java && target.parameterCount == 0
                ) {
                    targets.add(target)
                }
            }
        }
        val target = only(targets, "Native target language getter")
        val app = setting.getMethod("getAppLanguage")
        if (app.returnType != String::class.java) throw NoSuchMethodException("App language")
        val services = required("com.ss.android.ugc.aweme.framework.services.ServiceManager", loader)
        val manager = services.getMethod("get").invoke(null)
        val service = services.getMethod("getService", Class::class.java)
        val translationService = service.invoke(manager, translation)
        val settingService = service.invoke(manager, setting)
        if (!translation.isInstance(translationService) || !setting.isInstance(settingService)) {
            throw IllegalStateException("Language services missing")
        }
        return Anchors(
            bind, attach, action, reset, controller, presenterField, model,
            cell.getField("itemView"), comment.getMethod("getCid"), comment.getMethod("getCommentLanguage"),
            comment.getMethod("isTranslated"), comment.getMethod("isCommentTranslatable"),
            target, app, translationService!!, settingService!!,
        )
    }

    @Throws(ClassNotFoundException::class)
    private fun required(name: String, loader: ClassLoader): Class<*> =
        Hooks.findClass(name, loader) ?: throw ClassNotFoundException(name)

    private fun uniqueField(type: Class<*>, fieldType: Class<*>): Field? {
        var result: Field? = null
        for (field in Reflect.fields(type)) {
            if (Modifier.isStatic(field.modifiers) || field.type != fieldType) continue
            if (result != null) return null
            result = field
        }
        return result
    }

    private fun signature(method: Method, isStatic: Boolean, result: Class<*>, vararg params: Class<*>): Boolean =
        Modifier.isStatic(method.modifiers) == isStatic && !Modifier.isAbstract(method.modifiers) &&
            method.returnType == result && method.parameterTypes.contentEquals(params)

    private fun calls(method: Method): List<String> = Discovery.invokedBy(method.declaringClass.name, method.name)

    private fun resolve(loader: ClassLoader, entries: Iterable<String>): Set<Method> {
        val result = LinkedHashSet<Method>()
        for (entry in entries) {
            val parts = entry.split("#", limit = 2)
            if (parts.size != 2 || parts[1].startsWith("<")) continue
            val type = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(type)) {
                if (method.name == parts[1]) result.add(method)
            }
        }
        return result
    }

    @Throws(NoSuchMethodException::class)
    private fun only(methods: Set<Method>, label: String): Method {
        if (methods.size != 1) throw NoSuchMethodException("$label: ${methods.size}")
        return methods.iterator().next()
    }

    private fun fail(message: String, error: Throwable) {
        ready = false
        if (Looper.myLooper() == Looper.getMainLooper()) PENDING.clear()
        if (FAILED.compareAndSet(false, true)) {
            try {
                RuntimeLog.log("comment auto-translate unavailable: $message (${error.javaClass.simpleName})")
            } catch (_: Throwable) {
            }
        }
    }

    private class Exclusions(val input: String) {
        val values: Set<String> = CommentTranslatePolicy.exclusions(input)
    }

    private class Pending(
        cell: Any,
        comment: Any,
        view: View,
        val target: String,
        val generation: Long,
        val due: Long,
    ) {
        val cell = WeakReference(cell)
        val comment = WeakReference(comment)
        val view = WeakReference(view)
    }

    private class Anchors(
        val bind: Method,
        val attach: Method,
        val translate: Method,
        val reset: Method,
        val controller: Field,
        val presenterField: Field,
        val presenterComment: Field,
        val itemView: Field,
        val cid: Method,
        val language: Method,
        val translated: Method,
        val translatable: Method,
        val target: Method,
        val appLanguage: Method,
        val translationService: Any,
        val settingService: Any,
    ) {
        init {
            if (!signature(cid, false, String::class.java) ||
                !signature(language, false, String::class.java) ||
                !signature(translated, false, Boolean::class.javaPrimitiveType!!) ||
                !signature(translatable, false, Boolean::class.javaObjectType) ||
                itemView.type != View::class.java
            ) {
                throw IllegalStateException("Comment model or item view signature changed")
            }
            listOf(bind, attach, translate, reset, cid, language, translated, translatable, target, appLanguage)
                .forEach { it.isAccessible = true }
            listOf(controller, presenterField, presenterComment, itemView)
                .forEach { it.isAccessible = true }
        }

        @Throws(IllegalAccessException::class)
        fun presenter(cell: Any): Any? {
            val holder = controller.get(cell) ?: return null
            val value = presenterField.get(holder)
            return if (translate.declaringClass.isInstance(value)) value else null
        }

        @Throws(Throwable::class)
        fun targetLanguage(): String = target.invoke(translationService) as String
    }
}
