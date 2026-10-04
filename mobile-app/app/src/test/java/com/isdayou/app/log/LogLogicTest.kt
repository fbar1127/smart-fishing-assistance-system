package com.isdayou.app.log

import com.isdayou.app.data.Species
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ml.Candidate
import com.isdayou.app.ml.Prediction
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

class LogLogicTest {
    // Stable species ids differ from the model output positions (labels.txt is A–Z): Tilapia is id 30 but output 44.
    private val species = SpeciesRepository(listOf(
        Species(index = 0, commonName = "Bangus", localNames = listOf("bangus", "milkfish")),
        Species(index = 30, commonName = "Tilapia", localNames = listOf("tilapya")),
        Species(index = 31, commonName = "Anchovies", localNames = listOf("dilis")),
    ))

    private fun prediction(top: Candidate, primary: Boolean, vararg alts: Candidate) =
        Prediction(top = top, primary = if (primary) top else null, alternatives = alts.toList(), inferenceMs = 10)

    // ---- Identification records ----

    @Test fun confidentResultStoresStableSpeciesIdNotOutputIndex() {
        val p = prediction(Candidate(44, "Tilapia", 0.82f), primary = true)
        val r = IdentificationRecords.from(p, species, "m", now = 5)
        assertEquals(30, r.speciesId)
        assertEquals("Tilapia", r.label)
        assertEquals(0.82f, r.confidence)
        assertTrue(r.confident)
        assertEquals(5L, r.createdAt)
        assertFalse(r.uploaded)
        assertNull(r.latitude)
    }

    @Test fun notSureHasNullSpeciesIdButKeepsTheBestGuess() {
        val p = prediction(Candidate(44, "Tilapia", 0.41f), primary = false, Candidate(0, "Anchovies", 0.3f))
        val r = IdentificationRecords.from(p, species, "m")
        assertNull(r.speciesId)
        assertFalse(r.confident)
        assertEquals("Tilapia", r.label)
        assertEquals(0.41f, r.confidence)
    }

    @Test fun labelWithoutSpeciesEntryHasNullSpeciesId() {
        val p = prediction(Candidate(10, "Unknown Fish", 0.9f), primary = true)
        assertNull(IdentificationRecords.from(p, species, "m").speciesId)
    }

    @Test fun top3UsesStableSpeciesIds() {
        val p = prediction(Candidate(44, "Tilapia", 0.6f), primary = true,
            Candidate(0, "Anchovies", 0.2f), Candidate(5, "Unknown Fish", 0.12f), Candidate(9, "Bangus", 0.11f))
        val top3 = Json.decodeFromString<List<Top3Entry>>(IdentificationRecords.from(p, species, "m").top3)
        assertEquals(listOf(30, 31, null), top3.map { it.index })
        assertEquals(listOf("Tilapia", "Anchovies", "Unknown Fish"), top3.map { it.label })
        assertEquals(0.6f, top3[0].probability)
    }

    @Test fun top3JsonUsesSupabaseKeys() {
        val p = prediction(Candidate(44, "Tilapia", 0.6f), primary = true)
        val text = IdentificationRecords.from(p, species, "m").top3
        assertTrue(text, text.contains("\"index\":30") && text.contains("\"p\":0.6"))
    }

    // ---- Ids ----

    @Test fun idsAreUniqueUuids() {
        val ids = List(10_000) { newLogId() }
        assertEquals(ids.size, ids.toSet().size)
        ids.take(10).forEach { assertEquals(it, UUID.fromString(it).toString()) }   // valid for the Supabase uuid column
    }

    @Test fun everyIdentificationGetsItsOwnId() {
        val p = prediction(Candidate(44, "Tilapia", 0.9f), primary = true)
        val ids = List(1000) { IdentificationRecords.from(p, species, "m").id }
        assertEquals(1000, ids.toSet().size)
    }

    // ---- Catch form ----

    @Test fun quantityMustBeAtLeastOne() {
        assertTrue(CatchInput.check("1", "").isValid)
        assertEquals(12, CatchInput.check(" 12 ", "").quantity)
        listOf("", "0", "-3", "2.5", "abc").forEach {
            val input = CatchInput.check(it, "")
            assertFalse("\"$it\" must be rejected", input.isValid)
            assertTrue(input.quantityError != null)
        }
    }

    @Test fun weightIsOptionalAndPositive() {
        assertNull(CatchInput.check("1", "  ").weightKg)
        assertEquals(1.5f, CatchInput.check("1", "1.5").weightKg)
        assertEquals(1.5f, CatchInput.check("1", "1,5").weightKg)   // comma decimal also accepted
        listOf("0", "-1", "abc", "NaN", "Infinity").forEach {
            val input = CatchInput.check("1", it)
            assertFalse("\"$it\" must be rejected", input.isValid)
            assertTrue(input.weightError != null)
        }
    }

    @Test fun formatKgDropsTrailingZeros() {
        assertEquals("1.5", formatKg(1.5f))
        assertEquals("2", formatKg(2.0))
        assertEquals("0.25", formatKg(0.25))
    }

    @Test fun gearCodesRoundTrip() {
        Gear.entries.forEach { assertEquals(it, Gear.byCode(it.code)) }
        assertNull(Gear.byCode(null))
        assertNull(Gear.byCode("dynamite"))
        assertEquals(6, Gear.entries.size)
    }

    // ---- Species picker search ----

    @Test fun searchMatchesCommonAndLocalNames() {
        val bangus = species.byIndex(0)!!
        assertTrue(SpeciesSearch.matches(bangus, ""))
        assertTrue(SpeciesSearch.matches(bangus, "BANG"))
        assertTrue(SpeciesSearch.matches(bangus, " milkfish "))
        assertFalse(SpeciesSearch.matches(bangus, "tilapya"))
    }

    // ---- This week ----

    @Test fun weekStartsOnMondayAtMidnight() {
        val manila = ZoneId.of("Asia/Manila")
        val sunday = ZonedDateTime.of(2026, 10, 4, 18, 30, 0, 0, manila)   // Sunday
        val monday = ZonedDateTime.of(2026, 9, 28, 0, 0, 0, 0, manila)
        assertEquals(monday.toInstant().toEpochMilli(), LogSummary.weekStart(sunday))
        assertEquals(monday.toInstant().toEpochMilli(), LogSummary.weekStart(monday.plusHours(1)))
    }
}
