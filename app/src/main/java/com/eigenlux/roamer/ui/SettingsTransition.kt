package com.eigenlux.roamer.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources

/** Use TikTok's own pair of slides for the settings screen, including the return to Profile. */
object SettingsTransition {
    private const val OPEN_IN = 0x7f020209
    private const val OPEN_OUT = 0x7f02020c
    private const val CLOSE_IN = 0x7f020206
    private const val CLOSE_OUT = 0x7f02020f

    @JvmStatic
    fun open(host: Context) {
        val dark = (host.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val intent = Intent().setClassName(host.packageName, SettingsEntry.HOST_ACTIVITY)
            .putExtra(ModSettingsActivity.EXTRA, true)
            .putExtra(ModSettingsActivity.EXTRA_DARK, dark)
        if (host !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        host.startActivity(intent)
    }

    private fun matches(resources: Resources, id: Int, expected: String): Boolean =
        resources.getResourceTypeName(id) == "anim" && resources.getResourceEntryName(id) == expected

    @JvmStatic
    fun supported(resources: Resources): Boolean = try {
        matches(resources, OPEN_IN, "kx") && matches(resources, OPEN_OUT, "l0") &&
            matches(resources, CLOSE_IN, "ku") && matches(resources, CLOSE_OUT, "l3")
    } catch (_: RuntimeException) {
        false
    }

    @JvmStatic
    @Suppress("DEPRECATION")
    fun apply(activity: Activity, opening: Boolean) {
        if (!supported(activity.resources)) return
        try {
            activity.overridePendingTransition(if (opening) OPEN_IN else CLOSE_IN, if (opening) OPEN_OUT else CLOSE_OUT)
        } catch (_: RuntimeException) {
        }
    }
}
