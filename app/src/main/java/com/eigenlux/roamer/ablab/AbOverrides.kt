package com.eigenlux.roamer.ablab

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Modifier
import java.util.TreeMap

/**
 * Overrides TikTok's server-side A/B experiments and settings. This is what unlocks comment
 * reposts, the new profile layout with banners and other features TikTok rolls out gradually.
 * Values are fixed when TikTok starts; changing a toggle needs a restart.
 */
object AbOverrides {
    private const val SETTINGS_MANAGER = "com.bytedance.ies.abmock.SettingsManager"
    private const val LIVE_SETTINGS = "com.bytedance.android.live_settings.SettingsManager"

    /** A string only ABManager's getters use; it locates the obfuscated class in any build. */
    private const val AB_MANAGER_FINGERPRINT = "player_setting_enable_ab_cache"

    private val VALUES = HashMap<String, Any>()

    @JvmStatic
    fun values(): Map<String, Any> = VALUES

    /** Keys currently forced by our module switches, formatted as "T:value" for the A/B lab UI. */
    @JvmStatic
    fun forced(): Map<String, String> {
        val out = TreeMap<String, String>()
        for ((key, value) in VALUES) {
            out[key] = AbLab.typed(value)
        }
        return out
    }

    @JvmStatic
    fun install(loader: ClassLoader?) {
        VALUES.clear()
        collect()
        val lab = Prefs.on(Prefs.AB_LAB)
        if (VALUES.isEmpty() && !lab) return
        var hooks = 0
        val settings = Hooks.findClass(SETTINGS_MANAGER, loader)
        if (settings != null) hooks += hookGetters(settings, "", lab)
        val ab = if (loader != null) Discovery.firstClass(loader, AB_MANAGER_FINGERPRINT) else null
        if (ab != null) hooks += hookGetters(ab, "", lab)
        var liveHooks = 0
        if (lab) {
            val live = Hooks.findClass(LIVE_SETTINGS, loader)
            if (live != null) liveHooks = hookGetters(live, AbLab.LIVE_PREFIX, true)
        }
        RuntimeLog.log(
            "A/B overrides: ${VALUES.size} mod keys, ${AbLab.overrideCount()} lab keys, $hooks getters" +
                (if (liveHooks > 0) " (+$liveHooks live)" else "") +
                (if (ab == null) " (ABManager not found)" else " in ${ab.name}")
        )
    }

