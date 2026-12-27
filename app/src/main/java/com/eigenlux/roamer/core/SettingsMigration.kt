package com.eigenlux.roamer.core

import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

/** Split old switches without changing an explicit choice made in a newer version. */
object SettingsMigration {
    @JvmStatic
    fun validAction(value: Any?): Boolean = value == "like" || value == "comments" || value == "none"

    private fun action(disabled: Boolean): String = if (disabled) "none" else "like"

    /** Keep the original keys available if the user switches back to their older module. */
    @JvmStatic
    fun upgrade(prefs: SharedPreferences) {
        var edit: SharedPreferences.Editor? = null
        if (prefs.contains(Prefs.EXTRA_FEATURES)) {
            var previous = false
            for (key in Prefs.EXTRA_GROUPS) {
                if (prefs.contains(key)) continue
                if (edit == null) {
                    edit = prefs.edit()
                    previous = legacySwitch(prefs, Prefs.EXTRA_FEATURES)
                }
                edit.putBoolean(key, previous)
            }
        }
        if (!prefs.contains(Prefs.FILTER_LANGUAGE) && prefs.contains(Prefs.HIDE_SPOOF_REGION)) {
            if (edit == null) edit = prefs.edit()
            edit.putBoolean(Prefs.FILTER_LANGUAGE, legacySwitch(prefs, Prefs.HIDE_SPOOF_REGION))
        }
        if (!prefs.contains(Prefs.DOUBLE_TAP_ACTION) && prefs.contains(Prefs.NO_DOUBLE_TAP_LIKE)) {
            if (edit == null) edit = prefs.edit()
            edit.putString(Prefs.DOUBLE_TAP_ACTION, action(legacySwitch(prefs, Prefs.NO_DOUBLE_TAP_LIKE)))
        }
        edit?.apply()
    }

    private fun legacySwitch(prefs: SharedPreferences, key: String): Boolean = try {
        prefs.getBoolean(key, false)
    } catch (_: ClassCastException) {
        Prefs.NO_DOUBLE_TAP_LIKE == key
    }

    @JvmStatic
    fun readAction(prefs: SharedPreferences): String = try {
        val value = prefs.getString(Prefs.DOUBLE_TAP_ACTION, "like")
        if (validAction(value)) value!! else "none"
    } catch (_: ClassCastException) {
        "none"
    }

    /** Expand before comparing with the live export. A partial backup touches only keys it names. */
    @JvmStatic
    @Throws(JSONException::class)
    fun expand(input: JSONObject): Boolean {
        if (input.has(Prefs.EXTRA_FEATURES)) {
            val value = input.remove(Prefs.EXTRA_FEATURES)
            if (value !is Boolean) return false
            for (key in Prefs.EXTRA_GROUPS) {
                if (!input.has(key)) input.put(key, value)
            }
        }
        if (input.has(Prefs.HIDE_SPOOF_REGION)) {
            val old = input.remove(Prefs.HIDE_SPOOF_REGION)
            if (old !is Boolean) return false
            if (!input.has(Prefs.FILTER_LANGUAGE)) input.put(Prefs.FILTER_LANGUAGE, old)
        }
        if (input.has(Prefs.NO_DOUBLE_TAP_LIKE)) {
            val disabled = input.remove(Prefs.NO_DOUBLE_TAP_LIKE)
            if (disabled !is Boolean) return false
            if (!input.has(Prefs.DOUBLE_TAP_ACTION)) {
                input.put(Prefs.DOUBLE_TAP_ACTION, action(disabled))
            }
        }
        return !input.has(Prefs.DOUBLE_TAP_ACTION) || validAction(input.opt(Prefs.DOUBLE_TAP_ACTION))
    }
}
