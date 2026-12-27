package com.eigenlux.roamer.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Small view lookups shared by the features that add to TikTok's own screens. */
object Views {
    private const val RECYCLER = "androidx.recyclerview.widget.RecyclerView"

    @JvmStatic
    fun activity(context: Context?): Activity? {
        var current = context
        var depth = 0
        while (current != null && depth < 10) {
            if (current is Activity) return current
            if (current !is ContextWrapper) return null
            current = current.baseContext
            depth++
        }
        return null
    }

    @JvmStatic
    fun isRecycler(view: View): Boolean {
        var type: Class<*>? = view.javaClass
        while (type != null && type != View::class.java) {
            if (RECYCLER == type.name) return true
            type = type.superclass
        }
        return false
    }

    @JvmStatic
    fun firstText(view: View): TextView? {
        if (view is TextView && view.text.isNotEmpty()) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            val found = firstText(view.getChildAt(i))
            if (found != null) return found
        }
        return null
    }
}
