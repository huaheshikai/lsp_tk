package com.eigenlux.roamer.xposed

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.eigenlux.roamer.BuildConfig
import com.eigenlux.roamer.ablab.AbLab
import com.eigenlux.roamer.ablab.AbOverrides
import com.eigenlux.roamer.chat.AutoStreakManager
import com.eigenlux.roamer.chat.ChatMenu
import com.eigenlux.roamer.chat.InboxReadAll
import com.eigenlux.roamer.chat.MessageTime
import com.eigenlux.roamer.chat.ReadReceipts
import com.eigenlux.roamer.chat.StreakSticker
import com.eigenlux.roamer.chat.UnsentMessages
import com.eigenlux.roamer.core.CrashLog
import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.FeatureStatus
import com.eigenlux.roamer.core.Foreground
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.I18n
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import com.eigenlux.roamer.core.Safe
import com.eigenlux.roamer.core.SafeMode
import com.eigenlux.roamer.core.UpdateCheck
import com.eigenlux.roamer.feed.AuthorRegion
import com.eigenlux.roamer.feed.CommentAuthor
import com.eigenlux.roamer.feed.CommentCopy
import com.eigenlux.roamer.feed.CommentLimit
import com.eigenlux.roamer.feed.CommentMedia
import com.eigenlux.roamer.feed.CommentTranslate
import com.eigenlux.roamer.feed.ContentFilter
import com.eigenlux.roamer.feed.DoubleTapLike
import com.eigenlux.roamer.feed.ExactCounts
import com.eigenlux.roamer.feed.ExactTime
import com.eigenlux.roamer.feed.FeedFilter
import com.eigenlux.roamer.feed.ProfileCopy
import com.eigenlux.roamer.feed.QuickRepostGuard
import com.eigenlux.roamer.feed.RenderedAdSkip
import com.eigenlux.roamer.feed.SeenVideos
import com.eigenlux.roamer.feed.StartupAds
import com.eigenlux.roamer.feed.StoriesSeen
import com.eigenlux.roamer.media.AvatarDownload
import com.eigenlux.roamer.media.Downloads
import com.eigenlux.roamer.media.DownloadsPlus
import com.eigenlux.roamer.media.HdUpload
import com.eigenlux.roamer.media.LiveRecord
import com.eigenlux.roamer.media.PhotoQuality
import com.eigenlux.roamer.media.StoryDownload
import com.eigenlux.roamer.playback.AutoScroll
import com.eigenlux.roamer.playback.Brightness
import com.eigenlux.roamer.playback.CleanScreen
import com.eigenlux.roamer.playback.HoldSpeed
import com.eigenlux.roamer.playback.LiveButton
import com.eigenlux.roamer.playback.OfflineMore
import com.eigenlux.roamer.playback.Overlay
import com.eigenlux.roamer.playback.PlaybackQuality
import com.eigenlux.roamer.playback.PlaybackSpeed
import com.eigenlux.roamer.playback.RefreshRate
import com.eigenlux.roamer.playback.ResumePosition
import com.eigenlux.roamer.playback.Seekbar
import com.eigenlux.roamer.playback.Unmute
import com.eigenlux.roamer.privacy.Analytics
import com.eigenlux.roamer.privacy.CleanLinks
import com.eigenlux.roamer.privacy.DeviceChecks
import com.eigenlux.roamer.privacy.ExternalLinks
import com.eigenlux.roamer.privacy.Ghost
import com.eigenlux.roamer.privacy.LaunchGuard
import com.eigenlux.roamer.privacy.Privacy
import com.eigenlux.roamer.privacy.Recommendation
import com.eigenlux.roamer.privacy.RegionSpoof
import com.eigenlux.roamer.ui.AccentColor
import com.eigenlux.roamer.ui.FontSwap
import com.eigenlux.roamer.ui.InterfaceTweaks
import com.eigenlux.roamer.ui.NavigationBars
import com.eigenlux.roamer.ui.ProfileMenuEntry
import com.eigenlux.roamer.ui.SettingsEntry
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** Everything the module does once TikTok's classes are available, for either entry point. */
internal object Module {
    private val TARGETS = arrayOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill")
    private val LOADED = AtomicBoolean()
    private val STARTED = AtomicBoolean()

    @JvmStatic
    fun targets(packageName: String): Boolean =
        TARGETS[0] == packageName || TARGETS[1] == packageName

