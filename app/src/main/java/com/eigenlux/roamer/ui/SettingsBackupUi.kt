package com.eigenlux.roamer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.I18n.S
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.SettingsBackup
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.LinkedHashSet
import java.util.function.Supplier

internal fun ModSettingsActivity.exportSheet(): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val save = row(content)
    texts(save, I18n.get(S.BACKUP_SAVE_FILE), "TiktokPatchXposed-settings.json")
    save.setOnClickListener(Safe.click("settings") {
        closeSheet()
        val create = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "TiktokPatchXposed-settings.json")
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(create, ModSettingsActivity.SAVE_BACKUP)
        } catch (_: RuntimeException) {
            copySettings()
        }
    })
    val copy = row(content)
    texts(copy, I18n.get(S.BACKUP_COPY), null)
    copy.setOnClickListener(Safe.click("settings") {
        closeSheet()
        copySettings()
    })
    return content
}

internal fun ModSettingsActivity.copySettings() {
    val json = Prefs.export()
    val clipboard = getSystemService(ClipboardManager::class.java)
    var copied = false
    try {
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("TiktokPatchXposed", json))
            copied = true
        }
    } catch (_: RuntimeException) {
    }
    Toast.makeText(this, I18n.get(if (copied) S.BACKUP_COPIED else S.COPY_FAILED), Toast.LENGTH_SHORT).show()
}

internal fun ModSettingsActivity.openBackup() {
    if (importing) return
    val open = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").apply {
        putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream"))
    }
    try {
        fileImportPage = pages.peek()
        @Suppress("DEPRECATION")
        startActivityForResult(open, ModSettingsActivity.OPEN_BACKUP)
    } catch (_: RuntimeException) {
        fileImportPage = null
        toast(S.FILE_OPEN_FAILED)
    }
}

internal fun ModSettingsActivity.backupFile(request: Int, uri: Uri) {
    if (request == ModSettingsActivity.OPEN_BACKUP) {
        val origin = fileImportPage
        fileImportPage = null
        if (origin != null && origin == pages.peek()) reviewBackup(origin, Supplier { readText(uri) })
        return
    }
    Thread(Safe.run("save settings") {
        val done = writeText(uri, Prefs.export())
        runOnUiThread {
            if (!isDestroyed && !isFinishing) toast(if (done) S.BACKUP_SAVED else S.FILE_SAVE_FAILED)
        }
    }, "tpx-backup").start()
}

internal fun ModSettingsActivity.reviewBackup(origin: View, read: Supplier<String?>) {
    reviewChanges(origin, Supplier { Prefs.reviewBackup(read.get()) }, false)
}

internal fun ModSettingsActivity.reviewChanges(origin: View, review: Supplier<SettingsBackup?>, undo: Boolean) {
    if (importing || origin != pages.peek()) return
    hideKeyboard(origin)
    importing = true
    Thread(Safe.run("review settings") {
        var checked: SettingsBackup? = null
        try {
            checked = review.get()
        } finally {
            val result = checked
            runOnUiThread(Safe.run("show settings changes") {
                importing = false
                if (isDestroyed || isFinishing || origin != pages.peek() || sheet != null) return@run
                when {
                    result == null -> toast(S.BACKUP_INVALID)
                    result.changes.isEmpty() -> {
                        if (undo) {
                            lastImport = null
                            onPrefsChanged()
                        }
                        toast(if (undo) S.BACKUP_NOTHING_TO_UNDO else S.BACKUP_SAME)
                    }
                    else -> openSheet(backupChanges(origin, result, undo))
                }
            })
        }
    }, "tpx-review").start()
}

private fun ModSettingsActivity.applyBackup(origin: View, backup: SettingsBackup, undo: Boolean) {
    if (importing || origin != pages.peek() || sheet == null) return
    importing = true
    closeSheet()
    Thread(Safe.run("import settings") {
        var saved = false
        try {
            saved = Prefs.applyBackup(backup)
        } finally {
            val done = saved
            runOnUiThread(Safe.run("settings imported") {
                importing = false
                if (isDestroyed || isFinishing) return@run
                if (!done) {
                    toast(S.BACKUP_FAILED)
                    return@run
                }
                lastImport = if (undo) null else backup
                onPrefsChanged()
                toast(if (undo) S.BACKUP_UNDONE else S.BACKUP_DONE)
                if (!undo && origin == pages.peek()) pop()
            })
        }
    }, "tpx-import").start()
}

