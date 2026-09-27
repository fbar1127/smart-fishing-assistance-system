package com.isdayou.app.geo

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofenceStatusCodes
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.Task
import com.isdayou.app.MainActivity
import com.isdayou.app.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalDate
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Background zone alerts (Step 6a, FR-016).
 *
 * Android geofences (circles, max 100) are ONLY a trigger (CLAUDE.md rule 6). When the phone enters a circle,
 * IsdaYou watches the location until it leaves the circle, and every location is checked against the zone
 * polygon with PointInPolygon. A notification is posted only when the phone is truly inside an active zone.
 * Everything runs on the phone; no location is uploaded.
 */
object ZoneAlerts {
    private const val TAG = "ZoneAlerts"
    private const val CHANNEL_ID = "zone_alerts"
    const val EXTRA_OPEN_MAP = "com.isdayou.app.OPEN_MAP"
    internal const val ACTION_GEOFENCE = "com.isdayou.app.GEOFENCE_EVENT"
    internal const val ACTION_LOCATION = "com.isdayou.app.ZONE_LOCATION"

    private const val PREFS = "zone_alerts"
    private const val KEY_REGISTERED = "registered"        // signature of the circles given to Android
    private const val KEY_CIRCLES = "inside_circles"       // zone ids whose circle the phone is in now
    private const val KEY_NOTIFIED = "notified_zones"      // zone ids already notified during this visit

    /** How often to check the location while inside a circle. Android slows this down when the app is in the background. */
    private const val WATCH_INTERVAL_MS = 30_000L
    private const val MAX_LAST_LOCATION_AGE_MS = 10 * 60 * 1000L

    // ---------- Permissions ----------

    /** Geofencing needs PRECISE location (not only approximate). */
    fun hasPreciseLocation(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    /** "Allow all the time". Android 9 has no separate background permission. */
    fun hasBackgroundLocation(context: Context) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) granted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        else hasPreciseLocation(context)

