package com.eigenlux.roamer.core

import android.annotation.SuppressLint
import android.content.Context
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import android.util.Log
import com.eigenlux.roamer.R
import com.eigenlux.roamer.data.SimSpoofEntry
import com.eigenlux.roamer.data.SpoofConfigStore

/**
 * Enumerates active SIMs (or a virtual SIM slot on SIM-less devices) and persists
 * libxposed API 102 spoofing rules in [SpoofConfigStore].
 */
object CarrierConfigController {

    private const val TAG = "RoamerCtl"
    const val VIRTUAL_SUB_ID = 1

    /**
     * Result status for carrier spoofing operations.
     */
    data class Result(
        val ok: Boolean,
        val output: String,
        val total: Int = 1,
        val succeeded: Int = if (ok) 1 else 0,
    ) {
        val partial: Boolean get() = succeeded in 1 until total

        /**
         * Merges the results of two consecutive operations into one report.
         */
        operator fun plus(other: Result): Result = Result(
            ok = ok && other.ok,
            output = "$output\n${other.output}",
            total = total + other.total,
            succeeded = succeeded + other.succeeded,
        )
    }

    /**
     * Enumerates active SIM slots and overlays any active spoof entries from [SpoofConfigStore].
     * When no physical SIM is detected, exposes a virtual Slot 1 so SIM-less / Wi-Fi devices
     * can still configure and apply full LSPosed spoofing.
     */
    @SuppressLint("MissingPermission")
    fun loadSims(ctx: Context): List<SimInfo> {
        val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
        val subs = runCatching { sm.activeSubscriptionInfoList }.getOrNull().orEmpty()
        val state = SpoofConfigStore.load(ctx)

        if (subs.isEmpty()) {
            val spoof = state.bySubId(VIRTUAL_SUB_ID) ?: state.primaryEntry()
            if (state.defaultSubId != VIRTUAL_SUB_ID) {
                runCatching { SpoofConfigStore.save(ctx, state.copy(defaultSubId = VIRTUAL_SUB_ID)) }
            }
            return listOf(
                SimInfo(
                    slot = 1,
                    subId = VIRTUAL_SUB_ID,
                    carrierName = spoof?.carrier.orEmpty(),
                    countryIso = spoof?.iso.orEmpty(),
                    mcc = if (spoof != null && state.spoofMccMnc) spoof.mcc else "",
                    mnc = if (spoof != null && state.spoofMccMnc) spoof.mnc else "",
                    iccId = "",
                    realCountryIso = "",
                    realCarrierName = "",
                    overridden = spoof != null,
                    isDefaultSub = false,
                    virtual = true,
                ),
            )
        }

        val defaultSubId = if (subs.size >= 2) {
            runCatching { SubscriptionManager.getDefaultSubscriptionId() }
                .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        } else {
            subs.firstOrNull()?.subscriptionId ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
        }

        if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID && state.defaultSubId != defaultSubId) {
            runCatching { SpoofConfigStore.save(ctx, state.copy(defaultSubId = defaultSubId)) }
        }