private fun ModSettingsActivity.backupChanges(origin: View, backup: SettingsBackup, undo: Boolean): View {
    val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val changes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    if (undo) sheetHeader(changes, I18n.get(S.BACKUP_UNDO), I18n.get(S.BACKUP_UNDO_HINT))
    val enabled = LinkedHashSet<String>()
    val disabled = LinkedHashSet<String>()
    val other = LinkedHashSet<String>()
    for ((key, value) in backup.changes) {
        val title = I18n.get(backupTitle(key))
        when {
            value == true -> enabled.add(title)
            value == false -> disabled.add(title)
            SettingsBackup.OVERRIDES == key && value is JSONObject && value.length() == 0 -> {
                other.add("${I18n.get(S.AB_LAB_TITLE)} · ${I18n.get(S.AB_LAB_RESET_ALL)}")
            }
            Prefs.DOUBLE_TAP_ACTION == key && value is String -> {
                other.add("$title · ${I18n.get(doubleTapLabel(value))}")
            }
            else -> other.add(title)
        }
    }
    if (enabled.isNotEmpty()) sheetHeader(changes, I18n.get(S.BACKUP_ENABLE), TextUtils.join("\n", enabled))
    if (backup.changes[Prefs.AUTO_STREAK] == true) {
        sheetHeader(changes, I18n.get(S.AUTO_STREAK), I18n.get(S.AUTO_STREAK_DESC))
    }
    if (disabled.isNotEmpty()) sheetHeader(changes, I18n.get(S.BACKUP_DISABLE), TextUtils.join("\n", disabled))
    if (other.isNotEmpty()) sheetHeader(changes, I18n.get(S.BACKUP_OTHER), TextUtils.join("\n", other))
    content.addView(capped(changes))
    val apply = row(content)
    texts(apply, I18n.get(S.BACKUP_APPLY), null)
    apply.setOnClickListener(Safe.click("import settings") { applyBackup(origin, backup, undo) })
    val cancel = row(content)
    texts(cancel, getString(android.R.string.cancel), null)
    cancel.setOnClickListener(Safe.click("cancel import") { closeSheet() })
    return content
}

private fun backupTitle(key: String): S {
    for (setting in ModSettingsActivity.SETTINGS) if (key == setting.key) return setting.title
    return when (key) {
        Prefs.DOUBLE_TAP_ACTION -> S.DOUBLE_TAP_ACTION
        Prefs.AUTO_SCROLL_PROFILES -> S.AUTO_SCROLL_MENU
        Prefs.SETTINGS_SIMPLE -> S.TAB_MAIN
        Prefs.EXACT_TIME_SECONDS -> S.EXACT_TIME_SECONDS
        Prefs.HIDE_BUTTONS -> S.HIDE_BUTTONS
        Prefs.HIDE_CAPTION -> S.HIDE_CAPTION
        Prefs.HIDE_MUSIC -> S.HIDE_MUSIC
        Prefs.HIDE_TAKO -> S.HIDE_TAKO
        Prefs.BURN_IN_DIM -> S.BURN_IN_DIM
        Prefs.FONT -> S.FONT
        Prefs.STREAK_ONLY_SELECTED -> S.STREAK_MODE_SELECTED
        Prefs.UPDATE_CHECK -> S.UPDATE_CHECK
        Prefs.REGION -> S.REGION
        Prefs.FEED_REGION -> S.FEED_REGION
        Prefs.FILTER_WORDS -> S.FILTER_WORDS
        Prefs.FILTER_AUTHORS -> S.FILTER_AUTHORS
        Prefs.FILTER_COUNTRIES -> S.FILTER_COUNTRIES
        Prefs.FEED_LANGUAGES -> S.FEED_LANGUAGES
        Prefs.SPEEDS -> S.SPEEDS
        Prefs.HOLD_SPEED -> S.HOLD_SPEED
        Prefs.TRANSLATE_EXCLUDE -> S.TRANSLATE_EXCLUDE
        Prefs.STREAK_STICKER, Prefs.STREAK_STICKER_TITLE, Prefs.STREAK_STICKER_URL -> S.STREAK_STICKER
        Prefs.STREAK_EXCLUDED -> S.STREAK_RECIPIENTS
        Prefs.DOWNLOAD_NAME -> S.DL_NAME
        Prefs.DOWNLOAD_FOLDER -> S.DL_FOLDER
        Prefs.FILTER_MIN_LIKES -> S.FILTER_MIN_LIKES
        Prefs.FILTER_MIN_VIEWS -> S.FILTER_MIN_VIEWS
        Prefs.ACCENT_COLOR -> S.ACCENT_PICK
        Prefs.OVERLAY_OPACITY -> S.OVERLAY_OPACITY
        Prefs.REFRESH_RATE -> S.REFRESH_RATE
        Prefs.HD_BITRATE -> S.HD_BITRATE
        Prefs.STREAK_TIME -> S.STREAK_TIME
        Prefs.QUALITY_WIFI -> S.QUALITY_WIFI
        Prefs.QUALITY_MOBILE -> S.QUALITY_MOBILE
        Prefs.DOWNLOAD_PLACE -> S.DL_PLACE
        Prefs.OLD_VIDEO_HOURS, Prefs.OLD_VIDEO_DAYS -> S.OLD_AGE
        Prefs.AB_PINS -> S.AB_PINNED
        SettingsBackup.OVERRIDES -> S.AB_LAB_TITLE
        else -> S.MORE
    }
}

