package com.eigenlux.roamer.ablab

import com.eigenlux.roamer.core.I18n.S

/** Display names for known TikTok variants. Unknown values always keep the full editor. */
object AbVariants {
    class Choice(@JvmField val value: String, @JvmField val label: S) {
        fun state(): S = when (label) {
            S.AB_LAB_ON -> S.AB_STATE_ON
            S.AB_LAB_OFF -> S.AB_STATE_OFF
            else -> label
        }
    }

    private val NONE = emptyArray<Choice>()
    private val BINARY = enabled("1")
    private val LOCK = enabled("120")
    private val COLLECTION = enabled("2")
    private val FAVORITE = enabled("3")
    private val DATE = arrayOf(Choice("v3", S.AB_LAB_ON))
    private val SORT = arrayOf(Choice("2", S.AB_ALL_OPTIONS))
    private val TRANSLATE = arrayOf(Choice("2", S.AB_TRANSLATE_ALL))
    private val PHOTOS = arrayOf(Choice("2", S.AB_NINE_PHOTOS))
    private val ANIMATION = arrayOf(Choice("2", S.AB_NEW_STYLE))
    private val PROFILE = arrayOf(Choice("11", S.AB_NEW_STYLE))
    private val CLASSIC = arrayOf(Choice("0", S.AB_CLASSIC))

    private fun enabled(value: String): Array<Choice> =
        arrayOf(Choice(value, S.AB_LAB_ON), Choice("0", S.AB_LAB_OFF))

    @JvmStatic
    fun choices(hit: AbFlagSearch.Hit): Array<Choice> {
        if (hit.kind == 'S' && hit.key == "feed_title_timestamp_trial") return DATE
        if (hit.kind != 'I' && hit.kind != 'J') return NONE
        if (AbCatalogUi.switchState(hit) != null) return BINARY
        return when (hit.key) {
            "long_press_speed_up_lock" -> LOCK
            "enable_favorite_long_click" -> COLLECTION
            "add_comments_to_favorites" -> FAVORITE
            "comment_sort_opt_style" -> SORT
            "comment_auto_translation_consumer_style" -> TRANSLATE
            "comment_multi_photo_group" -> PHOTOS
            "tt_comment_hate_animation_opt" -> ANIMATION
            "profile_left_align_ab_group" -> PROFILE
            "tt_cmt_new_emoji", "tt_im_new_emoji", "tt_repost_new_emoji", "im_story_use_new_emoji" -> CLASSIC
            else -> NONE
        }
    }

    @JvmStatic
    fun label(hit: AbFlagSearch.Hit, raw: String?): S? {
        if (raw != null) {
            for (choice in choices(hit)) {
                if (choice.value == raw) return choice.state()
            }
        }
        return null
    }
}
