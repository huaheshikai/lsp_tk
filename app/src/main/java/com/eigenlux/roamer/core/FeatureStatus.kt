package com.eigenlux.roamer.core

import java.util.Collections
import java.util.regex.Pattern

/**
 * Which features found what they need in this TikTok build. Every feature installs inside
 * Module's run(); a problem it logs while installing ("... unavailable", "... not found")
 * is kept here for the status screen.
 */
object FeatureStatus {
    private val PROBLEM = Pattern.compile("unavailable|not found|not recognised|ambiguous|missing")
    private val FEATURES: MutableList<String> = Collections.synchronizedList(ArrayList())
    private val PROBLEMS: MutableMap<String, String> = Collections.synchronizedMap(LinkedHashMap())

    @Volatile
    private var current: String? = null

    @JvmStatic
    fun begin(feature: String) {
        current = feature
        if (!FEATURES.contains(feature)) FEATURES.add(feature)
    }

    @JvmStatic
    fun end() {
        current = null
    }

    @JvmStatic
    fun failed(feature: String, reason: String) {
        if (!FEATURES.contains(feature)) FEATURES.add(feature)
        PROBLEMS.putIfAbsent(feature, reason)
    }

    /** Called for every runtime log line; only problems during an install are kept. */
    @JvmStatic
    fun observe(message: String?) {
        val feature = current
        if (feature != null && message != null && PROBLEM.matcher(message).find()) {
            PROBLEMS.putIfAbsent(feature, message)
        }
    }

    @JvmStatic
    fun features(): List<String> = synchronized(FEATURES) { ArrayList(FEATURES) }

    @JvmStatic
    fun problem(feature: String): String? = PROBLEMS[feature]

    /** An install error for the status screen: its type, message and where in the module it came from. */
    @JvmStatic
    fun describe(error: Throwable): String {
        val text = StringBuilder(error.javaClass.simpleName)
        if (error.message != null) text.append(": ").append(error.message)
        for (frame in error.stackTrace) {
            val className = frame.className
            if (!className.startsWith("com.eigenlux.roamer.") && !className.startsWith("com.golda.patchertiktok.")) {
                continue
            }
            val file = frame.fileName
            text.append(" (").append(file ?: className).append(':').append(frame.lineNumber).append(')')
            break
        }
        return if (text.length > 160) text.substring(0, 157) + "…" else text.toString()
    }

    @JvmStatic
    fun problems(): Int = PROBLEMS.size
}
