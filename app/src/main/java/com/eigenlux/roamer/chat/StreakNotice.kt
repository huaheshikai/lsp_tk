package com.eigenlux.roamer.chat

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.RuntimeLog

/** Tells the user when TikTok did not accept an automatic streak. Posted as TikTok's own notification. */
object StreakNotice {
    private const val CHANNEL = "tiktokpatchxposed_streaks"
    private const val ID = 0x7470_0001

    // Runs inside TikTok, which holds its own POST_NOTIFICATIONS permission.
    @JvmStatic
    @SuppressLint("NotificationPermission")
    fun failed(context: Context) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, I18n.get(S.STREAK_CHANNEL), NotificationManager.IMPORTANCE_DEFAULT)
            )
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            val open = if (launch == null) {
                null
            } else {
                PendingIntent.getActivity(
                    context,
                    ID,
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
            }
            val text = I18n.get(S.STREAK_FAILED_TEXT)
            val notification = Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(I18n.get(S.STREAK_FAILED_TITLE))
                .setContentText(text)
                .setStyle(Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            manager.notify(ID, notification)
        } catch (error: RuntimeException) {
            // Notifications may be disabled for TikTok; the check log still records the failure.
            RuntimeLog.log("streak notice unavailable: ${error.javaClass.simpleName}")
        }
    }
}
