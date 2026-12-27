package com.eigenlux.roamer.core

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Whether any TikTok screen is shown. The module's once-a-second timers have nothing to do while
 * TikTok is put away, so they stop and start again from [listen]. Picture-in-picture counts
 * as shown. Used on the main thread only.
 */
object Foreground {
    private val LISTENERS = ArrayList<Runnable>()
    private var installed = false
    private var started = 0

    @JvmStatic
    fun install(app: Application) {
        if (installed) return
        installed = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (started++ > 0) return
                for (listener in LISTENERS) Safe.run("foreground", listener).run()
            }

            override fun onActivityStopped(activity: Activity) {
                if (started > 0) started--
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /** Before install it answers true, so a timer never stays off for good. */
    @JvmStatic
    fun shown(): Boolean = !installed || started > 0

    /** [listener] runs each time TikTok comes back to the screen. */
    @JvmStatic
    fun listen(listener: Runnable) {
        LISTENERS.add(listener)
    }
}
