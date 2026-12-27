package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.Discovery
import com.eigenlux.roamer.core.FeedLanguages
import com.eigenlux.roamer.core.Hooks
import com.eigenlux.roamer.core.Prefs
import com.eigenlux.roamer.core.Reflect
import com.eigenlux.roamer.core.RuntimeLog
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Removes ads, LIVE, "people you may know", paid/shop and AI videos, and custom filter matches. */
object FeedFilter {
    private const val SNAPSHOT = "com.golda.patchertiktok.cleanFeed"
    private const val RECOMMENDED = "com.golda.patchertiktok.recommendedFeed"
    private const val FEED_SOURCE = "com.ss.android.ugc.aweme.feed.FeedApiService"
    private const val FRIEND_CARD_TYPE = 4004
    private const val FRIEND_CARD_SERVER_TYPE = 49
    private const val FRIEND_CARD_TAG = "friend_recommend_card"
    private const val PANEL = "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel"
    private const val RECOMMEND_PANEL = "com.ss.android.ugc.aweme.feed.panel.RecommendFeedFragmentPanel"

    private val POST_FIELDS = arrayOf("aweme", "mAweme", "item")
    private val SUGGESTION_METHODS = arrayOf(
        "getRelationTextKey", "getRecType", "getFriendTypeStr", "getLabelInfo", "getTabText", "getText", "getKey",
    )
    private val SUGGESTION_FIELDS = arrayOf(
        "relationTextKey", "recType", "friendTypeStr", "labelInfo", "tabText", "text", "key",
    )
    private val LIST_GETTERS = arrayOf(
        arrayOf("com.ss.android.ugc.aweme.feed.module.FollowingInterestFeedResponse", "getAwemeList"),
        arrayOf("com.ss.android.ugc.aweme.relation.model.MaFUserVideoListResponse", "getAwemeList"),
        arrayOf("com.ss.android.ugc.aweme.footnote.detail.repo.FootNoteFeedItemList", "getItems"),
        arrayOf("com.ss.android.ugc.aweme.forward.model.ForwardItemList", "getItems"),
        arrayOf("com.ss.android.ugc.aweme.api.ArtistMusicAwemeResponse", "getAwemeList"),
        arrayOf("com.ss.android.ugc.aweme.music.model.FanSpotlightPickedVideosResponse", "getAwemeList"),
        arrayOf("com.ss.android.ugc.aweme.mix.model.MixCandidateVideosResponse", "getMixVideos"),
        arrayOf("com.ss.android.ugc.aweme.friendstab.api.FriendsFeedResponse", "getAwemeList"),
    )

