package com.isdayou.app.geo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.LocalDate

/** A polygon as GeoJSON stores it: the first ring is the outer boundary, the rest are holes. */
typealias Rings = List<List<LatLng>>

object GeoJson {
    private val json = Json { ignoreUnknownKeys = true }

    /** Polygon or MultiPolygon geometry text → list of polygons. Note GeoJSON order is [longitude, latitude]. */
    fun polygons(geometry: String): List<Rings> {
        val obj = json.parseToJsonElement(geometry).jsonObject
        val coords = obj["coordinates"]?.jsonArray ?: return emptyList()
        return when (obj["type"]?.jsonPrimitive?.content) {
            "Polygon" -> listOf(rings(coords))
            "MultiPolygon" -> coords.map { rings(it.jsonArray) }
            else -> emptyList()
        }
    }

    private fun rings(polygon: JsonArray): Rings = polygon.map { ring ->
        ring.jsonArray.map { point ->
            val xy = point.jsonArray
            LatLng(lat = xy[1].jsonPrimitive.double, lng = xy[0].jsonPrimitive.double)
        }
    }

    /** A FeatureCollection (assets/zones.geojson) → Zone rows. Features without a geometry are skipped. */
    fun zones(featureCollection: String): List<Zone> {
        val features = json.parseToJsonElement(featureCollection).jsonObject["features"]?.jsonArray ?: return emptyList()
        return features.mapIndexedNotNull { i, feature ->
            val geometry = feature.jsonObject["geometry"] as? JsonObject ?: return@mapIndexedNotNull null
            val props = feature.jsonObject["properties"] as? JsonObject ?: JsonObject(emptyMap())
            fun text(key: String) = props[key]?.jsonPrimitive?.contentOrNull
            Zone(
                id = text("id") ?: "bundled-$i",
                name = text("name") ?: "Zone ${i + 1}",
                zoneType = text("zoneType") ?: "other",
                authority = text("authority") ?: "",
                ruleText = text("ruleText") ?: "",
                geometry = geometry.toString(),
                activeFrom = text("activeFrom"),
                activeTo = text("activeTo"),
                isActive = props["isActive"]?.jsonPrimitive?.booleanOrNull ?: true,
                updatedAt = text("updatedAt") ?: "",
            )
        }
    }
}

/** A zone with its polygons parsed once, ready for repeated point-in-polygon checks. */
class ZoneShape(val zone: Zone) {
    val polygons: List<Rings> = runCatching { GeoJson.polygons(zone.geometry) }.getOrDefault(emptyList())

    fun contains(p: LatLng) = polygons.any { PointInPolygon.containsWithHoles(it, p) }
}

object ZoneCheck {
    /** Switched on, and today is inside the optional activeFrom–activeTo window (seasonal closures). */
    fun isActiveOn(zone: Zone, day: LocalDate): Boolean {
        if (!zone.isActive) return false
        zone.activeFrom?.let { if (day < LocalDate.parse(it)) return false }
        zone.activeTo?.let { if (day > LocalDate.parse(it)) return false }
        return true
    }

    /** The active zones the point is inside. This is the real decision (CLAUDE.md rules 5–6). */
    fun zonesAt(shapes: List<ZoneShape>, p: LatLng, day: LocalDate): List<Zone> =
        shapes.filter { isActiveOn(it.zone, day) && it.contains(p) }.map { it.zone }
}
