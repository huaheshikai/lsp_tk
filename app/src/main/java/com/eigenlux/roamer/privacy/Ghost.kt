package com.eigenlux.roamer.privacy

import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.feed.StoriesSeen
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets

/**
 * Invisible mode: blocks story/highlight/profile/post view reports, online heartbeats, and typing status.
 */
object Ghost {
    private const val INTERCEPTOR = "com.bytedance.retrofit2.CallServerInterceptor"
    private const val REQUEST = "com.bytedance.retrofit2.client.Request"
    private const val STATS = "/aweme/v1/aweme/stats/"
    private const val PROFILE_VIEW = "/profile/view_record/add"
    private const val STORY_VIEW = "/story/view/report"
    private const val CHECKED = "com.golda.patchertiktok.ghostChecked"
    private const val ONLINE_REPORT = "/activity_status/report"
    private const val ONLINE_FETCH = "/activity_status/fetch"
    private const val TYPING = "com.ss.android.ugc.aweme.im.typingindicator.timer.TypingStatusSenderTimer"
    private const val PLAY_AREA = "com.ss.android.ugc.aweme.story.feed.immersive.component.StoryImmersivePlayAreaComponent"
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"

    @Volatile
    private var viewerHighlight = false

    @Volatile
    private var highlightsKnown = false

    @JvmStatic
    fun install(loader: ClassLoader) {
        val interceptor = Hooks.findClass(INTERCEPTOR, loader)
        val request = Hooks.findClass(REQUEST, loader)
        if (interceptor == null || request == null) {
            RuntimeLog.log("invisible mode unavailable: network classes not found")
            return
        }
        var hooks = 0
        for (method in Reflect.methods(interceptor)) {
            val at = method.parameterTypes.indexOfFirst { it == request }
            if (at < 0) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (!Prefs.on(Prefs.GHOST_STORIES) && !Prefs.on(Prefs.GHOST_HIGHLIGHTS) &&
                        !Prefs.on(Prefs.GHOST_PROFILE) && !Prefs.on(Prefs.GHOST_POSTS) &&
                        !Prefs.on(Prefs.GHOST_ONLINE)
                    ) {
                        return
                    }
                    val req = call.args[at] ?: return
                    if (Hooks.getExtra(req, CHECKED) != null) return
                    Hooks.setExtra(req, CHECKED, true)
                    if (reveals(req)) call.setThrowable(IOException("cancelled by TiktokPatchXposed"))
                    else if (Prefs.on(Prefs.GHOST_ONLINE)) quietFetch(req)
                }
            })
            hooks++
        }
        RuntimeLog.log(
            "invisible mode: hooks=$hooks, typing=${installTyping(loader)}, highlights=${installHighlights(loader)}",
        )
    }

    private fun installHighlights(loader: ClassLoader): Int {
        val area = Hooks.findClass(PLAY_AREA, loader)
        val aweme = Hooks.findClass(AWEME, loader)
        if (area == null || aweme == null) return 0
        var count = 0
        for (method in Reflect.methods(area)) {
            val p = method.parameterTypes
            if (p.size != 2 || p[0] != Int::class.javaPrimitiveType || p[1] != aweme ||
                method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)
            ) {
                continue
            }
            if (Hooks.tryHook(method, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        val shell = call.args[1] ?: return
                        viewerHighlight = Reflect.get(shell, "storyHighlightInfo") != null
                    }
                })
            ) {
                count++
            }
        }
        highlightsKnown = count > 0
        return count
    }

    private fun hidesStory(): Boolean {
        val stories = Prefs.on(Prefs.GHOST_STORIES)
        val highlights = Prefs.on(Prefs.GHOST_HIGHLIGHTS)
        if (stories == highlights) return stories
        if (!highlightsKnown) return true
        return if (viewerHighlight) highlights else stories
    }

    private fun installTyping(loader: ClassLoader): Int {
        val timer = Hooks.findClass(TYPING, loader) ?: return 0
        var count = 0
        for (method in Reflect.methods(timer)) {
            val p = method.parameterTypes
            if (p.size != 1 || p[0] != String::class.java ||
                method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)
            ) {
                continue
            }
            Hooks.hook(method, object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (Prefs.on(Prefs.GHOST_TYPING)) call.setResult(null)
                }
            })
            count++
        }
        return count
    }

    private fun quietFetch(request: Any) {
        val path = Reflect.call(request, "getPath") as? String ?: return
        if (!path.contains(ONLINE_FETCH)) return
        val url = Reflect.get(request, "url") as? String ?: return
        if (!url.contains("fetch_as_report=")) return
        val quiet = url.replace(Regex("([?&])fetch_as_report=[^&]*&?"), "$1").replace(Regex("[?&]$"), "")
        try {
            Reflect.field(request.javaClass, "url")?.set(request, quiet)
            Reflect.field(request.javaClass, "uri")?.set(request, null)
        } catch (_: Throwable) {
        }
    }

    private fun reveals(request: Any): Boolean {
        val path = Reflect.call(request, "getPath") as? String ?: return false
        if (Prefs.on(Prefs.GHOST_PROFILE) && path.contains(PROFILE_VIEW)) return true
        if (Prefs.on(Prefs.GHOST_ONLINE) && path.contains(ONLINE_REPORT)) return true
        if (path.contains(STORY_VIEW)) {
            val url = Reflect.get(request, "url")
            return hideStory(param("&${body(request)}&${if (url is String) url else ""}", "story_id"))
        }
        if (!path.contains(STATS)) return false
        val body = "&${body(request)}"
        if ((body.contains("&story_consumption_type=") || body.contains("&user_story_version=")) &&
            hideStory(param(body, "item_id"))
        ) {
            return true
        }
        return Prefs.on(Prefs.GHOST_POSTS) && (body.contains("&follow_status=1") || body.contains("&follow_status=2"))
    }

    private fun hideStory(id: String?): Boolean {
        if (!hidesStory()) return false
        StoriesSeen.mark(id)
        return true
    }

    private fun param(text: String, key: String): String? {
        var at = text.indexOf("&$key=")
        if (at < 0) at = text.indexOf("?$key=")
        if (at < 0) return null
        val start = at + key.length + 2
        val end = text.indexOf('&', start)
        return text.substring(start, if (end < 0) text.length else end)
    }

    private fun body(request: Any): String {
        val body = Reflect.call(request, "getBody") ?: return ""
        return try {
            val write = body.javaClass.getMethod("writeTo", OutputStream::class.java)
            val out = ByteArrayOutputStream()
            write.invoke(body, out)
            String(out.toByteArray(), StandardCharsets.UTF_8)
        } catch (_: Throwable) {
            ""
        }
    }
}
