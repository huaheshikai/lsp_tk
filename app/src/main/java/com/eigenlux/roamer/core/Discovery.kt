package com.eigenlux.roamer.core

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import java.io.File

/**
 * Version-independent lookup of obfuscated TikTok classes by string fingerprints.
 * Results are cached per TikTok build, so the dex scan runs once after each update.
 */
object Discovery {
    private const val FILE = "tiktokpatchxposed_index"
    private const val NONE = "-"
    private var cache: SharedPreferences? = null
    private var build: String? = null
    private var info: ApplicationInfo? = null
    private var finder: DexFinder? = null

    /** Where compressed dex files are unpacked for the startup lookups; emptied afterwards. */
    private var scratch: File? = null

    /** The APKs TikTok's class loader really reads (differs from the installed APK under LSPatch). */
    private var loaded: Set<String> = emptySet()

    @JvmStatic
    @Synchronized
    fun init(context: Context) {
        if (cache != null) return
        val appInfo = context.applicationInfo
        info = appInfo
        scratch = File(context.cacheDir, "tpx_dex")
        loaded = Relocated.codePaths(context.classLoader)
        val version = try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else @Suppress("DEPRECATION") packageInfo.versionCode.toLong()
        } catch (_: Exception) {
            0L
        }
        val b = "$version:${File(appInfo.sourceDir).lastModified()}"
        build = b
        val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        cache = prefs
        if (b != prefs.getString("build", null)) {
            prefs.edit().clear().putString("build", b).apply()
        }
    }

    /** Classes whose code loads [literal], in dex order. */
    @JvmStatic
    @Synchronized
    fun classesUsing(literal: String): List<String> {
        val prefs = cache ?: return emptyList()
        val key = "c:$literal"
        var saved = prefs.getString(key, null)
        if (saved == null) {
            val start = System.currentTimeMillis()
            val found = ArrayList(getFinder().classesUsing(literal))
            saved = if (found.isEmpty()) NONE else found.joinToString(",")
            prefs.edit().putString(key, saved).apply()
            RuntimeLog.log("indexed \"$literal\" in ${System.currentTimeMillis() - start} ms: $saved")
        }
        return if (NONE == saved) emptyList() else saved.split(",")
    }

    /** "class#method" entries for methods whose code loads [literal]. */
    @JvmStatic
    @Synchronized
    fun methodsUsing(literal: String): List<String> {
        val prefs = cache ?: return emptyList()
        val key = "m:$literal"
        var saved = prefs.getString(key, null)
        if (saved == null) {
            val found = getFinder().methodsUsing(literal).map { "${it.className}#${it.methodName}" }
            saved = if (found.isEmpty()) NONE else found.joinToString(",")
            prefs.edit().putString(key, saved).apply()
        }
        return if (NONE == saved) emptyList() else saved.split(",")
    }

    /** "class#method" entries for the calls made from `className#methodName`. */
    @JvmStatic
    @Synchronized
    fun invokedBy(className: String, methodName: String): List<String> {
        val prefs = cache ?: return emptyList()
        val key = "i:$className#$methodName"
        var saved = prefs.getString(key, null)
        if (saved == null) {
            val found = LinkedHashSet(getFinder().invokedBy(className, methodName))
            saved = if (found.isEmpty()) NONE else found.joinToString(",")
            prefs.edit().putString(key, saved).apply()
        }
        return if (NONE == saved) emptyList() else saved.split(",")
    }

    /** "class#method" entries that call the supplied method (including constructors). */
    @JvmStatic
    @Synchronized
    fun methodsCalling(className: String, methodName: String): List<String> {
        val prefs = cache ?: return emptyList()
        val key = "r:$className#$methodName"
        var saved = prefs.getString(key, null)
        if (saved == null) {
            val found = LinkedHashSet<String>()
            for (hit in getFinder().methodsCalling(className, methodName)) {
                found.add("${hit.className}#${hit.methodName}")
            }
            saved = if (found.isEmpty()) NONE else found.joinToString(",")
            prefs.edit().putString(key, saved).apply()
        }
        return if (NONE == saved) emptyList() else saved.split(",")
    }

    @JvmStatic
    fun firstClass(loader: ClassLoader, literal: String): Class<*>? {
        for (name in classesUsing(literal)) {
            try {
                return Class.forName(name, false, loader)
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun getFinder(): DexFinder {
        finder?.let { return it }
        val appInfo = checkNotNull(info)
        val paths = LinkedHashSet<String>()
        paths.add(appInfo.sourceDir)
        appInfo.splitSourceDirs?.forEach { split ->
            // Configuration splits (abi, density, language) carry no code.
            if (!split.contains("split_config.")) paths.add(split)
        }
        paths.addAll(loaded)
        val created = DexFinder(ArrayList(paths), scratch)
        finder = created
        return created
    }

    /** Releases the mapped dex files once startup lookups are done, and any unpacked copies. */
    @JvmStatic
    @Synchronized
    fun release() {
        finder = null
        Relocated.release()
        scratch?.listFiles()?.forEach { it.delete() }
    }
}
