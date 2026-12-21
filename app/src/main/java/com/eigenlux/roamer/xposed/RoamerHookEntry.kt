package com.eigenlux.roamer.xposed

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.os.LocaleList
import android.telephony.SubscriptionInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import com.eigenlux.roamer.BuildConfig
import com.eigenlux.roamer.data.SimSpoofEntry
import com.eigenlux.roamer.data.SpoofConfigStore
import com.eigenlux.roamer.data.SpoofState
import com.eigenlux.roamer.data.SpoofStateCodec
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XSharedPreferences
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.Locale

/**
 * Main LSPosed entry point.
 *
 * - Inside Roamer's own process: activates [ModuleStatus] without spoofing telephony, so Roamer
 *   always sees the real hardware SIM state.
 * - Inside scoped target apps: spoofs TelephonyManager, SubscriptionInfo, SystemProperties, and
 *   (when enrolled) per-app Locale according to [SpoofConfigStore].
 */
class RoamerHookEntry : IXposedHookLoadPackage {

    @Volatile
    private var cachedState: SpoofState = SpoofState()

    @Volatile
    private var prefsLoaded = false

    private var prefs: XSharedPreferences? = null

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName == BuildConfig.APPLICATION_ID) {
            hookSelf(lpparam.classLoader)
            return
        }

        val xPrefs = XSharedPreferences(BuildConfig.APPLICATION_ID, SpoofConfigStore.PREFS_NAME)
        prefs = xPrefs
        reloadState(force = true)

        hookTelephonyManager(lpparam.classLoader)
        hookSubscriptionInfo(lpparam.classLoader)
        hookSystemProperties(lpparam.classLoader)
        hookAppLocale(lpparam.packageName)
    }

    private fun hookSelf(classLoader: ClassLoader) {
        runCatching {
            XposedHelpers.findAndHookMethod(
                ModuleStatus::class.java.name,
                classLoader,
                "isActive",
                XC_MethodReplacement.returnConstant(true),
            )
            XposedHelpers.findAndHookMethod(
                ModuleStatus::class.java.name,
                classLoader,
                "xposedVersion",
                XC_MethodReplacement.returnConstant(XposedBridge.getXposedVersion()),
            )
        }.onFailure { XposedBridge.log("Roamer: hookSelf failed: $it") }
    }

    private fun currentState(): SpoofState {
        reloadState(force = false)
        return cachedState
    }

    private fun reloadState(force: Boolean) {
        val p = prefs ?: return
        if (!prefsLoaded || force || p.hasFileChanged()) {
            runCatching {
                p.reload()
                cachedState = SpoofStateCodec.decode(p.getString(SpoofConfigStore.KEY_STATE_JSON, null))
                prefsLoaded = true
            }
        }
    }

    private fun resolveForTelephony(
        state: SpoofState,
        param: XC_MethodHook.MethodHookParam,
        argIsSlot: Boolean = false,
    ): SimSpoofEntry? {
        if (state.entries.isEmpty()) return null
        val firstInt = param.args.firstOrNull() as? Int
        if (firstInt != null && firstInt >= 0) {
            return if (argIsSlot) {
                state.resolve(slotIndex = firstInt)
            } else {
                state.resolve(subId = firstInt)
            }
        }
        val instanceSubId = param.thisObject?.let { obj ->
            runCatching { XposedHelpers.getIntField(obj, "mSubId") }
                .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        }?.takeIf { it >= 0 && it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
        return state.resolve(subId = instanceSubId)
    }

    private fun hookTelephonyManager(classLoader: ClassLoader) {
        val tmClass = runCatching {
            XposedHelpers.findClass(TelephonyManager::class.java.name, classLoader)
        }.getOrNull() ?: return

        fun hookMethod(name: String, argIsSlot: Boolean = false, valueOf: (SpoofState, SimSpoofEntry) -> Any?) {
            runCatching {
                XposedBridge.hookAllMethods(
                    tmClass,
                    name,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val state = currentState()
                            val entry = resolveForTelephony(state, param, argIsSlot) ?: return
                            valueOf(state, entry)?.let { param.result = it }
                        }
                    },
                )
            }
        }

        // SIM country ISO
        hookMethod("getSimCountryIso") { _, e -> e.iso }
        hookMethod("getSimCountryIsoForPhone", argIsSlot = true) { _, e -> e.iso }

        // SIM carrier display name
        hookMethod("getSimOperatorName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        hookMethod("getSimOperatorNameForPhone", argIsSlot = true) { _, e -> e.carrier.takeIf { it.isNotBlank() } }

        // SIM MCC/MNC
        hookMethod("getSimOperator") { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }
        hookMethod("getSimOperatorNumeric") { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }
        hookMethod("getSimOperatorNumericForPhone", argIsSlot = true) { s, e -> e.mccMnc.takeIf { s.spoofMccMnc } }

        // Network country ISO & operator info
        hookMethod("getNetworkCountryIso", argIsSlot = true) { s, e -> e.iso.takeIf { s.spoofNetwork } }
        hookMethod("getNetworkOperator") { s, e -> e.mccMnc.takeIf { s.spoofNetwork && s.spoofMccMnc } }
        hookMethod("getNetworkOperatorName") { s, e ->
            e.carrier.takeIf { s.spoofNetwork && it.isNotBlank() }
        }
    }

    private fun hookSubscriptionInfo(classLoader: ClassLoader) {
        val subInfoClass = runCatching {
            XposedHelpers.findClass(SubscriptionInfo::class.java.name, classLoader)
        }.getOrNull() ?: return

        fun resolve(state: SpoofState, obj: Any?): SimSpoofEntry? {
            if (state.entries.isEmpty() || obj == null) return null
            val subId = runCatching { (obj as SubscriptionInfo).subscriptionId }.getOrNull()
            val slot = runCatching { (obj as SubscriptionInfo).simSlotIndex }.getOrNull()
            return state.resolve(subId = subId, slotIndex = slot)
        }

        fun hookSub(name: String, valueOf: (SpoofState, SimSpoofEntry) -> Any?) {
            runCatching {
                XposedBridge.hookAllMethods(
                    subInfoClass,
                    name,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val state = currentState()
                            val entry = resolve(state, param.thisObject) ?: return
                            valueOf(state, entry)?.let { param.result = it }
                        }
                    },
                )
            }
        }

        hookSub("getCountryIso") { _, e -> e.iso }
        hookSub("getCarrierName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        hookSub("getDisplayName") { _, e -> e.carrier.takeIf { it.isNotBlank() } }
        hookSub("getMccString") { s, e -> e.mcc.takeIf { s.spoofMccMnc } }
        hookSub("getMncString") { s, e -> e.mnc.takeIf { s.spoofMccMnc } }
        hookSub("getMcc") { s, e -> e.mcc.toIntOrNull().takeIf { s.spoofMccMnc } }
        hookSub("getMnc") { s, e -> e.mnc.toIntOrNull().takeIf { s.spoofMccMnc } }
    }

    private fun hookSystemProperties(classLoader: ClassLoader) {
        val propClass = runCatching {
            XposedHelpers.findClass("android.os.SystemProperties", classLoader)
        }.getOrNull() ?: return

        runCatching {
            XposedBridge.hookAllMethods(
                propClass,
                "get",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val key = param.args.firstOrNull() as? String ?: return
                        if (!key.startsWith("gsm.")) return
                        val state = currentState()
                        if (state.entries.isEmpty()) return
                        val ordered = state.entries.values.sortedBy { it.slotIndex }
                        val primary = state.primaryEntry() ?: return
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
                        if (spoofed != null) param.result = spoofed
                    }
                },
            )
        }
    }

    private fun hookAppLocale(packageName: String) {
        val state = currentState()
        if (!state.regionMasterOn || packageName !in state.enrolledApps || state.primaryLocale.isBlank()) {
            return
        }
        val targetLocale = Locale.forLanguageTag(state.primaryLocale)
        if (targetLocale.language.isBlank()) return

        runCatching { Locale.setDefault(targetLocale) }

        runCatching {
            XposedHelpers.findAndHookMethod(
                ContextWrapper::class.java,
                "attachBaseContext",
                Context::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val base = param.args.firstOrNull() as? Context ?: return
                        val latest = currentState()
                        if (!latest.regionMasterOn || packageName !in latest.enrolledApps || latest.primaryLocale.isBlank()) {
                            return
                        }
                        val locale = Locale.forLanguageTag(latest.primaryLocale)
                        if (locale.language.isBlank()) return
                        Locale.setDefault(locale)
                        val config = Configuration(base.resources.configuration)
                        config.setLocales(LocaleList(locale))
                        param.args[0] = base.createConfigurationContext(config)
                    }
                },
            )
        }
    }
}
