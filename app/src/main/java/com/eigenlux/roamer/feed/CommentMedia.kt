package com.eigenlux.roamer.feed

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.playback.AutoScroll
import com.eigenlux.roamer.media.DownloadModels
import com.eigenlux.roamer.media.DownloadName
import com.eigenlux.roamer.media.DownloadsPlus
import com.golda.patchertiktok.Glyph
import com.golda.patchertiktok.HostIcons
import com.golda.patchertiktok.Touch
import com.golda.patchertiktok.Views
import java.lang.reflect.Modifier
import java.util.ArrayDeque
import java.util.IdentityHashMap
import java.util.Locale
import kotlin.math.roundToInt

/** Saves a comment's sticker, GIF or photos from the long-press share panel. */
object CommentMedia {
    private const val COMMENT = "com.ss.android.ugc.aweme.comment.model.Comment"
    private const val ROW = "com.golda.patchertiktok.commentMediaRow"
    private var commentType: Class<*>? = null

    fun interface Actions {
        fun add(title: String, icon: String, fallback: Glyph.Kind, action: Runnable)
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        val type = Hooks.findClass(COMMENT, loader)
        if (type == null) {
            RuntimeLog.log("comment media unavailable: comment model not found")
            return
        }
        commentType = type
        Touch.install()
        CompactCommentMenu.install(loader, type)
        Hooks.findAndHook(Dialog::class.java, "show", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val mediaEnabled = Prefs.on(Prefs.COMMENT_MEDIA)
                val textEnabled = Prefs.on(Prefs.COMMENT_ACTIONS)
                if ((!mediaEnabled && !textEnabled) || !Touch.holding(3_000L)) return
                val root = Touch.window() ?: return
                val dialog = call.thisObject as? Dialog ?: return
                val window = dialog.window ?: return
                if (CompactCommentMenu.owns(dialog)) return
                val comment = commentAt(root, Touch.x(), Touch.y()) ?: return
                val media = if (mediaEnabled) media(comment) else emptyList()
                val choice = if (textEnabled && SystemClock.uptimeMillis() - Touch.lastDown() >= 200) {
                    TextActions.comment(comment)
                } else {
                    null
                }
                if (media.isEmpty() && choice == null) return
                val sticker = media.isNotEmpty() && Reflect.get(comment, "stickerStruct") != null
                val decor = window.decorView
                val observer = decor.viewTreeObserver
                observer.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    private var frames = 0

                    override fun onPreDraw(): Boolean = try {
                        val block = sendBlock(decor)
                        if (block == null && ++frames < 30) {
                            true
                        } else {
                            val live = if (observer.isAlive) observer else decor.viewTreeObserver
                            if (live.isAlive) live.removeOnPreDrawListener(this)
                            if (block == null || decor.findViewWithTag<View>(ROW) != null) {
                                true
                            } else {
                                addRows(block, dialog, comment, media, sticker, choice)
                                false
                            }
                        }
                    } catch (error: Throwable) {
                        Safe.log("comment media", error)
                        true
                    }
                })
            }
        })
    }

    private fun commentAt(root: View, x: Float, y: Float): Any? {
        val queue = ArrayDeque<View>()
        queue.add(root)
        val at = IntArray(2)
        while (queue.isNotEmpty()) {
            val view = queue.poll() ?: continue
            if (view.visibility != View.VISIBLE) continue
            view.getLocationOnScreen(at)
            if (x < at[0] || y < at[1] || x >= at[0] + view.width || y >= at[1] + view.height) continue
            if (Views.isRecycler(view) && view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    val child = view.getChildAt(i)
                    child.getLocationOnScreen(at)
                    if (x < at[0] || y < at[1] || x >= at[0] + child.width || y >= at[1] + child.height) continue
                    val holder = holder(view, child)
                    val comment = find(Reflect.get(holder, "item")) ?: find(holder)
                    if (comment != null) return comment
                }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
        return null
    }

    private fun holder(list: View, child: View): Any? = try {
        list.javaClass.getMethod("getChildViewHolder", View::class.java).invoke(list, child)
    } catch (_: Throwable) {
        null
    }

    private fun find(start: Any?): Any? {
        val targetType = commentType ?: return null
        if (start == null) return null
        val seen = IdentityHashMap<Any, Boolean>()
        val queue = ArrayDeque<Pair<Any, Int>>()
        queue.add(start to 0)
        while (queue.isNotEmpty() && seen.size < 300) {
            val (value, depth) = queue.poll() ?: continue
            if (seen.put(value, true) != null) continue
            if (targetType.isInstance(value)) return value
            if (depth >= 3) continue
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                val name = type.name
                if (name.startsWith("android.") || name.startsWith("java.")) break
                for (field in Reflect.fields(type)) {
                    val kind = field.type
                    if (Modifier.isStatic(field.modifiers) || kind.isPrimitive || kind == String::class.java ||
                        View::class.java.isAssignableFrom(kind) || Drawable::class.java.isAssignableFrom(kind) ||
                        Context::class.java.isAssignableFrom(kind) || Map::class.java.isAssignableFrom(kind)
                    ) {
                        continue
                    }
                    try {
                        field.isAccessible = true
                        val next = field.get(value)
                        if (next != null) queue.add(next to (depth + 1))
                    } catch (_: Throwable) {
                    }
                }
                type = type.superclass
            }
        }
        return null
    }

    @JvmStatic
    fun media(comment: Any?): List<DownloadModels.Item> {
        val items = ArrayList<DownloadModels.Item>()
        val sticker = Reflect.get(comment, "stickerStruct")
        if (sticker != null) {
            for (kind in arrayOf("animatedUrl", "staticUrl")) {
                val struct = Reflect.get(sticker, kind)
                for (size in arrayOf("highResolutionUrl", "midResolutionUrl", "lowResolutionUrl")) {
                    val item = DownloadModels.picture(Reflect.get(struct, size))
                    if (item != null) return listOf(item)
                }
            }
        }
        val images = Reflect.get(comment, "imageList") as? List<*>
        if (images != null) {
            for (image in images) {
                val item = DownloadModels.picture(DownloadModels.photoAddress(image))
                if (item != null) items.add(item)
            }
        }
        return items
    }

    private fun sendBlock(decor: View): LinearLayout? {
        val list = AutoScroll.shallowestList(decor) as? ViewGroup ?: return null
        if (list.childCount == 0) return null
        var first: View? = list.getChildAt(0)
        for (depth in 0 until 3) {
            if (first == null) break
            if (first is LinearLayout && first.orientation == LinearLayout.VERTICAL) return first
            first = if (first is ViewGroup && first.childCount > 0) first.getChildAt(0) else null
        }
        return null
    }

    @JvmStatic
    fun addRows(
        block: LinearLayout,
        dialog: Dialog,
        comment: Any,
        media: List<DownloadModels.Item>,
        sticker: Boolean,
        choice: TextActions.Choice?,
    ) {
        val activity = Views.activity(block.context) ?: dialog.ownerActivity
        actions(activity, dialog, comment, media, sticker, choice) { caption, icon, fallback, action ->
            addRow(block, dialog, caption, icon, fallback, action)
        }
    }

    @JvmStatic
    fun actions(
        host: Activity?,
        dialog: Dialog,
        comment: Any,
        media: List<DownloadModels.Item>,
        sticker: Boolean,
        choice: TextActions.Choice?,
        actions: Actions,
    ) {
        if (media.isNotEmpty() && Prefs.on(Prefs.COMMENT_MEDIA)) {
            val title = when {
                sticker -> I18n.get(I18n.S.CM_SAVE_STICKER)
                media.size > 1 -> String.format(Locale.ROOT, I18n.get(I18n.S.CM_SAVE_PHOTOS), media.size)
                else -> I18n.get(I18n.S.CM_SAVE_PHOTO)
            }
            actions.add(title, "download_fill", Glyph.Kind.DOWNLOAD) {
                if (!Prefs.on(Prefs.COMMENT_MEDIA)) return@add
                val id = Reflect.call(comment, "getCid")
                val user = Reflect.call(comment, "getUser")
                val created = Reflect.call(comment, "getCreateTime")
                val info = DownloadName.Info(
                    DownloadsPlus.text(Reflect.call(user, "getUniqueId")),
                    DownloadsPlus.text(Reflect.call(user, "getNickname")),
                    "comment_$id",
                    DownloadsPlus.millis(created),
                )
                DownloadsPlus.save(dialog.context, info, media)
            }
        }
        if (choice == null || !Prefs.on(Prefs.COMMENT_ACTIONS)) return
        if (host == null || host.isFinishing || host.isDestroyed) return
        actions.add(
            I18n.get(choice.title),
            if (choice.links.isEmpty()) "select_text" else "link_fill",
            Glyph.Kind.TEXT,
        ) {
            if (choice.body != Reflect.call(comment, "getText")) return@add
            host.window.decorView.post(Safe.run("comment text") { choice.show(host) })
        }
    }

    private fun addRow(
        block: LinearLayout,
        dialog: Dialog,
        caption: String,
        hostIcon: String,
        fallback: Glyph.Kind,
        action: Runnable,
    ) {
        val density = block.resources.displayMetrics.density
        val list = AutoScroll.shallowestList(dialog.window?.decorView)
        val sample = sampleRowText(list)
        val color = sample?.currentTextColor ?: Color.WHITE
        val sampleRow = sample?.let { rowOf(it, list) }

        val row = LinearLayout(block.context).apply {
            tag = ROW
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val side = (16 * density).roundToInt()
            setPadding(side, 0, side, 0)
            val fill = sampleRow?.let { colorOf(it.background) } ?: 0
            background = GradientDrawable().apply {
                setColor(if (fill != 0) fill else if (luminance(color) > 0.5f) 0x1AFFFFFF else 0x0D000000)
                cornerRadius = 12 * density
            }
        }

        val iconSize = (22 * density).roundToInt()
        val icon = HostIcons.create(block.context, hostIcon, iconSize, color)
            ?: ImageView(block.context).apply { setImageDrawable(Glyph(fallback, color, iconSize)) }
        val iconParams = LinearLayout.LayoutParams(iconSize, iconSize).apply {
            marginEnd = (12 * density).roundToInt()
        }
        row.addView(icon, iconParams)

        val title = TextView(block.context).apply {
            text = caption
            setTextColor(color)
            if (sample != null) {
                setTextSize(TypedValue.COMPLEX_UNIT_PX, sample.textSize)
                typeface = sample.typeface
            } else {
                textSize = 15f
            }
        }
        row.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        row.setOnClickListener(Safe.click("comment media") {
            if (!dialog.isShowing) return@click
            action.run()
            try {
                dialog.dismiss()
            } catch (_: RuntimeException) {
            }
        })

        alignTo(row, icon, iconParams, sample, sampleRow)
        val height = if (sampleRow != null && sampleRow.height > 0) sampleRow.height else (52 * density).roundToInt()
        val params = LinearLayout.LayoutParams(-1, height)
        var margin = (16 * density).roundToInt()
        if (sampleRow != null) {
            val rowAt = IntArray(2)
            val blockAt = IntArray(2)
            sampleRow.getLocationInWindow(rowAt)
            block.getLocationInWindow(blockAt)
            margin = maxOf(0, rowAt[0] - blockAt[0])
        }
        params.setMargins(margin, (8 * density).roundToInt(), margin, (4 * density).roundToInt())
        block.addView(row, params)
    }

    private fun alignTo(
        row: LinearLayout,
        icon: ImageView,
        iconParams: LinearLayout.LayoutParams,
        sample: TextView?,
        sampleRow: View?,
    ) {
        val line = sample?.parent as? ViewGroup ?: return
        if (sampleRow == null) return
        val theirIcon = line.getChildAt(0) ?: return
        if (theirIcon === sample || theirIcon.width == 0) return
        val rowAt = IntArray(2)
        val iconAt = IntArray(2)
        val textAt = IntArray(2)
        sampleRow.getLocationInWindow(rowAt)
        theirIcon.getLocationInWindow(iconAt)
        sample.getLocationInWindow(textAt)
        val left = iconAt[0] - rowAt[0]
        val gap = textAt[0] - iconAt[0] - theirIcon.width
        if (left < 0 || gap < 0) return
        row.setPadding(left, row.paddingTop, row.paddingRight, row.paddingBottom)
        iconParams.width = theirIcon.width
        iconParams.height = theirIcon.height
        iconParams.marginEnd = gap
        icon.layoutParams = iconParams
        icon.scaleType = ImageView.ScaleType.CENTER
    }

    private fun sampleRowText(list: View?): TextView? {
        val group = list as? ViewGroup ?: return null
        for (i in group.childCount - 1 downTo 1) {
            val text = Views.firstText(group.getChildAt(i))
            if (text != null) return text
        }
        return null
    }

    private fun rowOf(text: View, list: View?): View {
        var row = text
        while (row.parent is View && row.parent !== list) row = row.parent as View
        return row
    }

    private fun colorOf(drawable: Drawable?): Int = when (drawable) {
        is ColorDrawable -> drawable.color
        is GradientDrawable -> drawable.color?.defaultColor ?: 0
        else -> 0
    }

    private fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f
}
