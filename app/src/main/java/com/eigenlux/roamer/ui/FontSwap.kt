package com.eigenlux.roamer.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.FontVariationAxis
import android.net.Uri
import android.os.Build
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Replaces TikTok's interface font.
 */
object FontSwap {
    private const val ENGINE_FINGERPRINT = "font/TikTokSans-VF.otf"
    private const val AXIS = "android.graphics.fonts.FontVariationAxis"
    const val SOURCE_SYSTEM = "system"
    const val SOURCE_FILE = "file"
    private const val MAX_SIZE = 20L * 1024 * 1024

    @Volatile private var base: Typeface? = null
    private val DERIVED = ConcurrentHashMap<Int, Typeface>()

    @JvmStatic
    fun file(context: Context): File = File(File(context.filesDir, "tpx_font"), "font")

    @JvmStatic
    fun install(context: Context, loader: ClassLoader?) {
        if (!Prefs.on(Prefs.FONT)) return
        base = load(context)
        if (base == null) {
            RuntimeLog.log("font: nothing to load")
            return
        }
        var engines = 0
        for (name in Discovery.classesUsing(ENGINE_FINGERPRINT)) {
            val type = Hooks.findClass(name, loader) ?: continue
            var byName: Method? = null
            var byAxes: Method? = null
            for (contract in type.interfaces) {
                for (declared in Reflect.methods(contract)) {
                    if (declared.returnType != Typeface::class.java) continue
                    val p = declared.parameterTypes
                    val own = try {
                        type.getDeclaredMethod(declared.name, *p)
                    } catch (_: NoSuchMethodException) {
                        continue
                    } catch (_: LinkageError) {
                        continue
                    }
                    if (Modifier.isAbstract(own.modifiers)) continue
                    if (p.size == 1 && p[0] == String::class.java) byName = own
                    else if (p.size == 3 && p[0].isArray && AXIS == p[0].componentType?.name &&
                        p[1] == java.lang.Integer.TYPE && p[2] == java.lang.Boolean.TYPE
                    ) byAxes = own
                }
            }
            if (byName == null || byAxes == null) continue
            val swap = object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    val original = param.getResult() as? Typeface ?: return
                    if (param.hasThrowable()) return
                    var weight = requestedWeight(param.args)
                    if (weight <= 0) {
                        weight = if (Build.VERSION.SDK_INT >= 28) original.weight else if (original.isBold) 700 else 400
                    }
                    val italic = if (param.args.size == 3 && param.args[2] is Boolean) {
                        param.args[2] as Boolean
                    } else {
                        original.isItalic
                    }
                    param.setResult(derive(original, weight, italic))
                }
            }
            try {
                Hooks.hook(byName, swap)
                Hooks.hook(byAxes, swap)
                engines++
            } catch (_: Throwable) {
            }
        }
        RuntimeLog.log("font: ${Prefs.text(Prefs.FONT_SOURCE)}, engines $engines")
    }

    private fun load(context: Context): Typeface? {
        if (SOURCE_FILE == Prefs.text(Prefs.FONT_SOURCE)) {
            val font = file(context)
            if (!font.isFile || !looksLikeFont(font)) return null
            return try {
                Typeface.createFromFile(font)
            } catch (_: RuntimeException) {
                null
            }
        }
        return Typeface.create("sans-serif", Typeface.NORMAL)
    }

    private fun requestedWeight(args: Array<Any?>): Int {
        if (args.size == 3 && args[0] is Array<*>) {
            for (axis in args[0] as Array<*>) {
                if (axis is FontVariationAxis && "wght" == axis.tag) {
                    return axis.styleValue.roundToInt()
                }
            }
            val w = args[1]
            if (w is Int && w in 100..1000) return w
        } else if (args.size == 1 && args[0] is String) {
            val name = (args[0] as String).lowercase(Locale.ROOT)
            return when {
                name.contains("black") || name.contains("heavy") -> 900
                name.contains("extrabold") -> 800
                name.contains("semibold") -> 600
                name.contains("bold") -> 700
                name.contains("medium") -> 500
                name.contains("light") -> 300
                name.contains("regular") -> 400
                else -> 0
            }
        }
        return 0
    }

    private fun derive(original: Typeface, weight: Int, italic: Boolean): Typeface {
        val chosen = base ?: return original
        val clamped = weight.coerceIn(1, 1000)
        val key = clamped * 2 + if (italic) 1 else 0
        DERIVED[key]?.let { return it }
        val made = try {
            if (Build.VERSION.SDK_INT >= 28) {
                Typeface.create(chosen, clamped, italic)
            } else {
                val style = if (clamped >= 600) {
                    if (italic) Typeface.BOLD_ITALIC else Typeface.BOLD
                } else {
                    if (italic) Typeface.ITALIC else Typeface.NORMAL
                }
                Typeface.create(chosen, style)
            }
        } catch (_: RuntimeException) {
            return original
        }
        DERIVED[key] = made
        return made
    }

    @JvmStatic
    fun importFont(context: Context, uri: Uri): String? {
        val target = file(context)
        val dir = target.parentFile
        if (dir != null && !dir.isDirectory && !dir.mkdirs()) return "storage"
        val temp = File(dir, "font.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return "read"
            input.use { stream ->
                FileOutputStream(temp).use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = stream.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > MAX_SIZE) return "size"
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (_: IOException) {
            temp.delete()
            return "read"
        } catch (_: SecurityException) {
            temp.delete()
            return "read"
        }
        if (!looksLikeFont(temp)) {
            temp.delete()
            return "format"
        }
        try {
            Typeface.createFromFile(temp)
        } catch (_: RuntimeException) {
            temp.delete()
            return "format"
        }
        if (!temp.renameTo(target)) {
            temp.delete()
            return "storage"
        }
        return null
    }

    private fun looksLikeFont(file: File): Boolean {
        val head = ByteArray(4)
        try {
            FileInputStream(file).use { stream ->
                if (stream.read(head) != 4) return false
            }
        } catch (_: IOException) {
            return false
        }
        val tag = ((head[0].toInt() and 0xFF) shl 24) or
            ((head[1].toInt() and 0xFF) shl 16) or
            ((head[2].toInt() and 0xFF) shl 8) or
            (head[3].toInt() and 0xFF)
        return tag == 0x00010000 || tag == 0x4F54544F || tag == 0x74727565 || tag == 0x74746366
    }
}
