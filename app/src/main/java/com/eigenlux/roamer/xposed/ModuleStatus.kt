package com.eigenlux.roamer.xposed

/**
 * Self-activation probe. [RoamerHookEntry] hooks these methods inside Roamer's own process
 * so the UI can report whether the LSPosed module is active.
 */
object ModuleStatus {

    @JvmStatic
    fun isActive(): Boolean = false

    @JvmStatic
    fun xposedVersion(): Int = 0
}
