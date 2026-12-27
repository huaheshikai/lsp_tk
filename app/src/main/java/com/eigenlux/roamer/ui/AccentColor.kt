package com.eigenlux.roamer.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Bitmap
import android.graphics.BlendModeColorFilter
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableContainer
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Parcel
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Executable
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Replaces TikTok's brand red with the user's color, and for the AMOLED theme the dark greys of
 * TikTok's dark theme with black.
 */
object AccentColor {
    const val BRAND = 0xFE2C55
    private val BRANDS = intArrayOf(BRAND, 0xFF3B5C, 0xFF576F, 0xFF5B48, 0xFF3059, 0xF51230)
    private const val TUX_ICON = "com.bytedance.tux.drawable.TuxIconDrawable"
    private val DARK = intArrayOf(0x121212, 0x161616, 0x161823, 0x181818)
    private const val SURFACE = 0x1E1E1E
    private const val AMOLED_SURFACE = 0x151515

    @Volatile private var accent = 0
    @Volatile private var recolor = false
    @Volatile private var amoled = false
    private var hooks = 0

    @Volatile private var iconClass: Class<*>? = null
    @Volatile private var iconFields: List<Field> = emptyList()
    private val CHECKED = Collections.synchronizedMap(WeakHashMap<Bitmap, Boolean>())
    @Volatile private var brandFilter: ColorMatrixColorFilter? = null
    private val OUTLINES = ThreadLocal.withInitial { IntArray(1) }
    private val UNCHANGED = ColorStateList.valueOf(0)
    private val SWAPPED = Collections.synchronizedMap(WeakHashMap<ColorStateList, ColorStateList>())

    private val COLOR = object : Hooks.Hook() {
        override fun after(param: Hooks.Call) {
            val value = param.getResult()
            if (value is Int) param.setResult(swap(value))
        }
    }

    private val LIST = object : Hooks.Hook() {
        override fun after(param: Hooks.Call) {
            val list = param.getResult() as? ColorStateList ?: return
            val swapped = swap(list)
            if (swapped !== list) param.setResult(swapped)
        }
    }

