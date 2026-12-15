package de.nyxnord.kraftlog.ui.common

import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Display and input helpers shared by all screens, so weights, paces and durations read
 * the same everywhere.
 */
object Format {

    /** Whole kilograms without a decimal tail ("70" not "70.0"), fractional weights as-is. */
    fun weight(weightKg: Float): String =
        if (weightKg == weightKg.toLong().toFloat()) weightKg.toLong().toString()
        else weightKg.toString()

    /** "1:05" for minutes:seconds, "1:02:05" once an hour is reached. */
    fun clock(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
    }

    /** "45m" or "1h 05m" style session length. */
    fun duration(millis: Long): String {
        val minutes = TimeUnit.MILLISECONDS.toMinutes(millis)
        return if (minutes < 60) "${minutes}m" else "%dh %dm".format(minutes / 60, minutes % 60)
    }

    /** Pace as "m:ss" per km, or null when it can't be computed. */
    fun pace(distanceKm: Float?, durationSeconds: Long): String? {
        if (distanceKm == null || distanceKm <= 0f || durationSeconds <= 0) return null
        val paceSeconds = (durationSeconds / distanceKm).roundToInt()
        return "%d:%02d".format(paceSeconds / 60, paceSeconds % 60)
    }

    /** "Full_body" → "Full body", "CHEST" → "Chest". */
    fun enumLabel(name: String): String =
        name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    /**
     * Cleans decimal text input: a comma (typed by German and other locales' keyboards)
     * becomes a dot, and everything but digits and the first dot is dropped. Without this
     * "62,5" either failed to parse or, in comma-separated per-set lists, split into two values.
     */
    fun decimalInput(input: String): String = buildString {
        var hasDot = false
        for (c in input.replace(',', '.')) {
            when {
                c.isDigit() -> append(c)
                c == '.' && !hasDot -> { append(c); hasDot = true }
            }
        }
    }

    /** Keeps only digits. */
    fun digitsInput(input: String): String = input.filter { it.isDigit() }
}

/**
 * Midnight at the start of the current week ([Calendar.DAY_OF_WEEK], honouring the
 * locale's first day), month ([Calendar.DAY_OF_MONTH]) or year ([Calendar.DAY_OF_YEAR]).
 */
fun periodStartMillis(calendarField: Int, now: Calendar = Calendar.getInstance()): Long {
    val cal = now.clone() as Calendar
    when (calendarField) {
        Calendar.DAY_OF_WEEK -> cal.set(Calendar.DAY_OF_WEEK, cal.firstDayOfWeek)
        Calendar.DAY_OF_MONTH -> cal.set(Calendar.DAY_OF_MONTH, 1)
        Calendar.DAY_OF_YEAR -> cal.set(Calendar.DAY_OF_YEAR, 1)
        else -> throw IllegalArgumentException("Unsupported field $calendarField")
    }
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}
