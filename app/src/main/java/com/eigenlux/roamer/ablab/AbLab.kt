package com.eigenlux.roamer.ablab

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.SafeMode
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileWriter
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.Collections
import java.util.TreeMap
import java.util.concurrent.ConcurrentHashMap

/**
 * Storage, live observation, TikTok ConfigItem catalogue discovery, JSON object conversion and
 * 3-crash holdback for user-configured A/B experiment flags ("Developer settings (A/B)").
 *
 * Overrides are stored as "T:value" where T is one of Z (bool), I (int), J (long), F (float),
 * D (double), S (string) or O (JSON object). Non-main sources use a key prefix ("live:").
 */
object AbLab {
    const val FILE = "tiktokpatchxposed_ab_lab"
    const val LIVE_PREFIX = "live:"
    private const val REGISTRY_FINGERPRINT = "long_press_speed_up_enable"
    private const val REGISTRY_FALLBACK = "feed_support_3x_speed"
    private const val CONFIG_ITEM = "com.bytedance.ies.abmock.ConfigItem"
    private const val SEEN_CAP = 20_000
    private const val JSON_VALUE_CAP = 6_000

    private const val HOLDBACK_FILE = "patcher-ablab-launches"
    private const val SHORT_LAUNCHES = 3
    private const val STABLE_MS = 15_000L

    @Volatile private var store: SharedPreferences? = null
    @Volatile private var snapshot: Map<String, String> = emptyMap()
    private val SEEN = ConcurrentHashMap<String, String>()
    private val PARSED_OBJECTS = ConcurrentHashMap<String, Array<Any?>>()
    private val OBSERVED_OBJECTS = ConcurrentHashMap<String, WeakReference<Any>>()

    @Volatile private var registryClass: Class<*>? = null
    @Volatile private var catalogue: Map<String, String>? = null
    @Volatile private var appLoader: ClassLoader? = null

    @Volatile private var gsonInstance: Any? = null
    @Volatile private var gsonToJson: Method? = null
    @Volatile private var gsonFromJson: Method? = null
    @Volatile private var gsonChecked = false

    @Volatile private var holdbackFile: File? = null
    @Volatile private var heldBack = false
    @Volatile private var retried = false

    /** Loads saved overrides and checks the 3-crash holdback before A/B hooks run. */
    @JvmStatic
    @Synchronized
    fun init(context: Context?) {
        if (context == null) return
        if (store == null) {
            store = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            reloadSnapshot()
        }
        appLoader = context.classLoader
        if (Prefs.on(Prefs.AB_LAB) && snapshot.isNotEmpty() && holdbackFile == null) {
            enterHoldback(context.cacheDir)
        }
    }

    /** Finds TikTok's ConfigItem registry class while Discovery is open during startup. */
    @JvmStatic
    fun prepareRegistry(loader: ClassLoader?) {
        appLoader = loader
        if (registryClass != null) return
        val found = findRegistry(loader, REGISTRY_FINGERPRINT) ?: findRegistry(loader, REGISTRY_FALLBACK)
        if (found != null) {
            registryClass = found
            RuntimeLog.log("A/B lab: registry ${found.name}")
        } else {
            RuntimeLog.log("A/B lab: registry not found")
        }
    }

    private fun findRegistry(loader: ClassLoader?, literal: String): Class<*>? {
        for (name in Discovery.classesUsing(literal)) {
            val candidate = Hooks.findClass(name, loader) ?: continue
            for (field in Reflect.fields(candidate)) {
                if (Modifier.isStatic(field.modifiers) && Map::class.java.isAssignableFrom(field.type)) {
                    return candidate
                }
            }
        }
        return null
    }

    /** Called once TikTok has survived startup: resets the A/B lab crash counter. */
    @JvmStatic
    fun started() {
        if (holdbackFile == null || heldBack) return
        Handler(Looper.getMainLooper()).postDelayed(
            Safe.run("A/B lab holdback") { saveHoldback(0, System.currentTimeMillis()) },
            STABLE_MS
        )
    }

