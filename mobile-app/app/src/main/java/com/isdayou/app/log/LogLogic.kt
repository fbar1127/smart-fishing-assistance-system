package com.isdayou.app.log

import com.isdayou.app.data.Species
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

/** Checks the text typed on the catch form. Pure, so it can be unit-tested. */
data class CatchInput(
    val quantity: Int?,
    val weightKg: Float?,
    val quantityError: String?,
    val weightError: String?,
) {
    val isValid: Boolean get() = quantity != null && quantityError == null && weightError == null

    companion object {
        fun check(quantityText: String, weightText: String): CatchInput {
            val quantity = quantityText.trim().toIntOrNull()?.takeIf { it >= 1 }
            val quantityError = if (quantity == null) "Enter how many fish (1 or more)" else null

            val w = weightText.trim().replace(',', '.')
            val weight = if (w.isEmpty()) null else w.toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
            val weightError = if (w.isNotEmpty() && weight == null) "Weight must be a number above 0, e.g. 1.5" else null

            return CatchInput(quantity, weight, quantityError, weightError)
        }
    }
}

object SpeciesSearch {
    /** Matches the common name or any local name (case-insensitive), like the Library search. */
    fun matches(s: Species, query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || s.commonName.contains(q, true) || s.localNames.any { it.contains(q, true) }
    }
}

object LogSummary {
    /** Start of this week (Monday 00:00 in the phone's time zone) in epoch ms, for the "This week" summary. */
    fun weekStart(now: ZonedDateTime = ZonedDateTime.now()): Long =
        now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(now.zone).toInstant().toEpochMilli()
}
