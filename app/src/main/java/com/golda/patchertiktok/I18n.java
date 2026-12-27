package com.golda.patchertiktok;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * UI strings. Kept in code instead of Android resources so they work inside TikTok
 * without loading the module APK's resources. The language follows TikTok's app language.
 */
final class I18n {
    enum S {
        APP_NAME, MOD_SETTINGS, SECTION_FEED, ADS, ADS_DESC, LIVE, LIVE_DESC, HIDE_PHOTOS, HIDE_PHOTOS_DESC, SEARCH_CLEAR, ACQUAINTANCES, ACQUAINTANCES_DESC,
        SEEKBAR, SEEKBAR_DESC, SECTION_SOCIAL, COMMENT_REPOSTS, COMMENT_REPOSTS_DESC, NEW_PROFILE,
        NEW_PROFILE_DESC, EXTRA_FEATURES, EXTRA_FEATURES_DESC, SECTION_SHARING, NO_WATERMARK,
        DOWNLOAD_ANY, DOWNLOAD_ANY_DESC, SCREENSHOTS, SCREENSHOTS_DESC, CLEAN_LINKS, CLEAN_LINKS_DESC,
        SECTION_REGION, REGION, REGION_DESC, REGION_OFF, SEARCH, SECTION_STREAKS, AUTO_STREAK,
        AUTO_STREAK_DESC, VERSION, SOURCE_CODE, RESTART_HINT, RESTART, OFF, BACK, STREAK_CHANNEL, STREAK_FAILED_TITLE, STREAK_FAILED_TEXT,
        REGION_LANGUAGE, REGION_LANGUAGE_DESC, SECTION_GHOST, GHOST_STORIES, GHOST_STORIES_DESC,
        GHOST_PROFILE, GHOST_PROFILE_DESC, GHOST_POSTS, GHOST_POSTS_DESC,
        OLD_VIDEOS, OLD_VIDEOS_DESC, OLD_AGE, AGE_WEEK, AGE_MONTH, AGE_3_MONTHS, AGE_6_MONTHS, AGE_YEAR, AGE_2_YEARS, AGE_CUSTOM, AGE_DAYS, AGE_DAYS_HINT,
        STATUS_ACTIVE, ENABLED_COUNT, NOTHING_FOUND,
        GREETING, SEARCH_SETTINGS,
        PROMO, PROMO_DESC, AI_CONTENT, AI_CONTENT_DESC, CUSTOM_FILTER, CUSTOM_FILTER_DESC, FILTER_SETUP, FILTER_WORDS, FILTER_WORDS_HINT, FILTER_AUTHORS, FILTER_AUTHORS_HINT, FILTER_MIN, FILTER_MIN_LIKES, FILTER_MIN_VIEWS, FILTER_FOOTER,
        SECTION_PLAYBACK, REMEMBER_CLEAN, REMEMBER_CLEAN_DESC,
        RESUME_POSITION, RESUME_POSITION_DESC,
        REMEMBER_SPEED, REMEMBER_SPEED_DESC, SPEEDS, SPEEDS_TIKTOK, SPEEDS_FOOTER,
        COPY_COMMENT, COPY_COMMENT_DESC, EXTERNAL_BROWSER, EXTERNAL_BROWSER_DESC,
        SECTION_INTERFACE, HIDE_INBOX_STORIES, HIDE_INBOX_STORIES_DESC,
        ACCENT, ACCENT_DESC, ACCENT_PICK, ACCENT_HEX, ACCENT_FOOTER,
        BURN_IN, BURN_IN_DESC, OVERLAY_OPACITY, OVERLAY_OPACITY_DESC,
        AUTHOR_REGION, AUTHOR_REGION_DESC,
        STATUS_TITLE, STATUS_OK, STATUS_PROBLEM, STATUS_ALL_OK, STATUS_SOME, STATUS_FOOTER,
        BACKUP_EXPORT, BACKUP_IMPORT, BACKUP_COPIED, BACKUP_HINT, BACKUP_APPLY, BACKUP_DONE, BACKUP_INVALID,
        NO_LOGIN_WALL, NO_LOGIN_WALL_DESC,
        AUTO_TRANSLATE, AUTO_TRANSLATE_DESC, TRANSLATE_EXCLUDE, TRANSLATE_EXCLUDE_HINT,
        HIDE_PARTS, HIDE_BUTTONS, HIDE_BUTTONS_DESC, HIDE_MUSIC, HIDE_CAPTION, HIDE_PARTS_FOOTER,
        QUALITY_PICKER, QUALITY_PICKER_DESC, SAVE_ALL_PHOTOS, SAVE_ALL_PHOTOS_DESC, DL_TITLE, DL_AUDIO, DL_STARTED, DL_SAVED, DL_FAILED, DL_PARTIAL, DL_BUSY, DL_BEST,
        AUTO_SCROLL, AUTO_SCROLL_DESC,
        DL_ALL_PHOTOS, DL_PHOTO_COUNT, DL_PHOTO, DL_ORIGINAL, DL_ORIGINAL_DESC, DL_TITLE_PHOTOS,
        DL_PICK_PHOTOS, DL_PICK_PHOTOS_DESC,
        AUTO_SCROLL_MENU,
        COMMENT_MEDIA, COMMENT_MEDIA_DESC, CM_SAVE_STICKER, CM_SAVE_PHOTO, CM_SAVE_PHOTOS,
        STREAK_SEND, STREAK_FLAME, STREAK_STICKER, STREAK_FAVOURITES, STREAK_LOADING, STREAK_NONE, STREAK_OUTSIDE, STREAK_STICKER_FOOTER,
        HIDE_TAKO, HIDE_TAKO_DESC, BURN_IN_DIM, BURN_IN_DIM_DESC, AMOLED, AMOLED_DESC,
        BLOCK_LOCATION, BLOCK_LOCATION_DESC, HIDE_VPN, HIDE_VPN_DESC, SPOOF_ANDROID_ID, SPOOF_ANDROID_ID_DESC,
        SECTION_PRIVACY, SECTION_LAB, GROUP_REMOVE, GROUP_FILTERS, GROUP_PLAYBACK, GROUP_SCREEN, GROUP_COLORS, GROUP_PROFILE, GROUP_MEDIA, GROUP_LINKS, GROUP_INVISIBLE, GROUP_DEVICE, ACCENT_SAMPLE,
        UNMUTE, UNMUTE_DESC, SELF_REPOST, SELF_REPOST_DESC,
        FONT, FONT_TIKTOK, FONT_SYSTEM, FONT_FROM_FILE, FONT_PICK, FONT_CHANGE, FONT_SAMPLE, FONT_FAILED,
        REFRESH_RATE, REFRESH_HZ, REFRESH_FOOTER, BACKUP_SAVE_FILE, BACKUP_OPEN_FILE, BACKUP_SAVED, BACKUP_COPY,
        STORY_DOWNLOAD, STORY_DOWNLOAD_DESC, AVATAR_DOWNLOAD, AVATAR_DOWNLOAD_DESC,
        GHOST_TYPING, GHOST_TYPING_DESC, GHOST_ONLINE, GHOST_ONLINE_DESC,
        MESSAGE_TIME, MESSAGE_TIME_DESC,
        CHAT_STICKER, CHAT_STICKER_DESC,
        HD_UPLOAD, HD_UPLOAD_DESC, READ_ALL, READ_ALL_DESC, COMMENT_PHOTOS, COMMENT_PHOTOS_DESC, NO_HASHTAG_LIMIT, NO_HASHTAG_LIMIT_DESC, SPEED_3X, SPEED_3X_DESC, CAMERA_EXTRAS, CAMERA_EXTRAS_DESC,
        GHOST_READ, GHOST_READ_DESC, READ_NOW,
        HD_BITRATE, HD_BITRATE_DESC,
        READ_ALL_DONE, READ_ALL_FAILED, READ_ALL_ACTION, READ_ALL_NONE,
        READ_ALL_CONFIRM, READ_ALL_CONFIRM_TEXT,
        HD_MBPS,
        STREAK_SETTINGS, STREAK_TIME, STREAK_AUTO, STREAK_WHEN_FADING, STREAK_WHEN_TIME, STREAK_TODAY, STREAK_PREVIEW_FADING, STREAK_PREVIEW_NAME, STREAK_TIME_NOTE, STREAK_STICKER_DESC, STREAK_RECIPIENTS, STREAK_EVERYONE, STREAK_SELECTED, STREAK_RECIPIENTS_TITLE, STREAK_RECIPIENTS_DESC, STREAK_MODE_ALL, STREAK_MODE_SELECTED, STREAK_RECIPIENTS_EMPTY, STREAK_SAVE,
        ENABLED_LABEL,
        COMMENT_HANDLE, COMMENT_HANDLE_DESC,
        KEEP_BRIGHTNESS, KEEP_BRIGHTNESS_DESC,
        EXACT_TIME, EXACT_TIME_DESC, EXACT_TIME_SECONDS, EXACT_COUNTS, EXACT_COUNTS_DESC, PIP_FEED, PIP_FEED_DESC, GROUP_QUALITY, PREFER_H264, PREFER_H264_DESC, QUALITY_WIFI, QUALITY_MOBILE, QUALITY_AUTO, QUALITY_BEST, QUALITY_SAVER, QUALITY_FOOTER, NO_HDR, NO_HDR_DESC, PHOTO_BEST, PHOTO_BEST_DESC, HIDE_ROOT, HIDE_ROOT_DESC, NO_MOTION_SENSORS, NO_MOTION_SENSORS_DESC, HIDE_PASSKEY, HIDE_PASSKEY_DESC,
        GROUP_ANALYTICS, NO_TRACKERS, NO_TRACKERS_DESC, NO_TIKTOK_ANALYTICS, NO_TIKTOK_ANALYTICS_DESC,
        UPLOAD_ORIGINAL, UPLOAD_ORIGINAL_DESC,
        FEED_REGION_OWN, FEED_REGION_OWN_DESC, FEED_REGION, FEED_REGION_PICK,
        READ_ON_REPLY, READ_ON_REPLY_DESC,
        MORE, MORE_DESC,
        BUG_REPORT, BUG_REPORT_DESC, REPORT_SAVED, REPORT_COPIED,
        SAFE_MODE,
        SAFE_MODE_SHORT,
        HIDE_SEEN, HIDE_SEEN_DESC,
        RESET_ALL, RESET_CONFIRM, RESET_CONFIRM_TEXT, RESET_DONE, KEEP_UNSENT, KEEP_UNSENT_DESC, UNSENT_MARK, NO_DOUBLE_TAP_LIKE, NO_DOUBLE_TAP_LIKE_DESC, ACCOUNT_DATE, ACCOUNT_DATE_DESC, ACCOUNT_CREATED,
        GHOST_HIGHLIGHTS, GHOST_HIGHLIGHTS_DESC,
        LIVE_RECORD, LIVE_RECORD_DESC, LIVE_REC_TITLE, LIVE_REC_PICK, LIVE_REC_COPY, LIVE_REC_COPY_DESC, LIVE_REC_NONE, LIVE_REC_STARTED, LIVE_REC_SAVED, LIVE_REC_FAILED, LIVE_REC_COPIED,
        FILTER_COUNTRIES_SECTION, FILTER_COUNTRIES, FILTER_COUNTRIES_FOOTER,
        COMMENT_NO_LIMIT, COMMENT_NO_LIMIT_DESC, HIDE_INBOX_SUGGESTED, HIDE_INBOX_SUGGESTED_DESC,
        REPOST_PURGE, REPOST_PURGE_COUNTING, REPOST_PURGE_CONFIRM, REPOST_PURGE_PROGRESS, REPOST_PURGE_NONE, REPOST_PURGE_STOPPED,
        CLASSIC_EMOJI, CLASSIC_EMOJI_DESC,
        OFFLINE_MORE, OFFLINE_MORE_DESC,
        TAB_MAIN, MODE_ALL, PICKS, ACCENT_SHORT,
        DL_PLACE, DL_PLACE_WHERE, DL_PLACE_BY_TYPE, DL_PLACE_DOWNLOAD, DL_PLACE_DCIM, DL_PLACE_FOOTER, DL_FOLDER, DL_FOLDER_FOOTER, DL_NAME, DL_NAME_FOOTER, DL_EXAMPLE,
        RI_REGION, RI_LANGUAGE, RI_VIDEO_REGION, RI_CAPTION_LANGUAGE, RI_PLACE, RI_ONLY_IN, RI_DISTANCE, RI_COMMENT_LANGUAGE, RI_TAP_COPY, RI_COPIED,
        REGION_DETAILS, REGION_DETAILS_DESC, AGE_HOURS, AGE_HOURS_HINT,
        AB_LAB, AB_LAB_DESC, AB_LAB_OPEN, AB_LAB_SUMMARY, AB_LAB_SEARCH, AB_LAB_SEARCH_VALUES, AB_LAB_FILTER_ALL, AB_LAB_FILTER_CUSTOM, AB_LAB_FILTER_MOD, AB_LAB_FILTER_READ, AB_LAB_FILTER_BOOL, AB_LAB_FILTER_NUM, AB_LAB_FILTER_STR, AB_LAB_FILTER_JSON, AB_LAB_ON, AB_LAB_OFF, AB_LAB_DEFAULT, AB_LAB_SERVER, AB_LAB_MOD_BADGE, AB_LAB_CUSTOM_BADGE, AB_LAB_FORM, AB_LAB_RAW_JSON, AB_LAB_SAVE, AB_LAB_RESET_ONE, AB_LAB_RESET_ALL, AB_LAB_RESET_ASK, AB_LAB_EXPORT, AB_LAB_EXPORTED, AB_LAB_COPIED, AB_LAB_INVALID, AB_LAB_LOADING, AB_LAB_CAPPED, AB_LAB_HELD, AB_LAB_APPLY_AGAIN, COPY_PROFILE, COPY_PROFILE_DESC, COPY_HANDLE, COPY_UID, COPY_BIO, COPIED_HANDLE, COPIED_UID, COPIED_BIO, UPDATE_CHECK, UPDATE_CHECK_DESC, UPDATE_CHECK_NOW, UPDATE_CHECKING, UPDATE_FOUND, UPDATE_LATEST, UPDATE_FAILED, AB_LAB_FILTER_FEATURED,
        BETA_LABEL, LIVE_REC_PARTIAL, STREAK_RECIPIENTS_LOADING, FILE_SAVE_FAILED, FILE_OPEN_FAILED,
        COPY_FAILED, TRANSLATE_EXCLUDE_INFO, TRANSLATE_INVALID_CODES, COUNTRIES_FAILED,
        SEARCH_ENABLE_FIRST, SEARCH_REGION_FIRST,
        TRANSLATE_CODES, LANGUAGES_FAILED,
        BACKUP_REVIEW, BACKUP_ENABLE, BACKUP_DISABLE, BACKUP_OTHER, BACKUP_SAME, BACKUP_FAILED, BACKUP_PASTE,
        SPEED_ADD, SPEED_NORMAL, SPEED_RESET, SPEED_CONFIRM, SPEED_KEEP_ONE, SPEED_DUPLICATE,
        CLOSE_PANEL, SPEED_SELECTED, MANUAL_RESTART,
        DOUBLE_TAP_ACTION, DOUBLE_TAP_LIKE, DOUBLE_TAP_COMMENTS, DOUBLE_TAP_NONE, DOUBLE_TAP_HINT,
        EXTRA_GESTURES, EXTRA_GESTURES_DESC, EXTRA_FAVORITES, EXTRA_FAVORITES_DESC,
        EXTRA_COMMENT_MEDIA, EXTRA_COMMENT_MEDIA_DESC, EXTRA_COMMENT_TOOLS, EXTRA_CHAT_ARCHIVE,
        EXTRA_BACKGROUND_PLAY, EXTRA_AUTO_SCROLL, EXTRA_AUTO_SCROLL_DESC, EXTRA_FEED_DATE,
        ACCOUNT_TOOLS, REPOST_PURGE_HINT, BLOCK_HOLD_REPOST, BLOCK_HOLD_REPOST_DESC,
        AB_LAB_TITLE, AB_LAB_FILTERS, AB_LAB_NO_CHANGES, AB_LAB_FOUND, AB_LAB_DETAILS, AB_LAB_HIDE_DETAILS,
        GROUP_NAVIGATION, DIM_TOP_BAR, DIM_BOTTOM_BAR, HIDE_FRIENDS_TAB, HIDE_CREATE_TAB,
        AB_PINNED, AB_PIN, AB_UNPIN, AB_AUTO, AB_STATE_ON, AB_STATE_OFF, AB_COMMENTS, AB_PROFILE_CHATS, AB_CAMERA, AB_OTHER, AB_COPY_KEY, AB_RESET_LABEL, REPOST_PURGE_INCOMPLETE, REPOST_PURGE_FOUND, REPOST_ACCOUNT_CHANGED,
        AB_SHOW_MORE,
        AB_MANUAL, AB_TRANSLATE_ALL, AB_NINE_PHOTOS, AB_ALL_OPTIONS, AB_NEW_STYLE, AB_CLASSIC,
        FILTER_LANGUAGE, FILTER_LANGUAGE_DESC,
        SHOW_HINTS, HIDE_HINTS, FOR_YOU, FEED_LANGUAGES, SIM_REGION, FILTER_LANGUAGE_HINT,
        FEED_HIDE, ADS_SHORT, ADS_HINT, LIVE_SHORT, LIVE_HINT, PHOTOS_SHORT,
        RECS_ONLY, CONTACTS_SHORT, CONTACTS_HINT, PROMO_SHORT, PROMO_HINT, AI_SHORT,
        AI_HINT, SEEN_SHORT, OLD_HINT, RULES_HINT, LANGUAGE_SHORT, LANGUAGE_HINT,
        FEED_LANGUAGE_AUTO, OWN_SHORT, OWN_HINT, AUTO_HINT, SPEED_HINT,
        GESTURES_HINT, FEED_COUNTRY_SHORT,
        BIO_LINKS, BIO_LINKS_DESC, OPEN_BIO_LINK, BROWSER_FAILED,
        HOLD_SPEED, HOLD_SPEED_DESC,
        BACKUP_UNDO, BACKUP_UNDO_HINT, BACKUP_UNDONE, BACKUP_NOTHING_TO_UNDO,
        VIDEO_INFO, VIDEO_INFO_DESC, VIDEO_PUBLISHED, VIDEO_DURATION, VIDEO_RESOLUTION, VIDEO_VIEWS, VIDEO_LIKES, VIDEO_COMMENTS, VIDEO_SHARES, VIDEO_SAVES,
        COMMENT_ACTIONS, COMMENT_ACTIONS_DESC, MESSAGE_LINKS, MESSAGE_LINKS_DESC, SELECT_TEXT, TEXT_AND_LINKS, COPY_TEXT,
        PICK_ORIGINALS, PICK_ALL, PICK_NONE, PICK_DOWNLOAD, PICK_POSITION, PICK_NO_PREVIEW,
        PRE_LAUNCH_GUARD, PRE_LAUNCH_GUARD_DESC,
        HIDE_WIFI, HIDE_WIFI_DESC,
        UNMETERED_NETWORK, UNMETERED_NETWORK_DESC,
        HIDE_IME, HIDE_IME_DESC,
        FAKE_GPS, FAKE_GPS_DESC,
        ANDROID_ID_SEED, ANDROID_ID_SEED_HINT, ANDROID_ID_RESET, ANDROID_ID_RESET_DONE
    }

