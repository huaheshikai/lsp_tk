package com.eigenlux.roamer.feed

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.TextUtils
import android.view.View
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.privacy.BioLinks
import com.eigenlux.roamer.privacy.ExternalLinks
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** Long-press @username or bio on a profile to copy @username, User ID or bio text (#23). */
object ProfileCopy {
    private const val BIO_COMPONENT =
        "com.ss.android.ugc.profile.platform.business.header.business.bio.business.signature.base.ProfileHeaderBaseSignatureComponent"
    private const val ATTACHED_NAME = "com.golda.patchertiktok.profileCopyName"
    private const val ATTACHED_BIO = "com.golda.patchertiktok.profileCopyBio"
    private val BIO_TEXTS: MutableMap<View, String> = Collections.synchronizedMap(WeakHashMap())

    @JvmStatic
    fun install(loader: ClassLoader) {
        val bio = Hooks.findClass(BIO_COMPONENT, loader)
        if (bio == null) {
            RuntimeLog.log("profile copy: bio component not found")
            return
        }
        val textField = findTextField(bio)
        if (textField == null) {
            RuntimeLog.log("profile copy: bio text view field not found")
            return
        }
        textField.isAccessible = true
        var hooks = 0
        for (method in Reflect.methods(bio)) {
            if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) continue
            if (method.parameterCount > 3) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.COPY_PROFILE) && !Prefs.on(Prefs.BIO_LINKS)) return
                    try {
                        val view = textField.get(call.thisObject) as? TextView ?: return
                        attachBio(view, null)
                    } catch (_: Throwable) {
                    }
                }
            })
            hooks++
        }
        RuntimeLog.log("profile copy: bio hooks=$hooks")
    }

    @JvmStatic
    fun attachName(name: TextView?, user: Any?) {
        if (name == null || user == null) return
        if (!Prefs.on(Prefs.COPY_PROFILE)) {
            if (Hooks.getExtra(name, ATTACHED_NAME) == true) {
                Hooks.setExtra(name, ATTACHED_NAME, null)
                name.setOnLongClickListener(null)
            }
            return
        }
        val handle = stringOf(Reflect.call(user, "getUniqueId"))
        val uid = stringOf(Reflect.call(user, "getUid"))
        val bio = stringOf(Reflect.call(user, "getSignature"))
        if (handle.isEmpty() && uid.isEmpty() && bio.isEmpty()) return
        Hooks.setExtra(name, ATTACHED_NAME, true)
        name.isLongClickable = true
        name.setOnLongClickListener { v ->
            if (!Prefs.on(Prefs.COPY_PROFILE)) return@setOnLongClickListener false
            try {
                val menu = PopupMenu(v.context, v)
                if (handle.isNotEmpty()) menu.menu.add(0, 1, 1, I18n.get(I18n.S.COPY_HANDLE))
                if (uid.isNotEmpty()) menu.menu.add(0, 2, 2, I18n.get(I18n.S.COPY_UID))
                if (bio.isNotEmpty()) menu.menu.add(0, 3, 3, I18n.get(I18n.S.COPY_BIO))
                if (menu.menu.size() == 0) return@setOnLongClickListener false
                menu.setOnMenuItemClickListener { item ->
                    when (item.itemId) {
                        1 -> copy(v.context, "handle", "@$handle", I18n.get(I18n.S.COPIED_HANDLE))
                        2 -> copy(v.context, "uid", uid, I18n.get(I18n.S.COPIED_UID))
                        3 -> copy(v.context, "bio", bio, I18n.get(I18n.S.COPIED_BIO))
                    }
                    true
                }
                menu.show()
                true
            } catch (error: Throwable) {
                Safe.log("profile copy", error)
                false
            }
        }
    }

    @JvmStatic
    fun attachBio(bioView: TextView?, explicit: String?) {
        if (bioView == null) return
        if (!explicit.isNullOrBlank()) BIO_TEXTS[bioView] = explicit.trim()
        if (Hooks.getExtra(bioView, ATTACHED_BIO) == true) return
        Hooks.setExtra(bioView, ATTACHED_BIO, true)
        bioView.isLongClickable = true
        bioView.setOnLongClickListener { v ->
            val copyEnabled = Prefs.on(Prefs.COPY_PROFILE)
            if (!copyEnabled && !Prefs.on(Prefs.BIO_LINKS)) return@setOnLongClickListener false
            var text = BIO_TEXTS[v]
            if (text.isNullOrEmpty()) {
                text = (v as TextView).text?.toString()?.trim().orEmpty()
            }
            if (text.isEmpty()) return@setOnLongClickListener false
            if (Prefs.on(Prefs.BIO_LINKS)) {
                try {
                    val menu = linkMenu(v as TextView, text)
                    if (menu != null) {
                        menu.show()
                        return@setOnLongClickListener true
                    }
                } catch (_: RuntimeException) {
                } catch (_: LinkageError) {
                }
            }
            if (!copyEnabled) return@setOnLongClickListener false
            copy(v.context, "bio", text, I18n.get(I18n.S.COPIED_BIO))
            true
        }
    }

    @JvmStatic
    fun linkMenu(anchor: TextView, body: String): PopupMenu? {
        if (!Prefs.on(Prefs.BIO_LINKS)) return null
        val links = BioLinks.find(body)
        if (links.isEmpty()) return null
        val context = anchor.context
        val shown = anchor.text?.toString().orEmpty()
        val menu = PopupMenu(context, anchor)
        menu.menu.add(0, 1, 0, I18n.get(I18n.S.COPY_BIO))
        val hosts = Array(links.size) { i -> BioLinks.label(links[i]).orEmpty() }
        val counts = HashMap<String, Int>()
        for (h in hosts) counts[h] = (counts[h] ?: 0) + 1
        for (i in links.indices) {
            val host = if ((counts[hosts[i]] ?: 0) > 1) links[i] else hosts[i]
            val label = String.format(I18n.labelLocale(), I18n.get(I18n.S.OPEN_BIO_LINK), host)
            menu.menu.add(0, 2 + i, 1 + i, label)
        }
        menu.setOnMenuItemClickListener { item ->
            if (!Prefs.on(Prefs.BIO_LINKS) || !TextUtils.equals(shown, anchor.text)) return@setOnMenuItemClickListener false
            val id = item.itemId
            if (id == 1) {
                copy(context, "bio", body, I18n.get(I18n.S.COPIED_BIO))
            } else if (id >= 2 && id - 2 < links.size) {
                if (!ExternalLinks.openBrowser(context, links[id - 2])) {
                    Toast.makeText(context, I18n.get(I18n.S.BROWSER_FAILED), Toast.LENGTH_SHORT).show()
                }
            } else {
                return@setOnMenuItemClickListener false
            }
            true
        }
        return menu
    }

    private fun findTextField(type: Class<*>): Field? {
        var current: Class<*>? = type
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (!Modifier.isStatic(field.modifiers) && TextView::class.java.isAssignableFrom(field.type)) {
                    return field
                }
            }
            current = current.superclass
        }
        return null
    }

    private fun stringOf(value: Any?): String = (value as? String)?.trim().orEmpty()

    private fun copy(context: Context, label: String, text: String, notice: String) {
        try {
            val board = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            board.setPrimaryClip(ClipData.newPlainText(label, text))
            Toast.makeText(context, notice, Toast.LENGTH_SHORT).show()
        } catch (error: Throwable) {
            Safe.log("profile copy", error)
        }
    }
}
