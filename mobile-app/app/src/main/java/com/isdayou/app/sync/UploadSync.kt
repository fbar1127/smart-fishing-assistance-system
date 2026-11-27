package com.isdayou.app.sync

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.isdayou.app.BuildConfig
import com.isdayou.app.log.CatchLog
import com.isdayou.app.log.Consent
import com.isdayou.app.log.ConsentState
import com.isdayou.app.log.IdentificationRecord
import com.isdayou.app.log.InstallId
import com.isdayou.app.log.LogDatabase
import com.isdayou.app.log.LogSyncStore
import com.isdayou.app.log.PendingDelete
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Step 5b upload sync (manuscript Section 5.3, MLR-016).
 *
 * Logs stay on the phone. Only when the fisher turned "Share my logs" on, [UploadSyncWorker] sends new, edited and
 * deleted logs to Supabase through the functions in backend/supabase/upload_logs.sql (the app key has no direct
 * access to the tables). WorkManager runs it only with a connection: after every saved/edited/deleted log, and
 * every 6 hours as a retry. Without internet nothing breaks; the logs just wait (uploaded = false).
 */
object UploadSync {
    private const val NOW = "upload-sync-now"
    private const val PERIODIC = "upload-sync-periodic"

    // The server functions (fixed names; nothing is built from data).
    const val SYNC_BATCH = "sync_my_logs"
    const val UPSERT_IDENTIFICATION = "upsert_identification"
    const val UPSERT_CATCH = "upsert_catch_log"
    const val DELETE_IDENTIFICATION = "delete_my_identification"
    const val DELETE_CATCH = "delete_my_catch_log"
    const val DELETE_ALL = "delete_my_logs"

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** After a log was saved, edited or deleted: upload soon, but only if sharing is on. */
    suspend fun requestIfSharing(context: Context) {
        if (Consent.current(context).shareLogs) requestNow(context)
    }

