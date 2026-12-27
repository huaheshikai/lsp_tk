package com.eigenlux.roamer.core

import android.content.Context
import android.content.SharedPreferences
import com.eigenlux.roamer.ablab.AbLab
import com.eigenlux.roamer.feed.FilterRules
import com.eigenlux.roamer.playback.HoldSpeed
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.TreeMap
import java.util.TreeSet
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Settings stored inside TikTok's own data directory. Hooks read cached values,
 * so a toggle applies immediately where the hooked code is consulted again.
 */
object Prefs {
    const val FILE = "tiktokpatchxposed"

    const val ADS = "block_ads"
    const val LIVE = "hide_live"
    const val HIDE_PHOTOS = "hide_photo_posts"
    const val ACQUAINTANCES = "hide_acquaintances"
    const val SEEKBAR = "seekbar"
    const val NO_WATERMARK = "no_watermark"
    const val DOWNLOAD_ANY = "download_any"
    const val SCREENSHOTS = "allow_screenshots"
    const val QUALITY_PICKER = "download_quality_picker"
    const val AUTO_SCROLL = "auto_scroll_everywhere"
    const val AUTO_SCROLL_PROFILES = "auto_scroll_profiles"
    const val COMMENT_MEDIA = "comment_media_save"
    const val STREAK_STICKER = "auto_streak_sticker_id"
    const val STREAK_STICKER_TITLE = "auto_streak_sticker_title"
    const val STREAK_STICKER_URL = "auto_streak_sticker_url"
    const val STREAK_TIME = "auto_streak_time"
    const val STREAK_EXCLUDED = "auto_streak_excluded"
    const val STREAK_ONLY_SELECTED = "auto_streak_only_selected"
    const val SAVE_ALL_PHOTOS = "save_all_photos"
    const val COMMENT_REPOSTS = "comment_reposts"
    const val NEW_PROFILE = "new_profile"
    const val DIM_TOP_BAR = "dim_top_bar"
    const val DIM_BOTTOM_BAR = "dim_bottom_bar"
    const val HIDE_FRIENDS_TAB = "hide_friends_tab"
    const val HIDE_CREATE_TAB = "hide_create_tab"
    const val EXTRA_FEATURES = "extra_features"
    const val EXTRA_GESTURES = "extra_gestures"
    const val EXTRA_FAVORITES = "extra_favorites"
    const val EXTRA_COMMENT_MEDIA = "extra_comment_media"
    const val EXTRA_COMMENT_TOOLS = "extra_comment_tools"
    const val EXTRA_CHAT_ARCHIVE = "extra_chat_archive"
    const val EXTRA_BACKGROUND_PLAY = "extra_background_play"
    const val EXTRA_AUTO_SCROLL = "extra_auto_scroll"
    const val EXTRA_FEED_DATE = "extra_feed_date"

    @JvmField
    val EXTRA_GROUPS = arrayOf(
        EXTRA_GESTURES, EXTRA_FAVORITES, EXTRA_COMMENT_MEDIA, EXTRA_COMMENT_TOOLS,
        EXTRA_CHAT_ARCHIVE, EXTRA_BACKGROUND_PLAY, EXTRA_AUTO_SCROLL, EXTRA_FEED_DATE,
    )