    @JvmStatic
    fun install(loader: ClassLoader) {
        val feed = Hooks.findClass("com.ss.android.ugc.aweme.feed.model.FeedItemList", loader)
        if (feed != null) hookFeedItemList(feed)
        hookFeedSource(loader)
        hookRecommendationResults(loader)
        for (getter in LIST_GETTERS) {
            val type = Hooks.findClass(getter[0], loader) ?: continue
            Hooks.hookAll(type, getter[1], object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val result = call.getResult() as? List<*> ?: return
                    call.setResult(filter(result))
                }
            })
        }
        hookAdFields(loader)
        RuntimeLog.log("feed filter installed${if (feed == null) " (FeedItemList missing)" else ""}")
    }

    private fun hookFeedItemList(feed: Class<*>) {
        Hooks.hookAll(feed, "setItems", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                val obj = call.thisObject ?: return
                val list = call.args.firstOrNull() as? List<*> ?: return
                val revision = Prefs.revision()
                val forYou = recommended(obj)
                val filtered = filter(list, forYou, true) ?: return
                call.args[0] = filtered
                remember(obj, filtered, forYou, revision)
            }
        })
        Hooks.hookAll(feed, "getItems", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                val obj = call.thisObject ?: return
                val items = call.getResult() as? List<*> ?: return
                val cached = Hooks.getExtra(obj, SNAPSHOT)
                val revision = Prefs.revision()
                val forYou = recommended(obj)
                if (cached is Snapshot && cached.matches(items, forYou, revision)) return
                val filtered = filter(items, forYou) ?: return
                if (filtered !== items) {
                    try {
                        Hooks.setField(obj, "items", filtered)
                    } catch (_: Throwable) {
                    }
                    call.setResult(filtered)
                }
                remember(obj, filtered, forYou, revision)
            }
        })
        Hooks.hookAll(feed, "setPreloadAds", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.ADS) && call.args.isNotEmpty()) call.args[0] = emptyList<Any>()
            }
        })
        Hooks.hookAll(feed, "getPreloadAds", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.ADS)) call.setResult(emptyList<Any>())
            }
        })
        Hooks.hookAll(feed, "setHasAd", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.ADS) && call.args.isNotEmpty()) call.args[0] = false
            }
        })
        Hooks.hookAll(feed, "isHasAd", object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (Prefs.on(Prefs.ADS)) call.setResult(false)
            }
        })
    }

    private fun hookAdFields(loader: ClassLoader) {
        val zero = object : Hooks.Hook() {
            override fun after(call: Hooks.Call) {
                if (!Prefs.on(Prefs.ADS)) return
                val type = (call.method as Method).returnType
                when {
                    type == Int::class.javaPrimitiveType -> call.setResult(0)
                    type == Boolean::class.javaPrimitiveType -> call.setResult(false)
                    !type.isPrimitive -> call.setResult(null)
                }
            }
        }
        hookAll(loader, "com.ss.android.ugc.aweme.feed.model.AwemeRawAd", zero, "getRollType")
        hookAll(loader, "com.ss.android.ugc.aweme.commerce.AwemeCommerceStruct", zero, "getMidRollType", "isEnableMidRoll")
        hookAll(loader, "com.ss.android.ugc.aweme.feed.model.Aweme", zero, "getAdInfo", "getAdExtInfo")
    }

    private fun hookAll(loader: ClassLoader, className: String, hook: Hooks.Hook, vararg names: String) {
        val type = Hooks.findClass(className, loader) ?: return
        for (name in names) {
            try {
                Hooks.hookAll(type, name, hook)
            } catch (_: Throwable) {
            }
        }
    }

    private fun hookFeedSource(loader: ClassLoader) {
        val service = Hooks.findClass(FEED_SOURCE, loader)
        if (service == null || Hooks.hookAll(service, "fetchFeedList", object : Hooks.Hook() {
                override fun after(call: Hooks.Call) {
                    val list = call.getResult() ?: return
                    Hooks.setExtra(list, RECOMMENDED, true)
                    val items = Reflect.get(list, "items") as? List<*> ?: return
                    val revision = Prefs.revision()
                    val filtered = filter(items, true, true) ?: return
                    if (filtered !== items) {
                        try {
                            Hooks.setField(list, "items", filtered)
                        } catch (_: Throwable) {
                        }
                    }
                    remember(list, filtered, true, revision)
                }
            }) == 0
        ) {
            RuntimeLog.log("feed filter: For You source not found, only panel filtering is available")
        }
    }

    private fun recommended(list: Any): Boolean = Hooks.getExtra(list, RECOMMENDED) != null

    private fun remember(owner: Any, items: List<*>, forYou: Boolean, settings: Any) {
        Hooks.setExtra(owner, SNAPSHOT, Snapshot(items, forYou, settings))
    }

    class Snapshot(
        private val items: List<*>,
        private val forYou: Boolean,
        private val settings: Any,
    ) {
        private val entries: Array<Any?> = items.toTypedArray()

        fun matches(current: List<*>, recommended: Boolean, revision: Any): Boolean {
            if (items !== current || forYou != recommended || settings !== revision || entries.size != current.size) {
                return false
            }
            if (current is RandomAccess) {
                for (i in entries.indices) if (entries[i] !== current[i]) return false
            } else {
                var i = 0
                for (value in current) if (entries[i++] !== value) return false
            }
            return true
        }
    }

    @JvmStatic
    @JvmOverloads
    fun filter(items: List<*>?, recommended: Boolean = false, incoming: Boolean = false): List<*>? {
        if (items.isNullOrEmpty()) return items
        val ads = Prefs.on(Prefs.ADS)
        val live = Prefs.on(Prefs.LIVE)
        val suggested = Prefs.on(Prefs.ACQUAINTANCES)
        val promo = Prefs.on(Prefs.PROMO)
        val ai = Prefs.on(Prefs.AI_CONTENT)
        val photos = recommended && Prefs.on(Prefs.HIDE_PHOTOS)
        val rules = if (recommended && Prefs.on(Prefs.CUSTOM_FILTER)) Prefs.rules() else FilterRules.NONE
        val cutoff = if (recommended && Prefs.on(Prefs.OLD_VIDEOS)) {
            System.currentTimeMillis() / 1000 - Prefs.oldVideoSeconds()
        } else {
            0L
        }
        val seen = recommended && incoming && Prefs.on(Prefs.HIDE_SEEN)
        val languages = if (recommended) FeedLanguages.active() else null
        val custom = !rules.isEmpty()
        val personal = ai || photos || custom || languages != null || cutoff > 0 || seen
        if (!ads && !live && !suggested && !promo && !personal) return items
        var filtered: ArrayList<Any?>? = null
        var fallback: Any? = null
        var fallbackTime = -1L
        for (index in items.indices) {
            val item = items[index]
            val aweme = unwrap(item)
            val wrapped = item !== aweme
            var remove = (ads && (isAd(item) || (wrapped && isAd(aweme)))) ||
                (live && (isLive(item) || (wrapped && isLive(aweme)))) ||
                (suggested && isSuggestedAcquaintance(aweme)) ||
                (promo && ContentFilter.isPromo(aweme))
            if (!remove && languages != null && languages.match(aweme) == FeedLanguages.Match.OTHER) remove = true
            val match = if (!remove && custom) ContentFilter.match(aweme, rules) else ContentFilter.Match.KEEP
            if (match == ContentFilter.Match.BLOCK_COUNTRY) remove = true
            if (!remove && personal) {
                var created = if (cutoff > 0) createTime(aweme) else 0L
                val chosen = (ai && ContentFilter.isAi(aweme)) ||
                    (photos && isPhotoPost(aweme)) ||
                    (cutoff > 0 && created > 0 && created < cutoff) ||
                    match == ContentFilter.Match.HIDE ||
                    (seen && SeenVideos.seen(aweme))
                if (chosen) {
                    remove = true
                    if (filtered == null && index == 0 || (filtered != null && filtered.isEmpty())) {
                        if (cutoff <= 0) created = createTime(aweme)
                        if (created > fallbackTime) {
                            fallbackTime = created
                            fallback = item
                        }
                    }
                }
            }
            if (remove) {
                if (filtered == null) {
                    filtered = ArrayList(items.size)
                    for (prev in 0 until index) filtered.add(items[prev])
                }
            } else {
                filtered?.add(item)
            }
        }
        if (filtered != null && filtered.isEmpty() && fallback != null) filtered.add(fallback)
        return filtered ?: items
    }

    @JvmStatic
    fun isPhotoPost(aweme: Any?): Boolean {
        val info = Reflect.call(aweme, "getPhotoModeImageInfo") ?: return false
        var images = Reflect.call(info, "getImageList")
        if (images !is List<*> || images.isEmpty()) {
            images = Reflect.call(info, "getPhotoModeImageList")
        }
        return images is List<*> && images.isNotEmpty()
    }

    private fun createTime(aweme: Any?): Long {
        val value = Reflect.call(aweme, "getCreateTime") as? Number ?: Reflect.get(aweme, "createTime") as? Number
        return value?.toLong() ?: 0L
    }

    private fun unwrap(item: Any?): Any? {
        if (item == null) return null
        for (name in POST_FIELDS) {
            val value = Reflect.get(item, name)
            if (value != null) return value
        }
        return item
    }

    @JvmStatic
    fun isAd(item: Any?): Boolean {
        if (item == null) return false
        if (Reflect.getBoolean(item, "isAd") || Reflect.callBoolean(item, "isAd") ||
            Reflect.callBoolean(item, "isAdAweme") || Reflect.callBoolean(item, "isSoftAd")
        ) {
            return true
        }
        if (Reflect.call(item, "getAwemeRawAd") != null) return true
        val commerce = Reflect.call(item, "getCommerceVideoAuthInfo")
        if (commerce != null && Reflect.callBoolean(commerce, "isPseudoAd") &&
            Reflect.call(commerce, "getPseudoAdData") != null
        ) {
            return true
        }
        return present(Reflect.get(item, "awemeRawAd")) || present(Reflect.get(item, "rawAd"))
    }

    private fun present(value: Any?): Boolean = when (value) {
        is Boolean -> value
        is Number -> value.toLong() > 0
        else -> value != null
    }

    @JvmStatic
    fun isLive(item: Any?): Boolean {
        if (item == null) return false
        val type = Reflect.call(item, "getAwemeType")
        if (type is Number && type.toInt() == 101) return true
        if (Reflect.getBoolean(item, "isLive") || Reflect.callBoolean(item, "isLive") ||
            Reflect.callBoolean(item, "isLiveReplay")
        ) {
            return true
        }
        if (Reflect.call(Reflect.call(item, "getRoomFeedCellStruct"), "getNewLiveRoomData") != null) return true
        return equalsIgnoreCase(Reflect.get(item, "contentType"), "live") ||
            equalsIgnoreCase(Reflect.get(item, "content_type"), "live") ||
            equalsIgnoreCase(Reflect.get(item, "schema"), "aweme://live")
    }

    private fun equalsIgnoreCase(value: Any?, expected: String): Boolean =
        value is String && expected.equals(value, ignoreCase = true)

    @JvmStatic
    fun isFriendCard(aweme: Any?): Boolean {
        if (aweme == null) return false
        val type = Reflect.call(aweme, "getAwemeType")
        if (type is Number && type.toInt() == FRIEND_CARD_TYPE) return true
        val card = Reflect.call(aweme, "getCardInsertInfo") ?: Reflect.get(aweme, "cardInsertInfo") ?: return false
        val cardType = Reflect.call(card, "getCardType") as? Number ?: Reflect.get(card, "cardType") as? Number
        return cardType != null && cardType.toInt() == FRIEND_CARD_SERVER_TYPE
    }

    @JvmStatic
    fun installCardInsertion(loader: ClassLoader) {
        val owners = LinkedHashSet<String>()
        for (hit in Discovery.methodsUsing(FRIEND_CARD_TAG)) owners.add(hit.substring(0, hit.indexOf('#')))
        var hooked = 0
        for (owner in owners) {
            val type = Hooks.findClass(owner, loader) ?: continue
            for (method in Reflect.methods(type)) {
                val p = method.parameterTypes
                if (p.size != 4 || p[0] != Int::class.javaPrimitiveType || p[1] != String::class.java ||
                    p[2] != List::class.java || p[3].name != "kotlin.jvm.functions.Function0" ||
                    method.returnType.name != "kotlin.Pair"
                ) {
                    continue
                }
                try {
                    Hooks.hook(method, object : Hooks.Hook() {
                        override fun before(call: Hooks.Call) {
                            if (Prefs.on(Prefs.ACQUAINTANCES)) call.setResult(null)
                        }
                    })
                    hooked++
                } catch (_: Throwable) {
                }
            }
        }
        RuntimeLog.log("friend card insertion: $hooked hook(s)")
        installInsertions(loader)
    }

    @JvmStatic
    fun forYouPanel(panel: Any?): Boolean {
        val event = Reflect.call(panel, "getEventType")
        if (event != null && event != "") return event == "homepage_hot"
        return panel != null && panel.javaClass.name == RECOMMEND_PANEL
    }

    @JvmStatic
    fun filterInsertion(items: List<*>?, panel: Any?): List<*>? = filter(items, forYouPanel(panel), false)

    private fun hookRecommendationResults(loader: ClassLoader) {
        val panel = Hooks.findClass(RECOMMEND_PANEL, loader) ?: return
        var hooked = 0
        for (method in Reflect.methods(panel)) {
            if (method.returnType != Void.TYPE || Modifier.isStatic(method.modifiers)) continue
            val p = method.parameterTypes
            if (p.size != 2) continue
            val insert = p[0] == Int::class.javaPrimitiveType && p[1] == List::class.java
            if (!insert && !(p[0] == List::class.java && p[1] == Boolean::class.javaPrimitiveType)) continue
            if (Hooks.tryHook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val index = if (insert) 1 else 0
                        val items = call.args[index] as? List<*> ?: return
                        val result = if (insert) filterInsertion(items, call.thisObject)
                        else filterPanelPreferences(items, call.thisObject)
                        if (result === items || result == null) return
                        if (insert && result.isEmpty()) call.setResult(null)
                        else call.args[index] = result
                    }
                })
            ) {
                hooked++
            }
        }
        RuntimeLog.log("For You result hooks: $hooked")
    }

    @JvmStatic
    fun filterPanelPreferences(items: List<*>?, panel: Any?): List<*>? {
        if (items.isNullOrEmpty()) return items
        val rules = if (Prefs.on(Prefs.CUSTOM_FILTER)) Prefs.rules() else FilterRules.NONE
        val languages = FeedLanguages.active()
        if ((languages == null && !rules.hasCountries()) || !forYouPanel(panel)) return items
        var kept: ArrayList<Any?>? = null
        for (i in items.indices) {
            val item = items[i]
            val post = unwrap(item)
            if ((languages != null && languages.match(post) == FeedLanguages.Match.OTHER) ||
                (rules.hasCountries() && PostRegion.blocked(post, PostRegion.author(post), rules))
            ) {
                if (kept == null) {
                    kept = ArrayList(items.size)
                    for (j in 0 until i) kept.add(items[j])
                }
            } else {
                kept?.add(item)
            }
        }
        return kept ?: items
    }

    private fun installInsertions(loader: ClassLoader) {
        val panel = Hooks.findClass(PANEL, loader) ?: return
        var hooked = 0
        for (hit in Discovery.methodsUsing("insertItemList fall to downgrade logic")) {
            for (method in own(panel, hit)) {
                if (method.parameterCount != 1 || method.parameterTypes[0].isPrimitive) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val payload = call.args[0] ?: return
                        for (field in Reflect.fields(payload.javaClass)) {
                            if (field.type != List::class.java || Modifier.isStatic(field.modifiers)) continue
                            field.isAccessible = true
                            val value = field.get(payload) as? List<*> ?: continue
                            if (value.isEmpty()) continue
                            val filtered = filterInsertion(value, call.thisObject)
                            if (filtered === value || filtered == null) continue
                            if (filtered.isEmpty()) {
                                call.setResult(null)
                                return
                            }
                            field.set(payload, filtered)
                        }
                    }
                })
                hooked++
            }
        }
        for (hit in Discovery.methodsUsing("insert called,but not response for position:")) {
            for (method in own(panel, hit)) {
                val p = method.parameterTypes
                if (p.size != 2 || p[0] != Int::class.javaPrimitiveType || p[1] != List::class.java) continue
                Hooks.hook(method, object : Hooks.Hook() {
                    override fun before(call: Hooks.Call) {
                        val items = call.args[1] as? List<*> ?: return
                        val filtered = filterInsertion(items, call.thisObject)
                        if (filtered === items || filtered == null) return
                        if (filtered.isEmpty()) call.setResult(null)
                        else call.args[1] = filtered
                    }
                })
                hooked++
            }
        }
        RuntimeLog.log("feed insertions: $hooked hook(s)")
    }

    private fun own(type: Class<*>, hit: String): List<Method> {
        val parts = hit.split("#", limit = 2)
        if (parts.size != 2 || parts[0] != type.name) return emptyList()
        return Reflect.methods(type).filter { it.name == parts[1] }
    }

    private fun isSuggestedAcquaintance(aweme: Any?): Boolean {
        if (aweme == null) return false
        if (isFriendCard(aweme)) return true
        val relation = Reflect.call(aweme, "getRelationRecommendInfo") ?: Reflect.get(aweme, "relationRecommendInfo")
        if (relation != null) {
            val familiar = Reflect.callBoolean(aweme, "isFamiliar") || Reflect.getBoolean(aweme, "isFamiliar")
            if (FeedSuggestionClassifier.shouldRemove(familiar, true, hasMarker(relation))) return true
        }
        val label = Reflect.call(aweme, "getRelationLabel") ?: Reflect.get(aweme, "relationLabel")
        if (hasMarker(label)) return true
        val feedLabel = Reflect.call(aweme, "getFeedRelationLabel") ?: Reflect.get(aweme, "feedRelationLabel")
        return hasMarker(feedLabel)
    }

    private fun hasMarker(model: Any?): Boolean {
        if (model == null) return false
        for (name in SUGGESTION_METHODS) {
            if (FeedSuggestionClassifier.hasAcquaintanceMarker(Reflect.call(model, name))) return true
        }
        for (name in SUGGESTION_FIELDS) {
            if (FeedSuggestionClassifier.hasAcquaintanceMarker(Reflect.get(model, name))) return true
        }
        return false
    }
}
