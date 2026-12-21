package com.golda.patchertiktok;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import java.lang.reflect.Executable;
import java.lang.reflect.Member;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * Public bridge allowing Roamer's unified libxposed API 102 entry point and Compose UI
 * to drive TiktokPatchXposed hooks and open its embedded Chinese settings screen inside TikTok.
 */
public final class TiktokPatchBridge {
    private static final String[] TARGETS = {"com.zhiliaoapp.musically", "com.ss.android.ugc.trill"};

    private TiktokPatchBridge() { }

    public static boolean isTikTok(String packageName) {
        return Module.targets(packageName);
    }

    public static void load(XposedModule module, String packageName, String processName, ClassLoader loader) {
        if (!Module.targets(packageName)) return;
        if (!Hooks.attach(new ModernBackend(module))) return;
        Module.load(packageName, processName, loader);
    }

    public static boolean isTikTokInstalled(Context ctx) {
        for (String target : TARGETS) {
            if (ctx.getPackageManager().getLaunchIntentForPackage(target) != null) {
                return true;
            }
        }
        return false;
    }

    public static boolean openSettings(Context ctx) {
        for (String target : TARGETS) {
            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(target);
            if (launch == null) continue;
            // A distinct action makes Android deliver a new intent even if TikTok is already running.
            launch.setAction(SettingsEntry.OPEN_EXTRA).removeCategory(Intent.CATEGORY_LAUNCHER);
            launch.putExtra(SettingsEntry.OPEN_EXTRA, true);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                ctx.startActivity(launch);
                return true;
            } catch (RuntimeException ignored) { }
        }
        return false;
    }

    private static final class ModernBackend implements Hooks.Backend {
        private final XposedModule module;

        ModernBackend(XposedModule module) {
            this.module = module;
        }

        @Override public String framework() {
            return module.getFrameworkName() + " " + module.getFrameworkVersion()
                    + " (" + module.getFrameworkVersionCode() + "), libxposed API "
                    + module.getApiVersion();
        }

        @Override public void hook(Member target, Hooks.Hook hook) {
            module.hook((Executable) target)
                    .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(new Interceptor(target, hook));
        }

        @Override public void log(String message) {
            module.log(Log.INFO, "TiktokPatchXposed", message);
        }
    }

    private static final class Interceptor implements XposedInterface.Hooker {
        private final Member target;
        private final Hooks.Hook hook;

        Interceptor(Member target, Hooks.Hook hook) {
            this.target = target;
            this.hook = hook;
        }

        @Override public Object intercept(XposedInterface.Chain chain) throws Throwable {
            Hooks.Call call = new Hooks.Call(target, chain.getThisObject(), chain.getArgs().toArray());
            Hooks.before(hook, call);
            if (call.returnEarly) {
                call.finish(call.getResult(), call.getThrowable());
            } else {
                Object result = null;
                Throwable error = null;
                try {
                    result = chain.proceed(call.args);
                } catch (Throwable thrown) {
                    error = thrown;
                }
                call.finish(result, error);
            }
            Hooks.after(hook, call);
            if (call.hasThrowable()) throw call.getThrowable();
            return call.getResult();
        }
    }
}
