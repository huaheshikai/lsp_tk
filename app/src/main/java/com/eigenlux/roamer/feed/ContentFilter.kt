package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog

/** What a video is: paid/shop content, AI label, user filter match, and search ads. */
object ContentFilter {
    private const val SEARCH_ITEM =
        "com.ss.android.ugc.aweme.search.pages.result.topsearch.core.model.SearchMixFeed"

    enum class Match { KEEP, HIDE, BLOCK_COUNTRY }

    @JvmStatic
    fun isPromo(aweme: Any?): Boolean {
        if (aweme == null) return false
        if (Reflect.callBoolean(aweme, "isPaidContent")) return true
        val products = Reflect.call(aweme, "getProductsInfo")
        if (products is Collection<*> && products.isNotEmpty()) return true
        val count = Reflect.call(aweme, "getProductsCount")
        if (count is Number && count.toLong() > 0) return true
        return Reflect.call(aweme, "getOutflowProductData") != null ||
            Reflect.call(aweme, "getEcomAnchorViewObject") != null
    }

    @JvmStatic
    fun isAi(aweme: Any?): Boolean {
        if (aweme == null) return false
        val info = Reflect.call(aweme, "getAigcInfo")
        if (info != null) {
            if (Reflect.getBoolean(info, "createByAI")) return true
            val label = Reflect.call(info, "getAIGCLabelType")
            if (label is Number && label.toInt() > 0) return true
        }
        val moderation = Reflect.call(aweme, "getModerationAigcInfo")
        if (moderation != null) {
            val label = Reflect.get(moderation, "moderationAigcLabelType")
            if (label is Number && label.toInt() > 0) return true
        }
        return false
    }

    @JvmStatic
    fun match(aweme: Any?, rules: FilterRules): Match {
        if (aweme == null) return Match.KEEP
        val countries = rules.hasCountries()
        var author = if (countries) PostRegion.author(aweme) else null
        if (countries && PostRegion.blocked(aweme, author, rules)) return Match.BLOCK_COUNTRY
        if (rules.minLikes > 0 || rules.minViews > 0) {
            val statistics = Reflect.call(aweme, "getStatistics")
            if (statistics != null) {
                if (rules.minLikes > 0 && rules.hidesLikes(number(Reflect.call(statistics, "getDiggCount")))) {
                    return Match.HIDE
                }
                if (rules.minViews > 0 && rules.hidesViews(number(Reflect.call(statistics, "getPlayCount")))) {
                    return Match.HIDE
                }
            }
        }
        if (rules.hasAuthors()) {
            if (!countries) author = PostRegion.author(aweme)
            if (author != null && (rules.hidesAuthor(Reflect.call(author, "getUniqueId") as? String) ||
                    rules.hidesAuthor(Reflect.call(author, "getNickname") as? String))
            ) {
                return Match.HIDE
            }
        }
        if (!rules.hasWords()) return Match.KEEP
        if (rules.hidesDescription(Reflect.call(aweme, "getDesc") as? String)) return Match.HIDE
        val extras = Reflect.call(aweme, "getTextExtra")
        if (extras is Collection<*>) {
            for (extra in extras) {
                if (rules.hidesHashtag(Reflect.call(extra, "getHashTagName") as? String)) return Match.HIDE
            }
        }
        return Match.KEEP
    }

    @JvmStatic
    fun installSearch(loader: ClassLoader) {
        val item = Hooks.findClass(SEARCH_ITEM, loader)
        if (item == null) {
            RuntimeLog.log("search ads filter unavailable")
            return
        }
        val none = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.PROMO)) call.setResult(null)
            }
        }
        var hooks = 0
        for (name in arrayOf("getPreciseAd", "getAiAdCard", "getBrandZoneCard")) {
            try {
                Hooks.hookAll(item, name, none)
                hooks++
            } catch (_: Throwable) {
            }
        }
        val video = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.PROMO)) return
                val aweme = Reflect.get(call.thisObject, "aweme")
                if (FeedFilter.isAd(aweme) || isPromo(aweme)) {
                    call.setResult(if (call.getResult() is Boolean) false else null)
                }
            }
        }
        for (name in arrayOf("getAweme", "isAweme", "isVisualSearchAweme")) {
            try {
                Hooks.hookAll(item, name, video)
                hooks++
            } catch (_: Throwable) {
            }
        }
        RuntimeLog.log("search ads filter: hooks=$hooks")
    }

    private fun number(value: Any?): Long = if (value is Number) value.toLong() else -1L
}
