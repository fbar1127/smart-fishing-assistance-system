package com.isdayou.app.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.isdayou.app.R
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.geo.ZoneDatabase
import com.isdayou.app.ui.theme.NotSureContainer
import com.isdayou.app.ui.theme.OnNotSure
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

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

    Column(Modifier.fillMaxSize().padding(top = Space.screen), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        Row(Modifier.padding(horizontal = Space.screen), verticalAlignment = Alignment.CenterVertically) {
            ScreenTitle("My log", modifier = Modifier.weight(1f))
            SharingChip(on = sharing?.shareLogs == true, onClick = { settings = true })
        }
        Segmented(LOG_TABS, tab, { tab = it }, Modifier.padding(horizontal = Space.screen))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (tab == 0) CatchesTab(repo, species) else IdentificationsTab(repo, species)
        }
    }
}

// Short labels, so both segments fit on one line at 360 dp.
private val LOG_TABS = listOf("Catches", "Identified")

/** "Sharing: On/Off" pill; opens the Sharing settings (consent, MLR-016). Replaces the long privacy paragraph. */
@Composable
private fun SharingChip(on: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), modifier = Modifier.heightIn(min = TouchTarget),
        color = if (on) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface,
        contentColor = if (on) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (on) Icons.Filled.Share else Icons.Filled.Lock, contentDescription = null, Modifier.size(16.dp), tint = TealText)
            Spacer(Modifier.width(6.dp))
            Text(if (on) "Sharing: On" else "Sharing: Off", style = MaterialTheme.typography.labelLarge, maxLines = 1)
            Spacer(Modifier.width(6.dp))
            Icon(Icons.Filled.Settings, contentDescription = "Sharing settings", Modifier.size(18.dp))
        }
    }
}

