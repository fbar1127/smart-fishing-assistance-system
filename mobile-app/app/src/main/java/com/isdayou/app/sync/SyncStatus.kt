package com.isdayou.app.sync

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** What the Map tab shows: when the data was last refreshed, and why the last try failed (if it did). */
data class SyncState(val lastSuccessMillis: Long?, val lastError: String?)

/**
 * Small store for the download sync (phone-side only):
 *  - per table, the newest server `updated_at` already downloaded (so the next sync asks only for newer rows);
 *  - the phone time of the last successful sync, and the last error.
 */
object SyncStatus {
    private const val PREFS = "sync"
    private const val KEY_SUCCESS = "last_success_millis"
    private const val KEY_ERROR = "last_error"
    private const val KEY_SINCE = "since_"

    fun since(context: Context, table: String): String? = prefs(context).getString(KEY_SINCE + table, null)

    fun saveSince(context: Context, table: String, updatedAt: String) =
        prefs(context).edit().putString(KEY_SINCE + table, updatedAt).apply()

    /**
     * Forgets the "since" marker of [table] once per [reason], so the next sync downloads every row again
     * (e.g. after Room gets new columns). The marker and the "done" flag are saved together.
     */
    fun resetOnce(context: Context, table: String, reason: String) {
        val p = prefs(context)
        val done = "reset_${table}_$reason"
        if (!p.getBoolean(done, false)) p.edit().remove(KEY_SINCE + table).putBoolean(done, true).apply()
    }

    fun succeeded(context: Context) =
        prefs(context).edit().putLong(KEY_SUCCESS, System.currentTimeMillis()).remove(KEY_ERROR).apply()

    fun failed(context: Context, error: String) = prefs(context).edit().putString(KEY_ERROR, error).apply()

    /** Emits the current state, then again whenever the sync writes a new one. */
    fun observe(context: Context): Flow<SyncState> = callbackFlow {
        val prefs = prefs(context)
        trySend(read(prefs))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ -> trySend(read(p)) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun read(p: SharedPreferences) = SyncState(
        lastSuccessMillis = p.getLong(KEY_SUCCESS, 0L).takeIf { it > 0 },
        lastError = p.getString(KEY_ERROR, null),
    )

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
