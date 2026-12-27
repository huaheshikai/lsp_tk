package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.media.DownloadModels
import com.golda.patchertiktok.RegionFlag
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

/** Local metadata for one explicit tap. */
object VideoInfo {
    class Fact @JvmOverloads constructor(
        @JvmField val name: S,
        @JvmField val value: String,
        @JvmField val copy: String = value,
        @JvmField val flag: String? = null,
    )

    @JvmStatic
    fun read(post: Any?, locale: Locale, now: Long): List<Fact> {
        val facts = ArrayList<Fact>(10)
        if (post == null) return facts
        val time = FeedDate.millis(Reflect.call(post, "getCreateTime"), now)
        if (time != 0L) {
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, locale)
            facts.add(Fact(S.VIDEO_PUBLISHED, date.format(Date(time))))
        }
        val video = Reflect.call(post, "getVideo")
        if (video != null && DownloadModels.photoImages(post).isEmpty()) {
            duration(number(video, "getDuration"))?.let { facts.add(Fact(S.VIDEO_DURATION, it)) }
            val w = number(video, "getWidth")
            val h = number(video, "getHeight")
            if (w in 1..65535 && h in 1..65535) facts.add(Fact(S.VIDEO_RESOLUTION, "$w × $h"))
        }
        country(facts, S.RI_VIDEO_REGION, PostRegion.video(post), locale)
        country(facts, S.RI_REGION, PostRegion.creator(PostRegion.author(post)), locale)
        val stats = Reflect.call(post, "getStatistics")
        val id = Reflect.call(post, "getAid")
        val owner = Reflect.call(stats, "getAid")
        if (stats != null && (id !is String || owner !is String || owner.isEmpty() || id == owner)) {
            val format = NumberFormat.getIntegerInstance(locale)
            count(facts, S.VIDEO_VIEWS, stats, "getPlayCount", format)
            count(facts, S.VIDEO_LIKES, stats, "getDiggCount", format)
            count(facts, S.VIDEO_COMMENTS, stats, "getCommentCount", format)
            count(facts, S.VIDEO_SHARES, stats, "getShareCount", format)
            count(facts, S.VIDEO_SAVES, stats, "getCollectCount", format)
        }
        return facts
    }

    private fun country(facts: MutableList<Fact>, label: S, code: String?, locale: Locale) {
        if (code == null) return
        val iso = code.uppercase(Locale.ROOT)
        val name = Locale("", iso).getDisplayCountry(locale).ifEmpty { iso }
        facts.add(Fact(label, name, if (name == iso) iso else "$name ($iso)", RegionFlag.of(iso)))
    }

    private fun count(facts: MutableList<Fact>, name: S, stats: Any, method: String, format: NumberFormat) {
        val value = number(stats, method)
        if (value > 0) facts.add(Fact(name, format.format(value), value.toString(), null))
    }

    private fun number(target: Any?, method: String): Long {
        val value = Reflect.call(target, method)
        return if (value is Int || value is Long) (value as Number).toLong() else -1L
    }

    @JvmStatic
    fun duration(ms: Long): String? {
        if (ms <= 0 || ms > Int.MAX_VALUE) return null
        val seconds = maxOf(1L, ms / 1000)
        return if (seconds < 3600) {
            String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
        } else {
            String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        }
    }
}
