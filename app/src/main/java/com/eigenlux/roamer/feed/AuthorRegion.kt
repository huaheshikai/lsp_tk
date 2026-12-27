package com.eigenlux.roamer.feed

import android.app.Activity
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.golda.patchertiktok.RegionCard
import com.golda.patchertiktok.RegionFlag
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Shows the creator's country as a flag after the post date or on profile names. */
object AuthorRegion {
    private const val PANEL = "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel"
    private const val DATE_LABEL = "tv_post_time"
    private const val USER = "com.ss.android.ugc.aweme.profile.model.User"
    private const val PROFILE_MODEL = "com.ss.android.ugc.profile.platform.base.viewmodel.ProfilePlatformViewModel"
    private const val ACCOUNT_NAME =
        "com.ss.android.ugc.profile.platform.business.header.business.info.business.userinfo.base.AccountNameInfoComponent"
    private val MAIN = Handler(Looper.getMainLooper())

    private var profileUser = WeakReference<Any>(null)
    private var accountName = WeakReference<TextView>(null)

    private const val PAGER = "com.ss.android.ugc.aweme.common.widget.VerticalViewPager"
    private const val FLAG = "com.golda.patchertiktok.flag"
    private const val OWNER = "com.golda.patchertiktok.flagOwner"
    private const val WATCHED = "com.golda.patchertiktok.flagWatched"
    private const val WRITTEN = "com.golda.patchertiktok.flagWritten"
    private var currentAweme: Method? = null
    private var pager: Method? = null
    private var dateId = 0

