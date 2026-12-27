package com.eigenlux.roamer.ui

import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S

/** Visible labels can be compact. Search, backups and accessibility keep the full wording. */
object SettingStyle {
    @JvmStatic
    fun title(key: S): S = when (key) {
        S.ADS -> S.ADS_SHORT
        S.LIVE -> S.LIVE_SHORT
        S.HIDE_PHOTOS -> S.PHOTOS_SHORT
        S.ACQUAINTANCES -> S.CONTACTS_SHORT
        S.PROMO -> S.PROMO_SHORT
        S.AI_CONTENT -> S.AI_SHORT
        S.HIDE_SEEN -> S.SEEN_SHORT
        S.REGION -> S.SIM_REGION
        S.REGION_LANGUAGE -> S.LANGUAGE_SHORT
        S.FEED_REGION_OWN -> S.OWN_SHORT
        S.FEED_REGION -> S.FEED_COUNTRY_SHORT
        else -> key
    }

    @JvmStatic
    fun hint(key: S, full: S?): S? = when (key) {
        S.ADS -> S.ADS_HINT
        S.LIVE -> S.LIVE_HINT
        S.HIDE_PHOTOS, S.HIDE_SEEN -> S.RECS_ONLY
        S.ACQUAINTANCES -> S.CONTACTS_HINT
        S.PROMO -> S.PROMO_HINT
        S.AI_CONTENT -> S.AI_HINT
        S.OLD_VIDEOS -> S.OLD_HINT
        S.CUSTOM_FILTER -> S.RULES_HINT
        S.REGION_LANGUAGE -> S.LANGUAGE_HINT
        S.FILTER_LANGUAGE -> S.FILTER_LANGUAGE_HINT
        S.FEED_REGION_OWN -> S.OWN_HINT
        S.AUTO_SCROLL -> S.AUTO_HINT
        S.REMEMBER_SPEED -> S.SPEED_HINT
        S.EXTRA_GESTURES -> S.GESTURES_HINT
        S.SPEED_3X, S.COMMENT_REPOSTS -> null
        S.NEW_PROFILE, S.AB_LAB, S.BLOCK_HOLD_REPOST, S.SELF_REPOST,
        S.GHOST_READ, S.READ_ON_REPLY, S.AUTO_STREAK, S.SPOOF_ANDROID_ID,
        S.LIVE_RECORD, S.NO_TRACKERS, S.NO_TIKTOK_ANALYTICS,
        S.PRE_LAUNCH_GUARD, S.FAKE_GPS, S.HIDE_WIFI, S.UNMETERED_NETWORK, S.HIDE_IME,
        S.AUTO_TRANSLATE, S.REGION_DETAILS, S.COMMENT_MEDIA, S.COPY_PROFILE,
        S.COMMENT_ACTIONS, S.MESSAGE_LINKS, S.COPY_COMMENT, S.BIO_LINKS, S.VIDEO_INFO,
        S.BURN_IN, S.PREFER_H264, S.UPLOAD_ORIGINAL -> full
        else -> if (full == null || I18n.get(full).length > 58) null else full
    }

