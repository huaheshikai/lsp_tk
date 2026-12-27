package com.eigenlux.roamer.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import com.eigenlux.roamer.core.AppRestart
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy

/**
 * Adds a native row at the top of TikTok's Settings and privacy screen
 * and hosts the module's own screen inside TikTok's settings activity.
 */
object SettingsEntry {
    const val HOST_ACTIVITY = "com.ss.android.ugc.aweme.setting.ui.SettingContainerActivity"
    const val OPEN_EXTRA = "com.golda.patchertiktok.OPEN_SETTINGS"
    private const val KEY = "tiktokpatchxposed_settings"
    private const val FRAGMENT = "com.ss.android.ugc.aweme.setting.ui.rvmpcompose.SettingsComposeRvmpFragment"
    private const val PRIVACY_GROUP = "com.ss.android.ugc.aweme.setting.ui.rvmpcompose.group.privacy.PrivacyGroupVM"
    private const val PRIVACY_ITEM = "com.ss.android.ugc.aweme.setting.ui.rvmpcompose.group.privacy.cell.PrivacyItemVM"

    @Volatile private var application: Application? = null
    @Volatile private var item: Any? = null
    @Volatile private var state: Any? = null
    @Volatile private var resumed = WeakReference<Activity>(null)
    @Volatile private var lastOpen = 0L
    @Volatile private var openPending = false

