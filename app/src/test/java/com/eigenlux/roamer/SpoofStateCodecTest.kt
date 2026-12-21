package com.eigenlux.roamer

import com.eigenlux.roamer.core.MccUtil
import com.eigenlux.roamer.data.SimSpoofEntry
import com.eigenlux.roamer.data.SpoofState
import com.eigenlux.roamer.data.SpoofStateCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [SpoofStateCodec] and MCC/MNC lookup helpers.
 */
class SpoofStateCodecTest {

    @Test
    fun `round-trip preserves spoof flags, enrolled apps, and per-slot entries`() {
        val original = SpoofState(
            spoofMccMnc = true,
            spoofNetwork = false,
            regionMasterOn = true,
            primaryLocale = "ja-JP",
            defaultSubId = 2,
            enrolledApps = setOf("com.example.a", "com.example.b"),
            entries = mapOf(
                2 to SimSpoofEntry(subId = 2, slotIndex = 0, iso = "jp", carrier = "NTT docomo", mcc = "440", mnc = "10"),
                5 to SimSpoofEntry(subId = 5, slotIndex = 1, iso = "us", carrier = "AT&T", mcc = "310", mnc = "410"),
            ),
        )
        val decoded = SpoofStateCodec.decode(SpoofStateCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals("44010", decoded.resolve(subId = 2)?.mccMnc)
        assertEquals("us", decoded.resolve(slotIndex = 1)?.iso)
        assertEquals("jp", decoded.resolve()?.iso)
    }

    @Test
    fun `invalid or blank json falls back to default state`() {
        val state = SpoofStateCodec.decode("not-json")
        assertTrue(state.spoofMccMnc)
        assertTrue(state.spoofNetwork)
        assertFalse(state.regionMasterOn)
        assertNull(state.resolve())
    }

    @Test
    fun `mcc and mnc lookups resolve curated values and fallback cleanly`() {
        assertEquals("440", MccUtil.mccForCountry("jp"))
        assertEquals("10", MccUtil.mncForCarrier("jp", "NTT docomo"))
        assertEquals("310", MccUtil.mccForCountry("US"))
        assertEquals("410", MccUtil.mncForCarrier("us", "AT&T"))
        assertEquals("01", MccUtil.mncForCarrier("jp", "Unknown Carrier"))
    }
}
