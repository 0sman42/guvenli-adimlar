package com.guvenliadimlar.app

import com.guvenliadimlar.app.model.SafeZone
import com.guvenliadimlar.app.monitor.LocationTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeZoneTest {

    @Test
    fun haversineDistanceIsAccurate() {
        // Sultanahmet to Taksim ~3.5 km
        val dist = LocationTracker.distanceMeters(41.0054, 28.9768, 41.0369, 28.9850)
        assertTrue("Expected ~3500m, got $dist", dist in 3200.0..3900.0)
        assertEquals(0.0, LocationTracker.distanceMeters(41.0, 29.0, 41.0, 29.0), 0.1)
    }

    @Test
    fun safeZoneInsideOutsideDetection() {
        val zone = SafeZone(enabled = true, name = "Ev", lat = 41.0082, lon = 28.9784, radiusMeters = 300)

        // ~100m away -> inside
        val (outside1, dist1) = LocationTracker.isOutsideSafeZone(zone, 41.0090, 28.9784)
        assertFalse(outside1)
        assertTrue(dist1 in 50..150)

        // ~1km away -> outside
        val (outside2, dist2) = LocationTracker.isOutsideSafeZone(zone, 41.0182, 28.9784)
        assertTrue(outside2)
        assertTrue(dist2 > 900)

        // Disabled zone -> never breached
        val disabled = zone.copy(enabled = false)
        val (outside3, dist3) = LocationTracker.isOutsideSafeZone(disabled, 41.0182, 28.9784)
        assertFalse(outside3)
        assertEquals(-1, dist3)
    }
}