    // Separate factories keep inactive languages out of startup, including their arrays and lambdas.
    private static String[] stringsEn() {
        return new String[]{
                "TiktokPatchXposed", "Mod settings", "Feed",
                "Block ads", "Remove ads from the feed, startup screen and other video lists.",
                "Hide LIVE", "Remove live streams from your feed and hide the LIVE button.",
                "Hide photo posts", "Hide photo posts in the For You feed. If a batch contains only photos, one post stays visible.", "Clear search",
                "Hide “People you may know”", "Hide videos from people TikTok found in your contacts.",
                "Seek in any video", "Drag along the bottom edge of a short video to seek, even when the progress bar is hidden.",
                "Comments and profiles",
                "Comment reposts", "Repost videos with your own comment",
                "New profile layout", "Left-aligned profile with banners. If new follows disappear, turn this off and restart TikTok.",
                "Hidden TikTok features", "Long-press speed-up, comments to Favorites, audio comments and more",
                "Downloads & links",
                "Download without watermark",
                "Download any video", "Even if the author turned off downloads",
                "Allow screenshots", "Screenshots and screen recording everywhere",
                "Clean links", "Remove tracking parameters from copied links",
                "Region", "Region", "TikTok sees a SIM card from the selected country. Can unlock content that is unavailable where you are; your account's region may stay the same.",
                "Off", "Search",
                "Streaks",
                "Auto streaks", "Automatically send a message in chats with an active streak while TikTok is open.", "Version", "Source code", "Restart TikTok to apply the changes", "Restart",
                "Off", "Back", "Auto streaks", "Auto streak not sent", "TikTok did not accept an automatic streak. Check the chat; if this repeats, turn auto streaks off for a while.", "Preferred languages", "Ask TikTok for videos in the languages chosen under Feed. By default, use the app language.", "Invisible mode", "Hide story views", "Authors won't see you among their story viewers", "Hide profile visits", "You won't appear in other people's profile views, even with TikTok's profile view history on", "Hide video views from people I follow", "People you follow won’t see you in the view history of their videos.", "Fresh videos only", "Hide recommended videos older than the chosen period", "Maximum video age", "1 week", "1 month", "3 months", "6 months", "1 year", "2 years", "Custom", "%d days", "Number of days", "Module is running", "%1$d of %2$d enabled", "Nothing found", "Make TikTok yours — everything is a tap away", "Find a setting", "Hide paid and shop videos", "Paid content, videos selling products and ads in search", "Hide AI videos", "Labelled “AI-generated” by the creator or TikTok", "Own filter", "Filter For You by words, creators, countries, likes and views.", "Set up filter", "Words and hashtags", "Separate with commas: forecast, #ad", "Authors", "Separate with commas: @username", "Minimum", "Likes at least", "Views at least", "An empty field or 0 means no limit. The filter works in recommendations.", "Playback", "Keep clear mode on", "Clear display stays on when you scroll to the next video", "Resume playback", "When you return to a video, it picks up where you left off.", "Remember speed", "Use the same playback speed for the next video.", "Playback speeds", "TikTok's", "Enter a speed between %1$s and %2$s.", "Copy only comment text", "Copying a comment leaves out the author's name", "Links in browser", "Website links from profiles and stories open in your browser", "Interface", "Hide stories in Inbox", "The row of stories above your chats", "Own accent color", "Replaces TikTok's red in buttons, badges and highlights", "Color", "Your own (HEX)", "Applies after restarting TikTok. Some pictures and animations keep TikTok's colors.", "Screen burn-in protection", "For OLED screens: buttons and captions over videos shift slightly every minute and can also dim when you don't touch the screen", "Overlay opacity", "Buttons, author and caption over videos. Applies right away.", "Creator’s country", "The flag shows the account region or, if unavailable, the video region. This may differ from where the creator lives.", "Feature status", "Available", "Unavailable in this TikTok version", "no startup errors", "unavailable: %d", "This list shows which features loaded at startup. Include your TikTok version when reporting a problem on GitHub.", "Export settings", "Import settings", "Settings copied", "Paste the exported settings here", "Apply", "Settings imported", "These aren't exported settings", "No forced sign-in", "Without an account, TikTok won't block the app with a sign-in screen", "Translate comments", "TikTok will translate comments automatically. Choose which languages to leave untranslated.", "Languages to skip", "For example, en, uk", "Hide video controls and captions", "Side buttons", "Avatar, like, comments, favorites, share.", "Music disc", "Author and caption", "Applies right away to the videos over which TikTok draws its buttons.", "Choose quality", "Choose a video quality or save just the audio when you tap Download.", "Save photos from a carousel", "Save all photos at full size or choose individual ones. TikTok’s own picker stays available.", "Download quality", "Sound only", "Downloading…", "Saved to", "Couldn't download. Try again.", "Saved %d of %d photos", "Downloads are busy. Try again.", "Best", "Auto-scroll videos", "Play the next video automatically in search, Following and chats. For profiles and liked videos, press and hold a video to turn on auto-scroll separately.", "All photos", "%d photos, full size", "Photo", "TikTok's way", "As TikTok saves it", "Save photos", "Choose photos", "TikTok's photo picker", "Auto-scroll", "Stickers and photos from comments", "Press and hold a comment to save a sticker, GIF or photo.", "Download sticker", "Download photo", "Download %d photos", "What to send", "Flame", "Sticker", "Your favourite stickers", "Loading your favourite stickers…", "No favourite stickers yet. In a chat, press and hold a sticker and add it to favourites.", "Open these settings from inside TikTok to see your stickers.", "The sticker goes out the way TikTok's sticker panel sends it. If it is no longer a favourite, the flame is sent instead.", "TikTok Tako button", "The round AI assistant button above the avatar", "Dim the buttons", "Off: the buttons only shift slightly, without dimming", "AMOLED theme", "Use a black background and switch TikTok to dark mode after restart.", "Block location", "TikTok sees location as off and gets no coordinates from GPS or the network", "Hide VPN", "TikTok does not see that the connection goes through a VPN", "Random device ID", "TikTok gets a random Android ID instead of the real one. Applies after restarting TikTok; it may ask you to sign in again",
                "Privacy", "Experiments", "Remove from the feed", "Filters", "Video controls", "On screen", "Colors and font", "Profile and inbox", "Videos and photos", "Links and screenshots", "Stay invisible", "Device", "Preview",
                "Restore video sound", "Play the original sound if the audio track is still in the video.", "Repost your own videos", "Shows Repost on your videos; TikTok’s other repost rules still apply",
                "Font", "TikTok’s own", "System font", "From a file", "Choose a .ttf or .otf file", "change", "The quick brown fox jumps over the lazy dog", "Couldn’t use this file as a font",
                "Screen refresh rate", "%d Hz", "The selected refresh rate applies throughout TikTok. Higher rates can make scrolling smoother and use more battery.", "Save to a file", "Open a file", "Settings saved", "Copy as text",
                "Save stories", "Press and hold a story or profile highlight to save the video, photos or audio.", "Save profile photos", "Open a profile photo, then press and hold it to save it at full size.",
                "Hide “typing…”", "The person you chat with doesn’t see that you are typing", "Hide “online”", "TikTok doesn’t report that you are using the app, so friends don’t get a green dot. You still see theirs. It may take a few minutes to go away",
                "Time on messages", "Under every chat message, the time it was sent",
                "Stickers from chats", "Hold a sticker in a chat: “Download sticker” joins the menu",
                "Upload in HD", "Your videos are uploaded as with TikTok’s “Upload HD” switched on. TikTok still decides whether a video can be HD and may compress it on its server", "Mark all chats as read", "Press and hold Inbox, then confirm. The people you chat with will see your read receipts.", "Up to 9 photos in a comment", "TikTok’s multi-photo comments. Its server may still refuse them", "No hashtag limit", "Publishing doesn’t stop you at TikTok’s hashtag count. Its server may still cut them", "3× in the speed menu", "TikTok’s own speed menu gets 3×", "Camera extras", "Teleprompter and green screen in TikTok’s camera, where your phone supports them",
                "Hide “Read”", "Chats are read on your phone, but the person doesn’t see it. Hold a message → “Mark as read” to send it later", "Mark as read",
                "Upload bitrate", "TikTok encodes 1080p at about 4 Mbit/s. A higher bitrate gives its server a cleaner video to re-encode for viewers: less blur in motion and fine detail. Past 30 Mbit/s nothing more is kept. Larger files, slower upload",
                "All chats marked read", "Couldn’t mark the chats read", "Read all", "No unread chats",
                "Read all chats?", "You’re about to mark all chats as read (%d). Your contacts will see the read receipts.",
                "%d Mbit/s",
                "Auto streak settings", "Send time", "Auto", "When it fades", "At my time", "Today %s", "As soon as the streak starts to fade", "Friend", "Sent while TikTok is open. If a streak would end before the chosen time, it is renewed an hour before the end.", "The flame or any sticker from your favourites", "Recipients", "Everyone", "Selected: %d", "Who to keep streaks with", "Uncheck the people who should not get streaks automatically.", "Everyone", "Only selected", "No streak chats yet. Open your Inbox in TikTok, then come back here.", "Save",
                "features on",
                "Show usernames in comments", "Shows the @username after the name in comments, so you can tell people with the same name apart",
                "Keep screen brightness", "Keep your current screen brightness when you open the camera, edit or post a video.",
                "Exact date and time", "Show when videos, stories, comments and reposts were published, for example “21 Oct, 14:05”.", "With seconds", "Exact numbers", "Likes, comments, shares, views and profile counts in full: 1,234,567 instead of 1.2M", "Picture in picture", "TikTok’s floating video window: hold a video in For You → “Picture in picture”. Needs the “Display over other apps” permission", "Quality", "Prefer H.264", "Use H.264 when available. It may reduce heat and battery use on older phones.", "On Wi-Fi", "On mobile data", "Automatic", "Best", "Data saver", "Best uses the highest available resolution. Data saver uses the lowest. If TikTok offers only one option, playback quality stays the same.", "Disable HDR", "Play HDR videos at standard brightness and color levels.", "Photos in best quality", "View and save photos at the highest resolution TikTok provides, up to 8 MP. This can use more data.", "Hide root", "TikTok’s own root checks answer “no”, and it no longer runs su, so the root manager doesn’t ask", "No motion tracking", "TikTok stops reading the accelerometer and gyroscope while you watch to guess whether you walk or ride. Camera effects keep their sensors", "No passkey offers", "TikTok stops offering to create a passkey and signs in the usual way",
                "Analytics", "Block third-party trackers", "Limit analytics sent to Google, Firebase, Facebook and AppsFlyer.", "Don’t send TikTok’s analytics", "TikTok's event log (what you tap and how long you watch) is not sent. Sign-in and the feed work as usual, but TikTok no longer knows what you have watched: recommendations get less accurate and videos you've seen come back. \"Hide videos I've seen\" in Feed helps with that",
                "Upload the original (up to 4K)", "A video posted without edits goes up as the file itself, without TikTok’s re-encode; 4K videos can be picked from the gallery. Whether TikTok keeps 2160p is up to its server. The file’s own metadata may go along",
                "Separate region for For You", "Videos come from another country, while the SIM stays in the region above. Applies after restarting TikTok", "Recommendation country", "Choose",
                "“Read” when I reply", "With “Read” hidden, sending a message in a chat still marks that chat as read. Other chats stay hidden; auto streaks don’t count",
                "More", "Version %s, export and import, source code",
                "Bug report", "Includes module logs, crashes, device details and enabled features. Review the report before sharing it on GitHub.", "Report saved", "Report copied",
                "TiktokPatchXposed safe mode: TikTok closed right after starting several times, so the module's features are off for this launch. Save Settings → More → Bug report and attach it to an issue",
                "TiktokPatchXposed is off for this launch: TikTok kept closing at start. Details in the module settings",
                "Hide watched videos", "The module remembers videos you watched for a few seconds and leaves them out of For You when TikTok sends them again. The list stays on your phone, up to 10,000 videos per account",
                "Reset all settings", "Reset all settings?", "Every switch, filter, region and color goes back to its default. Export the settings first to keep a copy.", "Settings reset", "Keep unsent messages", "When someone unsends a chat message, it stays on your phone marked “Unsent”. Only messages your phone already received can be kept", "Unsent", "Disable double-tap likes", "You can still tap the heart to like a video.", "Account creation date", "On profiles, the exact date and time the account was made, under the name. Very old musical.ly accounts don't have one", "Created %s",
                "Hide highlight views", "Authors won't see you among the viewers of their profile highlights",
                "Record LIVE streams", "Tap REC in a LIVE to choose the recording quality or copy the stream link.", "Record this LIVE", "Choose a quality", "Copy stream link", "Best quality, to open in a player like VLC", "No stream found yet. Wait for the LIVE to start playing, then tap REC again", "Recording started. Tap ■ to stop", "LIVE recording saved to %s", "Couldn’t record this LIVE", "Stream link copied",
                "Countries", "Hide countries", "A match on either the video or the creator hides the post. Videos with no known region stay in For You.",
                "Longer comments", "Write longer comments. TikTok can still reject them when you post.", "Hide suggested accounts in Inbox", "The block of people TikTok suggests under your chats",
                "Remove all reposts", "Counting your reposts…", "%d reposts will be taken back. This can't be undone.", "Removed %1$d of %2$d", "You have no reposts", "Stopped: removed %d",
                "Classic emojis", "Turns off TikTok's new emojis in comments, chats and reposts",
                "More offline videos", "TikTok's offline viewing (profile menu → Offline videos) can keep up to 1500 videos. That takes about 5 GB",
                "Main", "All", "Choose", "Color",
                "Folder and file names", "Save to", "Movies, Pictures, Music", "Download", "DCIM (with camera photos)", "For the module’s downloads and LIVE recordings. With DCIM, sounds still go to Music. TikTok’s own saving is not affected.", "Folder", "Inside the place above. Empty means TikTok. Use / for subfolders, for example TikTok/{author} for a folder per author.", "File name", "Empty keeps the usual TikTok_{id}_… names. Placeholders: {author} @username, {name} display name, {id} post ID, {date} and {time} when it was posted (or saved), {type} video, photo or audio, {quality} resolution, {n} number in a set. Files saved together get _01, _02… when {n} is missing.", "Example: %s",
                "Account region", "App language", "Video region", "Caption language", "Tagged place", "Only shown in", "Distance from you", "Comment language", "Tap a line to copy it", "Copied",
                "Flag details", "Turn on Creator’s country, then tap a flag to see the account and video regions, languages and tagged location.", "%d hours", "Number of hours",
                "A/B editor", "View and override TikTok's internal feature flags. Experimental — wrong values can crash TikTok", "Open A/B flags", "%1$d total · %2$d read · %3$d custom", "Search by name or key", "In values", "All", "Changed", "Mod", "Read", "Boolean", "Number", "String", "JSON", "On", "Off", "Use TikTok’s setting", "Server: %s", "Mod", "Custom", "Form", "JSON", "Save", "Reset", "Reset all custom flags", "Reset your changes to all A/B flags? The mod’s values will stay in effect.", "Export all flags (JSON)", "Flags exported", "Copied: %s", "Invalid value: %s", "Loading flags…", "Showing first %d", "Custom A/B flags were paused after three quick crashes", "Apply again", "Copy profile details", "Press and hold a username or profile bio to copy the username, user ID or bio.", "Copy @username", "Copy User ID", "Copy bio", "@username copied", "User ID copied", "Bio copied", "Check for module updates", "Checks GitHub once a day for a newer release of TiktokPatchXposed", "Check for updates", "Checking…", "Update %s available", "Up to date", "Could not check for updates", "Picks",
                "Beta", "Connection lost. The recorded part was saved to %s.",
                "Loading chats…", "Couldn’t save the file. Check the folder and available space.", "Couldn’t open the file picker.", "Couldn’t copy the text. Try saving it to a file.",
                "Enter language codes separated by commas or spaces. Leave this blank to allow translation from any language. TikTok’s own translation settings still apply.", "Unrecognized codes: %s", "Couldn’t load the list of countries. Reopen this page to try again.",
                "Turn on “%s” first", "Choose a region first",
                "Enter language codes", "Couldn’t load the list of languages. Reopen this page to try again.",
                "Review changes", "Will turn on", "Will turn off", "Other changes", "Your settings already match this backup.", "Couldn’t save all changes. Check your settings and try again.", "Paste from clipboard",
                "Add speed", "Normal", "Reset", "Add", "Select at least one speed.", "Already selected",
                "Close", "Selected: %d",
                "Couldn’t restart TikTok. Close it and open it again.",
                "Double tap", "Like", "Comments", "Do nothing", "The heart button still works. If comments are unavailable, the video won’t be liked.",
                "Press and hold", "Speed up, lock the speed or open quick actions.", "More ways to save", "Save comments to Favorites and hold the bookmark for more options.",
                "Media comments", "Voice, Live Photos and camera replies.", "Comment sorting and reactions", "Chat archive",
                "Background playback", "TikTok auto scroll", "Show TikTok’s own auto scroll option in the video menu.", "Date in the feed",
                "Manage account", "Review the count before confirming. This can’t be undone.", "Block repost on hold", "Holding the heart won’t open the repost menu. You can still repost from Share.",
                "A/B flags", "Filters", "You haven’t changed any flags yet", "Results · %s", "Details", "Hide details",
                "Navigation", "Dim the top bar", "Dim the bottom bar", "Hide the Friends tab", "Hide the + button",
                "Pinned", "Pin to top", "Unpin", "Automatic", "On", "Off", "Comments", "Profile and chats", "Camera and uploads", "Startup and other", "Copy key", "Reset %s", "Couldn’t load the full list. Nothing was removed.", "Found %d reposts…", "Account changed. Open this tool again.",
                "Show more",
                "Custom value", "Translate all", "Up to 9 photos", "All options", "New style", "Classic",
                "Language filter", "Checks original captions and on-screen text first, then the description. Videos with no known language stay in For You.",
                "Show details", "Hide details", "For You", "Video languages",
                "SIM region", "Hide videos in other languages", "Hide from feed", "Ads",
                "At launch and in videos", "LIVE streams", "Including the LIVE button", "Photo posts",
                "Only in For You", "People you may know", "From your contacts", "Products and paid videos",
                "Includes ads in search", "Hide AI videos", "Labeled by TikTok or the creator", "Hide watched videos",
                "Set the maximum video age", "Words, creators, countries and counts", "Preferred languages", "Use your feed preferences",
                "Same as TikTok", "Separate feed region", "Choose independently of the SIM", "In search, Following and chats",
                "For the next videos", "Speed and quick actions", "Feed region",
                "Links in bios", "Press and hold a profile bio to copy it or open a link in your browser.", "Open %s", "No browser available.",
                "Speed while holding", "Hold the edge of a video to change speed. Release to go back. Swiping up to lock still uses TikTok’s speed.",
                "Undo last import", "Changes made after importing will stay. Undo is available until you close mod settings.", "Import undone", "There are no imported changes left to undo.",
                "About this video", "Press and hold the date in the feed to see video details and stats.", "Published", "Duration", "Resolution", "Views", "Likes", "Comments", "Shares", "Saves",
                "Comment text and links", "Press and hold a comment to select text or open a link.", "Links in messages", "Press and hold a message to choose a link to open.", "Select text", "Text and links", "Copy text",
                "Full size · original order", "Select all", "Deselect all", "Download (%d)", "Photo %1$d of %2$d", "Preview unavailable",
                "Pre-launch network guard", "Warn on cold start if VPN is inactive, domestic DNS leaks, or region is restricted.",
                "Hide Wi-Fi info", "Sanitize SSID/BSSID/MAC and return empty nearby Wi-Fi scan results.",
                "Unmetered network", "Report active network as unmetered to avoid cellular heuristics and quality limits.",
                "Isolate Chinese IMEs", "Hide common Chinese input method packages from TikTok's IME list.",
                "Virtual GPS (with drift)", "Provide target region city coordinates with 5m micro-drift and hide mock flags.",
                "Custom Android ID seed", "Leave empty to use a random persisted ID. Current: %s",
                "Reset Android ID", "Android ID reset: %s"
        };
    }