        return subs.map { info ->
            val subId = info.subscriptionId
            val tm = tmFor(ctx, subId)
            val op = tm.simOperator.orEmpty()
            val realMcc = op.take(3)
            val realMnc = if (op.length > 3) op.substring(3) else ""
            val realIso = MccUtil.countryFromMcc(op).ifBlank { tm.simCountryIso.orEmpty().lowercase() }
            val realCarrier = runCatching { tm.simCarrierIdName?.toString().orEmpty() }
                .getOrDefault("")
                .ifBlank { tm.simOperatorName.ifBlank { info.carrierName?.toString().orEmpty() } }

            val spoof = state.bySubId(subId)
            val overridden = spoof != null
            val effectiveIso = spoof?.iso ?: realIso
            val effectiveCarrier = spoof?.carrier?.ifBlank { realCarrier } ?: realCarrier
            val effectiveMcc = if (spoof != null && state.spoofMccMnc) spoof.mcc else realMcc
            val effectiveMnc = if (spoof != null && state.spoofMccMnc) spoof.mnc else realMnc

            SimInfo(
                slot = info.simSlotIndex + 1,
                subId = subId,
                carrierName = effectiveCarrier,
                countryIso = effectiveIso,
                mcc = effectiveMcc,
                mnc = effectiveMnc,
                iccId = info.iccId.orEmpty(),
                realCountryIso = realIso,
                realCarrierName = realCarrier,
                overridden = overridden,
                isDefaultSub = subs.size >= 2 && subId == defaultSubId,
                virtual = false,
            )
        }
    }

    fun setOverride(
        ctx: Context,
        subId: Int,
        iso: String?,
        name: String?,
        mccOverride: String? = null,
        mncOverride: String? = null,
    ): Result = setOverrideAll(ctx, listOf(subId), iso, name, mccOverride, mncOverride)

    fun restore(ctx: Context, subId: Int): Result = restoreAll(ctx, listOf(subId))

    /**
     * Saves spoof entries for [subIds] with ISO, carrier name, and either custom or auto-derived MCC/MNC.
     */
    @SuppressLint("MissingPermission")
    fun setOverrideAll(
        ctx: Context,
        subIds: List<Int>,
        iso: String?,
        name: String?,
        mccOverride: String? = null,
        mncOverride: String? = null,
    ): Result {
        if (subIds.isEmpty()) return Result(false, ctx.getString(R.string.err_no_target_sim))
        val wantIso = iso?.trim()?.lowercase(java.util.Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: return Result(false, ctx.getString(R.string.result_fail, ctx.getString(R.string.op_override), "empty ISO"))
        val cleanName = name?.trim().orEmpty()
        val op = ctx.getString(R.string.op_override)

        return runCatching {
            val sm = ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val slotBySub = runCatching { sm.activeSubscriptionInfoList }.getOrNull().orEmpty()
                .associate { it.subscriptionId to it.simSlotIndex }
            val cleanMcc = mccOverride?.trim()?.takeIf { it.length == 3 && it.all(Char::isDigit) }
                ?: MccUtil.mccForCountry(wantIso)
            val cleanMnc = mncOverride?.trim()?.takeIf { it.length in 2..3 && it.all(Char::isDigit) }
                ?: MccUtil.mncForCarrier(wantIso, cleanName)

            SpoofConfigStore.update(ctx) { cur ->
                val nextEntries = cur.entries.toMutableMap()
                for ((idx, subId) in subIds.withIndex()) {
                    nextEntries[subId] = SimSpoofEntry(
                        subId = subId,
                        slotIndex = slotBySub[subId] ?: idx,
                        iso = wantIso,
                        carrier = cleanName,
                        mcc = cleanMcc,
                        mnc = cleanMnc,
                    )
                }
                cur.copy(entries = nextEntries)
            }

            val detail = "iso='$wantIso' mcc/mnc='$cleanMcc/$cleanMnc' name='${cleanName.ifBlank { "-" }}'"
            val msg = if (subIds.size == 1) {
                ctx.getString(R.string.result_single_success, op, detail)
            } else {
                ctx.getString(R.string.result_all_success, op, subIds.size, detail)
            }
            Result(ok = true, output = msg, total = subIds.size, succeeded = subIds.size)
        }.getOrElse { fail(ctx, op, it) }
    }

    /**
     * Removes spoof entries for [subIds].
     */
    fun restoreAll(ctx: Context, subIds: List<Int>): Result =
        revertAll(ctx, subIds, clearEverything = false, opRes = R.string.op_restore, detailRes = R.string.detail_iso_restored)

    /**
     * Clears all stored spoof entries unconditionally.
     */
    fun clearAll(ctx: Context, subIds: List<Int>): Result =
        revertAll(ctx, subIds, clearEverything = true, opRes = R.string.op_clear, detailRes = R.string.detail_layer_cleared)

    private fun revertAll(
        ctx: Context,
        subIds: List<Int>,
        clearEverything: Boolean,
        opRes: Int,
        detailRes: Int,
    ): Result {
        if (!clearEverything && subIds.isEmpty()) return Result(false, ctx.getString(R.string.err_no_target_sim))
        val op = ctx.getString(opRes)
        val count = subIds.size.coerceAtLeast(1)
        return runCatching {
            SpoofConfigStore.update(ctx) { cur ->
                if (clearEverything) cur.copy(entries = emptyMap())
                else cur.copy(entries = cur.entries - subIds.toSet())
            }
            val detail = ctx.getString(detailRes)
            val msg = if (count == 1) {
                ctx.getString(R.string.result_single_success, op, detail)
            } else {
                ctx.getString(R.string.result_all_success, op, count, detail)
            }
            Result(ok = true, output = msg, total = count, succeeded = count)
        }.getOrElse { fail(ctx, op, it) }
    }

    private fun tmFor(ctx: Context, subId: Int): TelephonyManager =
        (ctx.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager)
            .createForSubscriptionId(subId)

    private fun fail(ctx: Context, op: String, t: Throwable): Result {
        Log.e(TAG, "$op failed", t)
        val cause = generateSequence(t) { it.cause }.last()
        return Result(false, ctx.getString(R.string.result_fail, op, cause.message ?: cause.javaClass.simpleName))
    }
}
