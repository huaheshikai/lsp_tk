package com.eigenlux.roamer.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build

/** TikTok Sans from TikTok's own font split, with system fallbacks. */
object Fonts {
    private const val ASSET = "font/TikTokSans-VF.otf"
    @Volatile private var regularFace: Typeface? = null
    @Volatile private var semiboldFace: Typeface? = null
    @Volatile private var boldFace: Typeface? = null

    @JvmStatic
    fun regular(context: Context): Typeface =
        regularFace ?: load(context, 400).also { regularFace = it }

    @JvmStatic
    fun semibold(context: Context): Typeface =
        semiboldFace ?: load(context, 600).also { semiboldFace = it }

    @JvmStatic
    fun bold(context: Context): Typeface =
        boldFace ?: load(context, 700).also { boldFace = it }

    private fun load(context: Context, weight: Int): Typeface {
        try {
            val typeface = Typeface.Builder(context.assets, ASSET)
                .setFontVariationSettings("'wght' $weight")
                .setWeight(weight)
                .build()
            if (typeface != null) return typeface
        } catch (_: RuntimeException) {
            // The font split is optional; fall through to the system font.
        }
        return if (Build.VERSION.SDK_INT >= 28) {
            Typeface.create(Typeface.SANS_SERIF, weight, false)
        } else {
            if (weight >= 600) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }
}
