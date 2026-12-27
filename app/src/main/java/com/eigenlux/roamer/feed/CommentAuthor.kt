package com.eigenlux.roamer.feed

import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.RegionCard
import com.golda.patchertiktok.RegionFlag
import com.golda.patchertiktok.Views
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Who wrote a comment: country flag and @handle after the name in the comment row. */
object CommentAuthor {
    private const val CELL = "com.ss.android.ugc.aweme.commentv2.commentlist.powercell.BaseCommentCell"
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private const val POWER_CELL = "com.bytedance.ies.powerlist.PowerCell"
    private const val BIND = "com.golda.patchertiktok.commentAuthorBind"
    private const val NAME = "com.golda.patchertiktok.commentAuthorName"

    private val COMMENTS = ArrayList<Method>()
    private var itemView: Field? = null

    @JvmStatic
    fun install(loader: ClassLoader) {
        val cell = Hooks.findClass(CELL, loader)
        val comment = Hooks.findClass(COMMENT, loader)
        if (cell == null || comment == null) {
            RuntimeLog.log("comment author unavailable: comment cell not found")
            return
        }
        for (method in Reflect.methods(cell)) {
            if (method.returnType == comment && method.parameterCount == 0 && !Modifier.isStatic(method.modifiers)) {
                method.isAccessible = true
                COMMENTS.add(method)
            }
        }
        itemView = Reflect.field(cell, "itemView")
        var binds = 0
        for (method in Reflect.methods(cell)) {
            if (Modifier.isStatic(method.modifiers) || Modifier.isAbstract(method.modifiers) ||
                method.returnType != Void.TYPE || method.parameterCount != 1
            ) {
                continue
            }
            val calls = Discovery.invokedBy(cell.name, method.name)
            if (!calls.contains("$POWER_CELL#onBindItemView") || !calls.contains("$COMMENT#getCommentLanguage")) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (Prefs.on(Prefs.AUTHOR_REGION) || Prefs.on(Prefs.COMMENT_HANDLE)) bound(call.thisObject)
                }
            })
            binds++
        }
        RuntimeLog.log("comment author: binds=$binds comment getters=${COMMENTS.size}")
    }

    private fun bound(cell: Any?) {
        if (cell == null) return
        val row = try {
            itemView?.get(cell)
        } catch (_: IllegalAccessException) {
            null
        }
        val view = row as? ViewGroup ?: return
        val binding = Any()
        Hooks.setExtra(view, BIND, binding)
        val comment = comment(cell)
        val user = Reflect.call(comment, "getUser")
        val nickname = Reflect.call(user, "getNickname") as? String
        if (nickname.isNullOrEmpty()) {
            rememberName(view, null)
            return
        }
        val code = if (Prefs.on(Prefs.AUTHOR_REGION)) region(user) else null
        val flag = RegionFlag.of(code)
        val handle = if (Prefs.on(Prefs.COMMENT_HANDLE)) Reflect.call(user, "getUniqueId") else null
        val at = if (handle is String && handle.isNotEmpty() && handle != nickname) "@$handle" else null
        if (flag == null && at == null) {
            rememberName(view, null)
            return
        }
        view.post(Safe.run("comment author") {
            if (Hooks.getExtra(view, BIND) !== binding) return@run
            val name = nameLabel(view, nickname)
            rememberName(view, name)
            if (name == null) return@run
            if (flag != null) RegionCard.attach(name, code, user, null, comment)
            else RegionCard.clear(name)
            mark(name, at, flag)
        })
    }

    private fun comment(cell: Any): Any? {
        for (method in COMMENTS) {
            try {
                val value = method.invoke(cell)
                if (value != null) return value
            } catch (_: ReflectiveOperationException) {
            } catch (_: RuntimeException) {
            }
        }
        return null
    }

    private fun rememberName(row: ViewGroup, name: TextView?) {
        val old = (Hooks.getExtra(row, NAME) as? WeakReference<*>)?.get() as? TextView
        if (old === name) return
        if (old != null) {
            RegionCard.clear(old)
            mark(old, null, null)
        }
        Hooks.setExtra(row, NAME, name?.let { WeakReference(it) })
    }

    private fun nameLabel(group: ViewGroup, nickname: String): TextView? {
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index)
            if (child is TextView) {
                val text = child.text ?: continue
                var end = FeedAuthorLabel.originalEnd(text)
                while (end > 0 && (text[end - 1].isWhitespace() || text[end - 1] == '\ufffc')) end--
                if (FeedAuthorLabel.matches(text, 0, end, nickname)) return child
            } else if (child is ViewGroup) {
                if (Views.isRecycler(child)) continue
                val found = nameLabel(child, nickname)
                if (found != null) return found
            }
        }
        return null
    }

    private fun mark(name: TextView, handle: String?, flag: String?) {
        val text = name.text ?: return
        val end = FeedAuthorLabel.originalEnd(text)
        if (end == text.length && handle == null && flag == null) return
        val result: SpannableStringBuilder = FeedAuthorLabel.original(text, end)
        if (handle != null) {
            val start = result.length
            result.append(' ').append(handle)
            result.setSpan(
                ForegroundColorSpan((name.currentTextColor and 0x00FFFFFF) or 0x99000000.toInt()),
                start,
                result.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            result.setSpan(RelativeSizeSpan(0.9f), start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (flag != null) result.append(' ').append(flag)
        if (result.toString() == text.toString()) return
        FeedAuthorLabel.markSuffix(result, end)
        name.text = result
    }

    private fun region(user: Any?): String? {
        val code = AuthorRegion.userRegion(user)
        if (code != null) return code
        val handle = Reflect.call(user, "getUniqueId") as? String
        return AuthorRegion.seen(handle)
    }
}
