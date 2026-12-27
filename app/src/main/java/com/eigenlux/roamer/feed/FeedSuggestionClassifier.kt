package com.eigenlux.roamer.feed

import java.util.Locale

object FeedSuggestionClassifier {
    @JvmStatic
    fun shouldRemove(
        familiar: Boolean,
        hasRelationInfo: Boolean,
        hasAcquaintanceMarker: Boolean,
    ): Boolean = hasAcquaintanceMarker || (familiar && hasRelationInfo)

    @JvmStatic
    fun hasAcquaintanceMarker(value: Any?): Boolean {
        if (value !is CharSequence) return false
        val normalized = value.toString().trim().lowercase(Locale.ROOT)
        if (normalized.isEmpty()) return false
        return normalized == "maf" ||
            normalized.contains("people_you_may_know") ||
            normalized.contains("people you may know") ||
            normalized.contains("may_know") ||
            normalized.contains("acquaint") ||
            (normalized.contains("вероятн") && normalized.contains("знаком")) ||
            (normalized.contains("возможн") && normalized.contains("знаком")) ||
            (normalized.contains("personen") && normalized.contains("kennen"))
    }
}