    const val CLEAN_LINKS = "clean_links"
    const val REGION = "region"
    const val REGION_LANGUAGE = "region_keep_language"
    const val FEED_REGION_OWN = "feed_region_own"
    const val HIDE_SPOOF_REGION = "hide_spoof_region"
    const val FILTER_LANGUAGE = "filter_language"
    const val FEED_LANGUAGES = "feed_languages"
    const val FEED_REGION = "feed_region"
    const val AUTO_STREAK = "auto_streak"
    const val GHOST_STORIES = "ghost_stories"
    const val GHOST_HIGHLIGHTS = "ghost_highlights"
    const val GHOST_PROFILE = "ghost_profile_views"
    const val GHOST_POSTS = "ghost_post_views"
    const val GHOST_TYPING = "ghost_typing"
    const val GHOST_ONLINE = "ghost_online"
    const val GHOST_READ = "ghost_read"
    const val READ_ON_REPLY = "ghost_read_on_reply"
    const val MESSAGE_TIME = "message_time"
    const val OLD_VIDEOS = "hide_old_videos"
    const val HIDE_SEEN = "hide_seen_videos"
    const val KEEP_UNSENT = "keep_unsent_messages"
    const val NO_DOUBLE_TAP_LIKE = "no_double_tap_like"
    const val DOUBLE_TAP_ACTION = "double_tap_action"
    const val ACCOUNT_DATE = "account_created_date"
    const val LIVE_RECORD = "live_record"
    const val OLD_VIDEO_DAYS = "old_video_days"
    const val OLD_VIDEO_HOURS = "old_video_hours"
    const val DEFAULT_OLD_VIDEO_DAYS = 90
    const val PROMO = "hide_promo"
    const val AI_CONTENT = "hide_ai"
    const val CUSTOM_FILTER = "custom_filter"
    const val FILTER_WORDS = "filter_words"
    const val FILTER_AUTHORS = "filter_authors"
    const val FILTER_COUNTRIES = "filter_countries"
    const val FILTER_MIN_LIKES = "filter_min_likes"
    const val FILTER_MIN_VIEWS = "filter_min_views"
    const val REMEMBER_CLEAN = "remember_clean_screen"
    const val RESUME_POSITION = "resume_position"
    const val REMEMBER_SPEED = "remember_speed"
    const val COPY_COMMENT_TEXT = "copy_comment_text"
    const val EXTERNAL_BROWSER = "external_browser"
    const val BIO_LINKS = "bio_links"
    const val COMMENT_ACTIONS = "comment_actions"
    const val MESSAGE_LINKS = "message_links"
    const val HIDE_INBOX_STORIES = "hide_inbox_stories"
    const val HIDE_INBOX_SUGGESTED = "hide_inbox_suggested"
    const val COMMENT_NO_LIMIT = "comment_no_limit"
    const val CLASSIC_EMOJI = "classic_emoji"
    const val OFFLINE_MORE = "offline_more"
    const val SETTINGS_SIMPLE = "settings_simple"
    const val ACCENT = "accent_enabled"
    const val ACCENT_COLOR = "accent_color"
    const val DEFAULT_ACCENT = 0x8B5CF6L
    const val OVERLAY_OPACITY = "overlay_opacity"
    const val BURN_IN = "burn_in_protection"
    const val AUTHOR_REGION = "author_region"
    const val REGION_DETAILS = "region_details"
    const val COMMENT_HANDLE = "comment_handle"
    const val KEEP_BRIGHTNESS = "keep_brightness"
    const val EXACT_TIME = "exact_time"
    const val VIDEO_INFO = "video_info"
    const val EXACT_TIME_SECONDS = "exact_time_seconds"
    const val EXACT_COUNTS = "exact_counts"
    const val HIDE_ROOT = "hide_root"
    const val HIDE_PASSKEY = "hide_passkey"
    const val NO_MOTION_SENSORS = "no_motion_sensors"
    const val NO_HDR = "no_hdr"
    const val PREFER_H264 = "prefer_h264"
    const val PHOTO_BEST = "photo_best"
    const val PIP_FEED = "pip_feed"
    const val NO_TRACKERS = "no_trackers"
    const val UPLOAD_ORIGINAL = "upload_original"
    const val NO_TIKTOK_ANALYTICS = "no_tiktok_analytics"
    const val QUALITY_WIFI = "quality_wifi"
    const val QUALITY_MOBILE = "quality_mobile"
    const val NO_LOGIN_WALL = "no_login_wall"
    const val AUTO_TRANSLATE = "auto_translate_comments"
    const val HIDE_BUTTONS = "hide_side_buttons"
    const val HIDE_CAPTION = "hide_caption"
    const val HIDE_MUSIC = "hide_music_disc"
    const val HIDE_TAKO = "hide_tako"
    const val BURN_IN_DIM = "burn_in_dim"
    const val AMOLED = "amoled_theme"
    const val BLOCK_LOCATION = "block_location"
    const val HIDE_VPN = "hide_vpn"
    const val SPOOF_ANDROID_ID = "spoof_android_id"
    const val PRE_LAUNCH_GUARD = "pre_launch_guard"
    const val HIDE_WIFI = "hide_wifi"
    const val UNMETERED_NETWORK = "unmetered_network"
    const val HIDE_IME = "hide_ime"
    const val FAKE_GPS = "fake_gps"
    const val UNMUTE = "unmute_copyright"
    const val SELF_REPOST = "self_repost"
    const val BLOCK_HOLD_REPOST = "block_hold_repost"
    const val FONT = "custom_font"
    const val FONT_SOURCE = "custom_font_source"
    const val FONT_FILE = "custom_font_file"
    const val REFRESH_RATE = "refresh_rate"
    const val STORY_DOWNLOAD = "story_download"
    const val AVATAR_DOWNLOAD = "avatar_download"
    const val CHAT_STICKER = "chat_sticker_download"
    const val HD_UPLOAD = "hd_upload"
    const val HD_BITRATE = "hd_upload_mbps"
    const val READ_ALL = "inbox_read_all"
    const val COMMENT_PHOTOS = "comment_multi_photos"
    const val NO_HASHTAG_LIMIT = "no_hashtag_limit"
    const val SPEED_3X = "speed_3x"
    const val CAMERA_EXTRAS = "camera_extras"
    const val ANDROID_ID = "android_id_value"
    const val ANDROID_ID_SEED = "android_id_seed"
    const val TRANSLATE_EXCLUDE = "translate_exclude"
    const val DOWNLOAD_NAME = "download_name_template"
    const val DOWNLOAD_FOLDER = "download_folder"
    const val DOWNLOAD_PLACE = "download_place"
    const val SPEEDS = "custom_speeds"
    const val HOLD_SPEED = "hold_speed"
    const val AB_LAB = "ab_lab"
    const val COPY_PROFILE = "copy_profile"
    const val UPDATE_CHECK = "update_check"
    const val UPDATE_LAST_CHECK = "update_last_check"
    const val UPDATE_CODE = "update_code"
    const val UPDATE_AVAILABLE = "update_available"
    const val UPDATE_URL = "update_url"
    const val DEFAULT_REGION = "de"
    const val AB_PINS = "ab_lab_pins"

