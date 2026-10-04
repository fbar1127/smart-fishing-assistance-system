package com.isdayou.app.log

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.ZoneDatabase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val PRIVACY_NOTE = "Your logs stay on this phone. Sharing is optional (off)."
const val SHARING_NOTE = "Sharing is on: your logs are shared with fisheries managers."

/** The Log tab: the fisher's catches (with a summary) and saved identifications. Read from Room, so it works offline. */
@Composable
fun LogScreen(species: SpeciesRepository?) {
    val context = LocalContext.current
    val repo = remember { LogRepository.get(context) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var settings by rememberSaveable { mutableStateOf(false) }
    if (settings) {
        SettingsScreen(onBack = { settings = false })
        return
    }
    val sharing by remember { Consent.observe(context) }.collectAsState(initial = null)

    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("My log", style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (sharing?.shareLogs == true) SHARING_NOTE else PRIVACY_NOTE,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            TextButton(onClick = { settings = true }) { Text("Sharing settings") }
        }
        TabRow(selectedTabIndex = tab) {
            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Catches") })
            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Identifications") })
        }
        if (tab == 0) CatchesTab(repo, species) else IdentificationsTab(repo, species)
    }
}

@Composable
private fun CatchesTab(repo: LogRepository, species: SpeciesRepository?) {
    val context = LocalContext.current
    val catches by repo.catches.collectAsState(initial = emptyList())
    val zones by remember { ZoneDatabase.get(context).zones().observeAll() }.collectAsState(initial = emptyList())
    val zoneNames = zones.associate { it.id to it.name }

    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CatchLog?>(null) }
    var deleting by remember { mutableStateOf<CatchLog?>(null) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Summary(repo, species) }
        item {
            Button(onClick = { adding = true }) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("Add catch", Modifier.padding(start = 4.dp))
            }
        }
        if (catches.isEmpty()) {
            item { Text("No catches yet. Tap \"Add catch\", or \"Log this catch\" after identifying a fish.") }
        }
        items(catches, key = { it.id }) { c ->
            CatchCard(c, species, zoneNames[c.zoneId], onEdit = { editing = c }, onDelete = { deleting = c })
        }
    }

    if (adding) {
        CatchFormDialog(species, onDismiss = { adding = false }, onSave = {
            repo.addCatch(it.speciesId, it.input, it.gear, it.notes)
            adding = false
        })
    }
    editing?.let { c ->
        CatchFormDialog(species, initial = c, onDismiss = { editing = null }, onSave = {
            repo.editCatch(c.id, it.speciesId, it.input, it.gear, it.notes)
            editing = null
        })
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this catch?") },
            text = { Text("${speciesName(species, c.speciesId)}, ${c.quantity} fish, ${date(c.createdAt)}. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { repo.deleteCatch(c.id); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

/** Total catches and fish per species, this week (from Monday) or all time. */
@Composable
private fun Summary(repo: LogRepository, species: SpeciesRepository?) {
    var thisWeek by rememberSaveable { mutableStateOf(true) }
    val weekStart = remember { LogSummary.weekStart() }
    val since = if (thisWeek) weekStart else 0L
    val totals by remember(since) { repo.totals(since) }.collectAsState(initial = emptyList())

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = thisWeek, onClick = { thisWeek = true }, label = { Text("This week") })
                FilterChip(selected = !thisWeek, onClick = { thisWeek = false }, label = { Text("All time") })
            }
            val catches = totals.sumOf { it.catches }
            val fish = totals.sumOf { it.fish }
            Text("$catches ${plural(catches, "catch", "catches")} · $fish fish", fontWeight = FontWeight.Bold)
            totals.forEach { t ->
                val kg = t.weightKg?.let { " · ${formatKg(it)} kg" } ?: ""
                Text("${speciesName(species, t.speciesId)}: ${t.fish} fish in ${t.catches} ${plural(t.catches, "catch", "catches")}$kg")
            }
        }
    }
}

@Composable
private fun CatchCard(c: CatchLog, species: SpeciesRepository?, zoneName: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onEdit)) {
        Row(Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(speciesName(species, c.speciesId), fontWeight = FontWeight.Bold)
                val details = listOfNotNull(
                    "${c.quantity} fish",
                    c.weightKg?.let { "${formatKg(it)} kg" },
                    Gear.byCode(c.gear)?.label,
                )
                Text(details.joinToString(" · "))
                Text(date(c.createdAt), style = MaterialTheme.typography.bodySmall)
                if (c.notes.isNotBlank()) Text(c.notes, style = MaterialTheme.typography.bodySmall)
                if (c.zoneId != null) {
                    Text("Logged inside: ${zoneName ?: "a restricted zone"}", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
            }
            IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, contentDescription = "Delete catch") }
        }
    }
}

@Composable
private fun IdentificationsTab(repo: LogRepository, species: SpeciesRepository?) {
    val records by repo.identifications.collectAsState(initial = emptyList())
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Every photo you identify is saved here, also \"Not sure\" results.", style = MaterialTheme.typography.bodySmall) }
        if (records.isEmpty()) item { Text("No identifications yet. Use the Identify tab.") }
        items(records, key = { it.id }) { r ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (r.confident) {
                        // Shown by stable species id; a label without a species.json entry is shown by its name.
                        Text(r.speciesId?.let { speciesName(species, it) } ?: r.label, fontWeight = FontWeight.Bold)
                    } else {
                        Text("Not sure", fontWeight = FontWeight.Bold)
                        Text("Best guess: ${r.label}")
                    }
                    Text("Confidence: %.0f%%".format(r.confidence * 100))
                    Text(date(r.createdAt), style = MaterialTheme.typography.bodySmall)
                    if (r.latitude != null) Text("Location saved", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.getDefault())

private fun date(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(dateFormat)

private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many
