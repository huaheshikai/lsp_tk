package com.eigenlux.roamer.chat

object StreakEligibility {
    private const val MILLIS_THRESHOLD = 10_000_000_000L

    @JvmStatic
    fun isAtRisk(
        hasStreak: Boolean,
        hasPeer: Boolean,
        activeStart: Long,
        activeBefore: Long,
        endAt: Long,
        nowMillis: Long
    ): Boolean {
        if (!hasStreak || !hasPeer || activeStart <= 0 || activeBefore <= 0) return false
        if (activeStart > activeBefore || endAt <= activeBefore) return false

        val now = if (usesMilliseconds(activeStart, activeBefore, endAt)) nowMillis else nowMillis / 1000L
        return now in activeBefore until endAt
    }

    private fun usesMilliseconds(vararg values: Long): Boolean = values.any { it > MILLIS_THRESHOLD }
}
