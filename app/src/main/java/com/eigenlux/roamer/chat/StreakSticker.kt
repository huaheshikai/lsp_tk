package com.eigenlux.roamer.chat

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.media.DownloadFormat
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.IdentityHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * A favourite sticker instead of the flame for auto streaks.
 */
object StreakSticker {
    private const val API = "com.ss.android.ugc.aweme.im.sticker.api.IMStickerApi"
    private const val HELPER = "com.ss.android.ugc.aweme.im.sticker.basic.stickerstore.BasicStickerStoreHelper"
    private const val ITEM = "com.ss.android.ugc.aweme.im.common.model.StickerItem"
    private const val FAVOURITE_SOURCE = "FAVOURITE_TAB"
    private const val PANEL_SOURCE = "DM_STICKER_PANEL"
    private val MAIN = Handler(Looper.getMainLooper())

    @Volatile private var sourceEnums: List<String> = emptyList()
    @Volatile private var host: ClassLoader? = null

    class Choice(
        @JvmField val id: String,
        @JvmField val title: String,
        @JvmField val previews: List<String>
    )

    @JvmStatic
    fun prepare(loader: ClassLoader?) {
        host = loader
        val names = ArrayList(Discovery.classesUsing(PANEL_SOURCE))
        sourceEnums = names
        if (names.isEmpty()) RuntimeLog.log("streak sticker unavailable: sticker send source not found")
    }

    @JvmStatic
    fun chosen(): String? {
        val id = Prefs.text(Prefs.STREAK_STICKER)
        return if (id.isEmpty()) null else id
    }

    @JvmStatic
    fun favourites(): List<Choice>? {
        val loader = host ?: return null
        val result = ArrayList<Choice>()
        for (item in items(loader, true)) {
            val base = Reflect.get(item, "stickerBase")
            val id = Reflect.get(base, "id") ?: continue
            val title = Reflect.get(base, "title")
            val previews = ArrayList(addresses(Reflect.get(base, "image")))
            for (url in addresses(Reflect.get(base, "thumbnail"))) {
                if (!previews.contains(url)) previews.add(url)
            }
            result.add(Choice(id.toString(), title as? String ?: "", previews))
        }
        return result
    }