    private fun collect() {
        if (Prefs.on(Prefs.ADS)) {
            // Only keys TikTok 47.1.4 still reads through these managers; feed and rendered ads are
            // removed from the models elsewhere.
            for (key in arrayOf(
                    "enable_normal_splash_ad", "enable_normal_splash_ad_ab", "splash_ad_enable",
                    "aweme_splash_first_launch_enabled", "enable_splash_show_count_for_empty"
                )
            ) {
                VALUES[key] = false
            }
        }
        if (Prefs.on(Prefs.COMMENT_REPOSTS)) {
            VALUES["tt_comment_repost_interaction"] = 1
            VALUES["repost_support_reply"] = 1
            VALUES["repost_support_digg"] = 1
        }
        // Only the own-author gate of Repost; TikTok's other repost permissions still apply.
        if (Prefs.on(Prefs.SELF_REPOST)) VALUES["enable_self_repost"] = 1
        if (Prefs.on(Prefs.NEW_PROFILE)) {
            VALUES["profile_bg_in_allow_list"] = 1
            VALUES["profile_bg_enable_consumption_group"] = 3
            VALUES["tux_profile_icon_update"] = 1
            VALUES["profile_left_align"] = 1
            VALUES["profile_left_align_ab_group"] = 11
            VALUES["profile_left_align_avatar_and_info_merge"] = 1
            VALUES["profile_left_align_small_avatar"] = 0
            VALUES["profile_left_align_pronouns"] = 1
            VALUES["profile_left_align_recommend_card"] = 1
            for (key in arrayOf(
                    "profile_left_align_avatar_opt", "profile_left_align_avatar_at_right_opt",
                    "profile_left_align_right_avatar_nickname_opt_v2", "enable_profile_left_align_second_line_two_lines_show",
                    "profile_left_align_relation_info_font_size_opt", "profile_left_align_right_avatar_large_font_opt",
                    "profile_left_align_bio_style_opt", "profile_left_align_cta_style_opt",
                    "profile_left_align_advance_feature_style_opt",
                    "profile_left_align_right_avatar_nickname_wordbreak_opt"
                )
            ) {
                VALUES[key] = true
            }
        }
        // Group 2 is the one whose keyboard takes up to nine pictures.
        if (Prefs.on(Prefs.COMMENT_PHOTOS)) VALUES["comment_multi_photo_group"] = 2
        // The publish screen's hashtag guard is off, and its cap high if another check reads it.
        if (Prefs.on(Prefs.NO_HASHTAG_LIMIT)) {
            VALUES["studio_publish_limit_hashtag_switch"] = false
            VALUES["studio_publish_hashtag_max_limit"] = 999
        }
        if (Prefs.on(Prefs.SPEED_3X)) VALUES["feed_support_3x_speed"] = true
        // TikTok rolls its own emoji set out per place; off, each place goes back to the classic ones.
        if (Prefs.on(Prefs.CLASSIC_EMOJI)) {
            for (key in arrayOf("tt_cmt_new_emoji", "tt_im_new_emoji", "tt_repost_new_emoji", "im_story_use_new_emoji")) {
                VALUES[key] = 0
            }
        }
        // Without this experiment TikTok draws the older comment cells, which have no translate
        // button at all. With it, each foreign comment gets TikTok's own one; style 2 adds the
        // "translate all" button left of the panel's close X. Nothing translates until tapped.
        VALUES["comment_auto_translation_enabled"] = true
        VALUES["comment_auto_translation_consumer_style"] = 2
        VALUES["comment_auto_translation_not_translate_by_default"] = true
        // TikTok's floating video window (needs "display over other apps"); phones and tablets.
        if (Prefs.on(Prefs.PIP_FEED)) {
            VALUES["enable_pip_feed"] = 1
            VALUES["enable_pip_feed_pad"] = 1
        }
        // An unedited video goes up as the file itself (TikTok's own "upload directly"), and the
        // gallery lets 4K videos in instead of refusing them.
        if (Prefs.on(Prefs.UPLOAD_ORIGINAL)) {
            VALUES["enable_4k_import_benchmark"] = true
            VALUES["studio_enable_ve_copy_with_metadata"] = true
            VALUES["studio_enable_upload_source_file_directly"] = true
        }
        if (Prefs.on(Prefs.CAMERA_EXTRAS)) {
            VALUES["camera_teleprompter_mode"] = 1
            VALUES["video_capture_green_screen_standalone"] = true
        }
        if (Prefs.on(Prefs.EXTRA_GESTURES)) {
            VALUES["long_press_speed_up_enable"] = true
            VALUES["long_press_speed_up_lock"] = 120
            VALUES["long_press_quick_comment"] = 1
            VALUES["feed_long_press_panel_support_all_type"] = true
        }
        if (Prefs.on(Prefs.EXTRA_FAVORITES)) {
            VALUES["add_comments_to_favorites"] = 3
            VALUES["enable_favorite_long_click"] = 2
        }
        if (Prefs.on(Prefs.EXTRA_COMMENT_MEDIA)) {
            VALUES["audio_comment_publish"] = 1
            VALUES["comment_enable_live_photo"] = 1
            VALUES["comment_by_shooting"] = 1
        }
        if (Prefs.on(Prefs.EXTRA_COMMENT_TOOLS)) {
            // The sort menu's full set of choices is gated on exactly 2.
            VALUES["comment_sort_opt_style"] = 2
            VALUES["comment_hate_opt"] = 1
            VALUES["tt_comment_hate_animation_opt"] = 2
        }
        if (Prefs.on(Prefs.EXTRA_CHAT_ARCHIVE)) VALUES["inbox_bb_archive_enable"] = 1
        if (Prefs.on(Prefs.EXTRA_BACKGROUND_PLAY)) VALUES["background_play_enable"] = 1
        if (Prefs.on(Prefs.EXTRA_AUTO_SCROLL)) VALUES["fyp_auto_scroll"] = 1
        if (Prefs.on(Prefs.EXTRA_FEED_DATE)) VALUES["feed_title_timestamp_trial"] = "v3"
    }