    @JvmField
    val RESTART_KEYS = arrayOf(
        COMMENT_REPOSTS, BLOCK_HOLD_REPOST, NEW_PROFILE, EXTRA_GESTURES, EXTRA_FAVORITES,
        EXTRA_COMMENT_MEDIA, EXTRA_COMMENT_TOOLS, EXTRA_CHAT_ARCHIVE, EXTRA_BACKGROUND_PLAY,
        EXTRA_AUTO_SCROLL, EXTRA_FEED_DATE, REGION, REGION_LANGUAGE, FEED_REGION_OWN, ADS,
        HIDE_INBOX_STORIES, HIDE_INBOX_SUGGESTED, COMMENT_NO_LIMIT, CLASSIC_EMOJI, OFFLINE_MORE,
        ACCENT, AMOLED, SPOOF_ANDROID_ID, SELF_REPOST, FONT, COMMENT_PHOTOS, NO_HASHTAG_LIMIT,
        SPEED_3X, CAMERA_EXTRAS, PIP_FEED, HIDE_PASSKEY, NO_MOTION_SENSORS, NO_TRACKERS,
        UPLOAD_ORIGINAL, AB_LAB,
    )

    private val DEFAULTS = ConcurrentHashMap<String, Boolean>()
    private val FLAGS = ConcurrentHashMap<String, Boolean>()
    private val LISTENERS = CopyOnWriteArrayList<Runnable>()
    private val TEXTS = ConcurrentHashMap<String, String>()
    private val NUMBERS = ConcurrentHashMap<String, Long>()

    @Volatile
    private var preferences: SharedPreferences? = null

    @Volatile
    private var regionValue: String = DEFAULT_REGION

    @Volatile
    private var oldVideoDaysValue: Int = DEFAULT_OLD_VIDEO_DAYS

    @Volatile
    private var oldVideoHoursValue: Int = 0