    @JvmStatic
    fun load(packageName: String, processName: String, loader: ClassLoader) {
        if (!targets(packageName) || !LOADED.compareAndSet(false, true)) return
        val main = packageName == processName
        if (main) run("safe mode") { SafeMode.enter(packageName) }

        if (main && !SafeMode.active()) {
            // These hooks read their toggle on every call, so they are safe before settings load.
            run("feed filter") { FeedFilter.install(loader) }
            run("search ads") { ContentFilter.installSearch(loader) }
            run("remember clear display") { CleanScreen.install(loader) }
            run("resume position") { ResumePosition.install(loader) }
            run("auto-scroll") { AutoScroll.install(loader) }
            run("comment copy") { CommentCopy.install(loader) }
            run("comment media") { CommentMedia.install(loader) }
            run("external browser") { ExternalLinks.install(loader) }
            run("interface") { InterfaceTweaks.install(loader) }
            run("comment limit") { CommentLimit.install(loader) }
            run("overlay") { Overlay.install(loader) }
            run("author region") { AuthorRegion.install(loader) }
            run("profile copy") { ProfileCopy.install(loader) }
            run("LIVE button") { LiveButton.install(loader) }
            run("downloads") { Downloads.install(loader) }
            run("clean links") { CleanLinks.install() }
            run("rendered ads") { RenderedAdSkip.install(loader) }
            run("invisible mode") { Ghost.install(loader) }
            run("refresh rate") { RefreshRate.install() }
            run("story download") { StoryDownload.install(loader) }
            run("avatar download") { AvatarDownload.install(loader) }
            run("message time") { MessageTime.install(loader) }
            run("chat menu") { ChatMenu.install(loader) }
            run("google login") { googleLoginFix(loader) }
            run("trackers") { Analytics.installTrackers() }
        }
        // Every process: the settings screen and the restart trampoline are swapped in here.
        run("settings host") { SettingsEntry.installHost() }
        Hooks.findAndHook(Application::class.java, "attach", Context::class.java, object : Hooks.Hook() {
            override fun before(param: Hooks.Call) {
                // TikTok loads and caches its fonts while attaching, so the font goes in first.
                if (!main || param.args[0] !is Context) return
                val base = param.args[0] as Context
                run("settings") { Prefs.load(base) }
                if (Prefs.on(Prefs.FONT) && !SafeMode.active()) {
                    run("code index") { Discovery.init(base) }
                    run("font") { FontSwap.install(base, loader) }
                }
            }

            override fun after(param: Hooks.Call) {
                if (STARTED.compareAndSet(false, true)) {
                    startup(param.thisObject as Application, loader, main)
                }
            }
        })
    }

