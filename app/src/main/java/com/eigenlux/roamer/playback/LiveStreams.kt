package com.eigenlux.roamer.playback

import com.eigenlux.roamer.media.DownloadFormat
import java.util.Locale
import java.util.regex.Pattern

/** Picks what a LIVE recording saves. */
object LiveStreams {
    class Option(
        quality: String?,
        @JvmField val flv: String?,
        @JvmField val width: Int,
        @JvmField val height: Int,
        codec: String?,
    ) {
        @JvmField
        val quality: String = quality.orEmpty()

        @JvmField
        val codec: String = codec?.lowercase(Locale.ROOT).orEmpty()

        fun audioOnly(): Boolean = quality == "ao" || quality.startsWith("audio")

        fun h264(): Boolean = codec.isEmpty() || codec.contains("264") || codec.contains("avc")

        fun lines(): Int = if (minOf(width, height) > 0) minOf(width, height) else maxOf(width, height)
    }

    private val ORDER = arrayOf("origin", "uhd_60", "uhd", "hd_60", "hd", "sd", "ld")
    private val FLV = Pattern.compile("https?://[^\"'\\s\\\\]+?\\.flv[^\"'\\s\\\\]*")

    @JvmStatic
    fun choices(options: List<Option?>): List<Option> {
        val result = ArrayList<Option>()
        val links = HashSet<String>()
        for (option in options) {
            val url = option?.flv ?: continue
            if (DownloadFormat.webUrl(url) && links.add(url)) result.add(option)
        }
        result.sortWith { a, b ->
            when {
                a.audioOnly() != b.audioOnly() -> if (a.audioOnly()) 1 else -1
                a.lines() != b.lines() -> b.lines().compareTo(a.lines())
                a.h264() != b.h264() -> if (a.h264()) -1 else 1
                else -> rank(a.quality).compareTo(rank(b.quality))
            }
        }
        return result
    }

    @JvmStatic
    fun firstFlv(data: String?): String? {
        if (data == null) return null
        val matcher = FLV.matcher(data.replace("\\/", "/").replace("\\u0026", "&"))
        return if (matcher.find()) matcher.group() else null
    }

    @JvmStatic
    fun detail(option: Option): String {
        val text = StringBuilder()
        if (option.lines() > 0 && option.quality.isNotEmpty()) {
            text.append(option.quality.replace('_', ' ').uppercase(Locale.ROOT)).append(" · ")
        }
        codec(option)?.let { text.append(it).append(" · ") }
        return text.append("MP4").toString()
    }

    private fun codec(option: Option): String? {
        if (option.codec.isEmpty() || option.audioOnly()) return null
        if (option.h264()) return "H.264"
        if (option.codec.contains("265") || option.codec.contains("hevc") || option.codec.contains("bytevc1")) {
            return "H.265"
        }
        return option.codec.uppercase(Locale.ROOT)
    }

    @JvmStatic
    fun best(options: List<Option?>): Option? {
        var best: Option? = null
        for (option in options) {
            if (option == null || !DownloadFormat.webUrl(option.flv) || option.audioOnly()) continue
            if (best == null || better(option, best)) best = option
        }
        return best
    }

    private fun better(a: Option, b: Option): Boolean {
        if (a.h264() != b.h264()) return a.h264()
        if (a.lines() != b.lines()) return a.lines() > b.lines()
        return rank(a.quality) < rank(b.quality)
    }

    private fun rank(quality: String): Int {
        val idx = ORDER.indexOf(quality)
        return if (idx >= 0) idx else ORDER.size
    }

    @JvmStatic
    fun resolution(value: String?): IntArray {
        if (value == null) return intArrayOf(0, 0)
        val parts = value.trim().lowercase(Locale.ROOT).split(Regex("[x*]"))
        if (parts.size != 2) return intArrayOf(0, 0)
        val w = parts[0].trim().toIntOrNull() ?: return intArrayOf(0, 0)
        val h = parts[1].trim().toIntOrNull() ?: return intArrayOf(0, 0)
        return if (w > 0 && h > 0) intArrayOf(w, h) else intArrayOf(0, 0)
    }

    @JvmStatic
    fun label(option: Option): String {
        val lines = option.lines()
        return if (lines > 0) "${lines}p" else option.quality.uppercase(Locale.ROOT)
    }

    @JvmStatic
    fun elapsed(millis: Long): String {
        val seconds = maxOf(0L, millis / 1000)
        val h = seconds / 3600
        val m = seconds / 60 % 60
        val s = seconds % 60
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", m, s)
        }
    }
}
