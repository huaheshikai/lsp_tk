package com.eigenlux.roamer.core

import android.view.View
import android.view.ViewTreeObserver

/**
 * Code the module runs outside a hook callback (posted to a Handler, on its own thread, in a
 * listener) is not covered by the hook guard: an exception there reaches the thread's handler and
 * closes TikTok. Such code goes through here, so a failure is only logged.
 */
object Safe {
    /** [task], with any failure logged under [where] instead of closing TikTok. */
    @JvmStatic
    fun run(where: String, task: Runnable): Runnable = Runnable {
        try {
            task.run()
        } catch (error: Throwable) {
            log(where, error)
        }
    }

    /** A click handler for the module's own rows and buttons inside TikTok. */
    @JvmStatic
    fun click(where: String, listener: View.OnClickListener): View.OnClickListener = View.OnClickListener { view ->
        try {
            listener.onClick(view)
        } catch (error: Throwable) {
            log(where, error)
        }
    }

    /** A pre-draw listener that lets the frame draw if it fails. */
    @JvmStatic
    fun preDraw(where: String, listener: ViewTreeObserver.OnPreDrawListener): ViewTreeObserver.OnPreDrawListener =
        ViewTreeObserver.OnPreDrawListener {
            try {
                listener.onPreDraw()
            } catch (error: Throwable) {
                log(where, error)
                true
            }
        }

    @JvmStatic
    fun log(where: String, error: Throwable) {
        try {
            RuntimeLog.log("$where failed: $error")
        } catch (_: Throwable) {
            // Nothing left to report with.
        }
    }
}