    /** Runs once as soon as there is a connection. A request during a run queues one more run after it. */
    fun requestNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<UploadSyncWorker>().setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES).build(),
        )
    }

    /** Sharing turned on: upload everything now and retry every 6 hours. */
    fun start(context: Context) {
        requestNow(context)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UploadSyncWorker>(6, TimeUnit.HOURS).setConstraints(online).build(),
        )
    }

    /** Sharing turned off: cancel every planned upload. With [deleteOnServer], one run is kept to do the delete. */
    fun stop(context: Context, deleteOnServer: Boolean) {
        val work = WorkManager.getInstance(context)
        work.cancelUniqueWork(PERIODIC)
        work.cancelUniqueWork(NOW)
        if (deleteOnServer) requestNow(context)
    }

    /** What one run did, for the log and the tests. */
    data class Outcome(val sent: Int = 0, val deleted: Int = 0, val rejected: Int = 0, val deletedAll: Boolean = false)

    /**
     * One upload run. [consent] is read again before every request, so turning sharing off stops the run.
     * Order: "delete what I shared" first, then single deletes, identifications, and catches last, so a catch's
     * identification_id never points to an identification the server does not have yet.
     * Network errors (IOException) go to the caller, which retries later. A row the server rejects (bad data)
     * stays pending and the run goes on with the next row.
     */
    internal suspend fun run(
        store: LogSyncStore,
        deviceId: String,
        uploader: LogUploader,
        consent: suspend () -> ConsentState,
        onDeletedAll: suspend () -> Unit = {},
        now: () -> Long = System::currentTimeMillis,
    ): Outcome {
        var out = Outcome()

        if (consent().deleteRequested) {
            uploader.call(DELETE_ALL, UploadRows.deviceOnly(deviceId))
            store.resetAfterServerDelete()     // so turning sharing on again uploads everything again
            onDeletedAll()
            out = out.copy(deletedAll = true)
        }

        val deletes = store.pendingDeletes()
        val idents = store.identificationsToUpload()
        val allCatches = store.catchesToUpload()
        if (deletes.isEmpty() && idents.isEmpty() && allCatches.isEmpty()) return out
        if (!consent().shareLogs) return out

        val identIdsInBatch = idents.mapTo(HashSet()) { it.id }
        val eligibleCatches = allCatches.filter { c ->
            c.identificationId == null ||
                c.identificationId in identIdsInBatch ||
                !store.identificationNotOnServer(c.identificationId)
        }

        // Preferred path: one atomic multi-table PostgreSQL transaction (sync_my_logs) across deletes,
        // identifications, and catch_logs. If a single row fails validation (e.g. 400), fall back to
        // per-row calls so valid rows still sync.
        val batchBody = UploadRows.syncBatch(deviceId, deletes, idents, eligibleCatches)
        val batchResult = runCatching { uploader.call(SYNC_BATCH, batchBody) }
        if (batchResult.isSuccess) {
            store.markBatchSynced(deletes, idents, eligibleCatches, now())
            return out.copy(deleted = deletes.size, sent = idents.size + eligibleCatches.size)
        }
        val err = batchResult.exceptionOrNull()!!
        if (err !is SupabaseException || err.code == 401 || err.code == 404) throw err
        Log.w("UploadSync", "$SYNC_BATCH fell back to per-row sync: ${err.message}")

        for (d in deletes) {
            if (!consent().shareLogs) return out
            val function = when (d.tableName) {
                PendingDelete.IDENTIFICATIONS -> DELETE_IDENTIFICATION
                PendingDelete.CATCH_LOGS -> DELETE_CATCH
                else -> null
            }
            if (function != null && !rowCall(uploader, function, UploadRows.delete(d.id, deviceId))) {
                out = out.copy(rejected = out.rejected + 1); continue
            }
            store.removePendingDelete(d.id)
            out = out.copy(deleted = out.deleted + 1)
        }

        for (r in idents) {
            if (!consent().shareLogs) return out
            if (rowCall(uploader, UPSERT_IDENTIFICATION, UploadRows.identification(r, deviceId))) {
                store.markIdentificationUploaded(r, now())
                out = out.copy(sent = out.sent + 1)
            } else out = out.copy(rejected = out.rejected + 1)
        }

        for (c in allCatches) {
            if (!consent().shareLogs) return out
            // Its identification is not on the server yet (it failed above): keep the catch pending.
            if (c.identificationId != null && store.identificationNotOnServer(c.identificationId)) continue
            if (rowCall(uploader, UPSERT_CATCH, UploadRows.catchLog(c, deviceId))) {
                store.markCatchUploaded(c, now())
                out = out.copy(sent = out.sent + 1)
            } else out = out.copy(rejected = out.rejected + 1)
        }
        return out
    }

    /** True if the server accepted it; false if it rejected this row. Setup errors stop the whole run. */
    private suspend fun rowCall(uploader: LogUploader, function: String, body: JsonObject): Boolean = try {
        uploader.call(function, body)
        true
    } catch (e: SupabaseException) {
        // 401 = wrong key, 404 = upload_logs.sql not run yet: every row would fail the same way.
        if (e.code == 401 || e.code == 404) throw e
        Log.w("UploadSync", "$function rejected: ${e.message}")
        false
    }
}

/** Calls one server function. An interface, so tests can count the calls without a network. */
fun interface LogUploader {
    /** Throws [IOException] without a connection, [SupabaseException] when the server says no. */
    suspend fun call(function: String, body: JsonObject)
}

/** Phone log → the function parameters in upload_logs.sql. Pure, so it can be unit-tested. */
object UploadRows {
    private val UUID_TEXT = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** Epoch milliseconds → ISO-8601 in UTC, e.g. 2026-10-04T02:15:30.123Z (Postgres timestamptz). */
    fun iso(epochMs: Long): String = Instant.ofEpochMilli(epochMs).toString()

    /** Server zone_id / identification_id are uuid columns; anything else is sent as null instead of failing. */
    private fun uuidOrNull(s: String?): String? = s?.takeIf { UUID_TEXT.matches(it) }

