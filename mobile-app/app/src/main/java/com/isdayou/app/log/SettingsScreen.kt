package com.isdayou.app.log

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.TouchTarget
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The words of the consent screen (MLR-016). Kept together so the manuscript can quote them. */
object ConsentText {
    const val WHY = "Sharing helps fisheries managers (BFAR and your LGU) see which fish are caught where and when. " +
        "It is optional. The app works the same with sharing off."
    val SHARED = listOf(
        "The fish name (or \"Not sure\"), how sure the app was, and its top 3 guesses",
        "Date and time",
        "Location (GPS) and the restricted zone you were in, if any",
        "Your catch details: number of fish, weight, gear and notes",
        "A random install ID made by this app",
    )
    val NOT_SHARED = listOf(
        "Your photos. They never leave this phone.",
        "Your name, phone number or contacts. The app does not ask for them.",
        "The random install ID is not your phone's serial number. It changes if you reinstall the app.",
    )
    const val LAW = "We handle shared data following the Data Privacy Act of 2012 (Republic Act No. 10173). " +
        "You can stop sharing at any time."
    const val CONFIRM_TITLE = "Share my logs?"
    fun confirmBody(catches: Int, identifications: Int) =
        "Your logs ALREADY on this phone will be shared too, not only new ones: " +
            "$catches ${if (catches == 1) "catch" else "catches"} and $identifications " +
            "${if (identifications == 1) "identification" else "identifications"}. " +
            "They are sent when you have internet. Photos are never sent."
}

/** Settings: the "Share my logs" switch. Opened from the Log tab. Sharing is off until the fisher turns it on. */
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val repo = remember { LogRepository.get(context) }
    val consent by remember { Consent.observe(context) }.collectAsState(initial = null)
    val waiting by repo.waitingCount.collectAsState(initial = 0)

    val scope = rememberCoroutineScope()
    var confirmOn by remember { mutableStateOf<Pair<Int, Int>?>(null) }   // counts shown in the dialog
    var confirmOff by remember { mutableStateOf(false) }

    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        TextButton(onClick = onBack, Modifier.heightIn(min = TouchTarget)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Back to log")
        }
        ScreenTitle("Settings")

        IsdaCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Share my logs", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    val c = consent
                    Text(
                        when {
                            c == null -> ""
                            c.shareLogs -> "On" + (c.changedAt?.let { " since ${date(it)}" } ?: "")
                            c.changedAt != null -> "Off since ${date(c.changedAt)}"
                            else -> "Off. Your logs stay on this phone."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = consent?.shareLogs == true,
                    enabled = consent != null,
                    onCheckedChange = { on -> if (on) scope.launch { confirmOn = repo.counts() } else confirmOff = true },
                )
            }
        }
        consent?.let { c ->
            if (c.shareLogs) {
                Text(if (waiting == 0) "All logs are shared." else "$waiting logs waiting for internet to upload.",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (c.deleteRequested) {
                Text("Deleting what you shared from the server. This finishes when you have internet.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold)
            }
        }

        IsdaCard {
            SectionLabel("Why share?")
            Text(ConsentText.WHY)
        }
        IsdaCard {
            SectionLabel("What is shared")
            ConsentText.SHARED.forEach { Text("• $it") }
        }
        IsdaCard {
            SectionLabel("What is never shared")
            ConsentText.NOT_SHARED.forEach { Text("• $it") }
        }
        Text(ConsentText.LAW, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    confirmOn?.let { (catches, identifications) ->
        AlertDialog(
            onDismissRequest = { confirmOn = null },
            icon = { Icon(Icons.Filled.Share, contentDescription = null) },
            title = { Text(ConsentText.CONFIRM_TITLE) },
            text = { Text(ConsentText.confirmBody(catches, identifications)) },
            confirmButton = { TextButton(onClick = { repo.setSharing(true); confirmOn = null }) { Text("Yes, share") } },
            dismissButton = { TextButton(onClick = { confirmOn = null }) { Text("Cancel") } },
        )
    }
    if (confirmOff) {
        var alsoDelete by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { confirmOff = false },
            icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
            title = { Text("Stop sharing?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nothing more will be uploaded. Your logs stay on this phone.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = alsoDelete, onCheckedChange = { alsoDelete = it })
                        Text("Also delete what I already shared")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { repo.setSharing(false, alsoDelete); confirmOff = false }) { Text("Stop sharing") }
            },
            dismissButton = { TextButton(onClick = { confirmOff = false }) { Text("Cancel") } },
        )
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.getDefault())

private fun date(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(dateFormat)
