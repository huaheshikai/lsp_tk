package com.golda.patchertiktok


import com.eigenlux.roamer.core.*
import com.eigenlux.roamer.privacy.*
import com.eigenlux.roamer.ui.SettingsEntry
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Member

/**
 * Kotlin bridge between Roamer's libxposed API 102 entry/UI and the TikTok patch runtime.
 */
object TiktokPatchBridge {

    private val TARGETS = arrayOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    data class InstalledTikTok(
        val packageName: String,
        val versionName: String,
        val versionCode: Long,
    )

    @JvmStatic
    fun isTikTok(packageName: String): Boolean = Module.targets(packageName)

    @JvmStatic
    fun load(module: XposedModule, packageName: String, processName: String, loader: ClassLoader) {
        if (!Module.targets(packageName)) return
        if (!Hooks.attach(ModernBackend(module))) return
        Module.load(packageName, processName, loader)
    }

    @JvmStatic
    fun findInstalledTikTok(ctx: Context): InstalledTikTok? {
        val pm = ctx.packageManager
        for (pkg in TARGETS) {
            val info = runCatching { pm.getPackageInfo(pkg, 0) }.getOrNull() ?: continue
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            return InstalledTikTok(
                packageName = pkg,
                versionName = info.versionName.orEmpty().ifBlank { "?" },
                versionCode = code,
            )
        }
        return null
    }

    @JvmStatic
    fun isTikTokInstalled(ctx: Context): Boolean = findInstalledTikTok(ctx) != null

    @JvmStatic
    fun openSettings(ctx: Context): Boolean {
        for (target in TARGETS) {
            val launch = ctx.packageManager.getLaunchIntentForPackage(target) ?: continue
            launch.action = SettingsEntry.OPEN_EXTRA
            launch.removeCategory(Intent.CATEGORY_LAUNCHER)
            launch.putExtra(SettingsEntry.OPEN_EXTRA, true)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(launch) }.isSuccess) return true
        }
        return false
    }

    @JvmStatic
    fun openAppInfo(ctx: Context): Boolean {
        val pkg = findInstalledTikTok(ctx)?.packageName ?: return false
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { ctx.startActivity(intent) }.isSuccess
    }

    private class ModernBackend(private val module: XposedModule) : Hooks.Backend {
        override fun framework(): String =
            "${module.frameworkName} ${module.frameworkVersion} (${module.frameworkVersionCode}), libxposed API ${module.apiVersion}"

        override fun hook(target: Member, hook: Hooks.Hook) {
            module.hook(target as Executable)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(Interceptor(target, hook))
        }

        override fun log(message: String) {
            module.log(Log.INFO, "TiktokPatchXposed", message)
        }
    }

    private class Interceptor(
        private val target: Member,
        private val hook: Hooks.Hook,
    ) : XposedInterface.Hooker {
        override fun intercept(chain: XposedInterface.Chain): Any? {
            val call = Hooks.Call(target, chain.thisObject, chain.args.toTypedArray())
            Hooks.before(hook, call)
            if (call.returnEarly) {
                call.finish(call.getResult(), call.getThrowable())
            } else {
                var result: Any? = null
                var error: Throwable? = null
                try {
                    result = chain.proceed(call.args)
                } catch (thrown: Throwable) {
                    error = thrown
                }
                call.finish(result, error)
            }
            Hooks.after(hook, call)
            if (call.hasThrowable()) throw call.getThrowable()!!
            return call.getResult()
        }
    }
}