    @Volatile
    private var rulesValue: FilterRules = FilterRules.NONE

    @Volatile
    private var startSnapshot: String? = null

    @Volatile
    private var revisionValue: Any = Any()

    private val TEXT_KEYS = arrayOf(
        REGION, FILTER_WORDS, FILTER_AUTHORS, FILTER_COUNTRIES, SPEEDS, DOUBLE_TAP_ACTION,
        TRANSLATE_EXCLUDE, FEED_LANGUAGES, STREAK_STICKER, STREAK_STICKER_TITLE, STREAK_STICKER_URL,
        STREAK_EXCLUDED, FEED_REGION, DOWNLOAD_NAME, DOWNLOAD_FOLDER,
    )

    private val LONG_KEYS = arrayOf(
        FILTER_MIN_LIKES, FILTER_MIN_VIEWS, ACCENT_COLOR, OVERLAY_OPACITY, REFRESH_RATE, HD_BITRATE,
        HOLD_SPEED, STREAK_TIME, QUALITY_WIFI, QUALITY_MOBILE, DOWNLOAD_PLACE,
    )

    init {
        DEFAULTS[ADS] = true
        DEFAULTS[LIVE] = true
        DEFAULTS[HIDE_PHOTOS] = false
        DEFAULTS[ACQUAINTANCES] = true
        DEFAULTS[SEEKBAR] = true
        DEFAULTS[NO_WATERMARK] = true
        DEFAULTS[DOWNLOAD_ANY] = true
        DEFAULTS[SCREENSHOTS] = true
        DEFAULTS[QUALITY_PICKER] = false
        DEFAULTS[AUTO_SCROLL] = false
        DEFAULTS[AUTO_SCROLL_PROFILES] = false
        DEFAULTS[COMMENT_MEDIA] = true
        DEFAULTS[SAVE_ALL_PHOTOS] = false
        DEFAULTS[COMMENT_REPOSTS] = true
        DEFAULTS[NEW_PROFILE] = false
        DEFAULTS[DIM_TOP_BAR] = false
        DEFAULTS[DIM_BOTTOM_BAR] = false
        DEFAULTS[HIDE_FRIENDS_TAB] = false
        DEFAULTS[HIDE_CREATE_TAB] = false
        for (key in EXTRA_GROUPS) DEFAULTS[key] = true
        DEFAULTS[CLEAN_LINKS] = true
        DEFAULTS[REGION_LANGUAGE] = true
        DEFAULTS[FEED_REGION_OWN] = false
        DEFAULTS[FILTER_LANGUAGE] = false
        DEFAULTS[GHOST_STORIES] = false
        DEFAULTS[GHOST_HIGHLIGHTS] = false
        DEFAULTS[GHOST_PROFILE] = false
        DEFAULTS[GHOST_POSTS] = false
        DEFAULTS[GHOST_TYPING] = false
        DEFAULTS[GHOST_ONLINE] = false
        DEFAULTS[GHOST_READ] = false
        DEFAULTS[READ_ON_REPLY] = false
        DEFAULTS[MESSAGE_TIME] = false
        DEFAULTS[OLD_VIDEOS] = false
        DEFAULTS[HIDE_SEEN] = false
        DEFAULTS[KEEP_UNSENT] = false
        TEXTS[DOUBLE_TAP_ACTION] = "like"
        DEFAULTS[ACCOUNT_DATE] = false
        DEFAULTS[LIVE_RECORD] = false
        DEFAULTS[PROMO] = true
        DEFAULTS[AI_CONTENT] = false
        DEFAULTS[CUSTOM_FILTER] = false
        DEFAULTS[REMEMBER_CLEAN] = false
        DEFAULTS[RESUME_POSITION] = false
        DEFAULTS[REMEMBER_SPEED] = false
        DEFAULTS[COPY_COMMENT_TEXT] = true
        DEFAULTS[EXTERNAL_BROWSER] = true
        DEFAULTS[BIO_LINKS] = false
        DEFAULTS[COMMENT_ACTIONS] = false
        DEFAULTS[MESSAGE_LINKS] = false
        DEFAULTS[HIDE_INBOX_STORIES] = false
        DEFAULTS[HIDE_INBOX_SUGGESTED] = false
        DEFAULTS[COMMENT_NO_LIMIT] = false
        DEFAULTS[CLASSIC_EMOJI] = false
        DEFAULTS[OFFLINE_MORE] = false
        DEFAULTS[ACCENT] = false
        DEFAULTS[BURN_IN] = false
        DEFAULTS[AUTHOR_REGION] = false
        DEFAULTS[REGION_DETAILS] = false
        DEFAULTS[COMMENT_HANDLE] = false
        DEFAULTS[KEEP_BRIGHTNESS] = false
        DEFAULTS[EXACT_TIME] = false
        DEFAULTS[VIDEO_INFO] = false
        DEFAULTS[EXACT_TIME_SECONDS] = false
        DEFAULTS[EXACT_COUNTS] = false
        DEFAULTS[HIDE_ROOT] = false
        DEFAULTS[HIDE_PASSKEY] = false
        DEFAULTS[NO_MOTION_SENSORS] = false
        DEFAULTS[NO_HDR] = false
        DEFAULTS[PREFER_H264] = false
        DEFAULTS[PHOTO_BEST] = false
        DEFAULTS[PIP_FEED] = false
        DEFAULTS[NO_TRACKERS] = false
        DEFAULTS[UPLOAD_ORIGINAL] = false
        DEFAULTS[NO_TIKTOK_ANALYTICS] = false
        DEFAULTS[NO_LOGIN_WALL] = true
        DEFAULTS[AUTO_TRANSLATE] = false
        DEFAULTS[HIDE_BUTTONS] = false
        DEFAULTS[HIDE_CAPTION] = false
        DEFAULTS[HIDE_MUSIC] = false
        DEFAULTS[HIDE_TAKO] = false
        DEFAULTS[BURN_IN_DIM] = true
        DEFAULTS[AMOLED] = false
        DEFAULTS[BLOCK_LOCATION] = false
        DEFAULTS[HIDE_VPN] = false
        DEFAULTS[SPOOF_ANDROID_ID] = false
        DEFAULTS[PRE_LAUNCH_GUARD] = false
        DEFAULTS[HIDE_WIFI] = false
        DEFAULTS[UNMETERED_NETWORK] = false
        DEFAULTS[HIDE_IME] = false
        DEFAULTS[FAKE_GPS] = false
        DEFAULTS[UNMUTE] = false
        DEFAULTS[SELF_REPOST] = false
        DEFAULTS[BLOCK_HOLD_REPOST] = false
        DEFAULTS[FONT] = false
        DEFAULTS[STORY_DOWNLOAD] = false
        DEFAULTS[AVATAR_DOWNLOAD] = false
        DEFAULTS[CHAT_STICKER] = false
        DEFAULTS[HD_UPLOAD] = false
        DEFAULTS[READ_ALL] = false
        DEFAULTS[COMMENT_PHOTOS] = false
        DEFAULTS[NO_HASHTAG_LIMIT] = false
        DEFAULTS[SPEED_3X] = false
        DEFAULTS[CAMERA_EXTRAS] = false
        DEFAULTS[AUTO_STREAK] = false
        DEFAULTS[STREAK_ONLY_SELECTED] = false
        DEFAULTS[AB_LAB] = false
        DEFAULTS[COPY_PROFILE] = false
        DEFAULTS[UPDATE_CHECK] = false
    }

