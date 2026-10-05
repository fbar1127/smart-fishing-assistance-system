package com.isdayou.app.log

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ml.Prediction
import com.isdayou.app.ui.theme.TealText
import com.isdayou.app.ui.theme.TouchTarget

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

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button(onClick = { open = true }, Modifier.fillMaxWidth().heightIn(min = TouchTarget)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(if (saved == 0) "Log this catch" else "Log another catch")
        }
        if (saved > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = TealText, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Saved to your Log tab.", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
            }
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
