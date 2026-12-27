package com.eigenlux.roamer.ui

import android.annotation.TargetApi
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.transition.TransitionManager
import android.util.LruCache
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import com.eigenlux.roamer.chat.AutoStreakManager
import com.eigenlux.roamer.chat.StreakPeople
import com.eigenlux.roamer.chat.StreakSticker
import com.eigenlux.roamer.chat.StreakTiming
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.media.PreviewImage
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.file.Files
import java.text.NumberFormat
import java.util.ArrayList
import java.util.HashSet
import java.util.concurrent.Executors
import java.util.function.IntConsumer
import java.util.function.IntSupplier
import kotlin.math.roundToInt

/** TikTok's own flame picture, the default of auto streaks. */
private const val FIRE_URL = "https://p16-tiktokcdn-com.akamaized.net/obj/im-resource-tiktok/fire.webp"

internal fun ModSettingsActivity.streaks(page: SettingsPage): Runnable {
    toggle(page.card(), S.AUTO_STREAK, S.AUTO_STREAK_DESC, Prefs.AUTO_STREAK)

    val preview = page.card().apply {
        (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12f)
        showDividers = LinearLayout.SHOW_DIVIDER_NONE
    }
    val head = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPaddingRelative(dp(14f), dp(12f), dp(14f), dp(12f))
    }
    val back = ImageView(this).apply {
        setImageDrawable(Glyph(Glyph.Kind.BACK, palette.textSecondary, dp(20f)))
    }
    head.addView(back, LinearLayout.LayoutParams(dp(20f), dp(20f)))
    val avatar = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.trackOff)
        }
    }
    head.addView(avatar, LinearLayout.LayoutParams(dp(30f), dp(30f)).apply { marginStart = dp(10f) })
    val name = TextView(this).apply {
        text = I18n.get(S.STREAK_PREVIEW_NAME)
        setTextColor(palette.textPrimary)
        textSize = 15f
        typeface = Fonts.semibold(this@streaks)
    }
    head.addView(name, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10f) })
    val flame = Glyph(Glyph.Kind.FLAME, palette.textSecondary, dp(14f)).apply {
        setBounds(0, 0, dp(14f), dp(14f))
    }
    val days = TextView(this).apply {
        text = NumberFormat.getIntegerInstance(locale).format(125)
        setTextColor(palette.textSecondary)
        textSize = 13f
        typeface = Fonts.semibold(this@streaks)
        compoundDrawablePadding = dp(3f)
        setCompoundDrawablesRelative(flame, null, null, null)
    }
    head.addView(days, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8f) })
    preview.addView(head)
    val rule = View(this).apply { setBackgroundColor(if (palette.dark) 0x14FFFFFF else 0x14000000) }
    preview.addView(rule, LinearLayout.LayoutParams(-1, maxOf(1, dp(0.5f))))
    val stamp = TextView(this).apply {
        setTextColor(palette.textTertiary)
        textSize = 12f
        typeface = Fonts.regular(this@streaks)
        gravity = Gravity.CENTER
        setPadding(dp(16f), dp(12f), dp(16f), dp(8f))
    }
    preview.addView(stamp, LinearLayout.LayoutParams(-1, -2))
    val sticker = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    val stickerParams = LinearLayout.LayoutParams(dp(92f), dp(92f)).apply {
        gravity = Gravity.END
        marginEnd = dp(16f)
        bottomMargin = dp(16f)
    }
    preview.addView(sticker, stickerParams)

    page.section(I18n.get(S.STREAK_SETTINGS))
    val settings = page.card()
    val timeRow = row(settings).apply { tag = S.STREAK_TIME }
    texts(timeRow, I18n.get(S.STREAK_TIME), null)
    val chip = TextView(this).apply {
        setTextColor(palette.textPrimary)
        textSize = 15f
        typeface = Fonts.semibold(this@streaks)
        gravity = Gravity.CENTER
        setPadding(dp(10f), dp(4f), dp(10f), dp(4f))
        background = rounded(palette.pressed, dp(8f))
    }
    timeRow.addView(chip, LinearLayout.LayoutParams(-2, -2))

    val panel = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(4f), dp(16f), dp(14f))
        visibility = View.GONE
    }
    settings.addView(panel, LinearLayout.LayoutParams(-1, -2))
    val wheels = LinearLayout(this)
    val stored = StreakTiming.minuteOfDay(Prefs.number(Prefs.STREAK_TIME))
    val initial = if (stored < 0) 21 * 60 else stored
    val hours = wheel(23, initial / 60)
    val minutes = wheel(59, initial % 60)
    val changed = NumberPicker.OnValueChangeListener { picker, _, _ ->
        picker.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        Prefs.setNumber(Prefs.STREAK_TIME, 1L + hours.value * 60L + minutes.value)
    }
    hours.setOnValueChangedListener(changed)
    minutes.setOnValueChangedListener(changed)
    wheels.addView(hours, LinearLayout.LayoutParams(0, -2, 1f))
    wheels.addView(minutes, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12f) })
    val modes = segmented(
        arrayOf(I18n.get(S.STREAK_WHEN_FADING), I18n.get(S.STREAK_WHEN_TIME)),
        IntSupplier { if (Prefs.number(Prefs.STREAK_TIME) > 0) 1 else 0 },
        IntConsumer { index ->
            Prefs.setNumber(Prefs.STREAK_TIME, if (index == 0) 0L else 1L + hours.value * 60L + minutes.value)
        }
    )
    panel.addView(modes, LinearLayout.LayoutParams(-1, -2))
    panel.addView(wheels, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) })
    timeRow.setOnClickListener(Safe.click("settings") {
        if (ModSettingsActivity.motion()) TransitionManager.beginDelayedTransition(page.content)
        panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    })

    val what = navigation(settings, S.STREAK_SEND, stickerLabel()) { openSheet(stickerSheet()) }
    val whom = navigation(settings, S.STREAK_RECIPIENTS, recipientsLabel()) { openSheet(recipientsSheet()) }
    page.footer(I18n.get(S.STREAK_TIME_NOTE))

    Thread(Safe.run("settings") {
        val partners = AutoStreakManager.partners()
        if (partners != null) runOnUiThread {
            lastPartners = partners
            whom.text = recipientsLabel()
        }
    }, "tpx-streak-count").start()

    val shownSticker = arrayOfNulls<String>(1)
    return Runnable {
        val minute = StreakTiming.minuteOfDay(Prefs.number(Prefs.STREAK_TIME))
        val time = if (minute < 0) null else String.format(locale, "%02d:%02d", minute / 60, minute % 60)
        chip.text = time ?: I18n.get(S.STREAK_AUTO)
        stamp.text = if (time == null) I18n.get(S.STREAK_PREVIEW_FADING) else String.format(locale, I18n.get(S.STREAK_TODAY), time)
        wheels.visibility = if (minute < 0) View.GONE else View.VISIBLE
        (modes.tag as? Runnable)?.run()
        what.text = stickerLabel()
        whom.text = recipientsLabel()
        val id = StreakSticker.chosen()
        val key = id ?: "fire"
        if (key != shownSticker[0]) {
            shownSticker[0] = key
            sticker.setImageDrawable(null)
            val url = Prefs.text(Prefs.STREAK_STICKER_URL)
            loadPicture(sticker, key, listOf(if (id == null || url.isEmpty()) FIRE_URL else url))
        }
        val on = Prefs.on(Prefs.AUTO_STREAK)
        for (part in arrayOf<View>(preview, settings)) {
            val alpha = if (on) 1f else 0.35f
            if (ModSettingsActivity.motion()) part.animate().alpha(alpha).setDuration(180).start() else part.alpha = alpha
            enable(part, on)
        }
    }
}

