package com.eigenlux.roamer.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Unit tests for [LocationSpoof] coordinate resolution and micro-drift bounds.
 */
class LocationSpoofTest {

    @Test
    fun `resolves curated city coordinates and falls back cleanly`() {
        assertEquals(35.6762 to 139.6503, LocationSpoof.coordsForCountry("JP"))
        assertEquals(52.5200 to 13.4050, LocationSpoof.coordsForCountry("de"))
        assertEquals(37.7749 to -122.4194, LocationSpoof.coordsForCountry("zz"))
    }

    @Test
    fun `micro-drift is deterministic per bucket and stays within bounds`() {
        val (baseLat, baseLon) = LocationSpoof.coordsForCountry("jp")
        val p1 = LocationSpoof.driftedCoords(baseLat, baseLon, maxMeters = 5.0, bucket = 12345L)
        val p2 = LocationSpoof.driftedCoords(baseLat, baseLon, maxMeters = 5.0, bucket = 12345L)
        assertEquals(p1, p2)
        // 10 meters ~ 0.00012 deg at Tokyo's latitude
        assertTrue(abs(p1.first - baseLat) < 0.0001)
        assertTrue(abs(p1.second - baseLon) < 0.00015)
    }
}
