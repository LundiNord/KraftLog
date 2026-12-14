package de.nyxnord.kraftlog.ui.weight

import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Serialises body-weight entries for export. Entries are always written oldest first. */
object WeightExport {

    /**
     * JSON in the shape the KraftLog Nextcloud app imports:
     * `{"version":1,"exportedAt":…,"weights":[{"date":<epoch ms>,"weightKg":82.5}]}`.
     */
    fun toJson(entries: List<BodyWeightEntry>, exportedAt: Long = System.currentTimeMillis()): String {
        val weights = JSONArray()
        entries.sortedBy { it.date }.forEach { entry ->
            weights.put(JSONObject().apply {
                put("date", entry.date)
                put("weightKg", entry.weightKg.toDouble().roundTo2())
            })
        }
        return JSONObject().apply {
            put("version", 1)
            put("exportedAt", exportedAt)
            put("weights", weights)
        }.toString(2)
    }

    /**
     * CSV for spreadsheets: local date and time (ISO 8601), weight with a dot as decimal
     * separator regardless of the phone's locale, and the raw epoch-ms timestamp.
     */
    fun toCsv(entries: List<BodyWeightEntry>, timeZone: TimeZone = TimeZone.getDefault()): String {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.ROOT).apply { this.timeZone = timeZone }
        return buildString {
            append("datetime,weight_kg,timestamp_ms\n")
            entries.sortedBy { it.date }.forEach { entry ->
                append(dateFormat.format(Date(entry.date)))
                append(',')
                append(formatKg(entry.weightKg))
                append(',')
                append(entry.date)
                append('\n')
            }
        }
    }

    // Float -> Double widening turns 82.1f into 82.09999847…; round back to what was typed.
    private fun Double.roundTo2(): Double = Math.round(this * 100.0) / 100.0

    private fun formatKg(kg: Float): String {
        val rounded = kg.toDouble().roundTo2()
        return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
    }
}
