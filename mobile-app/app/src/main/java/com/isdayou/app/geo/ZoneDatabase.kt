package com.isdayou.app.geo

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/** Room database for the zone cache. Kept separate from Diana's log database so we never edit the same file. */
@Database(entities = [Zone::class], version = 1, exportSchema = false)
abstract class ZoneDatabase : RoomDatabase() {
    abstract fun zones(): ZoneDao

    companion object {
        @Volatile private var instance: ZoneDatabase? = null

        fun get(context: Context): ZoneDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ZoneDatabase::class.java, "zones.db")
                .build().also { instance = it }
        }
    }
}

class ZoneRepository(private val context: Context) {
    private val db = ZoneDatabase.get(context)
    private val dao = db.zones()

    val zones: Flow<List<Zone>> = dao.observeAll()

    /**
     * Copies the bundled assets/zones.geojson into Room, so the check works before any sync.
     * Bundled zones carry the same id as their Supabase row, so the sync updates them instead of adding a copy.
     * Older installs stored them as "bundled-N"; those rows are removed here so the map never shows a zone twice.
     */
    suspend fun seedBundled() = withContext(Dispatchers.IO) {
        val text = context.assets.open("zones.geojson").bufferedReader().use { it.readText() }
        val bundled = GeoJson.zones(text)
        db.withTransaction {
            dao.deleteOldPlaceholders(bundled.map { it.id })
            dao.insertMissing(bundled)
        }
    }
}
