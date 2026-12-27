package com.eigenlux.roamer.feed

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.media.DownloadModels
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicBoolean

/** 48.x has a second, compact comment menu. Supply real host rows before it measures its list. */
object CompactCommentMenu {
    private const val FRAGMENT =
        "com.ss.android.ugc.aweme.comment.longpresspanel.ui.CommentGenreLongPressDialogFragment"
    private const val MARK = "com.golda.patchertiktok.compactComment"
    private const val FUNCTION = "kotlin.jvm.functions.Function0"

    @JvmStatic
    fun owns(dialog: Dialog): Boolean = Hooks.getExtra(dialog, MARK) != null

    @JvmStatic
    fun install(loader: ClassLoader, model: Class<*>) {
        val fragment = Hooks.findClass(FRAGMENT, loader) ?: return
        val bind = binding(fragment)
        val source = source(fragment, model)
        if (bind == null || source == null) return
        val hooked = Hooks.tryHook(bind, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.COMMENT_ACTIONS) && !Prefs.on(Prefs.COMMENT_MEDIA)) return
                val original = call.args[0] as? List<*> ?: return
                if (original.isEmpty() || original.size > 64 || original is Extended) return
                val host = Reflect.call(call.thisObject, "getActivity") as? Activity ?: return
                val dialog = Reflect.call(call.thisObject, "getDialog") as? Dialog ?: return
                Hooks.setExtra(dialog, MARK, true)
                val comment = source.read() ?: return
                if (host.isFinishing || host.isDestroyed) return
                val media = if (Prefs.on(Prefs.COMMENT_MEDIA)) CommentMedia.media(comment) else emptyList()
                val choice = TextActions.comment(comment)
                if (media.isEmpty() && choice == null) return
                val sticker = media.isNotEmpty() && Reflect.get(comment, "stickerStruct") != null
                call.args[0] = extend(original, host, dialog, source, comment, media, sticker, choice)
            }
        })
        if (hooked) RuntimeLog.log("compact comment menu: ready")
    }

    @JvmStatic
    fun binding(fragment: Class<*>): Method? {
        var found: Method? = null
        for (method in Reflect.methods(fragment)) {
            if (Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
                method.returnType != Void.TYPE || method.parameterCount != 1 ||
                method.parameterTypes[0] != List::class.java
            ) {
                continue
            }
            if (found != null) return null
            found = method
        }
        return found
    }

    class Source(
        @JvmField val context: Field,
        @JvmField val comment: Field,
    ) {
        fun read(): Any? = try {
            val current = context.get(null)
            if (current == null) null else comment.get(current)
        } catch (_: IllegalAccessException) {
            null
        } catch (_: RuntimeException) {
            null
        } catch (_: LinkageError) {
            null
        }
    }

    @JvmStatic
    fun source(fragment: Class<*>, model: Class<*>): Source? {
        var found: Source? = null
        for (outer in Reflect.fields(fragment)) {
            val type = outer.type
            if (!Modifier.isStatic(outer.modifiers) || type.isPrimitive || type.isInterface ||
                type.isArray || type.name.startsWith("java.")
            ) {
                continue
            }
            for (inner in Reflect.fields(type)) {
                if (Modifier.isStatic(inner.modifiers) || inner.type != model) continue
                if (found != null) return null
                outer.isAccessible = true
                inner.isAccessible = true
                found = Source(outer, inner)
            }
        }
        return found
    }

    @JvmStatic
    fun callback(
        dialog: Dialog,
        source: Source,
        comment: Any,
        consumed: AtomicBoolean,
        action: Runnable,
    ): Runnable = Safe.run("compact comment menu") {
        if (!dialog.isShowing || source.read() !== comment || !consumed.compareAndSet(false, true)) return@run
        try {
            action.run()
        } finally {
            dialog.dismiss()
        }
    }

    private class Extended(source: Collection<Any?>) : ArrayList<Any?>(source)

    @JvmStatic
    fun extend(
        original: List<*>,
        host: Activity,
        dialog: Dialog,
        source: Source,
        comment: Any,
        media: List<DownloadModels.Item>,
        sticker: Boolean,
        choice: TextActions.Choice?,
    ): List<*> {
        var position = -1
        var ctor: Constructor<*>? = null
        for (i in original.indices) {
            val row = original[i] ?: continue
            val match = constructor(row.javaClass) ?: continue
            if (ctor != null && ctor != match) return original
            if (ctor == null) {
                ctor = match
                position = i + 1
            }
        }
        val factory = ctor ?: return original
        val consumed = AtomicBoolean()
        val added = ArrayList<Any>(2)
        CommentMedia.actions(host, dialog, comment, media, sticker, choice) { title, icon, _, action ->
            val id = iconId(host, icon)
            if (id == 0) return@actions
            val built = create(factory, title, id, callback(dialog, source, comment, consumed, action))
            if (built != null) added.add(built)
        }
        if (added.isEmpty()) return original
        val copy = Extended(original)
        copy.addAll(position, added)
        return copy
    }

    @SuppressLint("DiscouragedApi")
    private fun iconId(host: Activity, icon: String): Int =
        host.resources.getIdentifier("icon_$icon", "raw", host.packageName)

    @JvmStatic
    fun constructor(type: Class<*>): Constructor<*>? {
        var found: Constructor<*>? = null
        for (ctor in Reflect.constructors(type)) {
            val p = ctor.parameterTypes
            if (p.size != 6 || p[0] != String::class.java || p[1] != Integer::class.java ||
                p[2] != String::class.java || p[3].name != FUNCTION || !p[3].isInterface ||
                p[4].isPrimitive || p[5] != Int::class.javaPrimitiveType
            ) {
                continue
            }
            if (found != null) return null
            found = ctor
        }
        return found
    }

    @JvmStatic
    fun create(ctor: Constructor<*>, title: String, icon: Int, action: Runnable): Any? = try {
        val function = ctor.parameterTypes[3]
        val click = Proxy.newProxyInstance(function.classLoader, arrayOf(function)) { proxy, method, args ->
            when {
                method.name == "invoke" && method.parameterCount == 0 -> {
                    action.run()
                    null
                }
                method.name == "equals" -> args != null && proxy === args[0]
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> "CommentAction"
                else -> null
            }
        }
        ctor.isAccessible = true
        ctor.newInstance("", icon, title, click, null, 1 or 16)
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: LinkageError) {
        null
    } catch (_: RuntimeException) {
        null
    }
}
