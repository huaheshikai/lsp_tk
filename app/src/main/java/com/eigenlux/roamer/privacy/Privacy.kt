package com.eigenlux.roamer.privacy

import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.provider.Settings
import android.telephony.TelephonyManager
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.net.NetworkInterface
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Collections
import java.util.Enumeration
import java.util.Locale
import java.util.function.Supplier

/**
 * What TikTok learns about the device: its location, a VPN in use and the Android ID. Every hook
 * is on Android's own API, so it does not depend on TikTok's version.
 */
object Privacy {
    private val LOCATION_PERMISSIONS = arrayOf(
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
    )

    private val INTERNAL_PROBE: ThreadLocal<Int> = ThreadLocal.withInitial { 0 }

    @JvmStatic
    fun isInternalProbe(): Boolean = (INTERNAL_PROBE.get() ?: 0) > 0

    @JvmStatic
    fun <T> withInternalProbe(block: Supplier<T>): T {
        INTERNAL_PROBE.set((INTERNAL_PROBE.get() ?: 0) + 1)
        return try {
            block.get()
        } finally {
            INTERNAL_PROBE.set((INTERNAL_PROBE.get() ?: 1) - 1)
        }
    }

    @JvmStatic
    fun install() {
        val hooks = installLocation() + installVpn() + installAndroidId() +
            EnvironmentPrivacy.install() + LocationSpoof.install()
        RuntimeLog.log("privacy: hooks=$hooks")
    }

