package com.isdayou.app.geo

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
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
    private val dao = ZoneDatabase.get(context).zones()

    val zones: Flow<List<Zone>> = dao.observeAll()

    /** First run: copy the bundled assets/zones.geojson into Room, so the check works before any sync. */
    suspend fun seedIfEmpty() = withContext(Dispatchers.IO) {
        if (dao.count() == 0) {
            val text = context.assets.open("zones.geojson").bufferedReader().use { it.readText() }
            dao.upsertAll(GeoJson.zones(text))
        }
    }
}
