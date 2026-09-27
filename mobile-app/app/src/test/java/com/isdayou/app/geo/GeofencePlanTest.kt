package com.isdayou.app.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GeofencePlanTest {
    private val today = LocalDate.of(2026, 10, 12)

    /** A made-up square zone (not a real zone) centered on [lat], [lng], [half] degrees wide on each side. */
    private fun square(id: String, lat: Double, lng: Double, half: Double = 0.001, isActive: Boolean = true, to: String? = null) =
        ZoneShape(Zone(
            id = id, name = id, zoneType = "other", authority = "TEST", ruleText = "",
            geometry = """{"type":"Polygon","coordinates":[[[${lng - half},${lat - half}],[${lng + half},${lat - half}],""" +
                """[${lng + half},${lat + half}],[${lng - half},${lat + half}],[${lng - half},${lat - half}]]]}""",
            isActive = isActive, activeTo = to,
        ))

    @Test fun circleCoversEveryCornerOfTheBox() {
        val shape = square("a", 14.3, 121.2, half = 0.01)
        val c = GeofencePlan.circleFor(shape)!!
        shape.polygons.single().first().forEach { corner ->
            assertTrue(GeofencePlan.distanceM(c.center, corner) <= c.radiusM + 0.5)
        }
    }

    @Test fun tinyZoneGetsMinimumRadius() {
        val c = GeofencePlan.circleFor(square("a", 14.3, 121.2, half = 0.0001))!!
        assertEquals(GeofencePlan.MIN_RADIUS_M, c.radiusM, 0.001f)
    }

    @Test fun inactiveAndExpiredZonesAreSkipped() {
        val ids = GeofencePlan.circles(
            listOf(square("on", 14.3, 121.2), square("off", 14.3, 121.3, isActive = false), square("old", 14.3, 121.4, to = "2026-10-01")),
            from = null, today = today,
        ).map { it.zoneId }
        assertEquals(listOf("on"), ids)
    }

    @Test fun nearestFirstAndAtMost100() {
        val shapes = (0 until 150).map { square("z$it", 14.0 + it * 0.01, 121.0) }
        val circles = GeofencePlan.circles(shapes, from = LatLng(15.0, 121.0), today = today)
        assertEquals(GeofencePlan.MAX_GEOFENCES, circles.size)
        assertEquals("z100", circles.first().zoneId)   // 14.0 + 100 × 0.01 = 15.0
    }

    @Test fun distanceIsAboutRight() {
        // 0.01° of latitude ≈ 1.11 km
        assertEquals(1112.0, GeofencePlan.distanceM(LatLng(14.0, 121.0), LatLng(14.01, 121.0)), 5.0)
    }
}