    @JvmStatic
    fun heldBack(): Boolean = heldBack && !retried

    /** Clears the 3-crash holdback so custom overrides apply again on the next launch. */
    @JvmStatic
    fun applyAgain() {
        if (!heldBack()) return
        clearHoldback()
        Prefs.notifyExternalChange()
    }

    private fun clearHoldback() {
        retried = true
        heldBack = false
        saveHoldback(0, System.currentTimeMillis())
    }

    @JvmStatic
    fun active(): Boolean = Prefs.on(Prefs.AB_LAB) && !heldBack()

    /** Returns the raw override value (without "T:" prefix) if active and matching type. */
    @JvmStatic
    fun overrideValue(key: String?, expectedType: Char): String? {
        if (key == null || !active()) return null
        val raw = snapshot[key] ?: return null
        if (raw.length < 2 || raw[1] != ':') return null
        val stored = raw[0]
        if (stored == expectedType) return raw.substring(2)
        if ((expectedType == 'Z' || expectedType == 'I' || expectedType == 'J') &&
            (stored == 'Z' || stored == 'I' || stored == 'J')
        ) {
            return raw.substring(2)
        }
        if ((expectedType == 'F' || expectedType == 'D') &&
            (stored == 'I' || stored == 'J' || stored == 'F' || stored == 'D')
        ) {
            return raw.substring(2)
        }
        return null
    }

    /** Returns any active override string without type restriction (used for generic Object getters). */
    @JvmStatic
    fun rawOverride(key: String?): String? =
        if (key == null || !active()) null else snapshot[key]

    /** Records a live flag read by TikTok, keeping allocation near zero on repeat reads. */
    @JvmStatic
    fun observe(key: String?, type: Char, value: String?) {
        if (key == null || value == null) return
        val current = SEEN[key]
        if (current != null && current.length == value.length + 2 && current[0] == type && current.endsWith(value)) {
            return
        }
        if (current != null || SEEN.size < SEEN_CAP) {
            SEEN[key] = "$type:$value"
        }
    }

    /** Records a live POJO/JSON flag once per object instance to avoid repeated Gson serialization. */
    @JvmStatic
    fun observeObject(key: String?, value: Any?) {
        if (key == null || value == null) return
        val prev = OBSERVED_OBJECTS[key]
        if (prev != null && prev.get() === value) return
        OBSERVED_OBJECTS[key] = WeakReference(value)
        var json = toJson(value) ?: return
        if (json.length > JSON_VALUE_CAP) json = json.substring(0, JSON_VALUE_CAP)
        observe(key, 'O', json)
    }

    /** Parses a JSON override back into TikTok's target POJO class, cached per (key, json, class). */
    @JvmStatic
    fun parseObject(key: String?, json: String?, targetClass: Class<*>?): Any? {
        if (key == null || json == null || targetClass == null) return null
        val cached = PARSED_OBJECTS[key]
        if (cached != null && json == cached[0] && cached[1] != null && targetClass.isInstance(cached[1])) {
            return cached[1]
        }
        val parsed = fromJson(json, targetClass)
        PARSED_OBJECTS[key] = arrayOf(json, parsed)
        return parsed
    }