private fun stickerLabel(): String {
    if (StreakSticker.chosen() == null) return I18n.get(S.STREAK_FLAME)
    val title = Prefs.text(Prefs.STREAK_STICKER_TITLE)
    return title.ifEmpty { I18n.get(S.STREAK_STICKER) }
}

private fun ModSettingsActivity.recipientsLabel(): String {
    if (!Prefs.on(Prefs.STREAK_ONLY_SELECTED)) return I18n.get(S.STREAK_EVERYONE)
    val known = lastPartners ?: return I18n.get(S.STREAK_MODE_SELECTED)
    val excluded = AutoStreakManager.excluded()
    var count = 0
    for (partner in known) if (!excluded.contains(partner.conversation)) count++
    return String.format(locale, I18n.get(S.STREAK_SELECTED), count)
}

private fun ModSettingsActivity.recipientsSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sheetHeader(content, I18n.get(S.STREAK_RECIPIENTS_TITLE), I18n.get(S.STREAK_RECIPIENTS_DESC))
    val some = booleanArrayOf(Prefs.on(Prefs.STREAK_ONLY_SELECTED))
    val excluded = HashSet<String>()
    for (id in Prefs.text(Prefs.STREAK_EXCLUDED).split(",")) {
        if (id.trim().isNotEmpty()) excluded.add(id.trim())
    }
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val dim = Runnable {
        list.alpha = if (some[0]) 1f else 0.45f
        enable(list, some[0])
    }
    val modes = segmented(
        arrayOf(I18n.get(S.STREAK_MODE_ALL), I18n.get(S.STREAK_MODE_SELECTED)),
        IntSupplier { if (some[0]) 1 else 0 },
        IntConsumer { index ->
            some[0] = index == 1
            dim.run()
        }
    )
    val modeParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16f), 0, dp(16f), dp(8f)) }
    content.addView(modes, modeParams)
    content.addView(capped(list))
    val status = TextView(this).apply {
        text = I18n.get(S.STREAK_RECIPIENTS_LOADING)
        setTextColor(palette.textSecondary)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(24f), dp(16f), dp(24f), dp(16f))
    }
    list.addView(status)
    dim.run()
    Thread(Safe.run("settings") {
        val partners = AutoStreakManager.partners()
        val people = partners?.let { StreakPeople.lookup(it) }
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            if (partners.isNullOrEmpty()) {
                status.text = I18n.get(S.STREAK_RECIPIENTS_EMPTY)
                return@runOnUiThread
            }
            lastPartners = partners
            list.removeAllViews()
            for (partner in partners) {
                recipientRow(list, partner, people?.get(partner.peer), excluded)
            }
            dim.run()
        }
    }, "tpx-streak-partners").start()
    val save = TextView(this).apply {
        text = I18n.get(S.STREAK_SAVE)
        setTextColor(palette.background)
        textSize = 16f
        typeface = Fonts.semibold(this@recipientsSheet)
        gravity = Gravity.CENTER
        setPadding(0, dp(13f), 0, dp(13f))
        background = rounded(palette.textPrimary, dp(14f))
        setOnClickListener(Safe.click("settings") {
            Prefs.setText(Prefs.STREAK_EXCLUDED, excluded.joinToString(","))
            Prefs.set(Prefs.STREAK_ONLY_SELECTED, some[0])
            closeSheet()
        })
    }
    val saveParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16f), dp(12f), dp(16f), 0) }
    content.addView(save, saveParams)
    return content
}

