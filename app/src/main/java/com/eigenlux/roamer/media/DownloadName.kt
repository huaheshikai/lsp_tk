package com.eigenlux.roamer.media

import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.regex.Matcher
import java.util.regex.Pattern

object DownloadName {
    const val DEFAULT_FOLDER = "TikTok"
    private val TOKEN = Pattern.compile("\\{([A-Za-z]+)\\}")
    private val FORBIDDEN = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private const val MAX_NAME_BYTES = 180
    private const val MAX_SEGMENT_BYTES = 64
    private const val MAX_FOLDER_DEPTH = 4
    private const val EDGES = " ._-"

    class Info(author: String?, nickname: String?, id: String?, postedMillis: Long) {
        @JvmField val author: String
        @JvmField val nickname: String
        @JvmField val id: String
        @JvmField val postedMillis: Long

        init {
            val cleanAuthor = text(author)
            this.author = if (cleanAuthor.startsWith("@")) cleanAuthor.substring(1) else cleanAuthor
            this.nickname = text(nickname)
            this.id = text(id)
            this.postedMillis = maxOf(0L, postedMillis)
        }

        private fun text(value: String?): String =
            if (value == null || value == "null") "" else value.trim()
    }

    @JvmStatic
    fun file(
        template: String?,
        info: Info,
        kind: DownloadFormat.Kind?,
        quality: String?,
        index: Int,
        count: Int,
        batch: String?,
        extension: String?,
        now: Long,
        zone: TimeZone?
    ): String {
        var type = extension?.replace(Regex("[^A-Za-z0-9]"), "") ?: ""
        if (type.isEmpty()) type = "bin"
        if (template == null || template.trim().isEmpty()) {
            return DownloadFormat.fileName(info.id, batch, index, type)
        }
        var name = limit(clean(fill(template, info, kind, quality, index, now, zone)), MAX_NAME_BYTES)
        if (name.isEmpty()) return DownloadFormat.fileName(info.id, batch, index, type)
        if (count > 1 && !numbered(template)) name = "${name}_${two(index)}"
        return "$name.$type"
    }

    @JvmStatic
    fun folder(template: String?, info: Info, now: Long, zone: TimeZone?): String {
        val source = if (template == null || template.trim().isEmpty()) DEFAULT_FOLDER else template
        val parts = ArrayList<String>()
        for (segment in source.split(Regex("[/\\\\]+"))) {
            val part = limit(clean(fill(segment, info, null, "", 1, now, zone)), MAX_SEGMENT_BYTES)
            if (part.isEmpty()) continue
            parts.add(part)
            if (parts.size == MAX_FOLDER_DEPTH) break
        }
        return if (parts.isEmpty()) DEFAULT_FOLDER else parts.joinToString("/")
    }

    private fun numbered(template: String): Boolean {
        val matcher = TOKEN.matcher(template)
        while (matcher.find()) {
            if ("n".equals(matcher.group(1), ignoreCase = true)) return true
        }
        return false
    }

    private fun fill(
        template: String,
        info: Info,
        kind: DownloadFormat.Kind?,
        quality: String?,
        index: Int,
        now: Long,
        zone: TimeZone?
    ): String {
        val whenDate = Date(if (info.postedMillis > 0) info.postedMillis else now)
        val matcher = TOKEN.matcher(template)
        val out = StringBuffer()
        while (matcher.find()) {
            val value = when (matcher.group(1)?.lowercase(Locale.ROOT)) {
                "author" -> info.author
                "name" -> info.nickname
                "id" -> info.id
                "date" -> format("yyyy-MM-dd", whenDate, zone)
                "time" -> format("HH-mm-ss", whenDate, zone)
                "type" -> kind?.name?.lowercase(Locale.ROOT) ?: ""
                "quality" -> quality ?: ""
                "n" -> two(index)
                else -> matcher.group(0) ?: ""
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(FORBIDDEN.matcher(value).replaceAll("_")))
        }
        matcher.appendTail(out)
        return out.toString()
    }

    private fun format(pattern: String, whenDate: Date, zone: TimeZone?): String {
        val format = SimpleDateFormat(pattern, Locale.ROOT)
        format.timeZone = zone ?: TimeZone.getDefault()
        return format.format(whenDate)
    }

    private fun clean(value: String): String {
        val cleaned = FORBIDDEN.matcher(value).replaceAll("_")
            .replace(Regex("\\s+"), " ")
            .replace(Regex("_{2,}"), "_")
            .replace(Regex("-{2,}"), "-")
        return trim(cleaned)
    }

    private fun trim(value: String): String {
        var start = 0
        var end = value.length
        while (start < end && EDGES.indexOf(value[start]) >= 0) start++
        while (end > start && EDGES.indexOf(value[end - 1]) >= 0) end--
        return value.substring(start, end)
    }

    private fun limit(value: String, bytes: Int): String {
        if (value.toByteArray(StandardCharsets.UTF_8).size <= bytes) return value
        val out = StringBuilder()
        var used = 0
        var offset = 0
        while (offset < value.length) {
            val point = value.codePointAt(offset)
            val character = String(Character.toChars(point))
            val size = character.toByteArray(StandardCharsets.UTF_8).size
            if (used + size > bytes) break
            out.append(character)
            used += size
            offset += Character.charCount(point)
        }
        return trim(out.toString())
    }

    private fun two(index: Int): String = String.format(Locale.ROOT, "%02d", maxOf(1, index))
}
