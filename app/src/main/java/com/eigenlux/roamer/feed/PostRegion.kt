package com.eigenlux.roamer.feed

import com.eigenlux.roamer.core.Reflect
import com.golda.patchertiktok.RegionFlag

/** The post and its creator may have different regions. */
object PostRegion {
    private val GETTERS = arrayOf("getRegion", "getAccountRegion", "getIsoCountryCode", "getCountry")
    private val FIELDS = arrayOf("region", "accountRegion", "isoCountryCode", "country")

    @JvmStatic
    fun author(post: Any?): Any? = Reflect.call(post, "getAuthor") ?: Reflect.get(post, "author")

    @JvmStatic
    fun creator(user: Any?): String? {
        if (user == null) return null
        for (i in GETTERS.indices) {
            val value = code(Reflect.call(user, GETTERS[i])) ?: code(Reflect.get(user, FIELDS[i]))
            if (value != null) return value
        }
        return null
    }

    @JvmStatic
    fun video(post: Any?): String? =
        code(Reflect.call(post, "getRegion")) ?: code(Reflect.get(post, "region"))

    private fun code(value: Any?): String? {
        if (value !is String) return null
        val code = value.trim()
        if (!RegionFlag.valid(code) || code.equals("ZZ", true) ||
            code.equals("XX", true) || code.equals("UN", true)
        ) {
            return null
        }
        return code
    }

    @JvmStatic
    fun blocked(post: Any?, author: Any?, rules: FilterRules): Boolean =
        rules.hidesCountry(creator(author)) || rules.hidesCountry(video(post))
}
