package com.eigenlux.roamer.privacy

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.ArrayDeque
import java.util.Locale

/**
 * Intercepts TikTok's Spark/CrossPlatform browser launches for external URLs and hands them off
 * to the user's default browser.
 */
object ExternalLinks {
    private const val SPARK = "com.bytedance.hybrid.spark.SparkContext"
    private const val SPARK_PACKAGE = "com.bytedance.hybrid.spark."
    private val ACTIVITIES = arrayOf(
        "com.bytedance.hybrid.spark.page.SparkActivity",
        "com.ss.android.ugc.aweme.crossplatform.activity.CrossPlatformActivity",
    )
    private val INTERNAL_DOMAINS = arrayOf(
        "tiktok.com", "tiktokv.com", "tiktokv.eu", "tiktokv.us", "tiktokw.eu", "tiktokw.us",
        "tiktokv-eu.com", "tiktokv-us.com", "tiktokcdn.com", "tiktokcdn.eu",
        "tiktokcdn-us.com", "tiktokcdn-eu.com", "tiktok.net", "musical.ly",
        "byteoversea.com", "byteoversea.net", "bytedance.com", "bytedance.net",
        "tiktok.shop", "tiktokshop.com", "tiktokglobalshop.com", "tiktok-row.net",
        "byteintl.com", "byteintlapi.com", "ttapis.com", "ttwstatic.com", "ttlstatic.com",
        "oecstatic.com", "ibytedtos.com", "ibyteimg.com", "byteimg.com", "pstatp.com",
    )
    private val REDIRECTING = ThreadLocal<Boolean>()
    private const val BIO_LINK = "com.ss.android.ugc.profile.business.profile.BioProfileLinkComponent"
    private const val LINK_DATA = "com.ss.android.ugc.profile.business.profile.ProfileLinkData"

    @Volatile
    private var bioUrl: String? = null

    @Volatile
    private var bioTime = 0L

