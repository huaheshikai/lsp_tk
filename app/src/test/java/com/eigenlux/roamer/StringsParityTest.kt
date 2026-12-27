package com.eigenlux.roamer

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies key and placeholder parity between default and values-zh string tables.
 */
class StringsParityTest {

    private val placeholderRegex = Regex("%\\d+\\$[a-zA-Z]")

    private fun resFile(rel: String): File =
        listOf(File(rel), File("app/$rel")).firstOrNull { it.exists() }
            ?: error("resource not found from ${File("").absolutePath}: $rel")

    private fun parseStrings(rel: String): Map<String, String> {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(resFile(rel))
        val nodes = doc.getElementsByTagName("string")
        return buildMap {
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                val name = el.attributes.getNamedItem("name")?.nodeValue ?: continue
                put(name, el.textContent)
            }
        }
    }

    private fun placeholders(text: String): List<String> =
        placeholderRegex.findAll(text).map { it.value }.sorted().toList()

    @Test
    fun `both locales define same keys and placeholders`() {
        val def = parseStrings("src/main/res/values/strings.xml")
        val zh = parseStrings("src/main/res/values-zh/strings.xml")
        assertEquals(def.keys, zh.keys)
        def.forEach { (key, value) ->
            assertEquals(key, placeholders(value), placeholders(zh.getValue(key)))
        }
    }
}
