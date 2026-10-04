package com.isdayou.app.log

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.consentStore by preferencesDataStore(name = "consent")

/**
 * The fisher's choice about sharing logs (MLR-016).
 * [shareLogs] is off until the fisher turns it on. [changedAt] is when consent was last given or withdrawn (epoch ms).
 * [deleteRequested] = "Also delete what I already shared" was chosen and the server has not confirmed it yet
 * (kept here, so the delete still happens later when the phone was offline).
 */
data class ConsentState(
    val shareLogs: Boolean = false,
    val changedAt: Long? = null,
    val deleteRequested: Boolean = false,
)

object Consent {
    private val SHARE = booleanPreferencesKey("share_logs")
    private val CHANGED_AT = longPreferencesKey("changed_at")
    private val DELETE_REQUESTED = booleanPreferencesKey("delete_requested")

    fun observe(context: Context): Flow<ConsentState> = context.applicationContext.consentStore.data.map(::read)

    suspend fun current(context: Context): ConsentState = observe(context).first()

    /** Saves the choice and the time. Turning sharing off with [alsoDelete] also asks for a server delete. */
    suspend fun set(context: Context, share: Boolean, alsoDelete: Boolean = false, now: Long = System.currentTimeMillis()) {
        context.applicationContext.consentStore.edit { p ->
            if (p[SHARE] != share) p[CHANGED_AT] = now
            p[SHARE] = share
            if (!share && alsoDelete) p[DELETE_REQUESTED] = true
        }
    }

    /** The server confirmed "delete what I already shared". */
    suspend fun deleteDone(context: Context) {
        context.applicationContext.consentStore.edit { it[DELETE_REQUESTED] = false }
    }

    private fun read(p: Preferences) = ConsentState(
        shareLogs = p[SHARE] ?: false,
        changedAt = p[CHANGED_AT],
        deleteRequested = p[DELETE_REQUESTED] ?: false,
    )
}
