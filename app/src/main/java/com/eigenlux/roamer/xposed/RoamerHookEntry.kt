package com.eigenlux.roamer.xposed

import android.util.Log
import com.golda.patchertiktok.TiktokPatchBridge
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

/**
 * Unified libxposed API 102 module entry point written in Kotlin.
 * Delegates TikTok runtime patching and environment hardening to [TiktokPatchBridge].
 */
class RoamerHookEntry : XposedModule() {

    private companion object {
        const val TAG = "RoamerHook"
    }

    @Volatile
    private var processName: String = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage || !TiktokPatchBridge.isTikTok(param.packageName)) {
            return
        }
        runCatching {
            TiktokPatchBridge.load(this, param.packageName, processName, param.classLoader)
        }.onFailure { err ->
            runCatching { log(Log.ERROR, TAG, "TiktokPatchBridge load failed: $err") }
        }
    }
}