    private val ARGUMENT = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) {
            swapArguments(param)
        }
    }

    private val OUTLINE = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) { OUTLINES.get()!![0]++ }
        override fun after(param: Hooks.Call) { OUTLINES.get()!![0]-- }
    }

    private val OUTLINE_ARGUMENT = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) {
            OUTLINES.get()!![0]++
            swapArguments(param)
        }
        override fun after(param: Hooks.Call) { OUTLINES.get()!![0]-- }
    }

    private val MATRIX = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) {
            if (param.args.size != 1) return
            val arg = param.args[0]
            val matrix = when (arg) {
                is FloatArray -> arg
                is ColorMatrix -> arg.array
                else -> return
            }
            if (matrix.size != 20) return
            for (row in 0..2) {
                for (column in 0..3) if (matrix[row * 5 + column] != 0f) return
            }
            val rgb = (matrix[4].roundToInt() shl 16) or (matrix[9].roundToInt() shl 8) or matrix[14].roundToInt()
            if (!isBrand(rgb)) return
            val swapped = matrix.clone()
            swapped[4] = ((accent shr 16) and 0xFF).toFloat()
            swapped[9] = ((accent shr 8) and 0xFF).toFloat()
            swapped[14] = (accent and 0xFF).toFloat()
            param.args[0] = if (arg is FloatArray) swapped else ColorMatrix(swapped)
        }
    }

    private val PICTURE = object : Hooks.Hook() {
        override fun before(param: Hooks.Call) {
            if (param.args.isNotEmpty()) recolorTree(param.args[0], 0)
        }
    }

    private val THEME = object : Hooks.Hook() {
        override fun after(param: Hooks.Call) {
            if (param.getResult() != true) return
            val value = param.args[1] as? TypedValue ?: return
            if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
                value.data = swap(value.data)
            }
        }
    }

    private val COMPLEX = object : Hooks.Hook() {
        override fun after(param: Hooks.Call) {
            val list = param.getResult() as? ColorStateList ?: return
            val swapped = swap(list)
            if (swapped !== list) param.setResult(swapped)
        }
    }

    @JvmStatic
    fun install() {
        accent = Prefs.number(Prefs.ACCENT_COLOR).toInt() and 0xFFFFFF
        recolor = Prefs.on(Prefs.ACCENT) && accent != BRAND
        amoled = Prefs.on(Prefs.AMOLED)
        if (!recolor && !amoled) return
        hookColors(Resources::class.java)
        hookColors(TypedArray::class.java)
        hooks += Hooks.hookAll(Color::class.java, "parseColor", COLOR)
        hooks += Hooks.hookAll(TypedArray::class.java, "getComplexColor", COMPLEX)
        hooks += Hooks.hookAll(Resources.Theme::class.java, "resolveAttribute", THEME)
        hooks += Hooks.hookAll(GradientDrawable::class.java, "setColor", ARGUMENT)
        hooks += Hooks.hookAll(GradientDrawable::class.java, "setStroke", OUTLINE_ARGUMENT)
        hooks += Hooks.hookAll(GradientDrawable::class.java, "updateGradientDrawableStroke", OUTLINE)
        hooks += Hooks.hookAll(View::class.java, "setBackgroundColor", ARGUMENT)
        hooks += Hooks.hookAll(TextView::class.java, "setTextColor", ARGUMENT)
        if (recolor) {
            hooks += Hooks.hookAll(Color::class.java, "argb", COLOR)
            hooks += Hooks.hookAll(Color::class.java, "rgb", COLOR)
            hooks += Hooks.hookConstructors(ForegroundColorSpan::class.java, ARGUMENT)
            hooks += Hooks.hookAll(ImageView::class.java, "setImageDrawable", PICTURE)
            hooks += Hooks.hookConstructors(PorterDuffColorFilter::class.java, ARGUMENT)
            if (Build.VERSION.SDK_INT >= 29) {
                hooks += Hooks.hookConstructors(BlendModeColorFilter::class.java, ARGUMENT)
            }
            hooks += Hooks.hookConstructors(ColorMatrixColorFilter::class.java, MATRIX)
        }
        RuntimeLog.log("colors: hooks=$hooks accent=$recolor amoled=$amoled")
    }

    @JvmStatic
    fun installIcons(loader: ClassLoader?) {
        if (!recolor) return
        val icon = Hooks.findClass(TUX_ICON, loader)
        if (icon == null) {
            RuntimeLog.log("accent color: picture icons not found")
            return
        }
        for (method in Reflect.methods(icon)) {
            val p = method.parameterTypes
            if (Modifier.isStatic(method.modifiers) && method.returnType == Void.TYPE &&
                p.size == 2 && p[0] == Drawable::class.java && p[1] == java.lang.Integer.TYPE
            ) {
                Hooks.hook(method, ARGUMENT)
                hooks++
            }
        }
        val fields = ArrayList<Field>()
        for (field in Reflect.fields(icon)) {
            if (field.type == Drawable::class.java) {
                field.isAccessible = true
                fields.add(field)
            }
        }
        iconFields = fields
        iconClass = icon
        hooks += Hooks.hookAll(icon, "draw", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                for (field in fields) {
                    try {
                        val picture = field.get(param.thisObject)
                        if (picture is Drawable) swapFilter(picture)
                    } catch (_: IllegalAccessException) {
                    }
                }
            }
        })
        Hooks.hookConstructors(icon, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                for (field in fields) {
                    try {
                        val inner = field.get(param.thisObject)
                        if (inner is BitmapDrawable) recolor(inner)
                    } catch (_: IllegalAccessException) {
                    }
                }
            }
        })
    }

    private fun recolorTree(drawable: Any?, depth: Int) {
        if (depth > 3 || drawable == null) return
        when {
            drawable is BitmapDrawable -> recolor(drawable)
            drawable is DrawableContainer -> {
                val state = drawable.constantState
                if (state is DrawableContainer.DrawableContainerState) {
                    state.children?.forEach { recolorTree(it, depth + 1) }
                }
            }
            drawable is LayerDrawable -> {
                for (i in 0 until drawable.numberOfLayers) recolorTree(drawable.getDrawable(i), depth + 1)
            }
            iconClass?.isInstance(drawable) == true -> {
                for (field in iconFields) {
                    try {
                        recolorTree(field.get(drawable), depth + 1)
                    } catch (_: IllegalAccessException) {
                    }
                }
            }
        }
    }

    private fun swapFilter(picture: Drawable) {
        if (picture !is BitmapDrawable) return
        val bitmap = picture.bitmap ?: return
        if (CHECKED[bitmap] == null) recolor(picture)
        if (CHECKED[bitmap] != true) return
        val filter = brandFilter ?: ColorMatrixColorFilter(brandMatrix()).also { brandFilter = it }
        if (picture.colorFilter !== filter) picture.colorFilter = filter
    }

    private fun recolor(drawable: BitmapDrawable) {
        val bitmap = drawable.bitmap ?: return
        var brand = CHECKED[bitmap]
        if (brand == null) {
            var readable: Bitmap? = bitmap
            if (Build.VERSION.SDK_INT >= 26 && bitmap.config == Bitmap.Config.HARDWARE) {
                readable = try {
                    bitmap.copy(Bitmap.Config.ARGB_8888, false)
                } catch (_: RuntimeException) {
                    null
                }
            }
            brand = readable != null && hasBrand(readable)
            if (readable != null && readable !== bitmap) readable.recycle()
            CHECKED[bitmap] = brand
        }
        if (!brand) return
        val filter = brandFilter ?: ColorMatrixColorFilter(brandMatrix()).also { brandFilter = it }
        drawable.colorFilter = filter
    }

    private fun hasBrand(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        val step = maxOf(1, maxOf(w, h) / 48)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val pixel = bitmap.getPixel(x, y)
                if ((pixel ushr 24) == 0xFF && isBrandPicture(pixel and 0xFFFFFF)) return true
                x += step
            }
            y += step
        }
        return false
    }

    private fun brandMatrix(): FloatArray {
        val red = ((BRAND shr 16) and 0xFF).toFloat()
        val rest = (((BRAND shr 8) and 0xFF) + (BRAND and 0xFF)) / 2f
        val matrix = FloatArray(20)
        val target = intArrayOf((accent shr 16) and 0xFF, (accent shr 8) and 0xFF, accent and 0xFF)
        for (channel in 0..2) {
            val a = (target[channel] - rest) / (red - rest)
            val b = (1 - a) / 2f
            matrix[channel * 5] = a
            matrix[channel * 5 + 1] = b
            matrix[channel * 5 + 2] = b
        }
        matrix[18] = 1f
        return matrix
    }

    @JvmStatic
    fun installFor(context: Context?) {
        if ((!recolor && !amoled) || context == null) return
        var type: Class<*>? = context.resources.javaClass
        while (type != null && type != Resources::class.java) {
            hookColors(type)
            type = type.superclass
        }
    }

    private fun hookColors(type: Class<*>) {
        for (method in Reflect.methods(type)) {
            if (method.isSynthetic || Modifier.isAbstract(method.modifiers)) continue
            if (method.name == "getColor" && method.returnType == java.lang.Integer.TYPE) {
                Hooks.hook(method, COLOR)
                hooks++
            } else if (method.name == "getColorStateList" && method.returnType == ColorStateList::class.java) {
                Hooks.hook(method, LIST)
                hooks++
            }
        }
    }

    private fun swapArguments(param: Hooks.Call) {
        val args = param.args
        val types = (param.method as? Executable)?.parameterTypes
        for (i in args.indices) {
            val arg = args[i]
            if (arg is Int && types != null && i < types.size && types[i] == java.lang.Integer.TYPE) {
                val swapped = swap(arg)
                if (swapped != arg) args[i] = swapped
            } else if (arg is ColorStateList) {
                args[i] = swap(arg)
            }
        }
    }

    private fun outline(): Boolean = OUTLINES.get()!![0] > 0

    @JvmStatic
    fun applyDarkMode(context: Context?) {
        if (context == null) return
        val modes = context.getSharedPreferences("sp_dark_mode", Context.MODE_PRIVATE)
        val saved = "tpx_saved_dark_mode"
        if (Prefs.on(Prefs.AMOLED)) {
            val current = modes.getInt("dark_mode", 1)
            if (current == 2) return
            val editor = modes.edit().putInt("dark_mode", 2)
            if (!modes.contains(saved)) editor.putInt(saved, current)
            editor.apply()
        } else if (modes.contains(saved)) {
            modes.edit().putInt("dark_mode", modes.getInt(saved, 1)).remove(saved).apply()
        }
    }

    @JvmStatic
    fun swap(list: ColorStateList): ColorStateList {
        if (!list.isStateful) {
            val color = list.defaultColor
            val swapped = swap(color)
            return if (swapped == color) list else ColorStateList.valueOf(swapped)
        }
        if (outline()) return rebuild(list)
        val known = SWAPPED[list]
        if (known != null) return if (known === UNCHANGED) list else known
        val swapped = rebuild(list)
        SWAPPED[list] = if (swapped === list) UNCHANGED else swapped
        return swapped
    }

    private fun rebuild(list: ColorStateList): ColorStateList {
        val parcel = Parcel.obtain()
        return try {
            list.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val count = parcel.readInt()
            val states = Array(count) { parcel.createIntArray() }
            val colors = parcel.createIntArray() ?: return list
            if (colors.size != count) return list
            var changed = false
            for (i in 0 until count) {
                val swapped = swap(colors[i])
                changed = changed || swapped != colors[i]
                colors[i] = swapped
            }
            if (changed) ColorStateList(states, colors) else list
        } catch (_: RuntimeException) {
            list
        } finally {
            parcel.recycle()
        }
    }

    private fun isBrandPicture(rgb: Int): Boolean =
        abs(((rgb shr 16) and 0xFF) - ((BRAND shr 16) and 0xFF)) <= 3 &&
            abs(((rgb shr 8) and 0xFF) - ((BRAND shr 8) and 0xFF)) <= 3 &&
            abs((rgb and 0xFF) - (BRAND and 0xFF)) <= 3

    private fun isBrand(rgb: Int): Boolean = BRANDS.any { brand ->
        abs(((rgb shr 16) and 0xFF) - ((brand shr 16) and 0xFF)) <= 3 &&
            abs(((rgb shr 8) and 0xFF) - ((brand shr 8) and 0xFF)) <= 3 &&
            abs((rgb and 0xFF) - (brand and 0xFF)) <= 3
    }

    @JvmStatic
    fun swap(color: Int): Int {
        val rgb = color and 0xFFFFFF
        if (recolor && isBrand(rgb)) return (color and 0xFF000000.toInt()) or accent
        if (amoled && !outline()) {
            for (dark in DARK) if (rgb == dark) return color and 0xFF000000.toInt()
            if (rgb == SURFACE) return (color and 0xFF000000.toInt()) or AMOLED_SURFACE
        }
        return color
    }
}
