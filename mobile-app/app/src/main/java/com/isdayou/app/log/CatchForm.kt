package com.isdayou.app.log

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.Species
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ui.theme.SectionLabel
import com.isdayou.app.ui.theme.TouchTarget
import java.util.Locale

/** What the catch form hands back when the fisher taps Save. */
data class CatchFormResult(val speciesId: Int, val input: CatchInput, val gear: Gear?, val notes: String)

/**
 * Add or edit a catch. [initial] is the catch being edited (null = new catch);
 * [initialSpeciesId] pre-fills the species for a new catch (from the Identify result). Every field stays editable.
 */
@Composable
fun CatchFormDialog(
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
    var picking by remember { mutableStateOf(false) }
    var gearMenu by remember { mutableStateOf(false) }

    val input = CatchInput.check(quantityText, weightText)
    val speciesName = speciesId?.let { speciesName(species, it) }

    if (picking && species != null) {
        SpeciesPickerDialog(species, onDismiss = { picking = false }, onPick = { speciesId = it.index; picking = false })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Log a catch" else "Edit catch") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Species")
                if (species == null) {
                    Text("Species list could not be loaded.", color = MaterialTheme.colorScheme.error)
                } else {
                    OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
                        Text(speciesName ?: "Choose species")
                    }
                }
                if (showErrors && speciesId == null) Text("Choose a species", color = MaterialTheme.colorScheme.error)

                OutlinedTextField(
                    quantityText, { quantityText = it }, Modifier.fillMaxWidth(),
                    label = { Text("Number of fish") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = showErrors && input.quantityError != null,
                    supportingText = input.quantityError?.takeIf { showErrors }?.let { { Text(it) } },
                )
                OutlinedTextField(
                    weightText, { weightText = it }, Modifier.fillMaxWidth(),
                    label = { Text("Total weight in kg (optional)") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    isError = showErrors && input.weightError != null,
                    supportingText = input.weightError?.takeIf { showErrors }?.let { { Text(it) } },
                )

                SectionLabel("Gear (optional)")
                Box {
                    OutlinedButton(onClick = { gearMenu = true }, Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
                        Text(Gear.byCode(gearCode)?.label ?: "Not given")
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
                    label = { Text("Notes (optional)") }, minLines = 2,
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val id = speciesId
                if (id != null && input.isValid) onSave(CatchFormResult(id, input, Gear.byCode(gearCode), notes))
                else showErrors = true
            }, Modifier.heightIn(min = TouchTarget)) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** All 45 species by common name, with local names; search matches either. */
@Composable
private fun SpeciesPickerDialog(species: SpeciesRepository, onDismiss: () -> Unit, onPick: (Species) -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = species.all.filter { SpeciesSearch.matches(it, query) }.sortedBy { it.commonName.lowercase() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose species") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                    label = { Text("Search name or local name") }, singleLine = true)
                if (shown.isEmpty()) Text("No species matches \"$query\".")
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.index }) { s ->
                        Column(Modifier.fillMaxWidth().heightIn(min = TouchTarget).clickable { onPick(s) }.padding(vertical = 8.dp)) {
                            Text(s.commonName, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            if (s.localNames.isNotEmpty()) {
                                Text(s.localNames.joinToString(), style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Name to show for a stable species id. */
fun speciesName(species: SpeciesRepository?, speciesId: Int?): String = when (speciesId) {
    null -> "Unknown species"
    else -> species?.byIndex(speciesId)?.commonName ?: "Species #$speciesId"
}

fun formatKg(kg: Number): String = String.format(Locale.US, "%.2f", kg.toDouble()).trimEnd('0').trimEnd('.')
