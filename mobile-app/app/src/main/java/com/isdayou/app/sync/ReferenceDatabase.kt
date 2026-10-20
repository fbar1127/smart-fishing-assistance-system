package com.isdayou.app.sync

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.isdayou.app.data.Species
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Species downloaded from Supabase `species` (id = stable species id = species.json `index`, CLAUDE.md rule 4). */
@Entity(tableName = "species")
data class SpeciesRow(
    @PrimaryKey val id: Int,
    val commonName: String,
    val scientificName: String,
    val localNames: List<String>,
    val description: String,
    val habitat: String,
    val averageSize: String,
    val advisoryType: String,
    val advisoryText: String,
    val source: String,
    val updatedAt: String,
    val conservationStatus: String = "not_set",   // not_set | vulnerable | endangered | critically_endangered
    val conservationNote: String = "",
    val conservationSource: String = "",
) {
    /** Same shape as an entry of assets/species.json, so the Library can use either. */
    fun toSpecies() = Species(
        index = id, commonName = commonName, scientificName = scientificName, localNames = localNames,
        description = description, habitat = habitat, averageSize = averageSize,
        advisoryType = advisoryType, advisoryText = advisoryText, source = source,
        conservationStatus = conservationStatus, conservationNote = conservationNote,
        conservationSource = conservationSource,
    )
}

/**
 * A lake advisory downloaded from Supabase `advisories` (text notice, optionally about a zone or species).
 * Admins manage them in the web portal (Step 8c). [speciesId] is the stable species id, never a model output index.
 */
@Entity(tableName = "advisories")
data class Advisory(
    @PrimaryKey val id: String,
    val title: String,
    val body: String,
    val zoneId: String?,
    val speciesId: Int?,
    val validFrom: String?,     // yyyy-MM-dd; null = no start date
    val validTo: String?,       // yyyy-MM-dd; null = no end date
    val sourceUrl: String,
    val isActive: Boolean,
    val updatedAt: String,
    val advisoryType: String = "general",   // closed_season | size_limit | gear_restriction | invasive_species | general
    val authority: String = "",             // BFAR, LLDA, LGU ...
)

/**
 * "In effect on :today": active, already started and not yet ended. A missing date means no limit on that side.
 * Dates are yyyy-MM-dd text, so comparing them as text gives the same order as comparing the dates.
 */
const val ADVISORY_IN_EFFECT =
    "isActive = 1 AND (validFrom IS NULL OR validFrom <= :today) AND (validTo IS NULL OR validTo >= :today)"

@Dao
interface ReferenceDao {
    @Upsert suspend fun upsertSpecies(rows: List<SpeciesRow>)
    @Upsert suspend fun upsertAdvisories(rows: List<Advisory>)

    @Query("SELECT * FROM species ORDER BY id")
    fun observeSpecies(): Flow<List<SpeciesRow>>

    /** Advisories in effect on [today] (yyyy-MM-dd), newest change first. Read from Room, so it works offline. */
    @Query("SELECT * FROM advisories WHERE $ADVISORY_IN_EFFECT ORDER BY updatedAt DESC")
    fun observeAdvisoriesInEffect(today: String): Flow<List<Advisory>>
}

class ListConverter {
    @TypeConverter fun fromList(list: List<String>): String = Json.encodeToString(list)
    @TypeConverter fun toList(text: String): List<String> = Json.decodeFromString(text)
}

/**
 * Cache of the species and advisories downloaded by Step 5a. Zones are cached in [com.isdayou.app.geo.ZoneDatabase].
 * Empty until the first successful sync; until then the app uses the bundled assets.
 */
@Database(entities = [SpeciesRow::class, Advisory::class], version = 3, exportSchema = false)
@TypeConverters(ListConverter::class)
abstract class ReferenceDatabase : RoomDatabase() {
    abstract fun reference(): ReferenceDao

    companion object {
        @Volatile private var instance: ReferenceDatabase? = null

        /**
         * Version 1 → 2 (Step 9): advisories get advisoryType and authority. Columns are only added, so the saved
         * species and advisories stay on the phone. Old rows get the defaults until the sync downloads them again
         * (see [SyncStatus.resetOnce]).
         */
        val MIGRATION_1_2_SQL = listOf(
            "ALTER TABLE advisories ADD COLUMN advisoryType TEXT NOT NULL DEFAULT 'general'",
            "ALTER TABLE advisories ADD COLUMN authority TEXT NOT NULL DEFAULT ''",
        )

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) = MIGRATION_1_2_SQL.forEach(db::execSQL)
        }

        /**
         * Version 2 → 3: species get the conservation status set by admins (species_conservation.sql).
         * Only added, so the cache stays; old rows are not_set until the sync downloads them again.
         */
        val MIGRATION_2_3_SQL = listOf(
            "ALTER TABLE species ADD COLUMN conservationStatus TEXT NOT NULL DEFAULT 'not_set'",
            "ALTER TABLE species ADD COLUMN conservationNote TEXT NOT NULL DEFAULT ''",
            "ALTER TABLE species ADD COLUMN conservationSource TEXT NOT NULL DEFAULT ''",
        )

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) = MIGRATION_2_3_SQL.forEach(db::execSQL)
        }

        fun get(context: Context): ReferenceDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ReferenceDatabase::class.java, "reference.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)   // never fallbackToDestructiveMigration: the cache must survive updates
                .build().also { instance = it }
        }
    }
}
