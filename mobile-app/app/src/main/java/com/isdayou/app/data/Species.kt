package com.isdayou.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * One entry of assets/species.json (the offline species library, BR03).
 * [index] is the STABLE species id: it equals `species.id` in Supabase and is what logs and advisories store.
 * Laguna species keep ids 0–30 (0 = Bangus … 30 = Tilapia); the 14 Cebu species get ids 31–44.
 * It is NOT the model output position: labels.txt is alphabetical, so a prediction is matched to a species
 * by name with [SpeciesRepository.byName] (CLAUDE.md rule 4).
 */
@Serializable
data class Species(
    val index: Int,
    val commonName: String,
    val scientificName: String = "",
    val localNames: List<String> = emptyList(),
    val description: String = "",
    val habitat: String = "",
    val averageSize: String = "",
    val advisoryType: String = "none",   // "none" or "invasive" (Knifefish, Janitor Fish)
    val advisoryText: String = "",
    val source: String = "",
)

class SpeciesRepository(entries: List<Species>) {
    constructor(context: Context) : this(parse(context.assets.open("species.json").bufferedReader().readText()))

    val all: List<Species> = entries.sortedBy { it.index }

    private val byKey: Map<String, Species> = all.associateBy { key(it.commonName) }

    /** Species by its stable id (species.json `index` = Supabase `species.id`). */
    fun byIndex(index: Int): Species? = all.firstOrNull { it.index == index }

    /** Species for a labels.txt line (trimmed, case-insensitive). Null if species.json has no entry yet. */
    fun byName(label: String): Species? = byKey[key(label)]

    /** Labels the model can predict that have no species.json entry (shown as "Details coming soon"). */
    fun missingLabels(labels: List<String>): List<String> = labels.filter { byName(it) == null }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): List<Species> = json.decodeFromString(text)

        private fun key(name: String) = name.trim().lowercase()
    }
}
