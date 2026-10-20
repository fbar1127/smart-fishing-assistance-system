package com.isdayou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Conservation status: never invented, so a missing field means not_set (species_conservation.sql). */
class ConservationTest {

    @Test fun missingFieldsInSpeciesJsonDefaultToNotSet() {
        val s = SpeciesRepository.parse("""[{"index":0,"commonName":"Bangus"}]""").single()
        assertEquals("not_set", s.conservationStatus)
        assertEquals("", s.conservationNote)
        assertEquals("", s.conservationSource)
        assertNull(s.conservationLabel)
        assertFalse(s.isThreatened)
    }

    @Test fun bundledSpeciesAreAllNotSet() {
        val bundled = SpeciesRepository.parse(File("src/main/assets/species.json").readText())
        assertTrue(bundled.isNotEmpty())
        bundled.forEach { assertFalse("${it.commonName} must start as not_set", it.isThreatened) }
    }

    @Test fun labels() {
        assertEquals("Vulnerable", Conservation.label("vulnerable"))
        assertEquals("Endangered", Conservation.label("endangered"))
        assertEquals("Critically endangered", Conservation.label("critically_endangered"))
        assertNull(Conservation.label("not_set"))
        assertNull("unknown values are not shown as threatened", Conservation.label("extinct"))
    }

    @Test fun syncedStatusIsShown() {
        val repo = SpeciesRepository(listOf(
            Species(index = 0, commonName = "Bangus"),
            Species(index = 1, commonName = "Ayungin"),
        ))
        val synced = listOf(Species(index = 0, commonName = "Bangus",
            conservationStatus = "vulnerable", conservationNote = "Release juveniles", conservationSource = "IUCN"))
        val merged = repo.withSynced(synced)

        val bangus = merged.byIndex(0)!!
        assertEquals("Vulnerable", bangus.conservationLabel)
        assertEquals("Release juveniles", bangus.conservationNote)
        assertEquals("IUCN", bangus.conservationSource)
        assertEquals(bangus, merged.byName("bangus"))
        assertFalse(merged.byIndex(1)!!.isThreatened)    // no synced row: unchanged
    }
}
