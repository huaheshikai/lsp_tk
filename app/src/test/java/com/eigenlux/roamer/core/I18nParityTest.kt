package com.eigenlux.roamer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies every I18n enum key has matching entries in both English and Simplified Chinese tables.
 */
class I18nParityTest {

    @Test
    fun `all active I18n tables match enum length`() {
        val expected = I18n.S.values().size
        val tables = I18n.tables()
        assertTrue(tables.containsKey("en"))
        assertTrue(tables.containsKey("zh"))
        tables.forEach { (lang, values) ->
            assertEquals("I18n table '$lang' length mismatch", expected, values.size)
        }
    }
}
