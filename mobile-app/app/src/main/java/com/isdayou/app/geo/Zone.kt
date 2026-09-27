package com.isdayou.app.geo

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/**
 * One restricted zone, cached on the phone so the zone check works offline (manuscript Section 5.3, FR-014–016).
 * Fields mirror the Supabase view `zones_geojson`, so Step 5a can download rows straight into this table.
 */
@Entity(tableName = "zones")
data class Zone(
    @PrimaryKey val id: String,
    val name: String,
    val zoneType: String,               // fish_sanctuary | fishpen_belt | fishcage_belt | navigational_lane | other
    val authority: String,              // LLDA, BFAR, LGU ...
    val ruleText: String,               // what the fisher is told when inside
    val geometry: String,               // GeoJSON geometry text (Polygon or MultiPolygon)
    val activeFrom: String? = null,     // yyyy-MM-dd; null = no start date
    val activeTo: String? = null,       // yyyy-MM-dd; null = no end date
    val isActive: Boolean = true,
    val updatedAt: String = "",
)

@Dao
interface ZoneDao {
    @Query("SELECT * FROM zones ORDER BY name")
    fun observeAll(): Flow<List<Zone>>

    @Query("SELECT * FROM zones")
    suspend fun all(): List<Zone>

    @Query("SELECT COUNT(*) FROM zones")
    suspend fun count(): Int

    @Upsert
    suspend fun upsertAll(zones: List<Zone>)
}
