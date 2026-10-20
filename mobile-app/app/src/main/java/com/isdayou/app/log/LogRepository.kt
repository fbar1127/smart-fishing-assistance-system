package com.isdayou.app.log

import android.content.Context
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.LatLng
import com.isdayou.app.geo.ZoneCheck
import com.isdayou.app.geo.ZoneDatabase
import com.isdayou.app.geo.ZoneShape
import com.isdayou.app.ml.Prediction
import com.isdayou.app.sync.UploadSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Saves and reads the fisher's logs. Everything is on the phone (Room), so it works offline.
 * Nothing is uploaded here. After each change it asks [UploadSync] for an upload, which happens only if the
 * fisher turned sharing on (MLR-016) and there is a connection.
 *
 * Saving returns the new id at once and writes in the background, so the screen never waits for the GPS.
 * The row is written first; the location is added when (and if) a fix arrives.
 */
class LogRepository private constructor(context: Context) {
    private val app = context.applicationContext
    private val db = LogDatabase.get(app)
    private val dao = db.logs()
    private val sync = LogSyncStore(db)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)   // outlives the screen that saved

    val identifications: Flow<List<IdentificationRecord>> = dao.observeIdentifications()
    val catches: Flow<List<CatchLog>> = dao.observeCatches()

    /** Totals per species since [since] (epoch ms); 0 = all time. */
    fun totals(since: Long): Flow<List<SpeciesTotal>> = dao.observeTotals(since)

    /** Logs not uploaded yet (new or changed since the last upload). */
    val waitingCount: Flow<Int> = dao.observeWaitingCount()

    /** Counts shown in the sharing confirmation, so the fisher knows what is already on the phone. */
    suspend fun counts(): Pair<Int, Int> = dao.countCatches() to dao.countIdentifications()

    /** Called by the Identify screen for every finished identification, confident or "Not sure". Returns its id. */
    fun saveIdentification(prediction: Prediction, species: SpeciesRepository?): String {
        val record = IdentificationRecords.from(prediction, species, MODEL_NAME)
        scope.launch {
            InstallId.get(app)   // made once; the upload sends it as device_id
            dao.insertIdentification(record)
            DeviceLocation.current(app)?.let { dao.setIdentificationLocation(record.id, it.lat, it.lng) }
            UploadSync.requestIfSharing(app)
        }
        return record.id
    }

    fun addCatch(speciesId: Int, input: CatchInput, gear: Gear?, notes: String, identificationId: String? = null): String {
        val quantity = requireNotNull(input.quantity) { "check CatchInput.isValid first" }
        val catch = CatchLog(
            id = newLogId(), createdAt = System.currentTimeMillis(), speciesId = speciesId, quantity = quantity,
            weightKg = input.weightKg, gear = gear?.code, notes = notes.trim(), identificationId = identificationId,
        )
        scope.launch {
            InstallId.get(app)
            dao.insertCatch(catch)
            DeviceLocation.current(app)?.let { dao.setCatchLocation(catch.id, it.lat, it.lng, zoneAt(it)) }
            UploadSync.requestIfSharing(app)
        }
        return catch.id
    }

    fun editCatch(id: String, speciesId: Int, input: CatchInput, gear: Gear?, notes: String) {
        val quantity = requireNotNull(input.quantity) { "check CatchInput.isValid first" }
        scope.launch {
            dao.updateCatch(id, speciesId, quantity, input.weightKg, gear?.code, notes.trim())   // uploaded = 0
            UploadSync.requestIfSharing(app)
        }
    }

    /** Deletes on the phone; if the catch was shared, the upload also deletes it on the server. */
    fun deleteCatch(id: String) {
        scope.launch {
            sync.deleteCatch(id)
            UploadSync.requestIfSharing(app)
        }
    }

    /** Deletes on the phone; if the identification was shared, the upload also deletes it on the server. */
    fun deleteIdentification(id: String) {
        scope.launch {
            sync.deleteIdentification(id)
            UploadSync.requestIfSharing(app)
        }
    }

    /** Saves the sharing choice (Settings) and starts or stops the uploads. */
    fun setSharing(share: Boolean, alsoDelete: Boolean = false) {
        scope.launch {
            Consent.set(app, share, alsoDelete)
            if (share) UploadSync.start(app) else UploadSync.stop(app, deleteOnServer = alsoDelete)
        }
    }

    /** The active zone at [p] right now, using the zones cached in Room and the offline point-in-polygon check. */
    private suspend fun zoneAt(p: LatLng): String? = runCatching {
        val shapes = ZoneDatabase.get(app).zones().all().map(::ZoneShape)
        ZoneCheck.zonesAt(shapes, p, LocalDate.now()).firstOrNull()?.id
    }.getOrNull()

    companion object {
        /**
         * Saved as `model_version` with each identification, so shared data can be grouped by model.
         * Change it whenever assets/species_classifier.tflite is replaced.
         */
        const val MODEL_NAME = "densenet121-fp16-45"

        @Volatile private var instance: LogRepository? = null

        fun get(context: Context): LogRepository = instance ?: synchronized(this) {
            instance ?: LogRepository(context).also { instance = it }
        }
    }
}
