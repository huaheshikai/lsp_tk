package com.eigenlux.roamer.playback

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.feed.FeedFilter
import java.lang.reflect.Method

/** Shows the seek bar on every regular video, including clips shorter than 30 seconds. */
object Seekbar {
    private const val AWEME = "com.ss.android.ugc.aweme.feed.model.Aweme"
    private const val FINGERPRINT = "can not show seekbar, state: 1, not in resume"
    private const val ELIGIBLE = "com.golda.patchertiktok.seekbarEligible"
    private val REASON = ThreadLocal<String>()

    @JvmStatic
    fun install(loader: ClassLoader) {
        val aweme = Hooks.findClass(AWEME, loader)
        var decision = 0
        var shortVideo = 0
        var reasons = 0
        for (entry in Discovery.methodsUsing(FINGERPRINT)) {
            val parts = entry.split("#", limit = 2)
            val controller = Hooks.findClass(parts[0], loader)
            if (controller == null || aweme == null) continue
            val shortMethods = ArrayList<Method>()
            for (method in Reflect.methods(controller)) {
                val p = method.parameterTypes
                if (method.name == parts[1] && method.returnType == Boolean::class.javaPrimitiveType &&
                    p.size == 1 && p[0] == aweme
                ) {
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun before(call: Hooks.Call) {
                            REASON.set(null)
                        }

                        override fun after(call: Hooks.Call) {
                            val reason = REASON.get()
                            REASON.remove()
                            if (Prefs.on(Prefs.SEEKBAR) && call.getResult() != true &&
                                SeekbarPolicy.liftable(reason) && eligible(call.args[0])
                            ) {
                                call.setResult(true)
                            }
                        }
                    })
                    reasons += hookReasons(parts[0], parts[1], loader)
                    decision++
                } else if (method.returnType == Int::class.javaPrimitiveType &&
                    p.size == 1 && p[0] == Boolean::class.javaPrimitiveType
                ) {
                    shortMethods.add(method)
                }
            }
            if (shortMethods.size == 1) {
                Hooks.hook(shortMethods[0], object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        val value = call.getResult() as? Int ?: return
                        if (Prefs.on(Prefs.SEEKBAR)) call.setResult(SeekbarPolicy.normalizeShowType(value))
                    }
                })
                shortVideo++
            }
        }
        val showType = hookShowType(loader)
        RuntimeLog.log("seekbar: decision=$decision reasons=$reasons short=$shortVideo showType=$showType")
    }

    private fun hookReasons(controller: String, decision: String, loader: ClassLoader): Int {
        var count = 0
        for (call in Discovery.invokedBy(controller, decision)) {
            val target = call.split("#", limit = 2)
            val owner = Hooks.findClass(target[0], loader)
            if (owner == null || target.size < 2) continue
            for (method in Reflect.methods(owner)) {
                val p = method.parameterTypes
                if (method.name != target[1] || method.returnType != Void.TYPE ||
                    p.isEmpty() || p[0] != String::class.java
                ) {
                    continue
                }
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val msg = call.args[0] as? String ?: return
                        if (msg.startsWith("can not show seekbar")) REASON.set(msg)
                    }
                })
                count++
            }
        }
        return count
    }

    private fun hookShowType(loader: ClassLoader): Int {
        val assem = Hooks.findClass(
            "com.bytedance.tiktok.homepage.mainpagefragment.assem.MainPageSeekAssem",
            loader,
        ) ?: return 0
        var count = 0
        val hooked = ArrayList<Method>()
        for (field in Reflect.fields(assem)) {
            for (method in Reflect.methods(field.type)) {
                val p = method.parameterTypes
                if (method.name != "setSeekBarShowType" || p.size != 1 ||
                    p[0] != Int::class.javaPrimitiveType || hooked.contains(method)
                ) {
                    continue
                }
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val value = call.args[0] as? Int ?: return
                        if (Prefs.on(Prefs.SEEKBAR)) call.args[0] = SeekbarPolicy.normalizeShowType(value)
                    }
                })
                hooked.add(method)
                count++
            }
        }
        return count
    }

    private fun eligible(aweme: Any?): Boolean {
        if (aweme == null) return false
        val cached = Hooks.getExtra(aweme, ELIGIBLE)
        if (cached is Boolean) return cached
        val result = try {
            val awemeType = (Reflect.call(aweme, "getAwemeType") as? Number)?.toInt() ?: 0
            val photo = awemeType == 150 ||
                Reflect.call(aweme, "getPhotoModeImageInfo") != null ||
                Reflect.call(aweme, "getPhotoModeTextInfo") != null
            SeekbarPolicy.shouldForceShow(
                false,
                Reflect.call(aweme, "getVideo") != null,
                FeedFilter.isAd(aweme),
                awemeType == 101,
                photo,
            )
        } catch (_: Throwable) {
            false
        }
        Hooks.setExtra(aweme, ELIGIBLE, result)
        return result
    }
}