    fun hasNotifications(context: Context) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) granted(context, Manifest.permission.POST_NOTIFICATIONS)
        else NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun isFullyOn(context: Context) =
        hasPreciseLocation(context) && hasBackgroundLocation(context) && hasNotifications(context)

    private fun granted(context: Context, permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // ---------- Registering geofences ----------

    /**
     * Gives Android a circle for up to 100 zones, nearest first. Skips the work when the circles did not change,
     * unless [force] (after a reboot or when the permission was just granted).
     */
    @SuppressLint("MissingPermission")  // checked below
    suspend fun register(context: Context, force: Boolean = false) {
        if (!hasPreciseLocation(context) || !hasBackgroundLocation(context)) return
        val zones = ZoneDatabase.get(context).zones().all()
        val circles = GeofencePlan.circles(zones.map(::ZoneShape), lastLocation(context), LocalDate.now())
        val signature = circles.joinToString(";") { "${it.zoneId},${it.center.lat},${it.center.lng},${it.radiusM}" }
        val prefs = prefs(context)
        if (!force && signature == prefs.getString(KEY_REGISTERED, null)) return

        val client = LocationServices.getGeofencingClient(context)
        try {
            client.removeGeofences(pendingIntent(context, ACTION_GEOFENCE)).awaitTask()
            stopWatching(context)
            clearVisit(context)
            if (circles.isNotEmpty()) {
                val request = GeofencingRequest.Builder()
                    .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)  // fires at once if already inside
                    .addGeofences(circles.map {
                        Geofence.Builder()
                            .setRequestId(it.zoneId)
                            .setCircularRegion(it.center.lat, it.center.lng, it.radiusM)
                            .setExpirationDuration(Geofence.NEVER_EXPIRE)
                            .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
                            .build()
                    })
                    .build()
                client.addGeofences(request, pendingIntent(context, ACTION_GEOFENCE)).awaitTask()
            }
            prefs.edit().putString(KEY_REGISTERED, signature).apply()
            Log.i(TAG, "Registered ${circles.size} geofence(s)")
        } catch (e: Exception) {
            // Common cause: Location is turned off in quick settings (GEOFENCE_NOT_AVAILABLE). Try again next time.
            prefs.edit().remove(KEY_REGISTERED).apply()
            Log.w(TAG, "Could not register geofences: ${e.message}")
        }
    }

    // ---------- Handling events (called from ZoneAlertReceiver) ----------

    internal suspend fun onGeofenceEvent(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w(TAG, "Geofence error: ${GeofenceStatusCodes.getStatusCodeString(event.errorCode)}")
            return
        }
        val ids = event.triggeringGeofences.orEmpty().map { it.requestId }.toSet()
        val prefs = prefs(context)
        val before = prefs.getStringSet(KEY_CIRCLES, emptySet()).orEmpty()
        val now = when (event.geofenceTransition) {
            Geofence.GEOFENCE_TRANSITION_ENTER -> before + ids
            Geofence.GEOFENCE_TRANSITION_EXIT -> before - ids
            else -> before
        }
        prefs.edit().putStringSet(KEY_CIRCLES, now).apply()

        event.triggeringLocation?.let { checkLocation(context, LatLng(it.latitude, it.longitude)) }
        if (now.isEmpty()) {
            stopWatching(context)
            clearVisit(context)
        } else {
            startWatching(context)   // the circle is bigger than the zone, so keep checking until we leave it
        }
    }

    internal suspend fun onLocation(context: Context, intent: Intent) {
        val loc = LocationResult.extractResult(intent)?.lastLocation ?: return
        checkLocation(context, LatLng(loc.latitude, loc.longitude))
    }

    /** The real decision: PointInPolygon against the zones cached in Room (CLAUDE.md rule 5). */
    private suspend fun checkLocation(context: Context, p: LatLng) {
        val zones = ZoneDatabase.get(context).zones().all()
        val inside = ZoneCheck.zonesAt(zones.map(::ZoneShape), p, LocalDate.now())
        val prefs = prefs(context)
        val notified = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
        inside.filter { it.id !in notified }.forEach { notify(context, it) }
        (notified - inside.map { it.id }.toSet()).forEach { NotificationManagerCompat.from(context).cancel(it.hashCode()) }
        prefs.edit().putStringSet(KEY_NOTIFIED, inside.map { it.id }.toSet()).apply()
    }

    @SuppressLint("MissingPermission")  // checked by hasBackgroundLocation
    private fun startWatching(context: Context) {
        if (!hasBackgroundLocation(context)) return
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, WATCH_INTERVAL_MS).build()
        runCatching {
            LocationServices.getFusedLocationProviderClient(context)
                .requestLocationUpdates(request, pendingIntent(context, ACTION_LOCATION))
        }.onFailure { Log.w(TAG, "Could not start watching: ${it.message}") }
    }

    private fun stopWatching(context: Context) {
        LocationServices.getFusedLocationProviderClient(context).removeLocationUpdates(pendingIntent(context, ACTION_LOCATION))
    }

    private fun clearVisit(context: Context) {
        val prefs = prefs(context)
        prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty()
            .forEach { NotificationManagerCompat.from(context).cancel(it.hashCode()) }
        prefs.edit().remove(KEY_CIRCLES).remove(KEY_NOTIFIED).apply()
    }

    // ---------- Notification ----------

    @SuppressLint("MissingPermission")  // checked by hasNotifications
    private fun notify(context: Context, zone: Zone) {
        if (!hasNotifications(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Restricted zone alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Warns you when you are inside a restricted fishing zone"
            }
        )
        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_MAP, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_zone_alert)
            .setContentTitle("Inside: ${zone.name}")
            .setContentText(zone.ruleText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(zone.ruleText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(zone.id.hashCode(), notification)
    }

    // ---------- Helpers ----------

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Geofencing and location updates write into the intent, so these must be MUTABLE. */
    private fun pendingIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        action.hashCode(),
        Intent(context, ZoneAlertReceiver::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    @SuppressLint("MissingPermission")
    private suspend fun lastLocation(context: Context): LatLng? = runCatching {
        val loc = LocationServices.getFusedLocationProviderClient(context).lastLocation.awaitTask() ?: return null
        val ageMs = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000
        if (ageMs < MAX_LAST_LOCATION_AGE_MS) LatLng(loc.latitude, loc.longitude) else null
    }.getOrNull()

    private suspend fun <T> Task<T>.awaitTask(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { t ->
            if (t.isSuccessful) cont.resume(t.result) else cont.resumeWithException(t.exception ?: IllegalStateException("Task failed"))
        }
    }

    internal fun routeAsync(receiver: BroadcastReceiver, context: Context, block: suspend (Context) -> Unit) {
        val pending = receiver.goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try { block(context.applicationContext) }
            catch (e: Exception) { Log.w(TAG, "Zone alert failed: ${e.message}") }
            finally { pending.finish() }
        }
    }
}

/** Receives geofence transitions and the location updates while inside a circle. Not exported. */
class ZoneAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ZoneAlerts.routeAsync(this, context) { app ->
        when (intent.action) {
            ZoneAlerts.ACTION_GEOFENCE -> ZoneAlerts.onGeofenceEvent(app, intent)
            ZoneAlerts.ACTION_LOCATION -> ZoneAlerts.onLocation(app, intent)
        }
    }
}

/** Android removes all geofences on reboot (and on app update), so register them again. */
class ZoneAlertBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        ZoneAlerts.routeAsync(this, context) { ZoneAlerts.register(it, force = true) }
    }
}
