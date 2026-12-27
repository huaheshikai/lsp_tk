package com.eigenlux.roamer.playback

import android.app.Activity
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.view.Display
import android.view.Surface
import android.view.SurfaceControl
import android.view.Window
import android.view.WindowManager
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import java.util.Collections
import kotlin.math.abs
import kotlin.math.roundToInt

/** Holds the screen at the chosen refresh rate while TikTok is in front. */
object RefreshRate {
    private const val APPLIED = "tpx_refresh_rate"
    private const val LOWEST = 48f
    private val HOOKED: MutableSet<Class<*>> = Collections.synchronizedSet(HashSet())

    @Volatile
    private var cached: List<Display.Mode>? = null

    @Volatile
    private var cachedAt = 0L

    @JvmStatic
    fun install() {
        hookSetAttributes(Window::class.java)
        Hooks.findAndHook(Activity::class.java, "onResume", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val window = (call.thisObject as? Activity)?.window ?: return
                hookSetAttributes(window.javaClass)
                if (chosen() <= 0 && Hooks.getExtra(window, APPLIED) == null) return
                val params = window.attributes
                adjust(window, params)
                window.attributes = params
            }
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Hooks.hookAll(Surface::class.java, "setFrameRate", object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (chosen() > 0 && call.args.isNotEmpty() && call.args[0] is Float) call.args[0] = 0f
                }
            })
            Hooks.hookAll(SurfaceControl.Transaction::class.java, "setFrameRate", object : Hooks.Hook() {
                override fun before(call: Hooks.Call) {
                    if (chosen() > 0 && call.args.size > 1 && call.args[1] is Float) call.args[1] = 0f
                }
            })
        }
    }

    private fun hookSetAttributes(type: Class<*>) {
        val method = try {
            type.getMethod("setAttributes", WindowManager.LayoutParams::class.java)
        } catch (_: NoSuchMethodException) {
            return
        } catch (_: LinkageError) {
            return
        }
        if (!HOOKED.add(method.declaringClass)) return
        Hooks.hook(method, object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                val window = call.thisObject as? Window ?: return
                val params = call.args[0] as? WindowManager.LayoutParams ?: return
                adjust(window, params)
            }
        })
    }

    private fun chosen(): Long = Prefs.number(Prefs.REFRESH_RATE)

    private fun adjust(window: Window, params: WindowManager.LayoutParams) {
        val rate = chosen()
        if (rate <= 0) {
            if (Hooks.getExtra(window, APPLIED) == null) return
            Hooks.setExtra(window, APPLIED, null)
            params.preferredDisplayModeId = 0
            params.preferredRefreshRate = 0f
            range(params, 0f)
            return
        }
        val mode = mode(window.context, rate) ?: return
        val hz = mode.refreshRate
        params.preferredDisplayModeId = mode.modeId
        params.preferredRefreshRate = hz
        range(params, hz)
        Hooks.setExtra(window, APPLIED, true)
    }

    private fun range(params: WindowManager.LayoutParams, hz: Float) {
        for (name in arrayOf("preferredMinDisplayRefreshRate", "preferredMaxDisplayRefreshRate")) {
            try {
                WindowManager.LayoutParams::class.java.getField(name).setFloat(params, hz)
            } catch (_: ReflectiveOperationException) {
            } catch (_: RuntimeException) {
            }
        }
    }

    @JvmStatic
    fun rates(context: Context?): List<Int> {
        val rates = ArrayList<Int>()
        for (mode in modes(context)) {
            val hz = mode.refreshRate.roundToInt()
            if (!rates.contains(hz)) rates.add(hz)
        }
        rates.sortDescending()
        return rates
    }

    private fun mode(context: Context?, rate: Long): Display.Mode? {
        var best: Display.Mode? = null
        for (mode in modes(context)) {
            val distance = abs(mode.refreshRate - rate)
            if (distance < 1.5f && (best == null || distance < abs(best.refreshRate - rate))) best = mode
        }
        return best
    }

    private fun modes(context: Context?): List<Display.Mode> {
        val now = SystemClock.elapsedRealtime()
        val recent = cached
        if (recent != null && now - cachedAt < 5_000L) return recent
        val read = readModes(context)
        if (read.isNotEmpty()) {
            cached = read
            cachedAt = now
        }
        return read
    }

    private fun readModes(context: Context?): List<Display.Mode> {
        val modes = ArrayList<Display.Mode>()
        try {
            val displays = context?.getSystemService(DisplayManager::class.java)
            val display = displays?.getDisplay(Display.DEFAULT_DISPLAY) ?: return modes
            val current = display.mode
            for (mode in display.supportedModes) {
                if (mode.physicalWidth == current.physicalWidth &&
                    mode.physicalHeight == current.physicalHeight &&
                    mode.refreshRate >= LOWEST
                ) {
                    modes.add(mode)
                }
            }
        } catch (_: RuntimeException) {
        }
        return modes
    }
}
