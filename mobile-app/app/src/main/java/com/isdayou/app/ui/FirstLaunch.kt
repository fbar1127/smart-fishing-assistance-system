package com.isdayou.app.ui

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.firstLaunchStore by preferencesDataStore(name = "first_launch")

/**
 * Whether to show the welcome screen. It shows on the first launch only, until the fisher taps "Get started".
 * Kept on the phone in DataStore; no login, no account, no internet.
 */
object FirstLaunch {
    private val WELCOME_DONE = booleanPreferencesKey("welcome_done")

    /** true = show the welcome screen. */
    fun showWelcome(context: Context): Flow<Boolean> = showWelcome(context.applicationContext.firstLaunchStore)

    suspend fun markDone(context: Context) = markDone(context.applicationContext.firstLaunchStore)

    // The store is a parameter so the unit test can use its own file.
    fun showWelcome(store: DataStore<Preferences>): Flow<Boolean> = store.data.map { !(it[WELCOME_DONE] ?: false) }

    suspend fun markDone(store: DataStore<Preferences>) {
        store.edit { it[WELCOME_DONE] = true }
    }
}
