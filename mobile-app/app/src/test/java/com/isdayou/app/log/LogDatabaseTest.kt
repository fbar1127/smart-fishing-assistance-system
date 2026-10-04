package com.isdayou.app.log

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Runs the real Room log database (in memory) with Robolectric: the DAO queries exactly as the phone runs them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LogDatabaseTest {
    private lateinit var db: LogDatabase
    private lateinit var dao: LogDao

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LogDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = db.logs()
    }

    @After fun close() = db.close()

    private fun catch(id: String, speciesId: Int?, quantity: Int, at: Long, weightKg: Float? = null) =
        CatchLog(id = id, createdAt = at, speciesId = speciesId, quantity = quantity, weightKg = weightKg)

    private fun ident(id: String, speciesId: Int?, at: Long) = IdentificationRecord(
        id = id, createdAt = at, speciesId = speciesId, label = "Tilapia", confidence = 0.4f, top3 = "[]",
        confident = speciesId != null, modelName = "test",
    )

    // ---- Catches ----

    @Test fun insertedCatchIsReadBackNotUploaded() = runBlocking {
        dao.insertCatch(CatchLog(id = "a", createdAt = 1000, speciesId = 30, quantity = 3, weightKg = 1.5f,
            gear = Gear.GILL_NET.code, notes = "morning", identificationId = "ident-1"))
        val saved = dao.catchById("a")!!
        assertEquals(30, saved.speciesId)
        assertEquals(3, saved.quantity)
        assertEquals(1.5f, saved.weightKg)
        assertEquals("gill_net", saved.gear)
        assertEquals("ident-1", saved.identificationId)
        assertFalse(saved.uploaded)
    }

    @Test fun updateChangesFormFieldsAndMarksForUploadAgain() = runBlocking {
        dao.insertCatch(catch("a", 30, 3, at = 1000).copy(uploaded = true, latitude = 14.3, longitude = 121.2, zoneId = "z"))
        dao.updateCatch("a", speciesId = 0, quantity = 5, weightKg = null, gear = Gear.CAST_NET.code, notes = "edited")
        val saved = dao.catchById("a")!!
        assertEquals(0, saved.speciesId)
        assertEquals(5, saved.quantity)
        assertNull(saved.weightKg)
        assertEquals("cast_net", saved.gear)
        assertEquals("edited", saved.notes)
        assertFalse("an edited catch must be uploaded again", saved.uploaded)
        // Date, location and zone are not on the form, so an edit keeps them.
        assertEquals(1000L, saved.createdAt)
        assertEquals(14.3, saved.latitude!!, 0.0)
        assertEquals("z", saved.zoneId)
    }

    @Test fun locationIsAddedLater() = runBlocking {
        dao.insertCatch(catch("a", 30, 1, at = 1000))
        dao.setCatchLocation("a", 14.3, 121.2, "zone-1")
        val saved = dao.catchById("a")!!
        assertEquals(121.2, saved.longitude!!, 0.0)
        assertEquals("zone-1", saved.zoneId)
    }

    @Test fun deleteRemovesOnlyThatCatch() = runBlocking {
        dao.insertCatch(catch("a", 30, 1, at = 1000))
        dao.insertCatch(catch("b", 30, 1, at = 2000))
        dao.deleteCatch("a")
        assertNull(dao.catchById("a"))
        assertEquals(listOf("b"), dao.observeCatches().first().map { it.id })
    }

    @Test fun catchesNewestFirst() = runBlocking {
        dao.insertCatch(catch("old", 30, 1, at = 1000))
        dao.insertCatch(catch("new", 30, 1, at = 3000))
        dao.insertCatch(catch("mid", 30, 1, at = 2000))
        assertEquals(listOf("new", "mid", "old"), dao.observeCatches().first().map { it.id })
    }

    // ---- Summary ----

    @Test fun totalsPerSpeciesAllTime() = runBlocking {
        dao.insertCatch(catch("a", 30, 3, at = 1000, weightKg = 1.0f))
        dao.insertCatch(catch("b", 30, 2, at = 2000, weightKg = 0.5f))
        dao.insertCatch(catch("c", 0, 1, at = 3000))
        val totals = dao.observeTotals(0).first()
        assertEquals(2, totals.size)
        val tilapia = totals[0]   // most fish first
        assertEquals(30, tilapia.speciesId)
        assertEquals(2, tilapia.catches)
        assertEquals(5, tilapia.fish)
        assertEquals(1.5, tilapia.weightKg!!, 1e-6)
        val bangus = totals[1]
        assertEquals(0, bangus.speciesId)
        assertEquals(1, bangus.fish)
        assertNull("no weight entered → no weight total", bangus.weightKg)
    }

    @Test fun totalsSinceOnlyCountNewerCatches() = runBlocking {
        dao.insertCatch(catch("lastWeek", 30, 10, at = 1000))
        dao.insertCatch(catch("thisWeek", 30, 2, at = 5000))
        dao.insertCatch(catch("startOfWeek", 0, 1, at = 4000))
        val totals = dao.observeTotals(since = 4000).first()
        assertEquals(mapOf(30 to 2, 0 to 1), totals.associate { it.speciesId to it.fish })
    }

    @Test fun totalsAreEmptyWithoutCatches() = runBlocking {
        assertTrue(dao.observeTotals(0).first().isEmpty())
    }

    // ---- Identifications ----

    @Test fun identificationsSavedNewestFirstIncludingNotSure() = runBlocking {
        dao.insertIdentification(ident("sure", 30, at = 1000))
        dao.insertIdentification(ident("notSure", null, at = 2000))
        val all = dao.observeIdentifications().first()
        assertEquals(listOf("notSure", "sure"), all.map { it.id })
        assertNull(all[0].speciesId)
        assertFalse(all[0].confident)
        assertFalse(all[0].uploaded)
    }

    @Test fun identificationLocationIsAddedLater() = runBlocking {
        dao.insertIdentification(ident("a", 30, at = 1000))
        assertNull(dao.identification("a")!!.latitude)
        dao.setIdentificationLocation("a", 14.3, 121.2)
        assertEquals(14.3, dao.identification("a")!!.latitude!!, 0.0)
    }
}