    @JvmStatic
    fun revision(): Any = revisionValue

    @JvmStatic
    @Synchronized
    fun load(context: Context?) {
        if (preferences != null || context == null) return
        val loaded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        read(loaded)
        preferences = loaded
        revisionValue = Any()
        startSnapshot = snapshot()
    }

    @JvmStatic
    fun refreshStartSnapshot() {
        startSnapshot = snapshot()
    }

    private fun read(loaded: SharedPreferences) {
        SettingsMigration.upgrade(loaded)
        for ((key, fallback) in DEFAULTS) FLAGS[key] = loaded.getBoolean(key, fallback)
        TEXTS[DOUBLE_TAP_ACTION] = SettingsMigration.readAction(loaded)
        if (!loaded.contains(GHOST_HIGHLIGHTS)) {
            val stories = FLAGS[GHOST_STORIES] ?: false
            FLAGS[GHOST_HIGHLIGHTS] = stories
            loaded.edit().putBoolean(GHOST_HIGHLIGHTS, stories).apply()
        }
        regionValue = Regions.normalize(loaded.getString(REGION, DEFAULT_REGION))
        oldVideoDaysValue = maxOf(1, loaded.getInt(OLD_VIDEO_DAYS, DEFAULT_OLD_VIDEO_DAYS))
        oldVideoHoursValue = maxOf(0, loaded.getInt(OLD_VIDEO_HOURS, 0))
        for (key in arrayOf(
            FILTER_WORDS, FILTER_AUTHORS, FILTER_COUNTRIES, SPEEDS, TRANSLATE_EXCLUDE,
            FEED_LANGUAGES, STREAK_STICKER, STREAK_STICKER_TITLE, STREAK_STICKER_URL,
            STREAK_EXCLUDED, ANDROID_ID, ANDROID_ID_SEED, FONT_SOURCE, FONT_FILE, FEED_REGION,
            DOWNLOAD_NAME, DOWNLOAD_FOLDER, UPDATE_AVAILABLE, UPDATE_URL,
        )) {
            TEXTS[key] = loaded.getString(key, "").orEmpty()
        }
        for (key in arrayOf(FILTER_MIN_LIKES, FILTER_MIN_VIEWS)) NUMBERS[key] = loaded.getLong(key, 0)
        NUMBERS[ACCENT_COLOR] = loaded.getLong(ACCENT_COLOR, DEFAULT_ACCENT)
        NUMBERS[OVERLAY_OPACITY] = loaded.getLong(OVERLAY_OPACITY, 100)
        NUMBERS[REFRESH_RATE] = loaded.getLong(REFRESH_RATE, 0)
        NUMBERS[HD_BITRATE] = loaded.getLong(HD_BITRATE, 0)
        val hold = loaded.getLong(HOLD_SPEED, 0)
        NUMBERS[HOLD_SPEED] = if (HoldSpeed.valid(hold)) hold else 0L
        NUMBERS[STREAK_TIME] = loaded.getLong(STREAK_TIME, 0)
        NUMBERS[QUALITY_WIFI] = loaded.getLong(QUALITY_WIFI, 0)
        NUMBERS[QUALITY_MOBILE] = loaded.getLong(QUALITY_MOBILE, 0)
        NUMBERS[DOWNLOAD_PLACE] = loaded.getLong(DOWNLOAD_PLACE, 0)
        NUMBERS[UPDATE_LAST_CHECK] = loaded.getLong(UPDATE_LAST_CHECK, 0)
        NUMBERS[UPDATE_CODE] = loaded.getLong(UPDATE_CODE, 0)
        rebuildRules()
    }

