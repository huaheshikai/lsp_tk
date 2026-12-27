package com.eigenlux.roamer.feed

import android.os.Looper
import android.view.View
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.media.DownloadSheet
import com.golda.patchertiktok.FlagDot
import com.golda.patchertiktok.RegionCard
import com.golda.patchertiktok.RegionFlag
import com.golda.patchertiktok.Views
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import kotlin.math.roundToInt

/** Long-press the date on 48.x. Preserve an existing tap and any action on the flag. */
class VideoInfoTap private constructor(label: TextView) :
    View.OnClickListener,
    View.OnLongClickListener,
    View.OnAttachStateChangeListener,
    Runnable {

    private val target = WeakReference(label)
    private var owner: WeakReference<Any>? = null
    private var bound: WeakReference<Any>? = null
    private var current: Method? = null
    private var date = ""
    private var open = false
    private var addedTap = false

    override fun run() {
        if (Prefs.on(Prefs.VIDEO_INFO)) return
        val view = target.get()
        if (view == null) Prefs.unlisten(this)
        else if (Looper.myLooper() == Looper.getMainLooper()) clear(view)
        else view.post { if (!Prefs.on(Prefs.VIDEO_INFO)) clear(view) }
    }

    override fun onViewAttachedToWindow(view: View) {}

    override fun onViewDetachedFromWindow(view: View) {
        clear(view)
    }

    private fun clear(view: View) {
        Prefs.unlisten(this)
        view.removeOnAttachStateChangeListener(this)
        if (Hooks.getExtra(view, KEY) !== this) return
        Hooks.setExtra(view, KEY, null)
        val listeners = Reflect.get(view, "mListenerInfo")
        if (Reflect.get(listeners, "mOnLongClickListener") === this) {
            view.setOnLongClickListener(null)
            view.isLongClickable = false
        }
        if (addedTap && Reflect.get(listeners, "mOnClickListener") === this) {
            view.setOnClickListener(null)
            view.isClickable = false
        }
    }

    override fun onLongClick(view: View): Boolean {
        if (open || !Prefs.on(Prefs.VIDEO_INFO)) return false
        onClick(view)
        return open
    }

    override fun onClick(view: View) {
        if (open || !Prefs.on(Prefs.VIDEO_INFO) || !view.isShown || Hooks.getExtra(view, KEY) !== this) return
        try {
            val label = target.get()
            if (label !== view || date != RegionFlag.without(label.text.toString())) return
            val post = bound?.get() ?: return
            val panel = owner?.get() ?: return
            val reader = current ?: return
            if (reader.invoke(panel) !== post) return
            val activity = Views.activity(view.context)
            if (activity == null || activity.isFinishing || activity.isDestroyed) return
            val facts = VideoInfo.read(post, view.resources.configuration.locales[0], System.currentTimeMillis())
            if (facts.isEmpty()) return
            val density = view.resources.displayMetrics.density
            val rows = ArrayList<DownloadSheet.Row>(facts.size)
            for (fact in facts) {
                val row = DownloadSheet.Row(I18n.get(fact.name), fact.value, null, 0, false)
                row.arrow = false
                if (fact.flag != null) {
                    row.image = FlagDot(fact.flag, (18 * density).roundToInt())
                }
                rows.add(row)
            }
            open = true
            DownloadSheet.showFacts(
                activity,
                rows,
                { index -> RegionCard.copy(activity, facts[index].copy) },
                { open = false },
            )
        } catch (_: ReflectiveOperationException) {
            open = false
        } catch (_: LinkageError) {
            open = false
        } catch (_: RuntimeException) {
            open = false
        }
    }

    companion object {
        private const val KEY = "com.golda.patchertiktok.videoInfo"

        @JvmStatic
        fun bind(label: TextView, panel: Any, reader: Method?, post: Any?) {
            if (!Prefs.on(Prefs.VIDEO_INFO) || !label.isAttachedToWindow || post == null || reader == null) return
            val date = RegionFlag.without(label.text.toString())
            if (!FeedDate.hasContent(date)) return
            val old = Hooks.getExtra(label, KEY)
            val tap: VideoInfoTap
            if (old is VideoInfoTap) {
                tap = old
            } else {
                if (label.isLongClickable || label.isTextSelectable ||
                    Reflect.get(Reflect.get(label, "mListenerInfo"), "mOnLongClickListener") != null
                ) {
                    return
                }
                tap = VideoInfoTap(label)
                Hooks.setExtra(label, KEY, tap)
                tap.addedTap = !label.isClickable && !label.hasOnClickListeners() && label.movementMethod == null
                if (tap.addedTap) label.setOnClickListener(tap)
                label.setOnLongClickListener(tap)
                label.addOnAttachStateChangeListener(tap)
                Prefs.listen(tap)
            }
            tap.owner = WeakReference(panel)
            tap.bound = WeakReference(post)
            tap.current = reader
            tap.date = date
        }

        @JvmStatic
        fun boundTo(label: TextView?, post: Any?): Boolean {
            if (label == null || !label.isAttachedToWindow || !label.isShown || !label.isLongClickable) return false
            val tap = Hooks.getExtra(label, KEY) as? VideoInfoTap ?: return false
            return tap.bound?.get() === post && tap.date == RegionFlag.without(label.text.toString())
        }
    }
}
