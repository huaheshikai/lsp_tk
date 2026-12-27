package com.eigenlux.roamer.media

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.Views
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Download action replacements discovered from literals and readable model signatures, never stacks. */
object DownloadsPlus {
    /** Video replacement is opt-in; disabling the picker automatically saves the best available video. */
    @JvmField @Volatile var videoDownloads = false
    @JvmField @Volatile var qualityPicker = true
    @JvmField @Volatile var saveAllPhotos = false

    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val VIDEO = "com.ss.android.ugc.aweme.feed.model.Video"
    private const val URL_MODEL = "com.ss.android.ugc.aweme.base.model.UrlModel"
    private val INSTALLED = AtomicBoolean()
    private val ACTIVE = Collections.synchronizedSet(HashSet<String>())
    private val WORKER = ThreadPoolExecutor(
        1,
        1,
        30,
        TimeUnit.SECONDS,
        ArrayBlockingQueue(4),
        { task ->
            Thread(Safe.run("downloads", task), "tiktok-downloads-plus").apply { isDaemon = true }
        },
        ThreadPoolExecutor.AbortPolicy()
    )
    private val ORIGINAL = ThreadLocal<Boolean>()
    @Volatile private var videoAvailable = false
    @Volatile private var photosAvailable = false
    @Volatile private var status = "Not installed"

    /** Call once in TikTok's main process while [Discovery] is open, even when toggles are off. */
    @JvmStatic
    fun install(loader: ClassLoader?) {
        if (loader == null || !INSTALLED.compareAndSet(false, true)) return
        discover(loader)
    }

    @JvmStatic fun videoAvailable(): Boolean = videoAvailable
    @JvmStatic fun photosAvailable(): Boolean = photosAvailable
    @JvmStatic fun status(): String = status

    private fun discover(loader: ClassLoader) {
        var video = "missing model or unique download action"
        var photos = "missing model or unique photo action"
        try {
            if (Build.VERSION.SDK_INT < 29) {
                video = "scoped storage requires Android 10"
                photos = video
            } else {
                val aweme = Hooks.findClass(AWEME, loader)
                val address = Hooks.findClass(URL_MODEL, loader)
                if (aweme != null && address != null && Reflect.method(address, "getUrlList") != null) {
                    val model = Hooks.findClass(VIDEO, loader)
                    if (model != null && Reflect.method(model, "getBitRate") != null &&
                        Reflect.method(model, "getPlayAddr") != null
                    ) {
                        try {
                            videoAvailable = hookAction(loader, aweme, "download_method", "single_song", false)
                        } catch (_: Throwable) {
                        }
                        if (videoAvailable) video = "ready"
                    }
                    val info = Hooks.findClass("com.ss.android.ugc.aweme.feed.model.PhotoModeImageInfo", loader)
                    if (info != null && Reflect.method(info, "getImageList") != null) {
                        try {
                            photosAvailable = hookAction(loader, aweme, "download_popup_show", "single_image_mode_download", true)
                        } catch (_: Throwable) {
                        }
                        if (photosAvailable) photos = "ready"
                    }
                }
            }
        } catch (_: Throwable) {
            if (!videoAvailable) video = "discovery unavailable"
            if (!photosAvailable) photos = "discovery unavailable"
        }
        status = "downloads: video $video, photos $photos"
        if (!videoAvailable || !photosAvailable) RuntimeLog.log(status)
    }

