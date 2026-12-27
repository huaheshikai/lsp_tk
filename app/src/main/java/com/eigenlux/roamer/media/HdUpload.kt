package com.eigenlux.roamer.media

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Uploads in HD, as if "Upload HD" were switched on for every post. TikTok's choice is read by
 * three static methods of one class, next to the remembered switch (USER_HD_VIDEO_SWITCH_SETTING):
 * the decision for the current upload speed, the same choice as text for TikTok's statistics, and
 * "is it switched on". All three answer "on"; TikTok still checks whether the video can be HD, picks
 * the size and bitrate, and its server may compress the video again. Install after Discovery.init.
 */
object HdUpload {
    private const val KEY = "USER_HD_VIDEO_SWITCH_SETTING"
    private const val SETTINGS = "com.ss.android.vesdk.VEVideoEncodeSettings"

    /** Bitrate choices in Mbit/s; 0 keeps TikTok's own (about 4 Mbit/s for 1080p). Past 30 the server's re-encode keeps nothing more. */
    @JvmField
    val CHOICES = intArrayOf(0, 12, 20, 30)

    @JvmStatic
    fun install(loader: ClassLoader?) {
        // Only the methods that read the switch itself; their class has other () -> boolean settings.
        val owners = HashMap<String, MutableSet<String>>()
        for (hit in Discovery.methodsUsing(KEY)) {
            val split = hit.indexOf('#')
            if (split > 0) owners.getOrPut(hit.substring(0, split)) { HashSet() }.add(hit.substring(split + 1))
        }
        var hooks = 0
        val readers = ArrayList<String>()
        for ((name, methodNames) in owners) {
            val owner = Hooks.findClass(name, loader) ?: continue
            val decisions = ArrayList<Method>()
            val labels = ArrayList<Method>()
            val switches = ArrayList<Method>()
            for (method in Reflect.methods(owner)) {
                if (!Modifier.isStatic(method.modifiers) || !methodNames.contains(method.name)) continue
                val p = method.parameterTypes
                if (p.size == 1 && p[0] == Long::class.javaPrimitiveType && method.returnType == Boolean::class.javaPrimitiveType) {
                    decisions.add(method)
                } else if (p.size == 1 && p[0] == Long::class.javaPrimitiveType && method.returnType == String::class.java) {
                    labels.add(method)
                } else if (p.isEmpty() && method.returnType == Boolean::class.javaPrimitiveType) {
                    switches.add(method)
                }
            }
            // Exactly one of each, or nothing: a half-changed choice would disagree with itself.
            if (decisions.size != 1 || labels.size != 1 || switches.size != 1) continue
            val decision = decisions[0]
            val label = labels[0]
            val switched = switches[0]
            hook(decision, true)
            readers.addAll(Discovery.methodsCalling(name, decision.name))
            hook(label, "1")
            hook(switched, true)
            hooks += 3
        }
        RuntimeLog.log("hd upload: owners=${owners.size} hooks=$hooks, bitrate=${installBitrate(loader, readers)}")
    }

    /**
     * Higher bitrate: TikTok builds the encoder settings for a post in methods that read the HD
     * choice and return those settings; the bitrate floors go into what they return, whichever
     * editor then encodes with them.
     */
    private fun installBitrate(loader: ClassLoader?, readers: List<String>): Int {
        val settings = Hooks.findClass(SETTINGS, loader) ?: return 0
        val builders = HashSet<Class<*>>()
        for (hit in readers) {
            val split = hit.indexOf('#')
            val owner = if (split > 0) Hooks.findClass(hit.substring(0, split), loader) else null
            if (owner != null) builders.add(owner)
        }
        var hooks = 0
        for (builder in builders) {
            for (method in Reflect.methods(builder)) {
                if (method.returnType != settings || Modifier.isAbstract(method.modifiers)) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun after(param: Hooks.Call) {
                        val mbps = Prefs.number(Prefs.HD_BITRATE)
                        val result = param.getResult()
                        if (!Prefs.on(Prefs.HD_UPLOAD) || mbps <= 0 || result == null) return
                        boost(result, mbps.toInt())
                    }
                })
                hooks++
            }
        }
        return hooks
    }

    /** Bitrate floors for both encoders; the software one gets a matching quality (lower CRF is better). */
    private fun boost(settings: Any, mbps: Int) {
        val bps = mbps * 1_000_000
        val max = bps + bps / 4L
        val crf = if (mbps >= 30) 16 else if (mbps >= 20) 17 else 18
        raise(settings, "bps", bps.toLong())
        raise(settings, "HwBps", bps.toLong())
        raise(settings, "swMaxrate", max)
        lower(settings, "swCRF", crf)
        // TikTok's JSON presets would put its own bitrate back.
        set(settings, "ignoreJsonBitrate", true)
        val compile = Reflect.get(settings, "mVideoCompileEncodeSetting")
        raise(Reflect.get(compile, "mHWEncodeSetting"), "mBitrate", bps.toLong())
        val software = Reflect.get(compile, "mSWEncodeSetting")
        raise(software, "mBps", bps.toLong())
        raise(software, "mMaxRate", max)
        lower(software, "mCrf", crf)
    }

    private fun raise(target: Any?, name: String, floor: Long) {
        val field = if (target == null) null else Reflect.field(target.javaClass, name) ?: return
        if (field == null) return
        try {
            if (field.type == Int::class.javaPrimitiveType && field.getInt(target) < floor) field.setInt(target, floor.toInt())
            else if (field.type == Long::class.javaPrimitiveType && field.getLong(target) < floor) field.setLong(target, floor)
        } catch (_: Throwable) {
            // Left as TikTok set it.
        }
    }

    private fun lower(target: Any?, name: String, ceiling: Int) {
        val field = if (target == null) null else Reflect.field(target.javaClass, name) ?: return
        if (field == null || field.type != Int::class.javaPrimitiveType) return
        try {
            val value = field.getInt(target)
            if (value > ceiling) field.setInt(target, ceiling)
        } catch (_: Throwable) {
            // Left as TikTok set it.
        }
    }

    private fun set(target: Any, name: String, value: Boolean) {
        val field = Reflect.field(target.javaClass, name) ?: return
        if (field.type != Boolean::class.javaPrimitiveType) return
        try {
            field.setBoolean(target, value)
        } catch (_: Throwable) {
            // Left as TikTok set it.
        }
    }

    private fun hook(method: Method, value: Any) {
        Hooks.hook(method, object : Hooks.Hook() {
            override fun after(param: Hooks.Call) {
                if (Prefs.on(Prefs.HD_UPLOAD)) param.setResult(value)
            }
        })
    }
}
