package com.eigenlux.roamer.core

import android.util.Log
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * The few hook primitives the module needs, independent of the Xposed API flavour.
 * Feature code only ever talks to this class.
 */
object Hooks {
    interface Backend {
        fun hook(target: Member, hook: Hook)

        fun log(message: String)

        fun framework(): String = javaClass.name
    }

    /** Before/after callbacks around the original method, with the familiar Xposed semantics. */
    abstract class Hook {
        @Throws(Throwable::class)
        open fun before(call: Call) {}

        @Throws(Throwable::class)
        open fun after(call: Call) {}
    }

    /**
     * Replaces the method body with what [replace] returns. If it fails, TikTok's own method
     * runs instead: a failure of ours never reaches TikTok as an exception.
     */
    abstract class Replace : Hook() {
        @Throws(Throwable::class)
        protected abstract fun replace(call: Call): Any?

        final override fun before(call: Call) {
            try {
                call.setResult(replace(call))
            } catch (error: Throwable) {
                log("replace failed: $error")
            }
        }
    }

    class Call(
        @JvmField val method: Member,
        @JvmField val thisObject: Any?,
        args: Array<Any?>?,
    ) {
        @JvmField
        val args: Array<Any?> = args ?: emptyArray()
        private var resultValue: Any? = null
        private var throwableValue: Throwable? = null

        @JvmField
        var returnEarly: Boolean = false

        fun getResult(): Any? = resultValue

        fun getThrowable(): Throwable? = throwableValue

        fun hasThrowable(): Boolean = throwableValue != null

        /** In a before-callback this skips the original method. */
        fun setResult(value: Any?) {
            resultValue = value
            throwableValue = null
            returnEarly = true
        }

        fun setThrowable(error: Throwable?) {
            throwableValue = error
            resultValue = null
            returnEarly = true
        }

        /** Records what the original (or an early return) produced, before the after-callback runs. */
        fun finish(value: Any?, error: Throwable?) {
            resultValue = value
            throwableValue = error
            returnEarly = false
        }
    }

    private const val TAG = "TiktokPatchXposed"
    private val EXTRAS: MutableMap<Any, MutableMap<String, Any?>> = Collections.synchronizedMap(WeakHashMap())

    @Volatile
    private var backend: Backend? = null

    /** Which entry point runs the module (modern libxposed API), for bug reports. */
    @JvmStatic
    fun backendName(): String {
        val active = backend ?: return "none"
        return try {
            active.framework()
        } catch (_: RuntimeException) {
            active.javaClass.name
        } catch (_: LinkageError) {
            active.javaClass.name
        }
    }

    /** First entry point wins; the other one stays idle if a framework loads both. */
    @JvmStatic
    @Synchronized
    fun attach(implementation: Backend): Boolean {
        if (backend != null || System.getProperties().putIfAbsent("tiktokpatchxposed.entry", TAG) != null) {
            return false
        }
        backend = implementation
        return true
    }

    @JvmStatic
    fun hook(target: Member, hook: Hook) {
        val active = backend ?: throw IllegalStateException("No Xposed backend")
        active.hook(target, hook)
    }

    /** Hooks every non-abstract declared method with this name. */
    @JvmStatic
    fun hookAll(type: Class<*>, name: String, hook: Hook): Int {
        var count = 0
        for (method in Reflect.methods(type)) {
            if (method.name != name || Modifier.isAbstract(method.modifiers)) continue
            hook(method, hook)
            count++
        }
        return count
    }

    /**
     * One hook of many: when the framework refuses this method, it is skipped and logged, and the
     * feature keeps its other hooks.
     */
    @JvmStatic
    fun tryHook(target: Member, hook: Hook): Boolean = try {
        hook(target, hook)
        true
    } catch (error: Throwable) {
        log("skipped hook ${target.declaringClass.name}#${target.name}: $error")
        false
    }

    @JvmStatic
    fun hookConstructors(type: Class<*>, hook: Hook): Int {
        var count = 0
        for (constructor in Reflect.constructors(type)) {
            hook(constructor, hook)
            count++
        }
        return count
    }

    /** `findAndHook(type, "name", ParamType.class, ..., hook)` for a method declared by `type`. */
    @JvmStatic
    fun findAndHook(type: Class<*>, name: String, vararg typesAndHook: Any) {
        val parameters = Array<Class<*>>(typesAndHook.size - 1) { i -> typesAndHook[i] as Class<*> }
        try {
            hook(type.getDeclaredMethod(name, *parameters), typesAndHook[parameters.size] as Hook)
        } catch (_: NoSuchMethodException) {
            throw NoSuchMethodError("${type.name}#$name")
        } catch (_: LinkageError) {
            throw NoSuchMethodError("${type.name}#$name")
        }
    }

    @JvmStatic
    fun constant(value: Any?): Hook = object : Hook() {
        override fun before(call: Call) {
            call.setResult(value)
        }
    }

    /** A class by name; a TikTok class that moved to another package is found by its simple name. */
    @JvmStatic
    fun findClass(name: String, loader: ClassLoader?): Class<*>? = try {
        Class.forName(name, false, loader ?: ClassLoader.getSystemClassLoader())
    } catch (_: ClassNotFoundException) {
        Relocated.find(name, loader)
    } catch (_: LinkageError) {
        Relocated.find(name, loader)
    }

    @JvmStatic
    fun setField(target: Any, name: String, value: Any?) {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            try {
                val field: Field = type.getDeclaredField(name)
                field.isAccessible = true
                field.set(target, value)
                return
            } catch (_: NoSuchFieldException) {
                // Keep looking in the superclass.
            } catch (_: LinkageError) {
                // Keep looking in the superclass.
            } catch (error: IllegalAccessException) {
                throw IllegalStateException(error)
            }
            type = type.superclass
        }
        throw NoSuchFieldError(name)
    }

    /** Values the module remembers for a TikTok object, dropped together with the object. */
    @JvmStatic
    fun getExtra(target: Any, key: String): Any? {
        synchronized(EXTRAS) {
            return EXTRAS[target]?.get(key)
        }
    }

    @JvmStatic
    fun setExtra(target: Any, key: String, value: Any?) {
        synchronized(EXTRAS) {
            val values = EXTRAS.getOrPut(target) { HashMap() }
            values[key] = value
        }
    }

    @JvmStatic
    fun log(message: String) {
        val active = backend
        if (active != null) active.log(message) else Log.i(TAG, message)
    }

    /** Callback errors are logged and never reach TikTok. */
    @JvmStatic
    fun before(hook: Hook, call: Call) {
        try {
            hook.before(call)
        } catch (error: Throwable) {
            call.returnEarly = false
            log("hook failed: $error")
        }
    }

    @JvmStatic
    fun after(hook: Hook, call: Call) {
        val result = call.getResult()
        val throwable = call.getThrowable()
        try {
            hook.after(call)
        } catch (error: Throwable) {
            call.finish(result, throwable)
            log("hook failed: $error")
        }
    }
}
