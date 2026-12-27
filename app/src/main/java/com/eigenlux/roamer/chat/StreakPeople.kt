package com.eigenlux.roamer.chat

import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Names and avatars of streak partners, from what TikTok already has on the phone: its in-memory
 * user cache first, then its contacts database. Neither asks the server.
 */
object StreakPeople {
    private const val CONTACTS = "com.ss.android.ugc.aweme.im.contacts.api.IMContactApi"
    private const val USER = "com.ss.android.ugc.aweme.im.contacts.api.model.IMUser"

    class Person(
        @JvmField val name: String?,
        @JvmField val handle: String?,
        @JvmField val avatar: String?
    )

    /** By peer uid; people TikTok does not know locally are missing. Off the main thread. */
    @JvmStatic
    fun lookup(partners: List<AutoStreakManager.Partner>): Map<String, Person> {
        val result = HashMap<String, Person>()
        val loader = AutoStreakManager.loader() ?: return result
        try {
            val contacts = StreakApi.service(loader, CONTACTS)
            val user = Class.forName(USER, false, loader)
            val memory = reader(contacts, user, String::class.java, String::class.java)
            val database = reader(contacts, user, String::class.java, String::class.java, java.lang.Boolean.TYPE)
            for (partner in partners) {
                var found: Any? = null
                try {
                    if (memory != null) found = (memory[1] as Method).invoke(memory[0], partner.peer, null)
                    if (found == null && database != null) {
                        found = (database[1] as Method).invoke(database[0], partner.peer, "streak_settings", false)
                    }
                } catch (_: ReflectiveOperationException) {
                    found = null
                } catch (_: RuntimeException) {
                    found = null
                }
                if (found != null) result[partner.peer] = person(found)
            }
        } catch (error: Throwable) {
            RuntimeLog.log("streak names unavailable: ${error.javaClass.simpleName}")
        }
        return result
    }

    @Throws(ReflectiveOperationException::class)
    private fun reader(service: Any, user: Class<*>, vararg shape: Class<*>): Array<Any>? {
        for (getter in Reflect.publicMethods(service.javaClass)) {
            if (getter.parameterCount != 0 || getter.returnType.isPrimitive ||
                Modifier.isStatic(getter.modifiers) || getter.declaringClass == Any::class.java
            ) continue
            var only: Method? = null
            var count = 0
            for (method in Reflect.publicMethods(getter.returnType)) {
                if (method.returnType == user && method.parameterTypes.contentEquals(shape)) {
                    only = method
                    count++
                }
            }
            if (count != 1 || only == null) continue
            val owner = getter.invoke(service) ?: continue
            only.isAccessible = true
            return arrayOf(owner, only)
        }
        return null
    }

    private fun person(user: Any): Person {
        val name = text(Reflect.call(user, "getNickName"))
        val handle = text(Reflect.call(user, "getUniqueId"))
        var avatar: String? = null
        for (getter in arrayOf("getAvatarThumb", "getAvatarMedium")) {
            val model = Reflect.call(user, getter)
            val urls = if (model == null) null else Reflect.call(model, "getUrlList")
            if (urls is List<*>) {
                for (url in urls) {
                    if (url is String && url.startsWith("http")) {
                        avatar = url
                        break
                    }
                }
            }
            if (avatar != null) break
        }
        return Person(name, handle, avatar)
    }

    private fun text(value: Any?): String? =
        if (value is String && value.trim().isNotEmpty()) value.trim() else null
}