    /** Runs once the Application context exists, before TikTok's own onCreate. */
    private fun startup(app: Application, loader: ClassLoader, main: Boolean) {
        // Every step goes through run(): one that fails must not stop the ones after it.
        run("settings") { Prefs.load(app) }
        if (main) run("A/B lab") {
            AbLab.init(app)
            Prefs.refreshStartSnapshot()
        }
        if (main) run("log") { RuntimeLog.attach(app) }
        if (main) run("crash log") { CrashLog.install(app) }
        if (main && SafeMode.active()) {
            safeStartup(app, loader)
            return
        }
        if (main) run("overlay settings") { Overlay.settingsLoaded() }
        if (main) run("accent color") {
            AccentColor.install()
            AccentColor.installFor(app)
            AccentColor.installIcons(loader)
            AccentColor.applyDarkMode(app)
        }
        run("region") { RegionSpoof.install(loader) }
        run("privacy") { Privacy.install() }
        if (main) run("launch guard") { LaunchGuard.install(app) }
        if (RegionSpoof.active() && Prefs.on(Prefs.REGION_LANGUAGE)) {
            run("recommendation") { Recommendation.install(app, loader) }
        }
        if (!main) return
        run("language") { I18n.use(app.resources.configuration.locales[0]) }
        run("code index") { Discovery.init(app) }
        run("double tap like") { DoubleTapLike.install(loader) }
        if (Prefs.on(Prefs.BLOCK_HOLD_REPOST)) {
            run("hold repost") { QuickRepostGuard.install(loader) }
        }
        run("friend card") { FeedFilter.installCardInsertion(loader) }
        run("seen videos") { SeenVideos.install(app, loader) }
        run("stories seen") { StoriesSeen.install(app, loader) }
        run("unmute") { Unmute.install(loader) }
        run("hd upload") { HdUpload.install(loader) }
        run("read receipts") { ReadReceipts.install(loader) }
        run("unsent messages") { UnsentMessages.install(loader) }
        run("LIVE record") { LiveRecord.install(loader) }
        run("read all") { InboxReadAll.install(loader) }
        run("navigation bars") { NavigationBars.install(loader) }
        run("comment author") { CommentAuthor.install(loader) }
        run("native auto-scroll") { AutoScroll.installNative(loader) }
        run("exact time") { ExactTime.install(loader) }
        run("exact counts") { ExactCounts.install(loader) }
        run("keep brightness") { Brightness.install(loader) }
        run("device checks") { DeviceChecks.install(loader) }
        run("playback quality") { PlaybackQuality.install(loader) }
        run("photo quality") { PhotoQuality.install(loader) }
        run("analytics") { Analytics.install(loader) }
        run("comment translation") {
            val configure = Runnable {
                CommentTranslate.configure(Prefs.on(Prefs.AUTO_TRANSLATE), Prefs.text(Prefs.TRANSLATE_EXCLUDE))
            }
            configure.run()
            Prefs.listen(configure)
            CommentTranslate.install(loader)
        }
        run("playback speed") {
            val configure = Runnable {
                PlaybackSpeed.configure(Prefs.on(Prefs.REMEMBER_SPEED), Prefs.text(Prefs.SPEEDS))
            }
            configure.run()
            Prefs.listen(configure)
            PlaybackSpeed.install(app, loader)
        }
        if (HoldSpeed.enabled()) run("edge speed") { HoldSpeed.install(loader) }
        run("auto-scroll share panel") { AutoScroll.installSharePanel(loader) }
        run("streak sticker") { StreakSticker.prepare(loader) }
        run("downloads plus") {
            val configure = Runnable {
                DownloadsPlus.videoDownloads = Prefs.on(Prefs.QUALITY_PICKER)
                DownloadsPlus.saveAllPhotos = Prefs.on(Prefs.SAVE_ALL_PHOTOS)
            }
            configure.run()
            Prefs.listen(configure)
            DownloadsPlus.install(loader)
        }
        run("A/B lab registry") { AbLab.prepareRegistry(loader) }
        run("A/B overrides") { AbOverrides.install(loader) }
        run("offline videos") { OfflineMore.install(loader) }
        run("startup ads") { StartupAds.install(loader) }
        run("seekbar") { Seekbar.install(loader) }
        run("foreground") { Foreground.install(app) }
        run("settings row") { SettingsEntry.install(app, loader) }
        run("profile menu") { ProfileMenuEntry.install(loader) }
        run("auto streaks") { AutoStreakManager.install(app, loader) }
        run("code index release") { Discovery.release() }
        RuntimeLog.log("${BuildConfig.VERSION_NAME} started in ${app.packageName}")
        run("safe mode") { SafeMode.started() }
        run("A/B lab holdback") { AbLab.started() }
        run("update check") { UpdateCheck.maybeCheck(app) }
    }

    /**
     * After TikTok closed right after starting three times, only the settings row (with the bug
     * report) is installed, and the user is told why everything else is off this time.
     */
    private fun safeStartup(app: Application, loader: ClassLoader) {
        RuntimeLog.log("safe mode: TikTok closed right after starting several times, features are off for this launch")
        run("language") { I18n.use(app.resources.configuration.locales[0]) }
        run("code index") { Discovery.init(app) }
        run("settings row") { SettingsEntry.install(app, loader) }
        run("code index release") { Discovery.release() }
        run("safe mode") { SafeMode.started() }
        Handler(Looper.getMainLooper()).postDelayed(
            Safe.run("safe mode notice") {
                Toast.makeText(app, I18n.get(I18n.S.SAFE_MODE_SHORT), Toast.LENGTH_LONG).show()
            },
            3_000L
        )
    }

    private fun run(name: String, task: () -> Unit) {
        FeatureStatus.begin(name)
        try {
            task()
        } catch (error: Throwable) {
            // Whatever goes wrong here must not stop the features after this one.
            val reason = try {
                FeatureStatus.describe(error)
            } catch (_: Throwable) {
                error.javaClass.simpleName
            }
            FeatureStatus.failed(name, reason)
            RuntimeLog.log("$name unavailable: $error")
        } finally {
            FeatureStatus.end()
        }
    }

    /** TikTok's Google sign-in breaks on devices it considers modified; keep the standard flow. */
    private fun googleLoginFix(loader: ClassLoader) {
        for (name in arrayOf("com.bytedance.lobby.google.GoogleAuth", "com.bytedance.lobby.google.GoogleOneTapAuth")) {
            val type = Hooks.findClass(name, loader) ?: continue
            for (method in Reflect.methods(type)) {
                if (method.parameterTypes.isEmpty() && method.returnType == java.lang.Boolean.TYPE &&
                    Modifier.isFinal(method.modifiers) && Modifier.isPublic(method.modifiers)
                ) {
                    Hooks.hook(method, Hooks.constant(false))
                }
            }
        }
    }
}
