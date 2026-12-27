package com.eigenlux.roamer.playback

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Modifier

/** Plays videos TikTok muted over a copyright claim. */
object Unmute {
    private const val PLAYER = "com.ss.android.ugc.aweme.feed.controller.PlayerController"
    private const val MUSIC = "com.ss.android.ugc.aweme.music.model.Music"
    private const val MUTE_INFO = "com.ss.android.ugc.aweme.feed.model.AwemeStatus\$VideoMuteInfo"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val SEARCH_MUTE =
        "com.ss.android.ugc.aweme.search.pages.result.common.copyrightmute.core.communicate.SearchCopyrightMuteServiceImpl"
    private const val PULLED = 0
    private const val AVAILABLE = 1

    private val DECIDING: ThreadLocal<IntArray> = ThreadLocal.withInitial { IntArray(1) }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val player = Hooks.findClass(PLAYER, loader)
        val music = Hooks.findClass(MUSIC, loader)
        val muteInfo = Hooks.findClass(MUTE_INFO, loader)
        val aweme = Hooks.findClass(AWEME, loader)
        if (player == null || music == null || muteInfo == null || aweme == null) {
            RuntimeLog.log("unmute: models missing")
            return
        }
        val deciders = hookDecision(player, aweme)
        if (deciders > 0) {
            Hooks.hookAll(music, "getMusicStatus", object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (active() && call.getResult() == PULLED) call.setResult(AVAILABLE)
                }
            })
            Hooks.hookAll(muteInfo, "isMute", object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (active()) call.setResult(false)
                }
            })
        }
        val search = hookSearch(loader, aweme)
        RuntimeLog.log("unmute: player $deciders, search $search")
    }

    private fun active(): Boolean = DECIDING.get()!![0] > 0 && Prefs.on(Prefs.UNMUTE)

    private fun hookDecision(player: Class<*>, aweme: Class<*>): Int {
        val status = HashSet(owners(Discovery.methodsCalling(MUSIC, "getMusicStatus"), PLAYER))
        val mute = owners(Discovery.methodsCalling(MUTE_INFO, "isMute"), PLAYER)
        status.retainAll(mute)
        var count = 0
        for (method in Reflect.methods(player)) {
            val p = method.parameterTypes
            if (!status.contains(method.name) || Modifier.isAbstract(method.modifiers) ||
                method.returnType != Void.TYPE || p.size != 3 || p[0] != aweme ||
                p[2] != Boolean::class.javaPrimitiveType || p[1].isPrimitive
            ) {
                continue
            }
            try {
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        DECIDING.get()!![0]++
                    }

                    override fun after(call: Hooks.Call) {
                        val depth = DECIDING.get()!!
                        if (depth[0] > 0) depth[0]--
                    }
                })
                count++
            } catch (_: Throwable) {
            }
        }
        return count
    }

    private fun owners(hits: List<String>, owner: String): Set<String> {
        val names = HashSet<String>()
        for (hit in hits) {
            val split = hit.indexOf('#')
            if (split > 0 && hit.substring(0, split) == owner) names.add(hit.substring(split + 1))
        }
        return names
    }

    private fun hookSearch(loader: ClassLoader, aweme: Class<*>): Int {
        val service = Hooks.findClass(SEARCH_MUTE, loader) ?: return 0
        var count = 0
        for (method in Reflect.methods(service)) {
            val p = method.parameterTypes
            if (method.returnType != Boolean::class.javaPrimitiveType || p.size != 2 ||
                p[0] != aweme || p[1] != String::class.java || Modifier.isAbstract(method.modifiers)
            ) {
                continue
            }
            try {
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        if (Prefs.on(Prefs.UNMUTE)) call.setResult(false)
                    }
                })
                count++
            } catch (_: Throwable) {
            }
        }
        return count
    }
}