    @JvmStatic
    fun fallback(key: S): Glyph.Kind = when (key) {
        S.REGION, S.FEED_REGION_OWN, S.REGION_LANGUAGE, S.FILTER_LANGUAGE,
        S.FEED_LANGUAGES, S.REGION_DETAILS, S.AUTHOR_REGION -> Glyph.Kind.GLOBE
        S.ACQUAINTANCES, S.CONTACTS_SHORT, S.COPY_PROFILE, S.NEW_PROFILE,
        S.HIDE_FRIENDS_TAB -> Glyph.Kind.ACCOUNT
        S.AB_LAB, S.AB_LAB_OPEN, S.AB_LAB_TITLE -> Glyph.Kind.FLASK
        S.LIVE, S.REMEMBER_SPEED, S.AUTO_SCROLL, S.RESUME_POSITION,
        S.SPEED_3X, S.DOUBLE_TAP_ACTION, S.EXTRA_GESTURES -> Glyph.Kind.PLAY
        S.HIDE_PHOTOS, S.PHOTO_BEST, S.COMMENT_PHOTOS, S.SAVE_ALL_PHOTOS -> Glyph.Kind.IMAGE
        S.COMMENT_REPOSTS, S.EXTRA_COMMENT_TOOLS, S.COPY_COMMENT -> Glyph.Kind.COMMENT
        S.DOWNLOAD_ANY, S.NO_WATERMARK, S.AVATAR_DOWNLOAD -> Glyph.Kind.DOWNLOAD
        S.ACCENT, S.ACCENT_PICK -> Glyph.Kind.PALETTE
        S.CUSTOM_FILTER, S.FILTER_SETUP -> Glyph.Kind.TUNE
        S.VIDEO_INFO -> Glyph.Kind.INFO_FILLED
        S.COMMENT_ACTIONS -> Glyph.Kind.TEXT
        S.MESSAGE_LINKS -> Glyph.Kind.COMMENT
        else -> Glyph.Kind.FEED
    }

