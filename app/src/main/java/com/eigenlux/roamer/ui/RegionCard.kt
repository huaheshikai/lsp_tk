package com.eigenlux.roamer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.TextView
import android.widget.Toast
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.feed.AuthorRegion
import com.eigenlux.roamer.feed.PostRegion
import com.eigenlux.roamer.media.DownloadSheet
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object RegionCard {
    private const val SOURCE = "com.golda.patchertiktok.regionSource"
    private const val TAP = "com.golda.patchertiktok.regionTap"

    private class Source(val region: String, user: Any?, aweme: Any?, comment: Any?) {
        val user = WeakReference(user)
        val aweme = WeakReference(aweme)
        val comment = WeakReference(comment)
    }

    private class Entry(
        val title: String,
        val detail: String,
        val icon: Glyph.Kind,
        val tile: Int,
        val flag: String?,
        val copy: String
    )

    @JvmStatic
    fun attach(label: TextView?, region: String?, user: Any?, aweme: Any?, comment: Any?) {
        if (label == null) return
        val resolved = code(region)
        if (resolved == null || !Prefs.on(Prefs.REGION_DETAILS)) {
            clear(label)
            return
        }
        Hooks.setExtra(label, SOURCE, Source(resolved, user, aweme, comment))
        listen(label)
    }

    @JvmStatic
    fun clear(label: TextView) {
        if (Hooks.getExtra(label, SOURCE) != null) Hooks.setExtra(label, SOURCE, null)
    }

    private fun listen(label: TextView) {
        val current = Reflect.get(Reflect.get(label, "mListenerInfo"), "mOnTouchListener")
        if (current is FlagTap) return
        if (current == null && Hooks.getExtra(label, TAP) != null) return
        Hooks.setExtra(label, TAP, true)
        label.setOnTouchListener(FlagTap(current as? View.OnTouchListener))
    }

    private class FlagTap(private val previous: View.OnTouchListener?) : View.OnTouchListener {
        private var tracking = false
        private var still = false
        private var downX = 0f
        private var downY = 0f

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            try {
                if (handle(view as TextView, event)) return true
            } catch (error: Throwable) {
                tracking = false
                Safe.log("region card", error)
            }
            return previous != null && previous.onTouch(view, event)
        }

        private fun handle(label: TextView, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    tracking = Prefs.on(Prefs.AUTHOR_REGION) && Prefs.on(Prefs.REGION_DETAILS) &&
                        Hooks.getExtra(label, SOURCE) != null && onFlag(label, event.x, event.y)
                    still = tracking
                    downX = event.x
                    downY = event.y
                    return tracking
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return false
                    val slop = ViewConfiguration.get(label.context).scaledTouchSlop
                    if (abs(event.x - downX) > slop || abs(event.y - downY) > slop) still = false
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (!tracking) return false
                    tracking = false
                    if (still) open(label)
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (!tracking) return false
                    tracking = false
                    return true
                }
                else -> return tracking
            }
        }
    }

    private fun onFlag(label: TextView, x: Float, y: Float): Boolean {
        val layout = label.layout ?: return false
        val text = layout.text?.toString() ?: return false
        val start = RegionFlag.at(text)
        if (start < 0) return false
        val line = layout.getLineForOffset(start)
        if (layout.getEllipsisCount(line) > 0 && start >= layout.getLineStart(line) + layout.getEllipsisStart(line)) return false
        val path = Path()
        layout.getSelectionPath(start, text.length, path)
        val box = RectF()
        path.computeBounds(box, true)
        if (box.width() <= 0) return false
        val slack = 10 * label.resources.displayMetrics.density
        val at = x - label.totalPaddingLeft + label.scrollX
        val top = y - label.totalPaddingTop + label.scrollY
        return at >= box.left - slack && at <= box.right + slack &&
            top >= layout.getLineTop(line) - slack && top <= layout.getLineBottom(line) + slack
    }

    private fun open(label: TextView) {
        val source = Hooks.getExtra(label, SOURCE) as? Source ?: return
        val activity = Views.activity(label.context) ?: return
        if (activity.isFinishing) return
        val locale = label.resources.configuration.locales.get(0)
        var user = source.user.get()
        val aweme = source.aweme.get()
        if (user == null && aweme != null) user = Reflect.call(aweme, "getAuthor")
        val entries = entries(source, user, aweme, source.comment.get(), locale)
        if (entries.isEmpty()) return
        val density = activity.resources.displayMetrics.density
        val rows = ArrayList<DownloadSheet.Row>()
        for (entry in entries) {
            val row = DownloadSheet.Row(entry.title, entry.detail, entry.icon, if (entry.flag != null) 0 else entry.tile, false)
            row.arrow = false
            if (entry.flag != null) row.image = FlagDot(entry.flag, (34 * density).roundToInt())
            rows.add(row)
        }
        val handle = text(user, "getUniqueId")
        val heading = "${RegionFlag.of(source.region)}  ${country(source.region, locale)}"
        val hint = I18n.get(I18n.S.RI_TAP_COPY)
        DownloadSheet.show(
            activity,
            heading,
            if (handle != null) "@$handle · $hint" else hint,
            rows,
            { which -> if (which in entries.indices) copy(activity, entries[which].copy) },
            null
        )
    }

    private fun entries(source: Source, user: Any?, aweme: Any?, comment: Any?, locale: Locale): List<Entry> {
        val entries = ArrayList<Entry>()
        var own = code(PostRegion.creator(user))
        if (own == null && comment != null) own = code(AuthorRegion.seen(text(user, "getUniqueId")))
        val video = code(PostRegion.video(aweme))
        if (own == null && source.region != video) own = source.region
        region(entries, I18n.S.RI_REGION, own, locale)
        language(entries, I18n.S.RI_LANGUAGE, text(user, "getLanguage"), Glyph.Kind.GLOBE, locale)

        region(entries, I18n.S.RI_VIDEO_REGION, video, locale)
        language(entries, I18n.S.RI_CAPTION_LANGUAGE, text(aweme, "getDescLanguage"), Glyph.Kind.TEXT, locale)
        place(entries, Reflect.call(aweme, "getPoiDataStruct"), locale)
        shownIn(entries, Reflect.call(aweme, "getGeofencingRegions"), locale)
        plain(entries, I18n.S.RI_DISTANCE, text(aweme, "getDistance"), Glyph.Kind.INFO, DownloadSheet.VIDEO_TILE)

        language(entries, I18n.S.RI_COMMENT_LANGUAGE, text(comment, "getCommentLanguage"), Glyph.Kind.COMMENT, locale)
        return entries
    }

    private fun region(entries: MutableList<Entry>, label: I18n.S, code: String?, locale: Locale) {
        if (code == null) return
        val name = country(code, locale)
        entries.add(
            Entry(
                name,
                "${I18n.get(label)} · $code",
                Glyph.Kind.GLOBE,
                DownloadSheet.VIDEO_TILE,
                RegionFlag.of(code),
                if (name == code) code else "$name ($code)"
            )
        )
    }

    private fun plain(entries: MutableList<Entry>, label: I18n.S, value: String?, icon: Glyph.Kind, tile: Int) {
        if (value == null) return
        entries.add(Entry(value, I18n.get(label), icon, tile, null, value))
    }

    private fun language(entries: MutableList<Entry>, label: I18n.S, code: String?, icon: Glyph.Kind, locale: Locale) {
        if (code == null || code.equals("un", ignoreCase = true) || code.equals("und", ignoreCase = true)) return
        val parsed = Locale.forLanguageTag(code.replace('_', '-'))
        var name = parsed.getDisplayName(locale)
        name = if (name.isEmpty() || name.equals(code, ignoreCase = true)) code
        else name.substring(0, 1).uppercase(locale) + name.substring(1)
        entries.add(
            Entry(
                name,
                "${I18n.get(label)} · $code",
                icon,
                DownloadSheet.AUDIO_TILE,
                null,
                if (name == code) code else "$name ($code)"
            )
        )
    }

    private fun place(entries: MutableList<Entry>, poi: Any?, locale: Locale) {
        var name = string(Reflect.get(poi, "poiName"))
        val address = Reflect.get(poi, "addressInfo")
        val region = code(string(Reflect.get(address, "regionCode")))
        var where = join(string(Reflect.get(address, "cityName")), string(Reflect.get(address, "address")))
        if (where == null) where = string(Reflect.get(poi, "locationDesc"))
        if (name == null) name = where
        if (name == null) return
        val detail = StringBuilder(I18n.get(I18n.S.RI_PLACE))
        if (where != null && where != name) detail.append(" · ").append(where)
        if (region != null) detail.append(" · ").append(country(region, locale))
        val copy = if (where != null && where != name) "$name, $where" else name
        entries.add(Entry(name, detail.toString(), Glyph.Kind.INFO, DownloadSheet.VIDEO_TILE, RegionFlag.of(region), copy))
    }

    private fun shownIn(entries: MutableList<Entry>, value: Any?, locale: Locale) {
        if (value !is List<*>) return
        val codes = LinkedHashSet<String>()
        for (item in value) {
            val c = code(string(item))
            if (c != null) codes.add(c)
        }
        if (codes.isEmpty()) return
        val names = codes.map { country(it, locale) }
        val title = names.joinToString(", ")
        val flag = if (codes.size == 1) RegionFlag.of(codes.iterator().next()) else null
        entries.add(
            Entry(
                title,
                "${I18n.get(I18n.S.RI_ONLY_IN)} · ${codes.joinToString(", ")}",
                Glyph.Kind.GLOBE,
                DownloadSheet.VIDEO_TILE,
                flag,
                title
            )
        )
    }

    @JvmStatic
    fun copy(context: Context, value: String?) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        if (value == null) return
        clipboard.setPrimaryClip(ClipData.newPlainText("TiktokPatchXposed", value))
        if (Build.VERSION.SDK_INT < 33) {
            Toast.makeText(context, I18n.get(I18n.S.RI_COPIED), Toast.LENGTH_SHORT).show()
        }
    }

    private fun country(code: String, locale: Locale): String {
        val name = Locale("", code).getDisplayCountry(locale)
        return if (name.isNullOrEmpty()) code else name
    }

    private fun code(value: String?): String? {
        if (value == null) return null
        val upper = value.trim().uppercase(Locale.ROOT)
        return if (RegionFlag.of(upper) == null) null else upper
    }

    private fun text(target: Any?, getter: String): String? = string(Reflect.call(target, getter))

    private fun string(value: Any?): String? {
        if (value !is String) return null
        val text = value.trim()
        return text.ifEmpty { null }
    }

    private fun join(vararg parts: String?): String? {
        val kept = ArrayList<String>()
        for (part in parts) {
            if (part == null) continue
            if (kept.none { it.equals(part, ignoreCase = true) }) kept.add(part)
        }
        return if (kept.isEmpty()) null else kept.joinToString(", ")
    }
}
