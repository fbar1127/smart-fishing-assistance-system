package com.isdayou.app.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

/**
 * Every zone in assets/zones.geojson needs an "id" equal to its Supabase row. Without it the phone stores a
 * "bundled-N" copy AND the downloaded copy, and the map shows the zone twice.
 */
class BundledZonesTest {
    private val zones = GeoJson.zones(File("src/main/assets/zones.geojson").readText())

    @Test
    fun everyBundledZoneHasItsSupabaseId() {
        zones.forEach { assertFalse("${it.name} has no \"id\" in zones.geojson", it.id.startsWith("bundled-")) }
    }

    @Test
    fun bundledIdsAreUnique() {
        assertEquals(zones.size, zones.map { it.id }.toSet().size)
    }
}