    @JvmStatic
    @Synchronized
    fun cacheUpdate(checkedAt: Long, result: UpdateCheck.Result?) {
        NUMBERS[UPDATE_LAST_CHECK] = checkedAt
        val edit = preferences?.edit()?.putLong(UPDATE_LAST_CHECK, checkedAt)
        var changed = false
        if (result != null) {
            val code = if (result.newer) result.versionCode.toLong() else 0L
            val name = if (result.newer) result.versionName else ""
            val url = if (result.newer) result.url else ""
            changed = number(UPDATE_CODE) != code || name != text(UPDATE_AVAILABLE) || url != text(UPDATE_URL)
            if (changed) {
                NUMBERS[UPDATE_CODE] = code
                TEXTS[UPDATE_URL] = url
                TEXTS[UPDATE_AVAILABLE] = name
                edit?.putLong(UPDATE_CODE, code)?.putString(UPDATE_URL, url)?.putString(UPDATE_AVAILABLE, name)
            }
        }
        edit?.apply()
        if (changed) notifyChanged()
    }

    @JvmStatic
    fun abPins(): Set<String> {
        val current = preferences ?: return emptySet()
        return TreeSet(current.getStringSet(AB_PINS, emptySet()) ?: emptySet())
    }

    @JvmStatic
    @Synchronized
    fun pinAb(key: String?, pin: Boolean) {
        val current = preferences ?: return
        if (!SettingsBackup.validPin(key)) return
        val pins = TreeSet(abPins())
        val changed = if (pin) pins.add(key!!) else pins.remove(key!!)
        if (changed) current.edit().putStringSet(AB_PINS, pins).apply()
    }

