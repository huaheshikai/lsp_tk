package com.eigenlux.roamer.core

import android.content.Context
import android.os.Build
import android.os.Process
import com.eigenlux.roamer.xposed.ModuleStatus

/**
 * Builds the environment line that accompanies a failure in the in-app log, so a report
 * carries what is needed to diagnose module issues.
 */
object Diagnostics {

    /**
     * Describes the app version, Android release, device brand, Android user, and LSPosed status.
     */
    fun environment(ctx: Context): String = format(
        version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
            .getOrNull().orEmpty(),
        release = Build.VERSION.RELEASE.orEmpty(),
        sdk = Build.VERSION.SDK_INT,
        brand = Build.MANUFACTURER.orEmpty(),
        userId = Process.myUid() / 100000,
        xposedVersion = if (ModuleStatus.isActive()) ModuleStatus.xposedVersion() else null,
    )

    /**
     * Formats the environment line. A null [xposedVersion] means the LSPosed module is not active.
     */
    fun format(
        version: String,
        release: String,
        sdk: Int,
        brand: String,
        userId: Int,
        xposedVersion: Int?,
    ): String = listOf(
        "Roamer ${version.ifBlank { "?" }}",
        "Android ${release.ifBlank { "?" }} (API $sdk)",
        brand.ifBlank { "?" },
        "user $userId",
        xposedVersion?.let { "LSPosed API $it" } ?: "LSPosed inactive",
    ).joinToString(" · ")
}
