package com.eigenlux.roamer.media

import android.app.Activity
import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs

/** Download permissions, watermark-free saving and screenshots. */
object Downloads {
    private const val ACL = "com.ss.android.ugc.aweme.feed.model.ACLCommonShare"

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val acl = Hooks.findClass(ACL, loader)
        if (acl != null) {
            // code 0 = allowed, show type 2 = show the download button.
            override(acl, "getCode", Prefs.DOWNLOAD_ANY, 0)
            override(acl, "getShowType", Prefs.DOWNLOAD_ANY, 2)
            override(acl, "getTranscode", Prefs.NO_WATERMARK, 1)
        }
        installScreenshots()
    }

    private fun override(type: Class<*>, method: String, key: String, value: Int) {
        Hooks.hookAll(type, method, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (Prefs.on(key)) param.setResult(value)
            }
        })
    }

    private fun installScreenshots() {
        Hooks.findAndHook(Window::class.java, "setFlags", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (!Prefs.on(Prefs.SCREENSHOTS)) return
                param.args[0] = (param.args[0] as Int) and WindowManager.LayoutParams.FLAG_SECURE.inv()
            }
        })
        Hooks.findAndHook(SurfaceView::class.java, "setSecure", Boolean::class.javaPrimitiveType, object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (Prefs.on(Prefs.SCREENSHOTS)) param.args[0] = false
            }
        })
        // Dialogs, popups and pages that pass whole window parameters instead of single flags.
        val parameters = object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (!Prefs.on(Prefs.SCREENSHOTS)) return
                for (arg in param.args) {
                    if (arg is WindowManager.LayoutParams) {
                        arg.flags = arg.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    }
                }
            }
        }
        Hooks.hookAll(Window::class.java, "setAttributes", parameters)
        val global = Hooks.findClass("android.view.WindowManagerGlobal", Downloads::class.java.classLoader)
        if (global != null) {
            Hooks.hookAll(global, "addView", parameters)
            Hooks.hookAll(global, "updateViewLayout", parameters)
        }
        // Screens that blank themselves in the recent apps.
        Hooks.hookAll(Activity::class.java, "setRecentsScreenshotEnabled", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (Prefs.on(Prefs.SCREENSHOTS)) param.args[0] = true
            }
        })
    }
}
