package com.isdayou.app.log

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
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

    /** The GPS fix arrives after the row is saved; uploaded goes back to false so the location is sent too. */
    @Query("UPDATE identifications SET latitude = :lat, longitude = :lng, uploaded = 0 WHERE id = :id")
    suspend fun setIdentificationLocation(id: String, lat: Double, lng: Double)

    @Query("SELECT * FROM identifications ORDER BY created_at DESC")
    fun observeIdentifications(): Flow<List<IdentificationRecord>>

    @Query("SELECT * FROM identifications WHERE id = :id")
    suspend fun identification(id: String): IdentificationRecord?

    /** Use [LogSyncStore.deleteIdentification], which also remembers a server delete when it was uploaded. */
    @Query("DELETE FROM identifications WHERE id = :id")
    suspend fun deleteIdentification(id: String)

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

    @Query("UPDATE catch_logs SET latitude = :lat, longitude = :lng, zone_id = :zoneId, uploaded = 0 WHERE id = :id")
    suspend fun setCatchLocation(id: String, lat: Double, lng: Double, zoneId: String?)

    /** Use [LogSyncStore.deleteCatch], which also remembers a server delete when the catch was uploaded. */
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

    // ---- Upload sync state (Step 5b) ----

    @Query("SELECT COUNT(*) FROM catch_logs") suspend fun countCatches(): Int
    @Query("SELECT COUNT(*) FROM identifications") suspend fun countIdentifications(): Int

    @Query("SELECT * FROM identifications WHERE uploaded = 0 ORDER BY created_at")
    suspend fun identificationsToUpload(): List<IdentificationRecord>

    @Query("SELECT * FROM catch_logs WHERE uploaded = 0 ORDER BY caught_at")
    suspend fun catchesToUpload(): List<CatchLog>

    @Query("UPDATE identifications SET uploaded = 1, uploaded_at = :at WHERE id = :id")
    suspend fun setIdentificationUploaded(id: String, at: Long)

    @Query("UPDATE catch_logs SET uploaded = 1, uploaded_at = :at WHERE id = :id")
    suspend fun setCatchUploaded(id: String, at: Long)

    /** True when this phone has the identification but the server does not have it yet. */
    @Query("SELECT EXISTS(SELECT 1 FROM identifications WHERE id = :id AND uploaded_at IS NULL)")
    suspend fun identificationNotOnServer(id: String): Boolean

    /** Number of logs still waiting to be sent (shown in Settings). */
    @Query(
        "SELECT (SELECT COUNT(*) FROM identifications WHERE uploaded = 0) + " +
            "(SELECT COUNT(*) FROM catch_logs WHERE uploaded = 0)"
    )
    fun observeWaitingCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPendingDelete(d: PendingDelete)

    @Query("SELECT * FROM pending_deletes")
    suspend fun pendingDeletes(): List<PendingDelete>

    @Query("DELETE FROM pending_deletes WHERE id = :id")
    suspend fun removePendingDelete(id: String)

    /** After "Also delete what I already shared": the server has nothing, so everything is new again. */
    @Query("UPDATE identifications SET uploaded = 0, uploaded_at = NULL")
    suspend fun resetIdentificationsSync()

    @Query("UPDATE catch_logs SET uploaded = 0, uploaded_at = NULL")
    suspend fun resetCatchesSync()

    @Query("DELETE FROM pending_deletes")
    suspend fun clearPendingDeletes()
}

/**
 * The fisher's catch and identification logs. A separate database from [com.isdayou.app.sync.ReferenceDatabase]
 * and the zone cache, so a sync reset never touches the logs.
 */
@Database(entities = [IdentificationRecord::class, CatchLog::class, PendingDelete::class], version = 2, exportSchema = false)
abstract class LogDatabase : RoomDatabase() {
    abstract fun logs(): LogDao

    companion object {
        @Volatile private var instance: LogDatabase? = null

        /**
         * Version 1 → 2 (Step 5b): upload sync state. Columns and a table are only added, so every saved log stays.
         * Old rows have uploaded = 0 and uploaded_at = null: nothing was ever uploaded before Step 5b.
         */
        val MIGRATION_1_2_SQL = listOf(
            "ALTER TABLE identifications ADD COLUMN uploaded_at INTEGER",
            "ALTER TABLE catch_logs ADD COLUMN uploaded_at INTEGER",
            "CREATE TABLE IF NOT EXISTS `pending_deletes` (`id` TEXT NOT NULL, `table_name` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = MIGRATION_1_2_SQL.forEach(db::execSQL)
        }

        // Every new version must add a Migration. Never fallbackToDestructiveMigration: the logs must survive updates.
        fun get(context: Context): LogDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, LogDatabase::class.java, "logs.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }
    }
}