    fun identification(r: IdentificationRecord, deviceId: String): JsonObject = buildJsonObject {
        put("p_id", r.id)
        put("p_device_id", deviceId)
        put("p_species_id", r.speciesId)
        put("p_label", r.label)
        put("p_confidence", r.confidence)
        put("p_top3", Json.parseToJsonElement(r.top3))
        put("p_confident", r.confident)
        put("p_latitude", r.latitude)
        put("p_longitude", r.longitude)
        put("p_model_version", r.modelName)
        put("p_created_at", iso(r.createdAt))
    }

    fun catchLog(c: CatchLog, deviceId: String): JsonObject = buildJsonObject {
        put("p_id", c.id)
        put("p_device_id", deviceId)
        put("p_species_id", c.speciesId)
        put("p_quantity", c.quantity)
        put("p_weight_kg", c.weightKg)
        put("p_gear", c.gear)
        put("p_notes", c.notes)
        put("p_latitude", c.latitude)
        put("p_longitude", c.longitude)
        put("p_zone_id", uuidOrNull(c.zoneId))
        put("p_identification_id", uuidOrNull(c.identificationId))
        put("p_caught_at", iso(c.createdAt))
    }

    fun delete(id: String, deviceId: String): JsonObject = buildJsonObject {
        put("p_id", id)
        put("p_device_id", deviceId)
    }

    fun deviceOnly(deviceId: String): JsonObject = buildJsonObject { put("p_device_id", deviceId) }

    fun syncBatch(
        deviceId: String,
        deletes: List<PendingDelete>,
        identifications: List<IdentificationRecord>,
        catches: List<CatchLog>,
    ): JsonObject = buildJsonObject {
        put("p_device_id", deviceId)
        putJsonArray("p_delete_catches") {
            deletes.filter { it.tableName == PendingDelete.CATCH_LOGS }.forEach { add(it.id) }
        }
        putJsonArray("p_delete_identifications") {
            deletes.filter { it.tableName == PendingDelete.IDENTIFICATIONS }.forEach { add(it.id) }
        }
        putJsonArray("p_identifications") {
            identifications.forEach { add(identification(it, deviceId)) }
        }
        putJsonArray("p_catch_logs") {
            catches.forEach { add(catchLog(it, deviceId)) }
        }
    }
}

/** Calls `POST /rest/v1/rpc/<function>` with the publishable key in the `apikey` header only (like [SupabaseClient]). */
class SupabaseRpc(private val baseUrl: String, private val apiKey: String) : LogUploader {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun call(function: String, body: JsonObject): Unit = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl/rest/v1/rpc/$function")
            .header("apikey", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw SupabaseException(response.code, "$function: HTTP ${response.code} ${response.body?.string().orEmpty().take(200)}")
            }
        }
    }
}

class UploadSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        val start = Consent.current(app)
        if (!start.shareLogs && !start.deleteRequested) return Result.success()   // consent off: nothing leaves the phone

        val url = BuildConfig.SUPABASE_URL
        val key = BuildConfig.SUPABASE_ANON_KEY
        if (url.isBlank() || key.isBlank()) {
            Log.e("UploadSync", "Supabase URL or key missing in local.properties")
            return Result.failure()
        }
        return try {
            val out = UploadSync.run(
                store = LogSyncStore(LogDatabase.get(app)),
                deviceId = InstallId.get(app),
                uploader = SupabaseRpc(url, key),
                consent = { Consent.current(app) },
                onDeletedAll = { Consent.deleteDone(app) },
            )
            Log.i("UploadSync", "$out")
            Result.success()
        } catch (e: CancellationException) {
            throw e   // sharing was turned off, or the connection dropped; WorkManager handles it
        } catch (e: IOException) {
            if (runAttemptCount < 5) Result.retry() else Result.failure()   // the periodic run tries again later
        } catch (e: Exception) {
            Log.e("UploadSync", "upload failed", e)
            Result.failure()
        }
    }
}
