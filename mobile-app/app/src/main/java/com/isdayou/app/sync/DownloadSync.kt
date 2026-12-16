package com.isdayou.app.sync

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.isdayou.app.BuildConfig
import com.isdayou.app.geo.ZoneDatabase
import com.isdayou.app.geo.ZoneRepository
import kotlinx.serialization.json.JsonArray
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Step 5a download sync (manuscript Section 5.3, FR-024).
 *
 * WorkManager runs [DownloadSyncWorker] only when the phone is online: once at app start and every 6 hours.
 * It asks Supabase only for rows changed since the last sync and saves them in Room. Every screen reads Room,
 * so the app keeps working fully offline with whatever was downloaded last (CLAUDE.md rule 5).
 */
object DownloadSync {
    private const val NOW = "download-sync-now"
    private const val PERIODIC = "download-sync-periodic"

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Called at app start. Runs an immediate sync when online and schedules the 6-hour periodic check. */
    fun start(context: Context) {
        now(context)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DownloadSyncWorker>(6, TimeUnit.HOURS).setConstraints(online).build(),
        )
    }

    /** Triggers an immediate sync (replacing any finished or queued one-shot sync) as soon as online. */
    fun now(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<DownloadSyncWorker>().setConstraints(online).build(),
        )
    }

    /** Downloads every table. Room is written before the "since" marker, so a crash only means re-downloading. */
    internal suspend fun run(context: Context, client: SupabaseClient) {
        ZoneRepository(context).seedBundled()   // bundled zones first, so the first sync never hides them
        val zones = ZoneDatabase.get(context).zones()
        val reference = ReferenceDatabase.get(context).reference()
        // Step 9: Room version 2 added advisoryType and authority; download all advisories once to fill them in.
        SyncStatus.resetOnce(context, "advisories", "step9")
        // Room version 3 added the conservation status; download all species once, in case a status was set
        // while this phone still ran an app version that did not save it.
        SyncStatus.resetOnce(context, "species", "conservation")

        table(context, client, "zones_geojson") { zones.upsertAll(SupabaseRows.all(it, SupabaseRows::zone)) }
        table(context, client, "species") { reference.upsertSpecies(SupabaseRows.all(it, SupabaseRows::species)) }
        table(context, client, "advisories") { reference.upsertAdvisories(SupabaseRows.all(it, SupabaseRows::advisory)) }
    }

    private suspend fun table(context: Context, client: SupabaseClient, name: String, save: suspend (JsonArray) -> Unit) {
        val rows = client.changedSince(name, SyncStatus.since(context, name))
        if (rows.isEmpty()) return
        save(rows)
        SupabaseRows.lastUpdatedAt(rows)?.let { SyncStatus.saveSince(context, name, it) }
        Log.i("DownloadSync", "$name: ${rows.size} changed rows")
    }
}

class DownloadSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val url = BuildConfig.SUPABASE_URL
        val key = BuildConfig.SUPABASE_ANON_KEY
        if (url.isBlank() || key.isBlank()) {
            SyncStatus.failed(applicationContext, "Supabase URL or key missing in local.properties")
            return Result.failure()
        }
        return try {
            DownloadSync.run(applicationContext, SupabaseClient(url, key))
            SyncStatus.succeeded(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e   // WorkManager stopped us (e.g. the connection dropped); it reschedules by itself
        } catch (e: IOException) {
            // Weak signal on the lake: try again later (WorkManager backs off). The cached data is still used.
            SyncStatus.failed(applicationContext, "No connection to the server")
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (e: Exception) {
            Log.e("DownloadSync", "sync failed", e)
            SyncStatus.failed(applicationContext, e.message ?: e.javaClass.simpleName)
            Result.failure()
        }
    }
}