    @JvmStatic
    fun send(context: Context, loader: ClassLoader?, conversation: String, id: String): Boolean? {
        var item: Any? = null
        for (candidate in items(loader, false)) {
            if (id == Reflect.get(Reflect.get(candidate, "stickerBase"), "id")?.toString()) item = candidate
        }
        if (item == null) {
            for (candidate in items(loader, true)) {
                if (id == Reflect.get(Reflect.get(candidate, "stickerBase"), "id")?.toString()) item = candidate
            }
        }
        if (item == null) {
            RuntimeLog.log("streak sticker skipped: sticker is no longer a favourite")
            return null
        }
        return try {
            val itemType = Class.forName(ITEM, false, loader)
            val api = StreakApi.service(loader, API)
            val service = api.javaClass.getMethod("getImStickerMessageService").invoke(api)
                ?: return null
            val method = sendMethod(service.javaClass, itemType)
            if (method == null) {
                RuntimeLog.log("streak sticker unavailable: sticker send method not recognised")
                return null
            }
            val args = arguments(method, context.applicationContext, item, conversation, loader) ?: return null
            val failure = AtomicReference<Throwable?>()
            val done = CountDownLatch(1)
            MAIN.post(Safe.run("streak sticker") {
                try {
                    method.invoke(service, *args)
                } catch (error: Throwable) {
                    failure.set(error)
                } finally {
                    done.countDown()
                }
            })
            if (!done.await(10, TimeUnit.SECONDS)) return false
            val error = failure.get()
            if (error != null) {
                RuntimeLog.log("streak sticker failed: ${error.javaClass.simpleName}")
                return null
            }
            true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (error: Throwable) {
            RuntimeLog.log("streak sticker unavailable: ${error.javaClass.simpleName}")
            null
        }
    }

    private fun sendMethod(type: Class<*>, itemType: Class<*>): Method? {
        var found: Method? = null
        for (method in Reflect.publicMethods(type)) {
            val params = method.parameterTypes
            var context = false
            var item = false
            var strings = 0
            for (param in params) {
                context = context || param == Context::class.java
                item = item || param == itemType
                if (param == String::class.java) strings++
            }
            if (!context || !item || strings != 1 || method.returnType != Void.TYPE) continue
            if (found != null) return null
            found = method
        }
        return found
    }

    @Throws(ClassNotFoundException::class)
    private fun arguments(method: Method, context: Context, item: Any, conversation: String, loader: ClassLoader?): Array<Any?>? {
        val params = method.parameterTypes
        val args = arrayOfNulls<Any>(params.size)
        var source: Any? = null
        for (i in params.indices) {
            val param = params[i]
            when {
                param == Context::class.java -> args[i] = context
                param.isInstance(item) -> args[i] = item
                param == String::class.java -> args[i] = conversation
                param == Boolean::class.javaPrimitiveType -> args[i] = true
                param.isPrimitive -> return null
                source == null -> {
                    val resolved = source(param, loader)
                    if (resolved != null) {
                        source = resolved
                        args[i] = resolved
                    }
                }
            }
        }
        if (source == null) {
            RuntimeLog.log("streak sticker unavailable: send source not recognised")
            return null
        }
        return args
    }

    private fun source(param: Class<*>, loader: ClassLoader?): Any? {
        for (name in sourceEnums) {
            val type = try {
                Class.forName(name, false, loader)
            } catch (_: ClassNotFoundException) {
                continue
            } catch (_: LinkageError) {
                continue
            }
            if (!type.isEnum || !param.isAssignableFrom(type)) continue
            var fallback: Any? = null
            for (constant in type.enumConstants ?: emptyArray()) {
                val constantName = (constant as Enum<*>).name
                if (FAVOURITE_SOURCE == constantName) return constant
                if (PANEL_SOURCE == constantName) fallback = constant
            }
            if (fallback != null) return fallback
        }
        return null
    }

    private fun items(loader: ClassLoader?, refresh: Boolean): List<Any> {
        return try {
            val store = store(loader) ?: return emptyList()
            val itemType = Class.forName(ITEM, false, loader)
            val flow = store.javaClass.getMethod("getFavouriteStickersFlow")
            val before = Reflect.call(flow.invoke(store), "getValue")
            if (!refresh) return collect(before, itemType)
            try {
                store.javaClass.getMethod("refreshFavouriteStickers", java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, String::class.java)
                    .invoke(store, true, true, "favourite_tab")
            } catch (_: NoSuchMethodException) {
                return collect(before, itemType)
            } catch (_: LinkageError) {
                return collect(before, itemType)
            }
            val deadline = SystemClock.uptimeMillis() + 6_000L
            while (SystemClock.uptimeMillis() < deadline) {
                Thread.sleep(250)
                val value = Reflect.call(flow.invoke(store), "getValue")
                if (value !== before && collect(value, itemType).isNotEmpty()) return collect(value, itemType)
            }
            collect(Reflect.call(flow.invoke(store), "getValue"), itemType)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            emptyList()
        } catch (error: Throwable) {
            RuntimeLog.log("streak sticker favourites unavailable: ${error.javaClass.simpleName}")
            emptyList()
        }
    }

    @Throws(ReflectiveOperationException::class)
    private fun store(loader: ClassLoader?): Any? {
        val helper = Class.forName(HELPER, false, loader)
        var instance: Any? = null
        for (field in Reflect.fields(helper)) {
            if (Modifier.isStatic(field.modifiers) && field.type == helper) {
                field.isAccessible = true
                instance = field.get(null)
            }
        }
        if (instance == null) return null
        for (method in Reflect.methods(helper)) {
            if (method.parameterCount != 0 || Modifier.isStatic(method.modifiers)) continue
            try {
                method.returnType.getMethod("getFavouriteStickersFlow")
            } catch (_: NoSuchMethodException) {
                continue
            } catch (_: LinkageError) {
                continue
            }
            method.isAccessible = true
            return method.invoke(instance)
        }
        return null
    }

    private fun collect(value: Any?, itemType: Class<*>): List<Any> {
        val items = ArrayList<Any>()
        val listHolder = if (value != null && value !is List<*>) listInside(value) else value
        if (listHolder !is List<*>) return items
        for (entry in listHolder) {
            if (entry != null && itemType.isInstance(entry)) {
                items.add(entry)
                continue
            }
            val inner = nested(entry, itemType)
            if (inner != null) items.add(inner)
        }
        return items
    }

    private fun listInside(holder: Any): Any? {
        val data = Reflect.get(holder, "data")
        if (data is List<*>) return data
        var type: Class<*>? = holder.javaClass
        while (type != null && type != Any::class.java) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive) continue
                try {
                    field.isAccessible = true
                    val value = field.get(holder)
                    if (value is List<*>) return value
                } catch (_: Throwable) {
                }
            }
            type = type.superclass
        }
        return null
    }

    private fun nested(start: Any?, itemType: Class<*>): Any? {
        if (start == null) return null
        val seen = IdentityHashMap<Any, Boolean>()
        val queue = ArrayDeque<Array<Any?>>()
        queue.add(arrayOf(start, 0))
        while (queue.isNotEmpty() && seen.size < 40) {
            val entry = queue.poll() ?: break
            val value = entry[0] ?: continue
            if (seen.put(value, true) != null) continue
            if (itemType.isInstance(value)) return value
            val depth = entry[1] as Int
            if (depth >= 2) continue
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                if (type.name.startsWith("java.")) break
                for (field in Reflect.fields(type)) {
                    if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive) continue
                    try {
                        field.isAccessible = true
                        queue.add(arrayOf(field.get(value), depth + 1))
                    } catch (_: Throwable) {
                    }
                }
                type = type.superclass
            }
        }
        return null
    }

    private fun addresses(image: Any?): List<String> {
        val urls = ArrayList<String>()
        if (image == null) return urls
        val queue = ArrayDeque<Array<Any?>>()
        queue.add(arrayOf(image, 0))
        val seen = IdentityHashMap<Any, Boolean>()
        while (queue.isNotEmpty() && seen.size < 30) {
            val entry = queue.poll() ?: break
            val value = entry[0] ?: continue
            if (seen.put(value, true) != null) continue
            val list = Reflect.get(value, "urlList")
            if (list is List<*>) {
                for (url in list) {
                    if (url is String && DownloadFormat.webUrl(url)) urls.add(url)
                }
                if (urls.isNotEmpty()) return urls
            }
            val depth = entry[1] as Int
            if (depth >= 2) continue
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                if (type.name.startsWith("java.")) break
                for (field in Reflect.fields(type)) {
                    if (Modifier.isStatic(field.modifiers) || field.type.isPrimitive || field.type == String::class.java) continue
                    try {
                        field.isAccessible = true
                        queue.add(arrayOf(field.get(value), depth + 1))
                    } catch (_: Throwable) {
                    }
                }
                type = type.superclass
            }
        }
        return urls
    }
}
