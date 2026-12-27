package com.eigenlux.roamer.feed

import android.graphics.Rect
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Reflect
import com.golda.patchertiktok.RegionCard
import com.golda.patchertiktok.RegionFlag
import java.lang.ref.WeakReference

/** Date-less feed layouts (#21). Only remove text that we marked ourselves. */
object FeedAuthorLabel {
    private const val LAST = "com.golda.patchertiktok.feedAuthorLabel"
    private val SUFFIX = Any()

    @JvmStatic
    fun originalEnd(text: CharSequence): Int {
        if (text is Spanned) {
            val start = text.getSpanStart(SUFFIX)
            if (start >= 0 && text.getSpanEnd(SUFFIX) == text.length) return start
        }
        return text.length
    }

    @JvmStatic
    fun matches(text: CharSequence, begin: Int, end: Int, value: String?): Boolean {
        if (value.isNullOrEmpty()) return false
        var start = begin
        if (start < end && text[start] == '@' && end - start == value.length + 1) start++
        return end - start == value.length && TextUtils.regionMatches(text, start, value, 0, value.length)
    }

    private fun find(view: View, name: String?, handle: String?): TextView? {
        if (view.visibility != View.VISIBLE || view.alpha == 0f) return null
        if (view is TextView) {
            val text = view.text
            if (TextUtils.isEmpty(text)) return null
            var start = 0
            var end = originalEnd(text)
            while (start < end && text[start].isWhitespace()) start++
            while (end > start && text[end - 1].isWhitespace()) end--
            if (!matches(text, start, end, name) && !matches(text, start, end, handle)) return null
            return if (view.getGlobalVisibleRect(Rect())) view else null
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val found = find(view.getChildAt(i), name, handle)
                if (found != null) return found
            }
        }
        return null
    }

    private fun alreadyShown(name: TextView, date: String?, flag: String?): Boolean {
        val line = name.parent as? ViewGroup ?: return false
        for (i in 0 until line.childCount) {
            val other = line.getChildAt(i)
            if (other === name || other !is TextView || other.visibility != View.VISIBLE || other.alpha == 0f) continue
            val value = other.text.toString()
            val prefix = FeedDate.prefix(value) ?: continue
            if (date != null && RegionFlag.without(value) == prefix + date) return true
            if (flag != null && value.endsWith(" $flag")) return true
        }
        return false
    }

    @JvmStatic
    fun show(feed: View, author: Any?, post: Any?, code: String?, date: String?) {
        val flag = RegionFlag.of(code)
        var name: TextView? = null
        if (author != null && (flag != null || date != null)) {
            val nickname = (Reflect.call(author, "getNickname") as? String)?.trim()
            val handle = (Reflect.call(author, "getUniqueId") as? String)?.trim()
            if (!nickname.isNullOrEmpty() || !handle.isNullOrEmpty()) name = find(feed, nickname, handle)
        }
        if (name != null && alreadyShown(name, date, flag)) name = null
        val prev = previous(feed)
        if (prev !== name) {
            if (prev != null) remove(prev)
            Hooks.setExtra(feed, LAST, name?.let { WeakReference(it) })
        }
        if (name == null) return
        if (flag != null) RegionCard.attach(name, code, author, post, null)
        else RegionCard.clear(name)
        val text = name.text
        val end = originalEnd(text)
        val extra = (if (date != null) " · $date" else "") + (if (flag != null) " $flag" else "")
        if (end + extra.length == text.length && TextUtils.regionMatches(text, end, extra, 0, extra.length)) return
        name.text = withSuffix(text, end, extra)
    }

    @JvmStatic
    fun withSuffix(text: CharSequence, end: Int, suffix: String): SpannableStringBuilder {
        val result = original(text, end)
        if (suffix.isNotEmpty()) {
            result.append(suffix)
            markSuffix(result, end)
        }
        return result
    }

    @JvmStatic
    fun markSuffix(result: SpannableStringBuilder, start: Int) {
        if (start < result.length) result.setSpan(SUFFIX, start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    @JvmStatic
    fun original(text: CharSequence, end: Int): SpannableStringBuilder {
        val base = SpannableStringBuilder(text, 0, end)
        base.removeSpan(SUFFIX)
        return base
    }

    private fun previous(feed: View): TextView? =
        (Hooks.getExtra(feed, LAST) as? WeakReference<*>)?.get() as? TextView

    private fun remove(label: TextView) {
        val text = label.text
        val end = originalEnd(text)
        if (end < text.length) label.text = original(text, end)
        RegionCard.clear(label)
    }

    @JvmStatic
    fun clear(feed: View) {
        val prev = previous(feed) ?: return
        remove(prev)
        Hooks.setExtra(feed, LAST, null)
    }
}
