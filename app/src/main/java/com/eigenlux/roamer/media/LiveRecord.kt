package com.eigenlux.roamer.media

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.playback.LiveStreamCopy
import com.eigenlux.roamer.playback.LiveStreams
import com.golda.patchertiktok.Glyph
import org.json.JSONObject
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Records a LIVE. The room on screen (the one whose host is shown) keeps its streams in a
 * "stream_data" JSON; the newest one TikTok's LIVE model hands to the player is kept in case the
 * room can't be read. A REC button in the LIVE room copies the chosen stream's FLV until it is
 * tapped again, the LIVE ends or the room is left, then saves it as MP4 in Movies/TikTok (the FLV
 * stays if that fails). Nothing is sent to TikTok: the stream is the one the player already pulls
 * from TikTok's CDN. Needs Android 10 for the Movies folder; recording stops early when the phone
 * runs low on space.
 * Idea and first version by RSR1337 (PR #16).
 */
object LiveRecord {
    private val PULL_DATA = arrayOf(
        "com.bytedance.android.livesdkapi.depend.model.live.LiveCoreSDKData\$PullData",
        "com.ss.android.ugc.aweme.feed.model.live.LiveCoreSDKData\$PullData"
    )

    /** The LIVE room; it lives in TikTok's LIVE add-on, so it is matched by name. */
    private const val ROOM = "com.ss.android.ugc.aweme.live.LivePlayActivity"
    private const val ROOM_MODEL = "com.bytedance.android.livesdkapi.depend.model.live.Room"
    private const val TAG = "tiktokpatchxposed.liveRecord"

    /** A stream read longer ago than this belongs to a LIVE that is no longer on screen. */
    private const val FRESH_MS = 15 * 60_000L

    /** Recording stops when less than this is free; the MP4 copy needs as much room again. */
    private const val MIN_FREE = 1L shl 30
    private val MAIN = Handler(Looper.getMainLooper())
    private const val POSITION = "tpx_live_record"
    private const val ALPHA = "tpx_live_record_alpha"
    private const val FADE_MS = 3000L
    private const val FADED = 0.35f
    @Volatile private var touchedAt = 0L

    @Volatile private var stream: String? = null
    @Volatile private var streamAt = 0L

    /** Every LIVE room TikTok has made, weakly: the one on screen and the ones loaded around it. */
    private val ROOMS = WeakHashMap<Any, Boolean>()
    @Volatile private var recorder: Recorder? = null
    @Volatile private var button = WeakReference<TextView>(null)
    private val TICK = object : Runnable {
        override fun run() {
            try {
                refresh()
            } catch (error: Throwable) {
                Safe.log("LIVE record timer", error)
            }
            if (recorder != null) MAIN.postDelayed(this, 1000)
        }
    }

    @JvmStatic
    fun install(loader: ClassLoader?) {
        var hooks = 0
        for (name in PULL_DATA) {
            val type = Hooks.findClass(name, loader) ?: continue
            hooks += Hooks.hookAll(type, "getStreamData", object : Hooks.Hook() {
                override fun after(param: Hooks.Call) {
                    if (Prefs.on(Prefs.LIVE_RECORD)) seen(param.getResult())
                }
            })
            hooks += Hooks.hookAll(type, "setStreamData", object : Hooks.Hook() {
                override fun before(param: Hooks.Call) {
                    if (Prefs.on(Prefs.LIVE_RECORD) && param.args.size == 1) seen(param.args[0])
                }
            })
        }
        if (hooks == 0) RuntimeLog.log("LIVE record: stream model not found, reading rooms only")
        val room = Hooks.findClass(ROOM_MODEL, loader)
        val rooms = if (room == null) 0 else Hooks.hookConstructors(room, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (!Prefs.on(Prefs.LIVE_RECORD)) return
                val instance = param.thisObject ?: return
                synchronized(ROOMS) {
                    ROOMS[instance] = true
                }
            }
        })
        Hooks.findAndHook(Activity::class.java, "onResume", object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                val activity = param.thisObject as Activity
                if (ROOM == activity.javaClass.name && Build.VERSION.SDK_INT >= 29) attach(activity)
            }
        })
        Hooks.findAndHook(Activity::class.java, "onDestroy", object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                val active = recorder
                if (active != null && active.owner.get() === param.thisObject) active.stop()
            }
        })
        RuntimeLog.log("LIVE record: hooks=$hooks rooms=$rooms")
    }

    /** Keeps the newest stream; the player reads it often, so an unchanged one costs a compare. */
    private fun seen(value: Any?) {
        val data = value as? String ?: return
        streamAt = SystemClock.elapsedRealtime()
        if (data === stream || data.isEmpty() || !data.contains("flv")) return
        if (data != stream) RuntimeLog.log("LIVE record: stream seen (${data.length} chars)")
        stream = data
    }

    private fun freshStream(): String? {
        val data = stream
        return if (data != null && SystemClock.elapsedRealtime() - streamAt < FRESH_MS) data else null
    }

    // ---- The REC button ------------------------------------------------------------------

    private fun attach(activity: Activity) {
        val root = activity.window?.decorView as? ViewGroup ?: return
        val existing = root.findViewWithTag<View>(TAG)
        if (!Prefs.on(Prefs.LIVE_RECORD)) {
            if (existing != null) root.removeView(existing)
            return
        }
        val view = if (existing is TextView) existing else create(activity, root)
        button = WeakReference(view)
        refresh()
    }

    private fun create(activity: Activity, root: ViewGroup): TextView {
        val view = TextView(activity).apply {
            tag = TAG
            setTextColor(0xFFFFFFFF.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            val padH = dp(activity, 10)
            val padV = dp(activity, 6)
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(0x99000000.toInt())
                cornerRadius = dp(activity, 16).toFloat()
            }
            elevation = dp(activity, 4).toFloat()
            setOnClickListener(Safe.click("LIVE record button") { tapped(activity) })
            setOnTouchListener(Drag(activity))
        }
        val params = FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL).apply {
            marginStart = dp(activity, 8)
        }
        root.addView(view, params)
        val saved = positions(activity)
        view.translationX = saved.getFloat("x", 0f)
        view.translationY = saved.getFloat("y", 0f)
        view.addOnLayoutChangeListener { moved, _, _, _, _, _, _, _, _ ->
            Safe.run("LIVE record layout") { place(moved, moved.translationX, moved.translationY) }.run()
        }
        return view
    }

    private fun refresh() {
        val view = button.get() ?: return
        val active = recorder
        val stoppedAt = active?.stoppedAt ?: 0L
        val end = if (stoppedAt > 0) stoppedAt else SystemClock.elapsedRealtime()
        view.text = if (active == null) {
            "\u25CF REC"
        } else {
            "\u25A0 ${LiveStreams.elapsed(end - active.startedAt)}${if (stoppedAt > 0) " \u2026" else ""}"
        }
        view.setTextColor(if (active == null) 0xFFFFFFFF.toInt() else 0xFFFF4D4D.toInt())
        val faded = active != null && SystemClock.elapsedRealtime() - maxOf(active.startedAt, touchedAt) > FADE_MS
        fade(view, if (faded) FADED else 1f)
    }

    private fun fade(view: View, alpha: Float) {
        val target = Hooks.getExtra(view, ALPHA)
        if (if (target is Float) target == alpha else view.alpha == alpha) return
        Hooks.setExtra(view, ALPHA, alpha)
        view.animate().alpha(alpha).setDuration(if (alpha < 1f) 600 else 150)
    }

    private fun touched(view: View) {
        touchedAt = SystemClock.elapsedRealtime()
        view.animate().cancel()
        view.alpha = 1f
        Hooks.setExtra(view, ALPHA, 1f)
    }

    private fun place(view: View, x: Float, y: Float) {
        val parent = view.parent as? View ?: return
        view.translationX = clamp(x, -view.left.toFloat(), (parent.width - view.right).toFloat())
        view.translationY = clamp(y, -view.top.toFloat(), (parent.height - view.bottom).toFloat())
    }

    private fun clamp(value: Float, min: Float, max: Float): Float =
        if (max < min) min else maxOf(min, minOf(max, value))

    private fun positions(context: Context): SharedPreferences {
        val app = context.applicationContext ?: context
        return app.getSharedPreferences(POSITION, Context.MODE_PRIVATE)
    }

    private class Drag(context: Context) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var fromX = 0f
        private var fromY = 0f
        private var moving = false

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            return try {
                touch(view, event)
            } catch (error: Throwable) {
                Safe.log("LIVE record drag", error)
                false
            }
        }

        private fun touch(view: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    fromX = view.translationX
                    fromY = view.translationY
                    moving = false
                    touched(view)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!moving && hypot(dx.toDouble(), dy.toDouble()) > slop) moving = true
                    if (moving) place(view, fromX + dx, fromY + dy)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (moving) {
                        positions(view.context).edit()
                            .putFloat("x", view.translationX)
                            .putFloat("y", view.translationY)
                            .apply()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                    }
                    touched(view)
                    return true
                }
                else -> return true
            }
        }
    }

    private fun tapped(activity: Activity) {
        val active = recorder
        if (active != null) {
            active.stop()
            return
        }
        val fromRoom = choices(roomStream(activity))
        val choices = if (fromRoom.isEmpty()) choices(freshStream()) else fromRoom
        RuntimeLog.log("LIVE record: " + if (fromRoom.isEmpty()) "room on screen not found, newest stream" else "stream of the room on screen")
        if (choices.isEmpty()) {
            toast(activity, I18n.get(I18n.S.LIVE_REC_NONE))
            return
        }
        val best = LiveStreams.best(choices)
        val rows = ArrayList<DownloadSheet.Row>()
        for (option in choices) {
            rows.add(
                if (option.audioOnly()) {
                    DownloadSheet.Row(
                        I18n.get(I18n.S.DL_AUDIO),
                        LiveStreams.detail(option),
                        Glyph.Kind.NOTE,
                        DownloadSheet.AUDIO_TILE,
                        false
                    )
                } else {
                    DownloadSheet.Row(
                        LiveStreams.label(option),
                        LiveStreams.detail(option),
                        Glyph.Kind.PLAY,
                        DownloadSheet.VIDEO_TILE,
                        option === best && choices.size > 1
                    )
                }
            )
        }
        val copy = DownloadSheet.Row(
            I18n.get(I18n.S.LIVE_REC_COPY),
            I18n.get(I18n.S.LIVE_REC_COPY_DESC),
            Glyph.Kind.GLOBE,
            DownloadSheet.APP_TILE,
            false
        ).apply { arrow = false }
        rows.add(copy)
        val link = (best ?: choices[0]).flv
        val host = host(activity)
        DownloadSheet.show(
            activity,
            I18n.get(I18n.S.LIVE_REC_TITLE),
            I18n.get(I18n.S.LIVE_REC_PICK),
            rows,
            { which ->
                if (which in choices.indices) start(activity, choices[which], host)
                else if (which == choices.size) copyLink(activity, link)
            },
            null
        )
    }

    private fun choices(data: String?): List<LiveStreams.Option> =
        if (data == null) ArrayList() else LiveStreams.choices(options(data))

    /**
     * The stream of the LIVE on screen. TikTok keeps the next and previous LIVEs loaded for
     * swiping (#34), so the newest stream the player read may belong to a neighbour. Of the rooms
     * TikTok has made, the one whose host's name is shown on screen right now is the one to record.
     */
    @JvmStatic
    fun roomStream(activity: Activity): String? {
        return try {
            val room = currentRoom(activity)
            if (room == null) null else streamOf(room)
        } catch (error: Throwable) {
            RuntimeLog.log("LIVE record: room stream unreadable: $error")
            null
        }
    }

    /** Of the rooms TikTok has made, the one whose host's name is on screen and that has a stream. */
    private fun currentRoom(activity: Activity): Any? {
        val shown = ArrayList<String>()
        val decor = activity.window?.decorView
        if (decor != null) shownTexts(decor, shown)
        val rooms = synchronized(ROOMS) { ROOMS.keys.toTypedArray() }
        for (room in rooms) {
            val name = hostName(room)
            if (name != null && shown.contains(name) && streamOf(room) != null) return room
        }
        return null
    }

    /** The host's handle and name of the LIVE on screen, for the file name. */
    private fun host(activity: Activity): Array<String?> {
        return try {
            val owner = Reflect.call(currentRoom(activity), "getOwner")
            var handle = Reflect.call(owner, "getDisplayId")
            if (handle == null || handle.toString().isEmpty()) handle = Reflect.call(owner, "getUniqueId")
            var name = Reflect.call(owner, "getNickName")
            if (name == null) name = Reflect.call(owner, "getNickname")
            arrayOf(DownloadsPlus.text(handle), DownloadsPlus.text(name))
        } catch (_: Throwable) {
            arrayOf(null, null)
        }
    }

    /** The texts of every TextView that is at least partly on screen. */
    private fun shownTexts(view: View, out: MutableList<String>) {
        if (!view.isShown) return
        if (view is TextView) {
            val text = view.text
            if (!text.isNullOrEmpty() && view.getGlobalVisibleRect(Rect())) {
                out.add(text.toString().trim())
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) shownTexts(view.getChildAt(i), out)
        }
    }

    private fun hostName(room: Any): String? {
        val owner = Reflect.call(room, "getOwner")
        for (getter in arrayOf("getNickName", "getNickname")) {
            val name = Reflect.call(owner, getter)
            if (name is String && name.trim().isNotEmpty()) return name.trim()
        }
        return null
    }

    private fun streamOf(room: Any): String? {
        var data = Reflect.call(room, "getMultiStreamData")
        if (data !is String) {
            val pull = Reflect.get(Reflect.get(Reflect.get(room, "streamUrl"), "liveCoreSDKData"), "pullData")
            data = Reflect.get(pull, "streamData")
        }
        return if (data is String && data.contains("flv")) data else null
    }

    private fun copyLink(activity: Activity, url: String?) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("LIVE", url))
        toast(activity, I18n.get(I18n.S.LIVE_REC_COPIED))
    }

    @Synchronized
    private fun start(activity: Activity, option: LiveStreams.Option, host: Array<String?>) {
        if (recorder != null) return
        val next = Recorder(activity, option, host)
        recorder = next
        Thread(next, "tpx-live-record").apply {
            isDaemon = true
            start()
        }
        toast(activity, I18n.get(I18n.S.LIVE_REC_STARTED))
        MAIN.removeCallbacks(TICK)
        MAIN.post(TICK)
    }

    /** Every quality of a stream_data JSON, or its first FLV link if the JSON is not as expected. */
    @JvmStatic
    fun options(data: String): List<LiveStreams.Option> {
        val options = ArrayList<LiveStreams.Option>()
        try {
            val root = JSONObject(data)
            val qualities = root.optJSONObject("data") ?: root
            val keys = qualities.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val quality = qualities.optJSONObject(key) ?: continue
                val main = quality.optJSONObject("main") ?: quality
                val flv = main.optString("flv", null)
                val params = params(main.opt("sdk_params"))
                val size = LiveStreams.resolution(params?.optString("resolution", null))
                val codec = params?.optString("VCodec", null)
                options.add(LiveStreams.Option(key, flv, size[0], size[1], codec))
            }
        } catch (error: Throwable) {
            RuntimeLog.log("LIVE record: stream_data not JSON: ${error.javaClass.simpleName}")
        }
        if (LiveStreams.best(options) == null) {
            val flv = LiveStreams.firstFlv(data)
            if (flv != null) options.add(LiveStreams.Option("", flv, 0, 0, null))
        }
        return options
    }

    private fun params(value: Any?): JSONObject? {
        if (value is JSONObject) return value
        if (value !is String || value.isEmpty()) return null
        return try {
            JSONObject(value)
        } catch (_: Throwable) {
            null
        }
    }

    private fun finished(done: Recorder, app: Context, saved: Boolean) {
        synchronized(LiveRecord::class.java) {
            if (recorder === done) recorder = null
        }
        MAIN.post(Safe.run("LIVE record finished") {
            refresh()
            val message = if (done.interrupted) I18n.S.LIVE_REC_PARTIAL else I18n.S.LIVE_REC_SAVED
            toast(
                app,
                if (saved) String.format(Locale.ROOT, I18n.get(message), done.path)
                else I18n.get(I18n.S.LIVE_REC_FAILED)
            )
        })
    }

    private fun toast(context: Context, message: String) {
        val app = context.applicationContext ?: context
        MAIN.post(Safe.run("LIVE record toast") { Toast.makeText(app, message, Toast.LENGTH_LONG).show() })
    }

    private fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).roundToInt()

    // ---- Recording -----------------------------------------------------------------------

    /** Copies the FLV stream into a pending MediaStore row, then publishes it as MP4, or as FLV if that fails. */
    private class Recorder(activity: Activity, option: LiveStreams.Option, private val host: Array<String?>) : Runnable {
        val owner = WeakReference(activity)
        val app: Context = activity.applicationContext
        val url: String? = option.flv
        val width: Int = option.width
        val height: Int = option.height
        @Volatile var path = ""
        @Volatile var interrupted = false
        val startedAt = SystemClock.elapsedRealtime()
        @Volatile var stoppedAt = 0L
        @Volatile private var stopping = false
        @Volatile private var connection: HttpURLConnection? = null

        fun stop() {
            if (stoppedAt == 0L) stoppedAt = SystemClock.elapsedRealtime()
            stopping = true
            val open = connection
            // A blocked read ends at once when the connection goes away.
            if (open != null) {
                Thread {
                    try {
                        open.disconnect()
                    } catch (_: Throwable) {
                    }
                }.start()
            }
        }

        override fun run() {
            val resolver = app.contentResolver
            var row: Uri? = null
            val copy = LiveStreamCopy()
            var saved = false
            val now = System.currentTimeMillis()
            val time = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date(now))
            val info = DownloadName.Info(host[0], host[1], "LIVE_$time", now)
            try {
                val target = MediaDownload.target(DownloadFormat.Kind.VIDEO, info, now)
                path = target.path
                val conn = open(url)
                connection = conn
                if (stopping) throw IOException("stopped before start")
                row = MediaDownload.pending(resolver, target, name(info, time, now, "flv"), "video/x-flv")
                val flvRow = row ?: throw IOException("MediaStore insert failed")
                val end = copy.transfer(
                    { conn.inputStream },
                    resolver.openOutputStream(flvRow, "w"),
                    { stopping },
                    { SystemClock.elapsedRealtime() - startedAt },
                    { lowOnSpace() }
                )
                if (stoppedAt == 0L) stoppedAt = SystemClock.elapsedRealtime()
                disconnect()
                interrupted = end == LiveStreamCopy.End.NETWORK
                RuntimeLog.log("LIVE record: source ended $end after ${copy.bytes()} bytes")
                val mp4 = mp4(resolver, flvRow, target, name(info, time, now, "mp4"))
                if (mp4 != null) {
                    try {
                        resolver.delete(flvRow, null, null)
                    } catch (_: RuntimeException) {
                    }
                    row = mp4
                }
                val targetRow = row ?: flvRow
                val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                saved = resolver.update(targetRow, publish, null, null) == 1
            } catch (error: Throwable) {
                RuntimeLog.log("LIVE record failed after ${copy.bytes()} bytes: $error")
            } finally {
                val activeRow = row
                if (activeRow != null && !saved) {
                    try {
                        resolver.delete(activeRow, null, null)
                    } catch (_: RuntimeException) {
                    }
                }
                disconnect()
                RuntimeLog.log("LIVE record: ${if (saved) "saved " else "dropped "}${copy.bytes()} bytes")
                finished(this, app, saved)
            }
        }

        private fun name(info: DownloadName.Info, time: String, now: Long, extension: String): String {
            val template = Prefs.text(Prefs.DOWNLOAD_NAME)
            if (template.trim().isEmpty()) return "TikTok_LIVE_$time.$extension"
            val quality = if (width > 0 || height > 0) DownloadFormat.resolution(width, height) else ""
            return DownloadName.file(template, info, DownloadFormat.Kind.VIDEO, quality, 1, 1, time, extension, now, TimeZone.getDefault())
        }

        private fun mp4(resolver: ContentResolver, flv: Uri, target: MediaDownload.Target, name: String): Uri? {
            var row: Uri? = null
            var done = false
            val started = SystemClock.elapsedRealtime()
            return try {
                row = MediaDownload.pending(resolver, target, name, "video/mp4")
                val mp4Row = row ?: return null
                resolver.openFileDescriptor(mp4Row, "rw").use { out ->
                    if (out == null) return null
                    FlvRemux.remux({ resolver.openInputStream(flv) }, out.fileDescriptor, width, height)
                }
                done = true
                RuntimeLog.log("LIVE record: MP4 written in ${SystemClock.elapsedRealtime() - started} ms")
                mp4Row
            } catch (error: Throwable) {
                RuntimeLog.log("LIVE record: kept FLV, MP4 failed: $error")
                null
            } finally {
                val pendingRow = row
                if (!done && pendingRow != null) {
                    try {
                        resolver.delete(pendingRow, null, null)
                    } catch (_: RuntimeException) {
                    }
                }
            }
        }

        private fun disconnect() {
            val open = connection
            if (open != null) {
                try {
                    open.disconnect()
                } catch (_: Throwable) {
                }
            }
        }

        private fun lowOnSpace(): Boolean = try {
            Environment.getExternalStorageDirectory().usableSpace < MIN_FREE
        } catch (_: Throwable) {
            false
        }

        @Throws(IOException::class)
        private fun open(address: String?): HttpURLConnection {
            var current = address
            for (hop in 0..5) {
                if (current == null || !DownloadFormat.webUrl(current)) throw IOException("Unsupported URL")
                val connection = URL(current).openConnection() as HttpURLConnection
                var accepted = false
                try {
                    connection.instanceFollowRedirects = false
                    connection.connectTimeout = 12_000
                    connection.readTimeout = 30_000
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
    }
}
