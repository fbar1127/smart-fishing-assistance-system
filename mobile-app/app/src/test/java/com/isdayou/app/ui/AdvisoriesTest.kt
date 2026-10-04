package com.isdayou.app.ui

import com.isdayou.app.sync.Advisory
import org.junit.Assert.assertEquals
import org.junit.Test

class AdvisoriesTest {
    private fun advisory(id: String, zoneId: String? = null, speciesId: Int? = null) = Advisory(
        id = id, title = id, body = "", zoneId = zoneId, speciesId = speciesId, validFrom = null, validTo = null,
        sourceUrl = "", isActive = true, updatedAt = "",
    )

    private val all = listOf(
        advisory("tilapia", speciesId = 30), advisory("zone", zoneId = "z1"), advisory("lake"),
        advisory("bangus", speciesId = 0),
    )

    @Test fun speciesMatchUsesTheStableId() = assertEquals(listOf("tilapia"), Advisories.forSpecies(all, 30).map { it.id })

    @Test fun zoneMatch() = assertEquals(listOf("zone"), Advisories.forZone(all, "z1").map { it.id })

    @Test fun generalHasNoZoneAndNoSpecies() = assertEquals(listOf("lake"), Advisories.general(all).map { it.id })

    @Test fun typeLabels() {
        assertEquals("Closed season", Advisories.typeLabel("closed_season"))
        assertEquals("Invasive species", Advisories.typeLabel("invasive_species"))
        assertEquals("General", Advisories.typeLabel(""))
    }

    @Test fun noDatesMeansUntilFurtherNotice() =
        assertEquals("Valid until further notice", Advisories.validText(null, null))
}
