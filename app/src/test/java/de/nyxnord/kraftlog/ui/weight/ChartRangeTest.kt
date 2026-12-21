package de.nyxnord.kraftlog.ui.weight

import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartRangeTest {

    private val day = 24L * 3600 * 1000
    private val now = 2_000 * day

    private fun entry(daysAgo: Long, kg: Float) = BodyWeightEntry(date = now - daysAgo * day, weightKg = kg)

    @Test
    fun `all range keeps every entry, even more than 60`() {
        val entries = (199L downTo 0L).map { entry(it, 80f) }
        assertEquals(200, entriesInRange(entries, now, ChartRange.ALL.days).size)
    }

    @Test
    fun `month range keeps only entries from the last 30 days`() {
        val entries = listOf(entry(400, 90f), entry(31, 85f), entry(30, 84f), entry(10, 82f), entry(0, 80f))
        val result = entriesInRange(entries, now, ChartRange.MONTH.days)
        assertEquals(listOf(84f, 82f, 80f), result.map { it.weightKg })
    }

    @Test
    fun `year range drops older entries and keeps order`() {
        val entries = listOf(entry(500, 95f), entry(300, 90f), entry(100, 85f), entry(1, 80f))
        val result = entriesInRange(entries, now, ChartRange.YEAR.days)
        assertEquals(listOf(90f, 85f, 80f), result.map { it.weightKg })
    }

    @Test
    fun `range with no entries returns empty list`() {
        val entries = listOf(entry(400, 90f), entry(200, 85f))
        assertEquals(emptyList<BodyWeightEntry>(), entriesInRange(entries, now, ChartRange.MONTH.days))
    }
}
