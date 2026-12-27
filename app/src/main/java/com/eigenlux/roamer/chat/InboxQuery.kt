package com.eigenlux.roamer.chat

import com.eigenlux.roamer.core.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Matches only the method containing the existing query marker. 48.x removed one int. */
class InboxQuery private constructor(
    @JvmField val method: Method,
    private val selector: Int
) {
    @Throws(ReflectiveOperationException::class)
    fun invoke(target: Any?): Any? {
        val type = method.parameterTypes[selector]
        for (value in type.enumConstants ?: emptyArray()) {
            if ("ALL" != (value as Enum<*>).name) continue
            return if (selector == 1) {
                method.invoke(target, -1, value, null, false)
            } else {
                method.invoke(target, -1, -1, value, null, false)
            }
        }
        return null
    }

    companion object {
        @JvmStatic
        fun resolve(loader: ClassLoader?, hits: List<String>): InboxQuery? {
            var found: InboxQuery? = null
            for (hit in hits) {
                val hash = hit.lastIndexOf('#')
                if (hash < 1 || hash == hit.length - 1) continue
                val type = try {
                    Class.forName(hit.substring(0, hash), false, loader)
                } catch (_: ClassNotFoundException) {
                    continue
                } catch (_: LinkageError) {
                    continue
                }
                val name = hit.substring(hash + 1)
                for (method in Reflect.methods(type)) {
                    if (method.name != name || Modifier.isStatic(method.modifiers) ||
                        method.returnType.isPrimitive || method.isBridge
                    ) continue
                    val p = method.parameterTypes
                    if (p.size != 4 && p.size != 5) continue
                    val selector = p.size - 3
                    if (p[0] != Int::class.javaPrimitiveType || (selector == 2 && p[1] != Int::class.javaPrimitiveType) ||
                        !p[selector].isEnum || p[selector + 1].isPrimitive ||
                        p[selector + 2] != Boolean::class.javaPrimitiveType || !hasAll(p[selector])
                    ) continue
                    if (found != null && found.method != method) return null
                    found = InboxQuery(method, selector)
                }
            }
            found?.method?.isAccessible = true
            return found
        }

        // Do not initialize a host enum or open the inbox during installation.
        private fun hasAll(type: Class<*>): Boolean =
            Reflect.fields(type).any { it.isEnumConstant && it.name == "ALL" }
    }
}
