package com.eigenlux.roamer.privacy


import com.eigenlux.roamer.core.*
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import java.net.Proxy
import java.net.ProxySelector

/**
 * Additional privacy & anti-leakage hardening for TikTok:
 * - Wi-Fi SSID / BSSID / MAC sanitization and empty scan results
 * - Deep proxy property / ProxySelector hiding and unmetered network reporting
 * - Chinese input method list isolation
 */
object EnvironmentPrivacy {

    private val PROXY_PROPS = setOf(
        "http.proxyHost",
        "http.proxyPort",
        "https.proxyHost",
        "https.proxyPort",
        "socksProxyHost",
        "socksProxyPort",
    )

    private val CHINESE_IME_MARKERS = listOf(
        "sohu",
        "baidu",
        "iflytek",
        "wetype",
        "qqpinyin",
        "xinshuru",
        "gokeyboard",
        "miui.inputmethod",
        "huawei",
        "oplus.inputmethod",
        "vivo.inputmethod",
        "meizu.flyme.input",
    )

    @JvmStatic
    fun install(): Int = installWifi() + installDeepProxyAndUnmetered() + installImeIsolation()

    private fun installWifi(): Int {
        var hooks = 0
        hooks += Hooks.hookAll(WifiInfo::class.java, "getSSID", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_WIFI)) call.setResult("<unknown ssid>")
            }
        })
        val fakeMac = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_WIFI)) call.setResult("02:00:00:00:00:00")
            }
        }
        hooks += Hooks.hookAll(WifiInfo::class.java, "getBSSID", fakeMac)
        hooks += Hooks.hookAll(WifiInfo::class.java, "getMacAddress", fakeMac)

        val emptyListHook = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_WIFI)) call.setResult(emptyList<Any>())
            }
        }
        hooks += Hooks.hookAll(WifiManager::class.java, "getScanResults", emptyListHook)
        hooks += Hooks.hookAll(WifiManager::class.java, "getConfiguredNetworks", emptyListHook)
        return hooks
    }

    private fun installDeepProxyAndUnmetered(): Int {
        var hooks = 0

        // System proxy properties
        hooks += Hooks.hookAll(System::class.java, "getProperty", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.HIDE_VPN) || Privacy.isInternalProbe()) return
                val key = call.args.firstOrNull() as? String ?: return
                if (key in PROXY_PROPS) {
                    call.setResult(if (call.args.size >= 2) call.args[1] else null)
                }
            }
        })

        // Default HTTP proxy
        hooks += Hooks.hookAll(ConnectivityManager::class.java, "getDefaultProxy", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_VPN) && !Privacy.isInternalProbe()) {
                    call.setResult(null)
                }
            }
        })

        // ProxySelector.select(URI)
        runCatching {
            val selector = ProxySelector.getDefault()
            if (selector != null) {
                hooks += Hooks.hookAll(selector.javaClass, "select", object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (Prefs.on(Prefs.HIDE_VPN) && !Privacy.isInternalProbe()) {
                            call.setResult(listOf(Proxy.NO_PROXY))
                        }
                    }
                })
            }
        }

        // Report active network as unmetered (prevents quality throttling / cellular heuristics)
        hooks += Hooks.hookAll(NetworkCapabilities::class.java, "hasCapability", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.UNMETERED_NETWORK) && !Privacy.isInternalProbe() &&
                    call.args.firstOrNull() == NetworkCapabilities.NET_CAPABILITY_NOT_METERED
                ) {
                    call.setResult(true)
                }
            }
        })
        hooks += Hooks.hookAll(ConnectivityManager::class.java, "isActiveNetworkMetered", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.UNMETERED_NETWORK)) call.setResult(false)
            }
        })

        return hooks
    }

    private fun installImeIsolation(): Int {
        var hooks = 0
        val filterHook = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.HIDE_IME)) return
                val list = call.getResult() as? List<*> ?: return
                val filtered = list.filter { item ->
                    val pkg = (item as? InputMethodInfo)?.packageName?.lowercase().orEmpty()
                    CHINESE_IME_MARKERS.none { pkg.contains(it) }
                }
                call.setResult(filtered)
            }
        }
        hooks += Hooks.hookAll(InputMethodManager::class.java, "getEnabledInputMethodList", filterHook)
        hooks += Hooks.hookAll(InputMethodManager::class.java, "getInputMethodList", filterHook)
        return hooks
    }
}
