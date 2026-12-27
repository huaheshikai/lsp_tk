package com.eigenlux.roamer.chat

object StreakPeerPolicy {
    @JvmStatic
    fun directPeer(conversationType: Long, account: String?, userIds: List<String?>?): String? {
        if (conversationType != 1L || !validId(account) || userIds == null) return null
        val unique = HashSet<String>()
        for (userId in userIds) {
            if (!validId(userId)) return null
            unique.add(userId!!)
        }
        if (unique.size != 2 || !unique.remove(account)) return null
        return unique.iterator().next()
    }

    @JvmStatic
    fun validId(value: String?): Boolean {
        if (value == null || !value.matches(Regex("[1-9][0-9]{0,18}"))) return false
        return try {
            value.toLong() > 0
        } catch (_: NumberFormatException) {
            false
        }
    }
}