private fun ModSettingsActivity.recipientRow(
    list: LinearLayout,
    partner: AutoStreakManager.Partner,
    person: StreakPeople.Person?,
    excluded: MutableSet<String>
) {
    val row = row(list).apply { background = null }
    val avatar = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(palette.trackOff)
        }
        clipToOutline = true
    }
    row.addView(avatar, LinearLayout.LayoutParams(dp(38f), dp(38f)).apply { marginEnd = dp(12f) })
    person?.avatar?.let { loadPicture(avatar, "avatar_${partner.peer}", listOf(it)) }
    val name = when {
        !person?.name.isNullOrEmpty() -> person!!.name!!
        person?.handle != null -> "@${person.handle}"
        else -> "id ${partner.peer}"
    }
    val labels = texts(row, name, partner.days.toString())
    val days = labels.getChildAt(labels.childCount - 1) as TextView
    val flame = Glyph(Glyph.Kind.FLAME, palette.textSecondary, dp(13f)).apply { setBounds(0, 0, dp(13f), dp(13f)) }
    days.setCompoundDrawablesRelative(flame, null, null, null)
    days.compoundDrawablePadding = dp(3f)
    val box = ImageView(this)
    val draw = Runnable { box.setImageDrawable(checkBox(!excluded.contains(partner.conversation))) }
    draw.run()
    row.addView(box, LinearLayout.LayoutParams(dp(22f), dp(22f)))
    row.setOnClickListener(Safe.click("settings") { view ->
        if (!view.isEnabled) return@click
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (!excluded.remove(partner.conversation)) excluded.add(partner.conversation)
        draw.run()
    })
}

