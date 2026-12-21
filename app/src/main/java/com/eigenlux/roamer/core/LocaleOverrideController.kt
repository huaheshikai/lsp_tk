package com.eigenlux.roamer.core

import android.content.Context
import android.icu.util.ULocale
import com.eigenlux.roamer.data.AppLocaleStore
import com.eigenlux.roamer.data.SpoofConfigStore

/**
 * Manages per-app locale override configuration synced to [SpoofConfigStore] for the LSPosed hook.
 */
object LocaleOverrideController {

    private val lock = Any()

    /**
     * Locale for [country]: the preset's, or for a region the user added, its most likely
     * language according to ICU (for example `eg` gives `ar-EG`).
     */
    private fun localeFor(country: String): String? {
        RegionLogic.deriveLocale(country)?.let { return it }
        val region = country.uppercase(java.util.Locale.ROOT)
        return runCatching {
            ULocale.addLikelySubtags(ULocale("und", region)).language
                .takeIf { it.isNotEmpty() && it != "und" }
                ?.let { "$it-$region" }
        }.getOrNull()
    }

    /**
     * Synchronizes enrolled app locales and primary spoofed locale into [SpoofConfigStore].
     */
    fun sync(ctx: Context, primary: RegionLogic.PrimaryState) = synchronized(lock) {
        val masterOn = AppLocaleStore.isMasterOn(ctx)
        val enrolled = AppLocaleStore.enrolled(ctx)
        val desired = RegionLogic.desiredTag(masterOn, primary, "", ::localeFor)
        SpoofConfigStore.update(ctx) { cur ->
            cur.copy(
                regionMasterOn = masterOn,
                enrolledApps = enrolled,
                primaryLocale = desired,
            )
        }
    }

    /**
     * Enrolls [pkg] in region locale spoofing and syncs the shared config.
     */
    fun enroll(ctx: Context, pkg: String, primary: RegionLogic.PrimaryState) = synchronized(lock) {
        AppLocaleStore.setEnrolled(ctx, pkg, true)
        sync(ctx, primary)
    }

    /**
     * Unenrolls [pkg] from region locale spoofing and syncs the shared config.
     */
    fun unenroll(ctx: Context, pkg: String) = synchronized(lock) {
        AppLocaleStore.setEnrolled(ctx, pkg, false)
        AppLocaleStore.clearBaseline(ctx, pkg)
        val enrolled = AppLocaleStore.enrolled(ctx)
        SpoofConfigStore.update(ctx) { cur -> cur.copy(enrolledApps = enrolled) }
    }

    /**
     * Toggles master switch state and updates the shared config.
     */
    fun setMaster(ctx: Context, on: Boolean, primary: RegionLogic.PrimaryState) = synchronized(lock) {
        AppLocaleStore.setMasterOn(ctx, on)
        sync(ctx, primary)
    }
}
