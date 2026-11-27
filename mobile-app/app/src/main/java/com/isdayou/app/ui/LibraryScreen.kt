package com.isdayou.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.Species
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.sync.Advisory
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.SheetInsets
import com.isdayou.app.ui.theme.Space
import com.isdayou.app.ui.theme.ThreatOrange
import com.isdayou.app.ui.theme.TouchTarget

/** Library filters. Laguna = species ids 0–30, Cebu = 31–44 (species.json `index`), Invasive = its advisory type. */
private enum class LibraryFilter(val label: String, val matches: (Species) -> Boolean) {
    ALL("All", { true }),
    LAGUNA("Freshwater (Laguna)", { it.index in 0..30 }),
    CEBU("Marine (Cebu)", { it.index in 31..44 }),
    INVASIVE("Invasive", { it.advisoryType == "invasive" }),
    THREATENED("Threatened", { it.isThreatened }),   // any conservation status other than not_set
}

/** Offline species library (BR03). Reads assets/species.json and the advisories cached in Room; no internet needed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(species: Result<SpeciesRepository>) {
    val repo = species.getOrElse {
        Text("Could not load species.json: ${it.message}", Modifier.padding(Space.screen),
            color = MaterialTheme.colorScheme.error)
        return
    }
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LibraryFilter.ALL) }
    var openId by rememberSaveable { mutableStateOf<Int?>(null) }   // stable species id shown in the sheet
    val advisories = advisoriesInEffect()
    val shown = repo.all.filter { s ->
        filter.matches(s) &&
            (query.isBlank() || s.commonName.contains(query, true) || s.localNames.any { it.contains(query, true) })
    }
    val listState = rememberLazyListState()   // kept while the sheet is open, so the list stays where it was

    Column(Modifier.padding(top = Space.screen), verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        ScreenTitle("Species library", modifier = Modifier.padding(horizontal = Space.screen))
        SearchBar(query, { query = it }, Modifier.padding(horizontal = Space.screen))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = Space.screen)) {
            items(LibraryFilter.entries) { f ->
                FilterChip(
                    selected = filter == f, onClick = { filter = f },
                    label = { Text(f.label, maxLines = 1) },
                    modifier = Modifier.heightIn(min = TouchTarget),
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        Text("${shown.size} species", Modifier.padding(horizontal = Space.screen),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(start = Space.screen, end = Space.screen, bottom = Space.screen),
        ) {
            if (shown.isEmpty()) {
                item { Text("No fish match your search.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            items(shown, key = { it.index }) { s ->
                // s.index = stable species id, also for the admin advisories
                SpeciesRow(s, hasAdvisories = Advisories.forSpecies(advisories, s.index).isNotEmpty()) { openId = s.index }
            }
        }
    }

    openId?.let { id -> repo.byIndex(id) }?.let { s ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        ModalBottomSheet(onDismissRequest = { openId = null }, sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface, contentWindowInsets = { SheetInsets }) {
            SpeciesDetails(s, Advisories.forSpecies(advisories, s.index))
        }
    }
}

/** Pill-shaped filled search field with a clear button. */
@Composable
private fun SearchBar(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        query, onChange, modifier.fillMaxWidth(),
        placeholder = { Text("Search fish", maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { onChange("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } }
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** One species in the list: letter circle, common and scientific name, badges, chevron. Tap opens the sheet. */
@Composable
private fun SpeciesRow(s: Species, hasAdvisories: Boolean, onClick: () -> Unit) {
    Card(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp).heightIn(min = TouchTarget),
            verticalAlignment = Alignment.CenterVertically) {
            LetterCircle(s.commonName)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(s.commonName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (s.scientificName.isNotBlank()) {
                    Text(s.scientificName, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val threat = s.conservationLabel
                if (s.advisoryType == "invasive" || hasAdvisories || threat != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (s.advisoryType == "invasive") SmallBadge("Invasive")
                        if (threat != null) SmallBadge(threat, container = ThreatOrange)
                        if (hasAdvisories) SmallBadge("Advisory")
                    }
                }
            }
            Icon(Icons.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A round avatar with the first letter of a name, e.g. "T" for Tilapia. */
@Composable
internal fun LetterCircle(name: String) {
    Surface(Modifier.size(44.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
        Box(contentAlignment = Alignment.Center) {
            Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** A small red pill, e.g. "Invasive" (orange for a conservation status). */
@Composable
private fun SmallBadge(text: String, container: Color = MaterialTheme.colorScheme.error) {
    Surface(color = container, contentColor = MaterialTheme.colorScheme.onError, shape = RoundedCornerShape(50)) {
        Text(text, Modifier.padding(horizontal = 8.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** The bottom sheet content. Empty fields are left out instead of showing a blank heading. */
@Composable
private fun SpeciesDetails(s: Species, advisories: List<Advisory>) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.commonName, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
            if (s.scientificName.isNotBlank()) {
                Text(s.scientificName, style = MaterialTheme.typography.bodyLarge, fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (s.localNames.isNotEmpty()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)) {
                            append("Local names: ")
                        }
                        append(s.localNames.joinToString())
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        ConservationCard(s)   // nothing for not_set species
        if (s.advisoryType != "none") {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            )) {
                Column(Modifier.padding(Space.card), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Badge("Advisory: ${s.advisoryType.replaceFirstChar { it.uppercase() }} species")
                    if (s.advisoryText.isNotBlank()) Text(s.advisoryText)
                }
            }
        }
        advisories.forEach { AdvisoryCard(it) }
        Section("Description", s.description)
        Section("Habitat", s.habitat)
        Section("Average size", s.averageSize)
        Section("Source", s.source, small = true)
    }
}

@Composable
private fun Section(title: String, text: String, small: Boolean = false) {
    if (text.isBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(title)
        Text(text, style = if (small) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyLarge,
            color = if (small) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}
