package com.eigenlux.roamer.core

import com.eigenlux.roamer.feed.CommentTranslatePolicy
import java.util.Collections

/** Languages of the original post, independent of any SIM, uploader or viewer country. */
class FeedLanguages private constructor(
    private val raw: String,
    private val appLanguage: String,
) {
    enum class Match { ALLOWED, OTHER, UNKNOWN }

    @JvmField
    val codes: Set<String>

    @JvmField
    val csv: String

    init {
        val chosen = CommentTranslatePolicy.exclusions(raw)
        val fallback = language(appLanguage)
        codes = if (chosen.isNotEmpty() || fallback.isEmpty()) chosen else Collections.singleton(fallback)
        csv = codes.joinToString(",")
    }

    /** The host may edit a returned list. Never share the preference or a cached mutable list. */
    fun requestList(): List<String> = ArrayList(codes)

    private fun classify(value: Any?): Match {
        val code = language(value)
        return if (code.isEmpty()) Match.UNKNOWN else if (codes.contains(code)) Match.ALLOWED else Match.OTHER
    }

    private fun originalCaptions(post: Any?): Match {
        var video = read(post, "getOriginalVideo", "_video")
        if (video == null && read(post, "getIsPlayingTranslatedVideo", "isPlayingTranslatedVideo") != true) {
            video = read(post, "getVideo", "video")
        }
        val model = read(video, "getCaptionModel", "captionModel") ?: return Match.UNKNOWN
        val original = read(model, "getOriginalCaptionLanguage", "originalCaptionLanguage")
        var result = classify(if (original is String) original else read(original, "getLanguageCode", "languageCode"))
        if (result == Match.ALLOWED) return result
        val tracks = read(model, "getCaptionList", "captionList")
        if (tracks !is List<*>) return result
        var remaining = 32
        for (track in tracks) {
            if (--remaining < 0) break
            if (read(track, "isOriginalCaption", "isOriginalCaption") != true ||
                read(track, "isRealtimeTranslated", "isRealtimeTranslated") == true
            ) {
                continue
            }
            val match = classify(read(track, "getLanguageCode", "languageCode"))
            if (match == Match.ALLOWED) return match
            if (match == Match.OTHER) result = match
        }
        return result
    }

    fun match(post: Any?): Match {
        if (post == null || codes.isEmpty()) return Match.UNKNOWN
        val captions = originalCaptions(post)
        if (captions == Match.ALLOWED) return captions
        val sticker = classify(read(post, "getTextStickerMajorityLang", "textStickerMajorityLang"))
        if (sticker == Match.ALLOWED) return sticker
        val title = classify(read(post, "getPhotoTitleLanguageCode", "photoTitleLanguageCode"))
        if (title == Match.ALLOWED) return title
        if (captions == Match.OTHER || sticker == Match.OTHER || title == Match.OTHER) return Match.OTHER
        val description = classify(read(post, "getDescLanguage", "descLanguage"))
        if (description == Match.UNKNOWN) return description
        val text = read(post, "getDesc", "desc")
        if (text !is String || !hasWords(text)) return Match.UNKNOWN
        return description
    }

    companion object {
        @Volatile
        private var cached: FeedLanguages? = null

        @JvmStatic
        fun forSelection(raw: String?, appLanguage: String?): FeedLanguages {
            val r = raw.orEmpty()
            val lang = appLanguage.orEmpty()
            var value = cached
            if (value == null || value.raw != r || value.appLanguage != lang) {
                value = FeedLanguages(r, lang)
                cached = value
            }
            return value
        }

        @JvmStatic
        fun active(): FeedLanguages? {
            if (!Prefs.on(Prefs.FILTER_LANGUAGE)) return null
            val choice = forSelection(Prefs.text(Prefs.FEED_LANGUAGES), I18n.locale().language)
            return if (choice.codes.isEmpty()) null else choice
        }

        @JvmStatic
        fun normalize(text: String?): String? {
            if (text == null || text.length > 4096) return null
            if (text.trim().isEmpty()) return ""
            val codes = LinkedHashSet<String>()
            for (token in text.split(",")) {
                val code = language(token)
                if (code.isEmpty()) return null
                codes.add(code)
            }
            return codes.joinToString(",")
        }

        private fun language(value: Any?): String {
            if (value !is String) return ""
            if (value.length > 63 || value.equals("und", true) || value.equals("zxx", true) || value.equals("mul", true)) {
                return ""
            }
            return CommentTranslatePolicy.language(value)
        }

        private fun read(target: Any?, getter: String, field: String): Any? {
            if (target == null) return null
            return Reflect.call(target, getter) ?: Reflect.get(target, field)
        }

        @JvmStatic
        fun hasWords(text: String): Boolean {
            val end = minOf(512, text.length)
            var skip = false
            var letters = 0
            for (i in 0 until end) {
                val c = text[i]
                when {
                    c.isWhitespace() || Character.isSpaceChar(c) -> skip = false
                    c == '#' || c == '@' || c == '＃' || c == '＠' -> skip = true
                    !skip -> {
                        if (text.regionMatches(i, "http://", 0, 7, true) ||
                            text.regionMatches(i, "https://", 0, 8, true) ||
                            text.regionMatches(i, "www.", 0, 4, true)
                        ) {
                            skip = true
                        } else if (c.isLetter() && ++letters >= 2) {
                            return true
                        }
                    }
                }
            }
            return false
        }
    }
}
