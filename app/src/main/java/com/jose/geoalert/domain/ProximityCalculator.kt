package com.jose.geoalert.domain

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object ProximityCalculator {

    private const val EARTH_RADIUS_METERS = 6_371_000.0
    const val MIN_RADIUS_METERS = 100.0
    const val MAX_RADIUS_METERS = 2_000.0

    fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2).pow(2) +
                cos(rLat1) * cos(rLat2) * sin(dLon / 2).pow(2)
        val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun hasReachedDestination(
        currentLat: Double,
        currentLon: Double,
        destLat: Double,
        destLon: Double,
        radiusMeters: Double
    ): Boolean {
        val validRadius = radiusMeters.coerceIn(MIN_RADIUS_METERS, MAX_RADIUS_METERS)
        return distanceMeters(currentLat, currentLon, destLat, destLon) <= validRadius
    }
}