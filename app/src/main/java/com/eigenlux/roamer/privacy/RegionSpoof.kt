package com.eigenlux.roamer.privacy

import android.content.res.Configuration
import android.content.res.Resources
import android.telephony.TelephonyManager
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.Regions
import com.eigenlux.roamer.core.RuntimeLog
import java.util.Locale
import java.util.TimeZone

/**
 * Optional region spoof. Installed only when a region is selected at startup, so turning it
 * off adds no hooks at all.
 */
object RegionSpoof {
    private const val FEATURE_PRODUCER = "com.ss.ugc.clientai.core.api.FeatureProducer"

    @Volatile
    private var region: Regions.Region? = null

    @JvmStatic
    fun active(): Boolean = region != null

    @JvmStatic
    fun install(loader: ClassLoader) {
        val selected = Regions.find(Prefs.region())
        if (selected == null || region != null) return
        region = selected
        val feed = Regions.find(Prefs.feedRegion()) ?: selected
        hookTelephony(selected)
        hookSubscriptionInfo(selected)
        hookSystemProperties(selected)
        hookConfiguration(selected)
        hookRequestParams(loader, selected, feed)
        val zone = hookTimeZone(feed)
        val offsets = if (zone == null) 0 else hookOffsetParam(loader, zone)
        RuntimeLog.log("region spoof: ${selected.iso} ${selected.operator}, feed ${feed.iso}, offset params=$offsets")
    }