    private fun backupJson(): JSONObject {
        val json = JSONObject()
        try {
            json.put("module", "TiktokPatchXposed")
            json.put("version", 1)
            for (key in DEFAULTS.keys) json.put(key, on(key))
            json.put(REGION, regionValue)
            for (key in TEXT_KEYS) if (REGION != key) json.put(key, text(key))
            for (key in LONG_KEYS) json.put(key, number(key))
            json.put(OLD_VIDEO_DAYS, oldVideoDaysValue)
            json.put(OLD_VIDEO_HOURS, oldVideoHoursValue)
            json.put(SettingsBackup.OVERRIDES, AbLab.exportOverrides())
            json.put(AB_PINS, JSONArray(abPins()))
        } catch (_: JSONException) {
            // Keys and values are plain; this does not happen.
        }
        return json
    }

    @JvmStatic
    fun export(): String {
        val json = backupJson()
        return try {
            json.toString(2)
        } catch (_: JSONException) {
            json.toString()
        }
    }

    @JvmStatic
    fun reviewBackup(text: String?): SettingsBackup? = SettingsBackup.parse(text, backupJson())

    @JvmStatic
    fun reviewUndo(last: SettingsBackup?): SettingsBackup? = last?.undo(backupJson())

    @JvmStatic
    @Synchronized
    fun applyBackup(backup: SettingsBackup?): Boolean {
        val current = preferences ?: return false
        if (backup == null) return false
        if (backup.changes.isEmpty()) return true
        if (!backup.stillCurrent(backupJson())) return false
        val saved = backup.write(current)
        read(current)
        notifyChanged()
        return saved
    }

    @JvmStatic
    fun restartPending(): Boolean {
        val initial = startSnapshot ?: return false
        return initial != snapshot()
    }

    @JvmStatic
    fun loaded(): Boolean = preferences != null

    @JvmStatic
    fun on(key: String): Boolean = FLAGS[key] ?: DEFAULTS[key] ?: false

    @JvmStatic
    fun set(key: String, value: Boolean) {
        if (EXTRA_FEATURES == key || NO_DOUBLE_TAP_LIKE == key || HIDE_SPOOF_REGION == key ||
            FEED_LANGUAGES == key || DOUBLE_TAP_ACTION == key || SETTINGS_SIMPLE == key
        ) {
            return
        }
        FLAGS[key] = value
        preferences?.edit()?.putBoolean(key, value)?.apply()
        notifyChanged()
    }

    @JvmStatic
    fun region(): String = regionValue

    @JvmStatic
    fun feedRegion(): String = if (on(FEED_REGION_OWN)) Regions.normalize(text(FEED_REGION)) else ""

    @JvmStatic
    fun setRegion(iso: String?) {
        regionValue = Regions.normalize(iso)
        preferences?.edit()?.putString(REGION, regionValue)?.apply()
        notifyChanged()
    }

    @JvmStatic
    fun oldVideoDays(): Int = oldVideoDaysValue

    @JvmStatic
    fun oldVideoHours(): Int = oldVideoHoursValue

    @JvmStatic
    fun oldVideoSeconds(): Long = if (oldVideoHoursValue > 0) oldVideoHoursValue * 3600L else oldVideoDaysValue * 86400L

    @JvmStatic
    fun setOldVideoDays(days: Int) {
        oldVideoDaysValue = maxOf(1, days)
        oldVideoHoursValue = 0
        preferences?.edit()?.putInt(OLD_VIDEO_DAYS, oldVideoDaysValue)?.putInt(OLD_VIDEO_HOURS, 0)?.apply()
        notifyChanged()
    }