/** A full-width two-part segmented button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Segmented(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            SegmentedButton(
                selected = selected == i, onClick = { onSelect(i) },
                shape = SegmentedButtonDefaults.itemShape(i, labels.size),
                modifier = Modifier.heightIn(min = TouchTarget),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                ),
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun CatchesTab(repo: LogRepository, species: SpeciesRepository?) {
    val context = LocalContext.current
    val catches by repo.catches.collectAsState(initial = emptyList())
    val zones by remember { ZoneDatabase.get(context).zones().observeAll() }.collectAsState(initial = emptyList())
    val zoneNames = zones.associate { it.id to it.name }
    val byDay = catches.groupBy { day(it.createdAt) }   // newest first, as the list comes from Room

    var adding by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CatchLog?>(null) }
    var deleting by remember { mutableStateOf<CatchLog?>(null) }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            // Room at the bottom so the "Add catch" button never covers the last card.
            contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = 112.dp),
        ) {
            item { Summary(repo, species) }
            if (catches.isEmpty()) item { EmptyState("No catches yet. Tap Add catch to start.") }
            byDay.forEach { (day, list) ->
                item(key = "day-$day") { DayHeader(day) }
                items(list, key = { it.id }) { c ->
                    CatchCard(c, species, zoneNames[c.zoneId], onEdit = { editing = c }, onDelete = { deleting = c })
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { adding = true },
            modifier = Modifier.align(Alignment.BottomEnd).padding(Space.screen),
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text("Add catch", maxLines = 1) },
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        )
    }

    if (adding) {
        CatchFormSheet(species, onDismiss = { adding = false }, onSave = {
            repo.addCatch(it.speciesId, it.input, it.gear, it.notes)
            adding = false
        })
    }
    editing?.let { c ->
        CatchFormSheet(species, initial = c, onDismiss = { editing = null }, onSave = {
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

/** Catches and fish this week (from Monday) or all time, with the top species. */
@Composable
private fun Summary(repo: LogRepository, species: SpeciesRepository?) {
    var period by rememberSaveable { mutableIntStateOf(0) }   // 0 = this week, 1 = all time
    val weekStart = remember { LogSummary.weekStart() }
    val since = if (period == 0) weekStart else 0L
    val totals by remember(since) { repo.totals(since) }.collectAsState(initial = emptyList())

    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Segmented(listOf("This week", "All time"), period, { period = it })
            Row(Modifier.fillMaxWidth()) {
                Stat(totals.sumOf { it.catches }, "Catches", Modifier.weight(1f))
                Stat(totals.sumOf { it.fish }, "Fish", Modifier.weight(1f))
            }
            val top = totals.maxByOrNull { it.fish }
            Text(
                if (top == null) "No catches in this period"
                else "Top: ${speciesName(species, top.speciesId)} · ${top.fish} fish" +
                    (top.weightKg?.let { " · ${formatKg(it)} kg" } ?: ""),
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Stat(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("$value", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
private fun DayHeader(day: LocalDate) {
    Text(dayLabel(day), Modifier.padding(top = 8.dp, start = 4.dp), style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun CatchCard(c: CatchLog, species: SpeciesRepository?, zoneName: String?, onEdit: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(onEdit, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FishCircle()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(speciesName(species, c.speciesId), style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Pill("${c.quantity} fish")
                    Spacer(Modifier.width(8.dp))
                    Text(time(c.createdAt), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                val details = listOfNotNull(c.weightKg?.let { "${formatKg(it)} kg" }, Gear.byCode(c.gear)?.label)
                if (details.isNotEmpty()) {
                    Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                if (c.notes.isNotBlank()) {
                    Text(c.notes, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (c.zoneId != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Logged inside: ${zoneName ?: "a restricted zone"}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menu = false; onEdit() })
                    // Always asks first (the confirm dialog in CatchesTab).
                    DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

@Composable
private fun IdentificationsTab(repo: LogRepository, species: SpeciesRepository?) {
    val records by repo.identifications.collectAsState(initial = emptyList())
    var deleting by remember { mutableStateOf<IdentificationRecord?>(null) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = 96.dp)) {
        item {
            Text("Every photo you identify is saved here, also \"Not sure\" results.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (records.isEmpty()) item { EmptyState("No identifications yet. Use the Identify tab.") }
        items(records, key = { it.id }) { r -> IdentificationCard(r, species, onDelete = { deleting = r }) }
    }

    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            icon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Delete this identification?") },
            text = { Text("${identificationName(r, species)}, ${date(r.createdAt)}. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = { repo.deleteIdentification(r.id); deleting = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

// Shown by stable species id; a label without a species.json entry is shown by its name.
private fun identificationName(r: IdentificationRecord, species: SpeciesRepository?) =
    if (r.confident) r.speciesId?.let { speciesName(species, it) } ?: r.label else "Best guess: ${r.label}"

@Composable
private fun IdentificationCard(r: IdentificationRecord, species: SpeciesRepository?, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            FishCircle()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(identificationName(r, species), style = MaterialTheme.typography.titleMedium,
                    color = if (r.confident) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Amber "Not sure", the same as the card on the Identify tab.
                    if (!r.confident) {
                        Pill("Not sure", NotSureContainer, OnNotSure)
                        Spacer(Modifier.width(6.dp))
                    }
                    Pill("%.0f%%".format(r.confidence * 100))
                    Spacer(Modifier.width(8.dp))
                    Text(date(r.createdAt), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (r.latitude != null) {
                    Text("Location saved", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    // Always asks first (the confirm dialog in IdentificationsTab).
                    DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}

/** Fish icon in a soft circle, the leading picture of every log card. */
@Composable
private fun FishCircle() {
    Surface(Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.primary) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_fish), contentDescription = null, Modifier.size(24.dp))
        }
    }
}

@Composable
private fun Pill(text: String, container: Color = MaterialTheme.colorScheme.tertiaryContainer,
                 content: Color = MaterialTheme.colorScheme.onTertiaryContainer) {
    Surface(color = container, contentColor = content, shape = RoundedCornerShape(50)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

@Composable
private fun EmptyState(text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(Modifier.size(72.dp), shape = CircleShape, color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary) {
            Box(contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.ic_fish), contentDescription = null, Modifier.size(40.dp))
            }
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a", Locale.getDefault())
private val timeFormat = DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault())
private val dayFormat = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault())

private fun date(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(dateFormat)

private fun time(epochMs: Long) = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(timeFormat)

private fun day(epochMs: Long): LocalDate = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()

/** "Today", "Yesterday", or e.g. "Oct 19, 2026". */
private fun dayLabel(d: LocalDate, today: LocalDate = LocalDate.now()) = when (d) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(dayFormat)
}
