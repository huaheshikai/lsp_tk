package com.eigenlux.roamer

import com.eigenlux.roamer.audit.AuditLevel
import com.eigenlux.roamer.audit.ExitTrace
import com.eigenlux.roamer.audit.IpAuditEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [IpAuditEvaluator] covering DNS checks, trace parsing, and dual-stack evaluation.
 */
class IpAuditTest {

    @Test
    fun `detects domestic Chinese DNS literals`() {
        assertTrue(IpAuditEvaluator.isDomesticChineseDns("223.5.5.5"))
        assertTrue(IpAuditEvaluator.isDomesticChineseDns("114.114.114.114"))
        assertTrue(IpAuditEvaluator.isDomesticChineseDns("119.29.29.29"))
        assertTrue(IpAuditEvaluator.isDomesticChineseDns("2400:3200::1"))
        assertFalse(IpAuditEvaluator.isDomesticChineseDns("1.1.1.1"))
        assertFalse(IpAuditEvaluator.isDomesticChineseDns("8.8.8.8"))
    }

    @Test
    fun `parses cloudflare trace output`() {
        val trace = IpAuditEvaluator.parseCloudflareTrace(
            """
            fl=123f45
            ip=203.0.113.10
            loc=JP
            colo=NRT
            """.trimIndent(),
        )
        assertNotNull(trace)
        assertEquals("203.0.113.10", trace?.ip)
        assertEquals("JP", trace?.country)
        assertEquals("NRT", trace?.detail)
    }

    @Test
    fun `flags restricted IPv4 exit as fail`() {
        val report = IpAuditEvaluator.evaluate(
            vpnActive = false,
            proxyHost = null,
            dnsServers = listOf("223.5.5.5"),
            ipv4 = ExitTrace("114.114.114.114", "CN", "SHA"),
            ipv6 = null,
            tiktokReachable = false,
            tiktokLatencyMs = -1,
        )
        assertEquals(AuditLevel.FAIL, report.overall)
        assertEquals(AuditLevel.FAIL, report.items.first { it.id == "ipv4" }.level)
        assertEquals(AuditLevel.FAIL, report.items.first { it.id == "dns" }.level)
    }

    @Test
    fun `warns on dual-stack mismatch and passes clean environment`() {
        val mismatch = IpAuditEvaluator.evaluate(
            vpnActive = true,
            proxyHost = null,
            dnsServers = listOf("1.1.1.1"),
            ipv4 = ExitTrace("198.51.100.1", "JP", "NRT"),
            ipv6 = ExitTrace("2001:db8::1", "US", "SJC"),
            tiktokReachable = true,
            tiktokLatencyMs = 240,
        )
        assertEquals(AuditLevel.WARN, mismatch.overall)
        assertEquals(AuditLevel.WARN, mismatch.items.first { it.id == "ipv6" }.level)

        val clean = IpAuditEvaluator.evaluate(
            vpnActive = true,
            proxyHost = null,
            dnsServers = listOf("1.1.1.1"),
            ipv4 = ExitTrace("198.51.100.1", "JP", "NRT"),
            ipv6 = null,
            tiktokReachable = true,
            tiktokLatencyMs = 180,
        )
        assertEquals(AuditLevel.PASS, clean.overall)
    }
}
