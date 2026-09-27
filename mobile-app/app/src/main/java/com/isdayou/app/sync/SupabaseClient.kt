package com.isdayou.app.sync

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The server answered, but with an error (wrong key, missing table, ...). Retrying will not help. */
class SupabaseException(val code: Int, message: String) : Exception(message)

/**
 * Reads reference data from the Supabase REST API.
 * The key is a publishable key (sb_publishable_...): it goes in the `apikey` header only, never as
 * `Authorization: Bearer` (Supabase rejects publishable keys there).
 */
class SupabaseClient(private val baseUrl: String, private val apiKey: String) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Rows of [table] with updated_at later than [since] (all rows when [since] is null), oldest first. */
    suspend fun changedSince(table: String, since: String?): JsonArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(SupabaseRows.url(baseUrl, table, since))
            .header("apikey", apiKey)
            .header("Accept", "application/json")
            .build()
        http.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw SupabaseException(response.code, "$table: HTTP ${response.code} ${body.take(200)}")
            try {
                Json.parseToJsonElement(body).jsonArray
            } catch (e: IllegalArgumentException) {
                throw IOException("$table: unexpected reply", e)   // e.g. a captive Wi-Fi login page
            }
        }
    }
}
