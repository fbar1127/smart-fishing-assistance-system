package com.isdayou.app.log

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

/** Catches per species, for the summary at the top of the Log tab. */
data class SpeciesTotal(
    @ColumnInfo(name = "species_id") val speciesId: Int?,
    /** Number of catch entries. */
    val catches: Int,
    /** Number of fish (sum of quantity). */
    val fish: Int,
    /** Sum of the weights that were entered; null if none had a weight. */
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
)

@Dao
interface LogDao {
    // ---- Identifications ----

    @Insert suspend fun insertIdentification(record: IdentificationRecord)

    @Query("UPDATE identifications SET latitude = :lat, longitude = :lng WHERE id = :id")
    suspend fun setIdentificationLocation(id: String, lat: Double, lng: Double)

    @Query("SELECT * FROM identifications ORDER BY created_at DESC")
    fun observeIdentifications(): Flow<List<IdentificationRecord>>

    @Query("SELECT * FROM identifications WHERE id = :id")
    suspend fun identification(id: String): IdentificationRecord?

    // ---- Catches ----

    @Insert suspend fun insertCatch(log: CatchLog)

    /**
     * Saves an edit of the fields on the catch form. Location, zone and date stay as they were.
     * uploaded goes back to false, so Step 5b sends the edited row again (same id).
     */
    @Query(
        "UPDATE catch_logs SET species_id = :speciesId, quantity = :quantity, weight_kg = :weightKg, " +
            "gear = :gear, notes = :notes, uploaded = 0 WHERE id = :id"
    )
    suspend fun updateCatch(id: String, speciesId: Int?, quantity: Int, weightKg: Float?, gear: String?, notes: String)

    @Query("UPDATE catch_logs SET latitude = :lat, longitude = :lng, zone_id = :zoneId WHERE id = :id")
    suspend fun setCatchLocation(id: String, lat: Double, lng: Double, zoneId: String?)

    @Query("DELETE FROM catch_logs WHERE id = :id")
    suspend fun deleteCatch(id: String)

    @Query("SELECT * FROM catch_logs ORDER BY caught_at DESC")
    fun observeCatches(): Flow<List<CatchLog>>

    @Query("SELECT * FROM catch_logs WHERE id = :id")
    suspend fun catchById(id: String): CatchLog?

    /** Totals per species for catches logged at or after [since] (epoch ms; 0 = all time), most fish first. */
    @Query(
        "SELECT species_id, COUNT(*) AS catches, SUM(quantity) AS fish, SUM(weight_kg) AS weight_kg " +
            "FROM catch_logs WHERE caught_at >= :since GROUP BY species_id ORDER BY fish DESC, catches DESC"
    )
    fun observeTotals(since: Long): Flow<List<SpeciesTotal>>
}

/**
 * The fisher's catch and identification logs. A separate database from [com.isdayou.app.sync.ReferenceDatabase]
 * and the zone cache, so a sync reset never touches the logs.
 */
@Database(entities = [IdentificationRecord::class, CatchLog::class], version = 1, exportSchema = false)
abstract class LogDatabase : RoomDatabase() {
    abstract fun logs(): LogDao

    companion object {
        @Volatile private var instance: LogDatabase? = null

        // Later versions must add a Migration. Never fallbackToDestructiveMigration: the logs must survive updates.
        fun get(context: Context): LogDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LogDatabase::class.java, "logs.db")
                .build().also { instance = it }
        }
    }
}
