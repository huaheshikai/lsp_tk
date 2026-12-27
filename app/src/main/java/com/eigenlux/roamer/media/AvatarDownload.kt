package com.eigenlux.roamer.media

import android.app.Activity
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Modifier

/**
 * Saves a profile photo. Tapping someone's avatar opens TikTok's enlarged photo screen; holding the
 * photo there saves the largest size TikTok supplies (larger, then medium, then thumb), not the
 * scaled circle on screen. A tap still closes the screen as before.
 */
object AvatarDownload {
    private const val SCREEN = "com.ss.android.ugc.profile.business.ur.enlarge.EnlargeAvatarActivity"
    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val AVATAR_VIEW = "com.ss.android.ugc.aweme.avatar.AvatarComponentView"

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val screen = Hooks.findClass(SCREEN, loader)
        val user = Hooks.findClass(USER, loader)
        if (screen == null || user == null) {
            RuntimeLog.log("avatar download unavailable: enlarged photo screen not found")
            return
        }
        val avatarView = Hooks.findClass(AVATAR_VIEW, loader)
        Hooks.findAndHook(screen, "onCreate", Bundle::class.java, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (!Prefs.on(Prefs.AVATAR_DOWNLOAD)) return
                val activity = param.thisObject as Activity
                // The photo view is bound once the screen is laid out.
                activity.window.decorView.post(Safe.run("avatar download") { attach(activity, user, avatarView) })
            }
        })
    }

    private fun attach(activity: Activity, user: Class<*>, avatarView: Class<*>?) {
        var owner = fieldOf(activity, user)
        if (owner == null) owner = activity.intent.getSerializableExtra("user_key")
        val photo = if (avatarView == null) null else fieldOf(activity, avatarView) as? View
        if (owner == null || photo == null) return
        val person = owner
        val save = View.OnLongClickListener { view ->
            try {
                saveAvatar(activity, person, view)
            } catch (error: Throwable) {
                Safe.log("avatar download", error)
                false
            }
        }
        // The picture inside the avatar view takes the touches, so every level of it listens.
        listen(photo, save, 0)
    }

    private fun saveAvatar(activity: Activity, person: Any, view: View): Boolean {
        var item: DownloadModels.Item? = null
        for (getter in arrayOf("getAvatarLarger", "getAvatarMedium", "getAvatarThumb")) {
            item = DownloadModels.picture(Reflect.call(person, getter))
            if (item != null) break
        }
        if (item == null) return false
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        val id = Reflect.call(person, "getUid")
        val info = DownloadName.Info(
            DownloadsPlus.text(Reflect.call(person, "getUniqueId")),
            DownloadsPlus.text(Reflect.call(person, "getNickname")),
            "avatar_$id",
            0
        )
        DownloadsPlus.save(activity, info, listOf(item))
        return true
    }

    private fun listen(view: View, save: View.OnLongClickListener, depth: Int) {
        view.setOnLongClickListener(save)
        if (depth >= 3 || view !is ViewGroup) return
        for (i in 0 until view.childCount) listen(view.getChildAt(i), save, depth + 1)
    }

    /** The single instance field of [type] on the screen; null when there is none or several. */
    private fun fieldOf(target: Any, type: Class<*>): Any? {
        var found: Any? = null
        var owner: Class<*>? = target.javaClass
        while (owner != null && owner != Activity::class.java) {
            for (field in Reflect.fields(owner)) {
                if (Modifier.isStatic(field.modifiers) || !type.isAssignableFrom(field.type)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(target) ?: continue
                    if (found != null && found !== value) return null
                    found = value
                } catch (_: Throwable) {
                    // Next field.
                }
            }
            owner = owner.superclass
        }
        return found
    }
}
