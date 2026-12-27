package com.eigenlux.roamer.media

import com.eigenlux.roamer.core.Reflect
import java.lang.reflect.Modifier
import java.net.URI
import java.net.URISyntaxException
import java.util.Collections
import java.util.Locale

/** Snapshots readable TikTok models without changing playback or download addresses. */
object DownloadModels {
    class Item {
        @JvmField val kind: DownloadFormat.Kind
        @JvmField val urls: List<String>
        @JvmField val width: Int
        @JvmField val height: Int
        @JvmField val bytes: Long
        @JvmField val bitrate: Long
        @JvmField val estimated: Boolean
        @JvmField val previews: List<String>
        @JvmField val photoNumber: Int
        @JvmField val photoTotal: Int

        constructor(
            kind: DownloadFormat.Kind,
            urls: List<String>,
            width: Int,
            height: Int,
            bytes: Long,
            bitrate: Long,
            estimated: Boolean
        ) {
            this.kind = kind
            this.urls = Collections.unmodifiableList(ArrayList(urls))
            this.width = width
            this.height = height
            this.bytes = bytes
            this.bitrate = bitrate
            this.estimated = estimated
            this.previews = emptyList()
            this.photoNumber = 0
            this.photoTotal = 0
        }

        private constructor(picture: Item, number: Int, total: Int, thumbnails: List<String>) {
            this.kind = picture.kind
            this.urls = picture.urls
            this.width = picture.width
            this.height = picture.height
            this.bytes = picture.bytes
            this.bitrate = picture.bitrate
            this.estimated = picture.estimated
            this.previews = Collections.unmodifiableList(ArrayList(thumbnails))
            this.photoNumber = number
            this.photoTotal = total
        }

        fun indexOr(fallback: Int): Int = if (photoNumber > 0) photoNumber else fallback
        fun countOr(fallback: Int): Int = if (photoTotal > 0) photoTotal else fallback
        fun label(): String = DownloadFormat.qualityLabel(width, height, bytes, estimated)

        internal fun withCarousel(number: Int, total: Int, thumbnails: List<String>): Item =
            Item(this, number, total, thumbnails)
    }

    /** Names of the full-size picture in TikTok's photo models, best first; the clean one has no watermark. */
    private val PHOTO_FIELDS = arrayOf("displayImageNoWatermark", "displayImage", "urlModel", "labelLarge")

    /** Smaller or altered copies that are never the picture itself. */
    private val NOT_PHOTO = arrayOf("thumb", "translated", "dynamic", "cover", "preview", "watermark")

    @JvmStatic
    fun videos(aweme: Any?): List<Item> {
        val video = Reflect.call(aweme, "getVideo")
        val choices = LinkedHashMap<String, Item>()
        val duration = number(Reflect.call(video, "getDuration"))
        var rates = Reflect.call(video, "getRawBitRate")
        if (rates !is List<*>) rates = Reflect.call(video, "getBitRate")
        for (rate in list(rates)) {
            val address = Reflect.call(rate, "getPlayAddr")
            val bitrate = number(Reflect.call(rate, "getBitRate"))
            var size = number(Reflect.call(rate, "getSize"))
            if (size <= 0) size = number(Reflect.call(address, "getSize"))
            val estimated = size <= 0
            if (estimated) size = DownloadFormat.estimatedBytes(bitrate, duration)
            add(
                choices,
                item(
                    DownloadFormat.Kind.VIDEO,
                    address,
                    number(Reflect.call(rate, "getVideoWidth")),
                    number(Reflect.call(rate, "getVideoHeight")),
                    size,
                    bitrate,
                    estimated
                )
            )
        }
        // The base and codec alternatives can contain a variant absent from bitRateList.
        for (getter in arrayOf("getPlayAddr", "getPlayAddrH264", "getPlayAddrBytevc1")) {
            val address = Reflect.call(video, getter)
            add(
                choices,
                item(
                    DownloadFormat.Kind.VIDEO,
                    address,
                    number(Reflect.call(video, "getWidth")),
                    number(Reflect.call(video, "getHeight")),
                    number(Reflect.call(address, "getSize")),
                    0,
                    false
                )
            )
        }
        val sorted = ArrayList(choices.values)
        sorted.sortWith(
            compareByDescending<Item> { it.width.toLong() * it.height }
                .thenByDescending { it.bitrate }
                .thenByDescending { it.bytes }
        )
        return sorted
    }

    @JvmStatic
    fun audio(aweme: Any?): Item? {
        val address = Reflect.call(Reflect.call(aweme, "getMusic"), "getPlayUrl")
        // Some tracks expose several encodings of the same sound. Prefer a direct MP3 when
        // offered, preserving all fallback URLs, signatures and order within each group. The
        // download still uses the actual file header for its extension and MediaStore type.
        val sources = urls(address).toMutableList()
        if (sources.isEmpty()) return null
        if (sources.size > 1) sources.sortBy { !mp3Source(it) }
        var bytes = number(Reflect.call(address, "getSize"))
        if (bytes <= 0) bytes = number(Reflect.get(address, "size"))
        return Item(DownloadFormat.Kind.AUDIO, sources, 0, 0, maxOf(0L, bytes), 0, false)
    }

