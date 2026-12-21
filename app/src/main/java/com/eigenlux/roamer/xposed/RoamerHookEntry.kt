package com.eigenlux.roamer.xposed

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import com.eigenlux.roamer.BuildConfig
import com.eigenlux.roamer.core.MccUtil
import com.eigenlux.roamer.data.SimSpoofEntry
import com.eigenlux.roamer.data.SpoofConfigStore
import com.eigenlux.roamer.data.SpoofState
import com.eigenlux.roamer.data.SpoofStateCodec
import com.golda.patchertiktok.TiktokPatchBridge
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Locale
import java.util.TimeZone

/**
 * libxposed API 102 module entry point.
 *
 * Reads configuration in real time from framework-managed RemotePreferences and installs
 * protective interceptor hooks for TelephonyManager, SubscriptionInfo, SystemProperties,
 * Configuration (MCC/MNC + Locale), and TimeZone inside scoped target apps.
 */
class RoamerHookEntry : XposedModule() {

    private companion object {
        const val TAG = "RoamerHook"
    }

    @Volatile
    private var processName: String = ""

    @Volatile
    private var cachedState: SpoofState = SpoofState()

    private var remotePrefs: SharedPreferences? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == SpoofConfigStore.KEY_STATE_JSON) {
            cachedState = SpoofStateCodec.decode(prefs.getString(SpoofConfigStore.KEY_STATE_JSON, null))
        }
    }

    private val subIdField: Field? by lazy {
        runCatching {
            TelephonyManager::class.java.getDeclaredField("mSubId").apply { isAccessible = true }
        }.getOrNull()
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (param.packageName == BuildConfig.APPLICATION_ID) {
            return
        }

        val prefs = runCatching { getRemotePreferences(SpoofConfigStore.PREFS_NAME) }.getOrNull()
        if (prefs != null) {
            remotePrefs = prefs
            cachedState = SpoofStateCodec.decode(prefs.getString(SpoofConfigStore.KEY_STATE_JSON, null))
            runCatching { prefs.registerOnSharedPreferenceChangeListener(prefListener) }
        }

        val cl = param.classLoader
        hookTelephonyManager(cl, param.packageName)
        hookSubscriptionInfo(cl, param.packageName)
        hookSystemProperties(cl, param.packageName)
        hookConfigurationAndLocale(param.packageName)
        hookTimeZone(param.packageName)

        if (param.isFirstPackage && TiktokPatchBridge.isTikTok(param.packageName)) {
            runCatching {
                TiktokPatchBridge.load(this, param.packageName, processName, cl)
            }.onFailure {
                runCatching { log(Log.ERROR, TAG, "TiktokPatchBridge load failed: $it") }
            }
        }
    }

    private fun currentState(): SpoofState = cachedState

    private fun verbose(state: SpoofState, pkg: String, msg: String) {
        if (state.verboseLog) {
            runCatching { log(Log.INFO, TAG, "[$pkg] $msg") }
        }
    }

    private fun hookAll(
        clazz: Class<*>,
        methodName: String,
        interceptor: XposedInterface.Hooker,
    ) {
        for (m in clazz.declaredMethods) {
            if (m.name != methodName) continue
            if (Modifier.isAbstract(m.modifiers)) continue
            runCatching {
                hook(m)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(interceptor)
            }
        }
    }

    private fun resolveForTelephony(
        state: SpoofState,
        chain: XposedInterface.Chain,
        argIsSlot: Boolean = false,
    ): SimSpoofEntry? {
        if (state.entries.isEmpty()) return null
        val args = chain.args
        val firstInt = args.firstOrNull() as? Int
        if (firstInt != null && firstInt >= 0) {
            return if (argIsSlot) state.resolve(slotIndex = firstInt)
            else state.resolve(subId = firstInt)
        }
        val instanceSubId = chain.thisObject?.let { obj ->
            runCatching { subIdField?.getInt(obj) }
                .getOrNull()
        }?.takeIf { it >= 0 && it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
        return state.resolve(subId = instanceSubId)
    }

    private fun hookTelephonyManager(classLoader: ClassLoader, pkg: String) {
        val tmClass = runCatching {
            classLoader.loadClass(TelephonyManager::class.java.name)
        }.getOrNull() ?: return

        fun interceptTelephony(
            methodName: String,
            argIsSlot: Boolean = false,
            valueOf: (SpoofState, SimSpoofEntry) -> Any?,
        ) {
            hookAll(tmClass, methodName) { chain ->
                val state = currentState()
                val entry = resolveForTelephony(state, chain, argIsSlot)
                val replacement = entry?.let { valueOf(state, it) }
                if (replacement != null) {
                    verbose(state, pkg, "TM.$methodName -> $replacement")
                    replacement
                } else {
                    chain.proceed()
                }
            }
        }

        // SIM country ISO
        interceptTelephony("getSimCountryIso") { _, e -> e.iso }
        interceptTelephony("getSimCountryIsoForPhone", argIsSlot = true) { _, e -> e.iso }

        // SIM carrier display name & Android 9+ CarrierIdName
        interceptTelephony("getSimOperatorName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        interceptTelephony("getSimOperatorNameForPhone", argIsSlot = true) { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        interceptTelephony("getSimCarrierIdName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }

        // SIM MCC/MNC
        interceptTelephony("getSimOperator") { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }
        interceptTelephony("getSimOperatorNumeric") { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }
        interceptTelephony("getSimOperatorNumericForPhone", argIsSlot = true) { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }

        // Network country ISO & operator info
        interceptTelephony("getNetworkCountryIso", argIsSlot = true) { s, e -> e.iso.takeIf { s.spoofNetwork } }
        interceptTelephony("getNetworkOperator") { s, e -> e.mccMnc.takeIf { s.spoofNetwork && s.spoofMccMnc } }
        interceptTelephony("getNetworkOperatorName") { s, e ->
            e.carrier.takeIf { s.spoofNetwork && it.isNotBlank() }
        }

        // Virtual SIM readiness & roaming consistency
        interceptTelephony("getSimState", argIsSlot = true) { _, _ -> TelephonyManager.SIM_STATE_READY }
        interceptTelephony("hasIccCard", argIsSlot = true) { _, _ -> true }
        interceptTelephony("isNetworkRoaming") { s, _ -> if (s.spoofNetwork) false else null }

        // Optional cell tower info hiding
        hookAll(tmClass, "getAllCellInfo") { chain ->
            val state = currentState()
            if (state.hideCellInfo && state.entries.isNotEmpty()) {
                verbose(state, pkg, "TM.getAllCellInfo -> []")
                emptyList<Any>()
            } else {
                chain.proceed()
            }
        }
    }

    private fun hookSubscriptionInfo(classLoader: ClassLoader, pkg: String) {
        val subInfoClass = runCatching {
            classLoader.loadClass(SubscriptionInfo::class.java.name)
        }.getOrNull() ?: return

        fun resolve(state: SpoofState, obj: Any?): SimSpoofEntry? {
            if (state.entries.isEmpty() || obj !is SubscriptionInfo) return null
            val subId = runCatching { obj.subscriptionId }.getOrNull()
            val slot = runCatching { obj.simSlotIndex }.getOrNull()
            return state.resolve(subId = subId, slotIndex = slot)
        }

        fun interceptSub(methodName: String, valueOf: (SpoofState, SimSpoofEntry) -> Any?) {
            hookAll(subInfoClass, methodName) { chain ->
                val state = currentState()
                val entry = resolve(state, chain.thisObject)
                val replacement = entry?.let { valueOf(state, it) }
                if (replacement != null) {
                    verbose(state, pkg, "SubInfo.$methodName -> $replacement")
                    replacement
                } else {
                    chain.proceed()
                }
            }
        }

        interceptSub("getCountryIso") { _, e -> e.iso }
        interceptSub("getCarrierName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        interceptSub("getDisplayName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        interceptSub("getMccString") { s, e -> e.mcc.takeIf { s.spoofMccMnc } }
        interceptSub("getMncString") { s, e -> e.mnc.takeIf { s.spoofMccMnc } }
        interceptSub("getMcc") { s, e -> e.mcc.toIntOrNull().takeIf { s.spoofMccMnc } }
        interceptSub("getMnc") { s, e -> e.mnc.toIntOrNull().takeIf { s.spoofMccMnc } }
    }

    private fun hookSystemProperties(classLoader: ClassLoader, pkg: String) {
        val propClass = runCatching {
            classLoader.loadClass("android.os.SystemProperties")
        }.getOrNull() ?: return

        hookAll(propClass, "get") { chain ->
            val key = chain.args.firstOrNull() as? String
            if (key != null && key.startsWith("gsm.")) {
                val state = currentState()
                if (state.entries.isNotEmpty()) {
                    val ordered = state.entries.values.sortedBy { it.slotIndex }
                    val primary = state.primaryEntry()
                    if (primary != null) {
                        val spoofed: String? = when (key) {
                            "gsm.sim.operator.iso-country" -> ordered.joinToString(",") { it.iso }
                            "gsm.sim.operator.alpha" -> ordered.joinToString(",") { it.carrier }
                                .takeIf { ordered.any { e -> e.carrier.isNotBlank() } }
                            "gsm.sim.operator.numeric" ->
                                if (state.spoofMccMnc) ordered.joinToString(",") { it.mccMnc } else null
                            "gsm.operator.iso-country" ->
                                if (state.spoofNetwork) primary.iso else null
                            "gsm.operator.alpha" ->
                                if (state.spoofNetwork && primary.carrier.isNotBlank()) primary.carrier else null
                            "gsm.operator.numeric" ->
                                if (state.spoofNetwork && state.spoofMccMnc) primary.mccMnc else null
                            else -> null
                        }
                        if (spoofed != null) {
                            verbose(state, pkg, "SysProp[$key] -> $spoofed")
                            return@hookAll spoofed
                        }
                    }
                }
            }
            chain.proceed()
        }
    }

    private fun hookConfigurationAndLocale(pkg: String) {
        val initial = currentState()
        if (initial.regionMasterOn && pkg in initial.enrolledApps && initial.primaryLocale.isNotBlank()) {
            val locale = Locale.forLanguageTag(initial.primaryLocale)
            if (locale.language.isNotBlank()) runCatching { Locale.setDefault(locale) }
        }

        hookAll(ContextWrapper::class.java, "attachBaseContext") { chain ->
            val base = chain.args.firstOrNull() as? Context ?: return@hookAll chain.proceed()
            val state = currentState()
            val primary = state.primaryEntry()
            val applyMccMnc = state.spoofMccMnc && primary != null
            val applyLocale = state.regionMasterOn && pkg in state.enrolledApps && state.primaryLocale.isNotBlank()
            if (!applyMccMnc && !applyLocale) return@hookAll chain.proceed()

            val config = Configuration(base.resources.configuration)
            if (applyMccMnc && primary != null) {
                applyMccMncToConfig(config, primary)
            }
            if (applyLocale) {
                val locale = Locale.forLanguageTag(state.primaryLocale)
                if (locale.language.isNotBlank()) {
                    Locale.setDefault(locale)
                    config.setLocales(LocaleList(locale))
                }
            }
            val wrapped = base.createConfigurationContext(config)
            chain.proceed(arrayOf(wrapped))
        }

        hookAll(Resources::class.java, "getConfiguration") { chain ->
            val cfg = chain.proceed() as? Configuration ?: return@hookAll null
            val state = currentState()
            val primary = state.primaryEntry()
            if (state.spoofMccMnc && primary != null) {
                applyMccMncToConfig(cfg, primary)
            }
            cfg
        }
    }

    private fun applyMccMncToConfig(config: Configuration, entry: SimSpoofEntry) {
        entry.mcc.toIntOrNull()?.takeIf { it > 0 }?.let { config.mcc = it }
        entry.mnc.toIntOrNull()?.let { mnc ->
            config.mnc = if (mnc == 0) Configuration.MNC_ZERO else mnc
        }
    }

    private fun hookTimeZone(pkg: String) {
        val interceptor = XposedInterface.Hooker { chain ->
            val state = currentState()
            if (state.spoofTimeZone) {
                val primary = state.primaryEntry()
                val tzId = primary?.let { MccUtil.timeZoneForCountry(it.iso) }
                if (tzId != null) {
                    verbose(state, pkg, "TimeZone -> $tzId")
                    return@Hooker TimeZone.getTimeZone(tzId)
                }
            }
            chain.proceed()
        }
        hookAll(TimeZone::class.java, "getDefault", interceptor)
        hookAll(TimeZone::class.java, "getDefaultRef", interceptor)
    }
}