internal fun ModSettingsActivity.writeText(uri: Uri, text: String): Boolean {
    return try {
        contentResolver.openOutputStream(uri, "wt")?.use { out ->
            out.write(text.toByteArray(StandardCharsets.UTF_8))
            true
        } ?: false
    } catch (_: IOException) {
        false
    } catch (_: RuntimeException) {
        false
    }
}

internal fun ModSettingsActivity.readText(uri: Uri): String? {
    return try {
        contentResolver.openInputStream(uri)?.use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                bytes.write(buffer, 0, read)
                if (bytes.size() > SettingsBackup.LIMIT) return null
            }
            bytes.toString("UTF-8")
        }
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        null
    }
}

internal fun ModSettingsActivity.importPage(): View {
    val page = SettingsPage(this, I18n.get(S.BACKUP_IMPORT))
    val actions = page.card()
    navigation(actions, S.BACKUP_OPEN_FILE, null) { openBackup() }
    navigation(actions, S.BACKUP_PASTE, null) {
        var pasted: CharSequence? = null
        try {
            val clipboard = getSystemService(ClipboardManager::class.java)
            val clip = clipboard?.primaryClip
            if (clip != null && clip.itemCount > 0) pasted = clip.getItemAt(0).text
        } catch (_: RuntimeException) {
        }
        if (pasted == null || pasted.length > SettingsBackup.LIMIT) {
            toast(S.BACKUP_INVALID)
            return@navigation
        }
        val text = pasted.toString()
        reviewBackup(page.root, Supplier { text })
    }
    page.content.addView(View(this), LinearLayout.LayoutParams(-1, dp(12f)))
    val card = page.card()
    val field = EditText(this).apply {
        background = null
        hint = I18n.get(S.BACKUP_HINT)
        setHintTextColor(palette.textSecondary)
        setTextColor(palette.textPrimary)
        textSize = 14f
        gravity = Gravity.TOP or Gravity.START
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        minLines = 3
        maxLines = 6
        setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
    }
    card.addView(field, LinearLayout.LayoutParams(-1, -2))
    navigation(card, S.BACKUP_REVIEW, null) {
        if (field.length() > SettingsBackup.LIMIT) {
            toast(S.BACKUP_INVALID)
            return@navigation
        }
        val text = field.text.toString()
        reviewBackup(page.root, Supplier { text })
    }
    return page.root
}

internal fun ModSettingsActivity.displayName(uri: Uri): String {
    try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0)
        }
    } catch (_: RuntimeException) {
    }
    val last = uri.lastPathSegment
    return if (last == null) "font" else last.substring(last.lastIndexOf('/') + 1)
}
