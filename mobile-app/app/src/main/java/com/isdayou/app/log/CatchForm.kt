package com.isdayou.app.log

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ui.ConservationCard
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.SheetInsets
import com.isdayou.app.ui.theme.TouchTarget
import java.util.Locale

/** What the catch form hands back when the fisher taps Save. */
data class CatchFormResult(val speciesId: Int, val input: CatchInput, val gear: Gear?, val notes: String)

/**
 * Add or edit a catch, in a bottom sheet. [initial] is the catch being edited (null = new catch);
 * [initialSpeciesId] pre-fills the species for a new catch (from the Identify result). Every field stays editable.
 * Saves the same fields as before: species, number of fish, and the optional weight, gear and notes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CatchFormSheet(
    species: SpeciesRepository?,
    initial: CatchLog? = null,
    initialSpeciesId: Int? = null,
    onDismiss: () -> Unit,
    onSave: (CatchFormResult) -> Unit,
) {
    var speciesId by rememberSaveable { mutableStateOf(initial?.speciesId ?: initialSpeciesId) }
    var quantityText by rememberSaveable { mutableStateOf(initial?.quantity?.toString() ?: "1") }
    var weightText by rememberSaveable { mutableStateOf(initial?.weightKg?.let(::formatKg) ?: "") }
    var gearCode by rememberSaveable { mutableStateOf(initial?.gear) }
    var notes by rememberSaveable { mutableStateOf(initial?.notes ?: "") }
    var showErrors by remember { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(speciesId == null) }
    var query by rememberSaveable { mutableStateOf("") }
    var gearMenu by remember { mutableStateOf(false) }
    // Optional fields start open when editing a catch that already has them.
    var more by rememberSaveable {
        mutableStateOf(initial != null && (initial.weightKg != null || initial.gear != null || initial.notes.isNotBlank()))
    }

    val input = CatchInput.check(quantityText, weightText)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = { SheetInsets },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (initial == null) "Log a catch" else "Edit catch", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary)

            SectionLabel("Species")
            val chosen = speciesId
            when {
                species == null -> Text("Species list could not be loaded.", color = MaterialTheme.colorScheme.error)
                chosen != null && !picking -> Card(
                    Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                ) {
                    Row(Modifier.padding(start = 16.dp, end = 4.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(speciesName(species, chosen), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { picking = true; query = "" }, Modifier.heightIn(min = TouchTarget)) { Text("Change") }
                    }
                }
                else -> SpeciesPicker(species, query, { query = it }, onPick = { speciesId = it; picking = false })
            }
            if (showErrors && speciesId == null) Text("Choose a species", color = MaterialTheme.colorScheme.error)

            SectionLabel("Number of fish")
            QuantityStepper(quantityText, { quantityText = it }, isError = showErrors && input.quantityError != null)
            input.quantityError?.takeIf { showErrors }?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            // Weight, gear and notes are optional, so they stay folded away unless the fisher wants them.
            TextButton(onClick = { more = !more }, Modifier.heightIn(min = TouchTarget)) {
                Text("More details (optional)")
                Spacer(Modifier.width(4.dp))
                Icon(if (more) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, contentDescription = null)
            }
            if (more) {
                OutlinedTextField(
                    weightText, { weightText = it }, Modifier.fillMaxWidth(),
                    label = { Text("Total weight in kg") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = showErrors && input.weightError != null,
                    supportingText = input.weightError?.takeIf { showErrors }?.let { { Text(it) } },
                )
                Box {
                    OutlinedButton(onClick = { gearMenu = true }, Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
                        Text("Gear: ${Gear.byCode(gearCode)?.label ?: "Not given"}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = gearMenu, onDismissRequest = { gearMenu = false }) {
                        DropdownMenuItem(text = { Text("Not given") }, onClick = { gearCode = null; gearMenu = false })
                        Gear.entries.forEach { g ->
                            DropdownMenuItem(text = { Text(g.label) }, onClick = { gearCode = g.code; gearMenu = false })
                        }
                    }
                }
                OutlinedTextField(
                    notes, { notes = it }, Modifier.fillMaxWidth(),
                    label = { Text("Notes") }, minLines = 2,
                )
            }
            // Shown inline, because a weight error is hidden while the details are folded.
            if (showErrors && !more) input.weightError?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            // Threatened species: a warning only, saving is not blocked.
            speciesId?.let { species?.byIndex(it) }?.let { ConservationCard(it) }

            Button(onClick = {
                val id = speciesId
                if (id != null && input.isValid) onSave(CatchFormResult(id, input, Gear.byCode(gearCode), notes))
                else showErrors = true
            }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("Save", style = MaterialTheme.typography.titleMedium) }
            TextButton(onClick = onDismiss, Modifier.fillMaxWidth().heightIn(min = TouchTarget)) { Text("Cancel") }
        }
    }
}

/** Search box and the matching species (common name or local name, like the Library search). */
@Composable
private fun SpeciesPicker(species: SpeciesRepository, query: String, onQuery: (String) -> Unit, onPick: (Int) -> Unit) {
    val shown = species.all.filter { SpeciesSearch.matches(it, query) }.sortedBy { it.commonName.lowercase() }
    TextField(
        query, onQuery, Modifier.fillMaxWidth(),
        placeholder = { Text("Search fish", maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else {
            { IconButton(onClick = { onQuery("") }) { Icon(Icons.Filled.Clear, contentDescription = "Clear search") } }
        },
        singleLine = true,
        shape = RoundedCornerShape(50),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
    if (shown.isEmpty()) Text("No species matches \"$query\".")
    // Its own scroll area, so the Save button below stays close.
    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
        shown.forEach { s ->
            Column(Modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable { onPick(s.index) }.padding(vertical = 8.dp)) {
                Text(s.commonName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                if (s.localNames.isNotEmpty()) {
                    Text(s.localNames.joinToString(), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/** Big − number + control. The number can also be typed, for a large catch. */
@Composable
private fun QuantityStepper(text: String, onChange: (String) -> Unit, isError: Boolean) {
    val n = text.trim().toIntOrNull()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = { onChange(((n ?: 1) - 1).coerceAtLeast(1).toString()) }, Modifier.size(56.dp),
            enabled = (n ?: 1) > 1) {
            Text("−", fontSize = 28.sp)   // no "Remove" icon in icons-core
        }
        Spacer(Modifier.width(16.dp))
        OutlinedTextField(
            text, { new -> onChange(new.filter(Char::isDigit).take(5)) }, Modifier.width(120.dp),
            singleLine = true, isError = isError,
            textStyle = MaterialTheme.typography.headlineMedium.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            shape = RoundedCornerShape(16.dp),
        )
        Spacer(Modifier.width(16.dp))
        FilledTonalIconButton(onClick = { onChange(((n ?: 0) + 1).toString()) }, Modifier.size(56.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "One more fish")
        }
    }
}

/** Name to show for a stable species id. */
fun speciesName(species: SpeciesRepository?, speciesId: Int?): String = when (speciesId) {
    null -> "Unknown species"
    else -> species?.byIndex(speciesId)?.commonName ?: "Species #$speciesId"
}

fun formatKg(kg: Number): String = String.format(Locale.US, "%.2f", kg.toDouble()).trimEnd('0').trimEnd('.')
