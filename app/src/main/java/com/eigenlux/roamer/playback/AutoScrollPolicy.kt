package com.eigenlux.roamer.playback

/** When a looping video counts as finished, kept apart from Android classes for tests. */
object AutoScrollPolicy {
    @JvmStatic
    fun looped(before: Long, now: Long, length: Long): Boolean {
        if (before < 0 || now < 0 || length <= 0) return false
        val tail = maxOf(1_200L, minOf(3_000L, length / 5))
        return before >= length - tail && now < before && now <= 1_500L
    }

    @JvmStatic
    fun photoTime(photos: Int, perPhoto: Long, music: Long): Long {
        val time = maxOf(5_000L, photos * perPhoto + 1_000L)
        return if (music > 0) minOf(time, music) else time
    }
}
