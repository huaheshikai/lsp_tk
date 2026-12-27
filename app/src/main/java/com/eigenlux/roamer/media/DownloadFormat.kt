package com.eigenlux.roamer.media

import java.net.URI
import java.util.Locale

/** Pure download labels, safe names and container signatures. */
object DownloadFormat {
    enum class Kind { VIDEO, AUDIO, PHOTO }

    class Format(
        @JvmField val mime: String,
        @JvmField val extension: String
    )

    @JvmStatic
    fun qualityLabel(width: Int, height: Int, bytes: Long, estimated: Boolean): String {
        val resolution = resolution(width, height)
        return if (bytes <= 0) resolution else "$resolution / ${size(bytes, estimated)}"
    }

    /** "1080p" by the shorter side, so portrait and landscape read the same. */
    @JvmStatic
    fun resolution(width: Int, height: Int): String {
        val shortSide = if (width > 0 && height > 0) minOf(width, height) else maxOf(width, height)
        return if (shortSide > 0) "${shortSide}p" else "Video"
    }

    /** "1080 × 1440", or empty when TikTok gave no size. */
    @JvmStatic
    fun dimensions(width: Int, height: Int): String =
        if (width > 0 && height > 0) "$width × $height" else ""

    /** Decimal megabytes; "~" marks a size worked out from bitrate and duration. Empty if unknown. */
    @JvmStatic
    fun size(bytes: Long, estimated: Boolean): String {
        if (bytes <= 0) return ""
        return (if (estimated) "~" else "") + String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
    }

    @JvmStatic
    fun estimatedBytes(bitsPerSecond: Long, durationMillis: Long): Long {
        if (bitsPerSecond <= 0 || durationMillis <= 0) return 0
        val bytes = bitsPerSecond / 8.0 * (durationMillis / 1000.0)
        return if (bytes >= Long.MAX_VALUE) Long.MAX_VALUE else bytes.toLong()
    }

    @JvmStatic
    fun fileName(id: String?, batch: String?, index: Int, extension: String?): String =
        "TikTok_${safePart(id)}_${safePart(batch)}_${String.format(Locale.ROOT, "%02d", maxOf(1, index))}.${safePart(extension)}"

    private fun safePart(value: String?): String {
        val clean = value?.replace(Regex("[^A-Za-z0-9_-]"), "_") ?: ""
        return if (clean.isEmpty()) "unknown" else clean.substring(0, minOf(64, clean.length))
    }

    @JvmStatic
    fun webUrl(value: String?): Boolean {
        if (value == null) return false
        return try {
            val uri = URI(value)
            ("https".equals(uri.scheme, ignoreCase = true) || "http".equals(uri.scheme, ignoreCase = true)) &&
                !uri.host.isNullOrEmpty() && uri.userInfo == null &&
                uri.port in -1..65535
        } catch (_: Exception) {
            false
        }
    }

    /** Never publish an HTML error page or label a GIF/HEIF as a JPEG. */
    @JvmStatic
    fun detect(kind: Kind, head: ByteArray, length: Int): Format? {
        if (kind == Kind.PHOTO) {
            if (length >= 3 && (head[0].toInt() and 255) == 255 && (head[1].toInt() and 255) == 216 &&
                (head[2].toInt() and 255) == 255
            ) return Format("image/jpeg", "jpg")
            if (length >= 8 && (head[0].toInt() and 255) == 137 && matches(head, length, 1, "PNG\r\n\u001a\n"))
                return Format("image/png", "png")
            if (matches(head, length, 0, "GIF87a") || matches(head, length, 0, "GIF89a"))
                return Format("image/gif", "gif")
            if (matches(head, length, 0, "RIFF") && matches(head, length, 8, "WEBP"))
                return Format("image/webp", "webp")
            if (matches(head, length, 4, "ftyp")) {
                // Compatible brands can follow the major brand (for example mif1 + heic).
                var offset = 8
                while (offset + 4 <= length) {
                    if (matches(head, length, offset, "avif") || matches(head, length, offset, "avis"))
                        return Format("image/avif", "avif")
                    if (matches(head, length, offset, "heic") || matches(head, length, offset, "heix") ||
                        matches(head, length, offset, "hevc") || matches(head, length, offset, "hevx")
                    ) return Format("image/heic", "heic")
                    offset += 4
                }
            }
        } else if (matches(head, length, 4, "ftyp")) {
            return if (kind == Kind.AUDIO) Format("audio/mp4", "m4a") else Format("video/mp4", "mp4")
        } else if (kind == Kind.AUDIO) {
            if (matches(head, length, 0, "ID3") || (length >= 2 && (head[0].toInt() and 255) == 255 &&
                    (head[1].toInt() and 0xe0) == 0xe0 && (head[1].toInt() and 0x06) != 0)
            ) return Format("audio/mpeg", "mp3")
            if (length >= 2 && (head[0].toInt() and 255) == 255 && (head[1].toInt() and 0xf6) == 0xf0)
                return Format("audio/aac", "aac")
            if (matches(head, length, 0, "OggS")) return Format("audio/ogg", "ogg")
            if (matches(head, length, 0, "fLaC")) return Format("audio/flac", "flac")
            if (matches(head, length, 0, "RIFF") && matches(head, length, 8, "WAVE"))
                return Format("audio/wav", "wav")
        }
        return null
    }

    private fun matches(bytes: ByteArray, length: Int, offset: Int, value: String): Boolean {
        if (offset + value.length > length) return false
        for (i in value.indices) {
            if ((bytes[offset + i].toInt() and 255) != value[i].code) return false
        }
        return true
    }
}
