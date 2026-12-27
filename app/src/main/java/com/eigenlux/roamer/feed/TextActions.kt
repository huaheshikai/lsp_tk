package com.eigenlux.roamer.feed

import android.app.Activity
import android.graphics.Rect
import android.text.TextUtils
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.privacy.BioLinks
import com.eigenlux.roamer.privacy.ExternalLinks
import com.eigenlux.roamer.media.DownloadSheet
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.RegionCard
import com.golda.patchertiktok.Views
import java.lang.ref.WeakReference
import java.util.ArrayDeque

/** Only invoked for an item the user held. Nothing is fetched, opened or copied on detection. */
object TextActions {
    class Choice(
        @JvmField val body: String,
        message: Boolean,
    ) {
        @JvmField
        val links: List<String> = BioLinks.find(body)

        @JvmField
        val title: S = if (message) S.MESSAGE_LINKS else if (links.isEmpty()) S.SELECT_TEXT else S.TEXT_AND_LINKS

        fun show(activity: Activity?) {
            val message = title == S.MESSAGE_LINKS
            val setting = if (message) Prefs.MESSAGE_LINKS else Prefs.COMMENT_ACTIONS
            if (activity == null || activity.isFinishing || activity.isDestroyed || !Prefs.on(setting)) return
            val rows = ArrayList<DownloadSheet.Row>()
            for (url in links) {
                val domain = BioLinks.label(url) ?: return
                val open = String.format(I18n.labelLocale(), I18n.get(S.OPEN_BIO_LINK), domain)
                val row = DownloadSheet.Row(open, url, Glyph.Kind.GLOBE, 0, false)
                row.arrow = false
                rows.add(row)
            }
            if (!message) {
                val copy = DownloadSheet.Row(I18n.get(S.COPY_TEXT), null, Glyph.Kind.TEXT, 0, false)
                copy.arrow = false
                rows.add(copy)
            }
            if (rows.isEmpty()) return
            DownloadSheet.showText(activity, I18n.get(title), if (message) null else body, rows) { which ->
                if (!Prefs.on(setting) || activity.isDestroyed || activity.isFinishing) return@showText
                if (!message && which == links.size) {
                    RegionCard.copy(activity, body)
                } else if (which in links.indices && !ExternalLinks.openBrowser(activity, links[which])) {
                    Toast.makeText(activity, I18n.get(S.BROWSER_FAILED), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    @JvmStatic
    fun comment(model: Any?): Choice? {
        if (!Prefs.on(Prefs.COMMENT_ACTIONS)) return null
        val body = Reflect.call(model, "getText") as? String ?: return null
        if (body.length > 8192 || body.trim().isEmpty()) return null
        return Choice(body, false)
    }

    class Message(
        view: TextView,
        @JvmField val choice: Choice,
    ) {
        @JvmField
        val target = WeakReference(view)

        fun current(): Boolean {
            val view = target.get() ?: return false
            return Prefs.on(Prefs.MESSAGE_LINKS) && view.isShown &&
                view.getGlobalVisibleRect(Rect()) && TextUtils.equals(choice.body, view.text)
        }
    }

    @JvmStatic
    fun message(bubble: View?): Message? {
        if (!Prefs.on(Prefs.MESSAGE_LINKS) || bubble == null || !bubble.isShown) return null
        val pending = ArrayDeque<View>()
        pending.add(bubble)
        var match: Message? = null
        var visited = 0
        while (pending.isNotEmpty()) {
            val view = pending.removeFirst()
            if (++visited > 48 || Views.isRecycler(view)) return null
            if (view.visibility != View.VISIBLE || view.alpha == 0f || view is EditText) continue
            if (view is ViewGroup) {
                if (view.childCount + pending.size + visited > 48) return null
                for (i in 0 until view.childCount) pending.addLast(view.getChildAt(i))
            } else if (view is TextView) {
                val shown = view.text
                if (shown.isNullOrEmpty() || shown.length > 8192 ||
                    TextUtils.indexOf(shown, '.') < 0 ||
                    view.transformationMethod is PasswordTransformationMethod ||
                    !view.getGlobalVisibleRect(Rect())
                ) {
                    continue
                }
                val layout = view.layout
                if (layout == null || layout.lineCount == 0 ||
                    layout.getEllipsisCount(layout.lineCount - 1) != 0
                ) {
                    continue
                }
                val choice = Choice(shown.toString(), true)
                if (choice.links.isEmpty()) continue
                if (match != null) return null
                match = Message(view, choice)
            }
        }
        return match
    }
}
