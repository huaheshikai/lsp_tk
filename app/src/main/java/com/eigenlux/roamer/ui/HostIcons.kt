package com.eigenlux.roamer.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.widget.ImageView

/** Use the installed app's scalable icons. Never assume a resource number or ship its assets. */
object HostIcons {
    private const val TYPE = "com.bytedance.tux.icon.TuxIconView"

    @JvmStatic
    fun create(context: Context, name: String, size: Int, tint: Int): ImageView? {
        return try {
            val type = Class.forName(TYPE, false, context.classLoader)
            val image = type.getConstructor(Context::class.java).newInstance(context) as ImageView
            configure(image, name, size, size, tint)
            image
        } catch (_: ReflectiveOperationException) {
            null
        } catch (_: LinkageError) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    @JvmStatic
    fun isIcon(view: Any?): Boolean = view != null && TYPE == view.javaClass.name

    @JvmStatic
    @SuppressLint("DiscouragedApi")
    @Throws(ReflectiveOperationException::class)
    fun configure(image: ImageView, name: String, width: Int, height: Int, tint: Int) {
        val context = image.context
        val id = context.resources.getIdentifier("icon_$name", "raw", context.packageName)
        if (id == 0) throw NoSuchFieldException("icon_$name")
        val type = image.javaClass
        type.getMethod("setIconRes", java.lang.Integer.TYPE).invoke(image, id)
        type.getMethod("setIconWidth", java.lang.Integer.TYPE).invoke(image, width)
        type.getMethod("setIconHeight", java.lang.Integer.TYPE).invoke(image, height)
        type.getMethod("setTintColor", java.lang.Integer.TYPE).invoke(image, tint)
        image.contentDescription = null
        image.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
}
