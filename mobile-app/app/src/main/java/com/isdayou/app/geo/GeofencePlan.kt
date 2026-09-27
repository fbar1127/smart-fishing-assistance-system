package com.isdayou.app.geo

import java.time.LocalDate
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One Android geofence: a circle that fully covers a zone's bounding box. It is only a trigger (CLAUDE.md rule 6). */
data class GeofenceCircle(val zoneId: String, val center: LatLng, val radiusM: Float)

/** Chooses which zones get a geofence (Step 6a, FR-016). Pure Kotlin so it can be unit-tested. */
object GeofencePlan {
    const val MAX_GEOFENCES = 100        // Android's limit per app
    const val MIN_RADIUS_M = 150f        // Android recommends at least 100–150 m for reliable geofences

    /**
     * Circles for zones that are switched on and not yet past their end date (a zone whose season starts later
     * still gets a circle; the receiver checks the date when it fires). Nearest first when [from] is known, max 100.
     */
    fun circles(shapes: List<ZoneShape>, from: LatLng?, today: LocalDate): List<GeofenceCircle> {
        val circles = shapes
            .filter { s -> s.zone.isActive && s.zone.activeTo.let { it == null || today <= LocalDate.parse(it) } }
            .mapNotNull { circleFor(it) }
        val ordered = if (from == null) circles
        else circles.sortedBy { max(0.0, distanceM(from, it.center) - it.radiusM) }
        return ordered.take(MAX_GEOFENCES)
    }

    fun circleFor(shape: ZoneShape): GeofenceCircle? {
        val points = shape.polygons.flatMap { it.firstOrNull().orEmpty() }   // outer rings are enough for the box
        if (points.isEmpty()) return null
        val south = points.minOf { it.lat }; val north = points.maxOf { it.lat }
        val west = points.minOf { it.lng }; val east = points.maxOf { it.lng }
        val center = LatLng((south + north) / 2, (west + east) / 2)
        val corners = listOf(LatLng(south, west), LatLng(south, east), LatLng(north, west), LatLng(north, east))
        val radius = corners.maxOf { distanceM(center, it) }.toFloat()
        return GeofenceCircle(shape.zone.id, center, max(radius, MIN_RADIUS_M))
    }

    /** Great-circle distance in meters (haversine). */
    fun distanceM(a: LatLng, b: LatLng): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLng = Math.toRadians(b.lng - a.lng)
        val h = sin(dLat / 2).pow(2) + cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLng / 2).pow(2)
        return 2 * r * asin(sqrt(h))
    }
}