private fun ModSettingsActivity.stickerSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    sheetHeader(content, I18n.get(S.STREAK_SEND), I18n.get(S.STREAK_STICKER_DESC))
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    content.addView(capped(body))
    val shown = ArrayList<StreakSticker.Choice>()
    shown.add(StreakSticker.Choice("", I18n.get(S.STREAK_FLAME), listOf(FIRE_URL)))
    stickerGrid(body, shown)
    val status = TextView(this).apply {
        text = I18n.get(S.STREAK_LOADING)
        setTextColor(palette.textSecondary)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
    }
    body.addView(status)
    Thread(Safe.run("settings") {
        val stickers = StreakSticker.favourites()
        runOnUiThread {
            if (isFinishing) return@runOnUiThread
            if (stickers.isNullOrEmpty()) {
                status.text = I18n.get(if (stickers == null) S.STREAK_OUTSIDE else S.STREAK_NONE)
                return@runOnUiThread
            }
            body.removeAllViews()
            shown.addAll(stickers)
            stickerGrid(body, shown)
        }
    }, "tpx-favourite-stickers").start()
    return content
}

private fun ModSettingsActivity.stickerGrid(card: LinearLayout, stickers: List<StreakSticker.Choice>) {
    val chosen = StreakSticker.chosen() ?: ""
    val grid = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12f), 0, dp(12f), dp(4f))
    }
    card.addView(grid, LinearLayout.LayoutParams(-1, -2))
    var line: LinearLayout? = null
    for (index in stickers.indices) {
        if (index % 4 == 0) {
            line = LinearLayout(this)
            grid.addView(line, LinearLayout.LayoutParams(-1, dp(84f)))
        }
        val sticker = stickers[index]
        val selected = sticker.id == chosen
        val cell = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(14f).toFloat()
                setColor(palette.pressed)
                if (selected) setStroke(dp(2f), palette.accent)
            }
            contentDescription = sticker.title
        }
        val image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        cell.addView(image, FrameLayout.LayoutParams(dp(60f), dp(60f), Gravity.CENTER))
        loadPicture(image, sticker.id.ifEmpty { "fire" }, sticker.previews)
        if (selected) {
            val mark = ImageView(this).apply {
                setImageDrawable(Glyph(Glyph.Kind.CHECK, palette.background, dp(12f)))
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(palette.accent)
                }
            }
            val markParams = FrameLayout.LayoutParams(dp(18f), dp(18f), Gravity.TOP or Gravity.END).apply {
                setMargins(0, dp(5f), dp(5f), 0)
            }
            cell.addView(mark, markParams)
        }
        val choose = Runnable {
            Prefs.setText(Prefs.STREAK_STICKER, sticker.id)
            Prefs.setText(Prefs.STREAK_STICKER_TITLE, if (sticker.id.isEmpty()) "" else sticker.title)
            Prefs.setText(Prefs.STREAK_STICKER_URL, if (sticker.id.isEmpty() || sticker.previews.isEmpty()) "" else sticker.previews[0])
            closeSheet()
        }
        cell.setOnClickListener(Safe.click("settings") { view ->
            if (ModSettingsActivity.motion()) {
                view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).withEndAction(choose).start()
            } else {
                choose.run()
            }
        })
        val params = LinearLayout.LayoutParams(0, dp(76f), 1f).apply {
            setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        line?.addView(cell, params)
    }
    while (line != null && line.childCount < 4) {
        line.addView(View(this), LinearLayout.LayoutParams(0, dp(76f), 1f))
    }
}