    private static String[] stringsZh() {
        return new String[]{
                "TiktokPatchXposed", "模组设置", "推荐内容", "屏蔽广告", "推荐流、启动时和其他视频列表中的广告", "隐藏直播", "隐藏推荐页中的直播和 LIVE 按钮。",
                "隐藏图文帖子", "仅在推荐页生效。如果整页都是图文，则保留一条。", "清空搜索",
                "隐藏“你可能认识的人”", "根据你的通讯录推荐的视频",
                "所有视频都可拖动进度", "即使短视频没有显示进度条，也可以沿视频底部左右滑动来快进或后退。", "评论与个人主页", "带评论转发", "转发视频时附上你自己的评论", "新版主页布局", "个人主页左对齐并显示横幅。如果新关注的账号从关注列表中消失，请关闭此选项并重启 TikTok。", "TikTok 隐藏功能",
                "长按加速、评论加入收藏、语音评论等", "下载与链接", "无水印下载", "下载任意视频", "即使作者关闭了下载", "允许截图", "任何地方都可以截图和录屏", "干净链接", "去掉复制链接里的跟踪参数",
                "地区", "地区", "TikTok 会看到所选国家的 SIM 卡。可以解锁你所在地无法观看的内容；你账号的地区可能不变。", "关闭", "搜索", "火花", "自动续火花", "TikTok 打开时，自动维持私聊中已有的火花",
                "版本", "源代码", "重启 TikTok 以应用更改", "重启", "关闭", "返回", "自动续火花", "自动火花未发送", "TikTok 没有接受自动发送的火花。请查看聊天；如果反复出现，请暂时关闭自动续火花。",
                "推荐语言", "向 TikTok 请求在推荐流中所选语言的视频。默认使用应用语言。", "隐身模式", "隐藏快拍浏览记录", "作者不会在快拍观看者中看到你", "隐藏主页访问记录", "即使开启了 TikTok 的主页访客记录，你也不会出现在别人的访客列表中",
                "隐藏我关注的人的视频观看记录", "即使开启了 TikTok 的观看记录，他们也看不到你看过他们的哪些视频", "只看新视频", "隐藏早于所选时间的推荐视频", "视频发布时间范围", "1 周", "1 个月",
                "3 个月", "6 个月", "1 年", "2 年", "自定义", "%d 天", "天数", "模块正在运行", "已开启 %1$d / %2$d", "未找到", "打造你自己的 TikTok，一切触手可及", "查找设置",
                "隐藏付费和带货视频", "付费内容、卖货视频以及搜索中的广告", "隐藏 AI 视频", "被创作者或 TikTok 标注为“AI 生成”的视频", "自定义过滤", "按关键词、作者、点赞数和播放量隐藏推荐",
                "设置过滤", "关键词和话题", "用逗号分隔：天气, #广告", "作者", "用逗号分隔：用户名", "最低要求", "点赞至少", "播放至少", "留空或填 0 表示不限制。过滤只作用于推荐。", "播放", "保持“清屏”",
                "滑到下一个视频时清屏状态保持不变", "从上次的位置继续", "滑回某个视频时从刚才的位置继续，而不是从头播放", "记住倍速", "选好的倍速在后面的视频中保持不变", "菜单中的倍速", "TikTok 默认",
                "请输入 %1$s 到 %2$s 之间的速度。", "只复制评论文字", "复制评论时不带作者名字", "在浏览器中打开链接", "主页和快拍中的网站链接用你的浏览器打开",
                "界面", "隐藏收件箱中的快拍", "聊天列表上方那一排快拍", "自定义主题色", "替换按钮、角标和高亮中的 TikTok 红色", "颜色", "自定义（HEX）", "重启 TikTok 后生效。部分图片和动画仍保留 TikTok 的颜色。",
                "防烧屏", "适用于 OLED 屏幕：视频上的按钮和文字每分钟轻微移动，不触摸屏幕时还会变暗", "界面不透明度", "视频上的按钮、作者和文案。立即生效。", "作者所在国家", "在视频日期旁、主页名字旁和评论者名字旁显示国旗。这是 TikTok 给账号分配的地区，不一定是本人所在地",
                "功能状态", "正常", "此 TikTok 版本中未找到", "启动时未发现错误", "不可用：%d", "找不到的功能会直接跳过。如果有功能缺失，请在 issues 中反馈并附上 TikTok 版本。",
                "导出设置", "导入设置", "设置已复制", "在此粘贴导出的设置", "应用", "设置已导入", "这不是导出的设置", "免强制登录", "没有账号时，TikTok 不会用登录界面挡住应用", "自动翻译评论",
                "TikTok 会自动翻译评论。你可以选择哪些语言保留原文。", "不翻译", "语言代码，例如 en, uk", "隐藏元素", "右侧按钮", "头像、点赞、评论、收藏、分享。", "音乐唱片", "作者和文案",
                "立即作用于 TikTok 绘制按钮的视频。", "选择画质", "下载视频时可以选择画质，也可以只保存音频。", "保存图文中的照片", "可保存全部或部分原尺寸照片，也可以使用 TikTok 自带的照片选择器。", "下载画质",
                "仅声音", "正在下载…", "已保存到", "下载失败，请重试。", "已保存 %d / %d 张照片", "下载繁忙，请重试。", "最佳", "自动连播", "在搜索结果、关注页和聊天中自动播放下一个视频。在个人主页和喜欢的视频中，长按视频即可单独开启此功能。",
                "全部照片", "%d 张照片，原尺寸", "照片", "TikTok 原方式", "按 TikTok 自己的方式保存", "保存照片", "选择照片", "TikTok 的照片选择器", "自动连播", "评论中的贴纸和照片",
                "长按评论即可保存其中的贴纸、GIF 或照片", "下载贴纸", "下载照片", "下载 %d 张照片", "发送内容", "火花", "贴纸", "收藏的贴纸", "正在加载收藏的贴纸…", "还没有收藏的贴纸。在聊天中长按贴纸即可添加到收藏。",
                "请在 TikTok 内打开此设置以查看你的贴纸。", "贴纸会像 TikTok 贴纸面板那样发送。如果它不再在收藏中，则改为发送火花。", "TikTok Tako 按钮", "头像上方圆形的 AI 助手按钮",
                "按钮变暗", "关闭时按钮只会轻微移动，不会变暗", "AMOLED 主题", "纯黑代替深灰，并自动开启 TikTok 深色主题。重启 TikTok 后生效", "屏蔽位置", "TikTok 看到定位已关闭，无法从 GPS 或网络获取坐标",
                "隐藏 VPN", "TikTok 看不到连接经过 VPN", "随机设备 ID", "TikTok 获取随机的 Android ID 而不是真实的。重启 TikTok 后生效，可能需要重新登录",
                "隐私", "实验功能", "从推荐中移除", "过滤", "播放控制", "屏幕显示", "颜色和字体", "主页和收件箱", "视频和照片", "链接和截图", "保持隐身", "设备", "预览", "静音视频的声音", "播放 TikTok 因版权关闭的声音（如果视频里仍有）",
                "转发自己的视频", "在你的视频上显示“转发”；TikTok 的其他转发规则仍然有效", "字体", "TikTok 默认", "系统字体", "从文件", "选择 .ttf 或 .otf 文件", "更换",
                "敏捷的棕色狐狸跳过了懒狗", "无法将此文件用作字体", "屏幕刷新率", "%d Hz", "TikTok 会把屏幕降到视频的帧率（常为 30 fps），滑动就不那么流畅。所选刷新率在整个 TikTok 中保持并立即生效。刷新率越高越耗电。",
                "保存到文件", "打开文件", "设置已保存", "复制为文本", "保存快拍", "长按快拍或主页精选即可保存视频、照片或声音", "保存头像", "打开别人的头像并长按，即可保存原尺寸图片", "隐藏“正在输入…”",
                "聊天对象看不到你正在输入", "隐藏“在线”", "TikTok 不再报告你正在使用应用，好友看不到你的绿点。你仍能看到他们的。可能需要几分钟才会消失", "消息时间", "在每条聊天消息下显示发送时间",
                "聊天中的贴纸", "在聊天中长按贴纸：菜单中会出现“下载贴纸”", "高清上传", "上传视频时相当于开启了 TikTok 的“高清上传”。是否能高清仍由 TikTok 决定，服务器也可能再次压缩",
                "聊天“全部已读”", "长按收件箱标签即可将所有聊天标为已读，你和对方都会看到；TikTok 会先确认", "评论最多 9 张照片", "TikTok 的多图评论。服务器仍可能拒绝", "不限话题数量",
                "发布时不再受 TikTok 话题数量限制。服务器仍可能截掉多余的话题", "倍速菜单中的 3×", "TikTok 自带的倍速菜单增加 3×", "相机额外功能", "TikTok 相机中的提词器和绿幕（需手机支持）",
                "隐藏“已读”", "聊天在你的手机上已读，但对方看不到。长按消息 →“标为已读”可稍后发送", "标为已读", "上传码率", "TikTok 以约 4 Mbit/s 编码 1080p。更高的码率能让服务器拿到更干净的视频再转码给观众：运动和细节更少模糊。超过 30 Mbit/s 不会再保留更多。文件更大，上传更慢",
                "所有聊天已标为已读", "无法将聊天标为已读", "全部已读", "没有未读聊天", "将所有聊天标为已读？", "所有聊天（%d 个）都将标为已读，对方会看到已读状态。", "%d Mbit/s", "自动续火花设置",
                "发送时间", "自动", "快熄灭时", "自定时间", "今天 %s", "火花一开始熄灭就发送", "好友", "在 TikTok 打开时发送。如果火花会在所选时间之前结束，会在结束前一小时续上。", "火花或收藏中的任意贴纸",
                "接收人", "所有人", "已选：%d", "和谁保持火花", "取消勾选不需要自动发送火花的人。", "所有人", "仅所选", "还没有有火花的聊天。先在 TikTok 中打开收件箱，再回到这里。", "保存",
                "项功能已开启",
                "评论者的 @用户名", "在评论中的名字后显示 @用户名，方便区分同名的人",
                "保持屏幕亮度", "TikTok 会在相机、编辑和发布时调高亮度；保持你自己设置的亮度",
                "精确日期和时间", "视频和快拍、评论和转发中显示“10月21日 14:05”，而不是“2天前”", "显示秒", "精确数字", "点赞、评论、分享、播放量和主页数据显示完整数字：1,234,567 而不是 123.5万", "画中画", "TikTok 的悬浮视频窗口：在“推荐”中长按视频 →“画中画”。需要“显示在其他应用上层”权限", "画质", "优先使用 H.264", "优先播放 H.264 版本（如有），有助于减少旧手机的发热和耗电。", "Wi-Fi 下", "移动数据下", "自动", "最佳", "省流量", "“最佳”使用可用的最高分辨率，“省流量”使用最低分辨率。如果只有一种分辨率，画质将保持不变。", "关闭 HDR", "HDR 视频以普通色彩和亮度播放，屏幕不会突然变亮", "照片最佳画质", "图文作品显示 TikTok 服务器上最大的版本（最高 800 万像素），保存时也是。消耗更多流量", "隐藏 root", "TikTok 自己的 root 检测回答“否”，也不再运行 su，root 管理器不会弹出询问", "关闭动作识别", "TikTok 不再在观看时读取加速度计和陀螺仪来猜测你在走路还是乘车。相机特效照常使用传感器", "不提示通行密钥", "TikTok 不再提示创建通行密钥，按常规方式登录",
                "数据分析", "屏蔽第三方追踪", "Google/Firebase、Facebook 和 AppsFlyer 不再收集任何数据。安全：推荐流、登录和推荐不受影响", "不发送 TikTok 分析数据", "不发送 TikTok 的事件日志（你点了什么、看了多久）。登录和推荐流照常，但 TikTok 不再知道你看过什么：推荐会变得不准，视频会重复出现。“推荐”中的“隐藏已看过的视频”可以解决重复",
                "上传原文件（最高 4K）", "未编辑的视频直接上传原文件，不经 TikTok 重新编码；可以从相册选择 4K 视频。是否保留 2160p 由 TikTok 服务器决定。文件自带的元数据可能会一并上传",
                "自定义推荐地区", "视频来自另一个国家，SIM 卡仍在上方选择的地区。重启 TikTok 后生效", "推荐国家", "选择",
                "回复时显示“已读”", "隐藏“已读”时，在聊天中发送消息仍会将该聊天标为已读。其他聊天保持隐藏；自动火花不算在内",
                "更多", "版本 %s，导出和导入，源代码",
                "错误报告", "模块日志、崩溃、设备和已开启的功能。附在 issue 中；不含账号数据", "报告已保存", "报告已复制",
                "TiktokPatchXposed 安全模式：TikTok 多次在启动后立即关闭，因此本次启动关闭了模块功能。请保存“更多 → 错误报告”并附在 issue 中",
                "TiktokPatchXposed 本次启动已关闭：TikTok 启动时反复关闭。详情见模块设置",
                "隐藏已看过的视频", "模块会记住你看过几秒的视频，TikTok 再次推送时从“为你推荐”中移除。列表只保存在手机上，每个账号最多 10000 个视频",
                "重置所有设置", "重置所有设置？", "所有开关、过滤、地区和颜色都将恢复默认。如需保留副本，请先导出设置。", "设置已重置", "保留撤回的消息", "对方在聊天中撤回消息后，消息仍留在你的手机上，并标为“已撤回”。只能保留已经收到的消息", "已撤回", "双击不点赞", "仍可点按爱心给视频点赞。", "账号创建日期", "在主页名字下方显示账号创建的确切日期和时间。很早的 musical.ly 账号没有此信息", "创建于 %s",
                "隐藏主页精选浏览记录", "作者不会在主页精选的观看者中看到你",
                "录制直播", "直播间里的 REC 按钮按所选画质把直播录制到 Movies/TikTok（MP4），或复制直播流链接", "录制这场直播", "选择画质", "复制直播流链接", "最佳画质，可在 VLC 等播放器中打开", "尚未找到直播流。请等直播开始播放后再点 REC", "已开始录制。点 ■ 停止", "直播录像已保存到 %s", "无法录制这场直播", "已复制直播流链接",
                "国家/地区", "隐藏国家/地区", "视频或创作者的地区符合任一项即可隐藏。若两者的地区均未知，视频将保留在「推荐」中。",
                "取消评论长度限制", "可以写超过 TikTok 限制的评论。TikTok 服务器仍可能拒绝过长的评论", "隐藏收件箱中的推荐用户", "TikTok 在聊天下方推荐的用户区块",
                "移除所有转发", "正在统计你的转发…", "将移除 %d 条转发。此操作无法撤销。", "已移除 %1$d / %2$d", "你没有转发", "已停止：移除了 %d 条",
                "经典表情", "关闭 TikTok 在评论、聊天和转发中的新表情",
                "更多离线视频", "TikTok 离线观看（个人主页菜单 → 离线视频）最多保留 1500 个视频，约占 5 GB",
                "常用", "全部", "选择", "颜色",
                "保存位置和文件名", "保存到", "Movies、Pictures、Music", "Download", "DCIM（与相机照片放在一起）", "用于模块的下载和直播录制。选择 DCIM 时，音频仍保存到 Music。TikTok 自带的保存不受影响。", "文件夹", "位于上方所选位置内。留空即 TikTok。用 / 表示子文件夹，例如 TikTok/{author} 可为每位作者单独建文件夹。", "文件名", "留空则保持原来的 TikTok_{id}_… 命名。占位符：{author} @用户名，{name} 昵称，{id} 作品 ID，{date} 和 {time} 发布（或保存）时间，{type} video、photo 或 audio，{quality} 分辨率，{n} 组内序号。没有 {n} 时，一起保存的文件会加上 _01、_02…", "示例：%s",
                "账号地区", "应用语言", "视频地区", "描述语言", "标记的地点", "仅在以下地区显示", "与你的距离", "评论语言", "点按某一行即可复制", "已复制",
                "国旗详情", "点按作者的国旗，查看账号和视频地区、语言及标记的地点。需开启“作者所在国家”", "%d 小时", "小时数",
                "A/B 开关编辑器", "查看并覆盖 TikTok 内部实验开关。实验性功能 — 错误的值可能导致闪退", "打开 A/B 开关", "共 %1$d · 已读 %2$d · 自定义 %3$d", "名称或键名", "搜索值", "全部", "已修改", "模块", "已读", "布尔", "数字", "文本", "JSON", "开启", "关闭", "跟随 TikTok", "服务器: %s", "模块", "自定义", "表单", "JSON", "保存", "重置", "重置全部自定义开关", "要重置你对所有 A/B 开关的修改吗？模组提供的值将会保留。", "导出全部开关 (JSON)", "已导出开关", "已复制: %s", "无效的值: %s", "正在加载开关…", "仅显示前 %d 项", "连续三次快速闪退后，已暂停自定义 A/B 开关", "重新应用", "复制个人主页信息", "长按主页的 @用户名 或简介以复制 @用户名、用户 ID 或简介", "复制 @用户名", "复制用户 ID", "复制简介", "已复制 @用户名", "已复制用户 ID", "已复制简介", "检查模块更新", "每天检查一次 GitHub 上是否有新版 Roamer", "检查更新", "正在检查…", "发现新版本 %s", "已是最新版本", "检查更新失败", "精选",
                "测试版", "连接已中断，已录制的部分已保存到 %s。",
                "正在加载聊天…", "无法保存文件。请检查文件夹和可用空间。", "无法打开文件选择器。", "无法复制文本，请尝试保存为文件。",
                "用逗号或空格分隔语言代码。留空即可翻译所有语言的评论。TikTok 自身的翻译设置仍然有效。", "无法识别的代码：%s", "无法加载国家或地区列表，请重新打开此页面。",
                "请先开启“%s”", "请先选择地区",
                "输入语言代码", "无法加载语言列表，请重新打开此页面。",
                "查看更改", "将开启", "将关闭", "其他更改", "当前设置与此备份一致。", "部分更改未能保存，请检查设置后重试。", "从剪贴板粘贴",
                "添加倍速", "正常", "重置", "添加", "请至少选择一种速度。", "已选择",
                "关闭", "已选：%d",
                "无法重启 TikTok。请关闭应用后重新打开。",
                "双击视频", "点赞", "打开评论", "无操作", "爱心按钮仍可正常使用。如果评论不可用，双击也不会点赞。",
                "长按手势", "加速播放、锁定速度或打开快捷操作。", "收藏选项", "收藏评论，或长按收藏按钮查看更多选项。",
                "多媒体评论", "支持语音消息、实况照片和拍摄回复。", "评论排序和互动", "聊天归档",
                "后台播放", "TikTok 自动滚动", "在视频菜单中显示 TikTok 自带的自动滚动选项。", "在动态中显示发布日期",
                "账号管理", "确认前会先显示转发数量。删除后无法撤销。", "禁止长按转发", "长按爱心不会打开转发菜单。仍可通过“分享”转发。",
                "A/B 开关", "筛选", "你还没有修改任何开关", "搜索结果 · %s", "查看更多", "收起详情",
                "导航", "调暗顶部栏", "调暗底部栏", "隐藏“朋友”标签页", "隐藏“+”按钮",
                "已置顶", "置顶", "取消置顶", "自动", "开", "关", "评论", "个人主页和聊天", "相机和发布", "启动及其他", "复制键名", "重置“%s”", "未能加载完整列表。未移除任何转发。", "已找到 %d 条转发…", "账号已切换，请重新打开此页面。",
                "显示更多",
                "自定义值", "全部翻译", "最多 9 张照片", "所有选项", "新版样式", "经典",
                "语言筛选", "先检查原始字幕和画面文字，再检查视频描述。无法识别语言的视频会保留在「推荐」中。",
                "显示详细说明", "精简说明", "推荐", "视频语言",
                "SIM 卡地区", "隐藏其他语言的视频", "在动态中隐藏", "广告",
                "启动时和视频中的广告", "直播", "同时隐藏直播按钮", "图文作品",
                "仅限「推荐」", "可能认识的人的视频", "来自手机通讯录", "商品和付费视频",
                "包括搜索中的广告", "隐藏 AI 视频", "以创作者或 TikTok 的标记为准", "隐藏看过的视频",
                "设置视频发布时长上限", "关键词、创作者、地区和数据", "推荐语言", "使用在推荐流中选择的语言",
                "跟随 TikTok", "单独设置推荐地区", "与 SIM 卡地区分开设置", "在搜索、关注和聊天中",
                "用于后续视频", "加速和快捷操作", "推荐地区",
                "个人简介中的链接", "长按个人简介可复制内容，或在浏览器中打开链接。", "打开 %s", "无法打开浏览器。",
                "长按时的播放速度", "长按视频边缘可加速，松开后恢复之前的速度。上滑锁定仍使用 TikTok 的默认速度。",
                "撤销上次导入", "保留导入后手动修改的设置。关闭模组设置后将无法撤销。", "已撤销导入", "没有可撤销的导入更改。",
                "视频详情", "长按信息流中的日期即可查看视频详情和统计数据。", "发布日期", "时长", "分辨率", "播放量", "点赞", "评论", "分享", "收藏",
                "评论文字和链接", "长按评论可选择文字或打开链接。", "消息中的链接", "长按消息即可选择要打开的链接。", "选择文字", "文字和链接", "复制文字",
                "原尺寸，按原顺序排列", "全选", "取消全选", "下载（%d）", "第 %1$d 张，共 %2$d 张", "无法预览",
                "冷启动断网熔断守卫", "启动时若未开 VPN、检测到国内 DNS 或地区受限，则弹窗拦截避免直连暴露。",
                "隐藏 Wi-Fi 信息", "净化当前 SSID / BSSID / MAC，并清空附近热点扫描结果以防反查位置。",
                "伪装非计费网络", "将当前网络标记为非计费（Wi-Fi 级别），减少蜂窝网络限流与降画质。",
                "输入法列表隔离", "从 TikTok 读取的输入法列表中隐藏搜狗/百度/微信等常见中文输入法。",
                "虚拟 GPS 坐标（含微漂移）", "向 TikTok 提供目标国家城市坐标（每 3 秒 ±5 米微漂移）并隐藏模拟定位标记。",
                "自定义 Android ID 种子", "留空则使用随机生成的持久 ID。当前值：%s",
                "一键重置 Android ID", "已重置 Android ID：%s"
        };
    }