    /** Full static catalogue of TikTok's ConfigItem registry ("key" -> "T:defaultValue"). Lazy-loaded once. */
    @JvmStatic
    @Synchronized
    fun catalogue(): Map<String, String> {
        catalogue?.let { return it }
        val result = TreeMap<String, String>()
        val reg = registryClass
        if (reg == null) {
            catalogue = result
            return result
        }
        try {
            // Force <clinit> so TikTok populates its static ConfigItem maps.
            Class.forName(reg.name, true, reg.classLoader)
            var typeField: Field? = null
            var defaultField: Field? = null
            for (field in reg.declaredFields) {
                if (!Modifier.isStatic(field.modifiers) || !Map::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                val mapObj = field.get(null) as? Map<*, *> ?: continue
                for (entry in ArrayList(mapObj.entries)) {
                    val key = entry.key as? String ?: continue
                    val item = entry.value ?: continue
                    if (CONFIG_ITEM != item.javaClass.name) continue
                    if (typeField == null || typeField.declaringClass != item.javaClass) {
                        typeField = item.javaClass.getField("type")
                        defaultField = item.javaClass.getField("defaultValue")
                    }
                    val typeObj = typeField?.get(item)
                    val defObj = defaultField?.get(item)
                    val code = typeCode(typeObj?.toString() ?: "")
                    result[key] = "$code:${defObj?.toString() ?: "null"}"
                }
            }
            RuntimeLog.log("A/B lab: loaded ${result.size} flags from ${reg.name}")
        } catch (error: Throwable) {
            RuntimeLog.log("A/B lab: catalogue failed: $error")
        }
        catalogue = result
        return result
    }

    @JvmStatic
    fun typeCode(configType: String?): Char = when (configType) {
        "BOOLEAN" -> 'Z'
        "INT" -> 'I'
        "LONG" -> 'J'
        "FLOAT" -> 'F'
        "DOUBLE" -> 'D'
        "STRING" -> 'S'
        else -> 'O'
    }

    @JvmStatic
    fun typeOf(typed: String?): Char =
        if (typed != null && typed.length >= 2 && typed[1] == ':') typed[0] else 'S'

    @JvmStatic
    fun valueOf(typed: String?): String = when {
        typed == null -> ""
        typed.length >= 2 && typed[1] == ':' -> typed.substring(2)
        else -> typed
    }

    /** Writers publish immutable maps. A search can keep one without copying it on every tap. */
    @JvmStatic
    fun overrides(): Map<String, String> = snapshot

    @JvmStatic
    fun overrideOf(key: String?): String? = if (key == null) null else snapshot[key]

    @JvmStatic
    fun seen(): Map<String, String> = HashMap(SEEN)

    @JvmStatic
    fun seenOf(key: String?): String? = if (key == null) null else SEEN[key]

    @JvmStatic
    fun overrideCount(): Int = snapshot.size

    @JvmStatic
    fun seenCount(): Int = SEEN.size

    @JvmStatic
    fun set(key: String?, type: Char, value: String?) {
        if (key.isNullOrBlank()) return
        val stored = "$type:${value ?: ""}"
        store?.edit()?.putString(key, stored)?.apply()
        val next = HashMap(snapshot)
        next[key] = stored
        snapshot = Collections.unmodifiableMap(next)
        PARSED_OBJECTS.remove(key)
        Prefs.notifyExternalChange()
    }

    @JvmStatic
    fun clear(key: String?) {
        if (key == null) return
        store?.edit()?.remove(key)?.apply()
        val next = HashMap(snapshot)
        next.remove(key)
        snapshot = Collections.unmodifiableMap(next)
        PARSED_OBJECTS.remove(key)
        Prefs.notifyExternalChange()
    }

    @JvmStatic
    fun clearAll() {
        store?.edit()?.clear()?.apply()
        snapshot = emptyMap()
        PARSED_OBJECTS.clear()
        clearHoldback()
        Prefs.notifyExternalChange()
    }

    @JvmStatic
    fun exportOverrides(): JSONObject {
        val out = JSONObject()
        for ((key, value) in TreeMap(snapshot)) {
            try {
                out.put(key, value)
            } catch (_: JSONException) {
            }
        }
        return out
    }

    @JvmStatic
    fun validateValue(kind: Char, value: String): String? {
        return try {
            when (kind) {
                'Z' -> if (!value.equals("true", ignoreCase = true) && !value.equals("false", ignoreCase = true) &&
                    value != "1" && value != "0"
                ) return "Boolean"
                'I' -> value.toInt()
                'J' -> value.toLong()
                'F' -> if (!value.toFloat().isFinite()) return "Float"
                'D' -> if (!value.toDouble().isFinite()) return "Double"
                'O' -> AbLabForm.parseJson(value)
            }
            null
        } catch (error: Exception) {
            error.message ?: error.javaClass.simpleName
        } catch (error: StackOverflowError) {
            error.message ?: error.javaClass.simpleName
        }
    }

    @JvmStatic
    fun validOverrides(values: JSONObject?): Boolean {
        if (values == null) return false
        val it = values.keys()
        while (it.hasNext()) {
            val key = it.next()
            val value = values.opt(key)
            if (key.trim().isEmpty() || value !is String) return false
            if (value.length < 2 || value[1] != ':' || "ZIJFDSO".indexOf(value[0]) < 0) return false
            if (validateValue(value[0], value.substring(2)) != null) return false
        }
        return true
    }

    @JvmStatic
    fun importOverrides(json: JSONObject?): Boolean {
        if (json == null || !validOverrides(json)) return false
        val editor = store?.edit()?.clear()
        val next = HashMap<String, String>()
        val keys = json.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = json.opt(key) as String
            next[key] = value
            editor?.putString(key, value)
        }
        val saved = editor == null || editor.commit()
        snapshot = Collections.unmodifiableMap(next)
        PARSED_OBJECTS.clear()
        return saved
    }

