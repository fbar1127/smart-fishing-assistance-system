package com.isdayou.app.sync

import com.isdayou.app.geo.Zone
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Turns Supabase REST rows (snake_case JSON, see backend/supabase/schema.sql) into the rows we cache in Room.
 * No Android code here, so it is covered by plain unit tests.
 */
object SupabaseRows {

    /**
     * `<base>/rest/v1/<table>?select=*&order=updated_at.asc&updated_at=gt.<since>`.
     * Sorted oldest first, so the last row's updated_at is where the next sync starts.
     * The timestamp contains "+00:00"; the URL builder encodes "+" as %2B so the server does not read it as a space.
     */
    fun url(baseUrl: String, table: String, since: String?): HttpUrl =
        "${baseUrl.trimEnd('/')}/rest/v1/$table".toHttpUrl().newBuilder()
            .addQueryParameter("select", "*")
            .addQueryParameter("order", "updated_at.asc")
            .apply { if (!since.isNullOrBlank()) addQueryParameter("updated_at", "gt.$since") }
            .build()

    /** The value to remember as "last sync" for a table: the newest server timestamp we received. */
    fun lastUpdatedAt(rows: JsonArray): String? = rows.lastOrNull()?.jsonObject?.text("updated_at")

    /** A row of the view `zones_geojson`. Rows without a geometry are skipped. */
    fun zone(row: JsonObject): Zone? {
        val geometry = row["geometry"] as? JsonObject ?: return null
        return Zone(
            id = row.text("id") ?: return null,
            name = row.text("name") ?: "",
            zoneType = row.text("zone_type") ?: "other",
            authority = row.text("authority") ?: "",
            ruleText = row.text("rule_text") ?: "",
            geometry = geometry.toString(),
            activeFrom = row.text("active_from"),
            activeTo = row.text("active_to"),
            isActive = row.flag("is_active") ?: true,
            updatedAt = row.text("updated_at") ?: "",
        )
    }

    fun species(row: JsonObject): SpeciesRow? = row.number("id")?.let { id -> SpeciesRow(
        id = id,
        commonName = row.text("common_name") ?: "",
        scientificName = row.text("scientific_name") ?: "",
        localNames = (row["local_names"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
        description = row.text("description") ?: "",
        habitat = row.text("habitat") ?: "",
        averageSize = row.text("average_size") ?: "",
        advisoryType = row.text("advisory_type") ?: "none",
        advisoryText = row.text("advisory_text") ?: "",
        source = row.text("source") ?: "",
        updatedAt = row.text("updated_at") ?: "",
        conservationStatus = row.text("conservation_status") ?: "not_set",   // species_conservation.sql
        conservationNote = row.text("conservation_note") ?: "",
        conservationSource = row.text("conservation_source") ?: "",
    ) }

    fun advisory(row: JsonObject): Advisory? = row.text("id")?.let { id -> Advisory(
        id = id,
        title = row.text("title") ?: "",
        body = row.text("body") ?: "",
        advisoryType = row.text("advisory_type") ?: "general",   // added in Step 8c (admin_portal.sql)
        authority = row.text("authority") ?: "",
        zoneId = row.text("zone_id"),
        speciesId = row.number("species_id"),
        validFrom = row.text("valid_from"),
        validTo = row.text("valid_to"),
        sourceUrl = row.text("source_url") ?: "",
        isActive = row.flag("is_active") ?: true,
        updatedAt = row.text("updated_at") ?: "",
    ) }

    fun <T> all(rows: JsonArray, parse: (JsonObject) -> T?): List<T> =
        rows.mapNotNull { (it as? JsonObject)?.let(parse) }

    // A JSON null gives null here, so the defaults above apply.
    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.number(key: String) = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonObject.flag(key: String) = this[key]?.jsonPrimitive?.booleanOrNull
}
