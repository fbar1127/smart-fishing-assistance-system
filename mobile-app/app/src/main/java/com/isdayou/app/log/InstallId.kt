package com.isdayou.app.log

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

private val Context.installStore by preferencesDataStore(name = "install")

/**
 * A random id for this installation, made once and kept in DataStore. Step 5b sends it as `device_id`.
 * It is not a hardware id (no IMEI, Android ID or MAC), so it cannot identify the phone or its owner,
 * and it changes if the app is reinstalled.
 */
object InstallId {
    private val KEY = stringPreferencesKey("install_id")

    suspend fun get(context: Context): String {
        var id = ""
        context.applicationContext.installStore.edit { prefs ->
            id = prefs[KEY] ?: newLogId().also { prefs[KEY] = it }
        }
        return id
    }
}
