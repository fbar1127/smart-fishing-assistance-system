package com.isdayou.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * labels.txt is sorted A–Z, so the model output position is not a species id.
 * The app matches a label to species.json by name (CLAUDE.md rule 4).
 */
class SpeciesMappingTest {
    private val repo = SpeciesRepository(listOf(
        Species(index = 0, commonName = "Bangus"),
        Species(index = 20, commonName = "Mudfish"),
        Species(index = 30, commonName = "Tilapia"),
    ))

    @Test fun matchesByNameAndKeepsStableId() {
        // Bangus is output 1 in the new labels.txt but must stay species id 0.
        assertEquals(0, repo.byName("Bangus")?.index)
        assertEquals(30, repo.byName("Tilapia")?.index)
    }

    @Test fun ignoresCaseAndSpaces() {
        assertEquals(20, repo.byName("  mudFISH ")?.index)
    }

    @Test fun labelWithoutEntryGivesNullInsteadOfCrashing() {
        assertNull(repo.byName("Anchovies"))
        assertEquals(listOf("Anchovies", "Snapper"), repo.missingLabels(listOf("Anchovies", "Bangus", "Snapper")))
    }

    @Test fun bundledLabelsMapToSpecies() {
        val labels = File("src/main/assets/labels.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() }
        val bundled = SpeciesRepository(SpeciesRepository.parse(File("src/main/assets/species.json").readText()))
        assertEquals("labels.txt must have 45 lines (31 Laguna + 14 Cebu)", 45, labels.size)

        // Every species.json entry must be a model label, and the Laguna ids must not move.
        bundled.all.forEach { assertTrue("${it.commonName} is not in labels.txt", labels.any { l -> bundled.byName(l) == it }) }
        assertEquals(0, bundled.byName("Bangus")?.index)
        assertEquals(30, bundled.byName("Tilapia")?.index)

        // Labels Diana has not added yet (the Cebu species) are allowed; the UI shows "Details coming soon".
        val missing = bundled.missingLabels(labels)
        if (missing.isNotEmpty()) println("WARNING: no species.json entry for ${missing.size} labels: $missing")
        assertEquals(labels.size, bundled.all.size + missing.size)
    }
}
