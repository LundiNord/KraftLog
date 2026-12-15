package de.nyxnord.kraftlog.ui.weight

import de.nyxnord.kraftlog.data.local.entity.BodyWeightEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WeightChangeTest {

    private val day = 24L * 3600 * 1000
    private val now = 1_000 * day
    private val week = 7 * day

    private fun entry(daysAgo: Long, kg: Float) = BodyWeightEntry(date = now - daysAgo * day, weightKg = kg)

    @Test
    fun `change is measured against the entry nearest the period start`() {
        val entries = listOf(entry(0, 80f), entry(6, 81f), entry(20, 85f))
        assertEquals(-1f, weightChangeOver(entries, now, week)!!, 0.001f)
    }

    @Test
    fun `an entry far outside the period does not count`() {
        // Only a year-old entry: the 7-day change is unknown, not the year's change.
        val entries = listOf(entry(0, 80f), entry(365, 90f))
        assertNull(weightChangeOver(entries, now, week))
    }

    @Test
    fun `a single entry has no change`() {
        assertNull(weightChangeOver(listOf(entry(0, 80f)), now, week))
        assertNull(weightChangeOver(emptyList(), now, week))
    }
}
