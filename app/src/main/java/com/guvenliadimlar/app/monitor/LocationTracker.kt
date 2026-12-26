package com.guvenliadimlar.app.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import androidx.core.content.ContextCompat
import com.guvenliadimlar.app.data.PrefsManager
import com.guvenliadimlar.app.model.LocationPoint
import com.guvenliadimlar.app.model.SafeZone
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class SafeZoneEval(
    val insideZones: List<SafeZone>,
    val outsideZones: List<SafeZone>,
    val nearestZone: SafeZone?,
    val nearestDistanceMeters: Int
)

class LocationTracker(
    private val context: Context,
    private val prefs: PrefsManager,
    private val onLocationUpdated: ((Location) -> Unit)? = null
) {

    private val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    @Volatile
    private var latestFix: Location? = null

    private var isTracking = false

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            updateFix(location)
            onLocationUpdated?.invoke(location)
        }

        @Deprecated("Deprecated in Java")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (isTracking || !hasLocationPermission()) return
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    60_000L,
                    25f,
                    listener,
                    Looper.getMainLooper()
                )
            }
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(
                    LocationManager.NETWORK_PROVIDER,
                    60_000L,
                    25f,
                    listener,
                    Looper.getMainLooper()
                )
            }
            isTracking = true
        } catch (_: Exception) {}
    }

    fun stopTracking() {
        if (!isTracking) return
        try {
            lm.removeUpdates(listener)
        } catch (_: Exception) {}
        isTracking = false
    }

    @SuppressLint("MissingPermission")
    fun requestFreshFix(onDone: ((Location?) -> Unit)? = null) {
        if (!hasLocationPermission()) {
            onDone?.invoke(null)
            return
        }
        val provider = when {
            isProviderSafe(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            isProviderSafe(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> {
                onDone?.invoke(null)
                return
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val signal = CancellationSignal()
                lm.getCurrentLocation(provider, signal, context.mainExecutor) { loc ->
                    if (loc != null) updateFix(loc)
                    onDone?.invoke(loc)
                }
            } else {
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        updateFix(location)
                        onDone?.invoke(location)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
                    override fun onProviderEnabled(p: String) {}
                    override fun onProviderDisabled(p: String) {}
                }, Looper.getMainLooper())
            }
        } catch (_: Exception) {
            onDone?.invoke(null)
        }
    }

    @SuppressLint("MissingPermission")
    fun getBestLocation(): PrefsManager.StoredLocation? {
        val candidates = mutableListOf<PrefsManager.StoredLocation>()
        latestFix?.let {
            candidates.add(PrefsManager.StoredLocation(it.latitude, it.longitude, it.accuracy, it.time))
        }
        prefs.getLastKnownLocation()?.let { candidates.add(it) }

        if (hasLocationPermission()) {
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            for (p in providers) {
                try {
                    val loc = lm.getLastKnownLocation(p)
                    if (loc != null && (loc.latitude != 0.0 || loc.longitude != 0.0)) {
                        candidates.add(
                            PrefsManager.StoredLocation(loc.latitude, loc.longitude, loc.accuracy, loc.time)
                        )
                    }
                } catch (_: Exception) {}
            }
        }
        return candidates.maxByOrNull { it.timeMs }
    }

    private fun updateFix(location: Location) {
        if (location.latitude == 0.0 && location.longitude == 0.0) return
        val current = latestFix
        if (current == null || location.time >= current.time) {
            latestFix = location
            prefs.saveLastKnownLocation(
                location.latitude,
                location.longitude,
                location.accuracy,
                location.time
            )
        }
    }

    private fun isProviderSafe(provider: String): Boolean {
        return try {
            lm.isProviderEnabled(provider)
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val EARTH_RADIUS_METERS = 6_371_000.0
        const val BREADCRUMB_INTERVAL_MS = 15 * 60_000L
        const val BREADCRUMB_MIN_DISTANCE_METERS = 150.0

        fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return EARTH_RADIUS_METERS * c
        }

        fun isOutsideSafeZone(zone: SafeZone, lat: Double, lon: Double): Pair<Boolean, Int> {
            if (!zone.enabled) return Pair(false, -1)
            if ((zone.lat == 0.0 && zone.lon == 0.0) || (lat == 0.0 && lon == 0.0)) {
                return Pair(false, -1)
            }
            val dist = distanceMeters(zone.lat, zone.lon, lat, lon).toInt()
            return Pair(dist > zone.radiusMeters, dist)
        }

        fun evaluateSafeZones(zones: List<SafeZone>, lat: Double, lon: Double): SafeZoneEval {
            val active = zones.filter { it.enabled && (it.lat != 0.0 || it.lon != 0.0) }
            if (active.isEmpty() || (lat == 0.0 && lon == 0.0)) {
                return SafeZoneEval(emptyList(), emptyList(), null, -1)
            }
            val inside = mutableListOf<SafeZone>()
            val outside = mutableListOf<SafeZone>()
            var nearest: SafeZone? = null
            var nearestDist = Int.MAX_VALUE
            for (z in active) {
                val dist = distanceMeters(z.lat, z.lon, lat, lon).toInt()
                if (dist <= z.radiusMeters) inside.add(z) else outside.add(z)
                if (dist < nearestDist) {
                    nearestDist = dist
                    nearest = z
                }
            }
            return SafeZoneEval(
                insideZones = inside,
                outsideZones = outside,
                nearestZone = nearest,
                nearestDistanceMeters = if (nearestDist == Int.MAX_VALUE) -1 else nearestDist
            )
        }

        fun shouldRecordBreadcrumb(
            lastPoint: LocationPoint?,
            lat: Double,
            lon: Double,
            nowMs: Long
        ): Boolean {
            if (lat == 0.0 && lon == 0.0) return false
            if (lastPoint == null) return true
            if (nowMs - lastPoint.timeMs >= BREADCRUMB_INTERVAL_MS) return true
            return distanceMeters(lastPoint.lat, lastPoint.lon, lat, lon) >= BREADCRUMB_MIN_DISTANCE_METERS
        }
    }
}
