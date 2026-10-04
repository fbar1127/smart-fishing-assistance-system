package com.isdayou.app.log

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.gms.tasks.Task
import com.isdayou.app.geo.LatLng
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * The phone's location for a log entry, only if the user already allowed location (on the Map tab).
 * This never asks for permission. GPS works without internet, so this works in airplane mode too.
 */
object DeviceLocation {
    private const val MAX_LAST_AGE_MS = 2 * 60_000L     // a fix up to 2 minutes old is good enough for a log
    private const val TIMEOUT_MS = 20_000L              // a cold GPS start can take a while; give up after this

    fun hasPermission(context: Context) =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }

    /** Null when location is not allowed, turned off, or no fix came within [TIMEOUT_MS]. */
    @SuppressLint("MissingPermission")   // checked by hasPermission
    suspend fun current(context: Context): LatLng? {
        if (!hasPermission(context)) return null
        return runCatching {
            val client = LocationServices.getFusedLocationProviderClient(context)
            val last = client.lastLocation.awaitOrNull()
            if (last != null && ageMs(last) < MAX_LAST_AGE_MS) return LatLng(last.latitude, last.longitude)
            val cancel = CancellationTokenSource()
            try {
                withTimeoutOrNull(TIMEOUT_MS) {
                    client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cancel.token).awaitOrNull()
                }?.let { LatLng(it.latitude, it.longitude) }
            } finally {
                cancel.cancel()
            }
        }.getOrNull()
    }

    private fun ageMs(loc: Location) = (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos) / 1_000_000

    private suspend fun <T> Task<T>.awaitOrNull(): T? = suspendCancellableCoroutine { cont ->
        addOnCompleteListener { task -> cont.resume(if (task.isSuccessful) task.result else null) }
    }
}
