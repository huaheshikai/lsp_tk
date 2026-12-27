package com.eigenlux.roamer.core

import com.eigenlux.roamer.core.I18n.S
import java.text.Normalizer
import java.util.Locale

/** Search index for one settings screen. Build it once with the current app language. */
class SettingsSearch(key: String, vararg labels: String?) {
    private val text: String

    init {
        val all = StringBuilder(aliases(key))
        for (label in labels) {
            if (label != null) all.append(' ').append(label)
        }
        text = normalize(all.toString())
    }

    fun matches(terms: Array<String>): Boolean {
        for (term in terms) if (!text.contains(term)) return false
        return terms.isNotEmpty()
    }

    companion object {
        private val EMPTY = emptyArray<String>()
        private val NONE = emptyArray<S>()

        private fun normalize(value: String): String {
            val lower = Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFC)
            val out = StringBuilder(lower.length)
            var separator = false
            var i = 0
            while (i < lower.length) {
                val c = lower.codePointAt(i)
                i += Character.charCount(c)
                if (Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                    c == 0x640 || c == '\''.code || c == '’'.code || c == 'ʼ'.code
                ) {
                    continue
                }
                if (!Character.isLetterOrDigit(c)) {
                    separator = out.isNotEmpty()
                    continue
                }
                if (separator) out.append(' ')
                separator = false
                when {
                    c == 'ß'.code -> out.append("ss")
                    c == 'œ'.code -> out.append("oe")
                    c == 'æ'.code -> out.append("ae")
                    Character.isDigit(c) -> out.append(Character.digit(c, 10))
                    else -> out.appendCodePoint(fold(c))
                }
            }
            return out.toString()
        }

        private fun fold(c: Int): Int = when (c) {
            'ё'.code -> 'е'.code
            'á'.code, 'à'.code, 'â'.code, 'ä'.code, 'ã'.code, 'ą'.code -> 'a'.code
            'ć'.code, 'ç'.code -> 'c'.code
            'é'.code, 'è'.code, 'ê'.code, 'ë'.code, 'ę'.code -> 'e'.code
            'ğ'.code -> 'g'.code
            'ı'.code, 'í'.code, 'ì'.code, 'î'.code, 'ï'.code -> 'i'.code
            'ł'.code -> 'l'.code
            'ń'.code, 'ñ'.code -> 'n'.code
            'ó'.code, 'ò'.code, 'ô'.code, 'ö'.code, 'õ'.code -> 'o'.code
            'ş'.code, 'ś'.code -> 's'.code
            'ú'.code, 'ù'.code, 'û'.code, 'ü'.code -> 'u'.code
            'ź'.code, 'ż'.code -> 'z'.code
            'أ'.code, 'إ'.code, 'آ'.code -> 'ا'.code
            else -> c
        }

        @JvmStatic
        fun terms(query: String?): Array<String> {
            val normalized = normalize(query.orEmpty().replace("+", " plus ").replace("＋", " plus "))
            return if (normalized.isEmpty()) EMPTY else normalized.split(" ").toTypedArray()
        }

        @JvmStatic
        fun related(key: String): Array<S> = when (key) {
            Prefs.EXACT_TIME -> arrayOf(S.EXACT_TIME_SECONDS)
            Prefs.REMEMBER_SPEED -> arrayOf(S.SPEEDS)
            Prefs.EXTRA_GESTURES -> arrayOf(S.HOLD_SPEED)
            Prefs.AMOLED -> arrayOf(S.FONT)
            Prefs.ACCENT -> arrayOf(S.ACCENT_PICK)
            Prefs.BURN_IN -> arrayOf(S.BURN_IN_DIM, S.HIDE_PARTS, S.REFRESH_RATE, S.OVERLAY_OPACITY)
            Prefs.QUALITY_PICKER -> arrayOf(S.DL_PLACE)
            Prefs.CUSTOM_FILTER -> arrayOf(S.FILTER_SETUP)
            Prefs.FILTER_LANGUAGE -> arrayOf(S.FEED_LANGUAGES)
            Prefs.OLD_VIDEOS -> arrayOf(S.OLD_AGE)
            Prefs.HD_UPLOAD -> arrayOf(S.HD_BITRATE)
            Prefs.PREFER_H264 -> arrayOf(S.QUALITY_WIFI, S.QUALITY_MOBILE)
            Prefs.AB_LAB -> arrayOf(S.AB_LAB_OPEN)
            Prefs.AUTO_TRANSLATE -> arrayOf(S.TRANSLATE_EXCLUDE)
            Prefs.FEED_REGION_OWN -> arrayOf(S.FEED_REGION)
            Prefs.AUTO_STREAK -> arrayOf(S.STREAK_TIME, S.STREAK_SEND, S.STREAK_RECIPIENTS)
            else -> NONE
        }

