package com.isdayou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/** Admin edits from the portal (synced into Room) are shown on top of species.json, matched by stable id. */
class SpeciesSyncTest {
    private val bundled = SpeciesRepository(listOf(
        Species(index = 0, commonName = "Bangus", scientificName = "Chanos chanos", localNames = listOf("Milkfish"),
            description = "json description", habitat = "json habitat", averageSize = "30 cm",
            advisoryType = "none", advisoryText = "", source = "json source"),
        Species(index = 30, commonName = "Tilapia", description = "json tilapia"),
    ))

    @Test fun roomValueOverridesJson() {
        val synced = listOf(Species(index = 0, commonName = "Bangus (Milkfish)", scientificName = "Chanos chanos F.",
            localNames = listOf("Sabalo"), description = "portal description", habitat = "portal habitat",
            averageSize = "35 cm", advisoryType = "invasive", advisoryText = "portal advisory", source = "BFAR 2026",
            conservationStatus = "endangered", conservationNote = "note", conservationSource = "IUCN"))
        val s = bundled.withSynced(synced).byIndex(0)!!

        assertEquals("Bangus (Milkfish)", s.commonName)
        assertEquals("Chanos chanos F.", s.scientificName)
        assertEquals(listOf("Sabalo"), s.localNames)
        assertEquals("portal description", s.description)
        assertEquals("portal habitat", s.habitat)
        assertEquals("35 cm", s.averageSize)
        assertEquals("invasive", s.advisoryType)
        assertEquals("portal advisory", s.advisoryText)
        assertEquals("BFAR 2026", s.source)
        assertEquals("Endangered", s.conservationLabel)
        assertEquals("note", s.conservationNote)
        assertEquals("IUCN", s.conservationSource)
    }

    @Test fun emptyRoomValueKeepsJson() {
        val synced = listOf(Species(index = 0, commonName = " ", scientificName = "", localNames = emptyList(),
            description = "", habitat = "", averageSize = "", advisoryType = "", source = ""))
        val s = bundled.withSynced(synced).byIndex(0)!!

        assertEquals("Bangus", s.commonName)
        assertEquals("Chanos chanos", s.scientificName)
        assertEquals(listOf("Milkfish"), s.localNames)
        assertEquals("json description", s.description)
        assertEquals("json habitat", s.habitat)
        assertEquals("30 cm", s.averageSize)
        assertEquals("none", s.advisoryType)
        assertEquals("json source", s.source)
    }

    @Test fun speciesMissingInRoomKeepsJson() {
        val merged = bundled.withSynced(listOf(Species(index = 0, commonName = "Bangus", description = "portal")))
        assertEquals(bundled.byIndex(30), merged.byIndex(30))
        assertEquals("portal", merged.byIndex(0)!!.description)
    }

    @Test fun noSyncYetUsesJsonUnchanged() {
        assertSame(bundled, bundled.withSynced(emptyList()))
    }

    @Test fun renamedInPortalStillMatchesTheLabelByJsonName() {
        val merged = bundled.withSynced(listOf(Species(index = 0, commonName = "Milkfish")))
        assertEquals(0, merged.byName("Bangus")?.index)          // labels.txt still says Bangus
        assertEquals("Milkfish", merged.byName(" bangus ")?.commonName)
        assertEquals(30, merged.withSynced(listOf(Species(index = 30, commonName = "Tilapia"))).byName("Tilapia")?.index)
    }

    @Test fun syncedIdNotInJsonIsIgnored() {
        val merged = bundled.withSynced(listOf(Species(index = 99, commonName = "New fish")))
        assertEquals(listOf(0, 30), merged.all.map { it.index })
    }
}
