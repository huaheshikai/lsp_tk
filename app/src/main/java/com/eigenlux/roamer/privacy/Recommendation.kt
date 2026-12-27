package com.eigenlux.roamer.privacy

import android.app.Application
import android.content.res.Resources
import com.eigenlux.roamer.core.FeedLanguages
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.RuntimeLog

/** TikTok 48.2.4 uses both a comma-separated content preference and a list of language codes. */
object Recommendation {
    @Volatile
    private var app: Application? = null

    @JvmStatic
    fun language(): String {
        val resources = app?.resources ?: Resources.getSystem()
        var language = resources.configuration.locales[0].language
        if (language.isEmpty()) language = Resources.getSystem().configuration.locales[0].language
        return language.ifEmpty { "en" }
    }

    @JvmStatic
    fun preference(appLanguage: String): FeedLanguages {
        val choices = if (Prefs.on(Prefs.FILTER_LANGUAGE)) Prefs.text(Prefs.FEED_LANGUAGES) else ""
        return FeedLanguages.forSelection(choices, appLanguage)
    }

    @JvmStatic
    fun install(context: Application, loader: ClassLoader) {
        app = context
        val languageHook = object : Hooks.Replace() {
            override fun replace(call: Hooks.Call): Any {
                val selected = preference(language())
                return selected.csv.ifEmpty { language() }
            }
        }
        Hooks.findClass("com.ss.android.ugc.aweme.contentlanguage.ContentLanguageServiceImpl", loader)?.let { service ->
            try {
                Hooks.findAndHook(service, "getContentLanguage", languageHook)
                Hooks.findAndHook(service, "getLanguage", object : Hooks.Replace() {
                    override fun replace(call: Hooks.Call): Any = preference(language()).requestList()
                })
            } catch (error: Throwable) {
                RuntimeLog.log("content language unavailable: ${error.javaClass.simpleName}")
            }
        }
        Hooks.findClass("com.ss.android.ugc.aweme.contentlanguage.api.ContentLanguageGuideServiceImpl", loader)?.let { guide ->
            try {
                Hooks.findAndHook(guide, "getContentLanguage", languageHook)
            } catch (_: Throwable) {
            }
        }
    }
}