    @JvmStatic
    fun icon(key: S): String? = when (key) {
        S.ADS -> "horn_fill"
        S.LIVE, S.LIVE_RECORD -> "live_tv_fill"
        S.HIDE_PHOTOS, S.PHOTO_BEST -> "image_square_mountain_fill"
        S.ACQUAINTANCES, S.HIDE_FRIENDS_TAB -> "two_person_fill"
        S.PROMO -> "bag_fill"
        S.AI_CONTENT -> "ai_sparkles_fill"
        S.OLD_VIDEOS, S.EXTRA_FEED_DATE, S.ACCOUNT_DATE -> "calendar_fill"
        S.OLD_AGE, S.EXACT_TIME, S.MESSAGE_TIME -> "clock_fill"
        S.HIDE_SEEN -> "watch_history_fill"
        S.CUSTOM_FILTER -> "filter_fill"
        S.FILTER_SETUP, S.QUALITY_PICKER, S.NO_TIKTOK_ANALYTICS, S.AB_LAB_OPEN -> "control_fill"
        S.REGION, S.REGION_DETAILS, S.EXTERNAL_BROWSER -> "globe_fill"
        S.FEED_REGION, S.EXTRA_AUTO_SCROLL -> "feed_content_fill"
        S.REGION_LANGUAGE, S.FILTER_LANGUAGE, S.FEED_LANGUAGES, S.AUTO_TRANSLATE -> "languages_fill"
        S.HIDE_PARTS, S.GHOST_POSTS -> "eye_slash_fill"
        S.FEED_REGION_OWN, S.AUTHOR_REGION -> "flag_fill"
        S.DOUBLE_TAP_ACTION -> "hand_double_click_fill"
        S.AUTO_SCROLL -> "auto_scroll_fill"
        S.HOLD_SPEED, S.REMEMBER_SPEED, S.HD_BITRATE -> "speed_meter_fill"
        S.SPEEDS -> "list_play_fill"
        S.SPEED_3X -> "play_next_fill"
        S.EXTRA_GESTURES -> "hand_long_press_fill"
        S.RESUME_POSITION -> "play_circle_fill"
        S.UNMUTE -> "speaker_2_fill_ltr"
        S.EXTRA_BACKGROUND_PLAY -> "headphone_fill"
        S.REMEMBER_CLEAN -> "feed_content_clear_fill"
        S.SEEKBAR -> "play_rectangle_fill"
        S.EXACT_TIME_SECONDS -> "timer_moving_fill"
        S.EXACT_COUNTS -> "eye_fill"
        S.VIDEO_INFO -> "info_circle_fill"
        S.PIP_FEED -> "picture_in_picture_fill"
        S.PREFER_H264 -> "video_fill"
        S.QUALITY_WIFI -> "wifi"
        S.QUALITY_MOBILE -> "cellular_data_fill"
        S.NO_HDR, S.KEEP_BRIGHTNESS -> "sun_fill"
        S.HIDE_VPN -> "shield_fill"
        S.ACCENT -> "colors_fill"
        S.ACCENT_PICK -> "pencil_fill"
        S.AMOLED, S.BURN_IN_DIM -> "moon_fill"
        S.FONT -> "a_rectangle_fill"
        S.CLASSIC_EMOJI -> "emoji_fill"
        S.BURN_IN, S.SPOOF_ANDROID_ID -> "phone_fill"
        S.REFRESH_RATE -> "arrow_clockwise_fill"
        S.DIM_TOP_BAR -> "arrow_to_top_fill"
        S.DIM_BOTTOM_BAR -> "arrow_to_down_fill"
        S.HIDE_CREATE_TAB -> "plus_in_rec_fill"
        S.NEW_PROFILE, S.COPY_PROFILE, S.AVATAR_DOWNLOAD, S.GHOST_PROFILE -> "person_fill"
        S.HIDE_INBOX_STORIES, S.STORY_DOWNLOAD, S.GHOST_STORIES -> "story_highlight_fill"
        S.HIDE_INBOX_SUGGESTED -> "person_plus_fill"
        S.READ_ALL, S.GHOST_READ -> "message_fill"
        S.KEEP_UNSENT -> "archive_box_fill"
        S.EXTRA_CHAT_ARCHIVE -> "archive_fill"
        S.COPY_COMMENT -> "doc_on_doc_fill"
        S.TRANSLATE_EXCLUDE -> "languages_tick_fill"
        S.EXTRA_FAVORITES -> "bookmark_fill"
        S.EXTRA_COMMENT_MEDIA -> "microphone_fill"
        S.EXTRA_COMMENT_TOOLS, S.COMMENT_MEDIA, S.COMMENT_REPOSTS -> "comment_fill"
        S.COMMENT_PHOTOS, S.SAVE_ALL_PHOTOS -> "image_stack_fill"
        S.COMMENT_HANDLE -> "person_tag_fill"
        S.COMMENT_NO_LIMIT -> "bubble_line_fill"
        S.NO_WATERMARK -> "video_play_fill"
        S.DOWNLOAD_ANY -> "download_fill"
        S.DL_PLACE -> "folder_open_fill"
        S.OFFLINE_MORE -> "cloud_arrow_down_fill"
        S.CHAT_STICKER -> "sticker_fill"
        S.HD_UPLOAD -> "arrow_up_circle_fill"
        S.UPLOAD_ORIGINAL -> "video_transfer_fill"
        S.BIO_LINKS, S.CLEAN_LINKS -> "link_fill"
        S.COMMENT_ACTIONS -> "select_text"
        S.MESSAGE_LINKS -> "message_fill"
        S.SCREENSHOTS -> "screenshot_fill"
        S.GHOST_HIGHLIGHTS -> "star_circle_fill"
        S.GHOST_TYPING -> "keyboard_circle_fill"
        S.GHOST_ONLINE -> "person_dot_fill"
        S.READ_ON_REPLY -> "paperplane_fill"
        S.BLOCK_LOCATION, S.FAKE_GPS -> "map_pin_fill"
        S.HIDE_WIFI -> "wifi"
        S.UNMETERED_NETWORK -> "globe_fill"
        S.HIDE_IME -> "keyboard_circle_fill"
        S.PRE_LAUNCH_GUARD -> "shield_lock_fill"
        S.HIDE_ROOT -> "lock_fill"
        S.NO_MOTION_SENSORS -> "phone_shake_fill"
        S.HIDE_PASSKEY -> "person_passkey_fill"
        S.NO_TRACKERS -> "shield_lock_fill"
        S.AUTO_STREAK -> "fire_fill"
        S.BLOCK_HOLD_REPOST -> "heart_fill"
        S.SELF_REPOST -> "repost_fill"
        S.REPOST_PURGE -> "trash_bin_fill"
        S.NO_LOGIN_WALL -> "person_key_fill"
        S.NO_HASHTAG_LIMIT -> "fire_hashtag_fill"
        S.CAMERA_EXTRAS -> "camera_fill"
        S.AB_LAB, S.AB_LAB_TITLE -> "beaker_fill"
        else -> null
    }
}