    private val SEEN = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>): Boolean = size > 512
    }

    @JvmStatic
    fun install(loader: ClassLoader) {
        installProfile(loader)
        val panel = Hooks.findClass(PANEL, loader)
        val reader = panel?.let { RenderedAdSkip.currentAweme(it) }
        if (panel == null || reader == null) {
            RuntimeLog.log("author region unavailable: feed panel not found")
            return
        }
        currentAweme = reader
        reader.isAccessible = true
        for (method in Reflect.methods(panel)) {
            if (method.parameterCount == 0 && method.returnType.name == PAGER) {
                method.isAccessible = true
                pager = method
            }
        }
        var hooks = 0
        for (method in Reflect.methods(panel)) {
            if (method.name != "onRenderFirstFrame" || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (Prefs.on(Prefs.AUTHOR_REGION) || Prefs.on(Prefs.EXACT_TIME) || Prefs.on(Prefs.VIDEO_INFO)) {
                        show(call.thisObject)
                    }
                }
            })
            hooks++
        }
        if (pager == null || hooks == 0) RuntimeLog.log("author region unavailable: feed binding not found")
        RuntimeLog.log("author region: hooks=$hooks")
    }

    private fun profileWanted(): Boolean =
        Prefs.on(Prefs.AUTHOR_REGION) || Prefs.on(Prefs.ACCOUNT_DATE) || Prefs.on(Prefs.COPY_PROFILE)

    private fun id(view: View): Int {
        if (dateId == 0) {
            @Suppress("DiscouragedApi")
            dateId = view.resources.getIdentifier(DATE_LABEL, "id", view.context.packageName)
            if (dateId == 0) dateId = -1
        }
        return dateId
    }

    private fun pin(label: TextView, flag: String?, owner: String?) {
        Hooks.setExtra(label, FLAG, flag)
        Hooks.setExtra(label, OWNER, owner)
        if (Hooks.getExtra(label, WATCHED) == null) {
            Hooks.setExtra(label, WATCHED, true)
            label.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(text: Editable?) {
                    try {
                        if (label.text.toString() == Hooks.getExtra(label, WRITTEN)) return
                        if (Hooks.getExtra(label, OWNER) == null) {
                            val value = text?.toString().orEmpty()
                            val at = if (label.id == dateId) RegionFlag.at(value) else -1
                            Hooks.setExtra(label, FLAG, if (at < 0) null else value.substring(at))
                        }
                        label.post(Safe.run("author region") { refresh(label) })
                    } catch (error: Throwable) {
                        Safe.log("author region", error)
                    }
                }
            })
        }
        refresh(label)
    }

    private fun originalEnd(text: CharSequence, profile: Boolean): Int {
        if (profile) return FeedAuthorLabel.originalEnd(text)
        val at = RegionFlag.at(text.toString())
        return if (at < 0) text.length else at - 1
    }

    private fun refresh(label: TextView) {
        val flag = Hooks.getExtra(label, FLAG)
        val owner = Hooks.getExtra(label, OWNER)
        val text = label.text ?: return
        val end = originalEnd(text, owner != null)
        val matches = owner == null || FeedAuthorLabel.matches(text, 0, end, owner as? String)
        val wanted = matches && flag is String && end > 0 && Prefs.on(Prefs.AUTHOR_REGION)
        if (!wanted) RegionCard.clear(label)
        if (end == text.length && !wanted) return
        val suffix = if (wanted) " $flag" else ""
        if (end + suffix.length == text.length && TextUtils.regionMatches(text, end, suffix, 0, suffix.length)) return
        val result = FeedAuthorLabel.withSuffix(text, end, suffix)
        Hooks.setExtra(label, WRITTEN, result.toString())
        label.text = result
    }

    private fun installProfile(loader: ClassLoader) {
        val user = Hooks.findClass(USER, loader)
        val model = Hooks.findClass(PROFILE_MODEL, loader)
        val component = Hooks.findClass(ACCOUNT_NAME, loader)
        var label: Method? = null
        if (component != null) {
            for (method in Reflect.methods(component)) {
                if (method.parameterCount == 0 && TextView::class.java.isAssignableFrom(method.returnType)) {
                    if (label != null) {
                        label = null
                        break
                    }
                    label = method
                }
            }
        }
        if (user == null || model == null || label == null) {
            RuntimeLog.log("author region on profiles unavailable: profile header not recognised")
            return
        }
        label.isAccessible = true
        val nameView = label
        for (method in Reflect.methods(model)) {
            val position = method.parameterTypes.indexOfFirst { it == user }
            if (position < 0 || method.returnType != Void.TYPE) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val value = call.args[position]
                    if (value == null || !profileWanted()) return
                    profileUser = WeakReference(value)
                    MAIN.post(Safe.run("author region", ::markProfile))
                    MAIN.postDelayed(Safe.run("author region", ::markProfile), 400)
                    MAIN.postDelayed(Safe.run("author region", ::markProfile), 1_200)
                }
            })
        }
        val comp = component ?: return
        for (method in Reflect.methods(comp)) {
            if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) continue
            Hooks.hook(method, object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    if (!profileWanted()) return
                    try {
                        val view = nameView.invoke(call.thisObject)
                        if (view is TextView) accountName = WeakReference(view)
                    } catch (_: Throwable) {
                        return
                    }
                    markProfile()
                    MAIN.postDelayed(Safe.run("author region", ::markProfile), 300)
                }
            })
        }
    }

    private fun markProfile() {
        val name = accountName.get() ?: return
        val user = profileUser.get() ?: return
        val handle = Reflect.call(user, "getUniqueId")
        val nickname = Reflect.call(user, "getNickname")
        val region = userRegion(user)
        remember(handle, region)
        val text = name.text
        if (text.isNullOrEmpty()) return
        val end = originalEnd(text, true)
        val owner = when {
            handle is String && FeedAuthorLabel.matches(text, 0, end, handle) -> handle
            nickname is String && FeedAuthorLabel.matches(text, 0, end, nickname) -> nickname
            else -> return
        }
        AccountDate.show(name, user)
        ProfileCopy.attachName(name, user)
        val flag = if (Prefs.on(Prefs.AUTHOR_REGION)) RegionFlag.of(region) else null
        if (flag != null) RegionCard.attach(name, region, user, null, null)
        else RegionCard.clear(name)
        if (flag != null || Hooks.getExtra(name, WATCHED) != null) pin(name, flag, owner)
    }

    @JvmStatic
    fun userRegion(user: Any?): String? = PostRegion.creator(user)

    private fun show(panel: Any?) {
        if (panel == null) return
        val activity = Reflect.call(panel, "getActivity") as? Activity ?: return
        if (pager == null) return
        val root = activity.window.decorView
        id(root)
        if (Prefs.on(Prefs.AUTHOR_REGION) && dateId > 0 && Looper.myLooper() == Looper.getMainLooper()) {
            mark(panel, false)
        }
        root.post(Safe.run("author region") {
            val date = mark(panel, true)
            if (Prefs.on(Prefs.VIDEO_INFO) && dateId > 0) {
                val post = currentPost(panel)
                if (post != null) verifyDate(root, panel, post, date, false)
            }
        })
    }

    private fun currentPost(panel: Any): Any? = try {
        currentAweme?.invoke(panel)
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: LinkageError) {
        null
    } catch (_: RuntimeException) {
        null
    }

    private fun verifyDate(root: View, panel: Any, post: Any, label: TextView?, last: Boolean) {
        root.postDelayed(
            Safe.run("video info") {
                if (!Prefs.on(Prefs.VIDEO_INFO) || !root.isAttachedToWindow ||
                    currentPost(panel) !== post || VideoInfoTap.boundTo(label, post)
                ) {
                    return@run
                }
                val date = mark(panel, true)
                if (!last && !VideoInfoTap.boundTo(date, post)) verifyDate(root, panel, post, date, true)
            },
            if (last) 770L else 250L,
        )
    }

    private fun mark(panel: Any, laidOut: Boolean): TextView? {
        val reader = currentAweme ?: return null
        val pagerMethod = pager ?: return null
        val aweme: Any
        val feed: Any
        try {
            aweme = reader.invoke(panel) ?: return null
            feed = pagerMethod.invoke(panel) ?: return null
        } catch (_: Throwable) {
            return null
        }
        if (feed !is View) return null
        val label = if (dateId > 0) visibleLabel(feed) else null
        if (label == null && !laidOut) return null
        val author = PostRegion.author(aweme)
        val code = if (Prefs.on(Prefs.AUTHOR_REGION)) region(aweme, author) else null
        if (label != null) {
            FeedAuthorLabel.clear(feed)
            if (code != null) {
                RegionCard.attach(label, code, author, aweme, null)
                pin(label, RegionFlag.of(code), null)
            } else if (Hooks.getExtra(label, WATCHED) != null) {
                RegionCard.clear(label)
                pin(label, null, null)
            }
            if (laidOut && Prefs.on(Prefs.VIDEO_INFO)) VideoInfoTap.bind(label, panel, reader, aweme)
            return label
        }
        val created = if (Prefs.on(Prefs.EXACT_TIME)) {
            FeedDate.millis(Reflect.call(aweme, "getCreateTime"), System.currentTimeMillis())
        } else {
            0L
        }
        FeedAuthorLabel.show(feed, author, aweme, code, if (created == 0L) null else ExactTime.format(created))
        return null
    }

    @JvmStatic
    fun region(aweme: Any?): String? = region(aweme, PostRegion.author(aweme))

    private fun region(aweme: Any?, author: Any?): String? {
        val code = userRegion(author)
        if (RegionFlag.valid(code)) {
            remember(Reflect.call(author, "getUniqueId"), code)
            return code
        }
        return PostRegion.video(aweme)
    }

    private fun remember(handle: Any?, region: String?) {
        if (handle !is String || handle.isEmpty() || region == null || !RegionFlag.valid(region)) return
        synchronized(SEEN) { SEEN[handle] = region }
    }

    @JvmStatic
    fun seen(handle: String?): String? {
        if (handle == null) return null
        return synchronized(SEEN) { SEEN[handle] }
    }

    private fun visibleLabel(view: View): TextView? {
        if (view.visibility != View.VISIBLE || view.alpha == 0f) return null
        if (view.id == dateId && view is TextView) {
            if (!FeedDate.hasContent(view.text)) return null
            val rect = Rect()
            return if (view.getGlobalVisibleRect(rect) && rect.height() > 0) view else null
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                val found = visibleLabel(view.getChildAt(index))
                if (found != null) return found
            }
        }
        return null
    }
}