    private fun mp3Source(url: String): Boolean {
        return try {
            val uri = URI(url)
            val path = uri.path
            if (path != null && path.regionMatches(path.length - 4, ".mp3", 0, 4, ignoreCase = true)) return true
            val query = uri.rawQuery ?: return false
            for (part in query.split("&")) {
                if ("format=mp3".equals(part, ignoreCase = true) ||
                    "mime_type=audio_mpeg".equals(part, ignoreCase = true) ||
                    "mime_type=audio%2Fmpeg".equals(part, ignoreCase = true)
                ) return true
            }
            false
        } catch (_: URISyntaxException) {
            false
        }
    }

    @JvmStatic
    fun photoImages(aweme: Any?): List<*> {
        val info = Reflect.call(aweme, "getPhotoModeImageInfo")
        var images = list(Reflect.call(info, "getImageList"))
        if (images.isEmpty()) images = list(Reflect.call(info, "getPhotoModeImageList"))
        if (images.isEmpty()) images = list(Reflect.call(aweme, "getImageInfos"))
        return images
    }

    /** All-or-nothing preflight: an absent URL leaves TikTok's original action available. */
    @JvmStatic
    fun photos(images: List<*>): List<Item> {
        val result = ArrayList<Item>()
        for (image in images) {
            val best = item(DownloadFormat.Kind.PHOTO, photoAddress(image), 0, 0, 0, 0, false) ?: return emptyList()
            if (images.size == 1) result.add(best)
            else result.add(best.withCarousel(result.size + 1, images.size, thumbnails(image, best)))
        }
        return result
    }

    /** Never download an original for the grid, or confuse a thumbnail with the saved picture. */
    private fun thumbnails(image: Any?, original: Item): List<String> {
        for (field in arrayOf("thumbnail", "labelThumb")) {
            val sources = urls(Reflect.get(image, field)).toMutableList()
            sources.removeAll { !it.startsWith("https://", ignoreCase = true) || original.urls.contains(it) }
            if (sources.isNotEmpty()) return sources
        }
        return emptyList()
    }

    /** One picture at [address] (an address model), or null without a usable URL. */
    @JvmStatic
    fun picture(address: Any?): Item? =
        if (address == null) null else item(DownloadFormat.Kind.PHOTO, address, 0, 0, 0, 0, false)

    /**
     * The address of one carousel picture. Named fields come first; when TikTok renames them, the
     * largest address-like field that is not a thumbnail or a translated copy is taken.
     */
    @JvmStatic
    fun photoAddress(image: Any?): Any? {
        if (image == null) return null
        if (urls(image).isNotEmpty()) return image
        for (name in PHOTO_FIELDS) {
            val value = Reflect.get(image, name)
            if (urls(value).isNotEmpty()) return value
        }
        var best: Any? = null
        var bestArea = -1L
        var type: Class<*>? = image.javaClass
        while (type != null && type != Any::class.java) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers) || excluded(field.name)) continue
                val value = try {
                    field.isAccessible = true
                    field.get(image)
                } catch (_: Throwable) {
                    continue
                }
                if (value == null || value is String || value is List<*> || urls(value).isEmpty()) continue
                val area = number(Reflect.get(value, "width")) * number(Reflect.get(value, "height"))
                if (area > bestArea) {
                    best = value
                    bestArea = area
                }
            }
            type = type.superclass
        }
        if (best != null) return best
        // Watermarked copies are still better than nothing.
        for (name in arrayOf("ownerWatermarkImage", "userWatermarkImage")) {
            val value = Reflect.get(image, name)
            if (urls(value).isNotEmpty()) return value
        }
        return null
    }

    private fun excluded(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return NOT_PHOTO.any { lower.contains(it) }
    }

    private fun item(
        kind: DownloadFormat.Kind,
        address: Any?,
        width: Long,
        height: Long,
        bytes: Long,
        bitrate: Long,
        estimated: Boolean
    ): Item? {
        val urls = urls(address)
        if (urls.isEmpty()) return null
        var w = width
        var h = height
        var b = bytes
        if (w <= 0) w = number(Reflect.get(address, "width"))
        if (h <= 0) h = number(Reflect.get(address, "height"))
        if (b <= 0) b = number(Reflect.get(address, "size"))
        return Item(kind, urls, dimension(w), dimension(h), maxOf(0L, b), maxOf(0L, bitrate), estimated)
    }

    private fun add(choices: MutableMap<String, Item>, item: Item?) {
        if (item == null) return
        val previous = choices[item.urls[0]]
        if (previous == null || (previous.bytes == 0L && item.bytes > 0L)) choices[item.urls[0]] = item
    }

    private fun urls(address: Any?): List<String> {
        var raw = Reflect.get(address, "urlList")
        if (raw !is List<*>) raw = Reflect.call(address, "getUrlList")
        val urls = ArrayList<String>()
        for (value in list(raw)) {
            if (value is String && DownloadFormat.webUrl(value) && !urls.contains(value)) urls.add(value)
        }
        return urls
    }

    private fun list(value: Any?): List<*> =
        if (value is List<*>) ArrayList(value) else emptyList<Any?>()

    private fun number(value: Any?): Long = if (value is Number) value.toLong() else 0L

    private fun dimension(value: Long): Int = if (value in 1..Int.MAX_VALUE) value.toInt() else 0
}
