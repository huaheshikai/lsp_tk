package com.eigenlux.roamer.xposed;

import android.util.Log;

import com.golda.patchertiktok.TiktokPatchBridge;

import io.github.libxposed.api.XposedModule;

/**
 * Unified libxposed API 102 module entry point dedicated to TikTok.
 * Delegates all hooks directly to {@link TiktokPatchBridge}.
 */
public final class RoamerHookEntry extends XposedModule {
    private static final String TAG = "RoamerHook";
    private volatile String processName = "";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override
    public void onPackageReady(PackageReadyParam param) {
        if (!param.isFirstPackage() || !TiktokPatchBridge.isTikTok(param.getPackageName())) {
            return;
        }
        try {
            TiktokPatchBridge.load(this, param.getPackageName(), processName, param.getClassLoader());
        } catch (Throwable t) {
            try {
                log(Log.ERROR, TAG, "TiktokPatchBridge load failed: " + t);
            } catch (Throwable ignored) { }
        }
    }
}