    private fun hookAction(loader: ClassLoader, aweme: Class<*>, first: String, second: String, photo: Boolean): Boolean {
        val other = HashSet(Discovery.methodsUsing(second))
        val matches = HashSet<Method>()
        for (entry in Discovery.methodsUsing(first)) {
            if (!other.contains(entry)) continue
            val separator = entry.lastIndexOf('#')
            if (separator <= 0) continue
            val owner = Hooks.findClass(entry.substring(0, separator), loader) ?: continue
            if (modelField(owner, aweme) == null || !hasActivity(owner)) continue
            val targetName = entry.substring(separator + 1)
            for (method in Reflect.methods(owner)) {
                if (method.name != targetName || method.returnType != Void.TYPE ||
                    Modifier.isAbstract(method.modifiers) || Modifier.isStatic(method.modifiers)
                ) continue
                val args = method.parameterTypes
                var context = false
                var model = false
                for (arg in args) {
                    context = context or Context::class.java.isAssignableFrom(arg)
                    model = model or (arg == aweme)
                }
                if (context && (if (photo) args.size == 2 && !model else model)) matches.add(method)
            }
        }
        // A changed or ambiguous fingerprint must never intercept unrelated share actions.
        if (matches.size != 1) return false
        val action = matches.iterator().next()
        val model = modelField(action.declaringClass, aweme) ?: return false
        return try {
            Hooks.hook(action, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if ((!videoDownloads && !saveAllPhotos) || ORIGINAL.get() != null) return
                    try {
                        if (Looper.myLooper() != Looper.getMainLooper()) return
                        var post: Any? = null
                        var context: Context? = null
                        for (arg in call.args) {
                            if (aweme.isInstance(arg)) post = arg
                            if (arg is Context) context = arg
                        }
                        if (post == null) post = model.get(call.thisObject)
                        if (post == null) return
                        val activity = Views.activity(context) ?: ownerActivity(call.thisObject) ?: return
                        if (activity.isFinishing || activity.isDestroyed) return
                        handle(call, activity, post)
                    } catch (_: Throwable) {
                    }
                }
            })
            true
        } catch (_: Throwable) {
            false
        }
    }

    private fun handle(call: Hooks.Call, activity: Activity, post: Any) {
        val photo = DownloadModels.photoImages(post).isNotEmpty()
        if (if (photo) !saveAllPhotos else !videoDownloads) return
        val id = text(Reflect.call(post, "getAid"))
        if (id.isNullOrEmpty() || id == "null") return
        if (ACTIVE.contains(id)) {
            call.setResult(null)
            return
        }
        val action = call.method as? Method
        val owner = call.thisObject
        val args = call.args.clone()
        if (show(activity, post, id, photo, { original(action, owner, args) }, null)) call.setResult(null)
    }

    /** The photos, or each video quality, then the sound, as sheet rows with their jobs. False without media. */
    private fun options(
        post: Any,
        photo: Boolean,
        rows: MutableList<DownloadSheet.Row>,
        jobs: MutableList<List<DownloadModels.Item>>
    ): Boolean {
        if (photo) {
            val pictures = DownloadModels.photos(DownloadModels.photoImages(post))
            if (pictures.isEmpty()) return false
            rows.add(
                DownloadSheet.Row(
                    I18n.get(if (pictures.size > 1) I18n.S.DL_ALL_PHOTOS else I18n.S.DL_PHOTO),
                    if (pictures.size > 1) {
                        String.format(I18n.locale(), I18n.get(I18n.S.DL_PHOTO_COUNT), pictures.size)
                    } else {
                        DownloadFormat.dimensions(pictures[0].width, pictures[0].height)
                    },
                    Glyph.Kind.IMAGE,
                    DownloadSheet.PHOTO_TILE,
                    false
                )
            )
            jobs.add(pictures)
        } else {
            val videos = DownloadModels.videos(post)
            if (videos.isEmpty()) return false
            for (i in videos.indices) {
                val video = videos[i]
                rows.add(
                    DownloadSheet.Row(
                        DownloadFormat.resolution(video.width, video.height),
                        DownloadFormat.size(video.bytes, video.estimated),
                        Glyph.Kind.PLAY,
                        DownloadSheet.VIDEO_TILE,
                        i == 0 && videos.size > 1
                    )
                )
                jobs.add(listOf(video))
            }
        }
        val audio = DownloadModels.audio(post)
        if (audio != null) {
            rows.add(
                DownloadSheet.Row(
                    I18n.get(I18n.S.DL_AUDIO),
                    DownloadFormat.size(audio.bytes, false),
                    Glyph.Kind.NOTE,
                    DownloadSheet.AUDIO_TILE,
                    false
                )
            )
            jobs.add(listOf(audio))
        }
        return true
    }

    /**
     * The download sheet for a post that has no TikTok download action, such as a story. Returns
     * false when the post has nothing to save; [dismissed] runs when the sheet closes.
     */
    @JvmStatic
    fun offer(activity: Activity, post: Any, dismissed: Runnable?): Boolean {
        val id = text(Reflect.call(post, "getAid"))
        if (id.isNullOrEmpty() || id == "null" || ACTIVE.contains(id)) return false
        return show(activity, post, id, DownloadModels.photoImages(post).isNotEmpty(), null, dismissed)
    }

    private fun show(
        activity: Activity,
        post: Any,
        id: String,
        photo: Boolean,
        original: Runnable?,
        dismissed: Runnable?
    ): Boolean {
        val rows = ArrayList<DownloadSheet.Row>()
        val jobs = ArrayList<List<DownloadModels.Item>>()
        if (!options(post, photo, rows, jobs)) return false
        val pictures = jobs[0]
        val picker = photo && PhotoSelection.available(pictures)
        if (picker) {
            val select = DownloadSheet.Row(
                I18n.get(I18n.S.DL_PICK_PHOTOS),
                I18n.get(I18n.S.PICK_ORIGINALS),
                Glyph.Kind.IMAGE,
                DownloadSheet.PHOTO_TILE,
                false
            )
            select.arrow = false
            rows.add(1, select)
        }
        if (original != null) {
            // If there are no separate thumbnails the native picker is still the only photo chooser.
            rows.add(
                DownloadSheet.Row(
                    I18n.get(if (photo && !picker) I18n.S.DL_PICK_PHOTOS else I18n.S.DL_ORIGINAL),
                    I18n.get(if (photo) I18n.S.DL_PICK_PHOTOS_DESC else I18n.S.DL_ORIGINAL_DESC),
                    Glyph.Kind.DOWNLOAD,
                    DownloadSheet.APP_TILE,
                    false
                )
            )
        }
        val info = info(post, id)
        val transferred = AtomicBoolean()
        if (!ACTIVE.add(id)) return false
        return try {
            DownloadSheet.show(
                activity,
                I18n.get(if (photo) I18n.S.DL_TITLE_PHOTOS else I18n.S.DL_TITLE),
                if (info.author.isEmpty()) null else "@${info.author}",
                rows,
                { which ->
                    if (which < 0 || which >= rows.size || transferred.get()) return@show
                    if (original != null && which == rows.size - 1) {
                        original.run()
                    } else if (picker && which == 1) {
                        transferred.set(
                            PhotoPicker.show(
                                activity,
                                pictures,
                                { selected -> download(activity, info, id, selected) },
                                { ACTIVE.remove(id) }
                            )
                        )
                    } else {
                        val index = if (picker && which > 1) which - 1 else which
                        transferred.set(download(activity, info, id, jobs[index]))
                    }
                },
                {
                    if (!transferred.get()) ACTIVE.remove(id)
                    dismissed?.run()
                }
            )
            true
        } catch (_: RuntimeException) {
            ACTIVE.remove(id)
            false
        }
    }

    /** Runs TikTok's own download action, past this hook. */
    private fun original(action: Method?, owner: Any?, args: Array<Any?>) {
        if (action == null) return
        ORIGINAL.set(true)
        try {
            action.isAccessible = true
            action.invoke(owner, *args)
        } catch (_: Throwable) {
            // TikTok's action failed by itself; nothing was saved.
        } finally {
            ORIGINAL.remove()
        }
    }

    /** Saves media found elsewhere (comment stickers and photos) through the same queue. */
    @JvmStatic
    fun save(context: Context, id: String, items: List<DownloadModels.Item>): Boolean =
        save(context, DownloadName.Info(null, null, id, 0), items)

    @JvmStatic
    fun save(context: Context, info: DownloadName.Info, items: List<DownloadModels.Item>): Boolean {
        val key = "media:${info.id}"
        if (items.isEmpty() || !ACTIVE.add(key)) return false
        var submitted = false
        return try {
            submitted = download(context, info, key, items)
            submitted
        } finally {
            if (!submitted) ACTIVE.remove(key)
        }
    }

    @JvmStatic
    fun info(post: Any?, id: String): DownloadName.Info {
        val author = Reflect.call(post, "getAuthor")
        val created = Reflect.call(post, "getCreateTime")
        return DownloadName.Info(
            text(Reflect.call(author, "getUniqueId")),
            text(Reflect.call(author, "getNickname")),
            id,
            millis(created)
        )
    }

    @JvmStatic
    fun text(value: Any?): String? = value?.toString()

    @JvmStatic
    fun millis(created: Any?): Long {
        if (created !is Number) return 0
        val value = created.toLong()
        return if (value > 100_000_000_000L) value else value * 1000L
    }

    /** Returns false before consuming TikTok's action if the bounded job queue is full. */
    private fun download(context: Context, info: DownloadName.Info, key: String, choices: List<DownloadModels.Item>): Boolean {
        val app = context.applicationContext ?: return false
        val items = ArrayList(choices)
        val now = System.currentTimeMillis()
        val batch = "${now}_${UUID.randomUUID().toString().substring(0, 8)}"
        return try {
            WORKER.execute(Safe.run("downloads") {
                var saved = 0
                try {
                    for (i in items.indices) {
                        val item = items[i]
                        if (MediaDownload.save(app, item, info, batch, item.indexOr(i + 1), item.countOr(items.size), now)) {
                            saved++
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    ACTIVE.remove(key)
                    val message = when (saved) {
                        items.size -> "${I18n.get(I18n.S.DL_SAVED)} ${MediaDownload.target(items[0].kind, info, now).path}"
                        0 -> I18n.get(I18n.S.DL_FAILED)
                        else -> String.format(I18n.locale(), I18n.get(I18n.S.DL_PARTIAL), saved, items.size)
                    }
                    toast(app, message)
                }
            })
            toast(app, I18n.get(I18n.S.DL_STARTED))
            true
        } catch (_: RuntimeException) {
            toast(app, I18n.get(I18n.S.DL_BUSY))
            false
        }
    }

    private fun toast(app: Context, message: String) {
        try {
            Handler(Looper.getMainLooper()).post(Safe.run("downloads") {
                try {
                    Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
                } catch (_: RuntimeException) {
                }
            })
        } catch (_: RuntimeException) {
        }
    }

    private fun modelField(owner: Class<*>, aweme: Class<*>): Field? {
        var found: Field? = null
        var type: Class<*>? = owner
        while (type != null) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers) || field.type != aweme) continue
                if (found != null) return null
                field.isAccessible = true
                found = field
            }
            type = type.superclass
        }
        return found
    }

    private fun hasActivity(owner: Class<*>): Boolean {
        var type: Class<*>? = owner
        while (type != null) {
            for (field in Reflect.fields(type)) {
                if (!Modifier.isStatic(field.modifiers) && Activity::class.java.isAssignableFrom(field.type)) return true
            }
            type = type.superclass
        }
        return false
    }

    @Throws(IllegalAccessException::class)
    private fun ownerActivity(owner: Any?): Activity? {
        var type: Class<*>? = owner?.javaClass
        while (type != null) {
            for (field in Reflect.fields(type)) {
                if (Modifier.isStatic(field.modifiers) || !Activity::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                val value = field.get(owner) as? Activity
                if (value != null) return value
            }
            type = type.superclass
        }
        return null
    }
}
