package com.isdayou.app.map

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.isdayou.app.geo.ZoneAlerts
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget
import kotlinx.coroutines.launch

/**
 * Turns on background zone alerts (Step 6a). Shows an explanation first, then asks, one at a time, for:
 * precise location → notifications (Android 13+) → location "Allow all the time" (Android 10+).
 * Shown as a small bell button (teal = on, gray with a red dot = off) on the Map status card.
 */
@Composable
fun ZoneAlertsSetup() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }   // bump to re-read the permissions
    OnResume { refresh++ }                              // e.g. back from the Settings app

    val precise = remember(refresh) { ZoneAlerts.hasPreciseLocation(context) }
    val background = remember(refresh) { ZoneAlerts.hasBackgroundLocation(context) }
    val notifications = remember(refresh) { ZoneAlerts.hasNotifications(context) }

    var showExplanation by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(setOf<String>()) }

    // Each permission answer moves to the next missing permission. A permission is asked at most once per run.
    val advance = remember { arrayOf<() -> Unit>({}) }
    val askMany = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { advance[0]() }
    val askOne = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { advance[0]() }
    advance[0] = {
        refresh++
        when {
            !ZoneAlerts.hasPreciseLocation(context) && "precise" !in asked -> {
                asked = asked + "precise"
                askMany.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !ZoneAlerts.hasNotifications(context) && "notifications" !in asked -> {
                asked = asked + "notifications"
                askOne.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && ZoneAlerts.hasPreciseLocation(context) &&
                !ZoneAlerts.hasBackgroundLocation(context) && "background" !in asked -> {
                // Must be asked AFTER foreground location. On Android 11+ this opens the Settings page.
                asked = asked + "background"
                askOne.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            }
            else -> scope.launch { ZoneAlerts.register(context, force = true) }
        }
    }

    val allOn = precise && background && notifications
    if (showExplanation) {
        AlertDialog(
            onDismissRequest = { showExplanation = false },
            icon = { Icon(Icons.Filled.Notifications, contentDescription = null, tint = if (allOn) TealText else LocalContentColor.current) },
            title = { Text(if (allOn) "Zone alerts are on" else "Zone alerts when the app is closed") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (allOn) {
                        Text("IsdaYou will warn you when you enter a restricted zone, even when the app is closed.")
                        Text("Zone checks run only on this phone. Your live location is never uploaded. " +
                            "If sharing is on, your shared catches and fish identifications include where they were made.",
                            fontWeight = FontWeight.SemiBold)
                        Text("You can turn this off anytime in the phone's Settings.", style = MaterialTheme.typography.bodySmall)
                        return@Column
                    }
                    Text("IsdaYou can warn you when you enter a restricted zone, such as a fish sanctuary, even when the app is closed.")
                    Text("For this it needs:", fontWeight = FontWeight.SemiBold)
                    Text("• Precise location, to check if you are really inside a zone.")
                    Text("• Notifications, to show the warning.")
                    Text("• Location \"Allow all the time\", so Android can wake IsdaYou near a zone. " +
                        "On the next screen, choose \"Allow all the time\".")
                    Text("Zone checks run only on this phone. Your live location is never uploaded. " +
                            "If sharing is on, your shared catches and fish identifications include where they were made.",
                        fontWeight = FontWeight.SemiBold)
                    val missing = buildList {
                        if (!precise) add("precise location")
                        if (!notifications) add("notifications")
                        if (!background) add("location \"Allow all the time\"")
                    }
                    Text("Still needed: ${missing.joinToString()}", style = MaterialTheme.typography.bodySmall)
                    if (asked.isNotEmpty()) {
                        // Android stops showing the prompt after two "Don't allow" answers; then only Settings works.
                        TextButton(modifier = Modifier.heightIn(min = TouchTarget), onClick = {
                            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null)))
                        }) { Text("Open settings") }
                    }
                    Text("You can turn this off anytime in the phone's Settings.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                if (allOn) Button(onClick = { showExplanation = false }) { Text("OK") }
                else Button(onClick = { showExplanation = false; asked = emptySet(); advance[0]() }) { Text("Continue") }
            },
            dismissButton = if (allOn) null else { { TextButton(onClick = { showExplanation = false }) { Text("Not now") } } },
        )
    }

    // A small round button on the map status card: teal bell = alerts on, gray bell with a red dot = off.
    IconButton(onClick = { showExplanation = true }, modifier = Modifier.size(TouchTarget)) {
        BadgedBox(badge = { if (!allOn) Badge(containerColor = MaterialTheme.colorScheme.error) }) {
            Icon(Icons.Filled.Notifications,
                contentDescription = if (allOn) "Background zone alerts: On" else "Background zone alerts: Off. Tap to turn on",
                tint = if (allOn) TealText else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Runs [action] every time the screen comes back to the foreground. */
@Composable
internal fun OnResume(action: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val latest by rememberUpdatedState(action)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) latest() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}