        @JvmStatic
        fun prerequisite(title: S): S? = when (title) {
            S.REGION_LANGUAGE, S.FEED_REGION_OWN, S.FEED_REGION -> {
                if (Prefs.region().isEmpty()) S.REGION
                else if (title == S.FEED_REGION && !Prefs.on(Prefs.FEED_REGION_OWN)) S.FEED_REGION_OWN
                else null
            }
            S.EXACT_TIME_SECONDS -> if (Prefs.on(Prefs.EXACT_TIME)) null else S.EXACT_TIME
            S.ACCENT_PICK -> if (Prefs.on(Prefs.ACCENT)) null else S.ACCENT
            S.BURN_IN_DIM -> if (Prefs.on(Prefs.BURN_IN)) null else S.BURN_IN
            S.FILTER_SETUP -> if (Prefs.on(Prefs.CUSTOM_FILTER)) null else S.CUSTOM_FILTER
            S.FEED_LANGUAGES -> if (Prefs.on(Prefs.FILTER_LANGUAGE)) null else S.FILTER_LANGUAGE
            S.OLD_AGE -> if (Prefs.on(Prefs.OLD_VIDEOS)) null else S.OLD_VIDEOS
            S.HD_BITRATE -> if (Prefs.on(Prefs.HD_UPLOAD)) null else S.HD_UPLOAD
            S.HOLD_SPEED -> if (Prefs.on(Prefs.EXTRA_GESTURES)) null else S.EXTRA_GESTURES
            S.AB_LAB_OPEN -> if (Prefs.on(Prefs.AB_LAB)) null else S.AB_LAB
            S.TRANSLATE_EXCLUDE -> if (Prefs.on(Prefs.AUTO_TRANSLATE)) null else S.AUTO_TRANSLATE
            S.STREAK_TIME, S.STREAK_SEND, S.STREAK_RECIPIENTS -> if (Prefs.on(Prefs.AUTO_STREAK)) null else S.AUTO_STREAK
            else -> null
        }

        @JvmStatic
        fun prerequisiteHint(parent: S?): String {
            if (parent == null) return ""
            if (parent == S.REGION) return I18n.get(S.SEARCH_REGION_FIRST)
            return String.format(I18n.locale(), I18n.get(S.SEARCH_ENABLE_FIRST), I18n.get(parent))
        }

        @JvmStatic
        fun extra(title: S, section: S): SettingsSearch {
            val words = when (title) {
                S.FONT -> "шрифт шрифты начертание font typeface"
                S.HIDE_PARTS -> "скрытые элементы кнопки видео скрыть интерфейс hidden elements buttons"
                S.OVERLAY_OPACITY -> "прозрачность непрозрачность кнопок opacity transparency"
                S.DOUBLE_TAP_ACTION ->
                    "${I18n.get(S.NO_DOUBLE_TAP_LIKE)} ${I18n.get(S.DOUBLE_TAP_COMMENTS)} " +
                        "${I18n.get(S.DOUBLE_TAP_LIKE)} даблтап двойной тап лайк комментарии double tap like comments"
                S.REPOST_PURGE -> "удалить репосты очистить все репосты clear delete all reposts"
                S.SPEEDS -> "скорости воспроизведения скорость плеер playback speeds"
                S.HOLD_SPEED -> "удержание ускорение при зажатии край экрана 2x 3x speed hold boost edge"
                S.ACCENT_PICK -> "выбрать цвет акцент палитра color colour palette"
                S.REFRESH_RATE -> "герц частота hz fps refresh rate"
                S.DL_PLACE -> "куда сохранять папка загрузки путь download folder path"
                S.EXACT_TIME_SECONDS -> "секунды время дата timestamp seconds"
                S.TRANSLATE_EXCLUDE -> "исключения языки перевода не переводить комментарии languages skip exclude translation"
                S.OLD_AGE -> "не старше свежие часы дни возраст видео hours days age limit"
                S.QUALITY_WIFI -> "wifi wi-fi качество по сети"
                S.QUALITY_MOBILE -> "сотовая сеть качество мобильный интернет cellular data"
                S.HD_BITRATE -> "битрейт загрузки bitrate mbps"
                S.REGION -> "регион страна region country"
                S.FEED_REGION -> "регион страна ленты рекомендации feed region"
                S.FEED_LANGUAGES -> "языки ленты выбрать добавить несколько видео рекомендации feed languages for you"
                S.UPDATE_CHECK -> "проверка обновлений updates"
                S.BACKUP_EXPORT -> "экспорт резервная копия сохранить настройки backup export"
                S.BACKUP_IMPORT -> "импорт из файла восстановить настройки backup import restore"
                S.STATUS_TITLE -> "диагностика состояние функций работоспособность status diagnostics"
                S.BUG_REPORT -> "отчёт об ошибке лог журнал bug report log"
                else -> ""
            }
            return SettingsSearch("", I18n.get(title), I18n.get(section), words)
        }