    private fun installLocation(): Int {
        val denied = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.BLOCK_LOCATION) || Prefs.on(Prefs.FAKE_GPS)) return
                val perm = call.args.firstOrNull() as? String ?: return
                if (isLocation(perm)) call.setResult(PackageManager.PERMISSION_DENIED)
            }
        }
        var hooks = 0
        Hooks.findClass("android.app.ContextImpl", Privacy::class.java.classLoader)?.let { ctx ->
            hooks += Hooks.hookAll(ctx, "checkPermission", denied)
            hooks += Hooks.hookAll(ctx, "checkSelfPermission", denied)
            hooks += Hooks.hookAll(ctx, "checkCallingOrSelfPermission", denied)
        }
        hooks += Hooks.hookAll(ContextWrapper::class.java, "checkSelfPermission", denied)
        Hooks.findClass("android.app.ApplicationPackageManager", Privacy::class.java.classLoader)?.let { pm ->
            hooks += Hooks.hookAll(pm, "checkPermission", denied)
        }
        val nothing = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.BLOCK_LOCATION) && !Prefs.on(Prefs.FAKE_GPS)) call.setResult(null)
            }
        }
        val off = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.BLOCK_LOCATION) && !Prefs.on(Prefs.FAKE_GPS)) call.setResult(false)
            }
        }
        for (name in arrayOf(
            "getLastKnownLocation", "requestLocationUpdates", "requestSingleUpdate",
            "getCurrentLocation", "addGpsStatusListener", "registerGnssStatusCallback", "addProximityAlert",
        )) {
            val hook = if (name.startsWith("add") || name.startsWith("register")) {
                object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (!Prefs.on(Prefs.BLOCK_LOCATION) || Prefs.on(Prefs.FAKE_GPS)) return
                        val resultType = (call.method as Method).returnType
                        call.setResult(if (resultType == Boolean::class.javaPrimitiveType) false else null)
                    }
                }
            } else {
                nothing
            }
            hooks += Hooks.hookAll(LocationManager::class.java, name, hook)
        }
        hooks += Hooks.hookAll(LocationManager::class.java, "isLocationEnabled", off)
        hooks += Hooks.hookAll(LocationManager::class.java, "isProviderEnabled", off)
        hooks += Hooks.hookAll(TelephonyManager::class.java, "getAllCellInfo", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.BLOCK_LOCATION)) call.setResult(emptyList<Any>())
            }
        })
        return hooks
    }

    private fun isLocation(permission: String): Boolean = LOCATION_PERMISSIONS.any { it == permission }

    private fun installVpn(): Int {
        var hooks = Hooks.hookAll(NetworkCapabilities::class.java, "hasTransport", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_VPN) && !isInternalProbe() &&
                    call.args.firstOrNull() == NetworkCapabilities.TRANSPORT_VPN
                ) {
                    call.setResult(false)
                }
            }
        })
        hooks += Hooks.hookAll(NetworkCapabilities::class.java, "hasCapability", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_VPN) && !isInternalProbe() &&
                    call.args.firstOrNull() == NetworkCapabilities.NET_CAPABILITY_NOT_VPN
                ) {
                    call.setResult(true)
                }
            }
        })
        hooks += Hooks.hookAll(ConnectivityManager::class.java, "getNetworkInfo", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.HIDE_VPN) && !isInternalProbe() && call.args.firstOrNull() == 17) {
                    call.setResult(null)
                }
            }
        })
        hooks += Hooks.hookAll(LinkProperties::class.java, "getInterfaceName", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val result = call.getResult() as? String ?: return
                if (Prefs.on(Prefs.HIDE_VPN) && !isInternalProbe() && isTunnel(result)) {
                    call.setResult("wlan0")
                }
            }
        })
        hooks += Hooks.hookAll(NetworkInterface::class.java, "getNetworkInterfaces", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.HIDE_VPN) || isInternalProbe()) return
                val result = call.getResult() as? Enumeration<*> ?: return
                val kept = ArrayList<NetworkInterface>()
                for (item in Collections.list(result)) {
                    val network = item as? NetworkInterface ?: continue
                    if (!isTunnel(network.name)) kept.add(network)
                }
                call.setResult(Collections.enumeration(kept))
            }
        })
        val byName = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val result = call.getResult() as? NetworkInterface ?: return
                if (Prefs.on(Prefs.HIDE_VPN) && !isInternalProbe() && isTunnel(result.name)) {
                    call.setResult(null)
                }
            }
        }
        hooks += Hooks.hookAll(NetworkInterface::class.java, "getByName", byName)
        hooks += Hooks.hookAll(NetworkInterface::class.java, "getByIndex", byName)
        hooks += Hooks.hookAll(NetworkInterface::class.java, "getByInetAddress", byName)
        return hooks
    }

    private fun isTunnel(name: String?): Boolean {
        if (name == null) return false
        val lower = name.lowercase(Locale.ROOT)
        return lower.startsWith("tun") || lower.startsWith("ppp") || lower.startsWith("tap") ||
            lower.startsWith("wg") || lower.startsWith("ipsec") || lower.startsWith("utun")
    }

    private fun installAndroidId(): Int = Hooks.hookAll(Settings.Secure::class.java, "getString", object : Hooks.Hook() {
        override fun after(call: Hooks.Call) {
            if (!Prefs.on(Prefs.SPOOF_ANDROID_ID) || call.args.size < 2) return
            if (Settings.Secure.ANDROID_ID == call.args[1]) call.setResult(androidId())
        }
    })

    @JvmStatic
    fun androidId(): String {
        val seed = Prefs.text(Prefs.ANDROID_ID_SEED).trim()
        if (seed.isNotEmpty()) return deriveAndroidId(seed)
        val id = Prefs.text(Prefs.ANDROID_ID)
        if (id.matches(Regex("[0-9a-f]{16}"))) return id
        val next = newAndroidId()
        Prefs.setText(Prefs.ANDROID_ID, next)
        return next
    }

    @JvmStatic
    fun deriveAndroidId(seed: String): String = try {
        val md = MessageDigest.getInstance("SHA-256")
        val digest = md.digest("roamer-aid:$seed".toByteArray(StandardCharsets.UTF_8))
        val hex = StringBuilder(16)
        for (i in 0 until 8) hex.append(String.format(Locale.ROOT, "%02x", digest[i]))
        if (hex[0] == '0') hex.setCharAt(0, 'a')
        hex.toString()
    } catch (_: Exception) {
        newAndroidId()
    }

    @JvmStatic
    fun regenerateAndroidId(): String {
        Prefs.setText(Prefs.ANDROID_ID_SEED, "")
        val next = newAndroidId()
        Prefs.setText(Prefs.ANDROID_ID, next)
        return next
    }

    @JvmStatic
    fun newAndroidId(): String {
        val bytes = ByteArray(8)
        SecureRandom().nextBytes(bytes)
        val hex = StringBuilder(16)
        for (b in bytes) hex.append(String.format(Locale.ROOT, "%02x", b))
        if (hex[0] == '0') hex.setCharAt(0, 'a')
        return hex.toString()
    }
}
