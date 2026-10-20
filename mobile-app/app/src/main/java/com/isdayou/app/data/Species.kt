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

/**
 * [labelNames] maps a species id to the name labels.txt is matched against. Empty = each species' own commonName.
 * [withSynced] passes the species.json names, so a name changed in the portal never breaks the label mapping.
 */
class SpeciesRepository(entries: List<Species>, private val labelNames: Map<Int, String> = emptyMap()) {
    constructor(context: Context) : this(parse(context.assets.open("species.json").bufferedReader().readText()))

    val all: List<Species> = entries.sortedBy { it.index }

    private val byKey: Map<String, Species> = all.associateBy { key(labelNames[it.index] ?: it.commonName) }

    /** Species by its stable id (species.json `index` = Supabase `species.id`). */
    fun byIndex(index: Int): Species? = all.firstOrNull { it.index == index }

    /** Species for a labels.txt line (trimmed, case-insensitive). Null if species.json has no entry yet. */
    fun byName(label: String): Species? = byKey[key(label)]

    /** Labels the model can predict that have no species.json entry (shown as "Details coming soon"). */
    fun missingLabels(labels: List<String>): List<String> = labels.filter { byName(it) == null }

    /**
     * species.json with the admins' edits downloaded from Supabase (cached in Room) on top, matched by stable id.
     * Every non-empty synced field replaces the bundled one; an empty field keeps species.json, so a fresh install
     * with no sync still works offline. Species without a synced row stay as in species.json, and synced ids that
     * species.json does not have are ignored. Labels are still matched by the species.json names.
     */
    fun withSynced(synced: List<Species>): SpeciesRepository {
        if (synced.isEmpty()) return this
        val byId = synced.associateBy { it.index }
        return SpeciesRepository(all.map { s -> byId[s.index]?.let { s.overlaidWith(it) } ?: s },
            labelNames = all.associate { it.index to (labelNames[it.index] ?: it.commonName) })
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): List<Species> = json.decodeFromString(text)

        private fun key(name: String) = name.trim().lowercase()

        private fun pick(synced: String, bundled: String) = synced.takeIf { it.isNotBlank() } ?: bundled

        private fun Species.overlaidWith(r: Species) = copy(
            commonName = pick(r.commonName, commonName),
            scientificName = pick(r.scientificName, scientificName),
            localNames = r.localNames.filter { it.isNotBlank() }.ifEmpty { localNames },
            description = pick(r.description, description),
            habitat = pick(r.habitat, habitat),
            averageSize = pick(r.averageSize, averageSize),
            advisoryType = pick(r.advisoryType, advisoryType),
            advisoryText = pick(r.advisoryText, advisoryText),
            source = pick(r.source, source),
            conservationStatus = pick(r.conservationStatus, conservationStatus),
            conservationNote = pick(r.conservationNote, conservationNote),
            conservationSource = pick(r.conservationSource, conservationSource),
        )
    }
}
