package com.isdayou.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.IsdaCard
import com.isdayou.app.ui.theme.ScreenTitle
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.Space

/** Offline species library (BR03). Reads assets/species.json and the advisories cached in Room; no internet needed. */
@Composable
fun LibraryScreen(species: Result<SpeciesRepository>) {
    val repo = species.getOrElse {
        Text("Could not load species.json: ${it.message}", Modifier.padding(Space.screen),
            color = MaterialTheme.colorScheme.error)
        return
    }
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Int?>(null) }
    val advisories = advisoriesInEffect()
    val shown = repo.all.filter { s ->
        query.isBlank() || s.commonName.contains(query, true) || s.localNames.any { it.contains(query, true) }
    }
    Column(Modifier.padding(horizontal = Space.screen).padding(top = Space.screen),
        verticalArrangement = Arrangement.spacedBy(Space.gap)) {
        ScreenTitle("Species library (${repo.all.size})")
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("Search name or local name") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            ),
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = Space.screen)) {
            items(shown, key = { it.index }) { s ->
                val forSpecies = Advisories.forSpecies(advisories, s.index)   // s.index = stable species id
                val open = expanded == s.index
                IsdaCard(onClick = { expanded = if (open) null else s.index }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(s.commonName, style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary)
                            if (s.localNames.isNotEmpty()) {
                                Text(s.localNames.joinToString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Icon(if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (open) "Hide details" else "Show details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (s.advisoryType != "none") Badge("Advisory: ${s.advisoryType}")
                    if (forSpecies.isNotEmpty() && !open) {
                        Text("${forSpecies.size} current ${if (forSpecies.size == 1) "advisory" else "advisories"} — tap to read",
                            color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                    }
                    if (open) {
                        if (s.scientificName.isNotBlank()) {
                            Text(s.scientificName, fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (s.description.isNotBlank()) Text(s.description)
                        if (s.habitat.isNotBlank()) { SectionLabel("Habitat"); Text(s.habitat) }
                        if (s.averageSize.isNotBlank()) { SectionLabel("Average size"); Text(s.averageSize) }
                        if (s.advisoryText.isNotBlank()) {
                            Text(s.advisoryText, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
                        }
                        forSpecies.forEach { AdvisoryCard(it) }
                    }
                }
            }
        }
    }
}
