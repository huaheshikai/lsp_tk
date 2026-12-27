package com.eigenlux.roamer.ui

import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.RuntimeLog

/**
 * Smaller interface switches.
 */
object InterfaceTweaks {
    private const val INBOX_STORIES = "com.ss.android.ugc.aweme.inbox.skylight.InboxSkylightWidgetV2Injector"
    private const val INBOX_SUGGESTED = "com.ss.android.ugc.aweme.relation.recuser.inbox.RecommendUserWidgetV2Injector"
    private const val LOGIN_WALL = "com.ss.android.ugc.aweme.services.MandatoryLoginService"

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val stories = Hooks.findClass(INBOX_STORIES, loader)
        if (stories == null) {
            RuntimeLog.log("inbox stories switch unavailable")
        } else {
            Hooks.hookAll(stories, "enable", object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    if (Prefs.on(Prefs.HIDE_INBOX_STORIES)) param.setResult(false)
                }
            })
        }
        val suggested = Hooks.findClass(INBOX_SUGGESTED, loader)
        if (suggested == null) {
            RuntimeLog.log("inbox suggestions switch unavailable")
        } else {
            Hooks.hookAll(suggested, "enable", object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    if (Prefs.on(Prefs.HIDE_INBOX_SUGGESTED)) param.setResult(false)
                }
            })
        }
        val login = Hooks.findClass(LOGIN_WALL, loader)
        if (login == null) {
            RuntimeLog.log("login wall switch unavailable")
            return
        }
        val never = object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (Prefs.on(Prefs.NO_LOGIN_WALL) && param.getResult() is Boolean) param.setResult(false)
            }
        }
        Hooks.hookAll(login, "enableForcedLogin", never)
        Hooks.hookAll(login, "shouldShowForcedLogin", never)
    }
}