    @JvmStatic
    fun setOldVideoHours(hours: Int) {
        oldVideoHoursValue = maxOf(1, hours)
        preferences?.edit()?.putInt(OLD_VIDEO_HOURS, oldVideoHoursValue)?.apply()
        notifyChanged()
    }

    @JvmStatic
    @Synchronized
    fun reset() {
        val current = preferences ?: return
        val editor = current.edit()
        for (key in DEFAULTS.keys) editor.remove(key)
        for (key in TEXT_KEYS) editor.remove(key)
        for (key in LONG_KEYS) editor.remove(key)
        editor.remove(AB_PINS).remove(EXTRA_FEATURES).remove(NO_DOUBLE_TAP_LIKE)
            .remove(SETTINGS_SIMPLE).remove(HIDE_SPOOF_REGION)
        editor.remove(OLD_VIDEO_DAYS).remove(OLD_VIDEO_HOURS).remove(FONT_SOURCE).remove(FONT_FILE)
        editor.apply()
        AbLab.clearAll()
        read(current)
        notifyChanged()
    }

    @JvmStatic
    fun switches(): Map<String, Boolean> = TreeMap(FLAGS)

    @JvmStatic
    fun text(key: String): String = TEXTS[key].orEmpty()

    @JvmStatic
    fun doubleTapAction(): String = text(DOUBLE_TAP_ACTION)

    @JvmStatic
    fun setDoubleTapAction(action: String?) = setText(DOUBLE_TAP_ACTION, action)

    @JvmStatic
    fun setText(key: String, value: String?) {
        if (DOUBLE_TAP_ACTION == key && !SettingsMigration.validAction(value)) return
        var normalized = value.orEmpty()
        if (FEED_LANGUAGES == key) {
            normalized = FeedLanguages.normalize(normalized) ?: return
        }
        if (normalized == TEXTS.put(key, normalized)) return
        preferences?.edit()?.putString(key, text(key))?.apply()
        if (FILTER_WORDS == key || FILTER_AUTHORS == key || FILTER_COUNTRIES == key) rebuildRules()
        notifyChanged()
    }

    @JvmStatic
    fun number(key: String): Long = NUMBERS[key] ?: 0L

    @JvmStatic
    fun setNumber(key: String, value: Long) {
        if (HOLD_SPEED == key && !HoldSpeed.valid(value)) return
        val normalized = maxOf(0L, value)
        val old = NUMBERS.put(key, normalized)
        if (old != null && old == normalized) return
        preferences?.edit()?.putLong(key, number(key))?.apply()
        if (FILTER_MIN_LIKES == key || FILTER_MIN_VIEWS == key) rebuildRules()
        notifyChanged()
    }

    @JvmStatic
    fun rules(): FilterRules = rulesValue

    private fun rebuildRules() {
        rulesValue = FilterRules.parse(
            text(FILTER_WORDS),
            text(FILTER_AUTHORS),
            number(FILTER_MIN_LIKES),
            number(FILTER_MIN_VIEWS),
            text(FILTER_COUNTRIES),
        )
    }

    @JvmStatic
    fun snapshot(): String {
        val value = StringBuilder(regionValue)
        for (key in RESTART_KEYS) value.append(if (on(key)) '1' else '0')
        value.append(if (HoldSpeed.enabled()) '1' else '0')
        if (on(ACCENT)) value.append(number(ACCENT_COLOR))
        if (on(FONT)) value.append(text(FONT_SOURCE)).append(text(FONT_FILE))
        if (on(FEED_REGION_OWN)) value.append(text(FEED_REGION))
        if (on(AB_LAB)) value.append(AbLab.snapshot())
        return value.toString()
    }

    @JvmStatic
    fun notifyExternalChange() {
        notifyChanged()
    }

    @JvmStatic
    fun listen(listener: Runnable) {
        LISTENERS.addIfAbsent(listener)
    }

    @JvmStatic
    fun unlisten(listener: Runnable) {
        LISTENERS.remove(listener)
    }

    private fun notifyChanged() {
        revisionValue = Any()
        for (listener in LISTENERS) Safe.run("settings listener", listener).run()
    }
}
