package com.eigenlux.roamer.ui

import android.app.Activity
import android.app.Dialog
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.eigenlux.roamer.core.Hooks
import java.lang.ref.WeakReference

/**
 * Where the finger is: whether it is still down, where it went down and in which window.
 */
object Touch {
    @Volatile private var installed = false
    @Volatile private var pressing = false
    @Volatile private var downX = 0f
    @Volatile private var downY = 0f
    @Volatile private var downAt = 0L
    @Volatile private var window = WeakReference<View>(null)
    @Volatile private var activity = WeakReference<Activity>(null)

    @JvmStatic
    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        val touch = object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                val event = param.args[0] as MotionEvent
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        val owner = when (val t = param.thisObject) {
                            is Activity -> t.window
                            is Dialog -> t.window
                            else -> null
                        } ?: return
                        downX = event.rawX
                        downY = event.rawY
                        downAt = SystemClock.uptimeMillis()
                        window = WeakReference(owner.decorView)
                        val host = when (val t = param.thisObject) {
                            is Activity -> t
                            is Dialog -> t.ownerActivity
                            else -> null
                        }
                        activity = WeakReference(host)
                        pressing = true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pressing = false
                }
            }
        }
        Hooks.findAndHook(Activity::class.java, "dispatchTouchEvent", MotionEvent::class.java, touch)
        Hooks.findAndHook(Dialog::class.java, "dispatchTouchEvent", MotionEvent::class.java, touch)
    }

    @JvmStatic fun holding(withinMs: Long): Boolean = pressing && SystemClock.uptimeMillis() - downAt <= withinMs
    @JvmStatic fun pressing(): Boolean = pressing
    @JvmStatic fun lastDown(): Long = downAt
    @JvmStatic fun x(): Float = downX
    @JvmStatic fun y(): Float = downY
    @JvmStatic fun window(): View? = window.get()
    @JvmStatic fun activity(): Activity? = activity.get()
}
