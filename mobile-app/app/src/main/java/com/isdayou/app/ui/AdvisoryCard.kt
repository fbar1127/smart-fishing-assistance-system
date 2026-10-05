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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.isdayou.app.sync.Advisory
import com.isdayou.app.ui.theme.Badge
import com.isdayou.app.sync.ReferenceDatabase
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Advisories that admins manage in the web portal (Step 8c), shown in Identify, Library and Map (Step 9).
 * They come from Room (downloaded by the Step 5a sync), so they work offline with whatever was downloaded last.
 */
object Advisories {
    /** Advisories about one species. [speciesId] is the stable species id (species.json `index`), found by name. */
    fun forSpecies(all: List<Advisory>, speciesId: Int) = all.filter { it.speciesId == speciesId }

    /** Advisories about one zone; shown when the point-in-polygon check puts the fisher inside it. */
    fun forZone(all: List<Advisory>, zoneId: String) = all.filter { it.zoneId == zoneId }

    /** Advisories about no zone and no species: for everyone on the lake. */
    fun general(all: List<Advisory>) = all.filter { it.zoneId == null && it.speciesId == null }

    /** "closed_season" → "Closed season". Unknown types are shown the same way. */
    fun typeLabel(type: String) = type.replace('_', ' ').trim().replaceFirstChar { it.uppercase() }.ifBlank { "General" }

    /** The validity line, e.g. "Valid Sep 1, 2026 – Oct 31, 2026". */
    fun validText(from: String?, to: String?): String = when {
        from != null && to != null -> "Valid ${date(from)} – ${date(to)}"
        from != null -> "Valid from ${date(from)}"
        to != null -> "Valid until ${date(to)}"
        else -> "Valid until further notice"
    }

    private fun date(text: String) = runCatching {
        LocalDate.parse(text).format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.getDefault()))
    }.getOrDefault(text)
}

/** Advisories in effect today, from Room. Updates by itself when the sync saves new rows. */
@Composable
fun advisoriesInEffect(): List<Advisory> {
    val context = LocalContext.current
    val today = LocalDate.now().toString()   // yyyy-MM-dd, the same format as validFrom/validTo
    val flow = remember(today) { ReferenceDatabase.get(context).reference().observeAdvisoriesInEffect(today) }
    val list by flow.collectAsState(initial = emptyList())
    return list
}

/** One advisory: title, type, message, valid dates and authority. Text wraps, so it stays readable on a small phone. */
@Composable
fun AdvisoryCard(a: Advisory, modifier: Modifier = Modifier) {
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Badge(Advisories.typeLabel(a.advisoryType))
            Text(a.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (a.body.isNotBlank()) Text(a.body, style = MaterialTheme.typography.bodyMedium)
            Text(Advisories.validText(a.validFrom, a.validTo), style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold)
            if (a.authority.isNotBlank()) Text("Issued by: ${a.authority}", style = MaterialTheme.typography.bodySmall)
        }
    }
}
