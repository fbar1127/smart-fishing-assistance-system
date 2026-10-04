package com.isdayou.app.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ml.Prediction

/**
 * "Log this catch" under the Identify result. Opens the catch form with the identified species filled in
 * (by name → stable species id); for "Not sure" the fisher picks the species. The catch is linked to
 * [identificationId], the record [LogRepository.saveIdentification] returned.
 */
@Composable
fun LogThisCatchButton(prediction: Prediction, identificationId: String?, species: SpeciesRepository?) {
    val context = LocalContext.current
    var open by remember(identificationId) { mutableStateOf(false) }
    var saved by remember(identificationId) { mutableIntStateOf(0) }
    val identified = prediction.primary?.let { species?.byName(it.label)?.index }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(onClick = { open = true }) { Text(if (saved == 0) "Log this catch" else "Log another catch") }
        if (saved > 0) {
            Text("Saved to your Log tab.", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (open) {
        CatchFormDialog(
            species = species,
            initialSpeciesId = identified,
            onDismiss = { open = false },
            onSave = {
                LogRepository.get(context).addCatch(it.speciesId, it.input, it.gear, it.notes, identificationId)
                saved++
                open = false
            },
        )
    }
}
