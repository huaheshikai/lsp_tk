package com.eigenlux.roamer.media

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Modifier

/**
 * Photo posts in the best copy TikTok's server has. Each photo comes with its display copy and a
 * list of other sizes (bitrate_images); TikTok usually shows a middle one picked for the network.
 * Before TikTok turns a post's photos into what it displays (the converter that logs
 * "computeSinglePhotoModeImage position : "), the largest copy within 8 megapixels and 4096 px
 * on the long side becomes the display copy, and the network pick follows it. Saving a photo then
 * gets that copy too.
 */
object PhotoQuality {
    private const val CONVERTER = "computeSinglePhotoModeImage position : "
    private const val INFO = "com.ss.android.ugc.aweme.feed.model.PhotoModeImageInfo"
    private const val DONE = "com.golda.patchertiktok.photoBest"
    private const val MAX_PIXELS = 8_000_000L
    private const val MAX_SIDE = 4096

    @JvmStatic
    fun install(loader: ClassLoader?) {
        val info = Hooks.findClass(INFO, loader) ?: return
        var hooks = 0
        for (hit in Discovery.methodsUsing(CONVERTER)) {
            val owner = Hooks.findClass(hit.split("#", limit = 2)[0], loader) ?: continue
            for (method in Reflect.methods(owner)) {
                val p = method.parameterTypes
                if (!Modifier.isStatic(method.modifiers) || p.isEmpty() || p[0] != info) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(param: Hooks.Call) {
                        if (Prefs.on(Prefs.PHOTO_BEST)) upgrade(param.args[0])
                    }
                })
                hooks++
            }
        }
        RuntimeLog.log("photo quality: converters=$hooks")
    }

    private fun upgrade(info: Any?) {
        val images = Reflect.call(info, "getImageList") as? List<*> ?: return
        for (image in images) {
            if (image == null || Hooks.getExtra(image, DONE) != null) continue
            Hooks.setExtra(image, DONE, true)
            val display = Reflect.get(image, "displayImageNoWatermark")
            var best = display
            var bestPixels = pixels(display)
            val copies = Reflect.get(image, "bitrateImages")
            if (copies is List<*>) {
                for (copy in copies) {
                    val url = Reflect.get(copy, "image")
                    val size = pixels(url)
                    if (size > bestPixels && fits(url)) {
                        best = url
                        bestPixels = size
                    }
                }
            }
            if (best === display || best == null) continue
            set(image, "displayImageNoWatermark", best)
            if (Reflect.get(image, "targetMultiRateImageUrl") != null) set(image, "targetMultiRateImageUrl", best)
        }
    }

    private fun pixels(url: Any?): Long {
        val width = Reflect.call(url, "getWidth")
        val height = Reflect.call(url, "getHeight")
        val list = Reflect.call(url, "getUrlList")
        if (width !is Int || height !is Int || list !is List<*> || list.isEmpty()) return 0
        return width.toLong() * height.toLong()
    }

    private fun fits(url: Any?): Boolean {
        val width = Reflect.call(url, "getWidth") as Int
        val height = Reflect.call(url, "getHeight") as Int
        return maxOf(width, height) <= MAX_SIDE && width.toLong() * height.toLong() <= MAX_PIXELS
    }

    private fun set(target: Any, name: String, value: Any) {
        val field = Reflect.field(target.javaClass, name) ?: return
        if (!field.type.isInstance(value)) return
        try {
            field.set(target, value)
        } catch (_: IllegalAccessException) {
            // Left as TikTok chose.
        }
    }
}
