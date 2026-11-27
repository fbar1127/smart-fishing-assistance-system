package com.isdayou.app.sync

import com.isdayou.app.log.CatchLog
import com.isdayou.app.log.IdentificationRecord
import com.isdayou.app.log.PendingDelete
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phone log → the parameters of the upload functions in backend/supabase/upload_logs.sql. */
class UploadRowsTest {
    private val device = "0b6f6b8e-1c2d-4e5f-8a9b-0c1d2e3f4a5b"
    private val identId = "11111111-2222-4333-8444-555555555555"

    // 2025-10-04 02:15:30.123 UTC
    private val at = 1_759_544_130_123L

    @Test fun epochMillisBecomesIsoUtc() {
        assertEquals("2025-10-04T02:15:30.123Z", UploadRows.iso(at))
        assertEquals("1970-01-01T00:00:00Z", UploadRows.iso(0))
    }

    @Test fun identificationUsesServerParameterNames() {
        val r = IdentificationRecord(
            id = identId, createdAt = at, speciesId = 30, label = "Tilapia", confidence = 0.87f,
            top3 = """[{"index":30,"label":"Tilapia","p":0.87},{"index":null,"label":"Gourami","p":0.1}]""",
            confident = true, latitude = 14.3, longitude = 121.2, modelName = "densenet121-fp16-45",
        )
        val j = UploadRows.identification(r, device)
        assertEquals(
            setOf("p_id", "p_device_id", "p_species_id", "p_label", "p_confidence", "p_top3", "p_confident",
                "p_latitude", "p_longitude", "p_model_version", "p_created_at"),
            j.keys,
        )
        assertEquals(identId, j["p_id"]!!.jsonPrimitive.content)
        assertEquals(device, j["p_device_id"]!!.jsonPrimitive.content)
        assertEquals("30", j["p_species_id"]!!.jsonPrimitive.content)
        assertEquals("densenet121-fp16-45", j["p_model_version"]!!.jsonPrimitive.content)   // modelName → model_version
        assertEquals(UploadRows.iso(at), j["p_created_at"]!!.jsonPrimitive.content)          // createdAt → created_at
        // top3 is sent as real JSON (jsonb), not as a string
        val top3 = j["p_top3"]!!.jsonArray
        assertEquals(2, top3.size)
        assertEquals("Tilapia", top3[0].jsonObject["label"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, top3[1].jsonObject["index"])
    }

    @Test fun notSureIdentificationSendsNullSpeciesAndNoLocation() {
        val r = IdentificationRecord(
            id = identId, createdAt = at, speciesId = null, label = "Tilapia", confidence = 0.4f,
            top3 = """[{"index":30,"label":"Tilapia","p":0.4}]""", confident = false, modelName = "m",
        )
        val j = UploadRows.identification(r, device)
        assertEquals(JsonNull, j["p_species_id"])
        assertEquals(JsonNull, j["p_latitude"])
        assertEquals("false", j["p_confident"]!!.jsonPrimitive.content)
        assertTrue(j["p_top3"] is JsonArray)
    }

    @Test fun catchUsesCaughtAtAndAllFormFields() {
        val c = CatchLog(
            id = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", createdAt = at, speciesId = 0, quantity = 3, weightKg = 1.5f,
            gear = "gill_net", notes = "morning", latitude = 14.3, longitude = 121.2,
            zoneId = "87115f90-8df6-47b9-a857-6c0672cff3a9", identificationId = identId,
        )
        val j = UploadRows.catchLog(c, device)
        assertEquals(
            setOf("p_id", "p_device_id", "p_species_id", "p_quantity", "p_weight_kg", "p_gear", "p_notes",
                "p_latitude", "p_longitude", "p_zone_id", "p_identification_id", "p_caught_at"),
            j.keys,
        )
        assertEquals(UploadRows.iso(at), j["p_caught_at"]!!.jsonPrimitive.content)   // createdAt → caught_at
        assertEquals("3", j["p_quantity"]!!.jsonPrimitive.content)
        assertEquals("1.5", j["p_weight_kg"]!!.jsonPrimitive.content)
        assertEquals("gill_net", j["p_gear"]!!.jsonPrimitive.content)
        assertEquals("87115f90-8df6-47b9-a857-6c0672cff3a9", j["p_zone_id"]!!.jsonPrimitive.content)
        assertEquals(identId, j["p_identification_id"]!!.jsonPrimitive.content)
    }

    @Test fun nonUuidZoneIsSentAsNullSoTheUploadDoesNotFail() {
        val c = CatchLog(id = identId, createdAt = at, speciesId = 0, quantity = 1, zoneId = "test-zone")
        val j = UploadRows.catchLog(c, device)
        assertEquals(JsonNull, j["p_zone_id"])
        assertEquals(JsonNull, j["p_weight_kg"])
        assertEquals(JsonNull, j["p_gear"])
    }

    @Test fun deleteBodies() {
        assertEquals(setOf("p_id", "p_device_id"), UploadRows.delete(identId, device).keys)
        assertEquals(setOf("p_device_id"), UploadRows.deviceOnly(device).keys)
    }

    @Test fun syncBatchCombinesDeletesIdentificationsAndCatches() {
        val r = IdentificationRecord(
            id = identId, createdAt = at, speciesId = 30, label = "Tilapia", confidence = 0.87f,
            top3 = """[{"index":30,"label":"Tilapia","p":0.87}]""", confident = true, modelName = "m",
        )
        val c = CatchLog(id = "aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee", createdAt = at, speciesId = 30, quantity = 2, identificationId = identId)
        val deletes = listOf(
            PendingDelete("d1", PendingDelete.CATCH_LOGS),
            PendingDelete("d2", PendingDelete.IDENTIFICATIONS),
        )
        val j = UploadRows.syncBatch(device, deletes, listOf(r), listOf(c))
        assertEquals(
            setOf("p_device_id", "p_delete_catches", "p_delete_identifications", "p_identifications", "p_catch_logs"),
            j.keys,
        )
        assertEquals(listOf("d1"), j["p_delete_catches"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf("d2"), j["p_delete_identifications"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(1, j["p_identifications"]!!.jsonArray.size)
        assertEquals(1, j["p_catch_logs"]!!.jsonArray.size)
    }
}
