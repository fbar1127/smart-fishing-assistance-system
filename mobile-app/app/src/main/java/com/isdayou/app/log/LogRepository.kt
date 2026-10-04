package com.isdayou.app.log

import android.content.Context
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.LatLng
import com.isdayou.app.geo.ZoneCheck
import com.isdayou.app.geo.ZoneDatabase
import com.isdayou.app.geo.ZoneShape
import com.isdayou.app.ml.Prediction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * Saves and reads the fisher's logs. Everything is on the phone (Room), so it works offline.
 * Nothing is uploaded here; that is Step 5b, and only with the user's consent (MLR-016).
 *
 * Saving returns the new id at once and writes in the background, so the screen never waits for the GPS.
 * The row is written first; the location is added when (and if) a fix arrives.
 */
class LogRepository private constructor(context: Context) {
    private val app = context.applicationContext
    private val dao = LogDatabase.get(app).logs()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)   // outlives the screen that saved

    val identifications: Flow<List<IdentificationRecord>> = dao.observeIdentifications()
    val catches: Flow<List<CatchLog>> = dao.observeCatches()

    /** Totals per species since [since] (epoch ms); 0 = all time. */
    fun totals(since: Long): Flow<List<SpeciesTotal>> = dao.observeTotals(since)

    /** Called by the Identify screen for every finished identification, confident or "Not sure". Returns its id. */
    fun saveIdentification(prediction: Prediction, species: SpeciesRepository?): String {
        val record = IdentificationRecords.from(prediction, species, MODEL_NAME)
        scope.launch {
            InstallId.get(app)   // made once, ready for Step 5b
            dao.insertIdentification(record)
            DeviceLocation.current(app)?.let { dao.setIdentificationLocation(record.id, it.lat, it.lng) }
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
        }
        return catch.id
    }

    fun editCatch(id: String, speciesId: Int, input: CatchInput, gear: Gear?, notes: String) {
        val quantity = requireNotNull(input.quantity) { "check CatchInput.isValid first" }
        scope.launch { dao.updateCatch(id, speciesId, quantity, input.weightKg, gear?.code, notes.trim()) }
    }

    fun deleteCatch(id: String) {
        scope.launch { dao.deleteCatch(id) }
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
