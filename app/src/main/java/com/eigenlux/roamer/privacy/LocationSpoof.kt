package com.eigenlux.roamer.privacy


import com.eigenlux.roamer.core.*
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.Executor
import java.util.function.Consumer
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Virtual GPS spoofing with deterministic 3-second micro-drift and mock-location flag hiding.
 * Coordinates follow the active spoof region configured in TikTok mod settings.
 */
object LocationSpoof {

    private val FALLBACK_COORDS = 37.7749 to -122.4194 // San Francisco

    internal val CITY_COORDS: Map<String, Pair<Double, Double>> = mapOf(
        "us" to (37.7749 to -122.4194),
        "jp" to (35.6762 to 139.6503),
        "kr" to (37.5665 to 126.9780),
        "gb" to (51.5072 to -0.1276),
        "de" to (52.5200 to 13.4050),
        "fr" to (48.8566 to 2.3522),
        "sg" to (1.3521 to 103.8198),
        "tw" to (25.0330 to 121.5654),
        "hk" to (22.3193 to 114.1694),
        "au" to (-33.8688 to 151.2093),
        "ca" to (43.6532 to -79.3832),
        "br" to (-23.5505 to -46.6333),
        "my" to (3.1390 to 101.6869),
        "th" to (13.7563 to 100.5018),
        "vn" to (10.8231 to 106.6297),
        "id" to (-6.2088 to 106.8456),
        "ph" to (14.5995 to 120.9842),
        "in" to (19.0760 to 72.8777),
        "it" to (41.9028 to 12.4964),
        "es" to (40.4168 to -3.7038),
        "nl" to (52.3676 to 4.9041),
        "ch" to (47.3769 to 8.5417),
        "ru" to (55.7558 to 37.6173),
        "ae" to (25.2048 to 55.2708),
        "nz" to (-36.8485 to 174.7633),
        "tr" to (41.0082 to 28.9784),
        "sa" to (24.7136 to 46.6753),
        "il" to (32.0853 to 34.7818),
        "se" to (59.3293 to 18.0686),
        "no" to (59.9139 to 10.7522),
        "dk" to (55.6761 to 12.5683),
        "fi" to (60.1699 to 24.9384),
        "pl" to (52.2297 to 21.0122),
        "ua" to (50.4501 to 30.5234),
        "at" to (48.2082 to 16.3738),
        "be" to (50.8503 to 4.3517),
        "pt" to (38.7223 to -9.1393),
        "ie" to (53.3498 to -6.2603),
        "gr" to (37.9838 to 23.7275),
        "cz" to (50.0755 to 14.4378),
        "mx" to (19.4326 to -99.1332),
        "ar" to (-34.6037 to -58.3816),
        "cl" to (-33.4489 to -70.6693),
        "co" to (4.7110 to -74.0721),
        "za" to (-26.2041 to 28.0473),
        "eg" to (30.0444 to 31.2357),
        "ng" to (6.5244 to 3.3792),
        "pk" to (24.8607 to 67.0011),
        "bd" to (23.8103 to 90.4125),
    )

    @JvmStatic
    fun coordsForCountry(iso: String?): Pair<Double, Double> {
        val key = iso?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return CITY_COORDS[key] ?: FALLBACK_COORDS
    }

    /**
     * Produces a smooth micro-drift within [maxMeters] keyed by [bucket] (defaults to 3-second slots).
     */
    @JvmStatic
    fun driftedCoords(
        baseLat: Double,
        baseLon: Double,
        maxMeters: Double = 5.0,
        bucket: Long = System.currentTimeMillis() / 3_000L,
    ): Pair<Double, Double> {
        val h1 = mix(bucket)
        val h2 = mix(bucket xor -0x61c8864680b583ebL)
        val radius = sqrt((h1 and 0xFFFFFFL).toDouble() / 0xFFFFFFL.toDouble()) * maxMeters
        val angle = ((h2 and 0xFFFFFFL).toDouble() / 0xFFFFFFL.toDouble()) * 2.0 * Math.PI
        val dLat = (radius * cos(angle)) / 111_320.0
        val cosLat = cos(Math.toRadians(baseLat)).coerceAtLeast(0.01)
        val dLon = (radius * sin(angle)) / (111_320.0 * cosLat)
        return (baseLat + dLat) to (baseLon + dLon)
    }

    private fun mix(x: Long): Long {
        var z = x + -0x61c8864680b583ebL
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun buildLocation(provider: String?, iso: String?): Location {
        val (baseLat, baseLon) = coordsForCountry(iso)
        val (lat, lon) = driftedCoords(baseLat, baseLon)
        return Location(provider?.takeIf { it.isNotBlank() } ?: LocationManager.GPS_PROVIDER).apply {
            latitude = lat
            longitude = lon
            accuracy = 8.5f
            altitude = 15.0
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    @JvmStatic
    fun install(): Int {
        var hooks = 0

        // Hide mock-location indicators
        val notMock = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.FAKE_GPS)) call.setResult(false)
            }
        }
        hooks += Hooks.hookAll(Location::class.java, "isFromMockProvider", notMock)
        if (Build.VERSION.SDK_INT >= 31) {
            hooks += Hooks.hookAll(Location::class.java, "isMock", notMock)
        }

        // Report location as enabled when virtual GPS is active
        val enabled = object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (Prefs.on(Prefs.FAKE_GPS)) call.setResult(true)
            }
        }
        hooks += Hooks.hookAll(LocationManager::class.java, "isLocationEnabled", enabled)
        hooks += Hooks.hookAll(LocationManager::class.java, "isProviderEnabled", enabled)

        // Last known location
        hooks += Hooks.hookAll(LocationManager::class.java, "getLastKnownLocation", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.FAKE_GPS)) return
                val provider = call.args.firstOrNull() as? String
                call.setResult(buildLocation(provider, activeIso()))
            }
        })

        // One-shot current location (API 30+)
        hooks += Hooks.hookAll(LocationManager::class.java, "getCurrentLocation", object : Hooks.Hook() {
            override fun before(call: Hooks.Call) {
                if (!Prefs.on(Prefs.FAKE_GPS)) return
                val provider = call.args.firstOrNull() as? String
                val executor = call.args.firstOrNull { it is Executor } as? Executor
                @Suppress("UNCHECKED_CAST")
                val consumer = call.args.firstOrNull { it is Consumer<*> } as? Consumer<Location>
                if (consumer != null) {
                    val fake = buildLocation(provider, activeIso())
                    if (executor != null) {
                        executor.execute { runCatching { consumer.accept(fake) } }
                    } else {
                        runCatching { consumer.accept(fake) }
                    }
                    call.setResult(null)
                }
            }
        })

        return hooks
    }

    private fun activeIso(): String {
        val feed = Prefs.text(Prefs.FEED_REGION)
        if (!feed.isNullOrBlank()) return feed
        val sim = Prefs.region()
        if (!sim.isNullOrBlank()) return sim
        return "us"
    }
}
