package com.eigenlux.roamer.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import com.eigenlux.roamer.core.Safe
import java.io.IOException
import java.net.HttpURLConnection
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Future
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.function.Consumer

/** One grid, no persistent files or full images. Only request visible thumbnails. */
class PhotoPreviews(lowMemory: Boolean) : PhotoPicker.Loader {
    private val main = Handler(Looper.getMainLooper())
    private val workers: ThreadPoolExecutor
    private val cache: LruCache<Int, Bitmap>
    private val limit: Int
    @Volatile
    private var closed = false

    init {
        val count = if (lowMemory) 1 else 2
        limit = if (lowMemory) 144 else 224
        cache = object : LruCache<Int, Bitmap>((if (lowMemory) 1 else 4) * 1024 * 1024) {
            override fun sizeOf(position: Int, image: Bitmap): Int = image.allocationByteCount
        }
        workers = ThreadPoolExecutor(
            count,
            count,
            10,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(32)
        ) { task ->
            Thread(task, "photo-previews").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }
        workers.allowCoreThreadTimeOut(true)
    }

    override fun load(position: Int, urls: List<String>, display: Consumer<Bitmap?>): Runnable? {
        if (closed) return null
        val cached = cache.get(position)
        if (cached != null) {
            display.accept(cached)
            return null
        }
        return try {
            val job: Future<*> = workers.submit {
                val result = fetch(urls)
                if (closed || Thread.currentThread().isInterrupted) return@submit
                main.post(Safe.run("photo thumbnail") {
                    if (closed) return@run
                    if (result != null) cache.put(position, result)
                    display.accept(result)
                })
            }
            Runnable {
                job.cancel(true)
                if (job is Runnable) workers.remove(job)
            }
        } catch (_: RejectedExecutionException) {
            display.accept(null)
            null
        }
    }

    private fun fetch(urls: List<String>): Bitmap? {
        for (i in 0 until minOf(urls.size, 2)) {
            if (closed || Thread.currentThread().isInterrupted) return null
            var connection: HttpURLConnection? = null
            try {
                connection = MediaDownload.openThumbnail(urls[i])
                val length = connection.contentLengthLong
                if (length > MAX_BYTES || closed) continue
                connection.inputStream.use { stream ->
                    val data = PreviewImage.read(stream, length, MAX_BYTES)
                    if (data == null || closed || Thread.currentThread().isInterrupted) continue
                    val bitmap = decode(data, limit)
                    if (bitmap != null) return bitmap
                }
            } catch (_: IOException) {
                // A failed preview must never trigger a request for the original.
            } catch (_: RuntimeException) {
            } finally {
                if (connection != null) {
                    try {
                        connection.disconnect()
                    } catch (_: RuntimeException) {
                    }
                }
            }
        }
        return null
    }

    override fun close() {
        closed = true
        workers.shutdownNow()
        main.removeCallbacksAndMessages(null)
        cache.evictAll()
    }

    companion object {
        private const val MAX_BYTES = 768 * 1024

        @JvmStatic
        @Throws(IOException::class)
        fun decode(data: ByteArray?, limit: Int): Bitmap? {
            if (data == null || data.size > MAX_BYTES || limit <= 0 || limit > 256) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, options)
            if (options.outWidth < 1 || options.outHeight < 1 || maxOf(options.outWidth, options.outHeight) > 8192) {
                return null
            }
            options.inSampleSize = PreviewImage.sample(options.outWidth, options.outHeight, limit)
            options.inJustDecodeBounds = false
            options.inPreferredConfig = Bitmap.Config.RGB_565
            return BitmapFactory.decodeByteArray(data, 0, data.size, options)
        }
    }
}