    @JvmStatic
    fun installHost() {
        Hooks.hookAll(Instrumentation::class.java, "callActivityOnNewIntent", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (param.args.size < 2) return
                val intent = param.args[1] as? Intent ?: return
                if (!intent.getBooleanExtra(OPEN_EXTRA, false)) return
                intent.removeExtra(OPEN_EXTRA)
                openPending = true
            }
        })
        Hooks.hookAll(Instrumentation::class.java, "newActivity", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                if (param.args.size != 3) return
                val intent = param.args[2] as? Intent ?: return
                if (HOST_ACTIVITY == param.args[1] && intent.getBooleanExtra(ModSettingsActivity.EXTRA, false)) {
                    param.setResult(ModSettingsActivity())
                } else if (AppRestart.HOST == param.args[1] && intent.getBooleanExtra(AppRestart.EXTRA, false)) {
                    param.setResult(AppRestart.Trampoline())
                }
            }
        })
    }

    @JvmStatic
    fun install(app: Application, loader: ClassLoader?) {
        application = app
        trackActivities(app)
        try {
            injectRow(loader)
        } catch (error: Throwable) {
            RuntimeLog.log("settings row unavailable: $error")
        }
    }

    @JvmStatic
    fun openFromProfile(row: View?): Boolean {
        if (row == null || !row.isAttachedToWindow || !row.isShown) return false
        return open(row.context)
    }

    @JvmStatic
    fun open(context: Context?): Boolean {
        val now = SystemClock.uptimeMillis()
        if (lastOpen != 0L && now - lastOpen < 600) return false
        val host: Context = Views.activity(context) ?: resumed.get() ?: context ?: return false
        val previous = lastOpen
        lastOpen = now
        return try {
            SettingsTransition.open(host)
            true
        } catch (failed: RuntimeException) {
            lastOpen = previous
            throw failed
        }
    }

    @Throws(Exception::class)
    private fun injectRow(loader: ClassLoader?) {
        val itemType = typeArgument(Class.forName(PRIVACY_GROUP, false, loader), 0)
        if (itemType == null || !itemType.isInterface) throw IllegalStateException("privacy item type")
        val proxyItem = Proxy.newProxyInstance(itemType.classLoader, arrayOf(itemType)) { proxy, method, args ->
            itemMethod(proxy, method, args)
        }
        item = proxyItem

        var combiner: Method? = null
        var factory: Method? = null
        for (call in Discovery.invokedBy(FRAGMENT, "onCreate")) {
            val parts = call.split("#", limit = 2)
            val owner = Hooks.findClass(parts[0], loader) ?: continue
            for (method in Reflect.methods(owner)) {
                if (method.name != parts[1] || !Modifier.isStatic(method.modifiers)) continue
                val p = method.parameterTypes
                if (p.size == 2 && p[0] == Iterable::class.java && List::class.java.isAssignableFrom(method.returnType)) {
                    combiner = method
                } else if (p.size == 2 && p[1].isAssignableFrom(itemType) && method.returnType == Void.TYPE) {
                    factory = method
                }
            }
        }
        if (combiner == null || factory == null) throw IllegalStateException("settings list helpers")

        Hooks.hook(combiner, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                val result = param.getResult() as? List<*> ?: return
                if (result.contains(proxyItem)) return
                val list = ArrayList<Any?>(result)
                list.add(0, proxyItem)
                param.setResult(list)
            }
        })
        var sortHooks = 0
        val baseItem = factory.parameterTypes[1]
        for (method in Reflect.methods(factory.declaringClass)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) && method.returnType == java.lang.Integer.TYPE &&
                p.size == 1 && p[0] == baseItem
            ) {
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(param: Hooks.Call) {
                        if (param.args[0] === proxyItem) param.setResult(-100)
                    }
                })
                sortHooks++
            }
        }

        val privacyItem = Class.forName(PRIVACY_ITEM, false, loader)
        var keyField: Field? = null
        for (field in Reflect.fields(privacyItem)) {
            if (field.type == String::class.java && !Modifier.isStatic(field.modifiers)) {
                field.isAccessible = true
                keyField = field
                break
            }
        }
        val stateType = typeArgument(privacyItem, 0)
        if (keyField == null || stateType == null) throw IllegalStateException("privacy cell shape")
        val key = keyField
        Hooks.hookAll(privacyItem, "defaultState", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                try {
                    if (KEY != key.get(param.thisObject)) return
                    if (state == null) state = buildState(stateType, loader)
                    param.setResult(state)
                } catch (error: Throwable) {
                    RuntimeLog.log("settings row state: $error")
                }
            }
        })
        RuntimeLog.log("settings row installed; sort=$sortHooks item=${itemType.name}")
    }

    private fun itemMethod(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        when (method.name) {
            "equals" -> return args != null && args.size == 1 && proxy === args[0]
            "hashCode" -> return KEY.hashCode()
            "toString" -> return "TiktokPatchXposedItem"
            "getContentType" -> return "cellDisclosure"
            "getHeadingItem" -> return false
        }
        return when (method.returnType) {
            String::class.java -> KEY
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            else -> null
        }
    }

    @Throws(Exception::class)
    private fun buildState(stateType: Class<*>, loader: ClassLoader?): Any {
        var constructor: Constructor<*>? = null
        for (candidate in Reflect.constructors(stateType)) {
            val p = candidate.parameterTypes
            if (p.size == 7 && p[2] == String::class.java && p[3] == String::class.java && p[4] == String::class.java) {
                constructor = candidate
                break
            }
        }
        if (constructor == null) throw NoSuchMethodException("PrivacyItemState constructor")
        constructor.isAccessible = true
        val p = constructor.parameterTypes
        val iconObj = icon(p[0])
        val eventSink = function(p[5], loader)
        val action = function(p[6], loader)
        val activity = resumed.get()
        if (activity != null) I18n.use(activity.resources.configuration.locales.get(0))
        return constructor.newInstance(iconObj, iconObj, "", KEY, I18n.get(I18n.S.APP_NAME), eventSink, action)
    }

    @SuppressLint("DiscouragedApi")
    private fun icon(type: Class<*>): Any? {
        val app = application ?: return null
        val id = app.resources.getIdentifier("icon_puzzle", "raw", app.packageName)
        if (id == 0) return null
        return try {
            type.getDeclaredConstructor(java.lang.Integer.TYPE).apply { isAccessible = true }.newInstance(id)
        } catch (_: Throwable) {
            null
        }
    }

    private fun function(type: Class<*>, loader: ClassLoader?): Any {
        val unit = kotlinUnit(loader)
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
            if (method.declaringClass == Any::class.java) {
                if (method.name == "equals") return@newProxyInstance args != null && proxy === args[0]
                if (method.name == "hashCode") return@newProxyInstance System.identityHashCode(proxy)
                return@newProxyInstance "TiktokPatchXposedClick"
            }
            if (method.name == "invoke") {
                var context: Context? = null
                if (args != null) {
                    for (arg in args) {
                        context = if (arg is Context) arg else contextField(arg)
                        if (context != null) break
                    }
                }
                open(context)
            }
            unit
        }
    }

    private fun contextField(event: Any?): Context? {
        if (event == null) return null
        var type: Class<*>? = event.javaClass
        while (type != null && type != Any::class.java) {
            for (field in Reflect.fields(type)) {
                if (!Context::class.java.isAssignableFrom(field.type)) continue
                try {
                    field.isAccessible = true
                    val value = field.get(event)
                    if (value is Context) return value
                } catch (_: Throwable) {
                }
            }
            type = type.superclass
        }
        return null
    }

    private fun kotlinUnit(loader: ClassLoader?): Any? {
        return try {
            val unit = Class.forName("kotlin.Unit", false, loader)
            for (field in Reflect.fields(unit)) {
                if (Modifier.isStatic(field.modifiers) && field.type == unit) {
                    field.isAccessible = true
                    return field.get(null)
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun typeArgument(type: Class<*>, index: Int): Class<*>? {
        var current: Class<*>? = type
        while (current != null) {
            val generic = current.genericSuperclass
            if (generic is ParameterizedType) {
                val arguments = generic.actualTypeArguments
                if (arguments.size > index && arguments[index] is Class<*>) return arguments[index] as Class<*>
            }
            current = current.superclass
        }
        return null
    }

    private fun trackActivities(app: Application) {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                resumed = WeakReference(activity)
                if (activity !is ModSettingsActivity) {
                    I18n.use(activity.resources.configuration.locales.get(0))
                }
                if (openPending && !activity.isFinishing && activity !is ModSettingsActivity) {
                    openPending = false
                    activity.window.decorView.postDelayed(Safe.run("settings row") { open(activity) }, 250)
                }
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                val intent = activity.intent
                if (state == null && intent != null && intent.getBooleanExtra(OPEN_EXTRA, false)) {
                    intent.removeExtra(OPEN_EXTRA)
                    openPending = true
                }
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }
}
