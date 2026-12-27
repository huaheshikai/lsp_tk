package com.eigenlux.roamer.core

import android.content.SharedPreferences
import com.eigenlux.roamer.ablab.AbLab
import com.eigenlux.roamer.playback.HoldSpeed
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Collections
import java.util.TreeSet

/** An import is parsed and compared without writing anything. Only reviewed changes are applied. */
class SettingsBackup private constructor(
    changes: Map<String, Any>,
    current: JSONObject,
) {
    @JvmField
    val changes: Map<String, Any> = Collections.unmodifiableMap(changes)

    // Hold only affected keys while the settings activity is open. No rollback file on disk.
    private val previous: Map<String, Any>

    init {
        val old = LinkedHashMap<String, Any>()
        for (key in this.changes.keys) {
            var value: Any? = current.opt(key)
            if (Prefs.AB_PINS == key) {
                val set = pins(value)
                value = if (set == null) emptySet<String>() else Collections.unmodifiableSet(set)
            } else if (OVERRIDES == key) {
                val overrides = current.optJSONObject(key)
                val frozen = LinkedHashMap<String, Any?>()
                if (overrides != null) {
                    val it = overrides.keys()
                    while (it.hasNext()) {
                        val flag = it.next()
                        frozen[flag] = overrides.opt(flag)
                    }
                }
                value = JSONObject(frozen)
            } else if (value is Number) {
                value = if (Prefs.OLD_VIDEO_DAYS == key || Prefs.OLD_VIDEO_HOURS == key) {
                    value.toInt()
                } else {
                    value.toLong()
                }
            }
            if (value != null) old[key] = value
        }
        previous = Collections.unmodifiableMap(old)
    }

    fun stillCurrent(now: JSONObject): Boolean {
        for ((key, value) in previous) {
            if (!matches(now, key, value)) return false
        }
        return previous.size == changes.size
    }

    /** Undo is another reviewed import. A setting edited in the meantime belongs to the user. */
    fun undo(now: JSONObject): SettingsBackup {
        val restore = LinkedHashMap<String, Any>()
        for ((key, value) in previous) {
            if (matches(now, key, changes[key])) restore[key] = value
        }
        return SettingsBackup(restore, now)
    }

    @Suppress("UNCHECKED_CAST")
    fun write(preferences: SharedPreferences?): Boolean {
        if (preferences == null) return false
        val overrides = changes[OVERRIDES] as? JSONObject
        if (overrides != null && !AbLab.validOverrides(overrides)) return false
        val editor = preferences.edit()
        for ((key, value) in changes) {
            when {
                Prefs.AB_PINS == key -> editor.putStringSet(key, value as Set<String>)
                value is Boolean -> editor.putBoolean(key, value)
                value is String -> editor.putString(key, value)
                value is Int -> editor.putInt(key, value)
                value is Long -> editor.putLong(key, value)
            }
        }
        if (!editor.commit()) return false
        return overrides == null || AbLab.importOverrides(overrides)
    }

    companion object {
        const val LIMIT = 1 shl 20
        const val OVERRIDES = "ab_lab_overrides"

        private fun matches(now: JSONObject, key: String, expected: Any?): Boolean {
            if (expected == null) return false
            val current = now.opt(key)
            if (OVERRIDES == key) {
                return expected is JSONObject && sameOverrides(now.optJSONObject(key), expected)
            }
            if (Prefs.AB_PINS == key) return expected == pins(current)
            if (expected is Number && current is Number) {
                return expected.toLong() == current.toLong()
            }
            return expected == current
        }

        @JvmStatic
        fun parse(text: String?, current: JSONObject): SettingsBackup? {
            if (text.isNullOrEmpty() || text.length > LIMIT || text.indexOf('\u0000') >= 0) return null
            return try {
                var trimmed = text.trim()
                if (trimmed.startsWith("\uFEFF")) trimmed = trimmed.substring(1)
                val tokens = JSONTokener(trimmed)
                val value = tokens.nextValue()
                if (value !is JSONObject || tokens.nextClean().code != 0) return null
                val moduleName = value.opt("module")
                if (moduleName != "TiktokPatchXposed" && moduleName != "Roamer") return null
                if (value.has("version") && value.opt("version") != 1) return null
                if (!SettingsMigration.expand(value)) return null
                if (value.has(Prefs.GHOST_STORIES) && !value.has(Prefs.GHOST_HIGHLIGHTS)) {
                    value.put(Prefs.GHOST_HIGHLIGHTS, value.opt(Prefs.GHOST_STORIES))
                }
                var recognized = false
                val changes = LinkedHashMap<String, Any>()
                val it = value.keys()
                while (it.hasNext()) {
                    val key = it.next()
                    if (key == "module" || key == "version") continue
                    val before = current.opt(key)
                    var after: Any? = value.opt(key)
                    if (OVERRIDES == key) {
                        if (after !is JSONObject || !AbLab.validOverrides(after)) return null
                        recognized = true
                        if (!sameOverrides(current.optJSONObject(key), after)) changes[key] = after
                        continue
                    }
                    if (before == null) continue
                    recognized = true
                    if (Prefs.AB_PINS == key) {
                        val parsedPins = pins(after) ?: return null
                        if (parsedPins != pins(before)) changes[key] = Collections.unmodifiableSet(parsedPins)
                        continue
                    }
                    when (before) {
                        is Boolean -> if (after !is Boolean) return null
                        is String -> {
                            if (after !is String) return null
                            if (Prefs.FEED_LANGUAGES == key) {
                                after = FeedLanguages.normalize(after) ?: return null
                            } else if (Prefs.REGION == key || Prefs.FEED_REGION == key) {
                                val code = after.trim()
                                after = Regions.normalize(code)
                                if (code.isNotEmpty() && after == "") return null
                            }
                        }
                        is Number -> {
                            if (after !is Int && after !is Long) return null
                            val number = (after as Number).toLong()
                            if (number < 0) return null
                            if (Prefs.HOLD_SPEED == key && !HoldSpeed.valid(number)) return null
                            after = if (Prefs.OLD_VIDEO_HOURS == key || Prefs.OLD_VIDEO_DAYS == key) {
                                if (number > Int.MAX_VALUE || (number == 0L && Prefs.OLD_VIDEO_DAYS == key)) return null
                                number.toInt()
                            } else {
                                number
                            }
                            if (before.toLong() == number) continue
                        }
                        else -> return null
                    }
                    if (after != null && before != after) changes[key] = after
                }
                if (recognized) SettingsBackup(changes, current) else null
            } catch (_: JSONException) {
                null
            } catch (_: StackOverflowError) {
                null
            }
        }

        @JvmStatic
        fun validPin(key: String?): Boolean {
            if (key == null || key.length > 1024 || key.trim().isEmpty()) return false
            for (ch in key) if (Character.isISOControl(ch)) return false
            return true
        }

        private fun pins(data: Any?): Set<String>? {
            if (data !is JSONArray) return null
            val result = TreeSet<String>()
            for (i in 0 until data.length()) {
                val value = data.opt(i)
                if (value !is String || !validPin(value)) return null
                result.add(value)
            }
            return result
        }

        private fun sameOverrides(old: JSONObject?, values: JSONObject): Boolean {
            if (old == null) return values.length() == 0
            if (old.length() != values.length()) return false
            val it = values.keys()
            while (it.hasNext()) {
                val key = it.next()
                if (values.opt(key) != old.opt(key)) return false
            }
            return true
        }
    }
}
