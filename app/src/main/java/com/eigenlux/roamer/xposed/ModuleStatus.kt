package com.eigenlux.roamer.xposed

import android.content.Context
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Manages the libxposed API 102 [XposedService] connection to report live module activation
 * status and framework details in the launcher UI.
 */
object ModuleStatus {

    @Volatile
    private var service: XposedService? = null

    private val initialized = AtomicBoolean(false)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    fun init(@Suppress("UNUSED_PARAMETER") ctx: Context) {
        if (!initialized.compareAndSet(false, true)) return
        runCatching {
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(svc: XposedService) {
                    service = svc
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
}