private fun ModSettingsActivity.loadPicture(view: ImageView, id: String, urls: List<String>) {
    if (isFinishing || isDestroyed) return
    val exec = pictures ?: Executors.newFixedThreadPool(if (lowRam) 1 else 3).also { pictures = it }
    val cache = pictureCache ?: object : LruCache<String, ByteArray>(if (lowRam) 1 shl 20 else 6 shl 20) {
        override fun sizeOf(key: String, value: ByteArray): Int = value.size
    }.also { pictureCache = it }
    val limit = minOf(dp(72f), if (lowRam) 160 else 384)
    val byteLimit = if (lowRam) 2 shl 20 else 6 shl 20
    val animate = Build.VERSION.SDK_INT >= 28 && ModSettingsActivity.motion()
    val request = Any()
    view.tag = request
    val target = WeakReference(view)
    exec.execute(Safe.run("settings") {
        if (isFinishing || isDestroyed || target.get() == null) return@run
        val file = File(File(cacheDir, "tpx_stickers"), id.replace(Regex("[^0-9A-Za-z_-]"), "_"))
        var bytes = cache.get(id)
        if (bytes == null && file.isFile) {
            bytes = try {
                FileInputStream(file).use { input -> PreviewImage.read(input, file.length(), byteLimit) }
            } catch (_: IOException) {
                null
            }
        }
        if (bytes == null) {
            bytes = fetch(urls, byteLimit)
            if (bytes == null || Thread.currentThread().isInterrupted) return@run
            try {
                val folder = file.parentFile
                if (folder != null && (folder.isDirectory || folder.mkdirs())) {
                    Files.write(file.toPath(), bytes)
                }
            } catch (_: IOException) {
            }
        }
        if (isDestroyed || target.get() == null || Thread.currentThread().isInterrupted) return@run
        if (bytes.size <= cache.maxSize()) cache.put(id, bytes)
        try {
            val picture: Drawable = if (Build.VERSION.SDK_INT >= 28 && animate) {
                decoded(bytes, limit)
            } else {
                still(bytes, limit)
            }
            runOnUiThread {
                val dest = target.get()
                if (isFinishing || isDestroyed || dest == null || !dest.isAttachedToWindow || dest.tag !== request) {
                    return@runOnUiThread
                }
                dest.setImageDrawable(picture)
                if (Build.VERSION.SDK_INT >= 28 && ModSettingsActivity.motion() && picture is AnimatedImageDrawable) {
                    picture.start()
                }
            }
        } catch (_: Exception) {
            cache.remove(id)
            file.delete()
        }
    })
}

@TargetApi(28)
@Throws(IOException::class)
private fun decoded(bytes: ByteArray, limit: Int): Drawable =
    ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        val scale = minOf(1f, limit.toFloat() / maxOf(width, height))
        decoder.setTargetSize(maxOf(1, (width * scale).roundToInt()), maxOf(1, (height * scale).roundToInt()))
    }

@Throws(IOException::class)
private fun ModSettingsActivity.still(bytes: ByteArray, limit: Int): Drawable {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    options.inSampleSize = PreviewImage.sample(options.outWidth, options.outHeight, limit)
    options.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: throw IOException("not a picture")
    return BitmapDrawable(resources, bitmap)
}

private fun ModSettingsActivity.fetch(urls: List<String>, maxBytes: Int): ByteArray? {
    for (url in urls) {
        if (isFinishing || isDestroyed || Thread.currentThread().isInterrupted) return null
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 12_000
            }
            if (connection.responseCode != 200) continue
            val length = connection.contentLengthLong
            if (length > maxBytes) continue
            connection.inputStream.use { input ->
                val data = PreviewImage.read(input, length, maxBytes)
                if (data != null) return data
            }
        } catch (_: Exception) {
        } finally {
            connection?.disconnect()
        }
    }
    return null
}
