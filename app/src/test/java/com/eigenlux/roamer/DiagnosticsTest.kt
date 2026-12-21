package com.eigenlux.roamer

import com.eigenlux.roamer.core.Diagnostics
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for the environment line shown with a failure in the log.
 */
class DiagnosticsTest {

    @Test
    fun `format lists version, Android release, brand, user, and LSPosed API version`() {
        assertEquals(
            "Roamer 1.3.1 · Android 14 (API 34) · samsung · user 10 · LSPosed API 93",
            Diagnostics.format("1.3.1", "14", 34, "samsung", 10, 93),
        )
    }

    @Test
    fun `format marks missing values and an inactive LSPosed module`() {
        assertEquals(
            "Roamer ? · Android ? (API 34) · ? · user 0 · LSPosed inactive",
            Diagnostics.format("", "", 34, "", 0, null),
        )
    }
}
