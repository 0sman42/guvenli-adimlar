package com.guvenliadimlar.app

import com.guvenliadimlar.app.model.LocationPoint
import com.guvenliadimlar.app.model.SafeZone
import com.guvenliadimlar.app.monitor.LocationTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeZoneTest {

    @Test
    fun haversineDistanceIsAccurate() {
        val dist = LocationTracker.distanceMeters(41.0054, 28.9768, 41.0369, 28.9850)
        assertTrue("Expected ~3500m, got $dist", dist in 3200.0..3900.0)
        assertEquals(0.0, LocationTracker.distanceMeters(41.0, 29.0, 41.0, 29.0), 0.1)
    }

    @Test
    fun multiZoneEvaluationIdentifiesInsideAndNearest() {
        val ev = SafeZone(id = "home", enabled = true, name = "Ev", lat = 41.0082, lon = 28.9784, radiusMeters = 250)
        val okul = SafeZone(id = "school", enabled = true, name = "Okul", lat = 41.0200, lon = 28.9800, radiusMeters = 300)
        val off = SafeZone(id = "off", enabled = false, name = "Kurs", lat = 41.0082, lon = 28.9784, radiusMeters = 250)

        val resInside = LocationTracker.evaluateSafeZones(listOf(ev, okul, off), 41.0085, 28.9784)
        assertEquals(listOf("Ev"), resInside.insideZones.map { it.name })
        assertEquals(listOf("Okul"), resInside.outsideZones.map { it.name })
        assertEquals("Ev", resInside.nearestZone?.name)

        val resOutside = LocationTracker.evaluateSafeZones(listOf(ev, okul), 41.0150, 28.9790)
        assertTrue(resOutside.insideZones.isEmpty())
        assertEquals(2, resOutside.outsideZones.size)
        assertEquals("Okul", resOutside.nearestZone?.name)
    }

    @Test
    fun breadcrumbThrottleRespectsTimeAndDistance() {
        val t0 = 1_000_000L
        val last = LocationPoint(41.0082, 28.9784, t0)

        assertTrue(LocationTracker.shouldRecordBreadcrumb(null, 41.0082, 28.9784, t0))
        // Too close & too soon
        assertFalse(LocationTracker.shouldRecordBreadcrumb(last, 41.0083, 28.9784, t0 + 60_000L))
        // Far enough (~1.1 km)
        assertTrue(LocationTracker.shouldRecordBreadcrumb(last, 41.0182, 28.9784, t0 + 60_000L))
        // Long enough (16 mins)
        assertTrue(LocationTracker.shouldRecordBreadcrumb(last, 41.0082, 28.9784, t0 + 16 * 60_000L))
    }
}
