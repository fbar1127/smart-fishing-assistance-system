package com.isdayou.app.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

class ZoneCheckTest {
    private val today = LocalDate.of(2026, 10, 5)

    // A made-up square for testing only (not a real zone). GeoJSON order is [lng, lat].
    private val squareGeometry =
        """{"type":"Polygon","coordinates":[[[121.10,14.20],[121.20,14.20],[121.20,14.30],[121.10,14.30],[121.10,14.20]]]}"""

    private fun zone(isActive: Boolean = true, from: String? = null, to: String? = null) = Zone(
        id = "z1", name = "Square", zoneType = "other", authority = "TEST", ruleText = "",
        geometry = squareGeometry, activeFrom = from, activeTo = to, isActive = isActive,
    )

    @Test fun geoJsonLngLatOrderIsRespected() {
        val ring = GeoJson.polygons(squareGeometry).single().single()
        assertEquals(LatLng(14.20, 121.10), ring.first())
    }

    @Test fun insideActiveZoneIsFound() {
        val found = ZoneCheck.zonesAt(listOf(ZoneShape(zone())), LatLng(14.25, 121.15), today)
        assertEquals(listOf("Square"), found.map { it.name })
    }

    @Test fun outsideIsNotFound() =
        assertTrue(ZoneCheck.zonesAt(listOf(ZoneShape(zone())), LatLng(14.35, 121.15), today).isEmpty())

    @Test fun inactiveZoneIsIgnored() =
        assertTrue(ZoneCheck.zonesAt(listOf(ZoneShape(zone(isActive = false))), LatLng(14.25, 121.15), today).isEmpty())

    @Test fun dateWindowIsRespected() {
        assertTrue(ZoneCheck.isActiveOn(zone(from = "2026-10-01", to = "2026-10-31"), today))
        assertFalse(ZoneCheck.isActiveOn(zone(from = "2026-11-01"), today))
        assertFalse(ZoneCheck.isActiveOn(zone(to = "2026-09-30"), today))
    }

    @Test fun multiPolygonIsSupported() {
        val multi = """{"type":"MultiPolygon","coordinates":[[[[0,0],[1,0],[1,1],[0,1],[0,0]]],[[[5,5],[6,5],[6,6],[5,6],[5,5]]]]}"""
        val shape = ZoneShape(zone().copy(geometry = multi))
        assertTrue(shape.contains(LatLng(5.5, 5.5)))
        assertFalse(shape.contains(LatLng(3.0, 3.0)))
    }

    /** The bundled file parses, and its center point is inside its own zone. */
    @Test fun bundledZonesFileLoads() {
        val zones = GeoJson.zones(File("src/main/assets/zones.geojson").readText())
        val test = zones.single()
        assertEquals("TEST — Troy test area", test.name)
        assertEquals("fish_sanctuary", test.zoneType)
        assertTrue(test.isActive)
        assertTrue(ZoneCheck.zonesAt(listOf(ZoneShape(test)), LatLng(10.31086, 124.01459), today).isNotEmpty())
        assertTrue(ZoneCheck.zonesAt(listOf(ZoneShape(test)), LatLng(10.3130, 124.01459), today).isEmpty())
    }
}
