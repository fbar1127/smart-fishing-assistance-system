package com.isdayou.app.log

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.isdayou.app.data.SpeciesRepository
import com.isdayou.app.ml.Prediction
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/*
 * The fisher's own logs (Step 4). They stay on the phone; Step 5b uploads them only if the user turned sharing on
 * (MLR-016). Column names are the Supabase column names (backend/supabase/schema.sql), so the upload is a direct
 * mapping. Only these differ:
 *   - createdAt is epoch milliseconds here; the upload sends it as an ISO-8601 timestamp (timestamptz).
 *   - device_id is not stored per row; the upload adds the install id from [InstallId].
 *   - uploaded and uploaded_at are phone-only sync state (Step 5b):
 *       uploaded = false     → this version still has to be sent (new, edited, or location added later);
 *       uploaded_at = null   → the server has never received this row (so deleting it needs no server delete).
 */

/** A new random id. Made on the phone, so a re-upload updates the same Supabase row instead of adding a copy. */
fun newLogId(): String = UUID.randomUUID().toString()

/** One finished identification, saved automatically (confident or "Not sure"). Supabase table `identifications`. */
@Entity(tableName = "identifications", indices = [Index("created_at")])
data class IdentificationRecord(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Stable species id (species.json `index`), found by name. Null when "Not sure" or the label has no species entry. */
    @ColumnInfo(name = "species_id") val speciesId: Int?,
    /** The model's best guess label (also when "Not sure"). A name, never the model output index. */
    val label: String,
    /** Probability of the best guess. */
    val confidence: Float,
    /** JSON list of the best guesses, see [Top3Entry]. */
    val top3: String,
    val confident: Boolean,
    val latitude: Double? = null,
    val longitude: Double? = null,
    @ColumnInfo(name = "model_version") val modelName: String,
    val uploaded: Boolean = false,
    /** When the server last accepted this row (epoch ms); null = never uploaded. */
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long? = null,
)

/** One catch entered by the fisher. Supabase table `catch_logs`. */
@Entity(tableName = "catch_logs", indices = [Index("caught_at")])
data class CatchLog(
    @PrimaryKey val id: String,
    /** When the catch was logged. Supabase calls this column caught_at. */
    @ColumnInfo(name = "caught_at") val createdAt: Long,
    /** Stable species id (species.json `index`). The form always sets it; nullable only to mirror Supabase. */
    @ColumnInfo(name = "species_id") val speciesId: Int?,
    val quantity: Int,                                      // >= 1, checked by CatchInput
    @ColumnInfo(name = "weight_kg") val weightKg: Float? = null,
    /** One of [Gear] codes, or null when not given. */
    val gear: String? = null,
    val notes: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** The active zone the fisher was inside when the catch was logged (offline point-in-polygon check). */
    @ColumnInfo(name = "zone_id") val zoneId: String? = null,
    /** The identification this catch came from ("Log this catch" on the Identify result). */
    @ColumnInfo(name = "identification_id") val identificationId: String? = null,
    val uploaded: Boolean = false,
    /** When the server last accepted this row (epoch ms); null = never uploaded. */
    @ColumnInfo(name = "uploaded_at") val uploadedAt: Long? = null,
)

/**
 * A log deleted on the phone that the server still has (Step 5b). The upload deletes it on the server, then
 * removes this row. [tableName] is one of [IDENTIFICATIONS] or [CATCH_LOGS]; it only picks a fixed server function.
 */
@Entity(tableName = "pending_deletes")
data class PendingDelete(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "table_name") val tableName: String,
) {
    companion object {
        const val IDENTIFICATIONS = "identifications"
        const val CATCH_LOGS = "catch_logs"
    }
}

/** Fishing gear choices. [code] is stored (and uploaded); [label] is shown. */
enum class Gear(val code: String, val label: String) {
    HOOK_AND_LINE("hook_and_line", "Hook and line"),
    GILL_NET("gill_net", "Gill net"),
    FISH_TRAP("fish_trap", "Fish trap"),
    CAST_NET("cast_net", "Cast net"),
    SPEAR("spear", "Spear"),
    OTHER("other", "Other");

    companion object {
        fun byCode(code: String?): Gear? = entries.firstOrNull { it.code == code }
    }
}

/**
 * One entry of `top3`. [index] is the stable species id (null if the label has no species.json entry), never the
 * model output index (CLAUDE.md rule 4). [p] is the probability.
 */
@Serializable
data class Top3Entry(
    val index: Int?,
    val label: String,
    @SerialName("p") val probability: Float,
)

/** Builds the record saved for a finished identification. Pure, so it can be unit-tested. */
object IdentificationRecords {
    private val json = Json { encodeDefaults = true }

    fun from(
        p: Prediction,
        species: SpeciesRepository?,
        modelName: String,
        now: Long = System.currentTimeMillis(),
        id: String = newLogId(),
    ): IdentificationRecord {
        // The best guesses the result screen shows: top, then the alternatives (>= 0.10), at most 3 in total.
        val top3 = (listOf(p.top) + p.alternatives).take(3)
            .map { Top3Entry(species?.byName(it.label)?.index, it.label, it.probability) }
        return IdentificationRecord(
            id = id,
            createdAt = now,
            speciesId = p.primary?.let { species?.byName(it.label)?.index },   // null for "Not sure"
            label = p.top.label,
            confidence = p.top.probability,
            top3 = json.encodeToString(top3),
            confident = p.isConfident,
            modelName = modelName,
        )
    }
}
