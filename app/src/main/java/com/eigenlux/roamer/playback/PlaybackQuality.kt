package com.eigenlux.roamer.playback

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.SystemClock
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog

/** Which stream a video plays (H.264, SDR, best/saver per network). */
object PlaybackQuality {
    private val MODELS = arrayOf(
        "com.ss.android.ugc.playerkit.simapicommon.model.SimVideo",
        "com.ss.android.ugc.playerkit.simapicommon.model.SimVideoUrlModel",
    )
    private const val PLAYER_CONFIG = "com.ss.android.ugc.aweme.video.simplayer.PlayerConfigImpl"
    const val AUTO = 0
    const val BEST = 1
    const val SAVER = 2

    @Volatile
    private var metered: Boolean? = null

    @Volatile
    private var checkedAt = 0L

    @JvmStatic
    fun install(loader: ClassLoader) {
        var hooks = 0
        for (name in MODELS) {
            val model = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(model)) {
                val p = method.parameterTypes
                if (method.name != "setBitRate" || p.size != 1 || p[0] != List::class.java) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val list = call.args[0] as? List<*> ?: return
                        call.args[0] = choose(list)
                    }
                })
                hooks++
            }
        }
        val config = Hooks.findClass(PLAYER_CONFIG, loader)
        var hdr = 0
        if (config != null) {
            for (method in Reflect.methods(config)) {
                if (method.name != "isForceHdrOff" || method.returnType != Boolean::class.javaPrimitiveType) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun after(call: Hooks.Call) {
                        if (Prefs.on(Prefs.NO_HDR)) call.setResult(true)
                    }
                })
                hdr++
            }
        }
        RuntimeLog.log("playback quality: lists=$hooks hdr=$hdr")
    }

    private fun choose(gears: List<*>): List<*> {
        val h264 = Prefs.on(Prefs.PREFER_H264)
        val sdr = Prefs.on(Prefs.NO_HDR)
        val mobile = isMetered()
        val mode = if (mobile == null) AUTO else Prefs.number(if (mobile) Prefs.QUALITY_MOBILE else Prefs.QUALITY_WIFI).toInt()
        if (gears.size < 2 || (!h264 && !sdr && mode == AUTO)) return gears
        var kept: List<Any?> = ArrayList(gears)
        if (h264) kept = keep(kept) { number(it, "getCodecType") == 0L }
        if (sdr) kept = keep(kept) { number(it, "getHdrType") == 0L }
        if (mode == BEST || mode == SAVER) {
            var chosen: Any? = null
            for (gear in kept) {
                if (chosen == null) {
                    chosen = gear
                    continue
                }
                var compared = size(gear).compareTo(size(chosen))
                if (compared == 0) compared = number(gear, "getBitRate").compareTo(number(chosen, "getBitRate"))
                if (if (mode == BEST) compared > 0 else compared < 0) chosen = gear
            }
            if (chosen != null) kept = listOf(chosen)
        }
        return if (kept.isEmpty()) gears else kept
    }

    private fun keep(gears: List<Any?>, wanted: (Any?) -> Boolean): List<Any?> {
        val kept = gears.filter(wanted)
        return if (kept.isEmpty()) gears else kept
    }

    private fun size(gear: Any?): Long = number(gear, "getVideoWidth") * number(gear, "getVideoHeight")

    private fun number(gear: Any?, getter: String): Long = (Reflect.call(gear, getter) as? Number)?.toLong() ?: -1L

    @SuppressLint("MissingPermission")
    private fun isMetered(): Boolean? {
        val now = SystemClock.elapsedRealtime()
        if (checkedAt != 0L && now - checkedAt < 5_000L) return metered
        var result: Boolean? = null
        try {
            val context = Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null) as? Context
            if (context != null &&
                context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) == PackageManager.PERMISSION_GRANTED
            ) {
                result = context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered
            }
        } catch (_: ReflectiveOperationException) {
        } catch (_: RuntimeException) {
        }
        metered = result
        checkedAt = now
        return result
    }
}
