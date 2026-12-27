package com.eigenlux.roamer.chat

import com.eigenlux.roamer.core.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object StreakSendProtocol {
    @JvmStatic
    @Throws(NoSuchMethodException::class)
    fun sendMethod(type: Class<*>): Method {
        var match: Method? = null
        for (method in Reflect.publicMethods(type)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) || method.returnType != Void.TYPE ||
                p.size != 11 || p[0] != String::class.java || p[1] != String::class.java ||
                p[2] != String::class.java || p[3] != Map::class.java || p[4] != Map::class.java ||
                !p[9].isInterface
            ) continue
            var nullable = true
            for (index in 5 until p.size) nullable = nullable && !p[index].isPrimitive
            if (!nullable) continue
            if (match != null && match != method) throw NoSuchMethodException("Ambiguous send API")
            match = method
        }
        if (match == null) throw NoSuchMethodException("Streak send API unavailable")
        callbackMessageType(match.parameterTypes[9])
        match.isAccessible = true
        return match
    }

    @JvmStatic
    @Throws(NoSuchMethodException::class)
    fun callbackMessageType(callback: Class<*>): Class<*> {
        if (!callback.isInterface) throw NoSuchMethodException("Callback is not an interface")
        var message: Class<*>? = null
        var failure = false
        var batch = false
        for (method in Reflect.publicMethods(callback)) {
            if (method.declaringClass == Any::class.java || Modifier.isStatic(method.modifiers)) continue
            if (method.returnType != Void.TYPE) throw NoSuchMethodException("Unexpected callback result")
            val p = method.parameterTypes
            if (p.size < 2) continue
            if (p.size == 3 && List::class.java.isAssignableFrom(p[1]) && Map::class.java.isAssignableFrom(p[2])) {
                batch = true
                continue
            }
            if (List::class.java.isAssignableFrom(p[1])) continue
            val candidate = p[1]
            validateMessage(candidate)
            if (message != null && message != candidate) throw NoSuchMethodException("Ambiguous callback message")
            message = candidate
            failure = failure || p.size == 3
        }
        if (message == null || !failure || !batch) throw NoSuchMethodException("Unsupported callback protocol")
        return message
    }

    @Throws(NoSuchMethodException::class)
    private fun validateMessage(type: Class<*>) {
        if (type.getMethod("isSuccessStatus").returnType != Boolean::class.javaPrimitiveType ||
            type.getMethod("getConversationId").returnType != String::class.java ||
            type.getMethod("getUuid").returnType != String::class.java
        ) {
            throw NoSuchMethodException("Unsupported receipt identity")
        }
        for (name in arrayOf("getSender", "getMsgId")) {
            val result = type.getMethod(name).returnType
            if (result != Long::class.javaPrimitiveType && result != java.lang.Long::class.java && result != String::class.java) {
                throw NoSuchMethodException("Unsupported receipt field: $name")
            }
        }
    }
}
