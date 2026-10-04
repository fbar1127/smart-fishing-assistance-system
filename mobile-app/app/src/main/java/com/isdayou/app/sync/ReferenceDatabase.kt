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
) {
    /** Same shape as an entry of assets/species.json, so the Library can use either. */
    fun toSpecies() = Species(
        index = id, commonName = commonName, scientificName = scientificName, localNames = localNames,
        description = description, habitat = habitat, averageSize = averageSize,
        advisoryType = advisoryType, advisoryText = advisoryText, source = source,
    )
}

/** A lake advisory downloaded from Supabase `advisories` (text notice, optionally about a zone or species). */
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
)

@Dao
interface ReferenceDao {
    @Upsert suspend fun upsertSpecies(rows: List<SpeciesRow>)
    @Upsert suspend fun upsertAdvisories(rows: List<Advisory>)

    @Query("SELECT * FROM species ORDER BY id")
    fun observeSpecies(): Flow<List<SpeciesRow>>

    @Query("SELECT * FROM advisories WHERE isActive = 1 ORDER BY updatedAt DESC")
    fun observeAdvisories(): Flow<List<Advisory>>
}

class ListConverter {
    @TypeConverter fun fromList(list: List<String>): String = Json.encodeToString(list)
    @TypeConverter fun toList(text: String): List<String> = Json.decodeFromString(text)
}

/**
 * Cache of the species and advisories downloaded by Step 5a. Zones are cached in [com.isdayou.app.geo.ZoneDatabase].
 * Empty until the first successful sync; until then the app uses the bundled assets.
 */
@Database(entities = [SpeciesRow::class, Advisory::class], version = 1, exportSchema = false)
@TypeConverters(ListConverter::class)
abstract class ReferenceDatabase : RoomDatabase() {
    abstract fun reference(): ReferenceDao

    companion object {
        @Volatile private var instance: ReferenceDatabase? = null

        fun get(context: Context): ReferenceDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ReferenceDatabase::class.java, "reference.db")
                .build().also { instance = it }
        }
    }
}
