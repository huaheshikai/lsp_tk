package com.eigenlux.roamer.feed

import android.content.Context
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors

/**
 * Stories watched with their views hidden still count as watched on this phone.
 */
object StoriesSeen {
    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val METADATA = "com.ss.android.ugc.aweme.profile.model.UserAllStoryMetadata"
    private const val FILE = "tpx_stories_seen"
    private const val LIMIT = 2_000
    private val IO = Executors.newSingleThreadExecutor { task ->
        Thread(Safe.run("stories seen", task), "tpx-stories").apply { isDaemon = true }
    }
    private val SEEN = SeenIds(LIMIT)

    @Volatile
    private var file: File? = null
    private var appended = 0

    @JvmStatic
    fun install(context: Context, loader: ClassLoader) {
        file = File(context.filesDir, FILE)
        IO.execute(Safe.run("stories seen", ::load))
        val user = Hooks.findClass(USER, loader)
        val metadata = Hooks.findClass(METADATA, loader)
        if (user == null || metadata == null) {
            RuntimeLog.log("stories seen unavailable: story metadata not found")
            return
        }
        var hooks = Hooks.hookAll(user, "getAllStoryMetadata", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                correct(call.getResult())
            }
        })
        hooks += Hooks.hookAll(metadata, "version", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                correct(call.thisObject)
            }
        })
        RuntimeLog.log("stories seen: hooks=$hooks")
    }

    @JvmStatic
    fun mark(id: String?) {
        if (id == null) return
        val value = id.trim().toLongOrNull() ?: return
        val added = synchronized(SEEN) { SEEN.add(value) }
        if (added) IO.execute(Safe.run("stories seen") { append(value) })
    }

    private fun active(): Boolean {
        if (!Prefs.on(Prefs.GHOST_STORIES) && !Prefs.on(Prefs.GHOST_HIGHLIGHTS)) return false
        return synchronized(SEEN) { SEEN.size() > 0 }
    }

    private fun correct(metadata: Any?) {
        if (metadata == null || !active()) return
        val list = Reflect.get(metadata, "storyLiteMetadata") as? List<*> ?: return
        for (story in list) {
            if (story == null || Reflect.getBoolean(story, "viewed")) continue
            val id = Reflect.get(story, "itemID") as? Long ?: continue
            val seen = synchronized(SEEN) { SEEN.contains(id) }
            if (!seen) continue
            val viewed = Reflect.field(story.javaClass, "viewed")
            try {
                viewed?.setBoolean(story, true)
            } catch (_: IllegalAccessException) {
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    private fun load() {
        val current = file ?: return
        if (!current.isFile) return
        try {
            DataInputStream(BufferedInputStream(FileInputStream(current))).use { input ->
                while (true) {
                    val id = input.readLong()
                    synchronized(SEEN) { SEEN.add(id) }
                }
            }
        } catch (_: EOFException) {
        } catch (error: Exception) {
            RuntimeLog.log("stories seen: list not read, ${error.javaClass.simpleName}")
        }
    }

    private fun append(id: Long) {
        val current = file ?: return
        try {
            DataOutputStream(FileOutputStream(current, true)).use { it.writeLong(id) }
        } catch (_: Exception) {
            return
        }
        if (++appended > LIMIT / 2) compact(current)
    }

    private fun compact(current: File) {
        val ids = synchronized(SEEN) { SEEN.toArray() }
        val temp = File("${current.path}.tmp")
        try {
            DataOutputStream(FileOutputStream(temp, false).buffered()).use { out ->
                for (id in ids) out.writeLong(id)
            }
        } catch (_: Exception) {
            return
        }
        if (temp.renameTo(current)) appended = 0
    }
}