    /** Full diagnostic export of overrides, live read values and catalogue as JSON. */
    @JvmStatic
    fun exportAllJson(): String {
        val root = JSONObject()
        return try {
            root.put("module", "TiktokPatchXposed")
            root.put("overrides", exportOverrides())
            val seenJson = JSONObject()
            for ((key, value) in TreeMap(SEEN)) seenJson.put(key, value)
            root.put("read", seenJson)
            val catJson = JSONObject()
            for ((key, value) in catalogue()) catJson.put(key, value)
            root.put("catalogue", catJson)
            root.toString(2)
        } catch (_: JSONException) {
            root.toString()
        }
    }

    /** Compact fingerprint included in Prefs.snapshot() so changing any flag triggers the Restart bar. */
    @JvmStatic
    fun snapshot(): String {
        val values = snapshot
        if (values.isEmpty()) return ""
        val out = StringBuilder(if (heldBack()) "paused" else "active")
        for ((key, value) in TreeMap(values)) {
            out.append(key.length).append(':').append(key)
                .append(value.length).append(':').append(value)
        }
        return out.toString()
    }

    /** Summary lines for BugReport so issues always show custom A/B overrides. */
    @JvmStatic
    fun reportText(): String {
        if (!Prefs.on(Prefs.AB_LAB) && snapshot.isEmpty()) return "(off)"
        val out = StringBuilder()
        out.append("enabled=").append(Prefs.on(Prefs.AB_LAB))
            .append(", heldBack=").append(heldBack())
            .append(", count=").append(snapshot.size).append('\n')
        for ((key, value) in TreeMap(snapshot)) {
            val truncated = if (value.length > 160) value.substring(0, 160) + "…" else value
            out.append(key).append(" = ").append(truncated).append('\n')
        }
        return out.toString().trim()
    }

    private fun reloadSnapshot() {
        val prefs = store
        if (prefs == null) {
            snapshot = emptyMap()
            return
        }
        val map = HashMap<String, String>()
        for ((key, value) in prefs.all) {
            if (key != null && value is String) {
                map[key] = value
            }
        }
        snapshot = Collections.unmodifiableMap(map)
    }

    // --- 3-crash holdback (isolated from full module SafeMode) ---

    @JvmStatic
    fun evaluateHoldback(saved: String?, nowMs: Long): Boolean = parseHoldbackCount(saved, nowMs) >= SHORT_LAUNCHES

    @JvmStatic
    fun parseHoldbackCount(saved: String?, nowMs: Long): Int = SafeMode.recentLaunches(saved, nowMs)

    /** A settings restart is not a crash, but must never clear an existing holdback. */
    @JvmStatic
    fun plannedRestart() {
        if (!heldBack()) saveHoldback(0, System.currentTimeMillis())
    }

