package com.eigenlux.roamer.privacy

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Handler
import android.os.Looper
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Strips share tracking from TikTok links when they are copied and expands short share links.
 */
object CleanLinks {
    private val URL_PATTERN = Pattern.compile("https?://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE)
    private val TIKTOK_HOST = Pattern.compile(
        "https?://([a-z0-9-]+\\.)*(tiktok\\.com|tiktokv\\.com|tiktokv\\.eu|musical\\.ly)(/|$)",
        Pattern.CASE_INSENSITIVE,
    )
    private val SHORT = Pattern.compile(
        "https?://(?:(?:vt|vm)\\.tiktok\\.com|(?:www\\.)?tiktok\\.com/t)/[A-Za-z0-9_-]+/?",
        Pattern.CASE_INSENSITIVE,
    )
    private val CONTENT_PATH = Pattern.compile(
        "https?://(?:www\\.|m\\.)?tiktok\\.com/@[^/?#]+(?:/(?:video|photo)/\\d+)?/?(?=[?#]|$)",
        Pattern.CASE_INSENSITIVE,
    )
    private val TRACKING = setOf(
        "_r", "_t", "_d", "_svg", "share_item_id", "share_link_id", "share_app_id", "share_app_name",
        "share_scene", "share_uid", "share_author_id", "share_iid", "sharer_language", "timestamp", "tt_from",
        "u_code", "ug_btm", "ugbiz_name", "user_id", "sec_user_id", "source", "utm_source", "utm_medium",
        "utm_campaign", "utm_term", "utm_content", "enter_from", "enter_method", "iid", "device_id", "did",
        "aid", "web_id", "webid", "mstoken", "region", "sender_device", "sender_web_id", "is_from_webapp",
        "is_copy_url", "checksum", "enable_checksum", "sec_uid", "social_share_type", "social_sharing",
        "language", "refer", "preview_pb",
    )
    private val RESOLVER = Executors.newSingleThreadExecutor { task ->
        Thread(Safe.run("clean links", task), "tiktok-clean-links").apply { isDaemon = true }
    }

    @JvmStatic
    fun install() {
        Hooks.hookAll(ClipboardManager::class.java, "setPrimaryClip", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.CLEAN_LINKS) || call.args.isEmpty()) return
                val clip = call.args[0] as? ClipData ?: return
                if (clip.itemCount == 0) return
                val cleaned = ArrayList<String>(clip.itemCount)
                var changed = false
                for (index in 0 until clip.itemCount) {
                    val text = clip.getItemAt(index).text ?: return
                    val value = cleanText(text.toString())
                    changed = changed || !value.contentEquals(text)
                    cleaned.add(value)
                }
                if (changed) call.args[0] = replace(clip, cleaned)
                if (clip.itemCount == 1 && SHORT.matcher(cleaned[0]).find()) {
                    expandLater(WeakReference(call.thisObject as ClipboardManager), cleaned[0])
                }
            }
        })
    }

    private fun replace(clip: ClipData, texts: List<String>): ClipData {
        val replacement = ClipData(clip.description, ClipData.Item(texts[0]))
        for (index in 1 until texts.size) replacement.addItem(ClipData.Item(texts[index]))
        return replacement
    }

    private fun expandLater(clipboard: WeakReference<ClipboardManager>, copied: String) {
        RESOLVER.execute(Safe.run("clean links") {
            val expanded = LinkedHashMap<String, String>()
            val matcher = SHORT.matcher(copied)
            while (matcher.find()) {
                val target = resolve(matcher.group())
                if (target != null) expanded[matcher.group()] = target
            }
            if (expanded.isEmpty()) return@run
            var result = copied
            for ((k, v) in expanded) result = result.replace(k, v)
            val finalText = result
            Handler(Looper.getMainLooper()).post(Safe.run("clean links") {
                val manager = clipboard.get()
                if (manager == null || !Prefs.on(Prefs.CLEAN_LINKS)) return@run
                try {
                    val current = manager.primaryClip ?: return@run
                    if (current.itemCount != 1) return@run
                    val text = current.getItemAt(0).text ?: return@run
                    if (!copied.contentEquals(text)) return@run
                    manager.setPrimaryClip(ClipData(current.description, ClipData.Item(finalText)))
                    RuntimeLog.log("clean links: expanded ${expanded.size} short link(s)")
                } catch (error: RuntimeException) {
                    RuntimeLog.log("clean links: clipboard unavailable ${error.javaClass.simpleName}")
                }
            })
        })
    }

    private fun resolve(shortLink: String): String? {
        var current = shortLink
        for (hop in 0 until 3) {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 5_000
                    readTimeout = 5_000
                }
                val code = connection.responseCode
                val location = connection.getHeaderField("Location")
                if (code < 300 || code >= 400 || location == null) return null
                current = URL(URL(current), location).toString()
            } catch (error: Exception) {
                RuntimeLog.log("clean links: short link not resolved ${error.javaClass.simpleName}")
                return null
            } finally {
                connection?.disconnect()
            }
            if (!SHORT.matcher(current).matches()) {
                val clean = cleanUrl(current)
                val fragment = clean.indexOf('#')
                val head = if (fragment < 0) clean else clean.substring(0, fragment)
                return if (CONTENT_PATH.matcher(head).matches()) clean else null
            }
        }
        return null
    }

    @JvmStatic
    fun cleanText(text: String): String {
        val matcher = URL_PATTERN.matcher(text)
        val out = StringBuffer()
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(cleanUrl(matcher.group())))
        }
        matcher.appendTail(out)
        return out.toString()
    }

    @JvmStatic
    fun cleanUrl(url: String): String {
        if (!TIKTOK_HOST.matcher(url).find()) return url
        val query = url.indexOf('?')
        if (query < 0) return url
        val hash = url.indexOf('#', query)
        val base = url.substring(0, query)
        val fragment = if (hash < 0) "" else url.substring(hash)
        if (CONTENT_PATH.matcher(base).matches()) return base + fragment
        val params = if (hash < 0) url.substring(query + 1) else url.substring(query + 1, hash)
        val kept = StringBuilder()
        for (pair in params.split("&")) {
            if (pair.isEmpty()) continue
            val equals = pair.indexOf('=')
            val key = (if (equals < 0) pair else pair.substring(0, equals)).lowercase(Locale.ROOT)
            if (TRACKING.contains(key)) continue
            kept.append(if (kept.isEmpty()) '?' else '&').append(pair)
        }
        return base + kept + fragment
    }
}
