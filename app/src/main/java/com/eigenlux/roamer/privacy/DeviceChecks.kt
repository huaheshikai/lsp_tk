package com.eigenlux.roamer.privacy

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * What TikTok checks and runs on the device itself (root, passkey, motion sensors).
 */
object DeviceChecks {
    private val ROOT_PROBES = arrayOf("/system/app/Superuser.apk", "/system/usr/we-need-root/su")
    private const val PASSKEY = "com.ss.android.ugc.aweme.account.login.passkey.CredentialManagerService"
    private const val GMS = "com.google.android.gms.common.GoogleApiAvailability#getInstance"
    private const val HAR = "com.ss.android.ugc.aweme.ml.impl.har.SmartHARServiceImpl"

    @JvmStatic
    fun install(loader: ClassLoader) {
        RuntimeLog.log(
            "device checks: root=${installRoot(loader)} passkey=${installPasskey(loader)} motion=${installMotion(loader)}",
        )
    }

    private fun installRoot(loader: ClassLoader): Int {
        var hooks = 0
        for (literal in ROOT_PROBES) {
            for (method in methods(loader, literal)) {
                if (!Modifier.isStatic(method.modifiers) ||
                    method.returnType != Boolean::class.javaPrimitiveType ||
                    method.parameterCount != 0
                ) {
                    continue
                }
                Hooks.hook(method, answer(Prefs.HIDE_ROOT, false))
                hooks++
            }
        }
        hooks += shellProbe(loader, "which su", mapOf("state" to "not_detected", "path" to ""))
        hooks += shellProbe(loader, "uidZero", mapOf("state" to "not_detected", "uidZero" to "false"))
        return hooks
    }

    private fun shellProbe(loader: ClassLoader, literal: String, clean: Map<String, String>): Int {
        var hooks = 0
        for (method in methods(loader, literal)) {
            if (!Modifier.isStatic(method.modifiers) ||
                method.parameterCount != 0 ||
                !Map::class.java.isAssignableFrom(method.returnType)
            ) {
                continue
            }
            Hooks.hook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (Prefs.on(Prefs.HIDE_ROOT)) call.setResult(HashMap(clean))
                }
            })
            hooks++
        }
        return hooks
    }

    private fun installPasskey(loader: ClassLoader): Int {
        val service = Hooks.findClass(PASSKEY, loader) ?: return 0
        var hooks = 0
        for (method in Reflect.methods(service)) {
            if (method.returnType != Boolean::class.javaPrimitiveType ||
                method.parameterCount != 0 ||
                !Discovery.invokedBy(service.name, method.name).contains(GMS)
            ) {
                continue
            }
            Hooks.hook(method, answer(Prefs.HIDE_PASSKEY, false))
            hooks++
        }
        return hooks
    }

    private fun installMotion(loader: ClassLoader): Int {
        val har = Hooks.findClass(HAR, loader) ?: return 0
        var hooks = 0
        for (method in Reflect.methods(har)) {
            if (method.parameterCount != 0) continue
            if (method.name == "enable" && method.returnType == Boolean::class.javaPrimitiveType) {
                Hooks.hook(method, answer(Prefs.NO_MOTION_SENSORS, false))
                hooks++
            } else if (method.name == "checkAndInit" && method.returnType == Void.TYPE) {
                Hooks.hook(method, answer(Prefs.NO_MOTION_SENSORS, null))
                hooks++
            }
        }
        return hooks
    }

    private fun answer(key: String, value: Any?): Hooks.Hook = object : Hooks.Hook() {
        override fun before(call: Hooks.Call) {
            if (Prefs.on(key)) call.setResult(value)
        }
    }

    private fun methods(loader: ClassLoader, literal: String): List<Method> {
        val found = ArrayList<Method>()
        for (hit in Discovery.methodsUsing(literal)) {
            val parts = hit.split("#", limit = 2)
            val type = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(type)) {
                if (method.name == parts[1]) found.add(method)
            }
        }
        return found
    }
}
