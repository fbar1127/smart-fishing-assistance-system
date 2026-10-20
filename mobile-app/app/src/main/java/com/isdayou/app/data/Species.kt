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
    // Set by admins in the web portal (species_conservation.sql). Every species starts as "not_set"; a missing
    // field in species.json means not_set too. Only the synced value from Supabase can change it.
    val conservationStatus: String = Conservation.NOT_SET,
    val conservationNote: String = "",
    val conservationSource: String = "",
) {
    /** "Vulnerable", "Endangered" or "Critically endangered"; null for not_set (or a value this app does not know). */
    val conservationLabel: String? get() = Conservation.label(conservationStatus)

    val isThreatened: Boolean get() = conservationLabel != null
}

object Conservation {
    const val NOT_SET = "not_set"

    /** Shown when the admin left the note empty. */
    const val DEFAULT_NOTE = "This species is listed as threatened. Check BFAR or your LGU rules before keeping it."

    fun label(status: String): String? = when (status.trim()) {
        "vulnerable" -> "Vulnerable"
        "endangered" -> "Endangered"
        "critically_endangered" -> "Critically endangered"
        else -> null
    }
}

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

    /**
     * The same species with the conservation status downloaded from Supabase (cached in Room), matched by stable id.
     * Only the conservation fields are taken; species without a synced row keep the species.json values.
     */
    fun withConservation(synced: List<Species>): SpeciesRepository {
        if (synced.isEmpty()) return this
        val byId = synced.associateBy { it.index }
        return SpeciesRepository(all.map { s ->
            byId[s.index]?.let {
                s.copy(conservationStatus = it.conservationStatus, conservationNote = it.conservationNote,
                    conservationSource = it.conservationSource)
            } ?: s
        })
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): List<Species> = json.decodeFromString(text)

        private fun key(name: String) = name.trim().lowercase()
    }
}
