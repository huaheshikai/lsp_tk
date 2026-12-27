package com.eigenlux.roamer.ui

import android.graphics.Color

/**
 * Colors for the module's own surfaces. [of] matches TikTok's settings screens, for the
 * pieces drawn inside TikTok's panels; [settings] is the module's own monochrome look
 * for its settings screen.
 */
class Palette private constructor(
    @JvmField val dark: Boolean,
    @JvmField val hostSettings: Boolean,
    @JvmField val mono: Boolean,
    @JvmField val background: Int,
    @JvmField val statusBar: Int,
    @JvmField val card: Int,
    @JvmField val pressed: Int,
    @JvmField val textPrimary: Int,
    @JvmField val textSecondary: Int,
    @JvmField val textTertiary: Int,
    @JvmField val icon: Int,
    @JvmField val chevron: Int,
    @JvmField val field: Int,
    @JvmField val accent: Int,
    @JvmField val trackOn: Int,
    @JvmField val trackOff: Int,
    @JvmField val thumb: Int,
    @JvmField val deep: Int,
    @JvmField val frost: Int,
    @JvmField val warm: Int,
    @JvmField val onWarm: Int,
    @JvmField val hairline: Int
) {
    companion object {
        private val DARK = ofBase(true)
        private val LIGHT = ofBase(false)

        private fun ofBase(dark: Boolean): Palette {
            val background = if (dark) 0xFF000000.toInt() else 0xFFF5F5F5.toInt()
            val statusBar = if (dark) 0xFF121212.toInt() else 0xFFFFFFFF.toInt()
            val card = if (dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
            val pressed = if (dark) 0xFF2C2C2C.toInt() else 0xFFEDEDED.toInt()
            val textPrimary = if (dark) 0xFFF6F6F6.toInt() else 0xFF161823.toInt()
            val textSecondary = if (dark) 0xFF999999.toInt() else 0xFF757575.toInt()
            val textTertiary = if (dark) 0xFF787878.toInt() else 0xFF8A8B91.toInt()
            val chevron = if (dark) 0xFF787878.toInt() else 0xFFA8A8A8.toInt()
            val field = if (dark) 0xFF2A2A2A.toInt() else 0xFFF1F1F2.toInt()
            val trackOff = if (dark) 0xFF484848.toInt() else 0xFFE0E0E0.toInt()
            val deep = if (dark) 0xFF1B2A4A.toInt() else 0xFFE3ECFB.toInt()
            val frost = if (dark) 0xFFA9C4F5.toInt() else 0xFF2F5FD0.toInt()
            val warm = if (dark) 0xFFF2B866.toInt() else 0xFFFBEFD9.toInt()
            val onWarm = if (dark) 0xFF3A2A12.toInt() else 0xFF8A5510.toInt()
            return Palette(
                dark = dark, hostSettings = false, mono = false,
                background = background, statusBar = statusBar, card = card, pressed = pressed,
                textPrimary = textPrimary, textSecondary = textSecondary, textTertiary = textTertiary,
                icon = textTertiary, chevron = chevron, field = field,
                accent = 0xFFFE2C55.toInt(), trackOn = 0xFF20D5EC.toInt(), trackOff = trackOff,
                thumb = 0xFFFFFFFF.toInt(), deep = deep, frost = frost, warm = warm, onWarm = onWarm, hairline = 0
            )
        }

        private fun mono(dark: Boolean, amoled: Boolean, accentColor: Int): Palette {
            val background = if (dark) (if (amoled) 0xFF000000.toInt() else 0xFF0A0A0B.toInt()) else 0xFFF2F2F4.toInt()
            val card = if (dark) (if (amoled) 0xFF0F1012.toInt() else 0xFF141518.toInt()) else 0xFFFFFFFF.toInt()
            val pressed = if (dark) 0xFF1E1F23.toInt() else 0xFFEBEBED.toInt()
            val textPrimary = if (dark) 0xFFEDEEF0.toInt() else 0xFF0D0D0F.toInt()
            val textSecondary = if (dark) 0xFF8A8F98.toInt() else 0xFF6B6F78.toInt()
            val textTertiary = if (dark) 0xFF5E636D.toInt() else 0xFF9DA1A9.toInt()
            val trackOff = if (dark) 0xFF26282D.toInt() else 0xFFDCDDE1.toInt()
            val thumb = if (dark) 0xFF6B717C.toInt() else 0xFFFFFFFF.toInt()
            val hairline = if (dark) 0x14FFFFFF else 0x14000000
            val resolvedAccent = if (accentColor != 0) accentColor else textPrimary
            return Palette(
                dark = dark, hostSettings = false, mono = true,
                background = background, statusBar = background, card = card, pressed = pressed,
                textPrimary = textPrimary, textSecondary = textSecondary, textTertiary = textTertiary,
                icon = textTertiary, chevron = textTertiary, field = card,
                accent = resolvedAccent, trackOn = resolvedAccent, trackOff = trackOff,
                thumb = thumb, deep = card, frost = textSecondary,
                warm = textPrimary, onWarm = background, hairline = hairline
            )
        }

        @JvmStatic
        fun preview(dark: Boolean, amoled: Boolean, accentColor: Int): Palette {
            val background = if (dark) (if (amoled) 0xFF000000.toInt() else 0xFF0B0B0B.toInt()) else 0xFFF5F5F5.toInt()
            val card = if (dark) (if (amoled) 0xFF151515.toInt() else 0xFF181818.toInt()) else 0xFFFFFFFF.toInt()
            val pressed = if (dark) 0xFF2C2C2C.toInt() else 0xFFEDEDED.toInt()
            val textPrimary = if (dark) 0xFFFAFAFA.toInt() else 0xFF161823.toInt()
            val textSecondary = if (dark) 0xFFACACAC.toInt() else 0xFF646670.toInt()
            val textTertiary = if (dark) 0xFF989898.toInt() else 0xFF696B73.toInt()
            val icon = if (dark) 0xFF818181.toInt() else 0xFF85878E.toInt()
            val chevron = if (dark) 0xFF797B7D.toInt() else 0xFF92949A.toInt()
            val field = if (dark) (if (amoled) 0xFF202020.toInt() else 0xFF242424.toInt()) else 0xFFE9E9EB.toInt()
            val trackOff = if (dark) 0xFF414141.toInt() else 0xFFD8D8DA.toInt()
            val hairline = if (dark) 0x13FFFFFF else 0x12161823
            return Palette(
                dark = dark, hostSettings = true, mono = false,
                background = background, statusBar = background, card = card, pressed = pressed,
                textPrimary = textPrimary, textSecondary = textSecondary, textTertiary = textTertiary,
                icon = icon, chevron = chevron, field = field,
                accent = if (accentColor == 0) 0xFFFE2C55.toInt() else accentColor,
                trackOn = 0xFF20D5EC.toInt(), trackOff = trackOff,
                thumb = 0xFFFFFFFF.toInt(), deep = field, frost = textSecondary,
                warm = textPrimary, onWarm = background, hairline = hairline
            )
        }

        @JvmStatic
        fun of(dark: Boolean): Palette = if (dark) DARK else LIGHT

        @JvmStatic
        fun settings(dark: Boolean, amoled: Boolean, accentColor: Int): Palette {
            var resolved = accentColor
            if (resolved != 0) {
                val hsv = FloatArray(3)
                Color.colorToHSV(resolved, hsv)
                if (hsv[1] < 0.25f || hsv[2] < 0.35f) resolved = 0
            }
            return mono(dark, amoled, resolved)
        }
    }
}