    @JvmStatic
    fun install(loader: ClassLoader) {
        val browsers = HashSet<String>()
        for (name in ACTIVITIES) {
            val type = Hooks.findClass(name, loader)
            if (type != null && Activity::class.java.isAssignableFrom(type)) browsers.add(name)
        }
        if (browsers.isEmpty()) {
            RuntimeLog.log("external browser unavailable: browser activities not found")
            return
        }
        val spark = SparkLookup.find(loader)
        val bio = rememberBioLinks(loader)
        val launch = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.EXTERNAL_BROWSER) || REDIRECTING.get() == true) return
                try {
                    var context = call.thisObject as? Context
                    var intent: Intent? = null
                    for (arg in call.args) {
                        if (context == null && arg is Context) context = arg
                        if (arg is Intent) intent = arg
                    }
                    if (context == null || intent == null) return
                    val component = intent.component ?: return
                    if (context.packageName != component.packageName || !isBrowser(component.className, browsers)) {
                        return
                    }
                    val url = destination(intent, spark)
                    if (openBrowser(context, url)) call.setResult(null)
                } catch (_: Throwable) {
                }
            }
        }
        var hooks = hookAll(Activity::class.java, "startActivity", launch) +
            hookAll(ContextWrapper::class.java, "startActivity", launch)
        for (method in Reflect.methods(Instrumentation::class.java)) {
            if (method.name != "execStartActivity" || Modifier.isAbstract(method.modifiers)) continue
            if (method.parameterTypes.any { it == Intent::class.java }) {
                try {
                    Hooks.hook(method, launch)
                    hooks++
                } catch (_: Throwable) {
                }
            }
        }
        RuntimeLog.log(
            "external browser: activities=${browsers.size} hooks=$hooks sparkLookup=${spark != null} bio=$bio" +
                if (hooks == 0) " (unavailable)" else "",
        )
    }

    @JvmStatic
    fun openBrowser(context: Context?, url: String?): Boolean {
        if (context == null || !isExternalUrl(url) || REDIRECTING.get() == true) return false
        return try {
            val browser = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://")).apply {
                    addCategory(Intent.CATEGORY_BROWSABLE)
                }
                val resolved = context.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)
                val pkg = resolved?.activityInfo?.packageName
                if (pkg != null && pkg != "android" && pkg != context.packageName) {
                    browser.setPackage(pkg)
                }
            } catch (_: RuntimeException) {
            }
            REDIRECTING.set(true)
            try {
                context.startActivity(browser)
                true
            } finally {
                REDIRECTING.remove()
            }
        } catch (_: RuntimeException) {
            false
        } catch (_: LinkageError) {
            false
        }
    }

    @JvmStatic
    fun isBrowser(name: String, known: Set<String>): Boolean =
        known.contains(name) || name.startsWith(SPARK_PACKAGE)

    private fun rememberBioLinks(loader: ClassLoader): Int {
        val component = Hooks.findClass(BIO_LINK, loader)
        val data = Hooks.findClass(LINK_DATA, loader)
        if (component == null || data == null) return 0
        var hooks = 0
        for (method in Reflect.methods(component)) {
            val p = method.parameterTypes
            if (p.size != 1 || p[0] != data || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    val url = Reflect.call(call.args[0], "getUrl") as? String ?: return
                    bioUrl = url
                    bioTime = SystemClock.uptimeMillis()
                }
            })
            hooks++
        }
        return hooks
    }

    private fun hookAll(type: Class<*>, name: String, hook: Hooks.Hook): Int = try {
        Hooks.hookAll(type, name, hook)
    } catch (_: Throwable) {
        0
    }

    private fun destination(intent: Intent, spark: SparkLookup?): String? {
        intent.dataString?.let { return browserUrl(it) }
        val extras = intent.extras ?: return null
        val savedBio = bioUrl
        if (savedBio != null && SystemClock.uptimeMillis() - bioTime < 3_000L) {
            val recent = browserUrl(savedBio)
            bioUrl = null
            if (recent != null) return recent
        }
        for (key in arrayOf("url", "sparkInsureUrl")) {
            val value = extras.get(key)
            val url = if (value is String) browserUrl(value) else null
            if (url != null) return url
        }
        for (key in arrayOf("SparkContextContainerId", "ContainerId")) {
            val id = extras.get(key)
            if (spark == null || id !is String) continue
            val url = spark.url(id)
            if (url != null) return url
        }
        var found: String? = null
        for (key in extras.keySet()) {
            val value = extras.get(key)
            val url = (if (value is String) browserUrl(value) else null) ?: continue
            if (found != null && found != url) return null
            found = url
        }
        return found
    }

    @JvmStatic
    fun isExternalUrl(url: String?): Boolean {
        val uri = webUri(url) ?: return false
        var host = uri.host.lowercase(Locale.ROOT)
        if (host.endsWith(".")) host = host.substring(0, host.length - 1)
        return INTERNAL_DOMAINS.none { host == it || host.endsWith(".$it") }
    }

    @JvmStatic
    fun browserUrl(value: String?): String? {
        if (webUri(value) != null) return value
        if (value == null) return null
        return try {
            val uri = URI(value)
            if (!"aweme".equals(uri.scheme, true) || !"webview".equals(uri.host, true)) return null
            val path = uri.path
            if (!path.isNullOrEmpty() && path != "/") return null
            val query = uri.rawQuery ?: return null
            for (pair in query.split("&")) {
                if (!pair.startsWith("url=")) continue
                var url = pair.substring(4)
                if (webUri(url) == null) url = URLDecoder.decode(url, StandardCharsets.UTF_8.name())
                return if (webUri(url) == null) null else url
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun webUri(value: String?): URI? {
        if (value.isNullOrEmpty()) return null
        return try {
            val uri = URI(value)
            val scheme = uri.scheme
            if ((!"http".equals(scheme, true) && !"https".equals(scheme, true)) ||
                uri.host.isNullOrEmpty() || uri.port > 65535
            ) {
                null
            } else {
                uri
            }
        } catch (_: URISyntaxException) {
            null
        }
    }

    private class SparkLookup {
        private val contexts = ArrayDeque<WeakReference<Any>>()

        fun url(id: String): String? = try {
            synchronized(contexts) {
                for (ref in contexts) {
                    val context = ref.get() ?: continue
                    if (id != Reflect.get(context, "containerId")) continue
                    val bundleUrl = Reflect.call(Reflect.get(context, "schemaBundle"), "getUrl")
                    val url = if (bundleUrl is String) browserUrl(bundleUrl) else null
                    if (url != null) return url
                    val fullUrl = Reflect.get(context, "fullUrl")
                    return if (fullUrl is String) browserUrl(fullUrl) else null
                }
            }
            null
        } catch (_: Throwable) {
            null
        }

        companion object {
            fun find(loader: ClassLoader): SparkLookup? = try {
                val spark = Hooks.findClass(SPARK, loader)
                if (spark == null || Reflect.field(spark, "fullUrl") == null ||
                    Reflect.field(spark, "containerId") == null
                ) {
                    null
                } else {
                    val lookup = SparkLookup()
                    var hooks = 0
                    for (constructor in Reflect.constructors(spark)) {
                        try {
                            Hooks.hook(constructor, object : Hooks.Hook() {
                                override fun after(call: Hooks.Call) {
                                    if (!Prefs.on(Prefs.EXTERNAL_BROWSER) || call.hasThrowable()) return
                                    val obj = call.thisObject ?: return
                                    try {
                                        synchronized(lookup.contexts) {
                                            lookup.contexts.removeIf { it.get() == null || it.get() === obj }
                                            lookup.contexts.addFirst(WeakReference(obj))
                                            if (lookup.contexts.size > 64) lookup.contexts.removeLast()
                                        }
                                    } catch (_: Throwable) {
                                    }
                                }
                            })
                            hooks++
                        } catch (_: Throwable) {
                        }
                    }
                    if (hooks == 0) null else lookup
                }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