    private static final class English {
        static final String[] VALUES = stringsEn();
    }

    private static String[] load(String language) {
        switch (language) {
            case "en": return English.VALUES;
            case "zh": return stringsZh();
            default: return stringsZh();
        }
    }

    private static volatile String[] current = stringsZh();
    private static volatile Locale appLocale = Locale.SIMPLIFIED_CHINESE;
    private static String selected = "zh";

    private I18n() { }

    static synchronized void use(Locale locale) {
        // Always keep the embedded TikTok patch UI in Simplified Chinese even when TikTok's
        // own locale is spoofed to another region (e.g. en-US / ja-JP).
        appLocale = Locale.SIMPLIFIED_CHINESE;
        if ("zh".equals(selected) && current != null) return;
        current = stringsZh();
        selected = "zh";
    }

    /** Preserve regional clock and number formats even if two locales share a translation. */
    static Locale locale() {
        Locale value = appLocale;
        return value == null ? Locale.getDefault() : value;
    }

    /** Spell out units in the language of the labels, even when the host uses a fallback. */
    static Locale labelLocale() {
        if (current == null) return Locale.ENGLISH;
        Locale value = locale();
        String code = value.getLanguage();
        if ("be".equals(code) || "kk".equals(code)) return Locale.forLanguageTag("ru");
        return value;
    }

    static String get(S key) {
        String[] table = current;
        int index = key.ordinal();
        return table != null && index < table.length ? table[index] : English.VALUES[index];
    }

    /** Test-only enumeration. No map of languages is constructed on the device. */
    static Map<String, String[]> tables() {
        Map<String, String[]> all = new HashMap<>();
        for (String code : new String[]{"en", "zh"}) {
            all.put(code, load(code));
        }
        return all;
    }
}
