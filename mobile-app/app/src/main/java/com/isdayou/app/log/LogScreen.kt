package com.isdayou.app.log

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.ZoneDatabase
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.NotSureContainer
import com.isdayou.app.ui.theme.OnNotSure
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget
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

    Column(Modifier.padding(horizontal = Space.screen).padding(top = Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        ScreenTitle("My log")
        // Privacy line on its own full-width row, the settings button on the row below.
        Row(verticalAlignment = Alignment.Top) {
            Icon(if (sharing?.shareLogs == true) Icons.Filled.Share else Icons.Filled.Lock, contentDescription = null,
                tint = TealText, modifier = Modifier.padding(top = 1.dp).size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (sharing?.shareLogs == true) SHARING_NOTE else PRIVACY_NOTE,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedButton(onClick = { settings = true }, Modifier.heightIn(min = TouchTarget)) {
            Icon(Icons.Filled.Settings, contentDescription = null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sharing settings")
        }
        TabRow(selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.primary) {
            LOG_TABS.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, Modifier.heightIn(min = TouchTarget),
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = {
                        Text(title, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1, softWrap = false)
                    })
            }
        }
        if (tab == 0) CatchesTab(repo, species) else IdentificationsTab(repo, species)
    }
}

// Short labels, so both tabs fit on one line at 360 dp without breaking a word.
private val LOG_TABS = listOf("Catches", "Identified")

@Composable
private fun CatchesTab(repo: LogRepository, species: SpeciesRepository?) {
    val context = LocalContext.current
    val catches by repo.catches.collectAsState(initial = emptyList())
    val zones by remember { ZoneDatabase.get(context).zones().observeAll() }.collectAsState(initial = emptyList())
    val zoneNames = zones.associate { it.id to it.name }

    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CatchLog?>(null) }
    var deleting by remember { mutableStateOf<CatchLog?>(null) }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = Space.screen)) {
        item { Summary(repo, species) }
        item {
            Button(onClick = { adding = true }, Modifier.heightIn(min = TouchTarget)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text("Add catch", Modifier.padding(start = 4.dp))
            }
        }
        if (catches.isEmpty()) {
            item {
                Text("No catches yet. Tap \"Add catch\", or \"Log this catch\" after identifying a fish.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
            icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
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

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chipColors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                )
                FilterChip(selected = thisWeek, onClick = { thisWeek = true }, label = { Text("This week") }, colors = chipColors)
                FilterChip(selected = !thisWeek, onClick = { thisWeek = false }, label = { Text("All time") }, colors = chipColors)
            }
            val catches = totals.sumOf { it.catches }
            val fish = totals.sumOf { it.fish }
            Text("$catches ${plural(catches, "catch", "catches")} · $fish fish", style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary)
            totals.forEach { t ->
                val kg = t.weightKg?.let { " · ${formatKg(it)} kg" } ?: ""
                Text("${speciesName(species, t.speciesId)}: ${t.fish} fish in ${t.catches} ${plural(t.catches, "catch", "catches")}$kg")
            }
        }
    }
}

@Composable
private fun CatchCard(c: CatchLog, species: SpeciesRepository?, zoneName: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onEdit),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.padding(start = Space.card, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(speciesName(species, c.speciesId), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary)
                val details = listOfNotNull(
                    "${c.quantity} fish",
                    c.weightKg?.let { "${formatKg(it)} kg" },
                    Gear.byCode(c.gear)?.label,
                )
                Text(details.joinToString(" · "))
                Text(date(c.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (c.notes.isNotBlank()) Text(c.notes, style = MaterialTheme.typography.bodySmall)
                if (c.zoneId != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Logged inside: ${zoneName ?: "a restricted zone"}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = "Delete catch", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun IdentificationsTab(repo: LogRepository, species: SpeciesRepository?) {
    val records by repo.identifications.collectAsState(initial = emptyList())
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = Space.screen)) {
        item {
            Text("Every photo you identify is saved here, also \"Not sure\" results.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (records.isEmpty()) item { Text("No identifications yet. Use the Identify tab.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(records, key = { it.id }) { r ->
            IsdaCard {
                if (r.confident) {
                    // Shown by stable species id; a label without a species.json entry is shown by its name.
                    Text(r.speciesId?.let { speciesName(species, it) } ?: r.label, style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary)
                } else {
                    // Amber badge, the same as the "Not sure" card on the Identify tab.
                    Badge("Not sure", container = NotSureContainer, content = OnNotSure)
                    Text("Best guess: ${r.label}", fontWeight = FontWeight.SemiBold)
                }
                Text("Confidence: %.0f%%".format(r.confidence * 100))
                Text(date(r.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (r.latitude != null) {
                    Text("Location saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.getDefault())

private fun date(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(dateFormat)

private fun plural(n: Int, one: String, many: String) = if (n == 1) one else many
