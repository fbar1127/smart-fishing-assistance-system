package com.isdayou.app.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.isdayou.app.log.CatchLog
import com.isdayou.app.log.ConsentState
import com.isdayou.app.log.IdentificationRecord
import com.isdayou.app.log.LogDao
import com.isdayou.app.log.LogDatabase
import com.isdayou.app.log.LogSyncStore
import com.isdayou.app.log.PendingDelete
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import java.io.IOException

/** The upload run against the real Room log database (in memory) and a fake server that records every call. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UploadSyncTest {
    private lateinit var db: LogDatabase
    private lateinit var dao: LogDao
    private lateinit var store: LogSyncStore
    private val device = "0b6f6b8e-1c2d-4e5f-8a9b-0c1d2e3f4a5b"

    /** Records calls; [reject] = ids the server refuses (bad data), [offline] = every call fails. */
    private class FakeServer(val reject: Set<String> = emptySet(), val offline: Boolean = false) : LogUploader {
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun call(function: String, body: JsonObject) {
            if (offline) throw IOException("no connection")
            if (function == UploadSync.SYNC_BATCH) {
                val batchIds = buildList {
                    body["p_delete_catches"]?.jsonArray?.forEach { add(it.jsonPrimitive.content) }
                    body["p_delete_identifications"]?.jsonArray?.forEach { add(it.jsonPrimitive.content) }
                    body["p_identifications"]?.jsonArray?.forEach { add(it.jsonObject["p_id"]!!.jsonPrimitive.content) }
                    body["p_catch_logs"]?.jsonArray?.forEach { add(it.jsonObject["p_id"]!!.jsonPrimitive.content) }
                }
                if (batchIds.any { it in reject }) throw SupabaseException(400, "rejected in batch")
            } else {
                val id = body["p_id"]?.jsonPrimitive?.content
                if (id in reject) throw SupabaseException(400, "rejected")
            }
            calls += function to body
        }
        fun functions() = calls.map { it.first }
        fun ids(function: String) = calls.filter { it.first == function }.map { it.second["p_id"]!!.jsonPrimitive.content }
        fun batch() = calls.single { it.first == UploadSync.SYNC_BATCH }.second
    }

    private val on = ConsentState(shareLogs = true, changedAt = 1)
    private val off = ConsentState(shareLogs = false)

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LogDatabase::class.java)
            .allowMainThreadQueries().build()
        dao = db.logs()
        store = LogSyncStore(db)
    }

    @After fun close() = db.close()

    private fun ident(id: String, at: Long = 1000) = IdentificationRecord(
        id = id, createdAt = at, speciesId = 30, label = "Tilapia", confidence = 0.9f,
        top3 = """[{"index":30,"label":"Tilapia","p":0.9}]""", confident = true, modelName = "test",
    )

    private fun catch(id: String, identificationId: String? = null, at: Long = 2000) =
        CatchLog(id = id, createdAt = at, speciesId = 30, quantity = 2, identificationId = identificationId)

    private suspend fun run(server: LogUploader, consent: ConsentState = on, now: Long = 5000) =
        UploadSync.run(store, device, server, consent = { consent }, now = { now })

    // ---- Consent off ----

    @Test fun consentOffUploadsNothing() = runBlocking {
        dao.insertIdentification(ident("i1"))
        dao.insertCatch(catch("c1"))
        dao.insertPendingDelete(PendingDelete("gone", PendingDelete.CATCH_LOGS))
        val server = FakeServer()
        run(server, consent = off)
        assertTrue("nothing may leave the phone without consent", server.calls.isEmpty())
        assertFalse(dao.identification("i1")!!.uploaded)
        assertEquals(2, dao.observeWaitingCount().first())
    }

    @Test fun turningOffDuringARunStopsIt() = runBlocking {
        dao.insertIdentification(ident("i1", at = 1))
        dao.insertIdentification(ident("i2", at = 2))
        val server = FakeServer()
        var checks = 0
        // On for the initial deleteRequested check, then the fisher turns sharing off before the batch sends.
        UploadSync.run(store, device, server, consent = { if (checks++ < 1) on else off })
        assertTrue(server.calls.isEmpty())
        assertFalse(dao.identification("i1")!!.uploaded)
        assertFalse(dao.identification("i2")!!.uploaded)
    }

    // ---- Uploading and sync state ----

    @Test fun uploadsIdentificationsAndCatchesInOneAtomicBatch() = runBlocking {
        dao.insertCatch(catch("c1", identificationId = "i1"))
        dao.insertIdentification(ident("i1"))
        val server = FakeServer()
        val out = run(server, now = 7777)
        assertEquals(listOf(UploadSync.SYNC_BATCH), server.functions())
        val batch = server.batch()
        assertEquals(device, batch["p_device_id"]!!.jsonPrimitive.content)
        assertEquals(listOf("i1"), batch["p_identifications"]!!.jsonArray.map { it.jsonObject["p_id"]!!.jsonPrimitive.content })
        assertEquals(listOf("c1"), batch["p_catch_logs"]!!.jsonArray.map { it.jsonObject["p_id"]!!.jsonPrimitive.content })
        assertEquals(2, out.sent)
        assertTrue(dao.identification("i1")!!.uploaded)
        assertEquals(7777L, dao.identification("i1")!!.uploadedAt)
        assertEquals(7777L, dao.catchById("c1")!!.uploadedAt)
        assertEquals(0, dao.observeWaitingCount().first())

        val again = FakeServer()
        run(again)
        assertTrue("uploaded rows are not sent twice", again.calls.isEmpty())
    }

    @Test fun catchWaitsWhenItsIdentificationWasRejected() = runBlocking {
        dao.insertIdentification(ident("i1"))
        dao.insertCatch(catch("c1", identificationId = "i1"))
        dao.insertCatch(catch("c2"))                                // no identification: goes out normally
        val server = FakeServer(reject = setOf("i1"))
        val out = run(server)
        assertEquals(listOf("c2"), server.ids(UploadSync.UPSERT_CATCH))
        assertEquals(1, out.rejected)
        assertFalse(dao.catchById("c1")!!.uploaded)
        assertNull(dao.catchById("c1")!!.uploadedAt)

        run(FakeServer())                                            // the identification goes through later
        assertTrue(dao.catchById("c1")!!.uploaded)
    }

    @Test fun catchOfAnAlreadyUploadedIdentificationIsSent() = runBlocking {
        dao.insertIdentification(ident("i1").copy(uploaded = true, uploadedAt = 100))
        dao.insertCatch(catch("c1", identificationId = "i1"))
        val server = FakeServer()
        run(server)
        assertEquals(listOf("c1"), server.batch()["p_catch_logs"]!!.jsonArray.map { it.jsonObject["p_id"]!!.jsonPrimitive.content })
    }

    @Test fun offlineKeepsEverythingPendingAndThrows() = runBlocking {
        dao.insertIdentification(ident("i1"))
        val failed = runCatching { run(FakeServer(offline = true)) }.exceptionOrNull()
        assertTrue(failed is IOException)                            // the worker retries later
        assertFalse(dao.identification("i1")!!.uploaded)
    }

    @Test fun editAfterUploadIsSentAgainWithTheSameId() = runBlocking {
        dao.insertCatch(catch("c1"))
        run(FakeServer())
        dao.updateCatch("c1", speciesId = 0, quantity = 9, weightKg = null, gear = null, notes = "edited")
        assertFalse(dao.catchById("c1")!!.uploaded)
        val server = FakeServer()
        run(server)
        val sentCatch = server.batch()["p_catch_logs"]!!.jsonArray.single().jsonObject
        assertEquals("c1", sentCatch["p_id"]!!.jsonPrimitive.content)
        assertEquals("9", sentCatch["p_quantity"]!!.jsonPrimitive.content)
    }

    @Test fun locationArrivingLaterIsSentAgain() = runBlocking {
        dao.insertIdentification(ident("i1"))
        run(FakeServer())
        dao.setIdentificationLocation("i1", 14.3, 121.2)
        assertFalse(dao.identification("i1")!!.uploaded)
    }

    @Test fun rowChangedDuringUploadIsNotMarked() = runBlocking {
        dao.insertCatch(catch("c1"))
        val sent = dao.catchesToUpload().single()
        dao.updateCatch("c1", speciesId = 0, quantity = 9, weightKg = null, gear = null, notes = "edited meanwhile")
        assertFalse(store.markCatchUploaded(sent, 100))
        assertFalse(dao.catchById("c1")!!.uploaded)
    }

    // ---- Deleting ----

    @Test fun deletingAnUploadedCatchDeletesItOnTheServer() = runBlocking {
        dao.insertCatch(catch("c1"))
        dao.insertCatch(catch("local"))
        run(FakeServer())
        dao.insertCatch(catch("never"))
        store.deleteCatch("c1")
        store.deleteCatch("never")                                   // never uploaded: nothing to delete on the server
        assertEquals(listOf("c1"), dao.pendingDeletes().map { it.id })

        val server = FakeServer()
        val out = run(server)
        assertEquals(listOf("c1"), server.batch()["p_delete_catches"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(1, out.deleted)
        assertTrue(dao.pendingDeletes().isEmpty())
    }

    @Test fun catchDeletedWhileBeingSentGetsAServerDelete() = runBlocking {
        dao.insertCatch(catch("c1"))
        val sent = dao.catchesToUpload().single()
        dao.deleteCatch("c1")
        assertFalse(store.markCatchUploaded(sent, 100))
        assertEquals(listOf("c1"), dao.pendingDeletes().map { it.id })
    }

    @Test fun deletingAnUploadedIdentificationDeletesItOnTheServer() = runBlocking {
        dao.insertIdentification(ident("i1"))
        run(FakeServer())
        dao.insertIdentification(ident("never"))
        store.deleteIdentification("i1")
        store.deleteIdentification("never")                          // never uploaded: nothing to delete on the server
        assertNull(dao.identification("i1"))
        assertNull(dao.identification("never"))
        assertEquals(listOf("i1"), dao.pendingDeletes().map { it.id })

        val server = FakeServer()
        val out = run(server)
        assertEquals(listOf("i1"), server.batch()["p_delete_identifications"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(1, out.deleted)
        assertTrue(dao.pendingDeletes().isEmpty())
    }

    @Test fun identificationDeletedWhileBeingSentGetsAServerDelete() = runBlocking {
        dao.insertIdentification(ident("i1"))
        val sent = dao.identificationsToUpload().single()
        dao.deleteIdentification("i1")
        assertFalse(store.markIdentificationUploaded(sent, 100))
        assertEquals(listOf("i1"), dao.pendingDeletes().map { it.id })
    }

    @Test fun deleteWhatIAlreadySharedRunsWithConsentOffAndResetsSyncState() = runBlocking {
        dao.insertIdentification(ident("i1"))
        dao.insertCatch(catch("c1"))
        run(FakeServer())
        dao.insertPendingDelete(PendingDelete("old", PendingDelete.CATCH_LOGS))

        val server = FakeServer()
        var done = false
        val out = UploadSync.run(store, device, server,
            consent = { ConsentState(shareLogs = false, deleteRequested = true) }, onDeletedAll = { done = true })
        assertEquals(listOf(UploadSync.DELETE_ALL), server.functions())   // only the delete, no uploads
        assertEquals(device, server.calls[0].second["p_device_id"]!!.jsonPrimitive.content)
        assertTrue(out.deletedAll)
        assertTrue(done)
        // Everything counts as "never uploaded" again, so sharing on later uploads it all again.
        assertFalse(dao.identification("i1")!!.uploaded)
        assertNull(dao.identification("i1")!!.uploadedAt)
        assertNull(dao.catchById("c1")!!.uploadedAt)
        assertTrue(dao.pendingDeletes().isEmpty())

        val again = FakeServer()
        run(again)
        assertEquals(listOf(UploadSync.SYNC_BATCH), again.functions())
        assertEquals(1, again.batch()["p_identifications"]!!.jsonArray.size)
        assertEquals(1, again.batch()["p_catch_logs"]!!.jsonArray.size)
    }

    @Test fun failedDeleteAllKeepsSyncState() = runBlocking {
        dao.insertCatch(catch("c1"))
        run(FakeServer())
        val failed = runCatching {
            UploadSync.run(store, device, FakeServer(offline = true), consent = { ConsentState(deleteRequested = true) })
        }.exceptionOrNull()
        assertTrue(failed is IOException)
        assertEquals(5000L, dao.catchById("c1")!!.uploadedAt)        // still marked, the delete is tried again later
    }

    @Test fun setupErrorsStopTheRun() = runBlocking {
        dao.insertIdentification(ident("i1"))
        dao.insertIdentification(ident("i2"))
        val server = object : LogUploader {
            var calls = 0
            override suspend fun call(function: String, body: JsonObject) { calls++; throw SupabaseException(404, "no function") }
        }
        val failed = runCatching { run(server) }.exceptionOrNull()
        assertTrue(failed is SupabaseException)
        assertEquals(1, server.calls)
    }
}
