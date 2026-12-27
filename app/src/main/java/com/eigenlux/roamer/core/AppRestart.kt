package com.eigenlux.roamer.core

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.widget.Toast
import com.eigenlux.roamer.ablab.AbLab
import kotlin.system.exitProcess

/**
 * Restarts TikTok so settings that are read once at startup take effect.
 *
 * A dying process cannot relaunch itself, and alarms are deferred or blocked from the
 * background. Instead the main process starts one of TikTok's own activities that runs in its
 * separate ":safemode" process; SettingsEntry swaps it for [Trampoline], which waits
 * for the main process to exit and then opens TikTok again.
 */
object AppRestart {
    const val HOST = "com.bytedance.ies.safemode.SafeModeBlankActivity"
    const val EXTRA = "com.golda.patchertiktok.RESTART"

    @JvmStatic
    fun restart(activity: Activity) {
        if (!launch(activity) {
                SafeMode.plannedRestart()
                AbLab.plannedRestart()
                Process.killProcess(Process.myPid())
                exitProcess(0)
            }
        ) {
            Toast.makeText(activity, I18n.get(I18n.S.MANUAL_RESTART), Toast.LENGTH_LONG).show()
        }
    }

    /** Never stop a running app if the restart activity could not be opened. */
    @JvmStatic
    fun launch(activity: Activity, exit: Runnable): Boolean {
        val trampoline = Intent().setClassName(activity.packageName, HOST)
            .putExtra(EXTRA, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try {
            activity.startActivity(trampoline)
        } catch (error: RuntimeException) {
            RuntimeLog.log("restart trampoline unavailable: ${error.javaClass.simpleName}")
            return false
        }
        return Handler(Looper.getMainLooper()).postDelayed(exit, 150)
    }

    /** Runs in TikTok's ":safemode" process. */
    class Trampoline : Activity() {
        private val handler = Handler(Looper.getMainLooper())
        private var started = 0L

        override fun onCreate(saved: Bundle?) {
            super.onCreate(saved)
            started = SystemClock.uptimeMillis()
            handler.post(::waitForMainProcess)
        }

        private fun waitForMainProcess() {
            if (mainProcessAlive() && SystemClock.uptimeMillis() - started < 3_000) {
                handler.postDelayed(::waitForMainProcess, 100)
                return
            }
            val launch = packageManager.getLaunchIntentForPackage(packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivity(launch)
            }
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
            handler.postDelayed({ Process.killProcess(Process.myPid()) }, 500)
        }

        private fun mainProcessAlive(): Boolean {
            val manager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val running = manager?.runningAppProcesses ?: return false
            return running.any { it != null && packageName == it.processName }
        }
    }
}
