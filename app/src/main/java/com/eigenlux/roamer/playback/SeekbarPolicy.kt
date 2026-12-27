package com.eigenlux.roamer.playback

object SeekbarPolicy {
    @JvmStatic
    fun normalizeShowType(requestedType: Int): Int = if (requestedType == 3) 4 else requestedType

    @JvmStatic
    fun liftable(reason: String?): Boolean =
        reason == null || reason.contains("state: 2,") || reason.contains("state: 4,") || reason.contains("state: 6,")

    @JvmStatic
    fun shouldForceShow(
        originalResult: Boolean,
        hasVideo: Boolean,
        isAd: Boolean,
        isLive: Boolean,
        isPhoto: Boolean,
    ): Boolean = originalResult || (hasVideo && !isAd && !isLive && !isPhoto)
}
