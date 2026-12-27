package com.eigenlux.roamer.media

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import com.eigenlux.roamer.core.Prefs
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.TimeZone

/** Background-only streaming into scoped storage; failed attempts remove their pending rows. */
object MediaDownload {
    const val PLACE_BY_TYPE = 0
    const val PLACE_DOWNLOAD = 1
    const val PLACE_DCIM = 2

    class Target(
        @JvmField val collection: Uri,
        @JvmField val path: String
    )

    @JvmStatic
    fun save(
        context: Context,
        item: DownloadModels.Item,
        info: DownloadName.Info,
        batch: String,
        index: Int,
        count: Int,
        now: Long
    ): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        for (url in item.urls) {
            try {
                saveUrl(context.contentResolver, item, url, info, batch, index, count, now)
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    @Throws(IOException::class)
    private fun saveUrl(
        resolver: ContentResolver,
        item: DownloadModels.Item,
        url: String,
        info: DownloadName.Info,
        batch: String,
        index: Int,
        total: Int,
        now: Long
    ) {
        val kind = item.kind
        var connection: HttpURLConnection? = null
        var row: Uri? = null
        var published = false
        try {
            connection = open(url)
            val length = connection.contentLengthLong
            val limit = if (kind == DownloadFormat.Kind.PHOTO) 64L shl 20 else 2L shl 30
            if (length > limit) throw IOException("Media too large")
            BufferedInputStream(connection.inputStream, 64 * 1024).use { input ->
                input.mark(64)
                val head = ByteArray(64)
                var count = 0
                while (count < head.size) {
                    val read = input.read(head, count, head.size - count)
                    if (read < 0) break
                    count += read
                }
                input.reset()
                val format = DownloadFormat.detect(kind, head, count) ?: throw IOException("Unknown media container")
                val name = DownloadName.file(
                    Prefs.text(Prefs.DOWNLOAD_NAME),
                    info,
                    kind,
                    quality(item),
                    index,
                    total,
                    batch,
                    format.extension,
                    now,
                    TimeZone.getDefault()
                )
                row = pending(resolver, target(kind, info, now), name, format.mime)
                val pendingRow = row ?: throw IOException("MediaStore insert failed")
                resolver.openOutputStream(pendingRow, "w").use { output ->
                    if (output == null) throw IOException("MediaStore stream unavailable")
                    copy(input, output, length, limit)
                }
            }
            val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            val pendingRow = row ?: throw IOException("MediaStore insert failed")
            if (resolver.update(pendingRow, publish, null, null) != 1) throw IOException("MediaStore publish failed")
            published = true
        } finally {
            val pendingRow = row
            if (pendingRow != null && !published) {
                try {
                    resolver.delete(pendingRow, null, null)
                } catch (_: RuntimeException) {
                }
            }
            if (connection != null) {
                try {
                    connection.disconnect()
                } catch (_: RuntimeException) {
                }
            }
        }
    }

    @JvmStatic
    @Throws(IOException::class)
    fun openThumbnail(address: String): HttpURLConnection = open(address, true)

    @Throws(IOException::class)
    private fun open(address: String): HttpURLConnection = open(address, false)

    @Throws(IOException::class)
    private fun open(address: String, thumbnail: Boolean): HttpURLConnection {
        var current = address
        for (hop in 0..5) {
            if (!DownloadFormat.webUrl(current) ||
                (thumbnail && (!current.startsWith("https://", ignoreCase = true) || Thread.currentThread().isInterrupted))
            ) throw IOException("Unsupported URL")
            val connection = URL(current).openConnection() as HttpURLConnection
            var accepted = false
            try {
                connection.instanceFollowRedirects = false
                if (thumbnail) connection.useCaches = false
                connection.connectTimeout = if (thumbnail) 3200 else 12_000
                connection.readTimeout = if (thumbnail) 4000 else 20_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                val status = connection.responseCode
                if (status == HttpURLConnection.HTTP_OK) {
                    accepted = true
                    return connection
                }
                if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) {
                    throw IOException("HTTP $status")
                }
                val location = connection.getHeaderField("Location") ?: throw IOException("Redirect without location")
                current = URL(URL(current), location).toExternalForm()
            } finally {
                if (!accepted) connection.disconnect()
            }
        }
        throw IOException("Too many redirects")
    }

    @Throws(IOException::class)
    private fun copy(input: InputStream, output: OutputStream, expected: Long, limit: Long) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        val deadline = SystemClock.elapsedRealtime() + 10 * 60_000L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (Thread.currentThread().isInterrupted || SystemClock.elapsedRealtime() > deadline) {
                throw IOException("Download interrupted")
            }
            total += read
            if (total > limit) throw IOException("Media too large")
            output.write(buffer, 0, read)
        }
        if (total == 0L || (expected >= 0 && total != expected)) throw IOException("Incomplete media")
    }

    private fun quality(item: DownloadModels.Item): String {
        if ((item.width <= 0 && item.height <= 0) || item.kind == DownloadFormat.Kind.AUDIO) return ""
        if (item.kind == DownloadFormat.Kind.PHOTO) {
            return if (item.width > 0 && item.height > 0) "${item.width}x${item.height}" else ""
        }
        return DownloadFormat.resolution(item.width, item.height)
    }

    @JvmStatic
    fun target(kind: DownloadFormat.Kind, info: DownloadName.Info, now: Long): Target {
        val place = Prefs.number(Prefs.DOWNLOAD_PLACE)
        val folder = DownloadName.folder(Prefs.text(Prefs.DOWNLOAD_FOLDER), info, now, TimeZone.getDefault())
        if (place == PLACE_DOWNLOAD.toLong() && Build.VERSION.SDK_INT >= 29) {
            return Target(
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                "${Environment.DIRECTORY_DOWNLOADS}/$folder"
            )
        }
        val base = if (place == PLACE_DCIM.toLong() && kind != DownloadFormat.Kind.AUDIO) {
            Environment.DIRECTORY_DCIM
        } else {
            directory(kind)
        }
        return Target(collection(kind), "$base/$folder")
    }

    @JvmStatic
    fun pending(resolver: ContentResolver, target: Target, name: String, mime: String): Uri? {
        if (Build.VERSION.SDK_INT < 29) return null
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, target.path)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return resolver.insert(target.collection, values)
    }

    @JvmStatic
    fun directory(kind: DownloadFormat.Kind): String {
        if (kind == DownloadFormat.Kind.PHOTO) return Environment.DIRECTORY_PICTURES
        if (kind == DownloadFormat.Kind.AUDIO) return Environment.DIRECTORY_MUSIC
        return Environment.DIRECTORY_MOVIES
    }

    private fun collection(kind: DownloadFormat.Kind): Uri {
        // Settings can still render the path example on Android 8.1 and 9.
        if (Build.VERSION.SDK_INT < 29) {
            if (kind == DownloadFormat.Kind.PHOTO) return MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            if (kind == DownloadFormat.Kind.AUDIO) return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            return MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        if (kind == DownloadFormat.Kind.PHOTO) return MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        if (kind == DownloadFormat.Kind.AUDIO) return MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        return MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    }
}
