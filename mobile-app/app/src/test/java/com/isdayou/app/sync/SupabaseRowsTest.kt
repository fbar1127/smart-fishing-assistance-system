package com.isdayou.app.sync

import com.isdayou.app.geo.GeoJson
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseRowsTest {

    private fun rows(text: String) = Json.parseToJsonElement(text).jsonArray

    @Test
    fun firstSyncAsksForAllRows() {
        val url = SupabaseRows.url("https://abc.supabase.co/", "zones_geojson", null)
        assertEquals("https://abc.supabase.co/rest/v1/zones_geojson?select=*&order=updated_at.asc", url.toString())
    }

    @Test
    fun laterSyncAsksOnlyForNewerRowsAndEncodesThePlusSign() {
        val url = SupabaseRows.url("https://abc.supabase.co", "species", "2026-09-27T01:02:03.123456+00:00")
        assertTrue(url.toString().contains("123456%2B00"))   // a raw "+" would arrive as a space
        assertEquals("gt.2026-09-27T01:02:03.123456+00:00", url.queryParameter("updated_at"))
    }

    @Test
    fun zoneRowFromTheView() {
        val json = rows("""[{"id":"7b1c","name":"Sanctuary A","zone_type":"fish_sanctuary","authority":"LLDA",
            "rule_text":"No fishing","active_from":null,"active_to":"2026-12-31","is_active":false,
            "updated_at":"2026-09-27T01:02:03+00:00",
            "geometry":{"type":"MultiPolygon","coordinates":[[[[121.0,14.0],[121.1,14.0],[121.1,14.1],[121.0,14.0]]]]}}]""")
        val zone = SupabaseRows.all(json, SupabaseRows::zone).single()
        assertEquals("7b1c", zone.id)
        assertEquals("fish_sanctuary", zone.zoneType)
        assertEquals("No fishing", zone.ruleText)
        assertNull(zone.activeFrom)
        assertEquals("2026-12-31", zone.activeTo)
        assertFalse(zone.isActive)
        assertEquals(1, GeoJson.polygons(zone.geometry).size)   // geometry is stored as GeoJSON text
        assertEquals("2026-09-27T01:02:03+00:00", SupabaseRows.lastUpdatedAt(json))
    }

    @Test
    fun zoneWithoutGeometryIsSkipped() {
        val json = rows("""[{"id":"x","name":"No shape","geometry":null}]""")
        assertTrue(SupabaseRows.all(json, SupabaseRows::zone).isEmpty())
    }

    @Test
    fun speciesRowWithNullsUsesDefaults() {
        val json = rows("""[{"id":13,"common_name":"Knifefish","scientific_name":null,"local_names":["kandule"],
            "advisory_type":"invasive","advisory_text":"Invasive","updated_at":"2026-09-27T01:00:00+00:00"}]""")
        val s = SupabaseRows.all(json, SupabaseRows::species).single()
        assertEquals(13, s.id)
        assertEquals("", s.scientificName)
        assertEquals(listOf("kandule"), s.localNames)
        assertEquals("invasive", s.toSpecies().advisoryType)
        // A server without species_conservation.sql sends no conservation columns: not_set.
        assertEquals("not_set", s.conservationStatus)
        assertFalse(s.toSpecies().isThreatened)
    }

    @Test
    fun speciesRowReadsConservationStatus() {
        val json = rows("""[{"id":2,"common_name":"Ayungin","conservation_status":"endangered",
            "conservation_note":null,"conservation_source":"BFAR FAO 123","updated_at":"2026-10-20T01:00:00+00:00"}]""")
        val s = SupabaseRows.all(json, SupabaseRows::species).single().toSpecies()
        assertEquals("Endangered", s.conservationLabel)
        assertEquals("", s.conservationNote)
        assertEquals("BFAR FAO 123", s.conservationSource)
    }

    @Test
    fun advisoryRow() {
        val json = rows("""[{"id":"a1","title":"Fish kill","body":"Avoid the east bay","zone_id":null,"species_id":5,
            "valid_from":"2026-09-01","valid_to":null,"source_url":"","is_active":true,"updated_at":"2026-09-27T01:00:00+00:00"}]""")
        val a = SupabaseRows.all(json, SupabaseRows::advisory).single()
        assertEquals("Fish kill", a.title)
        assertNull(a.zoneId)
        assertEquals(5, a.speciesId)
        assertTrue(a.isActive)
    }

    @Test
    fun advisoryTypeAndAuthorityFromThePortal() {
        val json = rows("""[{"id":"a2","title":"Closed season","body":"No catching of ayungin","species_id":1,
            "advisory_type":"closed_season","authority":"BFAR","is_active":true,"updated_at":"2026-10-01T00:00:00+00:00"}]""")
        val a = SupabaseRows.all(json, SupabaseRows::advisory).single()
        assertEquals("closed_season", a.advisoryType)
        assertEquals("BFAR", a.authority)
    }

    @Test
    fun advisoryWithoutTypeOrAuthorityUsesDefaults() {
        // Missing (server not yet updated) and JSON null both give the defaults.
        val json = rows("""[{"id":"a3","title":"Old","body":"x"},{"id":"a4","title":"Null","body":"y","advisory_type":null,"authority":null}]""")
        SupabaseRows.all(json, SupabaseRows::advisory).forEach {
            assertEquals("general", it.advisoryType)
            assertEquals("", it.authority)
        }
    }

    @Test
    fun lastUpdatedAtIsTheNewestRowBecauseTheServerSortsOldestFirst() {
        val json = rows("""[{"id":"a","updated_at":"2026-09-01T00:00:00+00:00"},{"id":"b","updated_at":"2026-09-02T00:00:00+00:00"}]""")
        assertEquals("2026-09-02T00:00:00+00:00", SupabaseRows.lastUpdatedAt(json))
        assertNull(SupabaseRows.lastUpdatedAt(rows("[]")))
    }
}
