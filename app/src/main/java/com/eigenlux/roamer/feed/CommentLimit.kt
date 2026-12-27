package com.eigenlux.roamer.feed

import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.reflect.Field

/** Lifts the length limit of the comment box. */
object CommentLimit {
    private const val CONFIG = "com.ss.android.ugc.aweme.comment.commentlist.ui.CommentCharLimitConfig"
    private const val LIMIT = 100_000
    private const val FILLED_IN_MS = 1_000L
    private val MAIN = Handler(Looper.getMainLooper())

    @JvmStatic
    fun install(loader: ClassLoader) {
        val config = Hooks.findClass(CONFIG, loader)
        val limit = config?.let { Reflect.field(it, "charLimit") }
        if (config == null || limit == null) {
            RuntimeLog.log("comment limit unavailable: limit not found")
            return
        }
        val hooks = Hooks.hookConstructors(config, object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.COMMENT_NO_LIMIT)) return
                val made = call.thisObject ?: return
                lift(limit, made)
                MAIN.postDelayed(Safe.run("comment limit") { lift(limit, made) }, FILLED_IN_MS)
            }
        })
        RuntimeLog.log("comment limit: hooks=$hooks")
    }

    private fun lift(limit: Field, config: Any) {
        try {
            limit.setInt(config, LIMIT)
        } catch (error: IllegalAccessException) {
            RuntimeLog.log("comment limit failed: $error")
        } catch (error: IllegalArgumentException) {
            RuntimeLog.log("comment limit failed: $error")
        }
    }
}
