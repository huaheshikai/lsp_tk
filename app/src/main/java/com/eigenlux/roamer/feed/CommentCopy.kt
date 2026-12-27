package com.eigenlux.roamer.feed

import android.content.ClipData
import android.content.ClipboardManager
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.privacy.CleanLinks
import java.util.ArrayDeque
import java.util.regex.Pattern

/** Strips the author prefix when TikTok copies a comment. */
object CommentCopy {
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private val AUTHOR_SEPARATOR = Pattern.compile("(?:[:：][ \\t]*(?:\\r?\\n)?|\\r?\\n)")
    private val RECENT = ArrayDeque<Text>()

    @JvmStatic
    fun install(loader: ClassLoader) {
        val comment = Hooks.findClass(COMMENT, loader)
        val getter = comment?.let { Reflect.method(it, "getText") }
        if (getter == null || getter.returnType != String::class.java) {
            RuntimeLog.log("comment copy unavailable: comment model not found")
            return
        }
        Hooks.hook(getter, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.COPY_COMMENT_TEXT)) return
                val result = call.getResult() as? String ?: return
                remember(result, call.thisObject)
            }
        })
        val clipboard = Hooks.hookAll(ClipboardManager::class.java, "setPrimaryClip", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.COPY_COMMENT_TEXT) || call.args.isEmpty()) return
                val clip = call.args[0] as? ClipData ?: return
                if (clip.itemCount != 1) return
                val item = clip.getItemAt(0)
                if (item.text == null || item.uri != null || item.intent != null) return
                val copied = item.text.toString()
                val text = clean(copied)
                if (copied != text) call.args[0] = ClipData(clip.description, ClipData.Item(text))
            }
        })
        RuntimeLog.log("comment copy: clipboard=$clipboard")
    }

    private fun remember(body: String, comment: Any?) {
        synchronized(RECENT) {
            val first = RECENT.peekFirst()
            if (first != null && first.body == body) return
        }
        val user = Reflect.call(comment, "getUser")
        val text = Text(body, Reflect.call(user, "getNickname") as? String, Reflect.call(user, "getUniqueId") as? String)
        synchronized(RECENT) {
            RECENT.removeIf { it.body == body }
            RECENT.addFirst(text)
            if (RECENT.size > 64) RECENT.removeLast()
        }
    }

    private fun clean(copied: String): String {
        val links = Prefs.on(Prefs.CLEAN_LINKS)
        synchronized(RECENT) {
            for (text in RECENT) {
                if (copied == text.body) return copied
            }
            for (text in RECENT) {
                val body = if (links) CleanLinks.cleanText(text.body) else text.body
                for (author in arrayOf(text.nickname, text.handle)) {
                    if (copied != textOnly(copied, text.body, author) || copied != textOnly(copied, body, author)) {
                        return body
                    }
                }
            }
        }
        return copied
    }

    @JvmStatic
    fun textOnly(copied: String?, body: String?, author: String?): String? {
        if (copied == null || body.isNullOrEmpty() || copied == body || !copied.endsWith(body) || author == null) {
            return copied
        }
        val name = author.trim()
        if (name.isEmpty()) return copied
        val head = copied.substring(0, copied.length - body.length)
        val atName = if (name.startsWith("@")) name else "@$name"
        for (prefix in arrayOf(name, atName)) {
            if (head.startsWith(prefix) && AUTHOR_SEPARATOR.matcher(head.substring(prefix.length)).matches()) {
                return body
            }
        }
        return copied
    }

    private class Text(val body: String, val nickname: String?, val handle: String?)
}
