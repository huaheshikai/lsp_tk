package com.eigenlux.roamer.xposed

import android.content.Context
import android.content.SharedPreferences
import com.eigenlux.roamer.data.SpoofConfigStore
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the libxposed API 102 [XposedService] connection, exposing module activation status,
 * framework metadata, and framework-backed [SharedPreferences] for cross-process config sync.
 */
object ModuleStatus {

    @Volatile
    private var service: XposedService? = null

    private val initialized = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun init(ctx: Context) {
        if (!initialized.compareAndSet(false, true)) return
        val appCtx = ctx.applicationContext
        runCatching {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(svc: XposedService) {
                    service = svc
                    runCatching { SpoofConfigStore.syncToRemote(appCtx) }
                    notifyListeners()
                }

                override fun onServiceDied(svc: XposedService) {
                    if (service === svc) service = null
                    notifyListeners()
                }
            })
        }
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyListeners() {
        listeners.forEach { runCatching { it() } }
    }

    fun isActive(): Boolean = service != null

    fun frameworkName(): String? = runCatching { service?.frameworkName }.getOrNull()

    fun xposedVersion(): Int = runCatching { service?.apiVersion }.getOrNull() ?: 0

    fun remotePreferences(group: String): SharedPreferences? {
        val svc = service ?: return null
        return runCatching { svc.getRemotePreferences(group) }.getOrNull()
    }
}