    private fun enterHoldback(cacheDir: File?) {
        if (cacheDir == null) return
        val file = File(cacheDir, HOLDBACK_FILE)
        holdbackFile = file
        val now = System.currentTimeMillis()
        var saved: String? = null
        try {
            if (file.isFile && file.length() <= 64) {
                saved = String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
            }
        } catch (_: Throwable) {
        }
        val count = parseHoldbackCount(saved, now)
        heldBack = count >= SHORT_LAUNCHES
        if (heldBack) {
            RuntimeLog.log("A/B lab: custom flags held back after $count short launches")
        } else {
            saveHoldback(count + 1, now)
        }
    }

    private fun saveHoldback(count: Int, time: Long) {
        val target = holdbackFile ?: return
        try {
            FileWriter(target, false).use { out -> out.write("$count $time") }
        } catch (_: Throwable) {
        }
    }

    // --- Gson bridge using TikTok's own com.google.gson.Gson ---

    @Synchronized
    private fun initGson() {
        if (gsonChecked) return
        gsonChecked = true
        try {
            val loader = appLoader ?: AbLab::class.java.classLoader
            val gsonClass = Class.forName("com.google.gson.Gson", false, loader)
            gsonInstance = gsonClass.getDeclaredConstructor().newInstance()
            for (method in Reflect.publicMethods(gsonClass)) {
                if (Modifier.isStatic(method.modifiers)) continue
                val p = method.parameterTypes
                if (gsonToJson == null && p.size == 1 && p[0] == Any::class.java && method.returnType == String::class.java) {
                    gsonToJson = method
                } else if (gsonFromJson == null && p.size == 2 && p[0] == String::class.java && p[1] == Class::class.java &&
                    method.returnType == Any::class.java
                ) {
                    gsonFromJson = method
                }
            }
            if (gsonToJson == null || gsonFromJson == null) {
                RuntimeLog.log("A/B lab: Gson methods missing (to=$gsonToJson, from=$gsonFromJson)")
            } else {
                RuntimeLog.log("A/B lab: Gson ready (${gsonToJson?.name}/${gsonFromJson?.name})")
            }
        } catch (error: Throwable) {
            RuntimeLog.log("A/B lab: Gson unavailable: ${error.javaClass.simpleName}")
        }
    }

    @JvmStatic
    fun toJson(value: Any?): String? {
        if (value == null) return null
        if (value is JSONObject || value is String) return value.toString()
        initGson()
        val gson = gsonInstance ?: return null
        val to = gsonToJson ?: return null
        return try {
            to.invoke(gson, value) as? String
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    fun fromJson(json: String?, targetClass: Class<*>?): Any? {
        if (json == null || targetClass == null) return null
        if (targetClass == String::class.java) return json
        if (targetClass == JSONObject::class.java) {
            return try {
                JSONObject(json)
            } catch (_: Throwable) {
                null
            }
        }
        initGson()
        val gson = gsonInstance ?: return null
        val from = gsonFromJson ?: return null
        return try {
            from.invoke(gson, json, targetClass)
        } catch (error: Throwable) {
            RuntimeLog.log("A/B lab: JSON parse failed for ${targetClass.simpleName}: ${error.message}")
            null
        }
    }

    /** Formats a built-in AbOverrides value into the same "T:value" form for display. */
    @JvmStatic
    fun typed(value: Any?): String = when (value) {
        is Boolean -> "Z:$value"
        is Long -> "J:$value"
        is Int -> "I:$value"
        is Float -> "F:$value"
        is Double -> "D:$value"
        else -> "S:$value"
    }

    /** Test hook: resets in-memory state cleanly between unit tests. */
    @JvmStatic
    fun resetForTest() {
        store = null
        snapshot = emptyMap()
        SEEN.clear()
        PARSED_OBJECTS.clear()
        OBSERVED_OBJECTS.clear()
        catalogue = null
        registryClass = null
        holdbackFile = null
        heldBack = false
        retried = false
    }
}
