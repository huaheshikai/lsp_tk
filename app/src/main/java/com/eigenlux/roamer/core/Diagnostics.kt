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
     * Describes the app version, Android release, device brand, Android user, and libxposed status.
     */
    fun environment(ctx: Context): String = format(
        version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
            .getOrNull().orEmpty(),
        release = Build.VERSION.RELEASE.orEmpty(),
        sdk = Build.VERSION.SDK_INT,
        brand = Build.MANUFACTURER.orEmpty(),
        userId = Process.myUid() / 100000,
        xposedVersion = if (ModuleStatus.isActive()) ModuleStatus.xposedVersion() else null,
        frameworkName = ModuleStatus.frameworkName(),
    )

    /**
     * Formats the environment line. A null [xposedVersion] means the LSPosed service is not bound.
     */
    fun format(
        version: String,
        release: String,
        sdk: Int,
        brand: String,
        userId: Int,
        xposedVersion: Int?,
        frameworkName: String? = null,
    ): String = listOf(
        "Roamer ${version.ifBlank { "?" }}",
        "Android ${release.ifBlank { "?" }} (API $sdk)",
        brand.ifBlank { "?" },
        "user $userId",
        xposedVersion?.let { "${frameworkName?.takeIf { n -> n.isNotBlank() } ?: "LSPosed"} API $it" }
            ?: "LSPosed inactive",
    ).joinToString(" · ")
}
