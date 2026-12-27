package com.eigenlux.roamer.core

import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/** Cached reflective access; feed filtering touches every item, so lookups must not repeat. */
object Reflect {
    private val MISSING = Any()
    private val NO_ARGUMENTS = emptyArray<Any?>()

    // Cache by the actual class, including its loader. The hot path needs no concatenated keys.
    private val METHODS = ConcurrentHashMap<Class<*>, MutableMap<String, Any>>()
    private val FIELDS = ConcurrentHashMap<Class<*>, MutableMap<String, Any>>()

    /** Classes already noted in the log; a class is scanned many times, the line is written once. */
    private val NOTED: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    @JvmStatic
    fun method(type: Class<*>, name: String): Method? {
        val members = METHODS.computeIfAbsent(type) { ConcurrentHashMap(4) }
        var cached = members[name]
        if (cached == null) {
            cached = MISSING
            var current: Class<*>? = type
            while (current != null && cached === MISSING) {
                try {
                    val method = current.getDeclaredMethod(name)
                    method.isAccessible = true
                    cached = method
                } catch (_: Throwable) {
                }
                current = current.superclass
            }
            members[name] = cached
        }
        return if (cached === MISSING) null else cached as Method
    }

    /**
     * The class's declared methods whose signatures load. On some builds a method names a class
     * that fails to resolve, and its getParameterTypes() throws NoClassDefFoundError (#12); one
     * such method must not hide the others.
     */
    @JvmStatic
    fun methods(type: Class<*>): Array<Method> = try {
        usable(type, type.declaredMethods)
    } catch (error: Throwable) {
        skipped(type, -1, error)
        emptyArray()
    }

    /** Public methods, own and inherited, whose signatures load; see [methods]. */
    @JvmStatic
    fun publicMethods(type: Class<*>): Array<Method> = try {
        usable(type, type.methods)
    } catch (error: Throwable) {
        skipped(type, -1, error)
        emptyArray()
    }

    /** Declared fields whose types load; see [methods]. */
    @JvmStatic
    fun fields(type: Class<*>): Array<Field> {
        val all = try {
            type.declaredFields
        } catch (error: Throwable) {
            skipped(type, -1, error)
            return emptyArray()
        }
        var kept = 0
        var first: Throwable? = null
        for (field in all) {
            try {
                field.type
                all[kept++] = field
            } catch (error: Throwable) {
                if (first == null) first = error
            }
        }
        if (first != null) skipped(type, all.size - kept, first)
        return if (first == null) all else Array(kept) { all[it] }
    }

    /** Declared constructors whose parameters load; see [methods]. */
    @JvmStatic
    fun constructors(type: Class<*>): Array<Constructor<*>> {
        val all = try {
            type.declaredConstructors
        } catch (error: Throwable) {
            skipped(type, -1, error)
            return emptyArray()
        }
        var kept = 0
        var first: Throwable? = null
        for (constructor in all) {
            try {
                constructor.parameterTypes
                all[kept++] = constructor
            } catch (error: Throwable) {
                if (first == null) first = error
            }
        }
        if (first != null) skipped(type, all.size - kept, first)
        return if (first == null) all else Array(kept) { all[it] }
    }

    private fun usable(type: Class<*>, all: Array<Method>): Array<Method> {
        var kept = 0
        var first: Throwable? = null
        for (method in all) {
            try {
                method.parameterTypes
                method.returnType
                all[kept++] = method
            } catch (error: Throwable) {
                if (first == null) first = error
            }
        }
        if (first != null) skipped(type, all.size - kept, first)
        return if (first == null) all else Array(kept) { all[it] }
    }

    /** Notes members skipped on this device (count -1: the whole class), so bug reports show it. */
    private fun skipped(type: Class<*>?, count: Int, error: Throwable) {
        val name = type?.name ?: "?"
        if (!NOTED.add(name) || NOTED.size > 50) return
        try {
            val detail = if (count < 0) "all members" else "$count member(s)"
            RuntimeLog.log("reflect: skipped $detail of $name: ${error.javaClass.simpleName}: ${error.message}")
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun field(type: Class<*>, name: String): Field? {
        val members = FIELDS.computeIfAbsent(type) { ConcurrentHashMap(4) }
        var cached = members[name]
        if (cached == null) {
            cached = MISSING
            var current: Class<*>? = type
            while (current != null && cached === MISSING) {
                try {
                    val field = current.getDeclaredField(name)
                    field.isAccessible = true
                    cached = field
                } catch (_: Throwable) {
                }
                current = current.superclass
            }
            members[name] = cached
        }
        return if (cached === MISSING) null else cached as Field
    }

    @JvmStatic
    fun call(target: Any?, name: String): Any? {
        if (target == null) return null
        val method = method(target.javaClass, name) ?: return null
        return try {
            method.invoke(target, *NO_ARGUMENTS)
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    fun callBoolean(target: Any?, name: String): Boolean = call(target, name) == true

    @JvmStatic
    fun get(target: Any?, name: String): Any? {
        if (target == null) return null
        val field = field(target.javaClass, name) ?: return null
        return try {
            field.get(target)
        } catch (_: Throwable) {
            null
        }
    }

    @JvmStatic
    fun getBoolean(target: Any?, name: String): Boolean = get(target, name) == true
}