        private fun aliases(key: String): String = when (key) {
            Prefs.HIDE_PHOTOS -> "карусель слайдшоу слайды фотопосты фото carousel slideshow photos photo mode"
            Prefs.AUTHOR_REGION -> "страна автора флаг country flag"
            Prefs.FILTER_LANGUAGE -> "рекомендации скрыть другие языки язык регион фильтр видео hide language filter feed for you fyp"
            Prefs.AB_LAB -> "разработчик разработчиков эксперименты аб флаги ab flags a/b developer experiments"
            Prefs.REGION_DETAILS -> "флаг подробности flag details"
            Prefs.SEEKBAR -> "ползунок перемотка таймлайн шкала прогресса timeline seekbar scrub"
            Prefs.EXACT_TIME -> "дата публикации время секунды date timestamp seconds"
            Prefs.REMEMBER_SPEED -> "скорости плеер скорость воспроизведения playback speed"
            Prefs.BIO_LINKS -> "био описание профиля открыть адрес браузер bio urls web links profile"
            Prefs.AMOLED -> "oled amoled чёрная тема black dark mode"
            Prefs.BURN_IN -> "oled выгорание burn in"
            Prefs.NEW_PROFILE -> "подписки пропадают профиль баннеры follow unfollow profile layout banners"
            Prefs.DIM_TOP_BAR -> "верхняя панель вкладки сверху яркость прозрачность dim top bar tabs"
            Prefs.DIM_BOTTOM_BAR -> "нижняя панель кнопки снизу яркость прозрачность dim bottom bar tabs"
            Prefs.HIDE_FRIENDS_TAB -> "нижняя панель друзья вкладка убрать скрыть hide friends tab bottom"
            Prefs.HIDE_CREATE_TAB -> "нижняя панель кнопка плюс создать съёмка публикация убрать скрыть hide create plus post bottom"
            Prefs.HIDE_SEEN -> "повторы просмотренные дубликаты watched seen duplicates"
            Prefs.AUTO_SCROLL -> "автоскролл автолистание autoscroll auto scroll"
            Prefs.CUSTOM_FILTER -> "слова фильтр хештеги фильтры keywords hashtags"
            Prefs.BLOCK_HOLD_REPOST -> "случайный репост удержание сердца лайк quick repost long press heart like"
            Prefs.EXTRA_GESTURES, Prefs.EXTRA_FAVORITES, Prefs.EXTRA_COMMENT_MEDIA,
            Prefs.EXTRA_COMMENT_TOOLS, Prefs.EXTRA_CHAT_ARCHIVE, Prefs.EXTRA_BACKGROUND_PLAY,
            Prefs.EXTRA_AUTO_SCROLL, Prefs.EXTRA_FEED_DATE -> I18n.get(S.EXTRA_FEATURES)
            Prefs.NO_WATERMARK -> "без водяного знака watermark"
            Prefs.READ_ALL -> "прочитать всё входящие read all inbox"
            Prefs.LIVE_RECORD -> "стрим трансляция запись эфира record live stream"
            Prefs.AUTO_STREAK -> "огоньки огонёк streaks"
            Prefs.AUTO_TRANSLATE -> "автоперевод перевод комментариев translate translation"
            Prefs.PREFER_H264 -> "слабый телефон нагрев батарея кодек h264 h.264 codec battery"
            Prefs.PRE_LAUNCH_GUARD -> "熔断 断网 启动 守卫 代理 guard vpn leak dns"
            Prefs.FAKE_GPS -> "虚拟 定位 坐标 漂移 gps location drift mock"
            Prefs.HIDE_WIFI -> "wifi ssid bssid mac 热点 扫描"
            Prefs.UNMETERED_NETWORK -> "非计费 网络 流量 限流 unmetered metered"
            Prefs.HIDE_IME -> "输入法 隔离 中文 搜狗 百度 微信 ime keyboard"
            Prefs.SPOOF_ANDROID_ID -> "android id 种子 重置 设备 标识 seed reset"
            Prefs.NO_HDR -> "hdr яркость brightness"
            else -> ""
        }
    }
}
