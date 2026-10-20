package com.isdayou.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isdayou.app.data.Conservation
import com.isdayou.app.data.Species
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.ui.theme.OnThreat
import com.isdayou.app.ui.theme.ThreatContainer
import com.isdayou.app.ui.theme.ThreatOrange
import com.isdayou.app.ui.theme.White

/**
 * Orange warning for a threatened species: the status, the admin's note (or a default) and the source.
 * Shown in the Library sheet, under the Identify result and in the catch form. Shows nothing for not_set species.
 */
@Composable
fun ConservationCard(s: Species, modifier: Modifier = Modifier) {
    val label = s.conservationLabel ?: return
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = ThreatContainer, contentColor = OnThreat),
        border = BorderStroke(1.dp, ThreatOrange.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Badge(label, container = ThreatOrange, content = White)
            Text(s.conservationNote.ifBlank { Conservation.DEFAULT_NOTE }, style = MaterialTheme.typography.bodyMedium)
            if (s.conservationSource.isNotBlank()) {
                Text("Source: ${s.conservationSource}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
