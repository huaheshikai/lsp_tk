package com.eigenlux.roamer.feed

import android.content.Context
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.chat.StreakApi
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Videos already watched, so the feed can leave them out when TikTok sends them again. */
object SeenVideos {
    private const val PLAYER = "com.ss.android.ugc.aweme.feed.controller.PlayerController"
    private const val USER_SERVICE = "com.ss.android.ugc.aweme.framework.services.IUserService"
    private const val LIMIT = 10_000
    private const val UNKNOWN_LENGTH_MS = 2_000L
    private const val MIN_MS = 1_000L
    private const val MAX_MS = 5_000L
    private val IO = Executors.newSingleThreadExecutor { task ->
        Thread(Safe.run("seen videos", task), "tpx-seen").apply { isDaemon = true }
    }

    @Volatile
    private var history: SeenIds? = null
    private val loadPending = AtomicBoolean()

    @Volatile
    private var folder: File? = null

    @Volatile
    private var classLoader: ClassLoader? = null

    @Volatile
    private var users: Any? = null

    @Volatile
    private var account: String? = null

    @Volatile
    private var playing = 0L

    @Volatile
    private var marked = false
    private var appended = 0

    @JvmStatic
    fun install(context: Context, loader: ClassLoader) {
        folder = context.filesDir
        classLoader = loader
        val player = Hooks.findClass(PLAYER, loader)
        var hooks = 0
        if (player != null) {
            for (method in Reflect.methods(player)) {
                val p = method.parameterTypes
                if (method.name != "onPlayProgressChange" || p.size != 3 ||
                    p[0] != String::class.java || p[1] != Long::class.javaPrimitiveType ||
                    p[2] != Long::class.javaPrimitiveType
                ) {
                    continue
                }
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        if (!Prefs.on(Prefs.HIDE_SEEN)) return
                        progress(call.args[0] as? String, call.args[1] as Long, call.args[2] as Long)
                    }
                })
                hooks++
            }
        }
        if (Prefs.on(Prefs.HIDE_SEEN)) requestLoad()
        RuntimeLog.log(if (hooks == 0) "seen videos unavailable: player progress not found" else "seen videos: hooks=$hooks")
    }

    @JvmStatic
    fun seen(aweme: Any?): Boolean {
        val ids = history
        if (ids == null) {
            requestLoad()
            return false
        }
        val id = parseId(Reflect.call(aweme, "getAid"))
        if (id == 0L || id == playing) return false
        return synchronized(ids) { ids.contains(id) }
    }

    private fun requestLoad() {
        if (folder == null || history != null || !loadPending.compareAndSet(false, true)) return
        IO.execute(Safe.run("seen videos") {
            try {
                if (history == null) load()
            } finally {
                loadPending.set(false)
            }
        })
    }

    private fun progress(aid: String?, position: Long, duration: Long) {
        val id = parseId(aid)
        if (id == 0L) return
        if (id != playing) {
            playing = id
            marked = false
        }
        if (marked || !watched(position, duration)) return
        marked = true
        IO.execute(Safe.run("seen videos") {
            val ids = load()
            val added = synchronized(ids) { ids.add(id) }
            if (!added) return@run
            append(id)
        })
    }

    @JvmStatic
    fun watched(position: Long, duration: Long): Boolean {
        if (duration <= 0) return position >= UNKNOWN_LENGTH_MS
        val floor = if (duration < MIN_MS) duration / 2 else MIN_MS
        return position >= maxOf(floor, minOf(MAX_MS, duration / 10))
    }

    private fun parseId(aid: Any?): Long = (aid as? String)?.toLongOrNull() ?: 0L

    private fun load(): SeenIds {
        val current = currentAccount()
        val existing = history
        if (existing != null && current == account) return existing
        history = null
        val ids = SeenIds(LIMIT)
        val file = file(current)
        if (file != null && file.isFile) {
            try {
                DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
                    while (true) ids.add(input.readLong())
                }
            } catch (_: EOFException) {
            } catch (error: Exception) {
                RuntimeLog.log("seen videos: list not read, ${error.javaClass.simpleName}")
            }
        }
        account = current
        appended = 0
        history = ids
        return ids
    }

    private fun append(id: Long) {
        val file = file(account) ?: return
        try {
            DataOutputStream(FileOutputStream(file, true)).use { it.writeLong(id) }
        } catch (_: Exception) {
            return
        }
        if (++appended > LIMIT / 4) compact(file)
    }

    private fun compact(file: File) {
        val ids = history?.toArray() ?: return
        val temp = File("${file.path}.tmp")
        try {
            DataOutputStream(BufferedOutputStream(FileOutputStream(temp, false))).use { out ->
                for (id in ids) out.writeLong(id)
            }
        } catch (_: Exception) {
            return
        }
        if (temp.renameTo(file)) appended = 0
    }

    @JvmStatic
    fun clear() {
        IO.execute(Safe.run("seen videos") {
            val ids = load()
            synchronized(ids) { ids.clear() }
            file(account)?.delete()
            appended = 0
        })
    }

    @JvmStatic
    fun size(): Int {
        val ids = history ?: return 0
        return synchronized(ids) { ids.size() }
    }

    private fun file(owner: String?): File? {
        val dir = folder ?: return null
        return if (owner == null) null else File(dir, "tpx_seen_$owner.bin")
    }

    private fun currentAccount(): String {
        try {
            if (users == null) users = StreakApi.service(classLoader, USER_SERVICE)
            val id = Reflect.call(users, "getCurrentUserID")
            if (id is String && id.matches(Regex("\\d+")) && id != "0") return id
        } catch (_: Throwable) {
        }
        return "guest"
    }
}