    private fun hookGetters(type: Class<*>, prefix: String, lab: Boolean): Int {
        var count = 0
        for (method in Reflect.methods(type)) {
            val result = method.returnType
            if (result == Void.TYPE || Modifier.isAbstract(method.modifiers)) continue
            var keyIndex = -1
            var classIndex = -1
            val parameters = method.parameterTypes
            for (index in parameters.indices) {
                if (parameters[index] == String::class.java && keyIndex < 0) keyIndex = index
                else if (parameters[index] == Class::class.java && classIndex < 0) classIndex = index
            }
            if (keyIndex < 0) continue
            val key = keyIndex
            val clsIdx = classIndex
            val kind = typeChar(result)
            val objectGetter = kind == 'O'
            if (objectGetter && !lab) continue
            try {
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun after(param: Hooks.Call) {
                        if (param.hasThrowable()) return
                        val name = param.args[key] as? String ?: return
                        val fullKey = if (prefix.isEmpty()) name else prefix + name
                        val current = param.getResult()
                        if (lab) {
                            if (objectGetter) {
                                if (current != null) AbLab.observeObject(fullKey, current)
                            } else {
                                AbLab.observe(fullKey, kind, current?.toString() ?: "null")
                            }
                        }
                        // User lab override takes precedence over module defaults and server values.
                        if (lab) {
                            if (objectGetter) {
                                val json = AbLab.overrideValue(fullKey, 'O')
                                if (json != null) {
                                    val target = if (clsIdx >= 0 && param.args[clsIdx] is Class<*>) {
                                        param.args[clsIdx] as Class<*>
                                    } else {
                                        current?.javaClass ?: result
                                    }
                                    val parsed = AbLab.parseObject(fullKey, json, target)
                                    if (parsed != null) {
                                        param.setResult(parsed)
                                        return
                                    }
                                }
                            } else {
                                val userVal = AbLab.overrideValue(fullKey, kind)
                                if (userVal != null) {
                                    val converted = convert(userVal, result, current)
                                    if (converted != null) {
                                        param.setResult(converted)
                                        return
                                    }
                                }
                            }
                        }
                        if (prefix.isNotEmpty() || objectGetter) return
                        val value = VALUES[name] ?: return
                        val converted = convert(value, result, current)
                        if (converted != null) param.setResult(converted)
                    }
                })
                count++
            } catch (_: Throwable) {
            }
        }
        return count
    }

    private fun typeChar(type: Class<*>): Char = when (type) {
        Boolean::class.javaPrimitiveType, java.lang.Boolean::class.java -> 'Z'
        Int::class.javaPrimitiveType, java.lang.Integer::class.java -> 'I'
        Long::class.javaPrimitiveType, java.lang.Long::class.java -> 'J'
        Float::class.javaPrimitiveType, java.lang.Float::class.java -> 'F'
        Double::class.javaPrimitiveType, java.lang.Double::class.java -> 'D'
        String::class.java -> 'S'
        else -> 'O'
    }

    /** Converts an override to the getter's return type; unknown object types are left alone. */
    @JvmStatic
    fun convert(value: Any, type: Class<*>, current: Any?): Any? {
        val target = if (type == Any::class.java) {
            current?.javaClass ?: return null
        } else {
            type
        }
        return try {
            when (target) {
                Boolean::class.javaPrimitiveType, java.lang.Boolean::class.java -> {
                    when (value) {
                        is Boolean -> value
                        is Number -> value.toInt() != 0
                        else -> {
                            val s = value.toString().trim()
                            s.equals("true", ignoreCase = true) || s == "1"
                        }
                    }
                }
                Int::class.javaPrimitiveType, java.lang.Integer::class.java -> {
                    when (value) {
                        is Number -> value.toInt()
                        is Boolean -> if (value) 1 else 0
                        else -> when (val s = value.toString().trim()) {
                            "true" -> 1
                            "false" -> 0
                            else -> s.toInt()
                        }
                    }
                }
                Long::class.javaPrimitiveType, java.lang.Long::class.java -> {
                    when (value) {
                        is Number -> value.toLong()
                        is Boolean -> if (value) 1L else 0L
                        else -> when (val s = value.toString().trim()) {
                            "true" -> 1L
                            "false" -> 0L
                            else -> s.toLong()
                        }
                    }
                }
                Float::class.javaPrimitiveType, java.lang.Float::class.java ->
                    if (value is Number) value.toFloat() else value.toString().toFloat()
                Double::class.javaPrimitiveType, java.lang.Double::class.java ->
                    if (value is Number) value.toDouble() else value.toString().toDouble()
                String::class.java -> value.toString()
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
    }
}
