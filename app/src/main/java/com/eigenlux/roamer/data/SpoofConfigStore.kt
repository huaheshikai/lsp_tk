package com.eigenlux.roamer.data

import android.content.Context
import android.content.SharedPreferences
import com.eigenlux.roamer.xposed.ModuleStatus
import org.json.JSONArray
import org.json.JSONObject

/**
 * Spoofed identity for a single SIM subscription/slot.
 */
data class SimSpoofEntry(
    val subId: Int,
    val slotIndex: Int,
    val iso: String,
    val carrier: String,
    val mcc: String,
    val mnc: String,
) {
    val mccMnc: String get() = "$mcc$mnc"
}

/**
 * Full libxposed API 102 spoofing state shared between the Roamer UI and hooked target apps.
 */
data class SpoofState(
    val spoofMccMnc: Boolean = true,
    val spoofNetwork: Boolean = true,
    val spoofTimeZone: Boolean = true,
    val hideCellInfo: Boolean = false,
    val verboseLog: Boolean = false,
    val regionMasterOn: Boolean = false,
    val primaryLocale: String = "",
    val defaultSubId: Int = -1,
    val enrolledApps: Set<String> = emptySet(),
    val entries: Map<Int, SimSpoofEntry> = emptyMap(),
) {
    fun bySubId(subId: Int): SimSpoofEntry? = entries[subId]

    fun bySlot(slotIndex: Int): SimSpoofEntry? =
        entries.values.firstOrNull { it.slotIndex == slotIndex }

    fun primaryEntry(): SimSpoofEntry? =
        entries[defaultSubId] ?: entries.values.minByOrNull { it.slotIndex }

    fun resolve(subId: Int? = null, slotIndex: Int? = null): SimSpoofEntry? {
        if (subId != null && subId >= 0) {
            entries[subId]?.let { return it }
        }
        if (slotIndex != null && slotIndex >= 0) {
            bySlot(slotIndex)?.let { return it }
        }
        return primaryEntry()
    }
}

/**
 * Pure JSON encoder/decoder for [SpoofState], shared by UI persistence and RemotePreferences reader.
 */
object SpoofStateCodec {

    fun encode(state: SpoofState): String {
        val root = JSONObject()
        root.put("spoofMccMnc", state.spoofMccMnc)
        root.put("spoofNetwork", state.spoofNetwork)
        root.put("spoofTimeZone", state.spoofTimeZone)
        root.put("hideCellInfo", state.hideCellInfo)
        root.put("verboseLog", state.verboseLog)
        root.put("regionMasterOn", state.regionMasterOn)
        root.put("primaryLocale", state.primaryLocale)
        root.put("defaultSubId", state.defaultSubId)
        root.put("enrolledApps", JSONArray(state.enrolledApps.sorted()))
        val entriesArr = JSONArray()
        state.entries.values.sortedBy { it.slotIndex }.forEach { e ->
            entriesArr.put(
                JSONObject()
                    .put("subId", e.subId)
                    .put("slotIndex", e.slotIndex)
                    .put("iso", e.iso)
                    .put("carrier", e.carrier)
                    .put("mcc", e.mcc)
                    .put("mnc", e.mnc),
            )
        }
        root.put("entries", entriesArr)
        return root.toString()
    }

    fun decode(raw: String?): SpoofState {
        if (raw.isNullOrBlank()) return SpoofState()
        return runCatching {
            val root = JSONObject(raw)
            val enrolled = buildSet {
                val arr = root.optJSONArray("enrolledApps")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        arr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val entries = linkedMapOf<Int, SimSpoofEntry>()
            val arr = root.optJSONArray("entries")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val subId = obj.optInt("subId", -1)
                    val iso = obj.optString("iso", "").lowercase(java.util.Locale.ROOT)
                    if (subId < 0 || iso.isBlank()) continue
                    entries[subId] = SimSpoofEntry(
                        subId = subId,
                        slotIndex = obj.optInt("slotIndex", 0),
                        iso = iso,
                        carrier = obj.optString("carrier", ""),
                        mcc = obj.optString("mcc", "001"),
                        mnc = obj.optString("mnc", "01"),
                    )
                }
            }
            SpoofState(
                spoofMccMnc = root.optBoolean("spoofMccMnc", true),
                spoofNetwork = root.optBoolean("spoofNetwork", true),
                spoofTimeZone = root.optBoolean("spoofTimeZone", true),
                hideCellInfo = root.optBoolean("hideCellInfo", false),
                verboseLog = root.optBoolean("verboseLog", false),
                regionMasterOn = root.optBoolean("regionMasterOn", false),
                primaryLocale = root.optString("primaryLocale", ""),
                defaultSubId = root.optInt("defaultSubId", -1),
                enrolledApps = enrolled,
                entries = entries,
            )
        }.getOrDefault(SpoofState())
    }
}

/**
 * Dual-write store: persists to local private SharedPreferences (always available even before the
 * framework binds) and mirrors to libxposed API 102 RemotePreferences for hooked target processes.
 */
object SpoofConfigStore {
    const val PREFS_NAME = "roamer_spoof_prefs"
    const val KEY_STATE_JSON = "spoof_state_json"

    private fun localPrefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(ctx: Context): SpoofState {
        val raw = localPrefs(ctx).getString(KEY_STATE_JSON, null)
            ?: ModuleStatus.remotePreferences(PREFS_NAME)?.getString(KEY_STATE_JSON, null)
        return SpoofStateCodec.decode(raw)
    }

    fun save(ctx: Context, state: SpoofState) {
        val encoded = SpoofStateCodec.encode(state)
        localPrefs(ctx).edit().putString(KEY_STATE_JSON, encoded).apply()
        ModuleStatus.remotePreferences(PREFS_NAME)
            ?.edit()?.putString(KEY_STATE_JSON, encoded)?.apply()
    }

    fun syncToRemote(ctx: Context) {
        val encoded = localPrefs(ctx).getString(KEY_STATE_JSON, null) ?: return
        ModuleStatus.remotePreferences(PREFS_NAME)
            ?.edit()?.putString(KEY_STATE_JSON, encoded)?.apply()
    }

    fun update(ctx: Context, transform: (SpoofState) -> SpoofState): SpoofState {
        val next = transform(load(ctx))
        save(ctx, next)
        return next
    }
}