    private fun hookOffsetParam(loader: ClassLoader, zone: String): Int {
        val producer = Hooks.findClass(FEATURE_PRODUCER, loader) ?: return 0
        val raw = TimeZone.getTimeZone(zone).rawOffset
        val features = mapOf(
            "f_global_timezone_offset" to (raw / 1000),
            "f_global_timezone" to (raw / 3_600_000).coerceIn(-12, 12),
        )
        var hooks = 0
        for (method in Reflect.methods(producer)) {
            val numeric = method.name.startsWith("getNumericFeature") && method.returnType == Number::class.java
            val text = method.name.startsWith("getStringFeature") && method.returnType == String::class.java
            if (!numeric && !text) continue
            val nameIndex = method.parameterTypes.indexOfFirst { it == String::class.java }
            if (nameIndex < 0) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val value = features[call.args[nameIndex]] ?: return
                    call.setResult(if (numeric) value else value.toString())
                }
            })
            hooks++
        }
        return hooks
    }

    private fun hookTelephony(selected: Regions.Region) {
        val values = mapOf<String, Any>(
            "getSimCountryIso" to selected.iso,
            "getNetworkCountryIso" to selected.iso,
            "getSimOperator" to selected.operator,
            "getNetworkOperator" to selected.operator,
            "getSimOperatorName" to selected.carrier,
            "getSimCarrierIdName" to selected.carrier,
            "getNetworkOperatorName" to selected.carrier,
            "getSimState" to TelephonyManager.SIM_STATE_READY,
            "hasIccCard" to true,
            "getPhoneType" to TelephonyManager.PHONE_TYPE_GSM,
            "getNetworkType" to TelephonyManager.NETWORK_TYPE_LTE,
            "getDataNetworkType" to TelephonyManager.NETWORK_TYPE_LTE,
            "getVoiceNetworkType" to TelephonyManager.NETWORK_TYPE_LTE,
        )
        for (method in Reflect.methods(TelephonyManager::class.java)) {
            val value = values[method.name] ?: continue
            if (!compatible(method.returnType, value)) continue
            Hooks.hook(method, Hooks.constant(value))
        }
    }

    private fun hookConfiguration(selected: Regions.Region) {
        val mcc = selected.mcc().toIntOrNull() ?: return
        val mnc = selected.mnc().toIntOrNull() ?: return
        val configMnc = if (mnc == 0) Configuration.MNC_ZERO else mnc
        Hooks.hookAll(Resources::class.java, "getConfiguration", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val cfg = call.getResult() as? Configuration ?: return
                if (mcc > 0) cfg.mcc = mcc
                cfg.mnc = configMnc
            }
        })
    }

    private fun hookSubscriptionInfo(selected: Regions.Region) {
        val type = Hooks.findClass("android.telephony.SubscriptionInfo", null) ?: return
        for (method in Reflect.methods(type)) {
            if (method.parameterTypes.isNotEmpty()) continue
            val value: Any = when (method.name) {
                "getCountryIso" -> selected.iso
                "getMccString" -> selected.mcc()
                "getMncString" -> selected.mnc()
                "getMcc" -> selected.mcc().toInt()
                "getMnc" -> selected.mnc().toInt()
                "getCarrierName", "getDisplayName" -> selected.carrier
                else -> continue
            }
            Hooks.hook(method, Hooks.constant(value))
        }
    }

    private fun hookSystemProperties(selected: Regions.Region) {
        val type = Hooks.findClass("android.os.SystemProperties", null) ?: return
        val hook = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val key = call.args.firstOrNull() as? String ?: return
                if (!key.startsWith("gsm.")) return
                when (key) {
                    "gsm.operator.iso-country", "gsm.sim.operator.iso-country" -> call.setResult(selected.iso)
                    "gsm.operator.numeric", "gsm.sim.operator.numeric" -> call.setResult(selected.operator)
                    "gsm.operator.alpha", "gsm.sim.operator.alpha" -> call.setResult(selected.carrier)
                }
            }
        }
        try {
            Hooks.findAndHook(type, "get", String::class.java, hook)
            Hooks.findAndHook(type, "get", String::class.java, String::class.java, hook)
        } catch (error: Throwable) {
            RuntimeLog.log("system properties spoof unavailable: ${error.javaClass.simpleName}")
        }
    }

    private fun hookRequestParams(loader: ClassLoader, selected: Regions.Region, feed: Regions.Region) {
        val producer = Hooks.findClass(FEATURE_PRODUCER, loader)
        if (producer == null) {
            RuntimeLog.log("request region params unavailable: FeatureProducer not found")
            return
        }
        val sim = selected.iso.uppercase(Locale.ROOT)
        val country = feed.iso.uppercase(Locale.ROOT)
        val features = mapOf(
            "f_global_region" to country,
            "f_global_sys_region" to country,
            "f_global_current_region" to country,
            "f_global_residence" to country,
            "f_global_op_region" to sim,
            "f_global_carrier_region" to sim,
            "f_global_carrier_region_v2" to selected.mcc(),
            "f_global_mcc_mnc" to selected.operator,
        )
        var hooks = 0
        for (method in Reflect.methods(producer)) {
            if (!method.name.startsWith("getStringFeature") || method.returnType != String::class.java) continue
            val nameIndex = method.parameterTypes.indexOfFirst { it == String::class.java }
            if (nameIndex < 0) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val value = features[call.args[nameIndex]] ?: return
                    call.setResult(value)
                }
            })
            hooks++
        }
        RuntimeLog.log("request region params: $hooks getters")
    }

    private fun hookTimeZone(selected: Regions.Region): String? {
        val current = TimeZone.getDefault()
        val real = current.id
        val zone = zoneFor(selected.iso, current.getOffset(System.currentTimeMillis()))
        if (zone == null || zone == real) return null
        val converting = ThreadLocal.withInitial { IntArray(1) }
        try {
            Hooks.findAndHook(TimeZone::class.java, "getID", object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (real == call.getResult() && converting.get()!![0] == 0) call.setResult(zone)
                }
            })
            Hooks.findAndHook(TimeZone::class.java, "toZoneId", object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    converting.get()!![0]++
                }

                override fun after(call: Hooks.Call) {
                    converting.get()!![0]--
                }
            })
        } catch (error: Throwable) {
            RuntimeLog.log("time zone spoof unavailable: ${error.javaClass.simpleName}")
            return null
        }
        return zone
    }

    @JvmStatic
    fun zoneFor(iso: String, offset: Int): String? {
        val zones = android.icu.util.TimeZone.getAvailableIDs(iso.uppercase(Locale.ROOT))
        if (zones.isNullOrEmpty()) return null
        val now = System.currentTimeMillis()
        for (id in zones) {
            if (TimeZone.getTimeZone(id).getOffset(now) == offset) return id
        }
        return zones[0]
    }

    private fun compatible(type: Class<*>, value: Any): Boolean = when (value) {
        is String -> type == String::class.java
        is Int -> type == Int::class.javaPrimitiveType
        is Boolean -> type == Boolean::class.javaPrimitiveType
        else -> false
    }
}
