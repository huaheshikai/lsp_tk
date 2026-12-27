package com.eigenlux.roamer.privacy

import android.content.pm.ApplicationInfo
import android.os.Bundle
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Analytics, in two levels: third-party trackers (Firebase/Google, Facebook, AppsFlyer)
 * and TikTok's own AppLog event uploads.
 */
object Analytics {
    private const val APPSFLYER = "com.appsflyer.AppsFlyerLib"
    private const val PRIORITY = "com.bytedance.applog.priority.PriorityCallbackImpl"
    private const val PRIORITY_RESPONSE = "com.bytedance.applog.priority.PriorityHttpResponse"
    private val PACK = arrayOf("ss_app_log", "applog_forward")
    private const val FORWARD = "trySendForward start requestId={}, url={}"
    private const val ACCEPTED = "{\"message\":\"success\",\"magic_tag\":\"ss_app_log\"}"
    private val TARGETS = arrayOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    @JvmStatic
    fun installTrackers() {
        val switches = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val info = call.getResult() as? ApplicationInfo ?: return
                if (!Prefs.on(Prefs.NO_TRACKERS)) return
                if (info.packageName != TARGETS[0] && info.packageName != TARGETS[1]) return
                val meta = if (info.metaData == null) Bundle() else Bundle(info.metaData)
                meta.putBoolean("firebase_analytics_collection_deactivated", true)
                meta.putBoolean("firebase_analytics_collection_enabled", false)
                meta.putBoolean("google_analytics_adid_collection_enabled", false)
                meta.putBoolean("firebase_performance_collection_deactivated", true)
                meta.putBoolean("com.facebook.sdk.AutoLogAppEventsEnabled", false)
                meta.putBoolean("com.facebook.sdk.AdvertiserIDCollectionEnabled", false)
                val copy = ApplicationInfo(info)
                copy.metaData = meta
                call.setResult(copy)
            }
        }
        val manager = Hooks.findClass("android.app.ApplicationPackageManager", null)
        val hooks = if (manager == null) 0 else Hooks.hookAll(manager, "getApplicationInfo", switches)
        RuntimeLog.log("trackers: metadata hooks=$hooks")
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val appsFlyer = installAppsFlyer(loader)
        val applog = installAppLog(loader)
        RuntimeLog.log("analytics: appsflyer=$appsFlyer applog=$applog")
    }

    private fun installAppsFlyer(loader: ClassLoader): Int {
        val lib = Hooks.findClass(APPSFLYER, loader) ?: return 0
        val instance = try {
            lib.getMethod("getInstance").invoke(null)
        } catch (_: ReflectiveOperationException) {
            return 0
        } catch (_: RuntimeException) {
            return 0
        } ?: return 0
        val skip = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.NO_TRACKERS)) call.setResult(null)
            }
        }
        return Hooks.hookAll(instance.javaClass, "start", skip) + Hooks.hookAll(instance.javaClass, "logEvent", skip)
    }

    private fun installAppLog(loader: ClassLoader): Int {
        var hooks = 0
        val withForward = Discovery.methodsUsing(PACK[1])
        for (hit in Discovery.methodsUsing(PACK[0])) {
            if (!withForward.contains(hit)) continue
            for (method in methods(loader, hit)) {
                val p = method.parameterTypes
                if (method.returnType != Int::class.javaPrimitiveType || p.size != 10 || p[1] != ByteArray::class.java) {
                    continue
                }
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (Prefs.on(Prefs.NO_TIKTOK_ANALYTICS)) call.setResult(200)
                    }
                })
                hooks++
            }
        }
        for (hit in Discovery.methodsUsing(FORWARD)) {
            for (method in methods(loader, hit)) {
                if (method.returnType != Void.TYPE || method.parameterCount != 3) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (Prefs.on(Prefs.NO_TIKTOK_ANALYTICS)) call.setResult(null)
                    }
                })
                hooks++
            }
        }
        val priority = Hooks.findClass(PRIORITY, loader)
        val response = Hooks.findClass(PRIORITY_RESPONSE, loader)
        if (priority != null && response != null) {
            try {
                val accepted = response.getConstructor(Int::class.javaPrimitiveType, String::class.java, String::class.java)
                for (method in Reflect.methods(priority)) {
                    if (method.name != "doHttpPost" || method.returnType != response) continue
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun before(call: Hooks.Call) {
                            if (!Prefs.on(Prefs.NO_TIKTOK_ANALYTICS)) return
                            try {
                                call.setResult(accepted.newInstance(200, "", ACCEPTED))
                            } catch (_: ReflectiveOperationException) {
                            }
                        }
                    })
                    hooks++
                }
            } catch (_: NoSuchMethodException) {
            } catch (_: LinkageError) {
            }
        }
        return hooks
    }

    private fun methods(loader: ClassLoader, hit: String): List<Method> {
        val found = ArrayList<Method>()
        val parts = hit.split("#", limit = 2)
        val type = Hooks.findClass(parts[0], loader) ?: return found
        for (method in Reflect.methods(type)) {
            if (method.name == parts[1] && !Modifier.isAbstract(method.modifiers)) found.add(method)
        }
        return found
    }
}
